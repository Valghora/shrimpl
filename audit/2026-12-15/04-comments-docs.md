# Phase 4 Audit: Comment Quality, Conciseness, and Documentation Effectiveness

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/lucid-euler-4t5k4r` at `24fce0a` (working tree clean; source identical to `origin/develop` at `ade3e35` plus the committed Phase 1 to 3 reports).
- Date: 2026-12-15. Mode: read-only. No repository source, config or document was modified; this report is the only file written.
- Module and build context: `audit/2026-12-15/01-ci-build.md` (Phase 1). Findings already raised there (lint warning count in `docs/BUILD_NOTES.md`, page alignment missing from the AGENTS.md Verify block, the JDK 17 check in `scripts/setup_android_sdk.sh`) are cross-referenced, not repeated.
- The project's own comment standard is `.claude/skills/code-comments/SKILL.md` (why not what, no history, requirement IDs in the KDoc of the implementing declaration, `Invariant:` markers with a source, tests cite the IDs they verify). This audit scores against the task's four metrics and uses that skill as the project-specific yardstick for metric 4.

## 0. Method and limits

- Tools run (all read-only): `scripts/check_comments.sh` (pass: "references, TODOs and requirement traces are in order"), `python3 scripts/check_docs.py` (pass: "requirement IDs and paths are in order"), `scripts/spec_map.sh R5.1` and `R11.9`, `git grep` sweeps for narration, commented-out code, TODO/FIXME, `@param`/`@return`, `Invariant:` markers, and three throwaway scripts kept in the session scratchpad (not in the repository):
  - KDoc coverage heuristic: counts top-level and first-level non-private, non-override `fun`/`class`/`object`/`interface`/`val`/`var` declarations per source set and whether a `*/` or `//` line directly precedes them (annotations skipped).
  - KDoc `[Link]` resolver: checks every `[Name]` inside `/** */` against declaration and parameter names in the repository (7 hits, 6 of them false positives on enum constants; 1 real, finding A2).
  - Comment block length distribution (1,363 blocks in production code, median 1 line, longest 15).
  - `./gradlew :shrimpl:dependencies --configuration standardDebugAndroidTestRuntimeClasspath` to confirm a version stated in `docs/TESTING.md` (finding B5). It wrote only ignored build outputs.
- Read in full or in the relevant parts: `README.md`, `AGENTS.md`, `CLAUDE.md`, `CHANGELOG.md`, every file in `docs/` except the bodies of `SHRIMPL_SPEC.md` and `TEMPLATE_SPEC.md` (sampled through `spec_map.sh` and the checks), `docs/fdroid/README.md`, `.agents/environment.json`, `.claude/settings.json`, `scripts/setup_agent_env.sh`, the head of `scripts/check_comments.sh`; comment lines of `template/.../MainActivity.kt`, `shrimpl/.../ui/home/HomeScreen.kt`, `core/.../build/WebAppBuilder.kt`, and targeted parts of about 25 other source files named in the findings.
- Not inspected: the vendored skills under `.claude/skills/` other than `code-comments` (they are vendored unchanged by policy and out of scope), the bodies of most test files beyond their class KDoc, `template/src/main/assets/darkreader/darkreader.js` (vendored), the generated JavaScript embedded in Kotlin string constants (`FileAccessBridge.SCRIPT` and similar) beyond spot reads, and external URLs (no link was fetched; `check_docs.py` validates repository paths and anchors only).
- There is no `CONTRIBUTING.md`, no `ARCHITECTURE.md` and no module-level `README.md` under `core/`, `template/` or `shrimpl/` (`git ls-files | grep -i -E 'contributing|architecture|/readme'` returns only `README.md` and `docs/fdroid/README.md`). Their roles are taken by `AGENTS.md`, `docs/BUILD_NOTES.md`, `docs/TESTING.md` and the two specs; Part B evaluates those instead.

---

## Part A: Code comments

### A.1 Measurements

| Source set | Lines | Comment lines | Declarations (heuristic) | With KDoc or comment |
|---|---|---|---|---|
| `core/src/main` | 5,148 | 932 (18 %) | 304 | 264 (87 %) |
| `shrimpl/src/main` | 8,680 | 1,183 (14 %) | 309 | 280 (91 %) |
| `shrimpl/src/standard` | 601 | 67 (11 %) | 20 | 18 (90 %) |
| `template/src/main` | 4,282 | 506 (12 %) | 59 | 51 (86 %) |
| `core/src/test` | 3,586 | 321 (9 %) | 251 | 30 (12 %) |
| `shrimpl/src/test` | 2,699 | 236 (9 %) | 152 | 63 (41 %) |
| `template/src/androidTest` | 2,003 | 272 (14 %) | 86 | 43 (50 %) |
| `shrimpl/src/androidTest` | 990 | 122 (12 %) | 45 | 16 (36 %) |

