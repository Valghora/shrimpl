# Shrimpl

Shrimpl (`:shrimpl`, Compose) builds, signs and installs web apps on the device from a bundled
template (`:template`, AndroidX Views + WebView), using pure-JVM logic in `:core`. It works on every
form factor; its primary users are on Googlebooks (Android laptops, not Chromebooks).

## What to read

| Before you… | Read |
|---|---|
| change any behavior | `docs/SHRIMPL_SPEC.md` (Shrimpl) or `docs/TEMPLATE_SPEC.md` (every web app), and `scripts/spec_map.sh <ID>` for each requirement it touches |
| change UI | R1.1 of `docs/SHRIMPL_SPEC.md`, the adaptive skill (`.claude/skills/adaptive/SKILL.md` and the reference it names for the feature) and the accessibility skill (`.claude/skills/accessibility/`) |
| decide anything about windows, panes or sizes | `docs/GOOGLEBOOKS.md`: size for those screens first |
| add or change a feature a store may police (updates, install methods, permissions, a dependency) | `docs/STORES.md`: what each store allows |
| depart from a spec, a guideline or a skill | `docs/DEVIATIONS.md`: it may already be decided; if not, it gets a row |
| write or change tests | `docs/TESTING.md`, and the testing-setup skill (`.claude/skills/testing-setup/SKILL.md`) |
| touch the build, Gradle or a dependency | `docs/BUILD_NOTES.md` |
| change releases, signing, CI, the F-Droid recipe, or anything a store polices | the store distribution skill (`.claude/skills/android-store-distribution/SKILL.md`) |
| use a vendored skill | `docs/SKILLS.md`: which skill for which work |
| set up a new machine | `scripts/setup_agent_env.sh` (`.agents/environment.json` points cloud agents to it; Claude Code's session-start hook runs it). It also sets this repository's git identity to the owner's when git would commit as an agent, and installs the git hooks in `.githooks` |

Skills live in `.claude/skills/<name>/SKILL.md`. An agent that doesn't load them on its own reads that
file whenever this guide or `docs/SKILLS.md` names the skill.

Keep the documents in step with the code: a change that alters a requirement updates the spec in the
same commit, and a deviation gets its row in the same commit.

## Non-negotiables

1. **Architecture neutrality first (R0).** Every APK runs natively on arm64-v8a, armeabi-v7a, x86_64
   and x86 with no translation layer.
   - The template, and every web app, contains no native code: no `.so`, NDK, JNI, `abiFilters` or
     ABI splits. Check every new template dependency for native code.
   - Shrimpl adds no native code of its own; a third-party native library is allowed only if it
     ships for all four ABIs.
   - Building web apps on the device stays pure Kotlin/Java (apksig, the manifest patcher); never run
     or bundle native tools such as aapt2.
2. **Adaptive by default.** Every UI change follows the adaptive skill and the Adaptive app quality
   guidelines, as R1.1 applies them, and the accessibility skill (labels, roles and state,
   headings, touch targets, contrast):
   - layout from window size classes, never device type or hard-coded widths;
   - user input and dialog state in `rememberSaveable` or a ViewModel; never add `configChanges` to
     Shrimpl;
   - Navigation 3 with scene strategies for multi-pane layouts (no `ListDetailPaneScaffold`);
   - 48 dp touch targets, a tooltip on every icon-only button (`TooltipIconButton`), right-click menus
     where long press has one, keyboard shortcuts listed in the Keyboard Shortcuts Helper.
3. **No suppressions.** No Kotlin `@Suppress`, no `@SuppressLint` (the single exception:
   `SetJavaScriptEnabled` on the template's `applyWebSettings`), no lint baselines, disabled checks,
   lowered thresholds, or deleted or weakened tests. Lint reports 0 errors. After three failed fix
   attempts, stop and report the log.
4. **`:core` is pure JVM.** No `android.*`, `androidx.*` or `com.google.android.*` imports; line
   coverage stays at or above 95 %.
5. **The template stays small.** AndroidX Views only (T1.1), no site values in its code or resources.
   Raise `shrimpl.templateVersion` in `gradle.properties` whenever template code or resources change
   (R11.4).
6. **Versions (R11.8).** Each change merged to develop raises the version of each APK it changes by one
   in its last part (`shrimpl.appVersion`, `shrimpl.templateVersion`; 1.1.9, then 1.2.0); a template
   change raises both, since Shrimpl bundles the template. `shrimpl.appVersionCode` changes with
   `shrimpl.appVersion` (1.2.0 is 120), or the build fails. A branch raises each version once, by one
   step, however many commits or tweaks it takes. A new major version only on the owner's
   explicit instruction; past x.9.9, ask.
7. **SDK checks.** minSdk is 36 (Android 16), so never guard APIs at or below 36; an API from 37 needs
   an `SDK_INT` check and a fallback. Each androidx.webkit call sits
   directly inside its own nested `WebViewFeature.isFeatureSupported` check.
8. **Comments stay true.** Follow the code-comments skill (`.claude/skills/code-comments/SKILL.md`):
   why, not what; no history; requirement IDs in the KDoc of the implementing declaration;
   `Invariant:` markers kept true.

## Text and color

- Settings descriptions (the text under a setting) end with a period when they are two or more
  sentences, or contain punctuation (a comma, hyphen, parentheses, a period; an apostrophe doesn't
  count); a single sentence without any goes without one.
- Other text (labels, titles, errors, notifications, toasts, dialogs) has no ending period unless it
  is two or more sentences.
- Settings wording follows `docs/SHRIMPL_SPEC.md` R1.6: a switch's label and description stay fixed
  (the description says what it does when on); a choice describes the selected value; descriptions
  start with a present-tense verb; "select", not "tap" or "click".
- Colors follow `ui/common/Notice.kt` and the theme: Info follows the Material theme; Caution, Error,
  Success and Update (blue, Shrimpl's own updates) use pastel containers with dark text in both
  themes; status text on plain surfaces is pastel in dark theme and deep in light theme. None is
  harmonized with the theme, except home badges and row buttons under the Badge theme setting (R2.5).

## Tests

- Shrimpl's Compose screens: Robolectric in `shrimpl/src/test` (layout at the testing-setup skill's
  nine window sizes, what a state shows, simple interactions, state surviving recreation). With every
  change, look for behavior worth a new test and add it where it makes sense; a layout or state bug
  found on a device gets a test that would have caught it.
- The template's WebView and bridges, and real installs: emulator tests. A change to them adds or
  updates one. What the emulator can't do (hinges, Shevery and Root, TalkBack, how it looks) is named
  in `docs/TESTING.md`; how a screen looks and feels, and what needs hardware, is confirmed on the
  owner's devices.

## Verify

```bash
git fetch -q origin develop
./gradlew $GRADLE_FLAGS --console=plain :core:check :template:testDebugUnitTest :template:lintRelease \
  :template:assembleRelease :shrimpl:testStandardDebugUnitTest :shrimpl:testPlayDebugUnitTest \
  :shrimpl:lintStandardRelease :shrimpl:lintPlayRelease :shrimpl:assembleStandardDebug :shrimpl:assemblePlayDebug
scripts/check_native_code.sh --none template/build/outputs/apk/release/template-release-unsigned.apk
scripts/check_native_code.sh --all-abis shrimpl/build/outputs/apk/standard/debug/shrimpl-standard-debug.apk
scripts/check_native_code.sh --all-abis shrimpl/build/outputs/apk/play/debug/shrimpl-play-debug.apk
scripts/check_page_alignment.sh template/build/outputs/apk/release/template-release-unsigned.apk \
  shrimpl/build/outputs/apk/standard/debug/shrimpl-standard-debug.apk shrimpl/build/outputs/apk/play/debug/shrimpl-play-debug.apk
scripts/check_comments.sh --diff origin/develop
scripts/check_docs.py --diff origin/develop
scripts/check_rules.sh --diff origin/develop --lint
scripts/check_prerelease_deps.sh
```

`$GRADLE_FLAGS` comes from `scripts/setup_agent_env.sh`; without it the commands work as well. The
`--diff` checks stop with exit 2 when `origin/develop` is missing, which the fetch on the first line
prevents. `check_rules.sh` checks what rules 3, 4 and 6 make mechanical, and that every lint warning
is one `docs/BUILD_NOTES.md` allows.
There is no emulator in cloud agent containers (no KVM, and ARM images can't run on an x86 host).
Instrumented tests run in CI, in the Emulator workflow, which takes about 14 minutes and doesn't run on
pushes; it is required only before a merge into `main`.

## Workflow

- **Branches (R12.5).** `develop` is where work lands; `main` holds releases. Branch from `develop`
  for new work and offer to merge into `develop` only. Never commit to, merge into or tag `main`
  unless the owner explicitly says so. Commit locally as work is done. Never force-push.
- **Commit identity (the owner's account, never Claude).** Commit and push as the owner's GitHub
  account: set git `user.name` to `Alexander Vice` and `user.email` to
  `27653108+Valghora@users.noreply.github.com`. A fresh cloud session's git defaults to `Claude`;
  `scripts/setup_agent_env.sh` sets the owner's identity in this repository (unless someone has set
  their own name), but check `git config user.name` before the first commit of a session all the
  same. Never add a `Co-Authored-By: Claude` or `Claude-Session:` trailer to a commit message, or a
  "Generated with Claude Code" line to a pull request description. These and the other irreversible
  git rules have guards: `.githooks/commit-msg` refuses the trailers, `.githooks/pre-push` refuses
  pushes to main, tags, deleting a branch and force-pushes, and `.claude/settings.json` turns off
  Claude Code's attribution and denies those commands and `--no-verify`. A guard that refuses is
  right: never work around one.
- **Documentation only:** a branch that changes only docs and Markdown needs no workflow run before
  either merge below; the spec rereading still applies.
- **Before a merge to develop:**
  1. Run `scripts/spec_map.sh` for each requirement the branch touched and reread those spec lines
     against the change: no check compares the spec's prose with what the code does.
  2. Only once the owner says to merge: dispatch the Android workflow on the branch
     (`gh api -X POST repos/Valghora/shrimpl/actions/workflows/android.yml/dispatches -f ref=<branch>`)
     and merge when it is green on the branch's last commit. Pushes never run CI, so don't wait on it
     before then. The Emulator workflow isn't required here; dispatch it by hand only to try a test.
     A branch that changes Gradle files, dependency versions or the F-Droid recipe also needs the
     F-Droid workflow (R12.7) green: `.../workflows/fdroid.yml/dispatches -f ref=<branch>`.
- **A merge to main, only when the owner says so** (a release):
  1. On develop, rename `## Unreleased` in `CHANGELOG.md` to `## <version>` (`shrimpl.appVersion`):
     that section is the release's notes (R12.6), and the Release workflow fails without it. Add its
     summary, at most 500 characters, as
     `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for F-Droid (docs/fdroid/README.md).
  2. Dispatch the Android, the Emulator and the F-Droid workflow on `develop` (pushes never run CI):
     `gh api -X POST repos/Valghora/shrimpl/actions/workflows/android.yml/dispatches -f ref=develop`,
     `gh api -X POST repos/Valghora/shrimpl/actions/workflows/emulator.yml/dispatches -f ref=develop` and
     `gh api -X POST repos/Valghora/shrimpl/actions/workflows/fdroid.yml/dispatches -f ref=develop`.
     `docs/TESTING.md` says how to read a failure.
  3. Merge `develop` into `main` only with the Android, the Emulator and the F-Droid workflow green
     on `develop`'s last commit, the Emulator one with `tests` left empty (the whole suite). Main takes
     changes only through a pull request with the Build check passing, so open one from `develop`
     once those runs pass: the check looks them up by develop's files, and so does the Release
     workflow
     (`gh api repos/Valghora/shrimpl/pulls -f head=develop -f base=main ...`) and merge it with a
     merge commit.
  4. Until F-Droid builds Shrimpl as it is published, the merge publishes nothing on its own: once the
     owner says to publish, dispatch the Release workflow (R12.6) on main
     (`gh api -X POST repos/Valghora/shrimpl/actions/workflows/release.yml/dispatches -f ref=main`;
     add `-f 'inputs[prerelease]=true'` for a release users shouldn't be offered). It
     tags the merge `v<version>` (`shrimpl.appVersion`) and publishes it; check that it published.
     Nobody pushes tags (cloud agent sessions can't push them). "Merge into main" always means a release: if the version on develop
     is already released and the merge changes more than documentation, ask first.
- **APK, only when asked** ("Build and push it, then send the APK"): run the Verify checks locally,
  push the branch (no workflow run), and send `shrimpl-standard-debug.apk`, built after deleting
  `shrimpl/build/outputs/apk/standard/debug/` (docs/BUILD_NOTES.md, "Debug APK size"); the Play
  build (R12.8) only when the owner asks for it.
- **Release APK, only when the owner asks for a release build:**
  `:shrimpl:assembleStandardRelease -Pshrimpl.signWithDebugKey=true` locally (without the property it is
  unsigned), then the R0 check on it. A published release comes only from the Release
  workflow (R12.6), run by hand on main.
- **Push back** before following an owner instruction that goes starkly against a standard (Android's
  adaptive and large-screen guidance, Material, accessibility such as WCAG, the vendored skills): say
  which standard, what it costs users, and the closest option that meets both; then do what the owner
  decides and record the deviation in `docs/DEVIATIONS.md`.
- **Vendored skills.** Google's android/skills are vendored unchanged in `.claude/skills/`. Use the
  one that matches the work and follow it unless `docs/DEVIATIONS.md` says otherwise. Never edit a
  vendored skill. At the start of each session, check every vendored skill for an upstream update
  with `scripts/android_skills.sh check` (Claude Code's session-start hook runs it for you and
  prints one summary line). When it reports an update, raise it with the owner at the start of the
  session, then carry on with the task unless they say otherwise; they decide whether to check that
  skill's update against the project. Only on a yes: run `scripts/android_skills.sh update
  <name>`, review the diff against `docs/DEVIATIONS.md`, commit it on its own and report what
  changed. Bring a new upstream skill to the owner with a recommendation before adopting it.
- **Change log.** A change users notice adds a plain-words line under `## Unreleased` in
  `CHANGELOG.md` (add that heading above the newest version if it is missing) (New, Changed or Fixed; no requirement IDs), in the same branch. Shrimpl shows it
  after an update (R14.7), and the release's notes are that section (R12.6), so it holds only what
  users notice: nothing about the repository, its documents, tests or tooling. A release renames
  `## Unreleased` to its version.
- **Findings.** Record new toolchain or platform findings in `docs/BUILD_NOTES.md`.
