#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use device_discovery::MdnsRegistration;
use media_probe::Ffprobe;
use media_server::{bind_first_available, serve_listener_until, AppState};
use media_transcode::FfmpegTranscoder;
use persistence::Database;
use protocol::{MediaInfo, PlaybackMode};
use serde::Serialize;
use std::io::{Error, ErrorKind};
use std::path::Path;
use std::process::Command;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use tauri::menu::{Menu, MenuItem};
use tauri::tray::TrayIconBuilder;
use tauri::Manager;

#[derive(Clone)]
struct DesktopRuntime {
    server: AppState,
    ffprobe: std::path::PathBuf,
    service_running: Arc<AtomicBool>,
    service_enabled: Arc<AtomicBool>,
    service_control: Arc<tokio::sync::Mutex<ServiceControl>>,
    address: Arc<tokio::sync::RwLock<String>>,
    shared_root: Arc<tokio::sync::RwLock<Option<String>>>,
}

#[derive(Default)]
struct ServiceControl {
    stop: Option<tokio::sync::oneshot::Sender<()>>,
    task: Option<tauri::async_runtime::JoinHandle<()>>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct DesktopStatus {
    port: u16,
    address: String,
    service_running: bool,
    service_enabled: bool,
    media_count: usize,
    shared_root: Option<String>,
    force_mode: Option<PlaybackMode>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PairedDevice {
    device_id: String,
    name: String,
    created_at_ms: i64,
    last_online_at_ms: i64,
    revoked: bool,
    revoked_at_ms: Option<i64>,
}

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .invoke_handler(tauri::generate_handler![
            desktop_status,
            scan_directory,
            desktop_media,
            paired_devices,
            revoke_device,
            delete_revoked_device,
            set_service_enabled,
            set_force_mode
        ])
        .setup(|app| {
            let resource_dir = app.path().resource_dir()?;
            let ffmpeg_dir = resource_dir.join("resources").join("ffmpeg");
            let ffmpeg_path = ffmpeg_dir.join(tool_name("ffmpeg"));
            validate_media_tool(&ffmpeg_path)?;
            let ffprobe_path = ffmpeg_dir.join(tool_name("ffprobe"));
            validate_media_tool(&ffprobe_path)?;
            let runtime_root = app.path().app_cache_dir()?.join("sessions");
            let data_root = app.path().app_data_dir()?;
            std::fs::create_dir_all(&data_root)?;
            let database = Database::open(data_root.join("lantern.db"))?;
            let server_id = database.server_id()?;
            let persisted_root = database.shared_root()?;
            let transcoder = Arc::new(FfmpegTranscoder::new(ffmpeg_path, runtime_root));
            let state = AppState::new(server_id, "LANtern", database, Some(transcoder));
            let service_running = Arc::new(AtomicBool::new(false));
            let service_enabled = Arc::new(AtomicBool::new(true));
            let address = Arc::new(tokio::sync::RwLock::new("正在启动".into()));
            let runtime = DesktopRuntime {
                server: state.clone(),
                ffprobe: ffprobe_path,
                service_running: service_running.clone(),
                service_enabled: service_enabled.clone(),
                service_control: Arc::new(tokio::sync::Mutex::new(ServiceControl::default())),
                address: address.clone(),
                shared_root: Arc::new(tokio::sync::RwLock::new(persisted_root)),
            };
            app.manage(runtime.clone());
            tauri::async_runtime::spawn(async move {
                if let Err(error) = start_service(runtime).await {
                    eprintln!("media server failed to start: {error}");
                }
            });
            let window = app.get_webview_window("main").expect("main window");
            window.show()?;
            let show = MenuItem::with_id(app, "show", "显示主窗口", true, None::<&str>)?;
            let quit = MenuItem::with_id(app, "quit", "退出 LANtern", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&show, &quit])?;
            TrayIconBuilder::new()
                .menu(&menu)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "show" => {
                        if let Some(window) = app.get_webview_window("main") {
                            let _ = window.show();
                            let _ = window.set_focus();
                        }
                    }
                    "quit" => app.exit(0),
                    _ => {}
                })
                .build(app)?;
            Ok(())
        })
        .on_window_event(|window, event| {
            if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                api.prevent_close();
                let _ = window.hide();
            }
        })
        .run(tauri::generate_context!())
        .expect("failed to run LANtern desktop");
}

