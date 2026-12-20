#!/bin/bash
# Checks comments against the code-comments skill (.claude/skills/code-comments/SKILL.md).
#
#   scripts/check_comments.sh                 fail on broken references, untracked TODOs, requirements
#                                             nothing cites and test files that cite no requirement
#   scripts/check_comments.sh --diff <base>   also warn about narration in comment lines added since <base>
#
# Exits 1 when a check fails, 2 when <base> isn't a commit here (fetch it first, e.g. git fetch origin develop).
# Settings for another project are the variables below.
set -euo pipefail
cd "$(dirname "$0")/.."

# An unknown base would make the diff check below find nothing and pass, so stop before any check runs.
if [ "${1:-}" = --diff ]; then
  base="${2:?usage: $0 --diff <base>}"
  git rev-parse --verify -q "$base^{commit}" >/dev/null ||
    { echo "check_comments: unknown base $base; fetch it first (git fetch origin develop)"; exit 2; }
fi

# ----- Settings -----
SOURCES=(':(glob)**/src/**/*.kt')
TESTS=(':(glob)**/src/test/**/*Test.kt' ':(glob)**/src/androidTest/**/*Test.kt')
SPECS=(docs/SHRIMPL_SPEC.md docs/TEMPLATE_SPEC.md)
# A defined requirement: a heading "## R2 ..." or a list item "- R2.6 ...".
DEFINITION='^(#+[[:space:]]+|[[:space:]]*-[[:space:]]+)[RT][0-9]+(\.[0-9]+)*\b'
DOTTED='\b[RT][0-9]+(\.[0-9]+)+\b'
BARE='(\(|, )[RT][0-9]+[),]'
# A requirement met outside the Kotlin code (build files, CI, the manifest, a "never" rule) says where, in a
# line of its own spec entry; check 4 then doesn't ask code to cite it.
OUTSIDE_CODE='*Outside code:*'
NARRATION='\b(previously|used to be|as requested|we (added|changed|removed)|(was|were) (changed|added|removed|renamed)|now uses|updated to|instead of the old)\b|\b(new|old):'

fail=0
problem() { echo "check_comments: $*"; fail=1; }

# Comment lines of the Kotlin sources, as "path:line:text".
comment_lines() { git grep -nE '//|^\s*\*|/\*' -- "${SOURCES[@]}" | grep -vE '^[^:]+:[0-9]+:.*"[^"]*//[^"]*"' || true; }

defined="$(grep -hoE "$DEFINITION" "${SPECS[@]}" | grep -oE '[RT][0-9]+(\.[0-9]+)*' | sort -u)"
comments="$(comment_lines)"

# 1. Every requirement ID cited in a comment is defined.
while IFS= read -r hit; do
  [ -n "$hit" ] || continue
  where="${hit%%:*}:$(cut -d: -f2 <<<"$hit")"
  for id in $(grep -oE "$DOTTED" <<<"${hit#*:*:}") $(grep -oE "$BARE" <<<"${hit#*:*:}" | grep -oE '[RT][0-9]+'); do
    grep -qx "$id" <<<"$defined" || problem "$where cites $id, which the specs don't define"
  done
done <<<"$(grep -E "$DOTTED|$BARE" <<<"$comments" || true)"

# 2. Every docs/ or scripts/ path in a comment exists.
while IFS= read -r hit; do
  [ -n "$hit" ] || continue
  for path in $(grep -oE '\b(docs|scripts)/[A-Za-z0-9_./-]+\.[a-z]+' <<<"${hit#*:*:}"); do
    [ -e "$path" ] || problem "${hit%%:*}:$(cut -d: -f2 <<<"$hit") names $path, which doesn't exist"
  done
done <<<"$(grep -E '\b(docs|scripts)/' <<<"$comments" || true)"

# 3. TODO and FIXME carry a requirement ID or an issue: TODO(R2.6), TODO(#12).
while IFS= read -r hit; do
  [ -n "$hit" ] && problem "${hit%%:*}:$(cut -d: -f2 <<<"$hit") has a TODO or FIXME without a requirement or issue"
done <<<"$(grep -E '\b(TODO|FIXME)\b' <<<"$comments" | grep -vE '\b(TODO|FIXME)\((R|T)[0-9]|\b(TODO|FIXME)\(#[0-9]' || true)"

# 4. Every leaf requirement is cited by code or a test, or marked as met outside the code.
cited="$(git grep -hoE "$DOTTED" -- "${SOURCES[@]}" | sort -u)"
# Each marker belongs to the last requirement defined above it.
listed="$(awk -v mark="$OUTSIDE_CODE" '
  /^(#+[ \t]+|[ \t]*-[ \t]+)[RT][0-9]+(\.[0-9]+)*([ \t]|$)/ { match($0, /[RT][0-9]+(\.[0-9]+)*/); id = substr($0, RSTART, RLENGTH) }
  index($0, mark) { print id }' "${SPECS[@]}" | sort -u)"
untraced=()
for id in $(grep -E '\.' <<<"$defined"); do
  grep -q "^$id\." <<<"$defined" && continue  # not a leaf
  grep -qx "$id" <<<"$cited" || grep -q "^$id\." <<<"$cited" || grep -qx "$id" <<<"$listed" || untraced+=("$id")
done
[ "${#untraced[@]}" -eq 0 ] || problem "not cited in code or tests, and not marked $OUTSIDE_CODE: ${untraced[*]}"

# 5. Every test file cites a requirement ID, so scripts/spec_map.sh leads from a requirement to its tests.
while IFS= read -r file; do
  [ -n "$file" ] && problem "$file cites no requirement ID; name the ones it verifies in its class KDoc"
done <<<"$(git grep -LE "$DOTTED" -- "${TESTS[@]}" || true)"

# 6. With --diff: narration in added comment lines (a warning; history belongs in commit messages).
if [ "${1:-}" = --diff ]; then
  git diff -U0 "$base" -- "${SOURCES[@]}" | grep -E '^\+' | grep -vE '^\+\+\+' | grep -E '//|^\+\s*\*' |
    grep -iE "$NARRATION" | sed 's/^/check_comments: warning: narration in an added comment: /' || true
fi

[ "$fail" = 0 ] && echo "check_comments: references, TODOs, requirement traces and test citations are in order"
exit "$fail"
