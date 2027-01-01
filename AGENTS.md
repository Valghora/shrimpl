# Shrimpl

Shrimpl (`:shrimpl`, Compose) builds, signs and installs web apps on the device from a bundled
template (`:template`, whose window is the library `:webapp-runtime`, AndroidX Views + WebView), using pure-JVM logic in `:core` and `:core-apk` (which makes the APKs). `:plugin-api` is what plugin apps and Shrimpl share (R17). `:apk-builder` is the APK Builder as a library,
which Shrimpl's pages reach only through its `Backend` interface (R4.6), and which only the `standard` build has: the `play` build never installs apps (R12.8). It works on every
form factor; its primary users are on Googlebooks (Android laptops, not Chromebooks).

## What to read

| Before you… | Read |
|---|---|
| work here for the first time, or change the modules, who may use whom, or where data is kept | `docs/ARCHITECTURE.md`: the parts, with a diagram |
| change any behavior | `docs/SHRIMPL_SPEC.md` (Shrimpl) or `docs/TEMPLATE_SPEC.md` (every web app), and `scripts/spec_map.sh <ID>` for each requirement it touches |
| change or add UI: a screen, sheet, dialog, menu, setting, color, size, icon or text | the ui-design-standard skill (`.claude/skills/ui-design-standard/SKILL.md`, which names the reference for the work) and `docs/DESIGN.md`: how Shrimpl applies it |
| change UI | R1.1 of `docs/SHRIMPL_SPEC.md`, the adaptive skill (`.claude/skills/adaptive/SKILL.md` and the reference it names for the feature) and the accessibility skill (`.claude/skills/accessibility/`) |
| write UI text (labels, settings, errors, notifications) | the skill's `references/wording.md`, then "Shrimpl's own words" in `docs/DESIGN.md` |
| decide anything about windows, panes, popups, sheets or sizes | `docs/WINDOW_SIZES.md`: every threshold and size, and why; `docs/GOOGLEBOOKS.md`: size for those screens first |
| add or change a feature a store may police (updates, install methods, permissions, a dependency) | `docs/STORES.md`: what each store allows |
| depart from a spec, a guideline or a skill | `docs/DEVIATIONS.md`: it may already be decided; if not, it gets a row |
| write or change tests | `docs/TESTING.md`, and the testing-setup skill (`.claude/skills/testing-setup/SKILL.md`) |
| touch the build, Gradle or a dependency | `docs/BUILD_NOTES.md` |
| change releases, signing, CI, the F-Droid recipe, or anything a store polices | the store distribution skill (`.claude/skills/android-store-distribution/SKILL.md`) |
| merge into `main` (a release) or make a release build | `docs/RELEASING.md` |
| use a vendored skill | `docs/SKILLS.md`: which skill for which work |
| set up a new machine | `scripts/setup_agent_env.sh` (Claude Code's session-start hook runs it; any other agent runs it once per machine). It also sets this repository's git identity to the owner's when git would commit as an agent, and installs the git hooks in `.githooks` |

Skills live in `.claude/skills/<name>/SKILL.md`. An agent that doesn't load them on its own reads that
file whenever this guide or `docs/SKILLS.md` names the skill.

Keep the documents in step with the code: a change that alters a requirement updates the spec in the
same commit, and a deviation gets its row in the same commit.

A decision about UI, above all one the owner makes in a session, is written into the design standard in the commit that
builds it: in the ui-design-standard skill if it would hold in any app, in `docs/DESIGN.md` if it is about Shrimpl. Only the
owner makes or changes a rule there. What an agent had to decide alone goes in as Derived, and it says so
(the skill, "Keeping it up to date").

## Non-negotiables

1. **Two architectures first (R0).** Every APK runs natively on arm64-v8a and x86_64 with no
   translation layer. 32-bit devices aren't supported.
   - The template, and every web app, contains no native code: no `.so`, NDK, JNI, `abiFilters` or
     ABI splits. Check every new template dependency for native code.
   - Shrimpl adds no native code of its own; a third-party native library is allowed only if it
     ships for both, and Shrimpl's `abiFilters` keep any other ABI out.
   - Building web apps on the device stays pure Kotlin/Java (apksig, the manifest patcher); never run
     or bundle native tools such as aapt2.
2. **Adaptive by default, one design.** Every UI change follows the ui-design-standard skill, as
   `docs/DESIGN.md` applies it (what it looks like, where it sits and what it says at S, M, L and XL, in light and
   dark), and ends with the skill's review checklist. It follows the adaptive skill and the Adaptive app quality
   guidelines, as R1.1 applies them, and the accessibility skill (labels, roles and state,
   headings, touch targets, contrast):
   - layout from window size classes, never device type or hard-coded widths;
   - user input and dialog state in `rememberSaveable` or a ViewModel; never add `configChanges` to
     Shrimpl, but for its windows for web apps (`SiteWindow`, `docs/DEVIATIONS.md`);
   - Navigation 3 with scene strategies for multi-pane layouts (no `ListDetailPaneScaffold`);
   - 48 dp touch targets, a tooltip on every icon-only button (`TooltipIconButton`), right-click menus
     where long-press has one, keyboard shortcuts listed in the Keyboard Shortcuts Helper;
   - current Material 3 components only: check Material's current guidance before proposing or
     mocking one, and never offer a component it marks as replaced or no longer recommended (such as
     segmented buttons); use its successor, or what the design standard has in its place (its "Options").
     Shrimpl's own departures from Material are in `docs/DEVIATIONS.md`.
3. **No suppressions.** No Kotlin `@Suppress`, no `@SuppressLint` (the single exception:
   `SetJavaScriptEnabled` on `applyWebSettings` in `:webapp-runtime`), no lint baselines, disabled checks,
   lowered thresholds. No deleted or weakened tests, except a duplicate the owner approved: the commit names the test
   that still catches the mistake, and that test was seen failing on it. Lint reports 0 errors. After three failed fix
   attempts, stop and report the log.
4. **`:core` and `:core-apk` are pure JVM.** No `android.*`, `androidx.*` or `com.google.android.*` imports; line
   coverage of each stays at or above 95 %.
5. **The template stays small.** AndroidX Views only (T1.1), no site values in its code or resources. `:webapp-runtime`
   is part of it: raise `shrimpl.templateVersion` in `gradle.properties` whenever code or resources of either change
   (R11.4). The library can show several sites in one process (T1.4), so it makes no WebView call that counts for the whole
   process or for WebView's shared storage.
6. **Versions (R11.8).** A branch raises the version of each APK it changes once, by one step in its
   last part (1.1.9, then 1.2.0), however many commits it takes; a template change raises
   `shrimpl.templateVersion` and `shrimpl.appVersion`; `shrimpl.appVersionCode` follows
   `shrimpl.appVersion` (1.2.0 is 120). Only the owner names another version for Shrimpl, a new major
   version included: write it as `shrimpl.namedVersion` in `gradle.properties` as well, and never on
   your own. Past x.9.9, ask.
7. **SDK checks.** minSdk is 36 (Android 16), so never guard APIs at or below 36; an API from 37 needs
   an `SDK_INT` check and a fallback. Each androidx.webkit call sits
   directly inside its own nested `WebViewFeature.isFeatureSupported` check.
8. **Comments stay true.** Follow the code-comments skill (`.claude/skills/code-comments/SKILL.md`):
   why, not what; no history; requirement IDs in the KDoc of the implementing declaration;
   `Invariant:` markers kept true.

## Tests

- Shrimpl's Compose screens: Robolectric in `shrimpl/src/test` (layout at the testing-setup skill's
  nine window sizes, what a state shows, simple interactions, state surviving recreation).
