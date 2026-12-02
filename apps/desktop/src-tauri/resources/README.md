# Runtime resources

CI must place fixed, reviewed GPL builds with libx264 here before packaging:

- `ffmpeg/ffmpeg` and `ffmpeg/ffprobe` for macOS ARM64.
- `ffmpeg/ffmpeg.exe` and `ffmpeg/ffprobe.exe` for Windows x64.
- `licenses/FFmpeg-LICENSE.txt`, `licenses/x264-LICENSE.txt`, corresponding
  source or written offer, build provenance, configure flags, and checksums.

Do not silently fall back to the system `PATH`. Startup integration must run both binaries with `-version` and block the service with a diagnostic if validation fails.

M0 intentionally uses the GPL distribution route. Do not label this build as
LGPL and do not package binaries without the matching compliance material.

