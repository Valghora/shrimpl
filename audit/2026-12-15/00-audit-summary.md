# Phase 6 Audit Summary: Final Synthesis

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/determined-pascal-zbx7wf` at `915beb9`. The source tree is `origin/develop` at `ade3e35`: the four commits since then (`df5d3eb`, `24fce0a`, `72b0d15`, `915beb9`) add only the Phase 1 to 5 reports, `verify.log` and `deps.txt` (`git show --stat`).
- Date: 2026-12-16. Mode: read-only synthesis. Inputs: `audit/2026-12-15/01-ci-build.md`, `02-logic-security.md`, `03-perf-refactor.md`, `04-comments-docs.md`, `05-agent-enablement.md`. No other repository file was read and none was modified; this report is the only file written.
- Severities, scope tags and file citations are copied from the source reports. Where one item merges findings with different tags, each tag stays next to its finding.
- Finding IDs: `Ph1 #n` and `Ph2 #n` are the index numbers in those reports; `Ph3 P1` to `R5`, `Ph4 A1` to `B7` and `Ph5 F1` to `F13` are the reports' own IDs. Backlog items in this report are `TA`, `TB` and `TC` (Tracks A, B and C), so they don't collide with Phase 4's `A` and `B` IDs.

---

## 1. Executive summary

### 1.1 Findings by dimension and severity

| Phase | Dimension | Critical | High | Medium | Low | Total |
|---|---|---|---|---|---|---|
| 1 | Repository structure, Gradle, CI/CD | 0 | 2 | 7 | 10 | 19 |
| 2 | Code logic, concurrency, lifecycle, Android security | 0 | 1 | 7 | 10 | 18 |
| 3 | Runtime efficiency, deduplication, refactoring | 0 | 2 | 13 | 10 | 25 |
| 4 | Comment quality and documentation | 0 | 0 | 6 | 11 | 17 |
| 5 | Agent enablement, instructions, skills | 0 | 0 | 6 | 7 | 13 |
| | **Total** | **0** | **5** | **39** | **48** | **92** |

Counts are entries in each report's findings index (Phase 4's A9/A10 is one entry). They are raw counts; section 2.1 shows where they overlap.

