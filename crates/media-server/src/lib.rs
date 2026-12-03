use anyhow::{bail, Result};
use axum::{
    body::Body,
    extract::{
        ws::{Message, WebSocket},
        Path, Query, State, WebSocketUpgrade,
    },
    http::{
        header::{
            ACCEPT_RANGES, AUTHORIZATION, CONTENT_LENGTH, CONTENT_RANGE, CONTENT_TYPE, HOST, RANGE,
        },
        HeaderMap, HeaderValue, Method, StatusCode,
    },
    response::{IntoResponse, Response},
    routing::{delete, get, post, put},
    Json, Router,
};
use futures_util::StreamExt;
use media_core::{media_content_type, TranscodeRequest, Transcoder};
use media_stream::parse_single_range;
use persistence::{Database, PairedDeviceRecord, RevokedDeviceRecord};
use protocol::{
    DeviceCapabilities, MediaInfo, MediaPage, PlaybackEvent, PlaybackMode, PlaybackPlan,
    RegisterDeviceRequest, RegisterDeviceResponse, ResolvePlaybackRequest, ServerInfo, API_VERSION,
};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::net::SocketAddr;
use std::path::{Path as FilePath, PathBuf};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncSeekExt};
use tokio::net::TcpListener;
use tokio::sync::RwLock;
use tokio_util::io::ReaderStream;
use tower_http::trace::TraceLayer;
use uuid::Uuid;

#[derive(Clone)]
pub struct AppState {
    pub server_id: Uuid,
    pub server_name: String,
    pub port: Arc<RwLock<u16>>,
    database: Arc<tokio::sync::Mutex<Database>>,
    media: Arc<RwLock<HashMap<Uuid, MediaInfo>>>,
    sessions: Arc<RwLock<HashMap<Uuid, SessionRecord>>>,
    forced_mode: Arc<RwLock<Option<PlaybackMode>>>,
    transcoder: Option<Arc<dyn Transcoder>>,
}

#[derive(Debug, Clone)]
struct SessionRecord {
    playlist: PathBuf,
    last_access_at_ms: i64,
}

impl AppState {
    pub fn new(
        server_id: Uuid,
        server_name: impl Into<String>,
        database: Database,
        transcoder: Option<Arc<dyn Transcoder>>,
    ) -> Self {
        let media = database
            .load_media()
            .unwrap_or_default()
            .into_iter()
            .map(|item| (item.id, item))
            .collect();
        Self {
            server_id,
            server_name: server_name.into(),
            port: Arc::new(RwLock::new(9988)),
            database: Arc::new(tokio::sync::Mutex::new(database)),
            media: Arc::new(RwLock::new(media)),
            sessions: Arc::new(RwLock::new(HashMap::new())),
            forced_mode: Arc::new(RwLock::new(None)),
            transcoder,
        }
    }

    pub async fn replace_media(&self, items: impl IntoIterator<Item = MediaInfo>) {
        let mut media = self.media.write().await;
        media.clear();
        media.extend(items.into_iter().map(|item| (item.id, item)));
    }

    pub async fn media_items(&self) -> Vec<MediaInfo> {
        let mut items: Vec<_> = self.media.read().await.values().cloned().collect();
        items.sort_by(|left, right| left.file_name.cmp(&right.file_name));
        items
    }

    pub async fn persist_media(&self, items: &[MediaInfo]) -> Result<()> {
        self.database.lock().await.replace_media(items)
    }

    pub async fn set_shared_root(&self, path: &str) -> Result<()> {
        self.database.lock().await.set_shared_root(path)
    }

    pub async fn paired_devices(&self) -> Result<Vec<PairedDeviceRecord>> {
        self.database.lock().await.paired_devices()
    }

    pub async fn revoke_device(&self, device_id: &str) -> Result<()> {
        self.database.lock().await.revoke_device(device_id)
    }

    pub async fn delete_revoked_device(&self, device_id: &str) -> Result<()> {
        self.database.lock().await.delete_revoked_device(device_id)
    }

