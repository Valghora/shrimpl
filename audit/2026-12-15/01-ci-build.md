# Phase 1 Audit: Repository Structure, Gradle Configuration, CI/CD Hygiene

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/determined-brown-74xul1` at `ade3e35` (identical to `origin/develop`, `git diff origin/develop HEAD` empty).
- Date: 2026-12-15. Mode: read-only. No repository source or config file was modified.
- Side effects of inspection: Gradle wrote only to ignored outputs (`*/build/`, the project cache under `~/.cache/projects/`); the session-start hook (not this audit) rewrote the ignored `local.properties` and AGP auto-installed `build-tools/36.0.0` into `/opt/android-sdk`.

## 0. Baseline logs: not available

The three requested inputs do not exist. `ls /tmp/audit/baseline/` returned "No such file or directory", `/tmp/audit` itself did not exist, and a filesystem search for `gradle-checks.log` found nothing.

- `/tmp/audit/baseline/gradle-checks.log`: NOT FOUND, not inspected.
- `/tmp/audit/baseline/static-analysis.log`: NOT FOUND, not inspected.
- `/tmp/audit/baseline/verify.log`: NOT FOUND, not inspected.

To give section 3 real evidence, this audit ran the Verify commands from `AGENTS.md` ("Verify") itself. The output is a substitute for the missing baseline, not the baseline. It is cited as **[audit-run]**:

- Gradle: `./gradlew $GRADLE_FLAGS --console=plain --warning-mode=all :core:check :template:testDebugUnitTest :template:lintRelease :template:assembleRelease :shrimpl:testStandardDebugUnitTest :shrimpl:testPlayDebugUnitTest :shrimpl:lintStandardRelease :shrimpl:lintPlayRelease :shrimpl:assembleStandardDebug :shrimpl:assemblePlayDebug`. Log: `/tmp/audit/verify.log`.
- `scripts/check_comments.sh --diff origin/develop` and `scripts/check_docs.py --diff origin/develop`.
- Not run: the three `scripts/check_native_code.sh` invocations, `scripts/check_page_alignment.sh`, `scripts/check_signing_blocks.sh`, any release build (`assembleStandardRelease`), and the Emulator and F-Droid workflows. The container has no KVM, so instrumented tests cannot run here.

---

## 1. Repository map

### 1.1 Gradle build

| Item | Value | Source |
|---|---|---|
| Gradle | 9.9.4, `distributionSha256Sum` pinned, `validateDistributionUrl=true` | `gradle/wrapper/gradle-wrapper.properties` |
| AGP | 9.5.3, with built-in Kotlin (no `kotlin-android` plugin) | `gradle/libs.versions.toml:2`, `docs/BUILD_NOTES.md` "AGP 9 built-in Kotlin" |
| R8 | 9.6.1 forced on the root buildscript classpath, overriding AGP's 9.5.29 for reproducibility | `build.gradle.kts:3-10`, `libs.versions.toml:4` |
| Kotlin / Compose compiler | 2.5.0; `org.jetbrains.kotlin.plugin.compose` shares `version.ref = "kotlin"`, so the two stay aligned | `libs.versions.toml:5,76` |
| JDK | toolchain 21 in all modules (`jvmToolchain(21)`), bytecode Java 17 | `core/build.gradle.kts:10-21`, `template/build.gradle.kts:42-57`, `shrimpl/build.gradle.kts:144-167` |
| SDK | compileSdk 37.2 (`release(37) { minorApiLevel = 2 }`), targetSdk 37, minSdk 36 | `template/build.gradle.kts:18-26`, `shrimpl/build.gradle.kts:55-62` |
| Compose BOM | 2026.12.00 (resolves `ui` 1.13.1, `material3` 1.5.0, `material-icons-core` 1.7.8) | `libs.versions.toml:25`, [audit-run] `dependencies` |
| gradle.properties | `org.gradle.caching=true`, `org.gradle.parallel=true`, `org.gradle.configuration-cache=true`, `-Xmx4g` | `gradle.properties:1-4` |
| Repositories | `FAIL_ON_PROJECT_REPOS`; Google, Google's Central mirror, Central; Shevery's Maven repo on `raw.githubusercontent.com` restricted with `exclusiveContent` to group `com.hamondev.shevery.api` | `settings.gradle.kts:11-25` |
| Versioning | `shrimpl.appVersion=1.3.1`, `shrimpl.appVersionCode=131` (the build fails if they disagree), `shrimpl.templateVersion=1.1.2` | `gradle.properties:13-16`, `build.gradle.kts:23-46` |

### 1.2 Modules and dependency graph

```
:shrimpl (com.android.application, Compose)  --implementation-->  :core
   |  bundles template-release-unsigned.apk as an asset (BundleTemplate task, dependsOn :template:assembleRelease)
:template (com.android.application, Views + WebView)  --implementation-->  :core
:core (kotlin("jvm"), pure JVM)
   |  test task dependsOn :template:assembleRelease (tests patch the real template APK)