- Of the production declarations the heuristic counts as undocumented (40 in `:core`, 29 in `:shrimpl`, 8 in `:template`, 2 in `standard`), about two thirds are `companion object`s, sealed-type cases (`BuildOutcome.Installed`, `UpdateResult.UpToDate`) and enum declarations whose names say everything, which the skill exempts. The rest are small public members such as `Releases.apkName`, `PageFileSink.write`/`finish`, `AdBlocker.forget`, `StringPool.encode`.
- No commented-out code (`git grep` for comment lines that start with `val`, `var`, `fun`, `if`, `return`, `import` or an assignment: 0 hits). No TODO or FIXME anywhere in Kotlin sources. No history narration caught by the skill's narration pattern; the 11 hits for "no longer", "has been", "previously" all describe behavior, not history.
- `@param`/`@return`/`@throws`/`@property` tags: 1 in all production code (`IconRenderer.kt:30`, finding A3). The house style is prose with `[name]` links, which the skill allows for non-library code.
- 19 `Invariant:` markers in 15 files; 7 of them are the same sentence about androidx.webkit feature checks (finding A1). 3 carry no source (finding A6).
- 35 KDoc blocks in production code open with a bare requirement ID (`/** T6.19: ...`, `* T3.1, T6.21: ...`) instead of the outcome sentence the skill asks for (finding A8).
- Test traceability: 9 of 23 `:core` test files, `shrimpl/src/test/.../SiteDiscoveryTest.kt`, `template/src/test/.../ProfileAssetTest.kt` and 2 of 8 `shrimpl/src/androidTest` files cite no requirement ID (finding A5).

### A.2 Scores

| Metric (weight) | Score | Rationale |
|---|---|---|
| 1. Documentation Coverage (25 %) | **88** | Production KDoc coverage is 86 to 91 % by a strict heuristic, and most misses are exempt by the project's own rule. Every non-obvious algorithm inspected carries a contract-level KDoc: `FilterEngine` (rule subset, data structure, thread safety), `ResourceTable` (table formats), `ManifestPatcher`, `SvgGlyph.PathData`, `WebAppBuilder`. Deductions: test code (12 % of `:core` test declarations, and 13 test files without a requirement ID), a few public members of shared types (`PageFileSink.write`/`finish`, `AdBlocker.forget`, `WrapLine.report`/`forget`) and one missing threading contract on a class used across threads (`DesktopSessionController`, finding A4). |
| 2. Redundancy and Signal-to-Noise (25 %) | **85** | No dead code, no TODOs, no history, median comment block of one line; comment density (12 to 18 %) is appropriate for a codebase this platform-quirk-heavy. Deductions: the same invariant sentence pasted into 7 files (A1), one fact said twice three lines apart (`CreateViewModel.kt:79,83`, A9), a tautological KDoc (`WebAppBuilder.kt:128`, A10), and long layout narratives in Compose code that restate dp values the next lines also state (`HomeScreen.kt:640-644`, `:491-492`, A11). |
| 3. Context and Rationale (25 %) | **93** | The strongest dimension. Comments consistently explain why: platform quirks with dated sources (`MainActivity.kt:184-188` Back in full screen, `HomeScreen.kt:452-454` DropdownMenu anchoring, `SvgGlyph.kt:100-103` PathParser miscounting), Android security reasoning (`MainActivity.kt:656-657` intent sanitising), threading (`MainActivity.kt:311`, `pageHost` `@Volatile` at `:1412`), and store/policy constraints. Cross-references to `docs/BUILD_NOTES.md` sections resolve. Deductions: a few rationale comments are vague where precision matters ("reads only what is safe there", `MainActivity.kt:689`, A4) or put the rationale on the wrong declaration (`FileAccessBridge.post` vs `fail`, A4). |
| 4. Standards and Formatting Compliance (25 %) | **79** | Consistent section headers (`// ----- Name -----`), consistent `[Name]` links, requirement IDs that all resolve (`check_comments.sh` passes). Deductions: one comment contradicted by the code and by lint (A1), one stale KDoc link (A2), one malformed `@param` with no summary sentence (A3), 3 of 19 invariants without the source the skill requires (A6), 35 KDoc blocks that lead with an ID rather than the outcome (A8), and 13 test files outside `spec_map.sh`'s reach (A5). |

**Weighted overall baseline: 0.25 x (88 + 85 + 93 + 79) = 86.25, reported as 86 / 100.**

For context: the CI-enforced checks (`check_comments.sh`, `check_docs.py`) verify references, IDs, paths and TODO hygiene, which is why metric 4's deductions are all of kinds no script can see: semantic contradiction, stale prose links, tag misuse and missing sources.

### A.3 Findings

