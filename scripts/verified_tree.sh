#!/bin/bash
# Finds passing workflow runs for a set of files: a run on any commit whose tree is <tree> counts, so
# the runs on develop's last commit also vouch for the merge of develop into main (R12.5, R12.6).
#
#   scripts/verified_tree.sh <tree> <check>...
#
# Checks:
#   android-build   an Android run whose "Build and test" job passed (a run that skipped it proves nothing)
#   emulator-full   an Emulator run of the whole suite (run name "Emulator (full suite)")
#   fdroid          an F-Droid run
#
# Only runs started by hand (workflow_dispatch) count: they check out the commit itself, while a pull
# request run builds a merge commit with other files. Needs gh with GH_TOKEN and GITHUB_REPOSITORY.
# Prints the run that satisfies each check; exits 0 when every check has one, 1 otherwise (an API error
# counts as not found).
set -euo pipefail

tree="${1:?usage: $0 <tree> <check>...}"
shift
[ "$#" -gt 0 ] || { echo "usage: $0 <tree> <check>..." >&2; exit 64; }
repo="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"

declare -A tree_of
same_tree() {
  [ -n "${tree_of[$1]+x}" ] || tree_of[$1]="$(gh api "repos/$repo/git/commits/$1" --jq .tree.sha 2>/dev/null || true)"
  [ "${tree_of[$1]}" = "$tree" ]
}

# "run-id head-sha display-title" for the workflow's recent passing manual runs, newest first.
runs_of() {
  gh api "repos/$repo/actions/workflows/$1/runs?status=success&event=workflow_dispatch&per_page=50" \
    --jq '.workflow_runs[] | "\(.id) \(.head_sha) \(.display_title)"' 2>/dev/null || true
}

job_passed() {
  local n
  n="$(gh api "repos/$repo/actions/runs/$1/jobs" \
    --jq "[.jobs[] | select(.name == \"$2\" and .conclusion == \"success\")] | length" 2>/dev/null)" || n=0
  [[ "$n" =~ ^[0-9]+$ && "$n" -gt 0 ]]
}

status=0
for check in "$@"; do
  case "$check" in
    android-build) workflow=android.yml ;;
    emulator-full) workflow=emulator.yml ;;
    fdroid) workflow=fdroid.yml ;;
    *) echo "verified_tree: unknown check $check" >&2; exit 64 ;;
  esac
  found=""
  while read -r run sha title; do
    [ -n "$run" ] || continue
    [ "$run" != "${GITHUB_RUN_ID:-}" ] || continue
    case "$check" in
      emulator-full) [ "$title" = "Emulator (full suite)" ] || continue ;;
    esac
    same_tree "$sha" || continue
    case "$check" in
      android-build) job_passed "$run" "Build and test" || continue ;;
    esac
    found="$run"
    break
  done <<<"$(runs_of "$workflow")"
  if [ -n "$found" ]; then
    echo "verified_tree: $check passed in run $found"
  else
    echo "verified_tree: no passing $check run on these files"
    status=1
  fi
done
exit "$status"
