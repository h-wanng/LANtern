# LANtern Handoff

## 当前状态

LANtern 是局域网媒体共享 Demo，包含：

- `apps/desktop`：Tauri 2 + React 桌面端，负责共享目录、媒体扫描、播放策略和设备授权管理。
- `apps/tv-android`：Android TV/手机端，负责服务发现、媒体库和 Media3 播放。
- `crates/*`：Rust 协议、媒体探测、播放解析、转码、持久化和 HTTP/WebSocket 服务。

最近版本已经移除六位配对码。TV 首次连接 PC 时自动注册设备，服务端返回随机 bearer token；PC 只保存 SHA-256 token 哈希。

## 鉴权模型

公开接口：

- `GET /api/v1/server`
- `POST /api/v1/devices/register`

其余媒体、播放和 WebSocket 接口要求：

```text
Authorization: Bearer <device-token>
```

设备令牌由 32 字节随机数生成，服务端只持久化 SHA-256 哈希。

桌面端可以撤销设备。撤销会写入 `revoked_device`，阻止该设备再次自动注册；桌面端可以恢复授权，设备恢复后下次连接会获取新令牌。

### 信任边界

无配对码意味着首次注册不需要用户确认。同一局域网内能访问 PC 端口的客户端可能尝试注册，因此当前方案只适合可信 Wi-Fi 和测试环境。HTTP 传输不加密，不应部署到不可信网络。

## 关键接口文件

- 协议模型：`crates/protocol/src/lib.rs`
- HTTP 服务：`crates/media-server/src/lib.rs`
- SQLite 和 token 哈希：`crates/persistence/src/lib.rs`
- TV Retrofit API：`apps/tv-android/app/src/main/java/com/lantern/tv/network/Api.kt`
- TV 连接和会话：`apps/tv-android/app/src/main/java/com/lantern/tv/data/LANternRepository.kt`
- TV 导航：`apps/tv-android/app/src/main/java/com/lantern/tv/MainActivity.kt`
- 桌面命令：`apps/desktop/src-tauri/src/main.rs`
- 桌面界面：`apps/desktop/src/App.tsx`

## 本机开发环境

最低要求：

- Rust stable，桌面 Tauri 当前使用 Rust 1.89 可正常 `cargo check`。
- Node.js 20+
- pnpm 9.15.0
- JDK 17
- Android SDK 35（仅 Android 构建需要）
- Windows 构建需要 Visual Studio C++ Build Tools、WebView2、MSYS2。

前端依赖安装：

```bash
corepack enable
corepack prepare pnpm@9.15.0 --activate
pnpm install --frozen-lockfile
```

## Windows x64 构建

Windows 安装包建议在 Windows 主机或 Windows CI runner 上构建。当前 macOS 主机不作为 Windows Tauri 打包环境。

### 1. MSYS2 MINGW64 依赖

在 MSYS2 MINGW64 shell 中执行：

```bash
pacman -Syu
# 重启 MSYS2 MINGW64 后继续
pacman -S --needed \
  base-devel git curl tar xz pkgconf \
  mingw-w64-x86_64-toolchain \
  mingw-w64-x86_64-yasm
```

### 2. 构建 FFmpeg 和 x264

在仓库根目录执行：

```bash
bash scripts/build-ffmpeg-windows.sh
```

脚本会构建 FFmpeg 9.0.2、固定版本的 x264，并写入：

```text
apps/desktop/src-tauri/resources/ffmpeg/ffmpeg.exe
apps/desktop/src-tauri/resources/ffmpeg/ffprobe.exe
apps/desktop/src-tauri/resources/licenses/
```

如果使用代理，可在 MSYS2 shell 中设置：

```bash
export https_proxy=http://127.0.0.1:7897
export http_proxy=http://127.0.0.1:7897
export all_proxy=socks5://127.0.0.1:7897
```

### 3. 构建 NSIS 安装包

在 PowerShell 中执行：

```powershell
cd C:\path\to\LANtern
pnpm install --frozen-lockfile
pnpm --dir apps/desktop tauri build -- --bundles nsis
```

输出目录：

```text
apps\desktop\src-tauri\target\release\bundle\nsis\
```

通常产物名为：

```text
LANtern Media Share_0.1.0_x64-setup.exe
```

## Android TV 构建

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home
cd apps/tv-android
./gradlew test lint assembleDebug
```

APK：

```text
apps/tv-android/app/build/outputs/apk/debug/app-debug.apk
```

当前已验证 APK SHA-256：

```text
1a858d1df61982a44f4cad85271a4ae8be890337fc2775774aac68b83bbe8a9a
```

## Rust 和桌面验证

```bash
cargo test --workspace
cargo fmt --all -- --check
cargo check --manifest-path apps/desktop/src-tauri/Cargo.toml
pnpm --dir apps/desktop build
```

## 播放功能

TV 播放器支持：

- 遥控器左键：后退 10 秒。
- 遥控器右键：快进 10 秒。
- Media3 快进/后退控制。
- Android 返回键：停止播放并回到媒体库。

播放策略已经改为第一版能力驱动模型：TV 连接后上传带 revision 的解码能力快照，PC 按设备持久化；播放解析结合容器、视频/音频 MIME 和分辨率选择 Direct、Remux、仅音频转码或完整转码。PC 保留完整转码作为 fallback。

当前已支持 HEVC 等终端声明可解码的视频直接播放，并在仅音频不兼容时复制视频、转为 AAC stereo。播放计划携带实际 MIME 和选择原因。profile/level/位深精确匹配、观测 blacklist 和手动兼容性诊断仍待实现。详细规划见：

- `docs/history/2026-12-02-capability-driven-playback.md`

## 设计与历史文档

设计决策和阶段性规划统一记录在 `docs/`，索引见 `docs/README.md`。

## FFmpeg/x264 许可

当前 M0 使用 GPL 路线：FFmpeg 启用 `libx264`，桌面包必须带 GPL 许可证、构建参数、源码来源、校验和以及对应源码或书面源码提供承诺。

x264 本身不需要单独购买商业授权才能完成当前 GPL 发行方式；如果以后要发布闭源商业版本，必须重新评估 FFmpeg/x264 的 GPL 合规和商业授权方案。

## 已知限制

- 自动发现依赖同一局域网、mDNS 和系统网络权限；TV 保留手动输入 IP 作为 fallback。
- macOS DMG release 构建曾受本机 Rust 依赖的 Mach-O `serde_derive`/`phf` 中间产物错误影响；Rust `cargo check` 和前端构建正常。DMG 应在干净环境或 CI 中重新构建。
- 当前免配对码注册是“同一 LAN 首次连接即授权”，不是强身份认证。
- 未完成 Windows 实机安装和遥控器测试，Windows 应先验证防火墙放行 TCP 9988-9998 和 mDNS。

## 接手后的建议顺序

1. 在 Windows CI 或 Windows 主机完成 FFmpeg/x264 构建。
2. 运行 `cargo test --workspace`、Android 构建和 Tauri NSIS 构建。
3. 在真实 Windows + Android TV 网络中验证 mDNS、手动 IP、首次授权、撤销和恢复授权。
4. 如需更强安全性，增加 PC 端“允许此设备”确认或改用 TLS/公钥设备身份。