- [SEVERITY: Medium] A1. An `Invariant:` marker states a rule the same files break, and lint flags the breaks
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:90-91` (in `install`), with `postMessage` calls at `:196`, `:211`, `:434`, `:438` (`onPicked`, `onFolderPicked`, `post`, `fail`); `template/src/main/java/com/valghora/shrimpl/webapp/ShareBridge.kt:33-34` (in `install`), with `reply.postMessage` at `:60` (`share`). The same sentence also sits in `DarkTheme.kt:68,86,103`, `EmptySpaceMenuBridge.kt:45`, `NotificationBridge.kt:43`, `PageDownloadBridge.kt:70`, `MainActivity.kt:536`.
  - Evidence: The marker reads "Invariant: each androidx.webkit call sits directly inside its own isFeatureSupported check, nested, never `a && b`" and cites T1.3. `JavaScriptReplyProxy.postMessage` is an androidx.webkit call, and the five calls above sit in no feature check. Phase 1's lint run reports exactly these five lines as `RequiresFeature` warnings (01-ci-build.md, 3.1). The marker is scoped by placement to `install()`, but its wording ("each androidx.webkit call") is file-wide, and `AGENTS.md` rule 7 uses the same file-wide wording.
  - Impact: The skill's own premise is that agents trust a comment over the code. An agent reading this marker will assume every webkit call in the file is guarded and will not add a check to new `postMessage` sites; a human reviewer will read lint's warnings as contradicting a stated invariant. The calls are probably safe in practice (a reply proxy only exists after `addWebMessageListener` ran behind the check), but the comment does not say so, which is the one thing a reader needs here.
  - Recommendation: Either guard the `postMessage` sites (Phase 1's recommendation; a template change, so `shrimpl.templateVersion` rises), or narrow the marker to what is true and say why the rest is safe. Suggested rewrite below (A.4, offender 1). Keep one copy of the rationale per file at the `install` function; the other six copies can shrink to `// Invariant: nested feature checks, one per androidx.webkit call (T1.3).`
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] A5. Requirement traceability breaks at the test layer: 13 test files cite no requirement ID
  - Location: `core/src/test/.../build/ManifestPatcherTest.kt:14` (KDoc "Runs against the real template manifest."), `core/src/test/.../build/SigningKeysTest.kt:12` (no KDoc), `core/src/test/.../records/AppOptionsSyncTest.kt:10` (no KDoc), `core/src/test/.../update/ChangelogTest.kt:6`, `.../records/RecordsAndFormTest.kt:23`, `.../discovery/DiscoveryFixturesTest.kt`, `.../icons/IconLayoutTest.kt`, `.../icons/SvgGlyphTest.kt`, `.../testing/TestTagsTest.kt`; `shrimpl/src/test/.../discovery/SiteDiscoveryTest.kt`; `template/src/test/.../ProfileAssetTest.kt`; `shrimpl/src/androidTest/.../AccessibilityChecksTest.kt`, `AccessibilityChecksAreLiveTest.kt`
  - Evidence: The skill says "Tests cite the IDs they verify in their KDoc, so a requirement leads to its test as well." `scripts/spec_map.sh R5.1` prints `-- tests (none)` although `SigningKeysTest` exercises the RSA 3072 key and certificate that R5.1 specifies. The production classes these tests cover cite R5.1/R5.2 (`SigningKeys.kt`), R7.5/R8.2 (`ManifestPatcher.kt`), R14.7 (`Changelog`), and ten IDs from R11.9 to T6.22 (`AppOptionsSync.kt`). `check_comments.sh` check 4 only requires a citation somewhere in code or tests, so it passes.
  - Impact: `spec_map.sh` is the routine the AGENTS.md workflow mandates before changing a requirement and before a merge. For these requirements it reports no test, so a change can look untested when it is tested, or a reviewer can miss which test to update.
  - Recommendation: Add a one-line class KDoc to each file naming the IDs it verifies, for example `/** The signing key and certificate (R5.1, R5.2). */` on `SigningKeysTest`. Optionally extend `check_comments.sh` to warn when a `*Test.kt` file cites no ID.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A2. Stale KDoc link to a property that does not exist
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:787-788` (`RowAction`)
  - Evidence: KDoc: "A row's action (R2.2): its label (taking the app's name), icon, and whether it is [urgent] (Fix)." The class is `RowAction(val label: Int, val icon: ImageVector, val tone: Tone, val onClick: () -> Unit)`; `git grep urgent -- '*.kt'` finds only this comment. The callers (`:506-508`) pass `Tone.ERROR`, `Tone.CAUTION`, `Tone.SUCCESS`.
  - Impact: A dangling `[link]` that Dokka would leave unresolved, and a description of a boolean model that the code replaced with a three-way tone.
  - Recommendation: See A.4, offender 2.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A3. Malformed `@param` with no summary sentence on a public renderer
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/icons/IconRenderer.kt:28-31` (`IconRenderer.render`)
  - Evidence: The only `@param` in production code documents two parameters in one tag ("`@param background and [foreground] are ARGB colors`"), mentions `[letter]` and `[source]` inside it, leaves the return value undescribed, and the KDoc has no first sentence, against the skill's "The first sentence says the outcome".
  - Impact: Dokka attaches the whole text to `background` only. Readers who stop at the first sentence (the skill's stated audience) get nothing.
  - Recommendation: See A.4, offender 3.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A4. Threading contracts missing or vague where code crosses threads
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:7-10` (class KDoc), `:14` (`private var config`), `:144` (`config = config.copy(...)`); `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:689` (`shouldInterceptRequest`); `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:431-439` (`post`, `fail`)
  - Evidence: `MainActivity.kt:689` says "T6.19: on WebView's network thread; reads only what is safe there." and calls `AdBlocker.intercept(request, controller, pageHost)`, which calls `controller.classify(url)` (`AdBlocker.kt:102`). `classify` reads `config`, a non-volatile `var` that the main thread reassigns (`DesktopSessionController.kt:144`). The controller's KDoc states no threading rule. In `FileAccessBridge`, `post()`'s KDoc "Reply proxies are used on the main thread." describes the rule, while `fail()`, which calls `reply.postMessage` directly and is therefore main-thread-only, has no comment; its 13 callers on the IO executor each wrap it in `main.post { ... }` by convention (`:159`, `:250-258`, `:298`, `:373-375`, `:396-398`).
  - Impact: "What is safe" is not checkable by a reader. The controller's cross-thread use is undocumented, so a later edit to `classify` (for example, reading the mutable `textZoom` or `isAwake`) has no warning. The `fail` contract lives only in a calling convention a new IO path can miss. (Phase 2 covers the related data race on `WebApp.profile`; this finding is about the comments only.)
  - Recommendation: State the contract at the declaration. See A.4, offenders 4 and 5.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A6. Three `Invariant:` markers have no source
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/data/AppSettings.kt:186`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/Notice.kt:41-43`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:794-795`
  - Evidence: The skill requires "The source is a requirement ID, a dated build note, or the test that guards it." `AppSettings.kt:186` ("the key keeps the switch's old name, so a saved choice survives the rename") names none. `Notice.kt:41` (7:1 contrast) is guarded by `shrimpl/src/test/.../ui/ToneTest.kt:56` (`everyStatusShadeMeetsTheHighContrastTarget`) but does not cite it. `HomeScreen.kt:794` (row button matches the tile badge) names neither a requirement nor a test. The other 16 markers carry a source.
  - Impact: An editor cannot tell whether the rule is enforced or how to check it; for the contrast rule, the guarding test exists but cannot be found from the comment.
  - Recommendation: `AppSettings.kt:186`: name the setting and requirement, for example `// Invariant: the key keeps its first name, so a saved "Selecting fixes first" choice (string resolve_on_tap) survives the rename (R2.5).` `Notice.kt:41`: append `(ToneTest.everyStatusShadeMeetsTheHighContrastTarget)`. `HomeScreen.kt:794`: append the requirement (R2.2, R2.6) and, if one exists, the test; otherwise add a Robolectric assertion that both use `badgeColors(tone)`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A7. The androidx.webkit invariant is pasted into seven files
  - Location: `DarkTheme.kt:68,86,103`; `EmptySpaceMenuBridge.kt:45`; `FileAccessBridge.kt:90`; `NotificationBridge.kt:43`; `PageDownloadBridge.kt:70`; `ShareBridge.kt:33`; `MainActivity.kt:536` (all under `template/src/main/java/com/valghora/shrimpl/webapp/`)
  - Evidence: 9 copies of the same two-line sentence; three of them in one file.
  - Impact: Noise, and a sentence that must be edited in nine places if the rule changes (it already needs one change, finding A1). The skill asks for "one comment per fact"; an `Invariant:` marker at each constrained site is intended, the full rationale at each is not.
  - Recommendation: Keep the full rationale once (TEMPLATE_SPEC T1.3 or `docs/BUILD_NOTES.md` "WebView features", which already explains lint's `a && b` limitation) and shorten each site to a one-line marker citing it.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A8. KDoc that leads with a requirement ID instead of the outcome
  - Location: 35 blocks, for example `template/.../MainActivity.kt:336` ("T3.1, T6.21: puts the wallpaper colors back..."), `:689` ("T6.19: on WebView's network thread..."), `:705`, `:1190`, `:1222`; `shrimpl/.../ui/home/HomeScreen.kt:598` ("R2.6: a tile in the theme's container color..."), `:790`
  - Evidence: `git grep -nE '^\s*/\*\* (R|T)[0-9]+(\.[0-9]+)*:'` returns 15 single-line blocks and `'^\s*\* (R|T)[0-9]+...:'` 20 multi-line ones in `*/src/main`. The skill: "The first sentence says the outcome ... Key information first; some readers stop there", and places IDs in parentheses (`/** Fix and Fix all (R11.7): ... */`). Most of the codebase follows that form, so these are inconsistent with the house style rather than a different style.
  - Impact: Minor. IDE hovers and agents that read only the first clause see an ID rather than what the declaration does.
  - Recommendation: Move the ID after the subject: `/** Puts the wallpaper colors back after a night mode change (T3.1, T6.21). ... */`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A9/A10. Redundant and tautological comments
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:79,83` (`setUrl`); `core/src/main/kotlin/com/valghora/shrimpl/core/build/WebAppBuilder.kt:128` (`templateVersion`)
  - Evidence: `CreateViewModel.kt:79` KDoc "a failed search starts over, since its error no longer applies" and the inline comment four lines later "A changed address starts over: an old failure no longer applies to it." say the same thing. `WebAppBuilder.kt:128`: "The template's version code: its own versionCode (R11.4, R11.8)." restates the name and omits the two facts a caller needs: it throws `BuildException` when the manifest or `versionCode` is missing.
  - Impact: Small noise; the tautology hides the function's failure contract, which the class's other KDoc consistently states (`iconFiles`, `build`).
  - Recommendation: See A.4, offenders 6 and 7.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A11. Long layout narratives in Compose code, some with undated "found on a device"
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:640-644`, `:479-483`, `:491-492`; `template/.../MainActivity.kt:338-339`
  - Evidence: `HomeScreen.kt:640-644` is five lines for one `LineHeightStyle` and one `minLines` choice and ends "(found on a device: it looked half again as tall)" with no date, where every other "found on a device" in the code carries one (`FormColumn.kt:141,168`, `EditScreen.kt:145`, `ContextMenuPopup.kt:79`). `MainActivity.kt:338-339` describes the bug in past tense ("so the app's menus and dialogs fell back to Material's baseline purple"), which reads as history.
  - Impact: Low. The content is mostly rationale, but verbosity in the most-edited Compose file dilutes the comments that carry rules (the three `Invariant:` markers in the same file).
  - Recommendation: Keep the why and drop what the code shows. See A.4, offender 8.
  - Scope Tag: `safe-local-fix`

### A.4 Worst comment offenders: before and after

1. **Contradicted invariant** (`template/.../FileAccessBridge.kt:90-91`, same text in `ShareBridge.kt:33-34`)

   Before:
   ```kotlin
   // Invariant: each androidx.webkit call sits directly inside its own isFeatureSupported check,
   // nested, never `a && b`: lint's RequiresFeature check can't follow anything else (T1.3).
   ```
   After (if the `postMessage` sites stay unguarded):
   ```kotlin
   // Invariant: each WebViewCompat call here sits in its own nested isFeatureSupported check (T1.3;
   // docs/BUILD_NOTES.md "WebView features"). Reply proxies need no check: one exists only after
   // addWebMessageListener ran behind WEB_MESSAGE_LISTENER, though lint can't see that.
   ```

2. **Stale link** (`shrimpl/.../ui/home/HomeScreen.kt:787`)

   Before:
   ```kotlin
   /** A row's action (R2.2): its label (taking the app's name), icon, and whether it is [urgent] (Fix). */
   ```
   After:
   ```kotlin
   /** A row's action (R2.2): its label (taking the app's name), icon, and [tone] (ERROR for Fix, CAUTION for Reinstall, SUCCESS for Update). */
   ```

3. **Malformed `@param`, no summary** (`shrimpl/.../icons/IconRenderer.kt:28-31`)

   Before:
   ```kotlin
   /**
    * @param background and [foreground] are ARGB colors; [letter] is used for monochrome and
    * notification icons when [source] is an image.
    */
   ```
   After:
   ```kotlin
   /**
    * Renders [source] as the adaptive background, foreground and monochrome layers and the
    * notification icon. [background] and [foreground] are ARGB colors; [letter] stands in for the
    * monochrome and notification icons when [source] is a raster image.
    */
   ```

4. **Vague threading note** (`template/.../MainActivity.kt:689`, and the class KDoc of `core/.../DesktopSessionController.kt:7-10`)

   Before:
   ```kotlin
   /** T6.19: on WebView's network thread; reads only what is safe there. */
   ```
   After:
   ```kotlin
   /**
    * Blocks a subresource that ad blocking filters out (T6.19). Runs on WebView's network thread: it
    * reads only [pageHost] (volatile), AdBlocker's volatile engine and [DesktopSessionController.classify].
    */
   ```
   and add to `DesktopSessionController`'s KDoc: "Confined to the main thread, except [classify], which WebView's network thread also calls; `config` changes only on the main thread." (Then decide whether `config` needs `@Volatile`; that is a code question outside this phase.)

5. **Rule on the wrong function** (`template/.../FileAccessBridge.kt:431-439`)

   Before:
   ```kotlin
   /** Reply proxies are used on the main thread. */
   private fun post(reply: JavaScriptReplyProxy, message: JSONObject) { ... main.post { reply.postMessage(text) } }

   private fun fail(reply: JavaScriptReplyProxy, id: Int, error: String, message: String) {
       reply.postMessage(...)
   }
   ```
   After:
   ```kotlin
   /** Sends [message] to the page from any thread; reply proxies may only be used on the main thread. */
   private fun post(...)

   /** Rejects request [id] with a DOMException named [error]. Main thread only: IO callers wrap it in `main.post`. */
   private fun fail(...)
   ```

6. **Tautology hiding the failure contract** (`core/.../build/WebAppBuilder.kt:128`)

   Before:
   ```kotlin
   /** The template's version code: its own versionCode (R11.4, R11.8). */
   ```
   After:
   ```kotlin
   /** Reads the versionCode from [template]'s manifest (R11.4, R11.8); throws [BuildException] when the manifest or the attribute is missing. */
   ```

7. **Same fact twice** (`shrimpl/.../ui/create/CreateViewModel.kt:79-84`)

   Before:
   ```kotlin
   /** Updates the address as typed; a failed search starts over, since its error no longer applies. */
   fun setUrl(value: String) {
       _url.value = value
       _urlInvalid.value = false
       // A changed address starts over: an old failure no longer applies to it.
       if (_step.value is Step.Failed) _step.value = Step.EnterUrl
   }
   ```
   After: keep the KDoc, delete the inline comment.

8. **Verbose, undated layout narrative** (`shrimpl/.../ui/home/HomeScreen.kt:640-644`)

   Before:
   ```kotlin
   // R2.6: with a larger font size a name may take a second line rather than be cut short; every
   // tile then keeps two lines' height, so the tiles in a line still match, and a one-line name
   // sits centred in them. An empty text of that many lines sets the height for the font size.
   // The line spacing above the first line and below the last is trimmed, so the space under the
   // name looks like the 16 dp above the icon (found on a device: it looked half again as tall).
   ```
   After:
   ```kotlin
   // R2.6: names may wrap to [nameLines] lines; an empty Text of that many lines gives every tile the
   // same height. Trimming the outer line spacing keeps the gap under the name equal to the 16 dp
   // above the icon (found on a device, <date>).
   ```

9. **Invariant without a source** (`shrimpl/.../data/AppSettings.kt:186`)

   Before:
   ```kotlin
   // Invariant: the key keeps the switch's old name, so a saved choice survives the rename.
   const val KEY_RESOLVE_ON_CLICK = "resolve_on_click"
   ```
   After:
   ```kotlin
   // Invariant: the key keeps its first name, so a saved "Selecting fixes first" choice (string
   // resolve_on_tap) survives the rename (R2.5; guard it with a test that reads the old key).
   const val KEY_RESOLVE_ON_CLICK = "resolve_on_click"
   ```

10. **Test with no trace** (`core/src/test/.../build/SigningKeysTest.kt:12`, `ManifestPatcherTest.kt:14`)

    Before:
    ```kotlin
    class SigningKeysTest {
    ```
    ```kotlin
    /** Runs against the real template manifest. */
    class ManifestPatcherTest {
    ```
    After:
    ```kotlin
    /** The signing key and its self-signed certificate (R5.1, R5.2). */
    class SigningKeysTest {
    ```
    ```kotlin
    /** Patching the real template manifest: package, label, versions, removals (R7.3, R7.5, R8.2). */
    class ManifestPatcherTest {
    ```

---

## Part B: Repository documentation effectiveness

### B.1 What was compared

| Document | Compared against | Result |
|---|---|---|
| `README.md` | module tree, flavors, package layout, release state | Accurate for users; thin and partly outdated for developers (B1, B2) |
| `AGENTS.md` (the de facto contributor guide) | `scripts/`, workflows, Gradle tasks, `gradle.properties` | Commands and task names all exist and run (Phase 1 ran the Verify block: `BUILD SUCCESSFUL`). Gaps: page alignment (Phase 1 #19), setup script side effect (B3) |
| `docs/BUILD_NOTES.md` | toolchain, lint output, R8 | Accurate except the lint warning baseline (Phase 1 #9) and one history phrase (B7) |
| `docs/TESTING.md` | test classes, Gradle configs, resolved versions | All 26 test and helper classes it names exist (`git ls-files` check); one stale version (B5) |
| `docs/SKILLS.md` | `.claude/skills/`, `docs/STORES.md`, upstream state | Skill list matches the directory; one rationale contradicts STORES.md (B6) |
| `docs/STORES.md`, `docs/fdroid/README.md` | recipe, tags, fastlane metadata | Consistent: recipe at v1.3.1 / 131, `fastlane/.../changelogs/131.txt` present, tag `v1.3.1` exists |
| `CHANGELOG.md` | git tags, R14.7, R12.6, AGENTS.md "Change log" | Duplicated and missing sections (B4) |
| `docs/DEVIATIONS.md`, `docs/GOOGLEBOOKS.md` | spot checks | No contradiction found in the rows read |
| Internal links and paths in all Markdown | `scripts/check_docs.py` | Pass, no broken repository links. External URLs not fetched |

### B.2 Findings

- [SEVERITY: Medium] B1. No human-oriented build, test or contribution guide; prerequisites are scattered
  - Location: `README.md` "For developers" (ends after "How it works"); no `CONTRIBUTING.md`; prerequisites spread across `docs/BUILD_NOTES.md` "Versions" and "Toolchain findings", `scripts/setup_agent_env.sh:9`, `settings.gradle.kts:16-19`
  - Evidence: The README's developer section has three bullets describing modules and no command. The only build and test commands live in `AGENTS.md` "Verify", written for coding agents (it references `$GRADLE_FLAGS`, cloud containers, KVM). Prerequisites a new machine needs, none listed in one place: JDK 21 (every module `jvmToolchain(21)`), Android SDK platform `android-37.2` (`compileSdk { release(37) { minorApiLevel = 2 } }`, and 37.0 fails `checkDebugAarMetadata` per BUILD_NOTES), `ANDROID_HOME`, network access to `raw.githubusercontent.com` for Shevery (`settings.gradle.kts:16-19`), and about 240 MB for the Robolectric runtime (`docs/TESTING.md` "Robolectric"). There is no troubleshooting index; the known failure modes (Maven Central 429, AGP build-tools auto-download from Phase 1 #11, "This repository moved" on push) are inside BUILD_NOTES prose.
  - Impact: An outside contributor or the owner on a new laptop must read AGENTS.md and BUILD_NOTES end to end to build once. The README links nothing in `docs/`, so the docs set is not discoverable from GitHub's landing page.
  - Recommendation: Add a short "Build and test" subsection to the README's "For developers": prerequisites (JDK 21, SDK platform 37.2 and build-tools 37, `ANDROID_HOME`), `./gradlew :shrimpl:assembleStandardDebug`, the unit-test tasks from the Verify block, and links to `AGENTS.md`, `docs/BUILD_NOTES.md`, `docs/TESTING.md`, `docs/SHRIMPL_SPEC.md`. A `CONTRIBUTING.md` that points to the same places and states the branch rule (work lands on `develop`) would cover GitHub's contributor prompt.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] B2. README architecture section omits the store flavors and most of `:core`
  - Location: `README.md` "How it works" (last three bullets)
  - Evidence: `:core` is described as "URL routing, zoom, keys, user agent and wake state ...; the profile model and validator; discovery rules; and the builder". The source tree also holds `adblock/` (the network and cosmetic filter engine behind the README's own "Ad blocking" feature), `download/`, `files/`, `share/`, `update/` and `records/`. `:shrimpl` is described without its two flavors (`standard`, `play`, R12.8), the `standard`-only self-updater (`shrimpl/src/standard/.../update/`) and Shevery/Root installers, or the `play` source set. `docs/STORES.md` documents the flavors, but the README does not link it.
  - Impact: A reader learns the module map from the README and then finds a third of `:core` and the flavor split undocumented there; the flavor split determines which build a change lands in.
  - Recommendation: Extend the three bullets: list `:core`'s packages in one line, name the `standard`/`play` flavors with a link to `docs/STORES.md`, and say that the template APK is bundled as an asset by the `BundleTemplate` task.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] B3. The documented machine-setup script silently sets the owner's commit identity
  - Location: `scripts/setup_agent_env.sh:2-4,13-16`; `AGENTS.md` "What to read" ("set up a new machine | `scripts/setup_agent_env.sh`"); `.agents/environment.json` (`"install": "scripts/setup_agent_env.sh"`)
  - Evidence: The header says it "Prepares a cloud or local machine for building and checking Shrimpl, for any coding agent", then runs `git config user.name "Alexander Vice"` and `git config user.email "27653108+Valghora@users.noreply.github.com"` unconditionally, first, "so a later step failing can't skip it". AGENTS.md routes anyone setting up a machine to it.
  - Impact: The intent (the owner's agents commit as the owner) is documented in AGENTS.md "Commit identity", but the script's header does not say it overwrites the repository's git identity, and nothing warns a different human contributor or a fork. Their commits would be attributed to the owner. This is the only setup path the docs offer.
  - Recommendation: State it in the script header and in the AGENTS.md row ("also sets this repository's git identity to the owner's"), and either skip it when `git config user.name` is already set to something other than `Claude`, or gate it behind an environment variable the owner's environments set.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] B4. Changelog repeats the same notes across three releases and misses one release
  - Location: `CHANGELOG.md:15-37` (`## 1.2.8`, `## 1.2.7`), `:39-49` (`## 1.2.6`), `:51-59` (`## 1.2.5`), `:61-66` (`## 1.2.0` preamble)
  - Evidence: The bodies of 1.2.8, 1.2.7 and 1.2.6 are identical (New: "Android 16. Shrimpl ... now run on Android 16 as well as Android 17"; Changed: the F-Droid and "Show passwords" lines), and 1.2.5 repeats two of the three. Tag `v1.1.9` exists (`git tag`) but has no section; 1.2.0 says "Includes everything from 1.1.9, listed below". The 1.2.0 preamble has three free-form bullets outside New/Changed/Fixed, using "Added", "Fixed" and "e.g.", against AGENTS.md "Change log" (New, Changed or Fixed; plain words).
  - Impact: R14.7 shows this section in the app after an update, and R12.6 uses it as the GitHub release notes, so a user updating 1.2.6 to 1.2.7 to 1.2.8 is told three times that Android 16 support is new. It also hides what actually changed in 1.2.7 and 1.2.8 (per `docs/BUILD_NOTES.md` "R8" and `docs/fdroid/README.md`, the R8 reproducibility fix and the F-Droid recipe).
  - Recommendation: For past releases, replace repeated bullets in 1.2.7 and 1.2.8 with what each changed (or "No changes you'll notice; builds reproducibly for F-Droid"). For the process, add a check to `ChangelogTest` or the Release workflow that fails when a new section's body equals the previous one's.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] B5. `docs/TESTING.md` names a superseded accessibility-test version
  - Location: `docs/TESTING.md` "Robolectric" ("`androidx.compose.ui:ui-test-junit4-accessibility` 1.12.1, ATF 4.1.1")
  - Evidence: The dependency has no version in `gradle/libs.versions.toml:49`; the Compose BOM 2026.12.00 resolves it to 1.13.1 (`:shrimpl:dependencies --configuration standardDebugAndroidTestRuntimeClasspath`: `ui-test-junit4-accessibility:1.13.1`, `accessibility-test-framework:4.1.1`).
  - Impact: The note records that ATF does not work under Robolectric. With the version stale, a reader cannot tell whether the finding was re-checked on 1.13.
  - Recommendation: Write "from the Compose BOM (1.12.1 when checked, 2026-mm-dd)" or update to 1.13.1 after re-checking. Prefer dating findings over pinning versions the BOM moves.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] B6. `docs/SKILLS.md` rejects Play skills as "not on Play" while a Play flavor exists and Play is planned
  - Location: `docs/SKILLS.md` "Not adopted": `play/engage-sdk-integration` ("Shrimpl and its web apps are sideloaded, not on Play"), `play/play-billing-library-version-upgrade` ("not on Play"), `play/play-policy-insights` ("Not on Play")
  - Evidence: `docs/STORES.md` "Channels" lists Google Play as "planned" with "the `play` flavor's build (R12.8)", and `shrimpl/src/play/` and `shrimpl/src/testPlay/` exist. The "Other sources" table also groups the project's own skills (`code-comments`, `android-store-distribution`) under a heading whose intro says "Community skills ... vendored unchanged like Google's", which they are not.
  - Impact: The reason given for not adopting `play-policy-insights` no longer holds, and that skill is directly relevant to the open question in STORES.md about bundling the template APK. Separately, the session-start check reports 7 new upstream skills (for example `security/android-jni-security`) that SKILLS.md does not yet list; that is an expected pending decision for the owner, not a stale statement.
  - Recommendation: Re-decide `play/play-policy-insights` with the Play flavor in mind and reword the three rows ("No billing", "Play listing not started"). Split the "Other sources" table intro so project-written skills are not described as vendored.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] B7. Minor staleness and narration in build notes and setup script
  - Location: `docs/BUILD_NOTES.md` "Lint and native code" (one warning; Phase 1 #9 found 4 per flavor and 8 in the template); `docs/BUILD_NOTES.md` "UiAutomator swallows interrupts" ("The confirmer now stops on a flag"); `docs/BUILD_NOTES.md` "R8" (`AGP 9.3+ optimization { enable = true }` block, accurate); `scripts/setup_agent_env.sh:9` ("Needs a JDK 21 (Gradle's toolchain for :core)")
  - Evidence: Lint numbers per Phase 1. "now stops" is history phrasing the code-comments skill bans in code (the docs are not bound by it, but the same reader trusts both). `jvmToolchain(21)` is set in all three modules (`core/build.gradle.kts`, `template/build.gradle.kts`, `shrimpl/build.gradle.kts`), not just `:core`.
  - Impact: Low; each misleads only slightly, but BUILD_NOTES is the document agents are told to trust for toolchain facts.
  - Recommendation: Fix the lint line per Phase 1 #9; write "The confirmer stops on a flag" (present tense, the date already dates it); change the script comment to "(the Gradle toolchain of every module)".
  - Scope Tag: `safe-local-fix`

### B.3 Checked with no finding

- Every Gradle task in the AGENTS.md Verify block exists and ran successfully in Phase 1. Every script AGENTS.md, BUILD_NOTES and TESTING name exists in `scripts/`.
- Every test class named in `docs/TESTING.md`'s coverage table and "Writing an emulator test" list exists (26 checked with `git ls-files`).
- `docs/fdroid/README.md` matches the recipe (`versionName 1.3.1`, `versionCode 131`, full-hash `commit`) and `fastlane/metadata/android/en-US/changelogs/131.txt` exists. README's "Get it on GitHub" badge links `releases/latest`; with v1.3.1 published as a pre-release that resolves to 1.2.8, which `docs/fdroid/README.md` "Status" says is intended.
- README credits match the dependency set (apksig, kotlinx.serialization, Shevery-API, Dark Reader 4.9.135 matching `docs/BUILD_NOTES.md` "Dark Reader", Robolectric, JUnit).
- `CLAUDE.md` is a single `@AGENTS.md` include, so agent instructions have one source.

---

## Findings index

| # | Severity | Title | Scope |
|---|---|---|---|
| A1 | Medium | An `Invariant:` marker states a rule the same files break, and lint flags the breaks | safe-local-fix |
| A5 | Medium | Requirement traceability breaks at the test layer: 13 test files cite no requirement ID | safe-local-fix |
| B1 | Medium | No human-oriented build, test or contribution guide; prerequisites are scattered | safe-local-fix |
| B2 | Medium | README architecture section omits the store flavors and most of `:core` | safe-local-fix |
| B3 | Medium | The documented machine-setup script silently sets the owner's commit identity | safe-local-fix |
| B4 | Medium | Changelog repeats the same notes across three releases and misses one release | safe-local-fix |
| A2 | Low | Stale KDoc link to a property that does not exist (`RowAction`, `[urgent]`) | safe-local-fix |
| A3 | Low | Malformed `@param` with no summary sentence (`IconRenderer.render`) | safe-local-fix |
| A4 | Low | Threading contracts missing or vague where code crosses threads | safe-local-fix |
| A6 | Low | Three `Invariant:` markers have no source | safe-local-fix |
| A7 | Low | The androidx.webkit invariant is pasted into seven files | safe-local-fix |
| A8 | Low | KDoc that leads with a requirement ID instead of the outcome (35 blocks) | safe-local-fix |
| A9/A10 | Low | Redundant and tautological comments | safe-local-fix |
| A11 | Low | Long layout narratives in Compose code, some with undated "found on a device" | safe-local-fix |
| B5 | Low | `docs/TESTING.md` names a superseded accessibility-test version | safe-local-fix |
| B6 | Low | `docs/SKILLS.md` rejects Play skills as "not on Play" while a Play flavor exists | safe-local-fix |
| B7 | Low | Minor staleness and narration in build notes and setup script | safe-local-fix |

Baseline comment score: **86 / 100** (Coverage 88, Signal-to-Noise 85, Rationale 93, Standards 79).
