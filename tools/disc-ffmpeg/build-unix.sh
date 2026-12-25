#!/usr/bin/env bash
set -euo pipefail

# Builds portable FFmpeg 9.0.2 (cms-dvd1) for Linux (x86_64/aarch64) and macOS (x86_64/aarch64).
# Usage: bash tools/disc-ffmpeg/build-unix.sh <build-dir> [--sources-tar <output.tar.gz>]

here=$(cd -- "$(dirname -- "$0")" && pwd)
work=${1:?Pass a build directory}
shift
sources_tar=""
while [[ $# -gt 0 ]]; do
    case "$1" in
        --sources-tar)
            sources_tar=${2:?Pass a path for --sources-tar}
            shift 2
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

uname_s=$(uname -s)
uname_m=$(uname -m)
case "$uname_s" in
    Linux)  os=linux ;;
    Darwin) os=macos ;;
    *)      echo "Unsupported OS: $uname_s" >&2; exit 1 ;;
esac
case "$uname_m" in
    x86_64|amd64)  arch=x86_64 ;;
    aarch64|arm64) arch=aarch64 ;;
    *)             echo "Unsupported arch: $uname_m" >&2; exit 1 ;;
esac
platform="${os}-${arch}"

if [[ $os == macos ]]; then
    export MACOSX_DEPLOYMENT_TARGET=12.0
    JOBS=${JOBS:-$(sysctl -n hw.ncpu)}
    sha256_check() { shasum -a 256 --check; }
else
    JOBS=${JOBS:-$(nproc)}
    sha256_check() { sha256sum --check; }
fi

mkdir -p "$work"
work=$(cd -- "$work" && pwd)
sources="$work/sources"
prefix="$work/prefix"
mkdir -p "$sources" "$prefix"

fetch() {
    local file=$1 url=$2 sha=$3
    if [[ ! -f "$sources/$file" ]]; then
        curl --fail --location --retry 3 "$url" -o "$sources/$file"
    fi
    (cd "$sources" && echo "$sha  $file" | sha256_check)
}

FFMPEG_VER=9.0.2
FFMPEG_TAG=n9.0.2
FFMPEG_FILE="ffmpeg-${FFMPEG_TAG}.tar.gz"
FFMPEG_SHA="6e374ed621e48faa40639307dff48ba6fe574a509977956d2cce9669b7cc27e9"

DVDCSS_VER=1.6.0
DVDCSS_FILE="libdvdcss-${DVDCSS_VER}.tar.xz"
DVDCSS_SHA="7ea556c846b7bfc32d47b41cae56d1863a6b6d5f706bb162778d6f298490977c"

DVDREAD_VER=7.1.1
DVDREAD_FILE="libdvdread-${DVDREAD_VER}.tar.xz"
DVDREAD_SHA="a0d47876548bec806774bbf8dbf20bb19ba139464383156b32eb8e59915b90a9"

DVDNAV_VER=7.0.0
DVDNAV_FILE="libdvdnav-${DVDNAV_VER}.tar.xz"
DVDNAV_SHA="a2a18f5ad36d133c74bf9106b6445806fa253b09141a46392550394b647b221e"

X264_COMMIT=31e19f92f00c7003fa115047ce50978bc98c3a0d
X264_FILE="x264-${X264_COMMIT}.tar.gz"
X264_SHA="d053c9d86988d6bc78237ca5205865c5ddf99c98ef4cd9927eec8f6d388f6dd9"

NVCODEC_TAG=n12.2.72.0
NVCODEC_FILE="nv-codec-headers-${NVCODEC_TAG}.tar.gz"
NVCODEC_SHA="dbeaec433d93b850714760282f1d0992b1254fc3b5a6cb7d76fc1340a1e47563"

fetch "$FFMPEG_FILE"  "https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/refs/tags/${FFMPEG_TAG}" "$FFMPEG_SHA"
fetch "$DVDCSS_FILE"  "https://download.videolan.org/pub/videolan/libdvdcss/${DVDCSS_VER}/${DVDCSS_FILE}" "$DVDCSS_SHA"
fetch "$DVDREAD_FILE" "https://download.videolan.org/pub/videolan/libdvdread/${DVDREAD_VER}/${DVDREAD_FILE}" "$DVDREAD_SHA"
fetch "$DVDNAV_FILE"  "https://download.videolan.org/pub/videolan/libdvdnav/${DVDNAV_VER}/${DVDNAV_FILE}" "$DVDNAV_SHA"
fetch "$X264_FILE"    "https://codeload.github.com/mirror/x264/tar.gz/${X264_COMMIT}" "$X264_SHA"
fetch "$NVCODEC_FILE" "https://codeload.github.com/FFmpeg/nv-codec-headers/tar.gz/refs/tags/${NVCODEC_TAG}" "$NVCODEC_SHA"

