use anyhow::Result;
use async_trait::async_trait;
use protocol::{DeviceCapabilities, MediaInfo, PlaybackFailure, PlaybackMode, PlaybackPlan};
use std::collections::HashMap;
use std::path::Path;
use uuid::Uuid;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PlaybackSelection {
    pub mode: PlaybackMode,
    pub reason: &'static str,
}

pub fn media_content_type(container: &str) -> &'static str {
    match container {
        "mp4" | "mov" => "video/mp4",
        "matroska" | "mkv" => "video/x-matroska",
        "webm" => "video/webm",
        "mpegts" | "mpegtsraw" => "video/mp2t",
        "avi" => "video/x-msvideo",
        _ => "application/octet-stream",
    }
}

fn video_mime(codec: &str) -> Option<&'static str> {
    match codec {
        "h264" => Some("video/avc"),
        "hevc" | "h265" => Some("video/hevc"),
        "vp9" => Some("video/x-vnd.on2.vp9"),
        "vp8" => Some("video/x-vnd.on2.vp8"),
        "av1" => Some("video/av01"),
        "mpeg4" => Some("video/mp4v-es"),
        _ => None,
    }
}

fn audio_mime(codec: &str) -> Option<&'static str> {
    match codec {
        "aac" => Some("audio/mp4a-latm"),
        "ac3" => Some("audio/ac3"),
        "eac3" => Some("audio/eac3"),
        "opus" => Some("audio/opus"),
        "vorbis" => Some("audio/vorbis"),
        "flac" => Some("audio/flac"),
        "mp3" => Some("audio/mpeg"),
        _ => None,
    }
}

fn contains_mime(values: &[String], expected: &str) -> bool {
    values
        .iter()
        .any(|value| value.eq_ignore_ascii_case(expected))
}

fn supports_video(device: &DeviceCapabilities, codec: Option<&str>) -> bool {
    let Some(mime) = codec.and_then(video_mime) else {
        return false;
    };
    contains_mime(&device.video_mime_types, mime)
        || device
            .video_decoders
            .iter()
            .any(|decoder| decoder.mime_type.eq_ignore_ascii_case(mime))
}

fn supports_audio(device: &DeviceCapabilities, codec: Option<&str>) -> bool {
    let Some(codec) = codec else {
        return true;
    };
    let Some(mime) = audio_mime(codec) else {
        return false;
    };
    contains_mime(&device.audio_mime_types, mime)
        || device
            .audio_decoders
            .iter()
            .any(|decoder| decoder.mime_type.eq_ignore_ascii_case(mime))
}

#[async_trait]
pub trait MediaProbe: Send + Sync {
    async fn probe(&self, path: &Path) -> Result<MediaInfo>;
}

#[async_trait]
pub trait PlaybackResolver: Send + Sync {
    async fn resolve(
        &self,
        media: &MediaInfo,
        device: &DeviceCapabilities,
        previous_failure: Option<PlaybackFailure>,
    ) -> Result<PlaybackPlan>;
}

#[async_trait]
pub trait Transcoder: Send + Sync {
    async fn start(&self, request: TranscodeRequest) -> Result<TranscodeSession>;
    async fn stop(&self, session_id: Uuid) -> Result<()>;
}

#[derive(Debug, Clone)]
pub struct TranscodeRequest {
    pub media: MediaInfo,
    pub mode: PlaybackMode,
}

#[derive(Debug, Clone)]
pub struct TranscodeSession {
    pub session_id: Uuid,
    pub playlist_path: String,
}

#[derive(Debug, Clone)]
pub struct DeterministicResolver {
    base_url: String,
    bearer_token: Option<String>,
}

impl DeterministicResolver {
    pub fn new(base_url: impl Into<String>, bearer_token: Option<String>) -> Self {
        Self {
            base_url: base_url.into().trim_end_matches('/').to_owned(),
            bearer_token,
        }
    }

    pub fn select_mode(
        media: &MediaInfo,
        device: &DeviceCapabilities,
        previous_failure: Option<PlaybackFailure>,
    ) -> PlaybackMode {
        Self::select(media, device, previous_failure).mode
    }

