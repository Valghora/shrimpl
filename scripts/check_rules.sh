#!/bin/bash
# Checks the AGENTS.md non-negotiables a script can see, so they don't rest on an agent's memory.
#
#   scripts/check_rules.sh                 fail on suppressions (rule 3), lint baselines and disabled
#                                          checks (rule 3), Android in :core or :core-apk (rule 4),
#                                          SDK levels a module names itself, the APK Builder's classes
#                                          in Shrimpl's pages, workflows that aren't
#                                          valid YAML and shellcheck warnings
#   scripts/check_rules.sh --diff <base>   also fail when a template change since <base> doesn't raise
#                                          both versions, or a version other than the next step that the
#                                          owner didn't name (rule 6)
#   scripts/check_rules.sh --lint          also fail on a lint warning that docs/BUILD_NOTES.md doesn't
#                                          allow (run after the lint tasks of AGENTS.md "Verify")
#
# Exits 1 when a check fails, 2 when <base> isn't a commit here (fetch it first, e.g. git fetch origin develop).
set -euo pipefail
cd "$(dirname "$0")/.."

base=""
lint=false
while [ "$#" -gt 0 ]; do
  case "$1" in
    --diff) base="${2:?usage: $0 [--diff <base>] [--lint]}"; shift 2 ;;
    --lint) lint=true; shift ;;
    *) sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 64 ;;
  esac
done
if [ -n "$base" ]; then
  git rev-parse --verify -q "$base^{commit}" >/dev/null ||
    { echo "check_rules: unknown base $base; fetch it first (git fetch origin develop)"; exit 2; }
fi

fail=0
problem() { echo "check_rules: $*"; fail=1; }

# 1. Rule 3: no Kotlin @Suppress, and @SuppressLint only for SetJavaScriptEnabled on the web apps'
# applyWebSettings, in :webapp-runtime.
git grep -nE '@(file:)?Suppress\(' -- '*.kt' '*.kts' | while read -r hit; do
  echo "check_rules: a Kotlin suppression (AGENTS.md rule 3): $hit"
done | grep . && fail=1
allowed_lint='webapp-runtime/src/main/java/com/valghora/shrimpl/runtime/SiteActivity.kt:.*@SuppressLint\("SetJavaScriptEnabled"\)'
git grep -nE '@SuppressLint\(' -- '*.kt' '*.java' | grep -vE "^$allowed_lint" | while read -r hit; do
  echo "check_rules: @SuppressLint outside the web apps' applyWebSettings (AGENTS.md rule 3): $hit"
done | grep . && fail=1
[ "$(git grep -cE '@SuppressLint\(' -- '*.kt' '*.java' | awk -F: '{n += $NF} END {print n + 0}')" -le 1 ] ||
  problem "more than one @SuppressLint (AGENTS.md rule 3 allows only the web apps' SetJavaScriptEnabled)"
git grep -nE 'tools:ignore=|severity="ignore"' -- '*.xml' | while read -r hit; do
  echo "check_rules: a lint suppression in XML (AGENTS.md rule 3): $hit"
done | grep . && fail=1

# 2. Rule 3: no lint baselines, disabled checks or lowered thresholds in the build files.
git grep -nE '\b(baseline|disable|ignoreWarnings|abortOnError|checkReleaseBuilds|ignoreTestSources|checkDependencies)\b *(\+?=|\()' \
  -- '*.gradle.kts' | while read -r hit; do
  echo "check_rules: a lint baseline or disabled check (AGENTS.md rule 3): $hit"
done | grep . && fail=1
git ls-files | grep -E '(^|/)lint(-baseline)?[^/]*\.xml$' | while read -r f; do
  echo "check_rules: a lint configuration or baseline file (AGENTS.md rule 3): $f"
done | grep . && fail=1

# 3. Rule 4: :core and :core-apk are pure JVM.
git grep -nE '^import (android|androidx|com\.google\.android)\.' -- 'core/src' 'core-apk/src' | while read -r hit; do
  echo "check_rules: an Android import in a pure-JVM module (AGENTS.md rule 4): $hit"
