import { invoke } from "@tauri-apps/api/core";
import { open } from "@tauri-apps/plugin-dialog";
import { useEffect, useMemo, useRef, useState } from "react";

type Mode = "auto" | "direct" | "remux" | "transcode";
type Page = "overview" | "library" | "devices" | "settings" | "logs";
type SettingTab = "general" | "service" | "playback" | "advanced";
type LogTone = "info" | "success" | "warning" | "error";

type DesktopStatus = {
  port: number;
  address: string;
  serviceRunning: boolean;
  serviceEnabled: boolean;
  mediaCount: number;
  sharedRoot?: string;
  forceMode?: Exclude<Mode, "auto">;
};

type PairedDevice = {
  deviceId: string;
  name: string;
  createdAtMs: number;
  lastOnlineAtMs: number;
  revoked: boolean;
  revokedAtMs?: number;
};

type MediaInfo = {
  id: string;
  path: string;
  fileName: string;
  container: string;
  videoCodec?: string;
  audioCodec?: string;
  width?: number;
  height?: number;
};

type ActivityLog = {
  id: number;
  time: Date;
  message: string;
  tone: LogTone;
};

type IconName = "home" | "folder" | "tv" | "settings" | "file" | "plus" | "refresh" | "film" | "series" | "check" | "chevron" | "search" | "more";

const iconUrl = new URL("../src-tauri/icons/icon.svg", import.meta.url).href;

const initialStatus: DesktopStatus = {
  port: 9988,
  address: "正在启动",
  serviceRunning: false,
  serviceEnabled: true,
  mediaCount: 0,
};

const pageMeta: Record<Page, { title: string; icon: IconName }> = {
  overview: { title: "总览", icon: "home" },
  library: { title: "媒体库", icon: "folder" },
  devices: { title: "设备", icon: "tv" },
  settings: { title: "设置", icon: "settings" },
  logs: { title: "日志", icon: "file" },
};

const modeLabels: Record<Mode, string> = {
  auto: "自动",
  direct: "Direct",
  remux: "Remux",
  transcode: "Transcode",
};