```

There is no project-dependency cycle. There is a cross-project task edge `:core:test -> :template:assembleRelease -> :core:jar`, wired by hard-coded paths (finding B3).

| Module | Plugins | Source sets | Variants | Entry points |
|---|---|---|---|---|
| `:core` | `kotlin.jvm`, `kotlin.serialization`, `jacoco` | `main` (`core/src/main/kotlin/com/valghora/shrimpl/core/{adblock,build,discovery,download,files,icons,profile,records,share,testing,update}`), `test` | n/a. JaCoCo line coverage of 95 % or more is enforced by `check` (`core/build.gradle.kts:48-62`) | Library; `WebAppBuilder` and related build logic (apksig) |
| `:template` | `com.android.application` | `main`, `debug` (`TestTreeProvider.kt`, debug manifest), `test`, `androidTest` (18 files) | `debug`, `release` (R8 `optimization { enable = true }`, unsigned) | `com.valghora.shrimpl.webapp.WebApp` (Application), `.MainActivity` (LAUNCHER), FileProvider `${applicationId}.files` (`template/src/main/AndroidManifest.xml:44-92`) |
| `:shrimpl` | `com.android.application`, `kotlin.serialization`, `kotlin.compose`, `jacoco` | `main`, `standard` (Shevery/root installers, `ShellService` + AIDL, self-updater, `keepRules/shell-service.keep`), `play` (`store/Store.kt`), `debug` (strings), `test`, `testStandard`, `testPlay`, `androidTest` | flavor dimension `store`: `standard`, `play`; build types `debug` (`.debug` suffix, committed debug key, unit-test coverage), `release` (R8, env-var signing). Variants: `standardDebug`, `standardRelease`, `playDebug`, `playRelease` | `com.valghora.shrimpl.ShrimplApp` (Application, `Configuration.Provider` for WorkManager), `.MainActivity` (LAUNCHER), `.install.InstallStatusReceiver` (not exported), `.data.AppOptionsProvider` (exported, `${applicationId}.appoptions`), standard flavor: Shevery provider `${applicationId}.shevery` (`shrimpl/src/main/AndroidManifest.xml:27-72`, `shrimpl/src/standard/AndroidManifest.xml:15-23`) |

Size: about 26.4 k lines of Kotlin across the three modules.

### 1.3 Key dependencies (as `standardReleaseRuntimeClasspath` resolves them, [audit-run])

- `:core`: `kotlinx-serialization-json` 1.13.0 (`api`), `com.android.tools.build:apksig` 9.5.3.
- `:template`: core-ktx 1.19.1, appcompat 1.8.0, material 1.14.0, activity-ktx 1.13.0, webkit 1.18.0.
- `:shrimpl`: core-ktx, webkit, lifecycle 2.11.1 (runtime-ktx, viewmodel-compose, runtime-compose, viewmodel-navigation3), work-runtime-ktx 2.12.0, Compose BOM, material3-adaptive 1.3.0 (adaptive, layout, navigation3), navigation3 1.2.2, activity-compose 1.13.0, material 1.14.0 (for `MaterialColors.harmonize` only), and, in `standard` only, `com.hamondev.shevery.api:{api,provider}` 14.6.4 (pulls `shared` 14.6.4).
- Test: JUnit 4.13.2, Robolectric 4.18.1 with an offline `android-all-instrumented` runtime (`shrimpl/build.gradle.kts:215-233`), Compose ui-test-junit4, Espresso 3.7.0, UI Automator 2.4.1.

### 1.4 CI workflows (`.github/workflows/`)

| Workflow | Triggers | Jobs | Gate role |
|---|---|---|---|
| `android.yml` "Android" | `pull_request`, `workflow_dispatch` | `checks` (skip logic, `check_comments.sh`, `check_docs.py`), then `build` (core, template, shrimpl tests, lint, debug APKs, R0 and 16 KB alignment checks) | Required before merges to develop (dispatched by hand) and main (branch protection "Build") |
| `emulator.yml` "Emulator" | `workflow_dispatch` only | `instrumented` (build APKs, boot an API 37.2 x86_64 16 KB emulator, run connected tests) | Required by process before main |
| `fdroid.yml` "F-Droid" | `workflow_dispatch` only | `apk` (throwaway-signed standard release), then `fdroid` (fdroidserver container, lint, rewritemeta, build, `apksigcopier compare`) | Required by process for Gradle or recipe changes and before main |
| `release.yml` "Release" | `workflow_dispatch` only | `version` (refuses refs other than main, changelog checks), then `release` (signed `assembleStandardRelease`, cert, R0, alignment and signing-block checks, `gh release create`) | Publishes |

There is no `dependabot.yml`, Renovate config, `CODEOWNERS`, or `gradle/verification-metadata.xml` in the repository (`find .github -type f` lists only the four workflows).

---

## 2. Build and dependency hygiene

### Observed positives (not findings)
- One version catalog holds every dependency and plugin version. No dynamic or `+` versions were found.
- The Kotlin, KGP and Compose compiler plugins share one version ref. AGP 9 built-in Kotlin is used correctly (no `kotlin-android`).
- The wrapper checksum is pinned. Repository content filtering (`exclusiveContent`) limits the third-party Shevery repository to its own group.
- [audit-run] The configuration cache stored an entry for the full Verify task set with no reported problems ("Configuration cache entry stored."). 28 of 212 tasks came `FROM-CACHE`, so the local build cache is effective.
- The custom tasks `BundleTemplate` and `BundleChangelog` (`shrimpl/build.gradle.kts:10-47`) declare typed inputs and outputs and `PathSensitivity.NONE`, so they are cacheable and safe for the configuration cache.
- Release signing reads only from environment variables, and nothing falls back to a key silently (`shrimpl/build.gradle.kts:83-106`).

### Findings

- [SEVERITY: Medium] Standard release ships a pre-release AndroidX artifact pulled in transitively by Shevery
  - Location: `shrimpl/build.gradle.kts:191-192` (`"standardImplementation"(libs.shevery.api)`, `libs.shevery.provider`); `gradle/libs.versions.toml:28` (`shevery = "14.6.4"`)
  - Evidence: [audit-run] `:shrimpl:dependencyInsight --configuration standardReleaseRuntimeClasspath --dependency androidx.annotation:annotation` selects `androidx.annotation:annotation:1.11.0-alpha01` "By conflict resolution", requested by `com.hamondev.shevery.api:api:14.6.4`, `:provider:14.6.4` and `:shared:14.6.4`. Every other requester asks for a stable version (1.0.0 to 1.10.0). The play flavor does not include Shevery, so the two store builds resolve different `androidx.annotation` versions.
  - Impact: An alpha artifact ships in the published standard APK, against the "latest stable" policy in `docs/BUILD_NOTES.md` "Versions". The two flavors' dependency graphs diverge silently. The runtime risk is low (annotations are mostly compile-time and R8 strips them). It also shows that no check catches pre-release transitive upgrades.
  - Recommendation: Ask the Shevery maintainer for a build on a stable `androidx.annotation`. Meanwhile, pin a stable version with a `constraints { implementation("androidx.annotation:annotation") { version { strictly("1.10.0") } } }` block (or a catalog entry), and add a CI step that fails on `-alpha`, `-beta` or `-rc` in the `*ReleaseRuntimeClasspath` output.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] No dependency verification for artifacts, including a third-party repository served from a Git branch
  - Location: `settings.gradle.kts:16-19` (`maven("https://raw.githubusercontent.com/HmnDev-Tech/Shevery-API/maven")`); `gradle/verification-metadata.xml` (absent)
  - Evidence: The repository has no `verification-metadata.xml`. Shevery artifacts resolve from a mutable branch of a GitHub repository. `release.yml:125-131` runs `./gradlew :shrimpl:assembleStandardRelease` with `SHRIMPL_RELEASE_STORE_PASSWORD`, `SHRIMPL_RELEASE_KEY_ALIAS`, `SHRIMPL_RELEASE_KEY_PASSWORD` and the decoded keystore available to the build process.
  - Impact: A force-push to the Shevery `maven` branch, or a compromised upstream artifact, would go into the signed release unnoticed, and Gradle-resolved code would run with signing secrets in scope. F-Droid's reproducible rebuild only partly covers this: it builds from the same inputs and pulls Shevery through its own srclib.
  - Recommendation: Generate `gradle/verification-metadata.xml` (`./gradlew --write-verification-metadata sha256 help` plus the release tasks). At minimum, cover `com.hamondev.shevery.api` and the buildscript classpath. Document the update routine in `docs/BUILD_NOTES.md`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Cross-project outputs consumed through hard-coded paths and `dependsOn`
  - Location: `core/build.gradle.kts:30-38` (`templateApk = ...file("template/build/outputs/apk/release/template-release-unsigned.apk")`, `tasks.test { dependsOn(":template:assembleRelease") }`); `shrimpl/build.gradle.kts:49-50,152-157` (`neutralTemplateApk`, `dependsOn(":template:assembleRelease")`)
  - Evidence: Both consumers reach into another project's `build/` directory by literal path rather than through a consumable configuration or AGP's artifact API. `:core:test` also passes the absolute path through `systemProperty("templateApk", templateApk.asFile.path)`.
  - Impact: This is incompatible with Gradle Project Isolation. It breaks silently if AGP changes the output file name (for example, if the template is ever signed). It forces the full R8 template release build before any `:core` test, and the absolute path in a test system property becomes a task input that differs between machines, which defeats remote and relocated build-cache hits for `:core:test`.
  - Recommendation: Expose the template APK from `:template` through a consumable configuration (`artifacts { add("templateApk", ...) }` fed by `androidComponents.onVariants { it.artifacts.get(SingleArtifact.APK) }`), resolve it in `:core` and `:shrimpl`, and pass it to the test through a `CommandLineArgumentProvider` with `@InputFile @PathSensitive(NONE)`.
  - Scope Tag: `refactor`

- [SEVERITY: Low] Absolute paths as test system properties defeat build-cache relocation
  - Location: `shrimpl/build.gradle.kts:222-225` (`systemProperty("robolectric.dependency.dir", robolectricRuntimeDir.get().asFile.absolutePath)`); `core/build.gradle.kts:35`
  - Evidence: `Test.systemProperties` are task inputs. The values here are absolute checkout paths.
  - Impact: `test*UnitTest` and `:core:test` outputs cannot be reused across checkouts or CI runners (each GitHub runner uses `/home/runner/work/...`, so the setup-gradle cache does help there; local cloud sessions with different paths do not). This costs build time, not correctness.
  - Recommendation: Supply the path through a `CommandLineArgumentProvider` whose directory is annotated `@InputDirectory @PathSensitive(RELATIVE)` (or `@Internal` plus a separate normalized input), as `template/build.gradle.kts:111-115` already does partly for `profileJson`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] AGP's default build-tools (36.0.0) are not provisioned by the SDK script and are auto-downloaded during the build
  - Location: `scripts/setup_android_sdk.sh:34-52`; module `android {}` blocks (no `buildToolsVersion`)
  - Evidence: [audit-run] log lines 15-20: "Checking the license for package Android SDK Build-Tools 36 ... Installing Android SDK Build-Tools 36 in /opt/android-sdk/build-tools/36.0.0". The script installs only the newest `build-tools/37.x.y` and `platforms/android-37.x`, chosen at run time from `sdk list --all`.
  - Impact: Every fresh environment downloads build-tools during the Gradle run, so the build depends on network access and license acceptance at build time. The Emulator workflow ("Not cached", `emulator.yml:248-250`) pays for it on every run. The script's "newest available" selection also means that a future `android-37.3` would be installed while the build needs `37.2`, which triggers another download. The CI cache key (`android-sdk-...-api37-${{ hashFiles('scripts/setup_android_sdk.sh') }}`, `android.yml:131`) does not capture either version, so cached and uncached runs can hold different SDK contents.
  - Recommendation: Pin `platforms/android-37.2` and the build-tools version AGP uses (or set `buildToolsVersion` to the installed 37.0.0 in both modules) explicitly in `setup_android_sdk.sh`, and include those versions in the cache key.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] SDK bootstrap download is not integrity-checked
  - Location: `scripts/setup_android_sdk.sh:24-26`
  - Evidence: `curl -fsSL --retry 4 -o "$tmp/clt.zip" ".../commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip"` is followed by `unzip`, with no SHA-256 comparison.
  - Impact: The download comes over TLS from `dl.google.com`, so the risk is low, but the cmdline-tools then install every other SDK package used by release builds.
  - Recommendation: Add a pinned `sha256sum -c` for the cmdline-tools zip next to `CMDLINE_TOOLS_BUILD`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] No JDK toolchain auto-provisioning; the tool check accepts JDK 17 while the build requires 21
  - Location: `settings.gradle.kts` (no `org.gradle.toolchains.foojay-resolver-convention`); `scripts/setup_android_sdk.sh:61` (`check "JDK 17+ ..."`)
  - Evidence: All modules call `jvmToolchain(21)`. With only JDK 17 present, the SDK script reports "ok" and Gradle then fails toolchain resolution. `scripts/setup_agent_env.sh:19-23` does check for 21, but `setup_android_sdk.sh` (used directly by CI and local setup) does not.
  - Impact: The setup messages are misleading on developer machines. CI is unaffected (`setup-java` installs 21).
  - Recommendation: Change the check to `-ge 21`, or add the foojay resolver plugin.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] R8 keep rules are minimal and correct in scope, but the minified Shrimpl release is never exercised by tests
  - Location: `shrimpl/src/standard/keepRules/shell-service.keep`; `shrimpl/build.gradle.kts:134-141`; `docs/BUILD_NOTES.md` "CI decisions" ("Shrimpl's release build ... runs only in the Release workflow")
  - Evidence: The only project keep rule is `-keep class com.valghora.shrimpl.install.ShellService { public <init>(android.content.Context); }`, flavor-scoped (Shevery instantiates it reflectively). All other rules come from consumer rules. `assembleStandardRelease` runs only in `fdroid.yml:244` and `release.yml:131`, and neither runs tests against the output. `assemblePlayRelease` and `bundlePlayRelease` run in no workflow. This was not verified locally (no release build was run). Whether AGP 9.5.3 picks up the `keepRules` source folder is taken from `docs/BUILD_NOTES.md` "R8" and was not independently confirmed.
  - Impact: A missing keep rule (for example, reflection through kotlinx-serialization or AIDL) would surface only on a user's device after release. This is a recorded decision (`docs/BUILD_NOTES.md` "CI decisions") but remains a residual risk. The Play variant's R8 output is entirely unbuilt in CI.
  - Recommendation: Keep the decision, but have the F-Droid workflow (already required before main) also install the minified standard APK on the emulator for a smoke launch, or add `:shrimpl:assemblePlayRelease` to it. Confirm the `keepRules` pickup once by checking `shrimpl/build/outputs/mapping/standardRelease/configuration.txt` for the `ShellService` rule.
  - Scope Tag: `safe-local-fix`

---

## 3. CI/CD workflows and baseline verification

### 3.1 Summary of the [audit-run] results (substitute for the missing baseline)

Gradle: `BUILD SUCCESSFUL in 4m 44s`, 212 actionable tasks (184 executed, 28 from cache), exit 0. Configuration cache entry stored with no problems reported.

| Check | Result |
|---|---|
| `:core:check` (tests and JaCoCo 95 % line rule) | Pass. 238 tests, 0 failures, 1 skipped: `com.valghora.shrimpl.core.build.SampleWebApps.buildSamples` (`assumeTrue`, "set SHRIMPL_SAMPLES_OUT to build sample web apps", `core/src/test/kotlin/com/valghora/shrimpl/core/build/SampleWebApps.kt:20`). The coverage figure was not extracted: `:core:jacocoTestReport` is not part of Verify, but `jacocoTestCoverageVerification` passed. |
| `:template:testDebugUnitTest` | Pass, 2 tests |
| `:shrimpl:testStandardDebugUnitTest` | Pass, 143 tests |
| `:shrimpl:testPlayDebugUnitTest` | Pass, 126 tests |
| `:template:lintRelease` | 0 errors, 8 warnings: 5 `RequiresFeature` (`FileAccessBridge.kt:196,211,434,438`, `ShareBridge.kt:60`: `JavaScriptReplyProxy.postMessage` outside a `WebViewFeature.isFeatureSupported(WEB_MESSAGE_LISTENER)` check), 3 `UseKtx` (`MainActivity.kt:694,1414,1423`, `Uri.parse` instead of `toUri`) |
| `:shrimpl:lintStandardRelease` | 0 errors, 4 warnings: `SetJavaScriptEnabled` (`discovery/RenderedPass.kt:142`), 3 `ExportedContentProvider` (`src/main/AndroidManifest.xml:53,64`, `src/standard/AndroidManifest.xml:17`) |
| `:shrimpl:lintPlayRelease` | 0 errors, 4 warnings: `SetJavaScriptEnabled`, 2 `ExportedContentProvider`, `UnusedResources` (`res/drawable/ic_stat_shrimpl.xml`, used only by the standard flavor) |
| Manifest merger | 2 warnings: "meta-data#androidx.work.WorkManagerInitializer was tagged ... to remove other declarations but no other declaration present" (`mergeStandardDebugUnitTestManifest`, `mergePlayDebugUnitTestManifest`; unit-test manifests only) |
| Packaging | "Unable to strip the following libraries, packaging them as they are: libandroidx.graphics.path.so" (both debug flavors). This is AndroidX native code in Shrimpl, allowed by R0 if it ships for all four ABIs. The R0 script was not run here, so ABI coverage was not verified in this audit. |
| `scripts/check_comments.sh --diff origin/develop` | Pass ("references, TODOs and requirement traces are in order"). The diff is empty, so only whole-tree checks ran. |
| `scripts/check_docs.py --diff origin/develop` | Pass ("requirement IDs and paths are in order"). The diff is empty. |
| `check_native_code.sh`, `check_page_alignment.sh`, `check_signing_blocks.sh` | NOT RUN |
| Instrumented tests (Emulator), F-Droid reproducibility | NOT RUN (no KVM; no access to workflow results) |

### 3.2 Verify (local) compared with CI enforcement

| Check | AGENTS.md Verify | `android.yml` Build | `emulator.yml` | `fdroid.yml` | `release.yml` |
|---|---|---|---|---|---|
| Compile all modules (debug) | yes | yes | debug + androidTest | - | - |
| `:core:check` (tests + 95 % coverage) | yes | yes (+ `jacocoTestReport`) | - | - | - |
| Template / Shrimpl unit + Robolectric tests | yes | yes | - | - | **no** |
| Android Lint (release variants) | yes | yes, with `lintVitalRelease` skipped for the template (`-x`) | - | - | only implicit `lintVital` |
| R0 native-code check | yes | yes | - | standard release | standard release |
| 16 KB page alignment | **no** | yes | - | yes | yes |
| `check_comments.sh`, `check_docs.py` | yes | yes (`checks` job) | - | - | - |
| Shrimpl R8 release build | no | **no** | no | standard only | standard only |
| Play release / AAB | no | no | no | no | no |
| Instrumented tests | no (no KVM) | no | yes | no | no |
| Static analysis beyond Lint (detekt, ktlint, CodeQL) | none | none | none | none | none |
| Dependency or vulnerability scan | none | none | none | none | none |

Lint warnings do not fail any job: there is no `lint { warningsAsErrors }`, `abortOnError` is at its default, and no report is compared against a previous count.

### 3.3 Findings

- [SEVERITY: High] The required "Build" check on pull requests into main is satisfied without running anything
  - Location: `.github/workflows/android.yml:25` (job `checks`, `if: github.event_name != 'pull_request' || github.event.pull_request.head.repo.full_name != github.repository`) and `:111` (job `build`, `needs: checks`); `AGENTS.md` "A merge to main", step 3 ("with the Build check passing (a skipped Build counts)")
  - Evidence: For a same-repository pull request (the only kind the release process opens: `develop` to `main`), `checks` is skipped, so `build` (which `needs` it) is skipped too. GitHub treats a skipped required check as passing. Whether develop's head was verified depends entirely on someone having dispatched Android, Emulator and F-Droid on develop's last commit by hand. Nothing in the pull request links that dispatched run to the merge.
  - Impact: Branch protection on `main` gives no automated assurance. A pull request opened before the dispatches, or after a later push to develop, merges green. `release.yml` then publishes from main without checking for passing runs (next finding).
  - Recommendation: For same-repository pull requests into `main`, run a lightweight `gate` job that does not skip. Through the Actions API (as the existing "Already verified?" step does), it should require successful Android Build, Emulator and F-Droid runs whose head commit has the same tree as the pull request head, and fail otherwise. Make that job the required check instead of `Build`.
  - Scope Tag: `refactor`

- [SEVERITY: High] The Release workflow publishes without confirming that the commit passed any verification
  - Location: `.github/workflows/release.yml:28-59` (job `version`), `:84-177` (job `release`)
  - Evidence: The only preconditions are `GITHUB_REF == refs/heads/main`, a version not yet released, and the changelog files. It runs no tests, no non-vital lint, and no lookup of Android, Emulator or F-Droid results for `GITHUB_SHA` or its tree. Combined with the previous finding, a commit can reach users having passed only `lintVitalRelease` and the APK structure checks.
  - Impact: A regression can be signed and published to GitHub Releases, which Shrimpl's in-app updater (R14.1) and Obtainium pull automatically.
  - Recommendation: Add a step to `version` that requires successful Android Build, Emulator (full suite, `inputs.tests` empty) and F-Droid runs on a commit with the same tree as `GITHUB_SHA` (reuse the tree-match logic from `android.yml:37-60`), or run `:shrimpl:testStandardDebugUnitTest` and `:shrimpl:lintStandardRelease` inline.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] The "Already verified?" shortcut compares a pull request's head tree with a run that built the merge commit
  - Location: `.github/workflows/android.yml:37-60` (step `verified`)
  - Evidence: The step accepts any successful "Android" run whose `head_sha` has the same tree as `HEAD`. For `pull_request` runs (fork pull requests, `:25`), `actions/checkout` builds `refs/pull/N/merge`, while the run's `head_sha` is the pull request's head commit. A fork pull request whose head tree is X but whose merge with its base was what passed would mark tree X as verified.
  - Impact: A later dispatch on a branch with tree X skips Build even though X itself was never built. The likelihood is low (fork pull requests to this repository are rare), but the step exists specifically to grant skips.
  - Recommendation: Filter the candidate runs to `event == "workflow_dispatch"` (`select(.event == "workflow_dispatch")` in the `--jq` expression), whose checkout is the head commit.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Release job builds with a Gradle cache restored from other runs while holding signing secrets
  - Location: `.github/workflows/release.yml:103` (`gradle/actions/setup-gradle@e8fca55...` with defaults), `:125-131`; `gradle.properties:2` (`org.gradle.caching=true`)
  - Evidence: The release job restores the Gradle user home, including the local build cache and downloaded dependencies, from GitHub Actions caches written by other workflow runs on accessible refs. `android.yml:122-125` and `emulator.yml:238-240` set `cache-read-only: false`, so every branch run writes. The job has `contents: write` and the release key in its environment.
  - Impact: A poisoned or stale cache entry (dependency jar, build-cache output) on a ref the main branch can read would flow into the signed release. F-Droid's independent rebuild limits the damage for the F-Droid channel, but not for the GitHub Releases APK.
  - Recommendation: In `release.yml`, set `cache-disabled: true` on `setup-gradle` (a clean build costs about 3.5 minutes, per `docs/BUILD_NOTES.md`), or at minimum run Gradle with `--no-build-cache` for the release task.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] The F-Droid workflow depends on unpinned upstream sources
  - Location: `.github/workflows/fdroid.yml:270` (`image: registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie`), `:295-296` (`git clone --depth 1` of fdroidserver and fdroiddata at HEAD), `:356` (`git -C "$home_vagrant/gradlew-fdroid" pull`), `:292-293` (`apt-get install` unpinned)
  - Evidence: The container tag is mutable and not digest-pinned. Three Git sources track upstream HEAD.
  - Impact: The required pre-release check can start failing, or start passing differently, without any change in this repository. This is the main flakiness risk in the pipeline. The security exposure is low: the job has `permissions: contents: read` and no secrets. The design intentionally mirrors F-Droid's live CI.
  - Recommendation: Keep tracking HEAD (that is the point), but log the resolved image digest and the fdroidserver and fdroiddata commit SHAs in the job output, so a sudden failure can be attributed to upstream. Optionally, add a `workflow_dispatch` input to pin them when bisecting.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Lint warnings are not enforced or ratcheted, and the documented warning count has drifted
  - Location: `docs/BUILD_NOTES.md:14` ("`:shrimpl` keeps one warning, `SetJavaScriptEnabled`"); `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:196,211,434,438`; `ShareBridge.kt:60`; module `android {}` blocks (no `lint {}` configuration)
  - Evidence: [audit-run] `:shrimpl` reports 4 warnings per flavor (the 3 `ExportedContentProvider` and the play-only `UnusedResources` are not mentioned in the doc). The template reports 8 warnings, including 5 `RequiresFeature` for `postMessage` without an `isFeatureSupported(WEB_MESSAGE_LISTENER)` check, which also reads against `AGENTS.md` rule 7 ("Each androidx.webkit call sits directly inside its own nested `WebViewFeature.isFeatureSupported` check").
  - Impact: New warnings can land without notice, since CI passes on any number of warnings, and the build notes no longer describe the real baseline. The `RequiresFeature` calls are probably safe in practice (a reply proxy exists only once the listener was registered behind the feature check), but neither lint nor the stated rule can confirm that.
  - Recommendation: Add a CI step that counts `<issue severity="Warning"` in `*/build/reports/lint-results-*.xml` and fails on any ID not in a reviewed allow-list kept in `docs/BUILD_NOTES.md`. This is not a lint baseline or suppression, so it is compatible with AGENTS.md rule 3. Fix the 3 `UseKtx` warnings, add the nested feature checks for the 5 `RequiresFeature` warnings (a template change, so `shrimpl.templateVersion` goes up), and correct `BUILD_NOTES.md:14`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] No automated dependency or action update tracking
  - Location: `.github/` (no `dependabot.yml` or Renovate config)
  - Evidence: `find .github -type f` lists only the four workflows. `docs/BUILD_NOTES.md` "Versions" records a manual "last checked 2026-12-13". Actions are SHA-pinned (`docs/BUILD_NOTES.md` "CI decisions"), which is correct but freezes them until someone updates them by hand.
  - Impact: Security fixes in SHA-pinned actions (`actions/checkout`, `setup-java`, `gradle/actions`, `actions/cache`, `upload-artifact`, `download-artifact`) and in Gradle dependencies arrive only when someone checks by hand.
  - Recommendation: Add `.github/dependabot.yml` with `package-ecosystem: github-actions` and `gradle`, targeting `develop`, weekly. Dependabot keeps SHA pins and the version comments. Its pull requests are same-repository pull requests, so they will not run Build automatically under the current design; they would be dispatched like any branch.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Untrusted-adjacent values are interpolated directly into `run:` scripts
  - Location: `.github/workflows/android.yml:46-47` (`${{ github.workflow }}`, `${{ github.run_id }}`), `:67-68` (`${{ github.event_name }}/${{ github.ref_name }}`, `${{ github.event.pull_request.base.sha }}`), `:88`, `:102,106` (`${{ steps.base.outputs.diff }}`)
  - Evidence: `github.ref_name` is a branch name, and Git allows `$`, `(`, `)` and `;`-like characters in branch names. It is expanded by the template engine before bash parses the script. For fork pull requests, `ref_name` is `N/merge`, so external contributors cannot inject. Only people who can create branches here can.
  - Impact: Low, because only collaborators can name branches, but this is the pattern GitHub's hardening guide warns against, and it would become exploitable if triggers widen (for example to `pull_request_target`).
  - Recommendation: Pass these values through `env:` (for example `REF_NAME: ${{ github.ref_name }}`) and reference `"$REF_NAME"` in the script.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] The Checks job can fail on a transient GitHub API error
  - Location: `.github/workflows/android.yml:46-47` (`runs=$(gh api "repos/.../actions/runs?status=success&per_page=50" ...)`), `timeout-minutes: 5` (`:27`)
  - Evidence: Actions runs `run:` steps with `bash -e`. A non-zero exit of the `gh api` call inside the command substitution fails the step, and with it the whole workflow, although this lookup is only an optimization. The loop can make up to about 100 API calls (two per candidate run) within the 5-minute budget. The run list is not filtered by workflow server-side, so up to 50 runs of other workflows crowd it out.
  - Impact: A false red on the gating workflow, and a skip optimization that may miss candidates.
  - Recommendation: Use `|| runs=""` on the lookup, and query `repos/{repo}/actions/workflows/android.yml/runs?status=success&per_page=50` so the results are this workflow's runs only.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Emulator workflow: unused `actions: read` permission and unpinned emulator package
  - Location: `.github/workflows/emulator.yml:213-215`; `scripts/start_emulator.sh:38` (`"$SDKMANAGER" --install "emulator" "$IMAGE"`)
  - Evidence: Neither the workflow nor `scripts/{start_emulator,run_instrumented_tests,collect_emulator_artifacts}.sh` calls `gh` or the Actions API (`grep -n "gh \|GH_TOKEN"` found no matches). The emulator binary is whatever version is newest on each run. This script also uses the deprecated `sdkmanager`, while `setup_android_sdk.sh` uses the `android` CLI (`docs/BUILD_NOTES.md` "SDK setup").
  - Impact: The token is broader than needed, which is minor. A new emulator release can break the required pre-main check without any repository change.
  - Recommendation: Drop `actions: read` from `emulator.yml`. Pin the emulator build (`emulator;<version>` is not installable by version through sdkmanager, so record the version in the job log and in `docs/TESTING.md` for attribution).
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Local Verify omits checks that CI runs, and CI repeats Gradle start-up five times
  - Location: `AGENTS.md` "Verify"; `.github/workflows/android.yml:141-178`
  - Evidence: CI's Build runs `scripts/check_page_alignment.sh` (`:177-178`) and `:core:jacocoTestReport` (`:142`). Neither is in the AGENTS.md Verify block. Build makes five separate `./gradlew` invocations, each with `-x :template:lintVitalRelease`. With the configuration cache each invocation stores a separate entry, because each task set differs.
  - Impact: A 16 KB alignment regression passes local Verify and first fails in CI. The repeated invocations add about 5 to 15 s of configuration and daemon overhead each. The step-per-stage layout is a recorded decision (`docs/BUILD_NOTES.md` "CI decisions") that makes failures easy to read.
  - Recommendation: Add `scripts/check_page_alignment.sh` (same three APKs) to the AGENTS.md Verify block. Keeping the step split is reasonable.
  - Scope Tag: `safe-local-fix`

### 3.4 Items checked with no finding
- Third-party actions: every `uses:` in all four workflows is pinned to a 40-character commit SHA with a version comment (`grep -rn "uses:" .github/workflows | grep -v '@[0-9a-f]{40}'` returned nothing).
- Workflow-level permissions are `contents: read` everywhere. Only the `release` job raises to `contents: write`. Fork pull requests run with a read-only token and no secrets. No `pull_request_target` trigger exists.
- The release key is decoded into `$RUNNER_TEMP` and deleted in an `if: always()` step (`release.yml:115-123,179-181`). The publish step refuses a debug-signed APK (`release.yml:134-143`). The F-Droid workflow uses a throwaway key, so release secrets stay out of it (`fdroid.yml:229-244`).
- Concurrency: Android, Emulator and F-Droid cancel superseded runs per ref. Release serializes without cancelling (`cancel-in-progress: false`).
- Gradle caching: `setup-gradle` is used in all four workflows. The Android SDK is cached in Android, F-Droid and Release, and deliberately not in Emulator (`emulator.yml:248`, a measured decision).
- Gradle wrapper: checksum pinned in `gradle-wrapper.properties`. setup-gradle v6 performs wrapper validation by default (taken from setup-gradle's documented behavior, not checked in a run log).
- Committed `shrimpl/debug.keystore` with the password `android`: deliberate and documented (`docs/BUILD_NOTES.md` "Debug signing key"). The Release workflow rejects `CN=Android Debug`.

---

## 4. Not inspected or not verified

- The baseline logs in `/tmp/audit/baseline/` (absent, see section 0).
- GitHub branch protection or ruleset settings for `main` and `develop`, and recent workflow run history and results. These were not queried. The finding about the main gate relies on `AGENTS.md` text and the workflow YAML, not on the live protection rules.
- Release and minified builds (`assembleStandardRelease`, `assemblePlayRelease`, `bundlePlayRelease`), the R8 mapping and configuration outputs, and the R0, alignment and signing-block scripts.
- Instrumented (Emulator) tests and F-Droid reproducibility (no KVM, no upstream build image here).
- Configuration-cache reuse: only "stored, no problems" was observed. A second identical run to confirm "reused" was not done.
- `:core` line-coverage percentage (the verification task passed; the report task was not run).
- Contents of `scripts/run_instrumented_tests.sh`, `collect_emulator_artifacts.sh`, `release_notes.sh`, `check_native_code.sh`, `check_page_alignment.sh` and `check_signing_blocks.sh` beyond targeted greps.
- Vendored skills under `.claude/skills/`: not reviewed, outside this phase. The session-start hook reported upstream updates for 7 vendored skills and 7 new upstream skills. Under `AGENTS.md` "Vendored skills" that is for the owner to decide.

## 5. Findings index

| # | Severity | Title | Scope |
|---|---|---|---|
| 1 | High | The required "Build" check on pull requests into main is satisfied without running anything | refactor |
| 2 | High | The Release workflow publishes without confirming that the commit passed any verification | safe-local-fix |
| 3 | Medium | Standard release ships a pre-release AndroidX artifact (`androidx.annotation:1.11.0-alpha01`) via Shevery | safe-local-fix |
| 4 | Medium | No dependency verification for artifacts, including a third-party repository served from a Git branch | safe-local-fix |
| 5 | Medium | Cross-project outputs consumed through hard-coded paths and `dependsOn` | refactor |
| 6 | Medium | The "Already verified?" shortcut compares a pull request's head tree with a run that built the merge commit | safe-local-fix |
| 7 | Medium | Release job builds with a Gradle cache restored from other runs while holding signing secrets | safe-local-fix |
| 8 | Medium | The F-Droid workflow depends on unpinned upstream sources | safe-local-fix |
| 9 | Medium | Lint warnings are not enforced or ratcheted, and the documented warning count has drifted | safe-local-fix |
| 10 | Low | Absolute paths as test system properties defeat build-cache relocation | safe-local-fix |
| 11 | Low | AGP's default build-tools (36.0.0) are not provisioned and are auto-downloaded | safe-local-fix |
| 12 | Low | SDK bootstrap download is not integrity-checked | safe-local-fix |
| 13 | Low | No JDK toolchain auto-provisioning; the tool check accepts JDK 17 | safe-local-fix |
| 14 | Low | R8 keep rules are minimal, but the minified Shrimpl release is never exercised by tests | safe-local-fix |
| 15 | Low | No automated dependency or action update tracking | safe-local-fix |
| 16 | Low | Untrusted-adjacent values are interpolated directly into `run:` scripts | safe-local-fix |
| 17 | Low | The Checks job can fail on a transient GitHub API error | safe-local-fix |
| 18 | Low | Emulator workflow: unused `actions: read` permission and unpinned emulator package | safe-local-fix |
| 19 | Low | Local Verify omits checks that CI runs | safe-local-fix |