done | grep . && fail=1
grep -nE '(androidx|com\.android|com\.google\.android)' core/build.gradle.kts core-apk/build.gradle.kts | while read -r hit; do
  echo "check_rules: an Android dependency in a pure-JVM module (AGENTS.md rule 4): $hit"
done | grep . && fail=1

# 3a. Every text field is the shared one, so that none looks different (the ui-design-standard skill, "Text fields and search"): Compose's is in
# AppTextField.kt, the one of the web apps' Views in DialogField.kt.
git grep -nE '\b(Outlined|Basic|Secure|BasicSecure|OutlinedSecure)?TextField *\(|\b(AutoCompleteTextView|(TextInput|AppCompat)?EditText|TextInputLayout) *\(' \
  -- '*/src/*/java/*.kt' ':!*/src/*est*/*' ':!*/AppTextField.kt' ':!*/DialogField.kt' | grep -vE ':[0-9]+: *(//|\*|/\*)' | while read -r hit; do
  echo "check_rules: a text field of its own (use AppTextField, or dialogField in :webapp-runtime): $hit"
done | grep . && fail=1

# 3b. :webapp-runtime can show several sites in one process (docs/TEMPLATE_SPEC.md T1.4): what works on the whole process,
# or on WebView's shared profile, belongs to the app's SiteHost. And it declares no activity, since the patcher changes
# the first one of the template's manifest (docs/SHRIMPL_SPEC.md R7.1).
git grep -nE '\b(CookieManager|ServiceWorkerController|ServiceWorkerControllerCompat|ProxyController|TracingController|GeolocationPermissions|WebStorage|WebViewDatabase)(\.|::)getInstance\b|\b(pauseTimers|resumeTimers|setDataDirectorySuffix|clearCache|clearClientCertPreferences|setWebContentsDebuggingEnabled|enableSlowWholeDocumentDraw|disableWebView|setSafeBrowsingAllowlist|setSafeBrowsingWhitelist)\b' \
  -- 'webapp-runtime/src/main/*.kt' | grep -vE ':[0-9]+: *(//|\*|/\*)' | while read -r hit; do
  echo "check_rules: a call for the whole process in the web apps' library (docs/TEMPLATE_SPEC.md T1.4): $hit"
done | grep . && fail=1
# ProfileStorage alone gets a site's own profile, and every WebView takes the site's storage as it is made: one that
# doesn't quietly uses what all sites share.
git grep -nE '\bProfileStore(\.|::)getInstance\b' -- 'webapp-runtime/src/main/*.kt' ':!webapp-runtime/src/main/*/SiteStorage.kt' | while read -r hit; do
  echo "check_rules: a WebView profile taken outside ProfileStorage (docs/TEMPLATE_SPEC.md T1.4): $hit"
done | grep . && fail=1
git grep -nE '\b(Desktop)?WebView\(|::(Desktop)?WebView\b' -- 'webapp-runtime/src/main/*.kt' ':!webapp-runtime/src/main/*/DesktopWebView.kt' | grep -vE ':[0-9]+: *(//|\*|/\*)' | sed 's| //.*||' | grep -v 'storage::claim' | while read -r hit; do
  echo "check_rules: a WebView made without .also(session.host.storage::claim) (docs/TEMPLATE_SPEC.md T1.4): $hit"
done | grep . && fail=1
git grep -nE '<activity|<layout' -- 'webapp-runtime/src/main/AndroidManifest.xml' | while read -r hit; do
  echo "check_rules: an activity in the web apps' library (docs/SHRIMPL_SPEC.md R4.1): $hit"
done | grep . && fail=1

# 4. The SDK levels have one place, gradle/libs.versions.toml (docs/SHRIMPL_SPEC.md R4.5), which every module reads.
git grep -nE '\b(minSdk|targetSdk|compileSdk|minorApiLevel) *(=|\()? *[0-9]|\brelease\([0-9]' -- '*.gradle.kts' | while read -r hit; do
  echo "check_rules: an SDK level outside gradle/libs.versions.toml (docs/SHRIMPL_SPEC.md R4.5): $hit"
