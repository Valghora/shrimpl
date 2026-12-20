#!/bin/bash
# Finds passing workflow runs for a commit (R12.4, R12.5): runs on any commit with its files, or, when
# only documentation (docs/ and Markdown) changed since, on one of its recent ancestors. A run that
# changes only documentation skips Build, so it can't vouch for itself.
#
#   scripts/verified_commit.sh [--exact] <commit> <check>...
#
# --exact: only a commit with the very same files counts (Build skipping a commit it already passed).
#
# Checks:
#   android-build   an Android run whose "Build and test" job passed (a run that skipped it proves nothing)
#   emulator-full   an Emulator run of the whole suite (run name "Emulator (full suite)")
#   fdroid          an F-Droid run
#
# Only runs started by hand (workflow_dispatch) count: they check out the commit itself, while a pull
# request run builds a merge commit with other files. Needs gh with GH_TOKEN and GITHUB_REPOSITORY.
# Prints the run that satisfies each check; exits 0 when every check has one, 1 otherwise (an API error
# counts as not found), 64 on bad usage.
set -euo pipefail

exact=false
[ "${1:-}" != --exact ] || { exact=true; shift; }
commit="${1:?usage: $0 [--exact] <commit> <check>...}"
shift
[ "$#" -gt 0 ] || { echo "usage: $0 [--exact] <commit> <check>..." >&2; exit 64; }
checks=("$@")
for check in "${checks[@]}"; do
  case "$check" in
    android-build | emulator-full | fdroid) ;;
    *) echo "verified_commit: unknown check $check" >&2; exit 64 ;;
  esac
done
repo="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"

# How far back a documentation-only change may reach for its verified commit.
MAX_ANCESTORS=20
# GitHub's compare lists at most 300 files; a longer list can't be shown to be documentation only.
MAX_FILES=300

declare -A tree_cache runs_cache
tree_of() {
  [ -n "${tree_cache[$1]+x}" ] || tree_cache[$1]="$(gh api "repos/$repo/git/commits/$1" --jq .tree.sha 2>/dev/null || true)"
  echo "${tree_cache[$1]}"
}

# "run-id head-sha display-title" for a workflow's recent passing manual runs, newest first.
runs_of() {
  [ -n "${runs_cache[$1]+x}" ] || runs_cache[$1]="$(gh api \
    "repos/$repo/actions/workflows/$1/runs?status=success&event=workflow_dispatch&per_page=50" \
    --jq '.workflow_runs[] | "\(.id) \(.head_sha) \(.display_title)"' 2>/dev/null || true)"
  echo "${runs_cache[$1]}"
}

job_passed() {
  local n
  n="$(gh api "repos/$repo/actions/runs/$1/jobs" \
    --jq "[.jobs[] | select(.name == \"$2\" and .conclusion == \"success\")] | length" 2>/dev/null)" || n=0
  [[ "$n" =~ ^[0-9]+$ && "$n" -gt 0 ]]
}

# True when every check has a passing run on a commit whose tree is $1; prints each run found.
tree_verified() {
  local tree="$1" check workflow found run sha title
  [ -n "$tree" ] || return 1
  for check in "${checks[@]}"; do
    case "$check" in
      android-build) workflow=android.yml ;;
      emulator-full) workflow=emulator.yml ;;
      fdroid) workflow=fdroid.yml ;;
    esac
    found=""
    while read -r run sha title; do
      [ -n "$run" ] || continue
      [ "$run" != "${GITHUB_RUN_ID:-}" ] || continue
      [ "$check" != emulator-full ] || [ "$title" = "Emulator (full suite)" ] || continue
      [ "$(tree_of "$sha")" = "$tree" ] || continue
      [ "$check" != android-build ] || job_passed "$run" "Build and test" || continue
      found="$run"
      break
    done <<<"$(runs_of "$workflow")"
    [ -n "$found" ] || { echo "verified_commit: no passing $check run on these files"; return 1; }
    echo "verified_commit: $check passed in run $found"
  done
}

# True when every file that differs between ancestor $1 and the commit is documentation.
docs_only_since() {
  local files
  files="$(gh api "repos/$repo/compare/$1...$commit" --jq '.files[].filename' 2>/dev/null)" || return 1
  [ -n "$files" ] || return 0
  [ "$(wc -l <<<"$files")" -lt "$MAX_FILES" ] || return 1
  ! grep -qvE '^docs/|\.md$' <<<"$files"
}

tree_verified "$(tree_of "$commit")" && exit 0
[ "$exact" = false ] || exit 1

ancestors="$(gh api "repos/$repo/commits?sha=$commit&per_page=$((MAX_ANCESTORS + 1))" --jq '.[1:][].sha' 2>/dev/null || true)"
while read -r ancestor; do
  [ -n "$ancestor" ] || continue
  # History is newest first: once code differs, older ancestors differ too.
  docs_only_since "$ancestor" || break
  if tree_verified "$(tree_of "$ancestor")"; then
    echo "verified_commit: only documentation changed since $ancestor"
    exit 0
  fi
done <<<"$ancestors"
echo "verified_commit: no passing runs on these files or on a recent commit with the same code"
exit 1
