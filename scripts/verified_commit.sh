#!/bin/bash
# Finds passing workflow runs for a commit (R12.4, R12.5): runs on a commit with its files, or, when
# only documentation (docs/ and Markdown) changed since, runs on one of its recent ancestors. A run that
# changes only documentation skips Build, so it can't vouch for itself.
#
#   scripts/verified_commit.sh <commit> <check>...
#
# The checks are scripts/verified_tree.sh's. Needs gh with GH_TOKEN and GITHUB_REPOSITORY. Exits 0
# when every check has a run, 1 otherwise.
set -euo pipefail

commit="${1:?usage: $0 <commit> <check>...}"
shift
[ "$#" -gt 0 ] || { echo "usage: $0 <commit> <check>..." >&2; exit 64; }
repo="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"
here="$(dirname "$0")"

# How far back a documentation-only change may reach for its verified commit.
MAX_ANCESTORS=20
# GitHub's compare lists at most 300 files; a longer list can't be shown to be documentation only.
MAX_FILES=300

tree_of() { gh api "repos/$repo/git/commits/$1" --jq .tree.sha; }

# True when every file that differs between ancestor $1 and the commit is documentation.
docs_only_since() {
  local files
  files="$(gh api "repos/$repo/compare/$1...$commit" --jq '.files[].filename' 2>/dev/null)" || return 1
  [ -n "$files" ] || return 0
  [ "$(wc -l <<<"$files")" -lt "$MAX_FILES" ] || return 1
  ! grep -qvE '^docs/|\.md$' <<<"$files"
}

if "$here/verified_tree.sh" "$(tree_of "$commit")" "$@"; then
  exit 0
fi

ancestors="$(gh api "repos/$repo/commits?sha=$commit&per_page=$((MAX_ANCESTORS + 1))" --jq '.[1:][].sha' 2>/dev/null || true)"
while read -r ancestor; do
  [ -n "$ancestor" ] || continue
  # History is newest first: once code differs, older ancestors differ too.
  docs_only_since "$ancestor" || break
  if "$here/verified_tree.sh" "$(tree_of "$ancestor")" "$@"; then
    echo "verified_commit: only documentation changed since $ancestor"
    exit 0
  fi
done <<<"$ancestors"
echo "verified_commit: no passing runs on these files or on a recent commit with the same code"
exit 1
