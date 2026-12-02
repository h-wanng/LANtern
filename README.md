# LANtern Media Share

LAN-only media sharing demo for Windows x64, Apple Silicon macOS, and Android TV 9+.

## Repository layout

- `apps/desktop`: Tauri 2 + React control surface.
- `apps/tv-android`: Android TV client using Compose, Hilt, Retrofit, and Media3.
- `crates/*`: reusable Rust server, media, persistence, and discovery modules.
- `protocol`: stable HTTP and WebSocket contract.
- `fixtures`: local test-media manifest. Media binaries are intentionally not committed.

## Development

1. Install Rust stable, Node 20+, pnpm 9, JDK 17, and Android SDK 35.
2. Put reviewed GPL `ffmpeg` and `ffprobe` builds with libx264 under the platform-specific Tauri resource path described in `apps/desktop/src-tauri/resources/README.md`.
3. Run `cargo test --workspace`.
4. Run `pnpm install && pnpm desktop:dev`.
5. From `apps/tv-android`, run `./gradlew assembleDebug` after generating or installing the Gradle wrapper.

The repository does not include third-party FFmpeg executables, signing credentials, or generated Gradle wrapper binaries.

## Packaging license policy

M0 uses the GPL route for FFmpeg with libx264. Desktop packaging must include
the GPL license, exact configure line, binary checksums, upstream provenance,
and the corresponding source code or a compliant written source offer.
LANtern invokes FFmpeg as a separate process and never links media bytes through
Tauri IPC. CI intentionally fails packaging until the reviewed binaries and
their compliance material are supplied.

