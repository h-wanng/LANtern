#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_ROOT="$ROOT/.build/ffmpeg-macos-arm64"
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
if ! echo "$FFMPEG_SHA256  $FFMPEG_ARCHIVE" | shasum -a 256 --check >/dev/null 2>&1; then
  rm -f "$FFMPEG_ARCHIVE" "$FFMPEG_ARCHIVE.part"
  CURL_ARGS=(--fail --location --retry 3 --output "$FFMPEG_ARCHIVE.part")
  curl "${CURL_ARGS[@]}" "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
  mv "$FFMPEG_ARCHIVE.part" "$FFMPEG_ARCHIVE"
fi
echo "$FFMPEG_SHA256  $FFMPEG_ARCHIVE" | shasum -a 256 --check

tar -xf "$FFMPEG_ARCHIVE" -C "$SOURCE_ROOT"
git clone --filter=blob:none https://code.videolan.org/videolan/x264.git "$SOURCE_ROOT/x264"
git -C "$SOURCE_ROOT/x264" checkout --detach "$X264_REVISION"
tar -C "$SOURCE_ROOT" -czf "$SOURCE_ARCHIVES/x264-$X264_REVISION.tar.gz" x264

CPU_COUNT="$(sysctl -n hw.logicalcpu)"

pushd "$SOURCE_ROOT/x264"
X264_CONFIGURE=(
  --prefix="$PREFIX"
  --host=aarch64-apple-darwin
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
  --arch=arm64
  --cc=clang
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
  --extra-ldflags="-L$PREFIX/lib"
)

pushd "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION"
PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" ./configure "${FFMPEG_CONFIGURE[@]}"
make -j"$CPU_COUNT" ffmpeg ffprobe
popd

install -m 755 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/ffmpeg" "$RESOURCE_ROOT/ffmpeg/ffmpeg"
install -m 755 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/ffprobe" "$RESOURCE_ROOT/ffmpeg/ffprobe"
install -m 644 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/COPYING.GPLv2" "$RESOURCE_ROOT/licenses/FFmpeg-GPLv2.txt"
install -m 644 "$SOURCE_ROOT/ffmpeg-$FFMPEG_VERSION/LICENSE.md" "$RESOURCE_ROOT/licenses/FFmpeg-LICENSE.md"
install -m 644 "$SOURCE_ROOT/x264/COPYING" "$RESOURCE_ROOT/licenses/x264-GPLv2.txt"

{
  echo "FFmpeg version: $FFMPEG_VERSION"
  echo "FFmpeg source: https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
  echo "FFmpeg source SHA-256: $FFMPEG_SHA256"
  echo "x264 revision: $X264_REVISION"
  echo "x264 source: https://code.videolan.org/videolan/x264.git"
  printf "FFmpeg configure:"
  printf " %q" "${FFMPEG_CONFIGURE[@]}"
  echo
  echo
  echo "Bundled binaries:"
  shasum -a 256 "$RESOURCE_ROOT/ffmpeg/ffmpeg" "$RESOURCE_ROOT/ffmpeg/ffprobe"
  echo
  echo "Corresponding source archives:"
  shasum -a 256 "$FFMPEG_ARCHIVE" "$SOURCE_ARCHIVES/x264-$X264_REVISION.tar.gz"
} > "$RESOURCE_ROOT/licenses/BUILD-PROVENANCE.txt"

"$RESOURCE_ROOT/ffmpeg/ffmpeg" -version | sed -n '1,5p'
"$RESOURCE_ROOT/ffmpeg/ffprobe" -version | sed -n '1,3p'

if otool -L "$RESOURCE_ROOT/ffmpeg/ffmpeg" | grep -q /opt/homebrew; then
  echo "ffmpeg unexpectedly links Homebrew libraries" >&2
  exit 1
fi
if otool -L "$RESOURCE_ROOT/ffmpeg/ffprobe" | grep -q /opt/homebrew; then
  echo "ffprobe unexpectedly links Homebrew libraries" >&2
  exit 1
fi