done | grep . && fail=1
catalog() { sed -n "s/^$1 = \"\(.*\)\"$/\1/p" gradle/libs.versions.toml; }
platform="android-$(catalog sdkCompile).$(catalog sdkCompileMinor)"
grep -qx "PLATFORM=\"$platform\"" scripts/setup_android_sdk.sh ||
  problem "scripts/setup_android_sdk.sh doesn't install $platform, the platform gradle/libs.versions.toml compiles for"

# 5. Shrimpl's pages and records reach the APK Builder only through the Backend interface (docs/SHRIMPL_SPEC.md R4.6).
# Only the standard build has it (R12.8), so nothing outside its source set may name a class that leads to it, and there
# only what makes, installs and updates may. A member that leads to it needs no import, so it is named too. A comment may
# speak of any of them.
names='\bcom\.valghora\.shrimpl\.((apkbuilder|core\.build|install)\.|backend\.(ApkBackend|Installers|\*))'
members='\.installers\b'
comment='^[^:]*:[0-9]+: *(\*|/\*|//)'
git grep -nE "$names|$members" -- 'shrimpl/src/main' 'shrimpl/src/play' 'shrimpl/src/standard' \
  ':!shrimpl/src/*/assets/*' ':!shrimpl/src/*/keepRules/*' ':!shrimpl/src/standard/java/com/valghora/shrimpl/backend/*' ':!shrimpl/src/standard/java/com/valghora/shrimpl/store/*' \
  ':!shrimpl/src/standard/java/com/valghora/shrimpl/install/*' ':!shrimpl/src/standard/java/com/valghora/shrimpl/update/*' | grep -vE "$comment" | while read -r hit; do
  echo "check_rules: the APK Builder outside the standard build's backend/, store/, install/ and update/ (docs/SHRIMPL_SPEC.md R4.6): $hit"
done | grep . && fail=1

# What Shrimpl does knows nothing of its pages, which use it: work goes on without one, and in a process without any.
git grep -nE '^import com\.valghora\.shrimpl\.ui\.' -- 'shrimpl/src/*/java/com/valghora/shrimpl/'{backend,build,data,install,plugins,store,update} \
  ':!shrimpl/src/test*' ':!shrimpl/src/androidTest*' | while read -r hit; do
  echo "check_rules: a page used outside ui/ (docs/ARCHITECTURE.md): $hit"
done | grep . && fail=1

# A check whose tool is missing is skipped with a note on a developer's machine, but fails in CI, whose
# runners have every tool: a check that silently stops running looks the same as one that passes.
missing_tool() {
  if [ -n "${CI:-}" ]; then problem "$1 isn't installed, so $2 can't be checked"; else echo "check_rules: note: $1 isn't installed, so $2 wasn't checked"; fi
}

