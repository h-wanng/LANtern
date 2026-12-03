use anyhow::{bail, Context, Result};
use async_trait::async_trait;
use media_core::{TranscodeRequest, TranscodeSession, Transcoder};
use protocol::PlaybackMode;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Arc;
use tokio::process::Command;
use tokio::sync::{Mutex, OwnedSemaphorePermit, Semaphore};
use tokio::time::{sleep, Duration, Instant};
use tokio_util::sync::CancellationToken;
use uuid::Uuid;

#[derive(Debug, Clone, Copy)]
pub enum TranscodeBackend {
    Software,
    Nvenc,
    QuickSync,
    Amf,
    VideoToolbox,
}

struct ActiveSession {
    cancel: CancellationToken,
    _permit: OwnedSemaphorePermit,
}

pub struct FfmpegTranscoder {
    ffmpeg: PathBuf,
    runtime_root: PathBuf,
    video_limit: Arc<Semaphore>,
    remux_limit: Arc<Semaphore>,
    sessions: Arc<Mutex<HashMap<Uuid, ActiveSession>>>,
}

impl FfmpegTranscoder {
    pub fn new(ffmpeg: impl Into<PathBuf>, runtime_root: impl Into<PathBuf>) -> Self {
        Self {
            ffmpeg: ffmpeg.into(),
            runtime_root: runtime_root.into(),
            video_limit: Arc::new(Semaphore::new(1)),
            remux_limit: Arc::new(Semaphore::new(2)),
            sessions: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    fn arguments(request: &TranscodeRequest, output: &str) -> Vec<String> {
        let mut args = vec![
            "-y".into(),
            "-i".into(),
            request.media.path.clone(),
            "-map".into(),
            "0:v:0".into(),
            "-map".into(),
            "0:a:0?".into(),
        ];
        match request.mode {
            PlaybackMode::Remux => {
                args.extend(["-c:v".into(), "copy".into(), "-c:a".into(), "copy".into()]);
            }
            PlaybackMode::TranscodeAudio => {
                args.extend([
                    "-c:v".into(),
                    "copy".into(),
                    "-c:a".into(),
                    "aac".into(),
                    "-b:a".into(),
                    "160k".into(),
                    "-ac".into(),
                    "2".into(),
                    "-ar".into(),
                    "48000".into(),
                ]);
            }
            PlaybackMode::Transcode => {
                args.extend([
                    "-c:v".into(),
                    "libx264".into(),
                    "-preset".into(),
                    "veryfast".into(),
                    "-crf".into(),
                    "23".into(),
                    "-vf".into(),
                    "scale=-2:min\\(720\\,ih\\)".into(),
                    "-pix_fmt".into(),
                    "yuv420p".into(),
                    "-c:a".into(),
                    "aac".into(),
                    "-b:a".into(),
                    "160k".into(),
                    "-ac".into(),
                    "2".into(),
                    "-ar".into(),
                    "48000".into(),
                ]);
            }
            PlaybackMode::Direct => {}
        }
        args.extend([
            "-f".into(),
            "hls".into(),
            "-hls_time".into(),
            "2".into(),
            "-hls_list_size".into(),
            "0".into(),
            output.into(),
        ]);
        args
    }
}

#[async_trait]
impl Transcoder for FfmpegTranscoder {
    async fn start(&self, request: TranscodeRequest) -> Result<TranscodeSession> {
        if request.mode == PlaybackMode::Direct {
            bail!("direct playback does not start FFmpeg");
        }
        let permit = if request.mode == PlaybackMode::Transcode {
            self.video_limit.clone().acquire_owned().await?
        } else {
            self.remux_limit.clone().acquire_owned().await?
        };
        let session_id = Uuid::new_v4();
        let directory = self.runtime_root.join(session_id.to_string());
        tokio::fs::create_dir_all(&directory).await?;
        let playlist = directory.join("index.m3u8");
        let playlist_text = playlist.to_string_lossy().into_owned();
        let cancel = CancellationToken::new();
        let child_cancel = cancel.clone();
        let mut command = Command::new(&self.ffmpeg);
        command
            .args(Self::arguments(&request, &playlist_text))
            .kill_on_drop(true);
        hide_console_window(&mut command);
        let mut child = command.spawn().context("failed to start FFmpeg")?;
        tokio::spawn(async move {
            tokio::select! {
                _ = child_cancel.cancelled() => {
                    let _ = child.kill().await;
                }
                _ = child.wait() => {}
            }
        });
        self.sessions.lock().await.insert(
            session_id,
            ActiveSession {
                cancel,
                _permit: permit,
            },
        );
        let deadline = Instant::now() + Duration::from_secs(12);
        while Instant::now() < deadline {
            if tokio::fs::metadata(&playlist).await.is_ok() && has_hls_segment(&directory).await {
                return Ok(TranscodeSession {
                    session_id,
                    playlist_path: playlist_text,
                });
            }
            sleep(Duration::from_millis(100)).await;
        }
        self.stop(session_id).await?;
        bail!("FFmpeg did not produce a playlist within 12 seconds")
    }

    async fn stop(&self, session_id: Uuid) -> Result<()> {
        if let Some(session) = self.sessions.lock().await.remove(&session_id) {
            session.cancel.cancel();
            let _ = tokio::fs::remove_dir_all(self.runtime_root.join(session_id.to_string())).await;
        }
        Ok(())
    }
}

#[cfg(windows)]
fn hide_console_window(command: &mut Command) {
    use std::os::windows::process::CommandExt;

    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    command.as_std_mut().creation_flags(CREATE_NO_WINDOW);
}

#[cfg(not(windows))]
fn hide_console_window(_: &mut Command) {}

async fn has_hls_segment(directory: &std::path::Path) -> bool {
    let Ok(mut entries) = tokio::fs::read_dir(directory).await else {
        return false;
    };
    while let Ok(Some(entry)) = entries.next_entry().await {
        if entry
            .path()
            .extension()
            .and_then(|value| value.to_str())
            .is_some_and(|value| value.eq_ignore_ascii_case("ts"))
        {
            return true;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;
    use protocol::MediaInfo;

    fn request(mode: PlaybackMode) -> TranscodeRequest {
        TranscodeRequest {
            media: MediaInfo {
                id: Uuid::nil(),
                path: "/video/input.mkv".into(),
                file_name: "input.mkv".into(),
                size: 1,
                modified_at_ms: 1,
                container: "matroska".into(),
                video_codec: Some("hevc".into()),
                audio_codec: Some("aac".into()),
                width: Some(1920),
                height: Some(1080),
                duration_ms: Some(1000),
            },
            mode,
        }
    }

    #[test]
    fn transcode_arguments_escape_scale_expression_and_use_x264() {
        let args = FfmpegTranscoder::arguments(&request(PlaybackMode::Transcode), "out.m3u8");
        assert!(args.windows(2).any(|pair| pair == ["-c:v", "libx264"]));
        assert!(args
            .windows(2)
            .any(|pair| pair == ["-vf", "scale=-2:min\\(720\\,ih\\)"]));
        assert!(args.windows(2).any(|pair| pair == ["-ac", "2"]));
        assert!(args.windows(2).any(|pair| pair == ["-ar", "48000"]));
    }

    #[test]
    fn audio_only_transcode_copies_video_and_downmixes_audio() {
        let args = FfmpegTranscoder::arguments(&request(PlaybackMode::TranscodeAudio), "out.m3u8");
        assert!(args.windows(2).any(|pair| pair == ["-c:v", "copy"]));
        assert!(args.windows(2).any(|pair| pair == ["-c:a", "aac"]));
        assert!(args.windows(2).any(|pair| pair == ["-ac", "2"]));
    }
}
