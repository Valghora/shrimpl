#!/bin/bash
# Fails when a release build would ship a pre-release library (alpha, beta, rc, dev or snapshot):
# docs/BUILD_NOTES.md, "Versions", keeps every library on the latest stable, and conflict resolution can
# pull a pre-release in through another library's request without any version in the catalog changing.
#
#   scripts/check_prerelease_deps.sh    resolves the release runtime classpaths with Gradle
set -euo pipefail
cd "$(dirname "$0")/.."

# module:configuration for each APK that ships.
CLASSPATHS=(template:releaseRuntimeClasspath shrimpl:standardReleaseRuntimeClasspath shrimpl:playReleaseRuntimeClasspath)

status=0
for c in "${CLASSPATHS[@]}"; do
  # The resolved version is after "->" when conflict resolution changed the requested one.
  found="$(./gradlew ${GRADLE_FLAGS:-} --console=plain -q ":${c%%:*}:dependencies" --configuration "${c#*:}" |
    sed -nE 's/^[| +\\-]*([^ :]+:[^ :]+):([^ ]+)( -> ([^ ]+))?.*/\1 \2 \4/p' |
    awk '{ v = ($3 != "" ? $3 : $2); print $1 ":" v }' |
    grep -iE ':[^:]*-(alpha|beta|rc|dev|snapshot)[0-9]*' | sort -u || true)"
  if [ -n "$found" ]; then
    echo "check_prerelease_deps: ${c%%:*} ($c) resolves pre-releases:"
    sed 's/^/  /' <<<"$found"
    status=1
  fi
done
[ "$status" = 0 ] && echo "check_prerelease_deps: every release classpath resolves stable versions"
exit "$status"