# 6. Every workflow parses as YAML: GitHub can't read one that doesn't, records a failed run with no
# jobs on every push, and refuses to dispatch it.
if python3 -I -c 'import yaml' 2>/dev/null; then
  for workflow in .github/workflows/*.yml; do
    python3 -I -c 'import sys, yaml; yaml.safe_load(open(sys.argv[1]))' "$workflow" 2>/dev/null ||
      problem "$workflow isn't valid YAML, so GitHub can't run it (quote a value that holds \": \")"
  done
else
  missing_tool PyYAML "the workflows' YAML"
fi

# 7. The shell scripts pass shellcheck at warning level: the scripts gate merges and releases, and a
# quoting slip or a pipe that hides a failure makes a check pass that should fail.
if command -v shellcheck >/dev/null; then
  mapfile -t shell_scripts < <(git ls-files 'scripts/*.sh' '.githooks/*' '.claude/hooks/*.sh')
  shellcheck -S warning "${shell_scripts[@]}" >/dev/null 2>&1 ||
    problem "shellcheck reports warnings in the scripts; run: shellcheck -S warning ${shell_scripts[*]}"
else
  missing_tool shellcheck "the shell scripts"
fi

# 8. Rule 6, with --diff: a template change raises both versions; a version rises by one step,
# or is the one the owner named (shrimpl.namedVersion).
version_at() { git show "$1:gradle.properties" | sed -n "s/^shrimpl\.$2=//p"; }
version_here() { sed -n "s/^shrimpl\.$1=//p" gradle.properties; }
# The next version: the last part up by one, carrying at 9 (1.1.9, then 1.2.0).
next_version() {
  local major minor patch
  IFS=. read -r major minor patch <<<"$1"
  patch=$((patch + 1))
  [ "$patch" -le 9 ] || { patch=0; minor=$((minor + 1)); }
  [ "$minor" -le 9 ] || { minor=0; major=$((major + 1)); }
  echo "$major.$minor.$patch"
}
if [ -n "$base" ]; then
  changed="$(git diff --name-only "$base" --)"
  template_changed="$(grep -E '^(template|webapp-runtime)/(src/main/|build\.gradle\.kts$|proguard)' <<<"$changed" || true)"
  for key in appVersion templateVersion; do
    old="$(version_at "$base" "$key")"
    new="$(version_here "$key")"
    named=""
    [ "$key" = appVersion ] && named="$(version_here namedVersion)"
    if [ "$old" != "$new" ] && [ "$new" != "$(next_version "$old")" ] && [ "$new" != "$named" ] &&
      [ "${new%%.*}" = "${old%%.*}" ]; then
      problem "shrimpl.$key goes from $old to $new; a branch raises it once, by one step, to $(next_version "$old"), or to a version the owner named (AGENTS.md rule 6)"
    fi
    if [ -n "$template_changed" ] && [ "$old" = "$new" ]; then
      problem "the template changed ($(head -1 <<<"$template_changed")...) but shrimpl.$key is still $old (AGENTS.md rules 5 and 6)"
    fi
  done
  app_changed="$(grep -E '^(shrimpl/src/(main|standard|play)/|shrimpl/build\.gradle\.kts$|(core|core-apk|apk-builder)/src/main/)' <<<"$changed" || true)"
  if [ -n "$app_changed" ] && [ "$(version_at "$base" appVersion)" = "$(version_here appVersion)" ]; then
    echo "check_rules: warning: Shrimpl's code changed ($(head -1 <<<"$app_changed")...) but shrimpl.appVersion" \
      "is unchanged; raise it if the APK changes (AGENTS.md rule 6)"
  fi
fi

# 9. With --lint: every lint warning is on the allow-list in docs/BUILD_NOTES.md ("Allowed lint
# warnings": rows of module and issue ID), so a new one can't land unnoticed. Not a lint baseline:
# lint still reports every warning, and the list is reviewed like any document.
if [ "$lint" = true ]; then
  allowed="$(sed -n '/^### Allowed lint warnings/,/^#/p' docs/BUILD_NOTES.md |
    sed -nE 's/^\| `(:[a-z-]+)` \| `([A-Za-z0-9]+)` \|.*/\1 \2/p')"
  [ -n "$allowed" ] || problem "no \"Allowed lint warnings\" table in docs/BUILD_NOTES.md"
  reports=(plugin-api/build/reports/lint-results-*.xml apk-builder/build/reports/lint-results-*.xml webapp-runtime/build/reports/lint-results-*.xml template/build/reports/lint-results-*.xml shrimpl/build/reports/lint-results-*.xml)
  found=0
  for report in "${reports[@]}"; do
    [ -f "$report" ] || continue
    found=1
    module=":${report%%/*}"
    for id in $(python3 -I -c 'import sys, xml.etree.ElementTree as ET
print("\n".join(sorted({i.get("id") for i in ET.parse(sys.argv[1]).getroot().iter("issue") if i.get("severity") == "Warning"})))' "$report"); do
      grep -qx "$module $id" <<<"$allowed" ||
        problem "lint warning $id in $module ($report) isn't in docs/BUILD_NOTES.md \"Allowed lint warnings\"; fix it, or add a row saying why it stays"
    done
  done
  [ "$found" = 1 ] || problem "no lint XML reports under */build/reports; run the lint tasks first"
fi

[ "$fail" = 0 ] && echo "check_rules: suppressions, lint settings, the modules' dependencies, SDK levels, workflows and scripts are in order" \
  "${base:+(versions checked against $base)}"
exit "$fail"