    pub fn select(
        media: &MediaInfo,
        device: &DeviceCapabilities,
        previous_failure: Option<PlaybackFailure>,
    ) -> PlaybackSelection {
        if previous_failure.is_some_and(PlaybackFailure::is_decoder) {
            return PlaybackSelection {
                mode: PlaybackMode::Transcode,
                reason: "decoderFallback",
            };
        }

        let fits = media.width.unwrap_or(0) <= device.max_width
            && media.height.unwrap_or(0) <= device.max_height;
        let video_supported = supports_video(device, media.video_codec.as_deref());
        let audio_supported = supports_audio(device, media.audio_codec.as_deref());
        let content_type = media_content_type(&media.container);
        let container_supported = if device.container_mime_types.is_empty() {
            media.container == "mp4"
        } else {
            contains_mime(&device.container_mime_types, content_type)
        };

        if fits && video_supported && audio_supported && container_supported {
            PlaybackSelection {
                mode: PlaybackMode::Direct,
                reason: "directCompatible",
            }
        } else if fits && video_supported && audio_supported {
            PlaybackSelection {
                mode: PlaybackMode::Remux,
                reason: "containerRemux",
            }
        } else if fits && video_supported {
            PlaybackSelection {
                mode: PlaybackMode::TranscodeAudio,
                reason: "audioCompatibility",
            }
        } else {
            PlaybackSelection {
                mode: PlaybackMode::Transcode,
                reason: "videoCompatibility",
            }
        }
    }
}

#[async_trait]
impl PlaybackResolver for DeterministicResolver {
    async fn resolve(
        &self,
        media: &MediaInfo,
        device: &DeviceCapabilities,
        previous_failure: Option<PlaybackFailure>,
    ) -> Result<PlaybackPlan> {
        let selection = Self::select(media, device, previous_failure);
        let mode = selection.mode;
        let session_id = Uuid::new_v4();
        let url = match mode {
            PlaybackMode::Direct => {
                format!("{}/media/v1/items/{}/stream", self.base_url, media.id)
            }
            PlaybackMode::Remux | PlaybackMode::TranscodeAudio | PlaybackMode::Transcode => {
                format!(
                    "{}/media/v1/sessions/{}/index.m3u8",
                    self.base_url, session_id
                )
            }
        };
        let mut headers = HashMap::new();
        if let Some(token) = &self.bearer_token {
            headers.insert("Authorization".into(), format!("Bearer {token}"));
        }
        Ok(PlaybackPlan {
            session_id,
            mode,
            url,
            content_type: if mode == PlaybackMode::Direct {
                media_content_type(&media.container).into()
            } else {
                "application/vnd.apple.mpegurl".into()
            },
            reason: selection.reason.into(),
            headers,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn media(container: &str, video: &str, audio: &str) -> MediaInfo {
        MediaInfo {
            id: Uuid::nil(),
            path: "/tmp/video".into(),
            file_name: "video".into(),
            size: 1,
            modified_at_ms: 0,
            container: container.into(),
            video_codec: Some(video.into()),
            audio_codec: Some(audio.into()),
            width: Some(1920),
            height: Some(1080),
            duration_ms: Some(1),
        }
    }

    fn tv() -> DeviceCapabilities {
        DeviceCapabilities {
            schema_version: 1,
            revision: "test".into(),
            client: None,
            container_mime_types: vec!["video/mp4".into()],
            video_mime_types: vec!["video/avc".into()],
            audio_mime_types: vec!["audio/mp4a-latm".into()],
            video_decoders: vec![],
            audio_decoders: vec![],
            max_width: 3840,
            max_height: 2160,
            supports_hls_mpeg_ts: true,
            supports_hls_fmp4: true,
        }
    }

    #[test]
    fn direct_for_compatible_mp4() {
        assert_eq!(
            DeterministicResolver::select_mode(&media("mp4", "h264", "aac"), &tv(), None),
            PlaybackMode::Direct
        );
    }

    #[test]
    fn remux_for_compatible_non_mp4() {
        assert_eq!(
            DeterministicResolver::select_mode(&media("matroska", "h264", "aac"), &tv(), None),
            PlaybackMode::Remux
        );
    }

    #[test]
    fn uses_declared_hevc_and_audio_capabilities() {
        let mut hevc_tv = tv();
        hevc_tv.video_mime_types.push("video/hevc".into());
        assert_eq!(
            DeterministicResolver::select_mode(&media("mp4", "hevc", "aac"), &hevc_tv, None),
            PlaybackMode::Direct
        );
        assert_eq!(
            DeterministicResolver::select_mode(&media("mp4", "hevc", "dts"), &hevc_tv, None),
            PlaybackMode::TranscodeAudio
        );
        assert_eq!(
            DeterministicResolver::select_mode(&media("mp4", "hevc", "aac"), &tv(), None),
            PlaybackMode::Transcode
        );
    }

    #[test]
    fn decoder_failures_force_full_transcode() {
        assert_eq!(
            DeterministicResolver::select_mode(
                &media("mp4", "h264", "aac"),
                &tv(),
                Some(PlaybackFailure::DecoderRuntime)
            ),
            PlaybackMode::Transcode
        );
    }
}
