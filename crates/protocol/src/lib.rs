use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uuid::Uuid;

pub const API_VERSION: &str = "1";

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MediaInfo {
    pub id: Uuid,
    pub path: String,
    pub file_name: String,
    pub size: u64,
    pub modified_at_ms: i64,
    pub container: String,
    pub video_codec: Option<String>,
    pub audio_codec: Option<String>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub duration_ms: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MediaPage {
    pub items: Vec<MediaInfo>,
    pub total: usize,
    pub offset: usize,
    pub limit: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DeviceCapabilities {
    #[serde(default = "default_capability_schema_version")]
    pub schema_version: u32,
    #[serde(default)]
    pub revision: String,
    #[serde(default)]
    pub client: Option<DeviceClientInfo>,
    #[serde(default)]
    pub container_mime_types: Vec<String>,
    #[serde(default)]
    pub video_mime_types: Vec<String>,
    #[serde(default)]
    pub audio_mime_types: Vec<String>,
    #[serde(default)]
    pub video_decoders: Vec<VideoDecoderCapability>,
    #[serde(default)]
    pub audio_decoders: Vec<AudioDecoderCapability>,
    pub max_width: u32,
    pub max_height: u32,
    #[serde(default = "default_true")]
    pub supports_hls_mpeg_ts: bool,
    #[serde(default)]
    pub supports_hls_fmp4: bool,
}

fn default_capability_schema_version() -> u32 {
    1
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DeviceClientInfo {
    pub manufacturer: String,
    pub model: String,
    pub android_api_level: u32,
    pub app_version: String,
    pub media3_version: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CodecProfileLevel {
    pub profile: i32,
    pub level: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct VideoDecoderCapability {
    pub name: String,
    pub mime_type: String,
    pub hardware_accelerated: bool,
    #[serde(default)]
    pub profile_levels: Vec<CodecProfileLevel>,
    pub max_width: u32,
    pub max_height: u32,
    pub max_frame_rate: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct AudioDecoderCapability {
    pub name: String,
    pub mime_type: String,
    pub hardware_accelerated: bool,
    #[serde(default)]
    pub profile_levels: Vec<CodecProfileLevel>,
    pub max_channel_count: u32,
    #[serde(default)]
    pub sample_rates: Vec<u32>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum PlaybackMode {
    Direct,
    Remux,
    TranscodeAudio,
    Transcode,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum PlaybackFailure {
    Network,
    Source,
    DecoderInit,
    DecoderRuntime,
    UnsupportedDrm,
    Unknown,
}

impl PlaybackFailure {
    pub fn is_decoder(self) -> bool {
        matches!(self, Self::DecoderInit | Self::DecoderRuntime)
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackPlan {
    pub session_id: Uuid,
    pub mode: PlaybackMode,
    pub url: String,
    pub content_type: String,
    pub reason: String,
    pub headers: HashMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ResolvePlaybackRequest {
    pub media_id: Uuid,
    #[serde(default)]
    pub capabilities: Option<DeviceCapabilities>,
    #[serde(default)]
    pub capability_revision: Option<String>,
    pub force_mode: Option<PlaybackMode>,
    pub previous_session_id: Option<Uuid>,
    pub previous_failure: Option<PlaybackFailure>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerInfo {
    pub server_id: Uuid,
    pub name: String,
    pub port: u16,
    pub api_version: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RegisterDeviceRequest {
    pub device_id: String,
    pub device_name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RegisterDeviceResponse {
    pub token: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackEvent {
    #[serde(rename = "type")]
    pub event_type: String,
    pub session_id: Uuid,
    pub timestamp: DateTime<Utc>,
    pub position_ms: Option<u64>,
    pub error: Option<PlaybackFailure>,
    pub message: Option<String>,
}
