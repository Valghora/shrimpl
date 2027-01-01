#!/usr/bin/env bash
# Installs each minified Shrimpl release APK on the booted emulator and launches it (docs/SHRIMPL_SPEC.md
# R12.4): the instrumented tests run debug builds, so without this a keep rule R8 needs, or one it drops,
# would first show on a user's device. Fails when the app isn't running a few seconds after launch or the
# crash buffer names it.
#
#   scripts/smoke_release.sh <apk>...
#
# Each is uninstalled again before the next, though the stores' builds have package names of their own (R12.8).
set -uo pipefail

ANDROID_HOME="$(realpath -m "${ANDROID_HOME:-/opt/android-sdk}")"
export ANDROID_HOME
ADB="$ANDROID_HOME/platform-tools/adb"
OUT="${EMULATOR_DIR:-$PWD/emulator-out}"
AAPT2="$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2 | sort -V | tail -1)"
SETTLE_SECONDS=8

[ "$#" -gt 0 ] || { echo "usage: $0 <apk>..."; exit 2; }
mkdir -p "$OUT"
fail=0
for apk in "$@"; do
  name="$(basename "$apk" .apk)"
  [ -f "$apk" ] || { echo "::error::$apk doesn't exist"; fail=1; continue; }
  package="$("$AAPT2" dump packagename "$apk")" || { echo "::error::$name has no package name"; fail=1; continue; }
  "$ADB" uninstall "$package" >/dev/null 2>&1 || true
  "$ADB" install "$apk" >/dev/null || { echo "::error::$name didn't install"; fail=1; continue; }
  "$ADB" logcat -c
  "$ADB" logcat -c -b crash
  "$ADB" shell am start -W -n "$package/com.valghora.shrimpl.MainActivity" >/dev/null
  sleep "$SETTLE_SECONDS"
  "$ADB" logcat -d -v threadtime > "$OUT/$name-logcat.txt" 2>&1
  "$ADB" exec-out screencap -p > "$OUT/$name.png" 2>/dev/null
  if ! "$ADB" shell pidof "$package" >/dev/null || grep -q "Process: $package" <<<"$("$ADB" logcat -d -b crash)"; then
    echo "::error::$name crashed or stopped after launch; see $name-logcat.txt in instrumented-results-shrimpl"
    "$ADB" logcat -d -b crash | tail -40
    fail=1
  else
    echo "[smoke_release] $name launched and is running"
  fi
  "$ADB" uninstall "$package" >/dev/null 2>&1 || true
done
exit "$fail"
