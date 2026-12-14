#!/usr/bin/env bash
set -euo pipefail
APK="app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$APK" ]]; then
  echo "ERROR: APK not found at $APK"
  exit 1
fi
ls -lh "$APK"
echo "--- Native engine binaries inside APK ---"
unzip -l "$APK" | grep libnetengine.so
echo "--- APK Signature Verification ---"
/opt/android-sdk/build-tools/35.0.0/apksigner verify --verbose "$APK" | head -n 12