if [[ -n $sources_tar ]]; then
    src_stage="$work/ffmpeg-${FFMPEG_VER}-cms-dvd1-unix-sources"
    rm -rf "$src_stage"
    mkdir -p "$src_stage/sources"
    cp "$sources/$FFMPEG_FILE" "$sources/$DVDCSS_FILE" "$sources/$DVDREAD_FILE" \
       "$sources/$DVDNAV_FILE" "$sources/$X264_FILE" "$sources/$NVCODEC_FILE" \
       "$src_stage/sources/"
    cp "$here/dvd-read-ahead.patch" "$here/build-unix.sh" "$here/README.md" "$src_stage/"
    mkdir -p "$(dirname -- "$sources_tar")"
    tar -czf "$sources_tar" -C "$work" "ffmpeg-${FFMPEG_VER}-cms-dvd1-unix-sources"
    echo "Packed sources: $sources_tar"
fi

# Isolate pkg-config completely so system/Homebrew libraries cannot leak in.
export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"
export PKG_CONFIG_PATH="$prefix/lib/pkgconfig"

cd "$work"

# 1. libdvdcss (shared, bundled alongside ffmpeg/ffprobe)
if [[ ! -d "libdvdcss-${DVDCSS_VER}" ]]; then tar -xf "$sources/$DVDCSS_FILE"; fi
rm -rf build-dvdcss
meson setup build-dvdcss "libdvdcss-${DVDCSS_VER}" \
    --prefix="$prefix" --libdir=lib --buildtype=release --default-library=shared \
    -Denable_docs=false -Denable_examples=false
ninja -C build-dvdcss -j "$JOBS" install

# 2. libdvdread (static, linked against our libdvdcss)
if [[ ! -d "libdvdread-${DVDREAD_VER}" ]]; then tar -xf "$sources/$DVDREAD_FILE"; fi
rm -rf build-dvdread
meson setup build-dvdread "libdvdread-${DVDREAD_VER}" \
    --prefix="$prefix" --libdir=lib --buildtype=release --default-library=static \
    -Dlibdvdcss=enabled -Denable_docs=false
ninja -C build-dvdread -j "$JOBS" install

# 3. libdvdnav (static)
if [[ ! -d "libdvdnav-${DVDNAV_VER}" ]]; then tar -xf "$sources/$DVDNAV_FILE"; fi
rm -rf build-dvdnav
meson setup build-dvdnav "libdvdnav-${DVDNAV_VER}" \
    --prefix="$prefix" --libdir=lib --buildtype=release --default-library=static \
    -Denable_docs=false -Denable_examples=false
ninja -C build-dvdnav -j "$JOBS" install

# 4. x264 (static)
if [[ ! -d "x264-${X264_COMMIT}" ]]; then tar -xf "$sources/$X264_FILE"; fi
rm -rf build-x264
mkdir -p build-x264
(
    cd build-x264
    "../x264-${X264_COMMIT}/configure" \
        --prefix="$prefix" --libdir="$prefix/lib" \
        --enable-static --disable-shared --disable-cli --enable-pic \
        --disable-opencl --disable-lavf --disable-swscale --disable-ffms --disable-gpac --disable-lsmash
    make -j "$JOBS" install-lib-static
)

# 5. nv-codec-headers (Linux x86_64 only, header-only runtime dlopen)
if [[ $platform == linux-x86_64 ]]; then
    if [[ ! -d "nv-codec-headers-${NVCODEC_TAG}" ]]; then tar -xf "$sources/$NVCODEC_FILE"; fi
    make -C "nv-codec-headers-${NVCODEC_TAG}" install PREFIX="$prefix" LIBDIR=lib
fi

# 6. FFmpeg 9.0.2 with dvd-read-ahead.patch
if [[ ! -d "FFmpeg-${FFMPEG_TAG}" ]]; then tar -xf "$sources/$FFMPEG_FILE"; fi
if ! grep -q opt_read_ahead "FFmpeg-${FFMPEG_TAG}/libavformat/dvdvideodec.c"; then
    patch --directory="FFmpeg-${FFMPEG_TAG}" -p1 < "$here/dvd-read-ahead.patch"