    pub async fn revoked_devices(&self) -> Result<Vec<RevokedDeviceRecord>> {
        self.database.lock().await.revoked_devices()
    }

    pub async fn set_forced_mode(&self, mode: Option<PlaybackMode>) {
        *self.forced_mode.write().await = mode;
    }

    pub async fn forced_mode(&self) -> Option<PlaybackMode> {
        *self.forced_mode.read().await
    }
}

pub fn router(state: AppState) -> Router {
    Router::new()
        .route("/api/v1/server", get(server))
        .route("/api/v1/devices/register", post(register_device))
        .route(
            "/api/v1/devices/capabilities",
            put(update_device_capabilities),
        )
        .route("/api/v1/media", get(list_media))
        .route("/api/v1/playback/resolve", post(resolve_playback))
        .route(
            "/api/v1/playback/sessions/{session_id}",
            delete(stop_session),
        )
        .route(
            "/media/v1/items/{media_id}/stream",
            get(stream_item).head(stream_item),
        )
        .route(
            "/media/v1/sessions/{session_id}/index.m3u8",
            get(hls_playlist),
        )
        .route(
            "/media/v1/sessions/{session_id}/{segment}",
            get(hls_segment),
        )
        .route("/ws/v1/events", get(websocket))
        .route("/health", get(health))
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

pub async fn bind_first_available() -> Result<(TcpListener, u16)> {
    for port in 9988..=9998 {
        let address = SocketAddr::from(([0, 0, 0, 0], port));
        if let Ok(listener) = TcpListener::bind(address).await {
            return Ok((listener, port));
        }
    }
    bail!("no free port in range 9988-9998")
}

pub async fn serve_app(state: AppState) -> Result<()> {
    let (listener, port) = bind_first_available().await?;
    serve_listener(state, listener, port).await
}

pub async fn serve_listener(state: AppState, listener: TcpListener, port: u16) -> Result<()> {
    serve_listener_until(state, listener, port, std::future::pending()).await
}

pub async fn serve_listener_until<F>(
    state: AppState,
    listener: TcpListener,
    port: u16,
    shutdown: F,
) -> Result<()>
where
    F: std::future::Future<Output = ()> + Send + 'static,
{
    *state.port.write().await = port;
    let cleanup_state = state.clone();
    let cleanup = tokio::spawn(async move { cleanup_idle_sessions(cleanup_state).await });
    let result = axum::serve(listener, router(state))
        .with_graceful_shutdown(shutdown)
        .await;
    cleanup.abort();
    result?;
    Ok(())
}

async fn server(State(state): State<AppState>) -> Json<ServerInfo> {
    Json(ServerInfo {
        server_id: state.server_id,
        name: state.server_name,
        port: *state.port.read().await,
        api_version: API_VERSION.into(),
    })
}

async fn register_device(
    State(state): State<AppState>,
    Json(request): Json<RegisterDeviceRequest>,
) -> Result<Json<RegisterDeviceResponse>, StatusCode> {
    if request.device_id.trim().is_empty() || request.device_name.trim().is_empty() {
        return Err(StatusCode::BAD_REQUEST);
    }
    let database = state.database.lock().await;
    if database
        .is_device_revoked(&request.device_id)
        .map_err(|error| {
            tracing::error!(%error, "failed to read device authorization");
            StatusCode::INTERNAL_SERVER_ERROR
        })?
    {
        return Err(StatusCode::FORBIDDEN);
    }
    let token = database
        .register_device(&request.device_id, &request.device_name)
        .map_err(|error| {
            tracing::error!(%error, "failed to persist registered device");
            StatusCode::INTERNAL_SERVER_ERROR
        })?;
    Ok(Json(RegisterDeviceResponse { token }))
}

async fn update_device_capabilities(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(capabilities): Json<DeviceCapabilities>,
) -> Result<StatusCode, StatusCode> {
    let device_id = authorize(&state, &headers).await?;
    if capabilities.schema_version == 0
        || capabilities.revision.trim().is_empty()
        || capabilities.video_decoders.len() > 256
        || capabilities.audio_decoders.len() > 256
    {
        return Err(StatusCode::BAD_REQUEST);
    }
    state
        .database
        .lock()
        .await
        .save_device_capabilities(&device_id, &capabilities)
        .map_err(|error| {
            tracing::error!(%device_id, %error, "failed to save device capabilities");
            StatusCode::INTERNAL_SERVER_ERROR
        })?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Debug, Deserialize)]
