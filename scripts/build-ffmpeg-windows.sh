#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_ROOT="$ROOT/.build/ffmpeg-windows-x64"
SOURCE_ROOT="$BUILD_ROOT/source"
PREFIX="$BUILD_ROOT/prefix"
RESOURCE_ROOT="$ROOT/apps/desktop/src-tauri/resources"
SOURCE_ARCHIVES="$ROOT/third_party/sources"

FFMPEG_VERSION="9.0.2"
FFMPEG_SHA256="8c3850283eb25fa026482078a04051e0be17347b09ef81a0849bec15a96e002e"
X264_REVISION="b35605ace3ddf7c1a5d67a2eb553f034aef41d55"

rm -rf "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION" "$SOURCE_ROOT/x264" "$PREFIX"
mkdir -p "$SOURCE_ROOT" "$PREFIX" "$RESOURCE_ROOT/ffmpeg" "$RESOURCE_ROOT/licenses" "$SOURCE_ARCHIVES"

FFMPEG_ARCHIVE="$SOURCE_ARCHIVES/ffmpeg-$FFMPEG_VERSION.tar.xz"
if ! echo "$FFMPEG_SHA256  $FFMPEG_ARCHIVE" | sha256sum --check >/dev/null 2>&1; then
  rm -f "$FFMPEG_ARCHIVE" "$FFMPEG_ARCHIVE.part"
  curl --fail --location --retry 3 --output "$FFMPEG_ARCHIVE.part" "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
  mv "$FFMPEG_ARCHIVE.part" "$FFMPEG_ARCHIVE"
fi
echo "$FFMPEG_SHA256  $FFMPEG_ARCHIVE" | sha256sum --check

tar -xf "$FFMPEG_ARCHIVE" -C "$SOURCE_ROOT"
git clone --filter=blob:none https://code.videolan.org/videolan/x264.git "$SOURCE_ROOT/x264"
git -C "$SOURCE_ROOT/x264" checkout --detach "$X264_REVISION"
tar -C "$SOURCE_ROOT" -czf "$SOURCE_ARCHIVES/x264-$X264_REVISION.tar.gz" x264

CPU_COUNT="${NUMBER_OF_PROCESSORS:-2}"
if [[ "${MSYSTEM:-}" != "MINGW64" ]]; then
  echo "This script must run inside an MSYS2 MINGW64 shell." >&2
  exit 1
fi

for tool in gcc g++ ar ranlib nm strings strip windres make nasm pkg-config; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "Required MINGW64 build tool is missing: $tool" >&2
    exit 1
  fi
done

CPU_COUNT="$(nproc 2>/dev/null || echo "$CPU_COUNT")"
pushd "$SOURCE_ROOT/x264"
X264_CONFIGURE=(
  --prefix="$PREFIX"
  --host=x86_64-w64-mingw32
  --enable-static
  --disable-cli
  --disable-opencl
)
./configure "${X264_CONFIGURE[@]}"
make -j"$CPU_COUNT"
make install
popd

FFMPEG_CONFIGURE=(
  --prefix="$PREFIX"
  --arch=x86_64
  --target-os=mingw32
  --cc=gcc
  --cxx=g++
  --ar=ar
  --ranlib=ranlib
  --nm=nm
  --strip=strip
  --windres=windres
  --pkg-config=pkg-config
  --enable-gpl
  --enable-libx264
  --enable-static
  --disable-shared
  --disable-autodetect
  --disable-debug
  --disable-doc
  --disable-ffplay
  --disable-sdl2
  --pkg-config-flags=--static
  --extra-cflags="-I$PREFIX/include"
  --extra-ldflags="-L$PREFIX/lib -static"
)

pushd "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION"
PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" ./configure "${FFMPEG_CONFIGURE[@]}"
make -j"$CPU_COUNT" ffmpeg.exe ffprobe.exe
popd

install -m 755 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/ffmpeg.exe" "$RESOURCE_ROOT/ffmpeg/ffmpeg.exe"
install -m 755 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/ffprobe.exe" "$RESOURCE_ROOT/ffmpeg/ffprobe.exe"
install -m 644 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/COPYING.GPLv2" "$RESOURCE_ROOT/licenses/FFmpeg-GPLv2.txt"
install -m 644 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/LICENSE.md" "$RESOURCE_ROOT/licenses/FFmpeg-LICENSE.md"
install -m 644 "$SOURCE_ROOT/x264/COPYING" "$RESOURCE_ROOT/licenses/x264-GPLv2.txt"

{
  echo "FFmpeg version: $FFMPEG_VERSION"
  echo "FFmpeg source: https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
  echo "FFmpeg source SHA-256: $FFMPEG_SHA256"
  echo "x264 revision: $X264_REVISION"
  echo "x264 source: https://code.videolan.org/videolan/x264.git"
  printf "x264 configure:"
  printf " %q" "${X264_CONFIGURE[@]}"
  echo
  printf "FFmpeg configure:"
  printf " %q" "${FFMPEG_CONFIGURE[@]}"
  echo
  sha256sum "$RESOURCE_ROOT/ffmpeg/ffmpeg.exe" "$RESOURCE_ROOT/ffmpeg/ffprobe.exe"
  sha256sum "$FFMPEG_ARCHIVE" "$SOURCE_ARCHIVES/x264-$X264_REVISION.tar.gz"
} > "$RESOURCE_ROOT/licenses/BUILD-PROVENANCE.txt"

"$RESOURCE_ROOT/ffmpeg/ffmpeg.exe" -version
"$RESOURCE_ROOT/ffmpeg/ffprobe.exe" -version
