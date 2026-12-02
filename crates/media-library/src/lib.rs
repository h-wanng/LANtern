use anyhow::Result;
use media_core::MediaProbe;
use protocol::MediaInfo;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use tokio::sync::Semaphore;
use walkdir::WalkDir;

const EXTENSIONS: &[&str] = &["mp4", "mkv", "mov", "m4v", "ts"];

pub fn discover(root: &Path) -> Vec<PathBuf> {
    WalkDir::new(root)
        .follow_links(false)
        .into_iter()
        .filter_map(Result::ok)
        .filter(|entry| entry.file_type().is_file())
        .map(|entry| entry.into_path())
        .filter(|path| {
            path.extension()
                .and_then(|value| value.to_str())
                .is_some_and(|value| EXTENSIONS.contains(&value.to_ascii_lowercase().as_str()))
        })
        .collect()
}

pub async fn scan<P>(root: &Path, probe: Arc<P>) -> Vec<Result<MediaInfo>>
where
    P: MediaProbe + 'static,
{
    scan_incremental(root, probe, &[]).await
}

pub async fn scan_incremental<P>(
    root: &Path,
    probe: Arc<P>,
    previous: &[MediaInfo],
) -> Vec<Result<MediaInfo>>
where
    P: MediaProbe + 'static,
{
    let permits = Arc::new(Semaphore::new(2));
    let previous: HashMap<PathBuf, MediaInfo> = previous
        .iter()
        .map(|item| (PathBuf::from(&item.path), item.clone()))
        .collect();
    let mut tasks = Vec::new();
    let mut results = Vec::new();
    for path in discover(root) {
        if let (Ok(metadata), Some(item)) = (std::fs::metadata(&path), previous.get(&path)) {
            let modified_at_ms = metadata
                .modified()
                .ok()
                .and_then(|value| value.duration_since(std::time::UNIX_EPOCH).ok())
                .map(|value| value.as_millis() as i64);
            if metadata.len() == item.size && modified_at_ms == Some(item.modified_at_ms) {
                results.push(Ok(item.clone()));
                continue;
            }
        }
        let permit = permits.clone().acquire_owned().await.unwrap();
        let probe = probe.clone();
        tasks.push(tokio::spawn(async move {
            let _permit = permit;
            probe.probe(&path).await
        }));
    }
    results.reserve(tasks.len());
    for task in tasks {
        results.push(task.await.unwrap_or_else(|error| Err(error.into())));
    }
    results
}