struct Pagination {
    #[serde(default)]
    offset: usize,
    #[serde(default = "default_limit")]
    limit: usize,
}

fn default_limit() -> usize {
    100
}

async fn list_media(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(page): Query<Pagination>,
) -> Result<Json<MediaPage>, StatusCode> {
    authorize(&state, &headers).await?;
    let media = state.media.read().await;
    let mut items: Vec<_> = media.values().cloned().collect();
    items.sort_by(|left, right| left.file_name.cmp(&right.file_name));
    let total = items.len();
    let limit = page.limit.clamp(1, 100);
    let items = items.into_iter().skip(page.offset).take(limit).collect();
    Ok(Json(MediaPage {
        items,
        total,
        offset: page.offset,
        limit,
    }))
}

async fn resolve_playback(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(request): Json<ResolvePlaybackRequest>,
) -> Result<Json<PlaybackPlan>, StatusCode> {
    let device_id = authorize(&state, &headers).await?;
    let ResolvePlaybackRequest {
        media_id,
        capabilities: request_capabilities,
        capability_revision,
        force_mode,
        previous_session_id,
        previous_failure,
    } = request;
    if let Some(previous) = previous_session_id {
        stop_session_internal(&state, previous).await;
    }
    let capabilities = {
        let database = state.database.lock().await;
        if let Some(capabilities) = request_capabilities {
            database
                .save_device_capabilities(&device_id, &capabilities)
                .map_err(|error| {
                    tracing::error!(%device_id, %error, "failed to save request capabilities");
                    StatusCode::INTERNAL_SERVER_ERROR
                })?;
            capabilities
        } else {
            database
                .load_device_capabilities(&device_id)
                .map_err(|error| {
                    tracing::error!(%device_id, %error, "failed to load device capabilities");
                    StatusCode::INTERNAL_SERVER_ERROR
                })?
                .ok_or(StatusCode::PRECONDITION_REQUIRED)?
        }
    };
    if capability_revision.as_deref().is_some_and(|revision| {
        !capabilities.revision.is_empty() && revision != capabilities.revision
    }) {
        return Err(StatusCode::CONFLICT);
    }
    let media = state
        .media
        .read()
        .await
        .get(&media_id)
        .cloned()
        .ok_or(StatusCode::NOT_FOUND)?;
    let configured_mode = *state.forced_mode.read().await;
    let (mode, reason) = if let Some(mode) = force_mode {
        (mode, "clientForced")
    } else if let Some(mode) = configured_mode {
        (mode, "serverForced")
    } else {
        let selection =
            media_core::DeterministicResolver::select(&media, &capabilities, previous_failure);
        (selection.mode, selection.reason)
    };
    let direct_content_type = media_content_type(&media.container).to_owned();
    let session_id;
    let host = headers
        .get(HOST)
        .and_then(|value| value.to_str().ok())
        .ok_or(StatusCode::BAD_REQUEST)?;
    let url = match mode {
        PlaybackMode::Direct => {
            session_id = Uuid::new_v4();
            format!("http://{host}/media/v1/items/{}/stream", media.id)
        }
        PlaybackMode::Remux | PlaybackMode::TranscodeAudio | PlaybackMode::Transcode => {
            let transcoder = state
                .transcoder
                .as_ref()
                .ok_or(StatusCode::SERVICE_UNAVAILABLE)?;
            let session = transcoder
                .start(TranscodeRequest { media, mode })
                .await
                .map_err(|error| {
                    tracing::error!(%error, "failed to start playback session");
                    StatusCode::BAD_GATEWAY
                })?;
            session_id = session.session_id;
            state.sessions.write().await.insert(
                session_id,
                SessionRecord {
                    playlist: PathBuf::from(session.playlist_path),
                    last_access_at_ms: now_ms(),
                },
            );
            format!("http://{host}/media/v1/sessions/{session_id}/index.m3u8")
        }
    };
    let token = bearer_token(&headers).ok_or(StatusCode::UNAUTHORIZED)?;
    Ok(Json(PlaybackPlan {
        session_id,
        mode,
        url,
        content_type: if mode == PlaybackMode::Direct {
            direct_content_type
        } else {
            "application/vnd.apple.mpegurl".into()
        },
        reason: reason.into(),
        headers: HashMap::from([("Authorization".into(), format!("Bearer {token}"))]),
    }))
}

