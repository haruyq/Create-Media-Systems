#!/usr/bin/env bash
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")" && pwd)
work=${1:?Pass an output directory}
mkdir -p "$work"
case "$(uname -m)" in
    x86_64) arch=x86_64 ;;
    arm64)  arch=aarch64 ;;
    *)      echo "Unsupported macOS arch: $(uname -m)" >&2; exit 1 ;;
esac
out="$work/cms-screen-audio-macos-${arch}"
clang++ -std=c++17 -ObjC++ -fobjc-arc -O2 -Wall -Wextra -mmacosx-version-min=13.0 \
    -o "$out" "$here/screen_audio_macos.mm" \
    -framework Foundation -framework CoreAudio -framework AudioToolbox \
    -framework CoreMedia -framework CoreGraphics -weak_framework ScreenCaptureKit
strip -x "$out"
chmod 755 "$out"
codesign --force --sign - "$out"
deps=$(otool -L "$out" | tail -n +2 | awk '{print $1}')
echo "$deps"
bad=$(echo "$deps" | grep -vE '^(/usr/lib/|/System/Library/)' || true)
if [[ -n $bad ]]; then
    echo "Unexpected dynamic dependency in $out: $bad" >&2
    exit 1
fi
echo "Built $out"
