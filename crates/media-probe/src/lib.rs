use anyhow::{anyhow, Context, Result};
use async_trait::async_trait;
use media_core::MediaProbe;
use protocol::MediaInfo;
use serde::Deserialize;
use std::path::{Path, PathBuf};
use std::time::Duration;
use tokio::process::Command;
use tokio::time::timeout;
use uuid::Uuid;

#[derive(Debug, Clone)]
pub struct Ffprobe {
    executable: PathBuf,
    timeout: Duration,
}

impl Ffprobe {
    pub fn new(executable: impl Into<PathBuf>) -> Self {
        Self {
            executable: executable.into(),
            timeout: Duration::from_secs(15),
        }
    }

    pub fn parse(path: &Path, json: &str, size: u64, modified_at_ms: i64) -> Result<MediaInfo> {
        let data: ProbeOutput = serde_json::from_str(json).context("invalid ffprobe JSON")?;
        let video = data
            .streams
            .iter()
            .find(|stream| stream.codec_type == "video");
        let audio = data
            .streams
            .iter()
            .find(|stream| stream.codec_type == "audio");
        if video.is_none() {
            return Err(anyhow!("media has no video stream"));
        }
        let format_name = data
            .format
            .format_name
            .split(',')
            .next()
            .unwrap_or_default()
            .replace("mov", "mp4");
        Ok(MediaInfo {
            id: Uuid::new_v4(),
            path: path.to_string_lossy().into_owned(),
            file_name: path
                .file_name()
                .unwrap_or_default()
                .to_string_lossy()
                .into_owned(),
            size,
            modified_at_ms,
            container: format_name,
            video_codec: video.map(|stream| stream.codec_name.clone()),
            audio_codec: audio.map(|stream| stream.codec_name.clone()),
            width: video.and_then(|stream| stream.width),
            height: video.and_then(|stream| stream.height),
            duration_ms: data
                .format
                .duration
                .parse::<f64>()
                .ok()
                .map(|seconds| (seconds * 1000.0) as u64),
        })
    }
}

#[async_trait]
impl MediaProbe for Ffprobe {
    async fn probe(&self, path: &Path) -> Result<MediaInfo> {
        let metadata = tokio::fs::metadata(path).await?;
        let modified_at_ms = metadata
            .modified()?
            .duration_since(std::time::UNIX_EPOCH)?
            .as_millis() as i64;
        let mut command = Command::new(&self.executable);
        command
            .args([
                "-v",
                "error",
                "-show_streams",
                "-show_format",
                "-of",
                "json",
            ])
            .arg(path);
        hide_console_window(&mut command);
        let child = command.output();
        let output = timeout(self.timeout, child)
            .await
            .context("ffprobe timed out")??;
        if !output.status.success() {
            return Err(anyhow!(
                "ffprobe failed: {}",
                String::from_utf8_lossy(&output.stderr)
            ));
        }
        Self::parse(
            path,
            &String::from_utf8(output.stdout)?,
            metadata.len(),
            modified_at_ms,
        )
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

#[derive(Debug, Deserialize)]
struct ProbeOutput {
    #[serde(default)]
    streams: Vec<ProbeStream>,
    format: ProbeFormat,
}

#[derive(Debug, Deserialize)]
struct ProbeStream {
    codec_type: String,
    codec_name: String,
    width: Option<u32>,
    height: Option<u32>,
}

#[derive(Debug, Deserialize)]
struct ProbeFormat {
    format_name: String,
    #[serde(default)]
    duration: String,
}
