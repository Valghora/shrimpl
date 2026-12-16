#!/bin/bash
# Claude Code's SessionStart hook: the vendored skills' update note, then, in cloud sessions, the
# machine setup every agent shares (scripts/setup_agent_env.sh).
set -euo pipefail

cd "${CLAUDE_PROJECT_DIR:-$(dirname "$0")/../..}"

# Android skills (docs/SKILLS.md): when a vendored skill has an upstream update, or upstream has a
# skill docs/SKILLS.md doesn't mention, print one summary line so it reaches the session's context.
# A check that can't finish (an unreachable upstream, the timeout) says so rather than passing as current.
skills_status=0
skills_report="$(timeout 30 scripts/android_skills.sh check --summary 2>&1)" || skills_status=$?
case "$skills_status" in
  0) ;;
  1) printf '%s\n' "$skills_report" ;;
  *)
    [ -z "$skills_report" ] || printf '%s\n' "$skills_report"
    echo "android skills: check incomplete (exit $skills_status); run scripts/android_skills.sh check later" ;;
esac

if [ "${CLAUDE_CODE_REMOTE:-}" != "true" ]; then
  exit 0
fi

scripts/setup_agent_env.sh "${CLAUDE_ENV_FILE:-/dev/null}"