export function App() {
  const [page, setPage] = useState<Page>("overview");
  const [settingsTab, setSettingsTab] = useState<SettingTab>("general");
  const [mode, setMode] = useState<Mode>("auto");
  const [status, setStatus] = useState(initialStatus);
  const [media, setMedia] = useState<MediaInfo[]>([]);
  const [devices, setDevices] = useState<PairedDevice[]>([]);
  const [directory, setDirectory] = useState("");
  const [libraryName, setLibraryName] = useState("媒体");
  const [libraryType, setLibraryType] = useState("电影");
  const [pendingName, setPendingName] = useState("媒体");
  const [pendingPath, setPendingPath] = useState("");
  const [pendingType, setPendingType] = useState("电影");
  const [librarySearch, setLibrarySearch] = useState("");
  const [busy, setBusy] = useState(false);
  const [serviceBusy, setServiceBusy] = useState(false);
  const [loadingData, setLoadingData] = useState(true);
  const [toast, setToast] = useState("");
  const [preferences, setPreferences] = useState({
    launchAtLogin: true,
    trayIcon: true,
    keepRunning: true,
    autoUpdate: true,
    discovery: true,
    autoStartService: true,
    preferDirect: true,
    autoTranscode: true,
    transcodeQuality: "自动",
    logLevel: "信息",
    autoCleanCache: true,
  });
  const [activity, setActivity] = useState<ActivityLog[]>([
    { id: Date.now(), time: new Date(), message: "正在连接本地核心服务。", tone: "info" },
  ]);
  const dialogRef = useRef<HTMLDialogElement>(null);
  const deleteDialogRef = useRef<HTMLDialogElement>(null);
  const [deviceToDelete, setDeviceToDelete] = useState<PairedDevice | null>(null);
  const toastTimer = useRef<number | undefined>(undefined);
  const startedAt = useRef(Date.now());

  const activeDevices = devices.filter((device) => !device.revoked);
  const onlineDevices = activeDevices.filter((device) => Date.now() - device.lastOnlineAtMs < 5 * 60_000);
  const primaryDevice = activeDevices[0] ?? devices[0];
  const endpoint = status.address.includes(":") ? status.address : "127.0.0.1:" + status.port;
  const searchText = [libraryName, directory, libraryType].join(" ").toLocaleLowerCase();
  const directoryVisible = Boolean(directory) && searchText.includes(librarySearch.trim().toLocaleLowerCase());
  const uptime = useMemo(() => formatUptime(Date.now() - startedAt.current), [status]);

  useEffect(() => {
    void refreshAll();
    const timer = window.setInterval(() => void refreshStatus(false), 2_000);
    return () => {
      window.clearInterval(timer);
      if (toastTimer.current) window.clearTimeout(toastTimer.current);
    };
  }, []);

  function showToast(message: string) {
    setToast(message);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(""), 2_200);
  }

  function addLog(message: string, tone: LogTone = "info") {
    setActivity((items) => [
      { id: Date.now() + Math.random(), time: new Date(), message, tone },
      ...items,
    ].slice(0, 80));
  }

  function navigateTo(next: Page) {
    if (next === page) return;
    setPage(next);
  }

  async function refreshAll() {
    setLoadingData(true);
    await refreshStatus(false);
    try {
      const [items, paired] = await Promise.all([
        invoke<MediaInfo[]>("desktop_media"),
        invoke<PairedDevice[]>("paired_devices"),
      ]);
      setMedia(items);
      setDevices(paired);
      addLog("本地状态已同步。", "success");
    } catch (error) {
      addLog("读取本地状态失败：" + String(error), "error");
    } finally {
      setLoadingData(false);
    }
  }

  async function refreshStatus(writeLog = true) {
    try {
      const next = await invoke<DesktopStatus>("desktop_status");
      setStatus(next);
      if (next.sharedRoot) {
        setDirectory(next.sharedRoot);
        setPendingPath(next.sharedRoot);
      }
      setMode(next.forceMode ?? "auto");
      if (writeLog) addLog(next.serviceRunning ? "核心服务运行正常。" : "核心服务仍在启动。", next.serviceRunning ? "success" : "warning");
    } catch (error) {
      addLog("读取服务状态失败：" + String(error), "error");
    }
  }

  function openFolderDialog() {
    setPendingName(libraryName);
    setPendingType(libraryType);
    setPendingPath(directory);
    dialogRef.current?.showModal();
  }

  async function selectPendingDirectory() {
    try {
      const selected = await open({ directory: true, multiple: false });
      if (typeof selected === "string") setPendingPath(selected);
    } catch (error) {
      addLog("无法打开目录选择器：" + String(error), "error");
    }
  }

  async function addFolder() {
    if (!pendingPath) {
      showToast("请选择媒体目录");
      return;
    }
    setLibraryName(pendingName.trim() || "媒体");
    setLibraryType(pendingType);
    setDirectory(pendingPath);
    dialogRef.current?.close();
    await scan(pendingPath);
  }

  async function scan(path = directory) {
    if (!path) {
      openFolderDialog();
      return;
    }
    setBusy(true);
    addLog("开始扫描 " + path + "。");
    try {
      const items = await invoke<MediaInfo[]>("scan_directory", { path });
      setMedia(items);
      await refreshStatus(false);
      addLog("扫描完成：识别 " + items.length + " 个媒体文件。", "success");
      showToast("扫描完成");
    } catch (error) {
      addLog("扫描失败：" + String(error), "error");
      showToast("扫描失败");
    } finally {
      setBusy(false);
    }
  }

  async function changeMode(next: Mode) {
    try {
      await invoke("set_force_mode", { mode: next === "auto" ? null : next });
      setMode(next);
      addLog("播放策略已切换为 " + modeLabels[next] + "。", next === "auto" ? "success" : "warning");
    } catch (error) {
      addLog("切换播放策略失败：" + String(error), "error");
    }
  }

  async function revokeDevice(device: PairedDevice) {
    try {
      await invoke("revoke_device", { deviceId: device.deviceId });
      addLog("已撤销 " + device.name + " 的授权。", "warning");
      showToast("设备授权已撤销");
      setDevices(await invoke<PairedDevice[]>("paired_devices"));
    } catch (error) {
      addLog("撤销设备失败：" + String(error), "error");
    }
  }

  function confirmDeleteDevice(device: PairedDevice) {
    setDeviceToDelete(device);
    deleteDialogRef.current?.showModal();
  }

  async function deleteDevice() {
    if (!deviceToDelete) return;
    const device = deviceToDelete;
    try {
      await invoke("delete_revoked_device", { deviceId: device.deviceId });
      deleteDialogRef.current?.close();
      setDeviceToDelete(null);
      setDevices(await invoke<PairedDevice[]>("paired_devices"));
      addLog("已删除 " + device.name + " 的设备记录。", "warning");
      showToast("设备记录已删除");
    } catch (error) {
      addLog("删除设备失败：" + String(error), "error");
    }
  }

  async function toggleService(enabled: boolean) {
    setServiceBusy(true);
    try {
      await invoke("set_service_enabled", { enabled });
      await refreshStatus(false);
      addLog(enabled ? "媒体服务已开启。" : "媒体服务已关闭。", enabled ? "success" : "warning");
      showToast(enabled ? "服务已开启" : "服务已关闭");
    } catch (error) {
      addLog((enabled ? "开启" : "关闭") + "服务失败：" + String(error), "error");
      showToast(enabled ? "服务开启失败" : "服务关闭失败");
    } finally {
      setServiceBusy(false);
    }
  }

  function exportLogs() {
    const content = activity.slice().reverse().map((entry) => entry.time.toLocaleString() + "  " + entry.message).join("\n");
    const url = URL.createObjectURL(new Blob([content], { type: "text/plain;charset=utf-8" }));
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = "lantern-" + new Date().toISOString().slice(0, 10) + ".log";
    anchor.click();
    URL.revokeObjectURL(url);
    showToast("日志已导出");
  }

  function renderHeaderAction() {
    if (page === "overview") return <button className="button secondary" onClick={() => void scan()} disabled={busy}><Icon name="refresh" />{busy ? "扫描中" : "扫描"}</button>;
    if (page === "library") return <button className="button primary" onClick={openFolderDialog}><Icon name="plus" />添加目录</button>;
    if (page === "devices") return <button className="button secondary" onClick={() => void refreshAll()} disabled={loadingData}><Icon name="refresh" />发现设备</button>;
    if (page === "settings") return <button className="button primary" onClick={() => showToast("设置已保存")}>保存</button>;
    return <button className="button secondary" onClick={exportLogs}>导出</button>;
  }

  return (
    <main className="pc-shell">
      <aside className="pc-sidebar">
        <div className="app-brand"><img src={iconUrl} alt="" /><strong>LANtern</strong></div>
        <nav className="pc-nav" aria-label="PC 主导航">
          {(Object.keys(pageMeta) as Page[]).map((item) => (
            <button className={page === item ? "pc-nav-item active" : "pc-nav-item"} type="button" key={item} onClick={() => navigateTo(item)} aria-current={page === item ? "page" : undefined}>
              <Icon name={pageMeta[item].icon} />{pageMeta[item].title}
            </button>
          ))}
        </nav>
        <div className="service-state"><i className={status.serviceRunning ? "" : status.serviceEnabled ? "pending" : "off"} /><span>{status.serviceRunning ? "服务正常" : status.serviceEnabled ? "服务启动中" : "服务已关闭"}</span></div>
      </aside>

      <div className="pc-main">
        <header className="pc-header">
          <h1>{pageMeta[page].title}</h1>
          <div className="pc-header-actions">{renderHeaderAction()}</div>
        </header>

        <div className="pc-content">
          {page === "overview" && (
            <section className="pc-page active">
              <section className={status.serviceRunning ? "status-summary" : status.serviceEnabled ? "status-summary pending" : "status-summary off"}>
                <div className="status-main"><span className="status-dot" /><div><h2>{status.serviceRunning ? "媒体服务正常" : status.serviceEnabled ? "媒体服务正在启动" : "媒体服务已关闭"}</h2><p>{status.serviceRunning ? endpoint + " · 局域网可访问" : status.serviceEnabled ? "等待服务就绪" : "开启服务后允许电视访问媒体库"}</p></div></div>
                <dl>
                  <div><dt>运行时间</dt><dd>{uptime.value} <small>{uptime.unit}</small></dd></div>
                  <div><dt>媒体项目</dt><dd>{loadingData ? "—" : media.length || status.mediaCount}</dd></div>
                  <div><dt>在线设备</dt><dd>{loadingData ? "—" : onlineDevices.length}</dd></div>
                  <div><dt>当前带宽</dt><dd>— <small>Mbps</small></dd></div>
                </dl>
              </section>

              <div className="overview-grid">
                <section className="panel library-panel">
                  <div className="section-header"><div><h2>媒体库</h2><p>{directory ? "1 个目录 · " + media.length + " 个项目" : "尚未添加目录"}</p></div><button className="text-button" type="button" onClick={openFolderDialog}><Icon name="plus" />添加目录</button></div>
                  {directory ? (
                    <button className="list-row rich" type="button" onClick={() => navigateTo("library")}>
                      <span className={libraryType === "剧集" ? "row-icon purple" : "row-icon"}><Icon name={libraryType === "剧集" ? "series" : "film"} /></span>
                      <span><strong>{libraryName}</strong><small title={directory}>{directory}</small></span>
                      <span className="row-detail"><strong>{media.length}</strong><small>个项目</small></span>
                      <span className="synced"><Icon name="check" />已同步</span><Icon name="chevron" />
                    </button>
                  ) : (
                    <button className="list-row empty-list" type="button" onClick={openFolderDialog}><span className="row-icon"><Icon name="folder" /></span><span><strong>添加媒体目录</strong><small>选择电影或剧集所在的文件夹</small></span><Icon name="chevron" /></button>
                  )}
                  <div className="panel-action"><button className="button secondary" type="button" onClick={() => void scan()} disabled={busy}><Icon name="refresh" />{busy ? "扫描中" : "重新扫描"}</button><button className="text-button" type="button" onClick={() => navigateTo("library")}>管理媒体库</button></div>
                </section>

                <section className="panel device-panel">
                  <div className="section-header"><div><h2>设备</h2><p>{onlineDevices.length} 台在线</p></div><button className="text-button" type="button" onClick={() => navigateTo("devices")}>管理</button></div>
                  {primaryDevice ? (
                    <>
                      <button className="device-row" type="button" onClick={() => navigateTo("devices")}><span className="device-icon large"><Icon name="tv" /></span><span><strong>{primaryDevice.name}</strong><small>{primaryDevice.revoked ? "授权已撤销" : "最近在线 · " + formatDate(primaryDevice.lastOnlineAtMs)}</small></span><span className={primaryDevice.revoked ? "offline" : "online"}>{primaryDevice.revoked ? "已撤销" : "已授权"}</span></button>
                      <div className="capability-chips"><span>能力快照</span><span>自动规划</span><span>安全回退</span></div>
                    </>
                  ) : (
                    <button className="device-row" type="button" onClick={() => navigateTo("devices")}><span className="device-icon large"><Icon name="tv" /></span><span><strong>尚无设备</strong><small>在 TV 端连接此电脑</small></span><Icon name="chevron" /></button>
                  )}
                  <div className="session-row"><span>当前播放</span><strong>无活动播放</strong></div>
                </section>
              </div>

              <section className="activity-panel">
                <div className="section-header"><h2>最近活动</h2><button className="text-button" type="button" onClick={() => navigateTo("logs")}>全部日志</button></div>
                {activity.slice(0, 2).map((entry) => <div className="activity-row" key={entry.id}><span className={entry.tone === "success" ? "activity-icon success" : "activity-icon"}><Icon name={entry.tone === "success" ? "check" : "file"} /></span><div><strong>{activityTitle(entry)}</strong><small>{entry.message}</small></div><time>{formatTime(entry.time)}</time></div>)}
              </section>
            </section>
          )}

          {page === "library" && (
            <section className="pc-page active">
              <section className="table-panel">
                <div className="search"><Icon name="search" /><input aria-label="搜索媒体库" placeholder="搜索" value={librarySearch} onChange={(event) => setLibrarySearch(event.target.value)} /></div>
                <table>
                  <thead><tr><th>目录</th><th>类型</th><th>项目</th><th>状态</th><th /></tr></thead>
                  <tbody>
                    {directoryVisible ? <tr><td><strong>{libraryName}</strong><small title={directory}>{directory}</small></td><td>{libraryType}</td><td>{media.length}</td><td><span className="synced"><Icon name="check" />已同步</span></td><td><button className="icon-button" type="button" aria-label={libraryName + "目录操作"} onClick={openFolderDialog}><Icon name="more" /></button></td></tr> : <tr><td className="empty-table" colSpan={5}>{directory ? "没有匹配的目录" : "尚未添加媒体目录"}</td></tr>}
                  </tbody>
                </table>
              </section>
            </section>
          )}

          {page === "devices" && (
            <section className="pc-page active device-list-page">
              {devices.length === 0 ? <section className="device-detail empty-detail"><span className="device-icon large"><Icon name="tv" /></span><h2>尚未发现设备</h2><p>打开 LANtern TV 并连接此电脑，设备会显示在这里。</p></section> : devices.map((device) => (
                <section className="device-detail" key={device.deviceId}>
                  <div className="device-title"><span className="device-icon large"><Icon name="tv" /></span><div><h2>{device.name}</h2><p>{device.deviceId}</p></div><span className={device.revoked ? "offline" : "online"}>{device.revoked ? "已撤销" : "已授权"}</span></div>
                  <dl className="details"><div><dt>首次授权</dt><dd>{formatDate(device.createdAtMs)}</dd></div><div><dt>最近在线</dt><dd>{formatDate(device.lastOnlineAtMs)}</dd></div><div><dt>访问状态</dt><dd>{device.revoked ? "授权已撤销，可删除设备记录" : "可访问媒体和播放接口"}</dd></div><div><dt>连接安全</dt><dd>Bearer Token · SHA-256 哈希保存</dd></div></dl>
                  <div className="device-detail-footer">{device.revoked ? <button className="button danger" type="button" onClick={() => confirmDeleteDevice(device)}>删除设备</button> : <button className="button danger" type="button" onClick={() => void revokeDevice(device)}>撤销授权</button>}</div>
                </section>
              ))}
            </section>
          )}

          {page === "settings" && (
            <section className="pc-page active">
              <div className="settings-layout">
                <nav className="settings-nav" aria-label="设置分类">
                  <button className={settingsTab === "general" ? "active" : ""} type="button" onClick={() => setSettingsTab("general")}>基础设置</button>
                  <button className={settingsTab === "service" ? "active" : ""} type="button" onClick={() => setSettingsTab("service")}>服务与网络</button>
                  <button className={settingsTab === "playback" ? "active" : ""} type="button" onClick={() => setSettingsTab("playback")}>播放与转码</button>
                  <button className={settingsTab === "advanced" ? "active" : ""} type="button" onClick={() => setSettingsTab("advanced")}>高级设置</button>
                </nav>
                <section className="settings-panel">
                  <SettingsGroup active={settingsTab === "general"} title="基础设置" description="应用启动和窗口行为">
                    <ToggleRow title="开机启动" description="登录系统后启动媒体服务" checked={preferences.launchAtLogin} onChange={(value) => setPreferences({ ...preferences, launchAtLogin: value })} />
                    <ToggleRow title="显示系统托盘图标" description="从托盘快速打开或退出" checked={preferences.trayIcon} onChange={(value) => setPreferences({ ...preferences, trayIcon: value })} />
                    <ToggleRow title="关闭窗口后继续运行" description="关闭主窗口时保留后台服务" checked={preferences.keepRunning} onChange={(value) => setPreferences({ ...preferences, keepRunning: value })} />
                    <ToggleRow title="自动检查更新" description="有新版本时在应用内提示" checked={preferences.autoUpdate} onChange={(value) => setPreferences({ ...preferences, autoUpdate: value })} />
                  </SettingsGroup>
                  <SettingsGroup active={settingsTab === "service"} title="服务与网络" description="局域网访问和设备发现">
                    <ToggleRow title="媒体服务" description={status.serviceRunning ? "服务正在运行，电视可连接此电脑" : status.serviceEnabled ? "服务正在启动" : "服务已关闭，电视无法访问媒体库"} checked={status.serviceEnabled} disabled={serviceBusy} onChange={(value) => void toggleService(value)} />
                    <label className="setting-row"><span><strong>服务端口</strong><small>电视端通过此端口连接</small></span><input className="number-input" type="number" value={status.port} readOnly /></label>
                    <label className="setting-row"><span><strong>监听地址</strong><small>允许所有局域网地址访问</small></span><select value="0.0.0.0" disabled><option>0.0.0.0</option></select></label>
                    <ToggleRow title="设备自动发现" description="允许电视自动发现此服务器" checked={preferences.discovery} onChange={(value) => setPreferences({ ...preferences, discovery: value })} />
                    <ToggleRow title="服务自动启动" description="打开 LANtern 时启动服务" checked={preferences.autoStartService} onChange={(value) => setPreferences({ ...preferences, autoStartService: value })} />
                  </SettingsGroup>
                  <SettingsGroup active={settingsTab === "playback"} title="播放与转码" description="选择播放策略和临时文件位置">
                    <label className="setting-row"><span><strong>播放策略</strong><small>自动模式会根据终端能力生成计划</small></span><select value={mode} onChange={(event) => void changeMode(event.target.value as Mode)}>{(Object.keys(modeLabels) as Mode[]).map((item) => <option key={item} value={item}>{modeLabels[item]}</option>)}</select></label>
                    <ToggleRow title="优先直接播放" description="设备支持时不进行转码" checked={preferences.preferDirect} onChange={(value) => setPreferences({ ...preferences, preferDirect: value })} />
                    <ToggleRow title="自动转码" description="格式不兼容时自动转换" checked={preferences.autoTranscode} onChange={(value) => setPreferences({ ...preferences, autoTranscode: value })} />
                    <label className="setting-row"><span><strong>转码质量</strong><small>平衡画质和服务器性能</small></span><select value={preferences.transcodeQuality} onChange={(event) => setPreferences({ ...preferences, transcodeQuality: event.target.value })}><option>自动</option><option>高质量</option><option>节省带宽</option></select></label>
                    <label className="setting-row"><span><strong>临时目录</strong><small>使用应用内置转码目录</small></span><button className="button secondary" type="button" onClick={() => showToast("当前使用内置临时目录")}>更改</button></label>
                  </SettingsGroup>
                  <SettingsGroup active={settingsTab === "advanced"} title="高级设置" description="日志、缓存和诊断">
                    <label className="setting-row"><span><strong>日志级别</strong><small>仅在排查问题时使用详细日志</small></span><select value={preferences.logLevel} onChange={(event) => setPreferences({ ...preferences, logLevel: event.target.value })}><option>信息</option><option>详细</option><option>错误</option></select></label>
                    <label className="setting-row"><span><strong>缓存目录</strong><small>由应用数据目录自动管理</small></span><button className="button secondary" type="button" onClick={() => showToast("缓存目录由应用自动管理")}>更改</button></label>
                    <ToggleRow title="自动清理缓存" description="每周清理未使用的临时文件" checked={preferences.autoCleanCache} onChange={(value) => setPreferences({ ...preferences, autoCleanCache: value })} />
                    <label className="setting-row"><span><strong>诊断信息</strong><small>导出配置、日志和设备能力</small></span><button className="button secondary" type="button" onClick={exportLogs}>导出</button></label>
                  </SettingsGroup>
                </section>
              </div>
            </section>
          )}

          {page === "logs" && <section className="pc-page active"><section className="logs">{activity.length === 0 ? <p><time>—</time><span>暂无日志。</span></p> : activity.map((entry) => <p key={entry.id}><time>{formatTime(entry.time, true)}</time><span>{entry.message}</span></p>)}</section></section>}
        </div>
      </div>

      <dialog ref={dialogRef}>
        <form className="dialog-card" onSubmit={(event) => { event.preventDefault(); void addFolder(); }}>
          <div className="dialog-heading"><h2>添加媒体目录</h2><button className="icon-button" type="button" onClick={() => dialogRef.current?.close()} aria-label="关闭">×</button></div>
          <label>名称<input value={pendingName} onChange={(event) => setPendingName(event.target.value)} /></label>
          <label>路径<div className="path-input"><input value={pendingPath} onChange={(event) => setPendingPath(event.target.value)} placeholder="选择媒体目录" /><button type="button" onClick={() => void selectPendingDirectory()}>选择</button></div></label>
          <fieldset><legend>类型</legend><label><input type="radio" name="media-type" checked={pendingType === "电影"} onChange={() => setPendingType("电影")} />电影</label><label><input type="radio" name="media-type" checked={pendingType === "剧集"} onChange={() => setPendingType("剧集")} />剧集</label></fieldset>
          <div className="dialog-actions"><button className="button secondary" type="button" onClick={() => dialogRef.current?.close()}>取消</button><button className="button primary" type="submit">添加并扫描</button></div>
        </form>
      </dialog>

      <dialog ref={deleteDialogRef} onClose={() => setDeviceToDelete(null)}>
        <form className="dialog-card confirm-card" onSubmit={(event) => { event.preventDefault(); void deleteDevice(); }}>
          <div className="dialog-heading"><h2>删除设备</h2><button className="icon-button" type="button" onClick={() => deleteDialogRef.current?.close()} aria-label="关闭">×</button></div>
          <p className="dialog-copy">确定删除“{deviceToDelete?.name}”吗？删除后该设备可以重新申请连接，原授权记录无法恢复。</p>
          <div className="dialog-actions"><button className="button secondary" type="button" onClick={() => deleteDialogRef.current?.close()}>取消</button><button className="button danger" type="submit">删除设备</button></div>
        </form>
      </dialog>

      <div className={toast ? "toast show" : "toast"} role="status" aria-live="polite"><Icon name="check" /><span>{toast || "已完成"}</span></div>
    </main>
  );
}