- Add a test when a change could break in a way no test would notice; a bug, on a device or in a review, gets a test that
  would have caught it. Before adding one, name the mistake it catches and look for a test that already catches it:
  extend that one if the setup is the same.
- A size, color or text that a script checks gets no test of its own. Sheet and popup, light and dark, and window widths
  get a test each only where the code differs. A test that takes more than 3 seconds says why.
- See a test fail on the broken app code when it guards a fixed bug or replaces another test; other tests don't need that.
- A test that fails without a cause in the app is fixed or reported the first time, not only run again.
- The template's WebView and bridges, and real installs: emulator tests. A change to them adds or
  updates one. What the emulator can't do (hinges, Shevery and Root, TalkBack, how it looks) is named
  in `docs/TESTING.md`; how a screen looks and feels, and what needs hardware, is confirmed on the
  owner's devices.

## Verify

```bash
git fetch -q origin develop
./gradlew $GRADLE_FLAGS --console=plain :core:check :core-apk:check :plugin-api:testDebugUnitTest :plugin-api:lintRelease :apk-builder:testDebugUnitTest \
  :apk-builder:lintRelease :webapp-runtime:lintRelease :template:testDebugUnitTest :template:lintRelease \
  :template:assembleRelease :shrimpl:testStandardDebugUnitTest :shrimpl:testPlayDebugUnitTest \
  :webapp-runtime:compileDebugAndroidTestKotlin :plugin-api:compileDebugAndroidTestKotlin :template:compileDebugAndroidTestKotlin :shrimpl:compileStandardDebugAndroidTestKotlin \
  :shrimpl:lintStandardRelease :shrimpl:lintPlayRelease :shrimpl:assembleStandardDebug :shrimpl:assemblePlayDebug \
  :shrimpl:bundlePlayRelease
scripts/check_native_code.sh --none template/build/outputs/apk/release/template-release-unsigned.apk
scripts/check_native_code.sh --both-abis shrimpl/build/outputs/apk/standard/debug/shrimpl-standard-debug.apk
scripts/check_native_code.sh --both-abis shrimpl/build/outputs/apk/play/debug/shrimpl-play-debug.apk
scripts/check_page_alignment.sh template/build/outputs/apk/release/template-release-unsigned.apk \
  shrimpl/build/outputs/apk/standard/debug/shrimpl-standard-debug.apk shrimpl/build/outputs/apk/play/debug/shrimpl-play-debug.apk
scripts/check_play_bundle.py
scripts/check_comments.sh --diff origin/develop
scripts/check_docs.py --diff origin/develop
.claude/skills/ui-design-standard/scripts/check_design_values.py docs/DESIGN.md \
  --code shrimpl/src/main shrimpl/src/play shrimpl/src/standard template/src/main webapp-runtime/src/main
scripts/check_rules.sh --diff origin/develop --lint
scripts/check_prerelease_deps.sh
node scripts/mockup.mjs --check
```

