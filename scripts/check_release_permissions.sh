#!/usr/bin/env bash
# Release permission gate (Maga port, Phase M0).
#
# Tier C (Maga mode) permissions must never reach the release APK: RECEIVE_SMS / READ_SMS get
# a Play Store app rejected. This checks the manifests that release builds merge (src/main and
# src/release). If an APK path is given and `aapt` is on PATH (Android build-tools), it also
# checks the built APK's permissions.
#
# Usage: scripts/check_release_permissions.sh [path/to/app-release.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_SRC="$ROOT/mobile/android/app/src"
FORBIDDEN='android\.permission\.(RECEIVE_SMS|READ_SMS|SEND_SMS)'

echo "=== Release permission gate ==="
manifests=()
for d in "$APP_SRC/main" "$APP_SRC/release"; do
  [[ -f "$d/AndroidManifest.xml" ]] && manifests+=("$d/AndroidManifest.xml")
done

hits="$(grep -nE "$FORBIDDEN" "${manifests[@]}" || true)"
if [[ -n "$hits" ]]; then
  echo "FAIL: Maga-mode permissions in release manifests:" >&2
  echo "$hits" >&2
  exit 1
fi
echo "OK: release manifests declare no SMS permissions."

apk="${1:-}"
if [[ -n "$apk" ]]; then
  if ! command -v aapt >/dev/null 2>&1; then
    echo "ERROR: aapt not on PATH; cannot check $apk" >&2
    exit 2
  fi
  if aapt dump permissions "$apk" | grep -qE "$FORBIDDEN"; then
    echo "FAIL: $apk requests SMS permissions." >&2
    exit 1
  fi
  echo "OK: $apk requests no SMS permissions."
fi
