#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
APK=${1:-"$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"}

if [[ "$APK" == http://* || "$APK" == https://* ]]; then
    command -v axel >/dev/null
    mkdir -p "$ROOT_DIR/artifacts"
    axel -n 8 -o "$ROOT_DIR/artifacts/vlm-stage1-poc.apk" "$APK"
    APK="$ROOT_DIR/artifacts/vlm-stage1-poc.apk"
fi

if [[ ! -f "$APK" ]]; then
    printf 'Signed APK not found: %s\n' "$APK" >&2
    exit 1
fi

adb shell mkdir -p /sdcard/vlm/profiling
adb push "$APK" /sdcard/vlm/vlm-stage1-poc.apk
adb shell cmd notification post -S bigtext -t "VLM Stage 1" "vlm-stage1-apk" "Signed APK is ready in /sdcard/vlm/vlm-stage1-poc.apk. Install it manually."
printf 'APK pushed to /sdcard/vlm/vlm-stage1-poc.apk\n'
