#!/usr/bin/env bash
# Idempotent Android SDK bootstrap + tool check.
# Used by scripts/setup_agent_env.sh (any coding agent), GitHub Actions, and local setup.
#
# Env:
#   ANDROID_HOME   SDK location (default /opt/android-sdk)
#
# The packages are pinned, not "newest available", so every machine and every CI cache holds the same
# SDK, and the CI cache keys (a hash of this file) change exactly when these lines do.
set -euo pipefail

CMDLINE_TOOLS_BUILD="16111833"
CMDLINE_TOOLS_SHA256="0877a1d048fe4a24efe2eff536ca4223f7adeb58648bb81909d33c446918cfa8"
# The modules' compileSdk, gradle/libs.versions.toml's sdkCompile and sdkCompileMinor (check_rules.sh compares them).
PLATFORM="android-37.2"
# Ours (zipalign, aapt2 for the checks) and the one AGP builds with by default, which it would
# otherwise download during the build.
BUILD_TOOLS=(37.0.0 36.0.0)
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# Canonicalize: the android CLI's unzip guard rejects paths containing ".." ("Illegal entry path escaping destination").
ANDROID_HOME="$(realpath -m "${ANDROID_HOME:-/opt/android-sdk}")"
export ANDROID_HOME

log() { echo "[setup_android_sdk] $*"; }

ANDROID_CLI="$ANDROID_HOME/cmdline-tools/latest/bin/android"
if [[ ! -x "$ANDROID_CLI" ]]; then
  log "installing cmdline-tools $CMDLINE_TOOLS_BUILD into $ANDROID_HOME"
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSL --retry 4 -o "$tmp/clt.zip" \
    "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip"
  echo "$CMDLINE_TOOLS_SHA256  $tmp/clt.zip" | sha256sum -c --quiet -
  unzip -q "$tmp/clt.zip" -d "$tmp/x"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmp/x/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi

sdk() { "$ANDROID_CLI" --sdk="$ANDROID_HOME" sdk "$@" 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS'; }

missing=()
[[ -f "$ANDROID_HOME/platforms/$PLATFORM/android.jar" ]] || missing+=("platforms/$PLATFORM")
for bt in "${BUILD_TOOLS[@]}"; do
  [[ -d "$ANDROID_HOME/build-tools/$bt" ]] || missing+=("build-tools/$bt")
done
[[ -d "$ANDROID_HOME/platform-tools" ]] || missing+=(platform-tools)

if (( ${#missing[@]} == 0 )); then
  log "already installed: platforms/$PLATFORM ${BUILD_TOOLS[*]/#/build-tools/} platform-tools"
else
  log "installing ${missing[*]}"
  sdk install "${missing[@]}"
fi

echo "sdk.dir=$ANDROID_HOME" > "$REPO_ROOT/local.properties"

# ---- Tool check ----
fail=0
check() { if eval "$2" >/dev/null 2>&1; then printf '  %-28s ok\n' "$1"; else printf '  %-28s MISSING\n' "$1"; fail=1; fi; }
java_major="$(java -XshowSettings:properties -version 2>&1 | grep -oE 'java.specification.version = [0-9]+' | grep -oE '[0-9]+$' || echo 0)"
echo "Tool check:"
# Every module builds with jvmToolchain(21).
check "JDK 21+ (found $java_major)" "[ $java_major -ge 21 ]"
check "platforms/$PLATFORM" "[ -f '$ANDROID_HOME/platforms/$PLATFORM/android.jar' ]"
for bt in "${BUILD_TOOLS[@]}"; do
  check "build-tools/$bt" "[ -d '$ANDROID_HOME/build-tools/$bt' ]"
done
check "aapt2" "[ -x '$ANDROID_HOME/build-tools/${BUILD_TOOLS[0]}/aapt2' ]"
check "platform-tools (adb)" "[ -x '$ANDROID_HOME/platform-tools/adb' ]"
check "unzip" "command -v unzip"
exit $fail