#[tauri::command]
async fn desktop_status(
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<DesktopStatus, String> {
    Ok(DesktopStatus {
        port: *runtime.server.port.read().await,
        address: runtime.address.read().await.clone(),
        service_running: runtime.service_running.load(Ordering::SeqCst),
        service_enabled: runtime.service_enabled.load(Ordering::SeqCst),
        media_count: runtime.server.media_items().await.len(),
        shared_root: runtime.shared_root.read().await.clone(),
        force_mode: runtime.server.forced_mode().await,
    })
}

#[tauri::command]
async fn scan_directory(
    path: String,
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<Vec<MediaInfo>, String> {
    let root = std::path::PathBuf::from(path);
    if !root.is_dir() {
        return Err("selected path is not a directory".into());
    }
    let previous = runtime.server.media_items().await;
    let results =
        media_library::scan_incremental(&root, Arc::new(Ffprobe::new(&runtime.ffprobe)), &previous)
            .await;
    let mut items = Vec::new();
    for result in results {
        match result {
            Ok(item) => items.push(item),
            Err(error) => eprintln!("media probe failed: {error:#}"),
        }
    }
    runtime
        .server
        .persist_media(&items)
        .await
        .map_err(|error| error.to_string())?;
    runtime
        .server
        .set_shared_root(root.to_string_lossy().as_ref())
        .await
        .map_err(|error| error.to_string())?;
    runtime.server.replace_media(items.clone()).await;
    *runtime.shared_root.write().await = Some(root.to_string_lossy().into_owned());
    Ok(items)
}

#[tauri::command]
async fn desktop_media(
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<Vec<MediaInfo>, String> {
    Ok(runtime.server.media_items().await)
}

#[tauri::command]
async fn paired_devices(
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<Vec<PairedDevice>, String> {
    let mut devices: Vec<PairedDevice> = runtime
        .server
        .paired_devices()
        .await
        .map_err(|error| error.to_string())
        .map(|devices| {
            devices
                .into_iter()
                .map(
                    |(device_id, name, created_at_ms, last_online_at_ms)| PairedDevice {
                        device_id,
                        name,
                        created_at_ms,
                        last_online_at_ms,
                        revoked: false,
                        revoked_at_ms: None,
                    },
                )
                .collect()
        })?;
    let revoked = runtime
        .server
        .revoked_devices()
        .await
        .map_err(|error| error.to_string())?;
    devices.extend(revoked.into_iter().map(
        |(device_id, name, created_at_ms, last_online_at_ms, revoked_at_ms)| PairedDevice {
            device_id,
            name,
            created_at_ms,
            last_online_at_ms,
            revoked: true,
            revoked_at_ms: Some(revoked_at_ms),
        },
    ));
    devices.sort_by(|left, right| {
        let left_time = left.revoked_at_ms.unwrap_or(left.last_online_at_ms);
        let right_time = right.revoked_at_ms.unwrap_or(right.last_online_at_ms);
        right_time.cmp(&left_time)
    });
    Ok(devices)
}

#[tauri::command]
async fn revoke_device(
    device_id: String,
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<(), String> {
    runtime
        .server
        .revoke_device(&device_id)
        .await
        .map_err(|error| error.to_string())
}

#[tauri::command]
async fn delete_revoked_device(
    device_id: String,
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<(), String> {
    runtime
        .server
        .delete_revoked_device(&device_id)
        .await
        .map_err(|error| error.to_string())
}

#[tauri::command]
async fn set_service_enabled(
    enabled: bool,
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<(), String> {
    if enabled {
        start_service(runtime.inner().clone()).await
    } else {
        stop_service(runtime.inner()).await
    }
}

#[tauri::command]
async fn set_force_mode(
    mode: Option<PlaybackMode>,
    runtime: tauri::State<'_, DesktopRuntime>,
) -> Result<(), String> {
    runtime.server.set_forced_mode(mode).await;
    Ok(())
}

async fn start_service(runtime: DesktopRuntime) -> Result<(), String> {
    let mut control = runtime.service_control.lock().await;
    if control.task.is_some() {
        runtime.service_enabled.store(true, Ordering::SeqCst);
        return Ok(());
    }
    control.task.take();
    control.stop.take();

    let (listener, port) = bind_first_available()
        .await
        .map_err(|error| error.to_string())?;
    let ip = local_ipv4().unwrap_or_else(|| "127.0.0.1".into());
    *runtime.address.write().await = format!("{ip}:{port}");
    let host_name = format!(
        "lantern-{}.local.",
        &runtime.server.server_id.simple().to_string()[..8]
    );
    let mdns = MdnsRegistration::register(
        &runtime.server.server_id.to_string(),
        &runtime.server.server_name,
        &host_name,
        &ip,
        port,
    )
    .map_err(|error| {
        eprintln!("mDNS registration failed; HTTP service remains available: {error:#}");
        error
    })
    .ok();
    let (stop, stopped) = tokio::sync::oneshot::channel();
    let server = runtime.server.clone();
    let running = runtime.service_running.clone();
    let enabled = runtime.service_enabled.clone();
    let address = runtime.address.clone();
    let service_control = runtime.service_control.clone();
    enabled.store(true, Ordering::SeqCst);
    running.store(true, Ordering::SeqCst);
    let task = tauri::async_runtime::spawn(async move {
        let result = serve_listener_until(server, listener, port, async move {
            let _ = stopped.await;
        })
        .await;
        drop(mdns);
        running.store(false, Ordering::SeqCst);
        *address.write().await = if enabled.load(Ordering::SeqCst) {
            "服务异常停止".into()
        } else {
            "服务已关闭".into()
        };
        if let Err(error) = result {
            eprintln!("media server stopped: {error:#}");
        }
        let mut control = service_control.lock().await;
        control.stop.take();
        control.task.take();
    });
    control.stop = Some(stop);
    control.task = Some(task);
    Ok(())
}

async fn stop_service(runtime: &DesktopRuntime) -> Result<(), String> {
    runtime.service_enabled.store(false, Ordering::SeqCst);
    let (stop, task) = {
        let mut control = runtime.service_control.lock().await;
        (control.stop.take(), control.task.take())
    };
    if let Some(stop) = stop {
        let _ = stop.send(());
    }
    if let Some(task) = task {
        task.await.map_err(|error| error.to_string())?;
    }
    runtime.service_running.store(false, Ordering::SeqCst);
    *runtime.address.write().await = "服务已关闭".into();
    Ok(())
}

fn local_ipv4() -> Option<String> {
    let socket = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect("8.8.8.8:80").ok()?;
    Some(socket.local_addr().ok()?.ip().to_string())
}

fn tool_name(name: &str) -> String {
    if cfg!(target_os = "windows") {
        format!("{name}.exe")
    } else {
        name.to_owned()
    }
}

fn validate_media_tool(path: &Path) -> Result<(), Error> {
    if !path.is_file() {
        return Err(Error::new(
            ErrorKind::NotFound,
            format!("required bundled media tool is missing: {}", path.display()),
        ));
    }
    let mut command = Command::new(path);
    command.arg("-version");
    hide_console_window(&mut command);
    let output = command.output()?;
    if !output.status.success() {
        return Err(Error::other(format!(
            "bundled media tool failed validation: {}",
            path.display()
        )));
    }
    Ok(())
}

#[cfg(windows)]
fn hide_console_window(command: &mut Command) {
    use std::os::windows::process::CommandExt;

    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    command.creation_flags(CREATE_NO_WINDOW);
}

#[cfg(not(windows))]
fn hide_console_window(_: &mut Command) {}