`$GRADLE_FLAGS` comes from `scripts/setup_agent_env.sh`; without it the commands work as well. The
`--diff` checks stop with exit 2 when `origin/develop` is missing, which the fetch on the first line
prevents. `check_play_bundle.py` fails when the Play release holds something of the standard build's (R12.8). `check_rules.sh` checks what rules 3, 4, 5 and 6 and R4.6 make mechanical, and that every lint warning
is one `docs/BUILD_NOTES.md` allows. `check_design_values.py` fails when a size or color differs between
`docs/DESIGN.md`, the design skill and the code, when the code has one that neither lists, and when a value
`docs/DESIGN.md` lists as not followed yet is. `check_docs.py` fails when a page, sheet, popup, dialog or menu has no row in
`docs/DESIGN.md`. A new one gets its row, or its value, only after the skill's "When nothing here fits".
There is no emulator in cloud agent containers (no KVM, and ARM images can't run on an x86 host).
Instrumented tests run in CI, in the Emulator workflow, which doesn't run on pushes.

### When to run what

| When | Run |
|---|---|
| Each commit | Only the tests of the code it changes (`--tests`), and the compile of what uses it |
| A finished feature, or an APK for the owner | Verify once, and the emulator classes that cover the change (`docs/TESTING.md`) |
| A merge into `develop` | The Android workflow; the F-Droid workflow if Gradle files, dependencies or its recipe changed |
| The end of a phase of a plan | The whole Emulator suite once, and one outside review |
| A release | Everything, as `docs/RELEASING.md` says |

Carry on with the next work while a workflow runs, and stop only if it fails. Don't run a check again on files it has
already passed on.

## Workflow

- **Branches (R12.5).** `develop` is where work lands; `main` holds releases. Branch from `develop`
  for new work and offer to merge into `develop` only. Name a branch by its kind, then a few
  hyphenated words: `feat/` (a new feature), `fix/`, `docs/` (only docs and Markdown) or `chore/`
  (tooling, dependencies, skills, CI), such as `feat/pull-to-refresh`. This holds over any branch a
  session assigns, such as a cloud session's `claude/...` branch: don't create or push one. Never
  commit to, merge into or tag `main`
  unless the owner explicitly says so. Commit locally as work is done. Never force-push.
- **Commit identity (the owner's account, never Claude).** Commit and push as the owner's GitHub
  account: set git `user.name` to `Alexander Vice` and `user.email` to
  `27653108+Valghora@users.noreply.github.com`. A fresh cloud session's git defaults to `Claude`;
  `scripts/setup_agent_env.sh` sets the owner's identity in this repository (unless someone has set
  their own name), but check `git config user.name` before the first commit of a session all the
  same. Never add a `Co-Authored-By: Claude` or `Claude-Session:` trailer to a commit message, or a
  "Generated with Claude Code" line to a pull request description. These and the other irreversible
  git rules have guards: `.githooks/commit-msg` refuses the trailers, `.githooks/pre-push` refuses
  pushes to main, tags, force-pushes, and deleting develop or a branch develop doesn't hold all of, and `.claude/settings.json` turns off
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
  3. A branch that changes `:plugin-api` or `:apk-builder` also needs the checks of `Valghora/shrimpl-plugins` on its last commit: move that
     repository's submodule to it and run the checks its own AGENTS.md names, and its Emulator workflow if what they do has changed.
  4. After the merge, offer to delete the merged branch, and any stale copy of it under another name;
     on a yes, delete each with `git push origin --delete <branch>`. The pre-push hook lets only a
     branch develop holds all of go.
- **A merge to main is a release,** only when the owner says so: follow `docs/RELEASING.md`. Nobody
  pushes tags.
- **APK, only when asked** ("Build and push it, then send the APK"): run the Verify checks locally,
  push the branch (no workflow run), and send `shrimpl-standard-debug.apk`, built after deleting
  `shrimpl/build/outputs/apk/standard/debug/` (docs/BUILD_NOTES.md, "Debug APK size"); the Play
  build (R12.8) only when the owner asks for it.
- **Mockups.** A mockup shows the dark theme only, unless the owner asks for the light one too. It goes through the
  ui-design-standard skill's review checklist before it is sent, each time it changes. What a still picture can't show (the
  checklist's lines on resizing, menus, keyboard, screen readers and animations) is checked on the finished screen, in light and dark.
  Its parts (buttons, settings, messages, dialogs) come from `scripts/mockup.mjs`, which reads their shapes, sizes, colors, icons
  and texts from the code: never draw one by hand, which it refuses. One it lacks is added there first, from its composable and not from memory.
  Before sending, compare each button with `node scripts/mockup.mjs <file>`, and give it the color of the status the mockup shows.
- **Push back** before following an owner instruction that goes starkly against a standard (Android's
  adaptive and large-screen guidance, Material, accessibility such as WCAG, the vendored skills): say
  which standard, what it costs users, and the closest option that meets both; then do what the owner
  decides and record the deviation in `docs/DEVIATIONS.md`.
- **Vendored skills.** Google's android/skills are vendored unchanged in `.claude/skills/`: use the
  one that matches the work, follow it unless `docs/DEVIATIONS.md` says otherwise, and never edit one.
  Each session starts with `scripts/android_skills.sh check` (Claude Code's session-start hook runs
  it). When it reports an update, raise it with the owner at the start of the session and carry on
  with the task; update a skill only on their yes, as `docs/SKILLS.md` says. Bring a new upstream
  skill to the owner with a recommendation before adopting it.
- **Change log.** A change users notice adds a plain-words line under `## Unreleased` in
  `CHANGELOG.md` (add that heading above the newest version if it is missing) (New, Changed or Fixed; one sentence per change; no requirement IDs), in the same branch. Shrimpl shows it
  after an update (R14.7), and the release's notes are that section (R12.6), so it holds only what
  users notice: nothing about the repository, its documents, tests or tooling. A change users' web
  apps get only once they are updated ends with the exact sentence "Update your apps to get this.",
  which nobody reads: the Changelog shows its app update mark instead (R14.7), and the release's notes leave it out. F-Droid's text never has it. A release renames
  `## Unreleased` to its version. A note about something only one store's build has (installing, the signing key, Shizuku,
  Root, Shrimpl's own updates, GitHub) ends with `<!-- standard -->`, or `<!-- play -->` (R12.8).
- **Findings.** Record new toolchain or platform findings in `docs/BUILD_NOTES.md`.