function SettingsGroup({ active, title, description, children }: { active: boolean; title: string; description: string; children: React.ReactNode }) {
  return <div className={active ? "settings-group active" : "settings-group"}><header><h3>{title}</h3><p>{description}</p></header>{children}</div>;
}

function ToggleRow({ title, description, checked, disabled = false, onChange }: { title: string; description: string; checked: boolean; disabled?: boolean; onChange: (checked: boolean) => void }) {
  return <label className={disabled ? "setting-row is-disabled" : "setting-row"}><span><strong>{title}</strong><small>{description}</small></span><span className="switch"><input type="checkbox" checked={checked} disabled={disabled} onChange={(event) => onChange(event.target.checked)} /><i /></span></label>;
}

function activityTitle(entry: ActivityLog) {
  if (entry.message.includes("扫描完成")) return "媒体库扫描完成";
  if (entry.message.includes("设备") || entry.message.includes("授权")) return "设备状态已更新";
  if (entry.tone === "error") return "操作失败";
  return "服务状态更新";
}

function formatTime(date: Date, includeSeconds = false) {
  return date.toLocaleTimeString([], includeSeconds ? { hour: "2-digit", minute: "2-digit", second: "2-digit" } : { hour: "2-digit", minute: "2-digit" });
}

function formatDate(value: number) {
  if (!value) return "从未连接";
  return new Intl.DateTimeFormat("zh-CN", { year: "numeric", month: "numeric", day: "numeric", hour: "2-digit", minute: "2-digit" }).format(new Date(value));
}

