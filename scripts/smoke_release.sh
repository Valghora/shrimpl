#!/usr/bin/env bash
# Installs each minified Shrimpl release APK on the booted emulator and launches it (docs/SHRIMPL_SPEC.md
# R12.4): the instrumented tests run debug builds, so without this a keep rule R8 needs, or one it drops,
# would first show on a user's device. Fails when the app isn't running a few seconds after launch or the
# crash buffer names it.
#
#   scripts/smoke_release.sh <apk>...
#
# Every APK is Shrimpl's release package, so each install replaces the one before.
set -uo pipefail

ANDROID_HOME="$(realpath -m "${ANDROID_HOME:-/opt/android-sdk}")"
export ANDROID_HOME
ADB="$ANDROID_HOME/platform-tools/adb"
OUT="${EMULATOR_DIR:-$PWD/emulator-out}"
PACKAGE=com.valghora.shrimpl
SETTLE_SECONDS=8

[ "$#" -gt 0 ] || { echo "usage: $0 <apk>..."; exit 2; }
mkdir -p "$OUT"
fail=0
for apk in "$@"; do
  name="$(basename "$apk" .apk)"
  [ -f "$apk" ] || { echo "::error::$apk doesn't exist"; fail=1; continue; }
  "$ADB" uninstall "$PACKAGE" >/dev/null 2>&1 || true
  "$ADB" install "$apk" >/dev/null || { echo "::error::$name didn't install"; fail=1; continue; }
  "$ADB" logcat -c
  "$ADB" logcat -c -b crash
  "$ADB" shell am start -W -n "$PACKAGE/.MainActivity" >/dev/null
  sleep "$SETTLE_SECONDS"
  "$ADB" logcat -d -v threadtime > "$OUT/$name-logcat.txt" 2>&1
  "$ADB" exec-out screencap -p > "$OUT/$name.png" 2>/dev/null
  if ! "$ADB" shell pidof "$PACKAGE" >/dev/null || grep -q "Process: $PACKAGE" <<<"$("$ADB" logcat -d -b crash)"; then
    echo "::error::$name crashed or stopped after launch; see $name-logcat.txt in instrumented-results-shrimpl"
    "$ADB" logcat -d -b crash | tail -40
    fail=1
  else
    echo "[smoke_release] $name launched and is running"
  fi
done
"$ADB" uninstall "$PACKAGE" >/dev/null 2>&1 || true
exit "$fail"