| Phase | `safe-local-fix` | `refactor` | `architecture-migration` |
|---|---|---|---|
| 1 | 17 | 2 (#1, #5) | 0 |
| 2 | 16 | 2 (#1, #13) | 0 |
| 3 | 12 | 12 | 1 (P8), plus two sub-steps of `refactor` findings: P1 step 3 and the P9 raw zip copy |
| 4 | 17 | 0 | 0 |
| 5 | 12 | 1 (F9) | 0 |
| **Total** | **74** | **17** | **1 (+2 sub-steps)** |

The five High findings:

| ID | Finding |
|---|---|
| Ph1 #1 | The required "Build" check on pull requests into main is satisfied without running anything |
| Ph1 #2 | The Release workflow publishes without confirming that the commit passed any verification |
| Ph2 #1 | Web apps accept live settings and ad-blocking lists from any app that declares Shrimpl's provider action |
| Ph3 P1 | Every web app parses its filter lists twice per cold start and compiles a throwaway regex per pattern rule |
| Ph3 P2 | Home re-queries the package manager and re-rasterizes every icon on each build stage |

Overall: every check the project runs passes. The risk sits where nothing checks: the merge and release gates (Ph1 #1, #2), agent rules that exist only as prose (Ph5 F2 to F4), exception paths that were reasoned from code and are not covered by tests (Ph2 #2 to #8), and one trust boundary between apps (Ph2 #1).

### 1.2 Baseline health

| Log | What the phases report | Net status |
|---|---|---|
| `gradle-checks.log` | Ph1: NOT FOUND at `/tmp/audit/baseline/gradle-checks.log`. Ph2: does not exist. Ph5: NOT FOUND anywhere in the checkout. Ph3, Ph4: not mentioned. | Never available. No phase inspected it. |
| `static-analysis.log` | Ph1: NOT FOUND at `/tmp/audit/baseline/static-analysis.log`. Ph5: NOT FOUND. Ph2 to Ph4: not mentioned. | Never available. The repository runs no static analysis beyond Android Lint: no detekt, ktlint, CodeQL, or dependency or vulnerability scan (Ph1 §3.2). The Lint results of the audit run are the only substitute. |
| `verify.log` | Ph1: the baseline was NOT FOUND at `/tmp/audit/baseline/verify.log`, so Phase 1 ran the Gradle tasks of AGENTS.md "Verify" itself and logged them to `/tmp/audit/verify.log` ([audit-run]). Ph2: used that substitute. Ph3: `/tmp/audit` absent; static inspection only. Ph4: relies on Phase 1's run. Ph5: found `audit/2026-12-15/verify.log` (316 lines), only the Gradle half of Verify, `BUILD SUCCESSFUL in 4m 44s`, `GRADLE_EXIT=0`. | It exists only as Phase 1's substitute run, committed with the Phase 1 and 2 reports in `df5d3eb`. It holds no output from the script checks. |

Results of the audit runs:

| Check | Result | Source |
|---|---|---|
| Verify Gradle tasks (10) | `BUILD SUCCESSFUL in 4m 44s`, 212 tasks (184 executed, 28 from cache), exit 0. Configuration cache stored with no problems | Ph1 §3.1, Ph5 §0 |
| Unit and Robolectric tests | 0 failures. `:core:check` 238 tests, 1 skipped (`SampleWebApps.buildSamples`, a deliberate `assumeTrue`). `:template:testDebugUnitTest` 2, `:shrimpl:testStandardDebugUnitTest` 143, `:shrimpl:testPlayDebugUnitTest` 126 | Ph1 §3.1, Ph2 §0 |
| `:core` line coverage (95 % rule) | `jacocoTestCoverageVerification` passed. The figure was not extracted | Ph1 §3.1 |
| Android Lint | 0 errors. Template: 8 warnings (5 `RequiresFeature`, 3 `UseKtx`). Shrimpl: 4 per flavor (`SetJavaScriptEnabled`; `ExportedContentProvider` x3 in standard, x2 in play; `UnusedResources` in play). Ph2 triage: the `InitializationProvider` warning is a false positive, `AppOptionsProvider` is exported by design, `SheveryProvider` is third-party | Ph1 §3.1, Ph2 §0 |
| R0 native code | Template: "no native code". Both Shrimpl debug APKs: "1 native libraries, each for arm64-v8a armeabi-v7a x86_64 x86" | Ph5 §0 (not run in Ph1) |
| 16 KB page alignment | "16 KB aligned" on all three APKs | Ph5 §0 (not run in Ph1) |
| `scripts/check_comments.sh --diff origin/develop` | Pass on an empty diff (Ph1, Ph4). Exit 0 with `fatal: bad revision 'origin/develop'` in a checkout without that ref, so the narration check is skipped silently (Ph5 F1) | Ph1, Ph4, Ph5 |
| `scripts/check_docs.py --diff origin/develop` | Pass on an empty diff (Ph1, Ph4). Exit 1 with a `CalledProcessError` traceback without the ref (Ph5 F1) | Ph1, Ph4, Ph5 |
| Manifest merger, packaging | 2 merger warnings, in unit-test manifests only. `libandroidx.graphics.path.so` packaged unstripped | Ph1 §3.1 |

Never verified by any phase: the release and minified builds (`assembleStandardRelease`, `assemblePlayRelease`, `bundlePlayRelease`) and whether AGP picks up the `keepRules` folder; `scripts/check_signing_blocks.sh`; the instrumented Emulator tests and F-Droid reproducibility (no KVM); GitHub branch protection, rulesets and workflow run history; Shevery's library code. Ph2 #2, #3, #5, #6, #8 and #11 are reasoned from code and platform behavior, not reproduced.

Status: green wherever a check runs. The diff-mode script checks have only ever run on an empty diff, and the minified release is exercised only inside the Release and F-Droid workflows, with no tests against it.

### 1.3 Comment quality baseline (Phase 4)

**86 / 100**, computed as 0.25 x (88 + 85 + 93 + 79) = 86.25.

| Metric (25 % each) | Score | Main deductions |
|---|---|---|
| Documentation Coverage | 88 | Test-layer KDoc (12 % of `:core` test declarations; 13 test files cite no requirement ID, Ph4 A5); a few public members of shared types; no threading contract on `DesktopSessionController` (Ph4 A4) |
| Redundancy and Signal-to-Noise | 85 | The webkit invariant pasted into 7 files (Ph4 A7); one fact said twice (A9); a tautological KDoc (A10); long Compose layout narratives (A11) |
| Context and Rationale | 93 | The strongest dimension. Deductions: a vague threading note at `MainActivity.kt:689` and a rule on the wrong declaration in `FileAccessBridge` (A4) |
| Standards and Formatting Compliance | 79 | An `Invariant:` that the code and lint contradict (A1); a stale `[urgent]` link (A2); a malformed `@param` (A3); 3 of 19 invariants without a source (A6); 35 KDoc blocks that lead with an ID (A8) |

Context from Phase 4: production KDoc coverage is 86 to 91 % by heuristic; there is no commented-out code and no TODO or FIXME; the median comment block is one line. Every Standards deduction is of a kind that `check_comments.sh` and `check_docs.py` cannot see.

---

## 2. Deduplication and conflict check

### 2.1 Merged findings

The phases cross-referenced one another and mostly avoided repeats (Ph3 §0, Ph4 §0, Ph5 §5). Only three are the same defect reported twice: Ph1 #9 and Ph4 A1 (the five `RequiresFeature` lines), Ph1 #9 and Ph4 B7 (the lint count in `docs/BUILD_NOTES.md`), and Ph1 #19 and Ph5 §5 (page alignment missing from Verify). The rest of each group below is a set of different defects in the same code, best fixed in one change.

| Group | Findings merged | Merged severity | One change that covers them |
|---|---|---|---|
| G1 Merge and release gate | Ph1 #1, #2, #6, #17; Ph5 F3 cites the same gates | High | Fix the "Already verified?" tree match (#6, #17), then reuse it in a non-skipping gate job and in `release.yml` (#1, #2). Top 10 #3 |
| G2 Signed-release inputs | Ph1 #3, #4, #7, #15 | Medium | Release cache off, `gradle/verification-metadata.xml`, a stable `androidx.annotation`, a pre-release check; Dependabot after G1. Top 10 #4 |
| G3 Verify block | Ph1 #19 (same as Ph5 §5 row 1); Ph5 F1; Ph5 F10, second half (the code-comments routine runs `check_comments.sh` without `--diff`) | Medium | Top 10 #1 |
| G4 Lint baseline and rule checks | Ph1 #9, CI and doc part (same as Ph4 B7's lint line and Ph5 §5 row 2); Ph5 F4; Ph2 §0 lint triage | Medium | Top 10 #5 |
| G5 androidx.webkit invariant | Ph1 #9, `RequiresFeature` part (same five lines as Ph4 A1; also Ph2 §0 and Ph5 §5 row 3); Ph4 A7 and Ph3 D6 (the same repeated block, seen as comment and as code) | Medium | Guard the five `postMessage` sites, then shorten the comment copies; Ph3 D6's helper in the same branch. Top 10 #10 |
| G6 Agent git guardrails and identity | Ph4 B3, Ph5 F2, F3 (all change `scripts/setup_agent_env.sh` or `.claude/settings.json`) | Medium | Top 10 #2 |
| G7 Skills governance | Ph1 §4 (the same 7 updates and 7 new skills), Ph4 B6, Ph5 F5, F6, F7, F8, F12, F13 | Medium | Top 10 #6 covers F5, F6 and B6; the rest are in Track B |
| G8 SDK and JDK provisioning | Ph1 #11, #12, #13; Ph4 B1 (cites #11 as a known failure mode); Ph4 B7 (`scripts/setup_agent_env.sh:9` comment) | Low (B1 is Medium for its documentation part) | One change to `scripts/setup_android_sdk.sh` and the CI cache key |
| G9 App options channel | Ph2 #1, #2, #7; Ph3 P13 | High | Top 10 #7 (#1) and #8 (#2, #7); Ph3 P13's authority cache only after #1 |
| G10 Home refresh path | Ph2 #4 (the `HomeViewModel` part), Ph2 #18, Ph3 P2, Ph3 P12, Ph3 P4 (`InstalledApp` equality) | High | Top 10 #8, then #9 |
| G11 Cross-thread state | Ph2 #14 (`WebApp.profile`), Ph4 A4 (`DesktopSessionController.config`, `FileAccessBridge.fail`), Ph3 P3 (`classify` on WebView's network thread) | Low | `@Volatile` and stated threading contracts. Top 10 #10 |
| G12 File and download bridges | Ph2 #12, Ph3 P8, Ph4 A4 (`post` and `fail`) | Medium | Build backpressure into P8's chunk protocol |
| G13 Ad-block pipeline | Ph3 P1, P3; Ph2 #1 (`/regex/` rules from a rogue list); Ph2 #14 (`AdBlocker` reads `profile`) | High | P1 steps 1 and 2, then P3; P1 step 3 in Track C |
| G14 Build controller and installs | Ph2 #6, Ph3 D3, D4, R4 | Medium | Ph2 #6 first, then D3 (see 2.3) |
| G15 Icon pack | Ph2 #4 (`packIcon`), Ph2 #17: both in `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/CustomIconSheet.kt:185-203` | Medium | One change |
| G16 Self-updater | Ph2 #4 (`Updates.install`), #9, #15 | Medium | One change in `shrimpl/src/standard` and `shrimpl/src/main/java/com/valghora/shrimpl/MainActivity.kt` |
| G17 Home state and structure | Ph3 D1, R3, R5, P4; Ph4 A2 (`RowAction`), A6 (`HomeScreen.kt:794-795`) | Medium | R5 first, then D1 (which makes A6's invariant structural), P4, R3 |
| G18 DesktopSessionController | Ph3 R2, D2, P3, P7; Ph4 A4 | Medium | D2, P3, P7 and A4 first, then the R2 split |
| G19 Template `MainActivity` | Ph3 R1, P7, P11 (`isDark`), P13, D7; Ph2 #10; Ph4 A8, A11 (`MainActivity.kt:338-339`) | Medium | Local fixes first, then R1's extractions |
| G20 Site discovery | Ph2 #5, #11; Ph3 P10 | Medium | Ph2 #5 and #11 before P10 |
| G21 Developer and agent docs | Ph4 B1, B2; Ph5 F9 | Medium | One docs pass: README build section, `CONTRIBUTING.md`, `docs/RELEASING.md` |
| G22 Changelog | Ph4 B4, Ph5 F10 (first half) | Medium | |
| G23 Minified release and R8 | Ph1 #14, Ph5 F8 | Low | |
| G24 Build wiring | Ph1 #5, #10 (both fixed with a `CommandLineArgumentProvider`) | Medium | |

Findings in no group stand alone; the appendix places every one.

### 2.2 Contradictions between phase reports

1. **Where the baseline logs are.** Ph1 and Ph2 used `/tmp/audit/verify.log` and `/tmp/audit/01-ci-build.md`; Ph3 says `/tmp/audit` did not exist and read the committed copies; Ph5 found `audit/2026-12-15/verify.log`. The phases ran in different containers. The committed `audit/2026-12-15/verify.log` is the durable copy of Phase 1's run. No phase ever had `gradle-checks.log` or `static-analysis.log`.
2. **The diff checks pass in Ph1 and Ph4 and fail in Ph5.** Both are accurate for their checkouts: Ph1 and Ph4 had `origin/develop` and an empty diff (Ph1: "only whole-tree checks ran"), Ph5 had no such ref. As a result, no phase has run the diff-mode checks against a non-empty diff, so their "pass" is weak evidence.
3. **R0 and alignment.** Ph1 left the ABI coverage of `libandroidx.graphics.path.so` and the page alignment unverified (NOT RUN). Ph5's run confirms all four ABIs and 16 KB alignment. Ph5 supersedes Ph1 on both.
4. **The remedy for the five `RequiresFeature` warnings.** Ph1 #9 says to add nested feature checks; Ph2 §0 says the calls are safe at run time; Ph4 A1 offers, as an alternative, narrowing the `Invariant:` comment and leaving the calls unguarded. AGENTS.md rule 7, as Ph1 #9 and Ph5 §5 quote it, requires each androidx.webkit call to sit inside its own check, so Ph4's alternative would also need a rule change or a `docs/DEVIATIONS.md` row. This summary follows Ph1: guard the calls.
5. **The skill backlog.** Ph4 B6 calls the 7 new upstream skills "an expected pending decision for the owner, not a stale statement"; Ph5 F5 rates the same backlog Medium because it persists across sessions and stalls each one. Both stand: B6 judges the document, F5 the cost of leaving the decision open. The "Not adopted" reasons F5 proposes still need the owner's decision.
6. **The scope tag of Ph2 #1 (and #13).** Ph2 tags #1 `refactor`, but its fix makes `profile.json` (or a sibling asset) carry allowed builder signers, a change to what Shrimpl hands its web apps. Ph3 §5 calls a change to "a protocol between Shrimpl and its web apps" `architecture-migration`. The tag is kept as reported. Plan it as a template contract change (both version bumps, an emulator test); it protects installed web apps only once they are rebuilt.
7. **`AppOptionsProvider` "OK as server" (Ph2 §4) against Ph2 #8.** Within Phase 2: the provider's per-call check trusts the caller's record, and #8 shows that record recovery can create a record for any signer whose package starts with `com.valghora.shrimpl.app.`, which "also passes `AppOptionsProvider.callerRecord`". The server verdict holds only once #8's signer rule is in place.
8. **`docs/DEVIATIONS.md`.** Ph4 B.1 found "no contradiction found in the rows read"; Ph5 F6 found `docs/DEVIATIONS.md:37` stale (AGP 9.4.1 stated, 9.5.3 in use). A coverage gap, not a conflict: Ph5 notes that Ph4 did not reach that row.
9. **Audited tree and line citations.** Ph1, Ph2, Ph4 and Ph5 state that their tree equals `ade3e35`; Ph3 names only `df5d3eb`, which `git show --stat` confirms adds only the Phase 1 and 2 reports. Shared citations agree (`FileAccessBridge.kt:352-377`, `HomeScreen.kt:794-795`, `WebAppFactory.kt:151-154`, `AppOptionsSender.kt:74-96`). Two small drifts, neither material: the `/regex/` rule parse is `FilterRule.kt:97-98` in Ph2 and `:98-99` in Ph3; the identity lines are `scripts/setup_agent_env.sh:2-4,13-16` in Ph4 B3 and `:16-17` in Ph5 F2.

Where one defect appears in two reports, the severities agree (Ph1 #9 and Ph4 A1 are both Medium). Ph4 B7 rates the stale lint line Low because it bundles it with other minor staleness.

### 2.3 Cross-phase dependencies that set the order

- **Ph1 #6 before #1 and #2.** Both reuse the tree-match logic that #6 shows can mark an unbuilt tree as verified.
- **Ph2 #1 before Ph3 P13's provider cache.** Caching an unverified authority would make a rogue provider stick for the life of the process.
- **Ph3 R5 before Ph3 P4.** Ph3 warns that the stability work could leave Edit's Save button stale.
- **Ph2 #6 can land before Ph3 D3.** Its fix sits in `SessionInstaller.install` and `BuildController.cancel`, not in the outcome mapping D3 deduplicates. D3 then keeps later fixes from being made twice.
- **Ph2 #2 with Ph2 #18.** A lazy, thread-safe `container` and lazy record loading change the same startup path.
- **Ph2 #12 with Ph3 P8.** Backpressure is cheaper to build into P8's new chunk protocol than to retrofit; if P8 is more than a release away, land #12 on the Base64 path now.
- **Ph4 B3 with Ph5 F2.** Both change `scripts/setup_agent_env.sh`: one change.
- **Ph2 #4 (Home part) before Ph3 P2.** Both edit `HomeViewModel.refresh`.
- **Template batching.** AGENTS.md rule 6 raises each version once per branch, and every template change needs an emulator test. Ph1 #9 (template part), Ph2 #1, #10, #12, #13, #14, Ph3 P1, P3, P7, P8, P11 (`isDark`), P13, D6, D7, R1, R2 (template side) and Ph4 A1, A4, A7 touch `:template`; group them into few branches. Phase 1's module graph has `:template` depending on `:core`, so a `:core` change that reaches the template APK may also need a template version bump; the reports do not settle this against R11.4.

---

## 3. Three-track remediation backlog

Placement: Track A holds code `safe-local-fix` findings confined to one area, with an existing or named test as their check, that fix a crash, a correctness or security gap, or a comment an agent would act on wrongly. Track B holds `refactor` findings, CI and build fixes, documentation, agent enablement, and `safe-local-fix` code findings whose fix spans layers or waits on another item. Track C holds the `architecture-migration` items. **T** marks a template change (both version bumps, an emulator test).

### Track A: Quick wins (`safe-local-fix`, low risk, high signal)

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Note |
|---|---|---|---|---|---|---|
| TA1 | Catch exceptions that escape coroutines: Home key read, update, uninstall, session installer, icon pack, empty password file | Ph2 #4 | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:79`, `:149-159`; `shrimpl/src/standard/java/com/valghora/shrimpl/update/Updates.kt:40,74-97`; `shrimpl/src/main/java/com/valghora/shrimpl/install/SessionInstaller.kt:36-48`, `:77-80`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/CustomIconSheet.kt:198-203`; `shrimpl/src/main/java/com/valghora/shrimpl/data/SigningKeyStore.kt:69-73,103-107` | A damaged key crashes Home on every launch with no way to reach Settings (R5.2). Top 10 #8 |
| TA2 | Turn a malformed redirect into an `IOException` | Ph2 #5 | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/discovery/Network.kt:46`; `shrimpl/src/main/java/com/valghora/shrimpl/discovery/SiteDiscovery.kt:69-75`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:98-114` | Add the `Location: /a b` test. Top 10 #8 |
| TA3 | Make `container` safe before `Application.onCreate` | Ph2 #2 (with the startup part of Ph2 #18) | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ShrimplApp.kt:93-101`; `shrimpl/src/main/java/com/valghora/shrimpl/data/AppOptionsProvider.kt:33-37,40-42,63-68,75-78`; `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppStore.kt:22,78-91` | Robolectric test calling the provider first. Top 10 #8 |
| TA4 | Atomic record-list updates and serialized writes | Ph2 #7 | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppStore.kt:43-53`, `:56-59` | Top 10 #8 |
| TA5 | Shevery pipe writer and a `PmShell` timeout that fires | Ph2 #3 | Medium | `safe-local-fix` | `shrimpl/src/standard/java/com/valghora/shrimpl/install/SheveryInstaller.kt:63-75`; `shrimpl/src/standard/java/com/valghora/shrimpl/install/PmShell.kt:11-20` | Also fixes `RootInstaller.su`. Top 10 #8 |
| TA6 | Break the recovery crash loop; bound icon decoding and zip reads | Ph2 #8 (first half) | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppRecovery.kt:28-31`, `:33-61`, `:74-90`; `core/src/main/kotlin/com/valghora/shrimpl/core/records/EmbeddedRecord.kt:55-56` | The signer rule and "unverified" marking are TB22. Top 10 #8 |
| TA7 | Refresh Home only when the outcome can change; one job; icons off composition; no Activity `Context` in ViewModels | Ph3 P2, Ph3 P12, Ph2 #18 | High (P2), Low (P12, #18) | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:194-198`, `:683`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:74-81`; `shrimpl/src/main/java/com/valghora/shrimpl/data/InstalledApps.kt:11,16-22`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditViewModel.kt:92-101` | After TA1. Top 10 #9 |
| TA8 | Abandon installer sessions on failure and cancellation | Ph2 #6 | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/install/SessionInstaller.kt:32-51`, `:95-108`, `:120`; `shrimpl/src/main/java/com/valghora/shrimpl/build/WebAppFactory.kt:105-117`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:269-278` | The largest Track A item; before TB31 |
| TA9 | Guard the five `postMessage` sites, fix the 3 `UseKtx` warnings, shorten the invariant copies | Ph1 #9 (template part), Ph4 A1, Ph4 A7 | Medium (#9, A1), Low (A7) | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:196,211,434,438`; `ShareBridge.kt:60`; `MainActivity.kt:694,1414,1423`; copies at `DarkTheme.kt:68,86,103`, `EmptySpaceMenuBridge.kt:45`, `NotificationBridge.kt:43`, `PageDownloadBridge.kt:70`, `MainActivity.kt:536` | **T**. Top 10 #10 |
| TA10 | Publish cross-thread state safely and state the threading contracts | Ph2 #14, Ph4 A4 | Low | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/WebApp.kt:29-38`; `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:7-10`, `:14`, `:144`; `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:689`; `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:431-439` | **T**. Ph4 left open whether `config` needs `@Volatile`; WebView's network thread reads it as it reads `profile`. Top 10 #10 |
| TA11 | Catch `SecurityException` on page-built intents and downloads | Ph2 #10 | Low | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:646-675`, `:677-683`, `:1166-1177` | **T**. Top 10 #10 |
| TA12 | Ctrl + wheel zoom: skip unchanged saves and relayouts, step per notch | Ph3 P7 | Medium | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:499-508`; `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:48-51,67-71`; `template/src/main/java/com/valghora/shrimpl/webapp/SessionPrefs.kt:20` | **T**. Googlebook trackpads are the primary input. Top 10 #10 |
| TA13 | Clear the five panel choices in one prefs commit | Ph3 P13 (first half) | Low | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/SessionPrefs.kt:26-46`; `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:1544-1565` | **T**. The provider cache waits for TB20 |
| TA14 | Refuse DOCTYPE and entity declarations in SVG icons | Ph2 #16 | Low | `safe-local-fix` | `core/src/main/kotlin/com/valghora/shrimpl/core/icons/SvgGlyph.kt:30-38` | Add the entity-expansion test |
| TA15 | Check the icon pack's authority and cap the read | Ph2 #17 (with the `packIcon` part of Ph2 #4) | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/CustomIconSheet.kt:185-203` | Same function as TA1's icon-pack part |
| TA16 | Time out script evaluation in the discovery WebView and clear its storage | Ph2 #11 | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/discovery/RenderedPass.kt:68-138`, `:168-174`, `:140-158` | Before TB29 |
| TA17 | Self-updater: token on the exported install action, streamed download, atomic check | Ph2 #9, #15 | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/MainActivity.kt:76-86`; `shrimpl/src/standard/java/com/valghora/shrimpl/update/Updates.kt:193-206`, `:121-141`, `:51-57` | With TA1's `Updates.install` catch |
| TA18 | Make Edit's `dirty` observable | Ph3 R5 | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditViewModel.kt:59`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditScreen.kt:125` | Before TB25 |
| TA19 | Hoist per-call regexes and allocations | Ph3 P11 | Low | `safe-local-fix` | `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileForm.kt:149-157`; `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/IconChooser.kt:122,145-155`; `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/Discovery.kt:262,285,288`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:743-753` | The `isDark` part (`template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:399`) is **T** |
| TA20 | Cite requirement IDs in the 13 untraced test files | Ph4 A5 | Medium | `safe-local-fix` | `core/src/test/.../build/ManifestPatcherTest.kt:14`, `core/src/test/.../build/SigningKeysTest.kt:12`, `core/src/test/.../records/AppOptionsSyncTest.kt:10` and 10 more listed in the source | Makes `scripts/spec_map.sh R5.1` find its test |
| TA21 | Fix the stale link, the malformed `@param`, the sourceless invariants and the redundant or tautological comments | Ph4 A2, A3, A6, A9/A10 | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:787-788`; `shrimpl/src/main/java/com/valghora/shrimpl/icons/IconRenderer.kt:28-31`; `shrimpl/src/main/java/com/valghora/shrimpl/data/AppSettings.kt:186`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/Notice.kt:41-43`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:794-795`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:79,83`; `core/src/main/kotlin/com/valghora/shrimpl/core/build/WebAppBuilder.kt:128` | Ph4 A.4 gives the before-and-after text |

### Track B: Targeted improvements

**CI and build**

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Note |
|---|---|---|---|---|---|---|
| TB1 | Verify block: fetch the base, fail clearly on an unknown base, add page alignment | Ph5 F1, Ph1 #19 | Medium (F1), Low (#19) | `safe-local-fix` | `AGENTS.md:104-105`; `scripts/check_comments.sh:69-72`; `scripts/check_docs.py:247`; `.github/workflows/android.yml:141-178` | Top 10 #1 |
| TB2 | Merge and release gate on a verified commit | Ph1 #6, #17, #1, #2 | High (#1, #2), Medium (#6), Low (#17) | `refactor` (#1); `safe-local-fix` (#2, #6, #17) | `.github/workflows/android.yml:25`, `:111`, `:37-60`, `:46-47`; `.github/workflows/release.yml:28-59`, `:84-177` | Top 10 #3 |
| TB3 | Signed-release inputs | Ph1 #7, #4, #3 | Medium | `safe-local-fix` | `.github/workflows/release.yml:103`, `:125-131`; `gradle.properties:2`; `settings.gradle.kts:16-19`; `gradle/verification-metadata.xml` (absent); `shrimpl/build.gradle.kts:191-192`; `gradle/libs.versions.toml:28` | Gradle change: F-Droid workflow (R12.7). Top 10 #4 |
| TB4 | Lint warning ratchet and a rule-check script | Ph1 #9 (CI and doc part), Ph5 F4, Ph4 B7 (lint line) | Medium | `safe-local-fix` | `docs/BUILD_NOTES.md:14`; module `android {}` blocks; `AGENTS.md:47-50`, `:53-62`; `scripts/check_comments.sh`, `scripts/check_docs.py`, `.github/workflows/android.yml` | Top 10 #5 |
| TB5 | Make upstream drift in the F-Droid and Emulator workflows attributable | Ph1 #8, #18 | Medium (#8), Low (#18) | `safe-local-fix` | `.github/workflows/fdroid.yml:270`, `:295-296`, `:356`, `:292-293`; `.github/workflows/emulator.yml:213-215`; `scripts/start_emulator.sh:38` | Log the image digest and upstream SHAs; drop `actions: read` |
| TB6 | Pass workflow expressions through `env:` | Ph1 #16 | Low | `safe-local-fix` | `.github/workflows/android.yml:46-47`, `:67-68`, `:88`, `:102,106` | |
| TB7 | Dependabot for actions and Gradle | Ph1 #15 | Low | `safe-local-fix` | `.github/` (no `dependabot.yml`) | After TB2: its pull requests are dispatched like any branch |
| TB8 | SDK and JDK provisioning | Ph1 #11, #12, #13; Ph4 B7 (script comment) | Low | `safe-local-fix` | `scripts/setup_android_sdk.sh:34-52`, `:24-26`, `:61`; `settings.gradle.kts`; `scripts/setup_agent_env.sh:9`; `.github/workflows/android.yml:131` | Pin `platforms/android-37.2` and the build-tools; put both in the cache key |
| TB9 | Exercise the minified release; map r8-analyzer to this project | Ph1 #14, Ph5 F8 | Low | `safe-local-fix` | `shrimpl/src/standard/keepRules/shell-service.keep`; `shrimpl/build.gradle.kts:134-141`; `.claude/skills/r8-analyzer/SKILL.md:32-33,45`; `docs/SKILLS.md:41`; `build.gradle.kts:1-10` | Confirm the `keepRules` pickup in `configuration.txt`, which no phase did |
| TB10 | Cross-project outputs through a configuration; relocatable test inputs | Ph1 #5, #10 | Medium (#5), Low (#10) | `refactor` (#5); `safe-local-fix` (#10) | `core/build.gradle.kts:30-38`, `:35`; `shrimpl/build.gradle.kts:49-50,152-157`, `:222-225` | Gradle change: F-Droid workflow |

**Agent enablement**

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Note |
|---|---|---|---|---|---|---|
| TB11 | Git guardrails, attribution guard, documented identity step | Ph5 F3, F2; Ph4 B3 | Medium | `safe-local-fix` | `.claude/settings.json`; `AGENTS.md:115-117`, `:118-123`, `:156`; `scripts/setup_agent_env.sh:2-4,13-16` | Top 10 #2 |
| TB12 | Clear the skill backlog, relax the gate, re-decide the stale deviation | Ph5 F5, F6; Ph4 B6 | Medium (F5, F6), Low (B6) | `safe-local-fix` | `AGENTS.md:170-177`; `.claude/hooks/session-start.sh:11-13`; `docs/SKILLS.md:15-20,64-98`; `docs/DEVIATIONS.md:37` | Needs the owner's decisions. Top 10 #6 |
| TB13 | Skill-relative script paths, an overlap rule, the accessibility test pointer | Ph5 F7, F12, F13 | Low | `safe-local-fix` | `.claude/skills/android-store-distribution/SKILL.md:102,107,184,187`; `docs/SKILLS.md:32-42`; `.claude/skills/accessibility/SKILL.md:37-44` | Only the project-written skills may be edited; vendored ones are handled in `docs/SKILLS.md` or `docs/DEVIATIONS.md` |
| TB14 | Move release-only and UI-text rules out of AGENTS.md | Ph5 F9 | Low | `refactor` | `AGENTS.md:69-83`, `:135-157`, `:56-62`, `:170-177`; `.claude/skills/android-store-distribution/SKILL.md:3` | With TB16 |
| TB15 | Name the consumer of `.agents/environment.json` or delete it | Ph5 F11 | Low | `safe-local-fix` | `.agents/environment.json`; `AGENTS.md:20` | |

**Documentation**

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Note |
|---|---|---|---|---|---|---|
| TB16 | README build and test section, `CONTRIBUTING.md`, complete module map | Ph4 B1, B2 | Medium | `safe-local-fix` | `README.md` "For developers", "How it works" | With TB14's `docs/RELEASING.md` |
| TB17 | Changelog: repeated notes, missing 1.1.9, missing `## Unreleased` | Ph4 B4, Ph5 F10 (first half) | Medium (B4), Low (F10) | `safe-local-fix` | `CHANGELOG.md:15-37`, `:39-49`, `:51-59`, `:61-66`, `:1-3`; `AGENTS.md:178-182` | Users see this text (R14.7, R12.6) |
| TB18 | Stale version and narration in the docs | Ph4 B5, B7 (non-lint part) | Low | `safe-local-fix` | `docs/TESTING.md` "Robolectric"; `docs/BUILD_NOTES.md` "UiAutomator swallows interrupts" | |
| TB19 | Comment style sweep: KDoc that leads with an ID, long layout narratives | Ph4 A8, A11 | Low | `safe-local-fix` | 35 blocks, for example `template/.../MainActivity.kt:336`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:640-644`, `:479-483`, `:491-492` | Fold into files other items touch; low signal alone |

**Code**

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Note |
|---|---|---|---|---|---|---|
| TB20 | Trust only genuine Shrimpl builds for live settings and filter lists | Ph2 #1 | High | `refactor` | `template/src/main/java/com/valghora/shrimpl/webapp/AppOptionsSender.kt:74-96`, `:45-63`; `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:81-90`, `:189-203`, `:205-206`; `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:1539-1542`, `:314`; `template/src/main/AndroidManifest.xml:30-34` | **T**. Top 10 #7 |
| TB21 | Narrow bridge origins; bound the dark-mode fetch | Ph2 #13 | Low | `refactor` | `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileDerived.kt:19-20`; `template/src/main/java/com/valghora/shrimpl/webapp/DarkTheme.kt:48-63`, `:114-146` | **T**. Changes what the profile records |
| TB22 | Recovery: signer rule and "unverified" marking | Ph2 #8 (second half) | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppRecovery.kt:33-61` | Resolves contradiction 7 |
| TB23 | Parse filter lists once; no throwaway regex | Ph3 P1 (steps 1 and 2) | High | `refactor` | `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:108-123`, `:72-75`; `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterRule.kt:98-99`, `:31-41`; `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/CosmeticFilter.kt:59`; `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterLists.kt:42` | **T**. First code refactor after the Top 10 |
| TB24 | Lighter per-request ad-block path | Ph3 P3 | Medium | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:69`, `:98-106`, `:57-62`; `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:26-37`, `:312-324`; `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterEngine.kt:33-42` | **T**. Adds `:core` API, hence Track B |
| TB25 | Compose stability; one app-state model for Home and Edit; smaller composables | Ph3 P4, D1, R3 | Medium (P4, D1), Low (R3) | `refactor` | `shrimpl/build.gradle.kts`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:400-418`, `:432-447`, `:496-502`, `:538-543`, `:627-634`, `:760-786`, `:141-397`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditScreen.kt:146-160`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/form/ProfileFormFields.kt:205-390` | After TA18. P4 is a Gradle change |
| TB26 | Cached icon previews at display size | Ph3 P5 | Medium | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/IconPreview.kt:37-52`; `shrimpl/src/main/java/com/valghora/shrimpl/icons/IconRenderer.kt:67-78` | |
| TB27 | Read the settings trailing width in layout, not composition | Ph3 P6 | Medium | `refactor` | `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/SettingsItems.kt:79-92`, `:171-185`, `:215-221`, `:116-140`, `:145-150` | |
| TB28 | Read the template once per file in the builder | Ph3 P9 (caching) | Medium | `refactor` | `core/src/main/kotlin/com/valghora/shrimpl/core/build/WebAppBuilder.kt:129-132`, `:165`, `:260-271`, `:90-94`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:145-206` | Measure before TC3 |
| TB29 | Run independent discovery steps concurrently | Ph3 P10 | Medium | `refactor` | `shrimpl/src/main/java/com/valghora/shrimpl/discovery/SiteDiscovery.kt:61-146`, `:188-199`; `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/SimpleIcons.kt:31-40`; `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/IconChooser.kt:121-130` | After TA2 and TA16 |
| TB30 | One home for hex color and contrast logic | Ph3 D2 | Medium | `refactor` | `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:281,293-310`; `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileForm.kt:149-157`; `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileValidator.kt:15`; `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/Discovery.kt:80-110` | Before TB35 |
| TB31 | Build controller: one path, one pacer, pacing in the presentation layer | Ph3 D3, D4, R4 | Medium (D3), Low (D4, R4) | `refactor` (D3, R4); `safe-local-fix` (D4) | `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:96-119`, `:145-206`, `:208-243`; `shrimpl/src/main/java/com/valghora/shrimpl/build/WebAppFactory.kt:141-166`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:124-136`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:179-180` | After TA8 |
| TB32 | Small deduplications | Ph3 D5, D6, D7 | Low | `safe-local-fix` | `shrimpl/src/main/java/com/valghora/shrimpl/data/AppSettings.kt:41-178`; the six bridge `install` blocks (`FileAccessBridge.kt:89-98`, `PageDownloadBridge.kt:69-78`, `ShareBridge.kt:32-41`, `NotificationBridge.kt:42-57`, `EmptySpaceMenuBridge.kt:43-53`, `PageColors.kt:30-40`); `template/.../MainActivity.kt:235-237,1455,1471,1483` | D6 and D7 are **T**: put D6 in TA9's branch |
| TB33 | Backpressure and caps in the file bridge | Ph2 #12 | Low | `safe-local-fix` | `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:352-377`, `:379-386`, `:432-435` | **T**. Build into TC1 if it is scheduled soon |
| TB34 | Split the template `MainActivity` | Ph3 R1 | Medium | `refactor` | `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt` | **T**. Plan with Track C; after TA9 to TA13 |
| TB35 | Split `DesktopSessionController` | Ph3 R2 | Medium | `refactor` | `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt` | Plan with Track C; after TB30, TB24, TA12, TA10 |

### Track C: Deferred structural work (`architecture-migration`)

| # | Item | Source | Severity | Scope Tag | Location (from the source) | Planning note |
|---|---|---|---|---|---|---|
| TC1 | Binary `ArrayBuffer` messaging for the file and download bridges | Ph3 P8 | Medium | `architecture-migration` | `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:352-377`, `:474-484`, `:432-435`; `template/src/main/java/com/valghora/shrimpl/webapp/PageDownloadBridge.kt:199-213`; `template/src/main/java/com/valghora/shrimpl/webapp/DarkTheme.kt:59,193` | Updates `docs/TEMPLATE_SPEC.md` T6.15 and T6.17; each androidx.webkit call in its own check (T1.3); keep the Base64 fallback; include TB33's backpressure. **T** |
| TC2 | A persisted or Shrimpl-served pre-parsed filter index | Ph3 P1 (step 3) | High (parent finding) | `architecture-migration` | `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:108-123` | Changes the protocol between Shrimpl and its web apps. Measure after TB23 first; any new channel needs TB20's signer checks. **T** |
| TC3 | Copy unchanged template entries raw, without re-deflating | Ph3 P9 (raw copy) | Medium (parent finding) | `architecture-migration` | `core/src/main/kotlin/com/valghora/shrimpl/core/build/WebAppBuilder.kt:223-257` | Needs a raw-copy-capable zip writer that is pure JVM and native-free (R0, rule 4). Measure after TB28 first |

Plan alongside Track C, at their reported `refactor` tag: TB34 (Ph3 R1), TB35 (Ph3 R2), TB20 (Ph2 #1, a profile contract change, see contradiction 6) and TB10 (Ph1 #5, Gradle Project Isolation).

---

## 4. Ranked Top 10 highest-leverage actions

In execution order: the verification baseline first, then agent guardrails and CI gates, then security and crash fixes, then the first code-level cleanups. Refactors come after.

| Rank | Title | Source Phase | Severity | Scope Tag | Execution note |
|---|---|---|---|---|---|
| 1 | Repair the Verify block so it runs from a fresh clone and matches CI (TB1) | Phase 5 (F1), Phase 1 (#19) | Medium (F1), Low (#19) | `safe-local-fix` | Add `git fetch origin develop` and the three `scripts/check_page_alignment.sh` runs to AGENTS.md "Verify", and make `scripts/check_comments.sh` and `scripts/check_docs.py` stop with one clear line on an unknown base instead of skipping silently or printing a traceback. Every later item uses Verify as its check. |
| 2 | Turn the irreversible-git and attribution rules into mechanical guards (TB11) | Phase 5 (F3, F2), Phase 4 (B3) | Medium | `safe-local-fix` | Add a `permissions.deny` list (force-push, push to `main`, tags) and the attribution setting to `.claude/settings.json`, plus tracked `.githooks/commit-msg` and `.githooks/pre-push` that `scripts/setup_agent_env.sh` installs through `core.hooksPath`. In the same change, state in the script header and in AGENTS.md that the script sets the owner's identity, and gate that step, so the guards cover all the remaining work. |
| 3 | Make the `main` pull request check and the Release workflow require a verified commit (TB2) | Phase 1 (#6, #17, #1, #2) | High (#1, #2), Medium (#6), Low (#17) | `refactor` (#1); `safe-local-fix` (#2, #6, #17) | First restrict the "Already verified?" lookup to this workflow's `workflow_dispatch` runs and let it survive API errors (#6, #17). Then reuse that tree match in a non-skipping gate job, made the required check for pull requests into `main`, and in `release.yml` job `version` (#1, #2); check the live branch protection, which no phase queried. |
| 4 | Harden the inputs of the signed release build (TB3) | Phase 1 (#7, #4, #3) | Medium | `safe-local-fix` | Set `cache-disabled: true` on `setup-gradle` in `release.yml`, generate `gradle/verification-metadata.xml` covering `com.hamondev.shevery.api` and the buildscript classpath, and pin a stable `androidx.annotation` with a CI step that fails on `-alpha`, `-beta` or `-rc` in `*ReleaseRuntimeClasspath`. These are Gradle changes, so the F-Droid workflow must be green too (R12.7). |
| 5 | Add a rule-check script and a lint warning ratchet (TB4) | Phase 5 (F4), Phase 1 (#9), Phase 4 (B7) | Medium (F4, #9), Low (B7) | `safe-local-fix` | Run `scripts/check_rules.sh --diff <base>` (stray `@Suppress` or `@SuppressLint`, lint baselines, template changes without both version bumps) in the Checks job and in Verify, plus a step that fails on lint warning IDs missing from a reviewed allow-list in `docs/BUILD_NOTES.md`, correcting its line 14 with Phase 2's triage. An allow-list check is not a lint baseline, so it stays within rule 3. |
| 6 | Clear the skill-update backlog and stop it stalling every session (TB12) | Phase 5 (F5, F6), Phase 4 (B6) | Medium (F5, F6), Low (B6) | `safe-local-fix` | Take the owner through F5's proposed "Not adopted" reasons for the 7 new upstream skills, the three Play rows (B6) and the stale `docs/DEVIATIONS.md:37` row (F6), then review the 7 vendored updates with `scripts/android_skills.sh update <name>`. Reword the "before other work" rule as F5 proposes; this item needs the owner's decisions, not code, so it can run alongside 1 to 5. |
| 7 | Close the trust gap on live settings and filter lists (TB20) | Phase 2 (#1) | High | `refactor` | Embed the allowed builder package names and SHA-256 signer digests at build time and check them with `hasSigningCertificate` in `AppOptionsSender` `fetch` and `send` before any `call` or `openInputStream`, with caps on list version and size and an instrumented rogue-provider test. It is a template contract change (both version bumps) that protects installed web apps once they are rebuilt; Phase 3 P13's provider cache comes after it. |
| 8 | Ship the Shrimpl crash-fix batch (TA1 to TA6) | Phase 2 (#4, #5, #2, #7, #3, #8) | Medium | `safe-local-fix` | Start with `SigningKeyException` in `HomeViewModel.refresh` (a crash on every launch with no way to Settings), then the redirect `IllegalArgumentException`, a lazy thread-safe `container`, `_records.update {}` with serialized writes, the Shevery writer and `PmShell` timeout, and the recovery crash loop. Each source finding names the unit or Robolectric test to add. |
| 9 | Rework the Home refresh path (TA7) | Phase 3 (P2, P12), Phase 2 (#18) | High (P2), Low (P12, #18) | `safe-local-fix` | Refresh only on resume, on `records` changes and on terminal build states, keep one cancellable `refreshJob`, reuse `InstalledApp` values for unchanged packages, and rasterize outside composition. In the same change, drop the Activity `context` parameters and call `InstalledApps.isInstalled` in `EditViewModel.refresh`. |
| 10 | Restore the androidx.webkit invariant in one template branch (TA9 to TA12) | Phase 1 (#9), Phase 4 (A1, A7, A4), Phase 2 (#10, #14), Phase 3 (P7) | Medium (#9, A1, P7), Low (A7, A4, #10, #14) | `safe-local-fix` | Put each `JavaScriptReplyProxy.postMessage` site in its own `isFeatureSupported(WEB_MESSAGE_LISTENER)` check, fix the 3 `UseKtx` warnings and shorten the nine invariant copies; in the same branch add `@Volatile` to `WebApp.profile` (and `DesktopSessionController.config`), catch `SecurityException` for page-built intents and downloads, and stop Ctrl + wheel zoom saving unchanged values. One branch means one version bump and one emulator test pass. |

Next in line: TB23 (Ph3 P1 steps 1 and 2, High, the first refactor), TA8 (Ph2 #6), TA20 (Ph4 A5), TB9 (Ph1 #14, Ph5 F8), then TA18 before TB25.

---

## Appendix: where each finding went

**Phase 1**

| ID | Severity | Scope Tag | Track item |
|---|---|---|---|
| #1 | High | `refactor` | TB2 (Top 10 #3) |
| #2 | High | `safe-local-fix` | TB2 (Top 10 #3) |
| #3 | Medium | `safe-local-fix` | TB3 (Top 10 #4) |
| #4 | Medium | `safe-local-fix` | TB3 (Top 10 #4) |
| #5 | Medium | `refactor` | TB10 |
| #6 | Medium | `safe-local-fix` | TB2 (Top 10 #3) |
| #7 | Medium | `safe-local-fix` | TB3 (Top 10 #4) |
| #8 | Medium | `safe-local-fix` | TB5 |
| #9 | Medium | `safe-local-fix` | TA9 (Top 10 #10), TB4 (Top 10 #5) |
| #10 | Low | `safe-local-fix` | TB10 |
| #11 | Low | `safe-local-fix` | TB8 |
| #12 | Low | `safe-local-fix` | TB8 |
| #13 | Low | `safe-local-fix` | TB8 |
| #14 | Low | `safe-local-fix` | TB9 |
| #15 | Low | `safe-local-fix` | TB7 |
| #16 | Low | `safe-local-fix` | TB6 |
| #17 | Low | `safe-local-fix` | TB2 (Top 10 #3) |
| #18 | Low | `safe-local-fix` | TB5 |
| #19 | Low | `safe-local-fix` | TB1 (Top 10 #1) |

**Phase 2**

| ID | Severity | Scope Tag | Track item |
|---|---|---|---|
| #1 | High | `refactor` | TB20 (Top 10 #7) |
| #2 | Medium | `safe-local-fix` | TA3 (Top 10 #8) |
| #3 | Medium | `safe-local-fix` | TA5 (Top 10 #8) |
| #4 | Medium | `safe-local-fix` | TA1 (Top 10 #8), TA15, TA17 |
| #5 | Medium | `safe-local-fix` | TA2 (Top 10 #8) |
| #6 | Medium | `safe-local-fix` | TA8 |
| #7 | Medium | `safe-local-fix` | TA4 (Top 10 #8) |
| #8 | Medium | `safe-local-fix` | TA6 (Top 10 #8), TB22 |
| #9 | Low | `safe-local-fix` | TA17 |
| #10 | Low | `safe-local-fix` | TA11 (Top 10 #10) |
| #11 | Low | `safe-local-fix` | TA16 |
| #12 | Low | `safe-local-fix` | TB33 (with TC1) |
| #13 | Low | `refactor` | TB21 |
| #14 | Low | `safe-local-fix` | TA10 (Top 10 #10) |
| #15 | Low | `safe-local-fix` | TA17 |
| #16 | Low | `safe-local-fix` | TA14 |
| #17 | Low | `safe-local-fix` | TA15 |
| #18 | Low | `safe-local-fix` | TA7 (Top 10 #9), TA3 (startup part) |

**Phase 3**

| ID | Severity | Scope Tag | Track item |
|---|---|---|---|
| P1 | High | `refactor` (steps 1-2); `architecture-migration` (step 3) | TB23; TC2 |
| P2 | High | `safe-local-fix` | TA7 (Top 10 #9) |
| P3 | Medium | `safe-local-fix` | TB24 |
| P4 | Medium | `refactor` | TB25 |
| P5 | Medium | `safe-local-fix` | TB26 |
| P6 | Medium | `refactor` | TB27 |
| P7 | Medium | `safe-local-fix` | TA12 (Top 10 #10) |
| P8 | Medium | `architecture-migration` | TC1 |
| P9 | Medium | `refactor` (caching); `architecture-migration` (raw copy) | TB28; TC3 |
| P10 | Medium | `refactor` | TB29 |
| P11 | Low | `safe-local-fix` | TA19 |
| P12 | Low | `safe-local-fix` | TA7 (Top 10 #9) |
| P13 | Low | `safe-local-fix` | TA13 (provider cache after TB20) |
| D1 | Medium | `refactor` | TB25 |
| D2 | Medium | `refactor` | TB30 |
| D3 | Medium | `refactor` | TB31 |
| D4 | Low | `safe-local-fix` | TB31 |
| D5 | Low | `safe-local-fix` | TB32 |
| D6 | Low | `safe-local-fix` | TB32 (in TA9's branch) |
| D7 | Low | `safe-local-fix` | TB32 |
| R1 | Medium | `refactor` | TB34 |
| R2 | Medium | `refactor` | TB35 |
| R3 | Low | `refactor` | TB25 |
| R4 | Low | `refactor` | TB31 |
| R5 | Low | `safe-local-fix` | TA18 |

**Phase 4**

| ID | Severity | Scope Tag | Track item |
|---|---|---|---|
| A1 | Medium | `safe-local-fix` | TA9 (Top 10 #10) |
| A5 | Medium | `safe-local-fix` | TA20 |
| B1 | Medium | `safe-local-fix` | TB16 |
| B2 | Medium | `safe-local-fix` | TB16 |
| B3 | Medium | `safe-local-fix` | TB11 (Top 10 #2) |
| B4 | Medium | `safe-local-fix` | TB17 |
| A2 | Low | `safe-local-fix` | TA21 |
| A3 | Low | `safe-local-fix` | TA21 |
| A4 | Low | `safe-local-fix` | TA10 (Top 10 #10) |
| A6 | Low | `safe-local-fix` | TA21 |
| A7 | Low | `safe-local-fix` | TA9 (Top 10 #10) |
| A8 | Low | `safe-local-fix` | TB19 |
| A9/A10 | Low | `safe-local-fix` | TA21 |
| A11 | Low | `safe-local-fix` | TB19 |
| B5 | Low | `safe-local-fix` | TB18 |
| B6 | Low | `safe-local-fix` | TB12 (Top 10 #6) |
| B7 | Low | `safe-local-fix` | TB4 (Top 10 #5), TB8, TB18 |

**Phase 5**

| ID | Severity | Scope Tag | Track item |
|---|---|---|---|
| F1 | Medium | `safe-local-fix` | TB1 (Top 10 #1) |
| F2 | Medium | `safe-local-fix` | TB11 (Top 10 #2) |
| F3 | Medium | `safe-local-fix` | TB11 (Top 10 #2) |
| F4 | Medium | `safe-local-fix` | TB4 (Top 10 #5) |
| F5 | Medium | `safe-local-fix` | TB12 (Top 10 #6) |
| F6 | Medium | `safe-local-fix` | TB12 (Top 10 #6) |
| F7 | Low | `safe-local-fix` | TB13 |
| F8 | Low | `safe-local-fix` | TB9 |
| F9 | Low | `refactor` | TB14 |
| F10 | Low | `safe-local-fix` | TB17 (change log); TB1 (`--diff` in the code-comments routine) |
| F11 | Low | `safe-local-fix` | TB15 |
| F12 | Low | `safe-local-fix` | TB13 |
| F13 | Low | `safe-local-fix` | TB13 |