function formatUptime(milliseconds: number) {
  const minutes = Math.max(1, Math.floor(milliseconds / 60_000));
  if (minutes < 60) return { value: minutes, unit: "分钟" };
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return { value: hours, unit: "小时" };
  return { value: Math.floor(hours / 24), unit: "天" };
}

function Icon({ name }: { name: IconName }) {
  const paths: Record<IconName, React.ReactNode> = {
    home: <path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1Z" />,
    folder: <path d="M3 6a2 2 0 0 1 2-2h5l2 3h7a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z" />,
    tv: <><rect x="2" y="4" width="20" height="14" rx="2" /><path d="M8 22h8M12 18v4" /></>,
    settings: <><circle cx="12" cy="12" r="3" /><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.9l.1.1-2.8 2.8-.1-.1a1.7 1.7 0 0 0-1.9-.3 1.7 1.7 0 0 0-1 1.6v.2h-4V21a1.7 1.7 0 0 0-1-1.6 1.7 1.7 0 0 0-1.9.3l-.1.1L4.2 17l.1-.1a1.7 1.7 0 0 0 .3-1.9A1.7 1.7 0 0 0 3 14H2.8v-4H3a1.7 1.7 0 0 0 1.6-1 1.7 1.7 0 0 0-.3-1.9L4.2 7 7 4.2l.1.1A1.7 1.7 0 0 0 9 4.6a1.7 1.7 0 0 0 1-1.6v-.2h4V3a1.7 1.7 0 0 0 1 1.6 1.7 1.7 0 0 0 1.9-.3l.1-.1L19.8 7l-.1.1a1.7 1.7 0 0 0-.3 1.9 1.7 1.7 0 0 0 1.6 1h.2v4H21a1.7 1.7 0 0 0-1.6 1Z" /></>,
    file: <><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z" /><path d="M14 2v6h6M8 13h8M8 17h5" /></>,
    plus: <path d="M12 5v14M5 12h14" />,
    refresh: <><path d="M20 6v6h-6M4 18v-6h6" /><path d="M18.5 9A7 7 0 0 0 6.2 6.2L4 8m2 7a7 7 0 0 0 11.8 2.8L20 16" /></>,
    film: <><rect x="3" y="3" width="18" height="18" rx="2" /><path d="M7 3v18M17 3v18M3 8h4M17 8h4M3 16h4M17 16h4" /></>,
    series: <><rect x="3" y="5" width="18" height="15" rx="2" /><path d="m9 2 3 3 3-3M10 10l5 3-5 3Z" /></>,
    check: <path d="m5 12 4 4L19 6" />,
    chevron: <path d="m9 18 6-6-6-6" />,
    search: <><circle cx="11" cy="11" r="7" /><path d="m20 20-4-4" /></>,
    more: <><circle cx="5" cy="12" r="1" /><circle cx="12" cy="12" r="1" /><circle cx="19" cy="12" r="1" /></>,
  };
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>;
}
