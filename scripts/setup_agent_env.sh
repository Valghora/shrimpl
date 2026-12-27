#!/usr/bin/env bash
# Prepares a cloud or local machine for building and checking Shrimpl, for any coding agent: this
# repository's git identity (set to the owner's when git would commit as an agent), the git hooks in
# .githooks, the Android SDK (API 37) and its tool check, the environment the Verify commands in
# AGENTS.md use (ANDROID_HOME, PATH, GRADLE_FLAGS), and a Gradle warm-up. Idempotent.
#
#   scripts/setup_agent_env.sh              writes the exports to a marked block in ~/.bashrc
#   scripts/setup_agent_env.sh <env-file>   appends them to <env-file> instead (Claude Code's
#                                           CLAUDE_ENV_FILE, from .claude/hooks/session-start.sh)
#
# Needs a JDK 21 (the Gradle toolchain of every module) on PATH or in JAVA_HOME.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

# Every commit is the owner's (AGENTS.md, "Commit identity"); a fresh cloud container's git commits
# as Claude otherwise. Set first, in this repository only, so a later step failing can't skip it. A
# person who has set their own name keeps it, so a contributor's commits aren't attributed to the owner.
current_name="$(git config user.name || true)"
if [ -z "$current_name" ] || grep -qi claude <<<"$current_name"; then
  git config user.name "Alexander Vice"
  git config user.email "27653108+Valghora@users.noreply.github.com"
  echo "setup_agent_env: this repository's git identity is now the owner's (AGENTS.md, \"Commit identity\")"
fi
# Refuse attribution trailers, pushes to main, tags and force-pushes (AGENTS.md, "Workflow").
git config core.hooksPath .githooks

java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if ! grep -qE 'version "(2[1-9]|[3-9][0-9])' <<<"$("$java_bin" -version 2>&1)"; then
  echo "setup_agent_env: Shrimpl needs a JDK 21 or later on PATH or in JAVA_HOME" >&2
  exit 1
fi

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
scripts/setup_android_sdk.sh

build_tools="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1)"
# A project cache outside the checkout, so a fresh clone of the same path reuses it.
gradle_flags="--project-cache-dir=$HOME/.cache/projects/$(basename "$PWD")-$(pwd -P | sha1sum | cut -c1-8)/gradle"
exports="export ANDROID_HOME=\"$ANDROID_HOME\"
export PATH=\"$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$build_tools:\$PATH\"
export GRADLE_FLAGS=\"$gradle_flags\""

if [ -n "${1:-}" ]; then
  printf '%s\n' "$exports" >> "$1"
else
  # Replace an earlier block, so a rerun after an SDK update leaves one current copy.
  touch "$HOME/.bashrc"
  sed -i '/^# >>> shrimpl setup_agent_env >>>$/,/^# <<< shrimpl setup_agent_env <<<$/d' "$HOME/.bashrc"
  printf '# >>> shrimpl setup_agent_env >>>\n%s\n# <<< shrimpl setup_agent_env <<<\n' "$exports" >> "$HOME/.bashrc"
fi

# scripts/check_rules.sh runs shellcheck where it is installed; CI's runners have it, cloud containers
# don't. Best-effort, like the warm-up below.
command -v shellcheck >/dev/null || python3 -m pip install -q --user shellcheck-py >/dev/null 2>&1 ||
  echo "setup_agent_env: couldn't install shellcheck; check_rules.sh will skip the scripts" >&2

# Download the Gradle distribution, plugins and the template's dependencies, so they're cached
# with the machine. Best-effort: a broken work-in-progress build script must not block a session.
warm=(help)
[ -f template/build.gradle.kts ] && warm+=(:template:dependencies :webapp-runtime:dependencies)
./gradlew "$gradle_flags" --console=plain -q "${warm[@]}" >/dev/null \
  || echo "setup_agent_env: Gradle warm-up failed (build script error?); continuing" >&2
