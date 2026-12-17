#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
LOCAL_DIR="$ROOT_DIR/profiling"
DEVICE_SOURCE=/sdcard/Android/data/com.vlm.voicechanger/files/profiling
DEVICE_TARGET=/sdcard/vlm/profiling

mkdir -p "$LOCAL_DIR"
adb shell mkdir -p "$DEVICE_TARGET"
adb pull "$DEVICE_SOURCE/." "$LOCAL_DIR/"
adb push "$LOCAL_DIR/." "$DEVICE_TARGET/"
printf 'Profiling CSV files exported to %s\n' "$DEVICE_TARGET"