fi

extra_cfg=()
extra_ldflags="-L$prefix/lib"
if [[ $platform == linux-x86_64 ]]; then
    extra_cfg+=(--enable-ffnvcodec --enable-nvenc)
fi
if [[ $os == linux ]]; then
    extra_ldflags="$extra_ldflags -Wl,-rpath-link,$prefix/lib"
elif [[ $os == macos ]]; then
    extra_cfg+=(--enable-videotoolbox)
fi

rm -rf ffmpeg-build
mkdir -p ffmpeg-build
(
    cd ffmpeg-build
    "../FFmpeg-${FFMPEG_TAG}/configure" \
        --pkg-config-flags=--static \
        --disable-autodetect --disable-shared --enable-static \
        --disable-doc --disable-debug --disable-ffplay \
        --enable-gpl --enable-version3 \
        --enable-libdvdnav --enable-libdvdread --enable-libx264 --enable-pthreads \
        --extra-cflags="-I$prefix/include" \
        --extra-ldflags="$extra_ldflags" \
        --extra-version=cms-dvd1 \
        "${extra_cfg[@]}"
    make -j "$JOBS" ffmpeg ffprobe
)

package="$work/ffmpeg-${FFMPEG_VER}-cms-dvd1"
rm -rf "$package"
mkdir -p "$package/bin"
cp ffmpeg-build/ffmpeg ffmpeg-build/ffprobe "$package/bin/"

if [[ $os == linux ]]; then
    cp -L "$prefix/lib/libdvdcss.so.2" "$package/bin/libdvdcss.so.2"
    strip "$package/bin/ffmpeg" "$package/bin/ffprobe"
    strip --strip-unneeded "$package/bin/libdvdcss.so.2"
    patchelf --set-rpath '$ORIGIN' --force-rpath "$package/bin/ffmpeg" "$package/bin/ffprobe"
    chmod 755 "$package/bin/ffmpeg" "$package/bin/ffprobe" "$package/bin/libdvdcss.so.2"

    echo "=== Checking Linux dynamic dependencies ==="
    for bin in "$package/bin/ffmpeg" "$package/bin/ffprobe" "$package/bin/libdvdcss.so.2"; do
        echo "--- ldd $bin ---"
        deps=$(ldd "$bin")
        echo "$deps"
        if echo "$deps" | grep -q "not found"; then
            echo "ERROR: Unresolved shared library in $bin" >&2
            exit 1
        fi
        # Ensure only libdvdcss.so.2 and core glibc/gcc runtime libraries are needed.
        bad=$(echo "$deps" | awk '{print $1}' | grep -vE '^(linux-vdso\.so|libdvdcss\.so\.2|libc\.so|libm\.so|libpthread\.so|libdl\.so|librt\.so|libgcc_s\.so|/lib.*/ld-linux)' || true)
        if [[ -n $bad ]]; then
            echo "ERROR: Unexpected dynamic library dependency in $bin: $bad" >&2
            exit 1
        fi
    done
else
    cp -L "$prefix/lib/libdvdcss.2.dylib" "$package/bin/libdvdcss.2.dylib"
    strip -x "$package/bin/ffmpeg" "$package/bin/ffprobe" "$package/bin/libdvdcss.2.dylib"
    install_name_tool -id @loader_path/libdvdcss.2.dylib "$package/bin/libdvdcss.2.dylib"
    for bin in "$package/bin/ffmpeg" "$package/bin/ffprobe"; do
        old_css=$(otool -L "$bin" | awk '/libdvdcss/{print $1}' | head -n 1)
        if [[ -n $old_css ]]; then
            install_name_tool -change "$old_css" @loader_path/libdvdcss.2.dylib "$bin"
        fi
    done
    chmod 755 "$package/bin/ffmpeg" "$package/bin/ffprobe" "$package/bin/libdvdcss.2.dylib"
    codesign --force --sign - "$package/bin/libdvdcss.2.dylib" "$package/bin/ffmpeg" "$package/bin/ffprobe"

    echo "=== Checking macOS dynamic dependencies ==="
    for bin in "$package/bin/ffmpeg" "$package/bin/ffprobe" "$package/bin/libdvdcss.2.dylib"; do
        echo "--- otool -L $bin ---"
        deps=$(otool -L "$bin" | tail -n +2 | awk '{print $1}')
        echo "$deps"
        bad=$(echo "$deps" | grep -vE '^(@loader_path/libdvdcss\.2\.dylib|/usr/lib/|/System/Library/)' || true)
        if [[ -n $bad ]]; then
            echo "ERROR: Non-portable dynamic library dependency in $bin: $bad" >&2
            exit 1
        fi
    done
