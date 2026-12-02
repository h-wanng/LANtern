# FFmpeg injection point

This file keeps the resource directory visible to Tauri's build-time glob.
Runtime binaries are intentionally excluded from Git because they are large
generated artifacts. Run `scripts/build-ffmpeg-macos.sh` or
`scripts/build-ffmpeg-windows.sh` before packaging. Packaging CI must place
reviewed `ffmpeg` and `ffprobe` executables here. The application refuses to
start its media service when either executable is absent or fails `-version`.