async fn stream_item(
    State(state): State<AppState>,
    Path(media_id): Path<Uuid>,
    headers: HeaderMap,
    method: Method,
) -> Response {
    if authorize(&state, &headers).await.is_err() {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    let Some(media) = state.media.read().await.get(&media_id).cloned() else {
        return StatusCode::NOT_FOUND.into_response();
    };
    direct_response(&media, headers.get(RANGE), method == Method::HEAD)
        .await
        .unwrap_or_else(|status| status.into_response())
}

async fn direct_response(
    media: &MediaInfo,
    range_header: Option<&HeaderValue>,
    head_only: bool,
) -> Result<Response, StatusCode> {
    let mut file = tokio::fs::File::open(&media.path)
        .await
        .map_err(|_| StatusCode::NOT_FOUND)?;
    let size = file
        .metadata()
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?
        .len();
    let range_text = range_header
        .map(|value| value.to_str().map_err(|_| StatusCode::BAD_REQUEST))
        .transpose()?;
    let range =
        parse_single_range(range_text, size).map_err(|_| StatusCode::RANGE_NOT_SATISFIABLE)?;
    file.seek(std::io::SeekFrom::Start(range.start))
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    let partial = range_header.is_some();
    let body = if head_only {
        Body::empty()
    } else {
        Body::from_stream(ReaderStream::new(file.take(range.len())))
    };
    let mut response = Response::new(body);
    *response.status_mut() = if partial {
        StatusCode::PARTIAL_CONTENT
    } else {
        StatusCode::OK
    };
    let response_headers = response.headers_mut();
    response_headers.insert(ACCEPT_RANGES, HeaderValue::from_static("bytes"));
    response_headers.insert(
        CONTENT_LENGTH,
        HeaderValue::from_str(&range.len().to_string())
            .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?,
    );
    response_headers.insert(
        CONTENT_TYPE,
        HeaderValue::from_static(media_content_type(&media.container)),
    );
    if partial {
        response_headers.insert(
            CONTENT_RANGE,
            HeaderValue::from_str(&format!("bytes {}-{}/{}", range.start, range.end, size))
                .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?,
        );
    }
    Ok(response)
}

async fn stop_session(
    State(state): State<AppState>,
    Path(session_id): Path<Uuid>,
    headers: HeaderMap,
) -> StatusCode {
    if authorize(&state, &headers).await.is_err() {
        return StatusCode::UNAUTHORIZED;
    }
    stop_session_internal(&state, session_id).await;
    StatusCode::NO_CONTENT
}

async fn stop_session_internal(state: &AppState, session_id: Uuid) {
    state.sessions.write().await.remove(&session_id);
    if let Some(transcoder) = &state.transcoder {
        if let Err(error) = transcoder.stop(session_id).await {
            tracing::warn!(%session_id, %error, "failed to stop playback session");
        }
    }
}

async fn hls_playlist(
    State(state): State<AppState>,
    Path(session_id): Path<Uuid>,
    headers: HeaderMap,
) -> Response {
    hls_response(&state, session_id, "index.m3u8", &headers).await
}

async fn hls_segment(
    State(state): State<AppState>,
    Path((session_id, segment)): Path<(Uuid, String)>,
    headers: HeaderMap,
) -> Response {
    if !is_safe_segment(&segment) {
        return StatusCode::BAD_REQUEST.into_response();
    }
    hls_response(&state, session_id, &segment, &headers).await
}

fn is_safe_segment(segment: &str) -> bool {
    !segment.is_empty()
        && segment
            .as_bytes()
            .iter()
            .all(|byte| *byte != b'/' && *byte != 92)
        && segment != "."
        && segment != ".."
}

async fn hls_response(
    state: &AppState,
    session_id: Uuid,
    name: &str,
    headers: &HeaderMap,
) -> Response {
    if authorize(state, headers).await.is_err() {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    let path = {
        let mut sessions = state.sessions.write().await;
        let Some(session) = sessions.get_mut(&session_id) else {
            return StatusCode::NOT_FOUND.into_response();
        };
        session.last_access_at_ms = now_ms();
        session
            .playlist
            .parent()
            .unwrap_or_else(|| FilePath::new(""))
            .join(name)
    };
    match tokio::fs::read(path).await {
        Ok(bytes) => {
            let content_type = if name.ends_with(".m3u8") {
                "application/vnd.apple.mpegurl"
            } else {
                "video/mp2t"
            };
            ([(CONTENT_TYPE, content_type)], bytes).into_response()
        }
        Err(_) => StatusCode::NOT_FOUND.into_response(),
    }
}

async fn websocket(
    State(state): State<AppState>,
    headers: HeaderMap,
    upgrade: WebSocketUpgrade,
) -> Result<Response, StatusCode> {
    let device_id = authorize(&state, &headers).await?;
    Ok(upgrade
        .on_upgrade(move |socket| receive_events(socket, device_id))
        .into_response())
}

async fn receive_events(mut socket: WebSocket, device_id: String) {
    while let Some(Ok(message)) = socket.next().await {
        if let Message::Text(text) = message {
            match serde_json::from_str::<PlaybackEvent>(&text) {
                Ok(event) => tracing::info!(
                    device_id,
                    session_id = %event.session_id,
                    event_type = event.event_type,
                    "playback event"
                ),
                Err(error) => tracing::warn!(device_id, %error, "invalid playback event"),
            }
        }
    }
}

async fn authorize(state: &AppState, headers: &HeaderMap) -> Result<String, StatusCode> {
    let token = bearer_token(headers).ok_or(StatusCode::UNAUTHORIZED)?;
    state
        .database
        .lock()
        .await
        .authenticate(token)
        .map_err(|_| StatusCode::UNAUTHORIZED)
}

fn bearer_token(headers: &HeaderMap) -> Option<&str> {
    headers
        .get(AUTHORIZATION)?
        .to_str()
        .ok()?
        .strip_prefix("Bearer ")
        .filter(|token| !token.is_empty())
}

async fn cleanup_idle_sessions(state: AppState) {
    let mut interval = tokio::time::interval(Duration::from_secs(30));
    loop {
        interval.tick().await;
        let cutoff = now_ms() - 90_000;
        let expired: Vec<_> = state
            .sessions
            .read()
            .await
            .iter()
            .filter_map(|(id, session)| (session.last_access_at_ms < cutoff).then_some(*id))
            .collect();
        for session_id in expired {
            stop_session_internal(&state, session_id).await;
        }
    }
}

#[derive(Serialize)]
struct Health {
    status: &'static str,
}

async fn health() -> Json<Health> {
    Json(Health { status: "ok" })
}

fn now_ms() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as i64
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bearer_parser_requires_the_expected_scheme() {
        let mut headers = HeaderMap::new();
        headers.insert(AUTHORIZATION, HeaderValue::from_static("Bearer abc"));
        assert_eq!(bearer_token(&headers), Some("abc"));
        headers.insert(AUTHORIZATION, HeaderValue::from_static("Basic abc"));
        assert_eq!(bearer_token(&headers), None);
    }

    #[test]
    fn hls_segments_cannot_escape_the_session_directory() {
        assert!(is_safe_segment("segment0001.ts"));
        assert!(!is_safe_segment("../secret"));
        assert!(!is_safe_segment("nested/segment.ts"));
        assert!(!is_safe_segment("nested\\segment.ts"));
    }
}