fi

# Smoke test in an isolated directory (proves self-contained rpath / @loader_path works without $prefix).
smoke="$work/smoke"
rm -rf "$smoke"
mkdir -p "$smoke"
cp "$package"/bin/* "$smoke/"
echo "=== Smoke testing isolated binaries ==="
dvd_help=$("$smoke/ffmpeg" -hide_banner -h demuxer=dvdvideo)
echo "$dvd_help" | grep -q "read_ahead"
echo "$dvd_help" | grep -q "(default true)"
"$smoke/ffmpeg" -hide_banner -v error \
    -f lavfi -i color=s=320x240:r=24:d=1 \
    -f lavfi -i sine=f=440:r=48000:d=1 \
    -c:v libx264 -pix_fmt yuv420p -preset veryfast -c:a ac3 -b:a 192k \
    -f mpegts "$smoke/test.ts"
probe_out=$("$smoke/ffprobe" -v error -show_entries format=duration:stream=codec_type,codec_name -of json "$smoke/test.ts")
echo "$probe_out" | grep -q '"h264"'
echo "$probe_out" | grep -q '"ac3"'
if [[ $os == macos ]]; then
    "$smoke/ffmpeg" -hide_banner -encoders | grep -q "h264_videotoolbox"
    "$smoke/ffmpeg" -hide_banner -h encoder=h264_videotoolbox
    echo "VideoToolbox encoder present"
fi
if [[ $platform == linux-x86_64 ]]; then
    "$smoke/ffmpeg" -hide_banner -encoders | grep -q "h264_nvenc"
    echo "NVENC encoder present"
fi
rm -rf "$smoke"

# Assemble LICENSE, packages manifest, README and patch.
cp "$work/FFmpeg-${FFMPEG_TAG}/COPYING.GPLv3" "$package/LICENSE"
append_license() {
    local label=$1 file=$2
    if [[ -f $file ]]; then
        printf '\n\n%s\n' "$label" >> "$package/LICENSE"
        cat "$file" >> "$package/LICENSE"
    fi
}
append_license "libdvdcss ${DVDCSS_VER} / COPYING" "$work/libdvdcss-${DVDCSS_VER}/COPYING"
append_license "libdvdread ${DVDREAD_VER} / COPYING" "$work/libdvdread-${DVDREAD_VER}/COPYING"
append_license "libdvdnav ${DVDNAV_VER} / COPYING" "$work/libdvdnav-${DVDNAV_VER}/COPYING"
append_license "x264 ${X264_COMMIT} / COPYING" "$work/x264-${X264_COMMIT}/COPYING"
if [[ $platform == linux-x86_64 ]]; then
    append_license "nv-codec-headers ${NVCODEC_TAG} / README" "$work/nv-codec-headers-${NVCODEC_TAG}/README"
fi

{
    echo "platform=${platform}"
    echo "ffmpeg=${FFMPEG_TAG} (cms-dvd1)"
    echo "libdvdcss=${DVDCSS_VER}"
    echo "libdvdread=${DVDREAD_VER}"
    echo "libdvdnav=${DVDNAV_VER}"
    echo "x264=${X264_COMMIT}"
    if [[ $platform == linux-x86_64 ]]; then
        echo "nv-codec-headers=${NVCODEC_TAG}"
    fi
    if [[ $os == macos ]]; then
        echo "macosx_deployment_target=${MACOSX_DEPLOYMENT_TARGET}"
        clang --version | head -n 1
    else
        gcc --version | head -n 1
        ldd --version | head -n 1
    fi
} > "$package/packages.txt"

cp "$here/README.md" "$package/README.txt"
cp "$here/dvd-read-ahead.patch" "$package/"

archive="$work/ffmpeg-${FFMPEG_VER}-cms-dvd1-${platform}.zip"
rm -f "$archive"
(cd "$work" && zip -r -9 "$archive" "ffmpeg-${FFMPEG_VER}-cms-dvd1")
echo "Built $archive"
