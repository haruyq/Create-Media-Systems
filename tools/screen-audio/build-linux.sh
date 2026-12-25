#!/usr/bin/env bash
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")" && pwd)
work=${1:?Pass an output directory}
mkdir -p "$work"
case "$(uname -m)" in
    x86_64|amd64)  arch=x86_64 ;;
    aarch64|arm64) arch=aarch64 ;;
    *)             echo "Unsupported Linux arch: $(uname -m)" >&2; exit 1 ;;
esac
out="$work/cms-screen-audio-linux-${arch}"
g++ -std=c++17 -O2 -s -Wall -Wextra -pthread -static-libstdc++ -static-libgcc \
    -o "$out" "$here/screen_audio_linux.cpp" -ldl
chmod 755 "$out"
deps=$(ldd "$out")
echo "$deps"
bad=$(echo "$deps" | awk '{print $1}' | grep -vE '^(linux-vdso\.so|libc\.so|libm\.so|libpthread\.so|libdl\.so|/lib.*/ld-linux)' || true)
if [[ -n $bad ]]; then
    echo "Unexpected dynamic dependency in $out: $bad" >&2
    exit 1
fi
echo "Built $out"
