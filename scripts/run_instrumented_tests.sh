#!/usr/bin/env bash
# Runs the debug instrumented tests of both modules on the booted emulator (docs/SHRIMPL_SPEC.md R12.4), in
# one Gradle invocation: a second one costs a minute of startup and configuration. --continue lets the second
# module run when the first fails, so a run shows every failure at once.
# A module that reports zero tests is run again alone, and fails the job if it still reports none: Gradle
# counts a run in which the instrumentation died at once as a pass, and a green job with no tests is worse
# than a red one (found 2026-11-08, when the template's tests silently didn't run).
set -uo pipefail

modules=(template shrimpl)
# ONLY_TESTS=module:class runs that one module, filtered to that class (or class#method), for trying a test.
filter=()
if [[ -n "${ONLY_TESTS:-}" ]]; then
  modules=("${ONLY_TESTS%%:*}")
  filter=("-Pandroid.testInstrumentationRunnerArguments.class=${ONLY_TESTS#*:}")
  echo "::warning::running only ${ONLY_TESTS}; a merge needs the whole suite"
fi
# Shrimpl's instrumented tests run on its standard build (R12.8), which has every install method.
task_of() { if [[ $1 == shrimpl ]]; then echo ":shrimpl:connectedStandardDebugAndroidTest"; else echo ":$1:connectedDebugAndroidTest"; fi; }
tasks=()
for module in "${modules[@]}"; do tasks+=("$(task_of "$module")"); done

# Prints "tests failures errors" from the <testsuites> total of a module's result files.
summarize() {
  local tests=0 failures=0 errors=0 xml head
  # A flavored module writes its results a folder further down, so the files are found at any depth.
  while IFS= read -r xml; do
    head="$(grep -o -m1 '<testsuites [^>]*>' "$xml" | head -1)"
    tests=$((tests + $(grep -o 'tests="[0-9]*"' <<<"$head" | grep -o '[0-9]*' || echo 0)))
    failures=$((failures + $(grep -o 'failures="[0-9]*"' <<<"$head" | grep -o '[0-9]*' || echo 0)))
    errors=$((errors + $(grep -o 'errors="[0-9]*"' <<<"$head" | grep -o '[0-9]*' || echo 0)))
  done < <(find "$1/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' 2>/dev/null)
  echo "$tests $failures $errors"
}

# --no-parallel: both tasks drive the one emulator, and run side by side they uninstall each other's app.
./gradlew --console=plain --no-daemon --no-parallel --continue \
  "${tasks[@]}" "${filter[@]}" -x :template:lintVitalRelease
first_rc=$?
# Kept now, since smoke_release.sh clears the device's log: when the instrumentation dies before its first test,
# nothing else says why.
OUT="${EMULATOR_DIR:-$PWD/emulator-out}"
mkdir -p "$OUT"
"${ANDROID_HOME:-/opt/android-sdk}/platform-tools/adb" logcat -d -v threadtime > "$OUT/tests-logcat.txt" 2>&1 \
  || echo "::warning::couldn't save the tests' logcat"

status=0
any_failed=0
for module in "${modules[@]}"; do
  read -r tests failures errors <<<"$(summarize "$module")"
  echo "[run_instrumented_tests] $module: $tests tests, $failures failures, $errors errors"
  if [[ $tests -eq 0 ]]; then
    echo "::warning::$module reported 0 tests; running it again alone"
    ./gradlew --console=plain --no-daemon "$(task_of "$module")" "${filter[@]}" --rerun -x :template:lintVitalRelease
    read -r tests failures errors <<<"$(summarize "$module")"
    echo "[run_instrumented_tests] $module again: $tests tests, $failures failures, $errors errors"
  fi
  if [[ $tests -eq 0 ]]; then
    echo "::error::$module reported no tests"
    status=1
  fi
  if [[ $failures -gt 0 || $errors -gt 0 ]]; then
    echo "::error::$module had $failures failures and $errors errors"
    status=1
    any_failed=1
  fi
done

# Gradle failed but no module shows a failed test: a build or install problem that must not pass.
if [[ $first_rc -ne 0 && $any_failed -eq 0 && $status -eq 0 ]]; then
  echo "::error::Gradle exited $first_rc with no failed test in the results"
  status=1
fi
exit $status
