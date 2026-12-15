# Phase 3 Audit: Runtime Efficiency, Deduplication, Refactoring Opportunities

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/elegant-johnson-63as70` at `df5d3eb` (working tree clean).
- Date: 2026-12-15. Mode: read-only. No repository file was created, modified or deleted; this report is the only file written.
- Module context: `/tmp/audit/01-ci-build.md` does not exist (`/tmp/audit` was absent at the start of this phase). The Phase 1 report was read from its committed copy, `audit/2026-12-15/01-ci-build.md`, and the Phase 2 report from `audit/2026-12-15/02-logic-security.md` so that findings already raised there are not repeated.

## 0. Method and limits

- Static inspection only. No profiler, Perfetto trace, Macrobenchmark or Compose compiler report was run: there is no emulator or device in this container, and `template/build/outputs/` is empty (no APK to measure). Every "Impact" below is a reasoned estimate from the code, not a measurement.
- Compose stability was judged from the build configuration: `shrimpl/build.gradle.kts` has no `composeCompiler { }` block and the repository has no stability configuration file and no `@Stable`/`@Immutable` annotations. With Kotlin 2.5.0 strong skipping is on by default, so unstable parameters are compared by instance (`===`) and lambdas are memoized by their captures.
- Inspected in full or in the relevant parts: `:core` (`adblock/*`, `build/WebAppBuilder.kt`, `DesktopSessionController.kt`, `profile/ProfileForm.kt`, `profile/ProfileDerived.kt`, `discovery/IconChooser.kt`, `discovery/SimpleIcons.kt`, `discovery/Discovery.kt` parts); `:template` (`MainActivity.kt`, `AdBlocker.kt`, `AppOptionsSender.kt`, `SessionPrefs.kt`, the `install` functions of every bridge, `FileAccessBridge.kt` read path and its JS, `PageDownloadBridge.kt` JS); `:shrimpl` (`ui/home/*`, `ui/edit/*`, `ui/create/CreateViewModel.kt`, `ui/form/ProfileFormFields.kt` top level, `ui/common/SettingsItems.kt`, `ui/common/BuildController.kt`, `ui/icons/IconPreview.kt`, `icons/IconRenderer.kt`, `build/WebAppFactory.kt`, `data/{AppSettings,WebAppStore,InstalledApps,FilterListStore}.kt`, `discovery/SiteDiscovery.kt`, `ui/ShrimplNavigation.kt`).
- Not inspected: the `standard` flavor's installers and self-updater beyond what Phase 2 covered; `ui/settings/SettingsScreen.kt` and `AboutSection.kt` bodies; `ui/icons/CustomIconSheet.kt`, `IconTiles.kt` bodies; `discovery/RenderedPass.kt`; `ManifestPatcher.kt`, `ResourceTable.kt`, `StringPool.kt` internals; the vendored `template/src/main/assets/darkreader/darkreader.js`; all test sources.

## 1. Summary

| # | Severity | Title | Scope Tag |
|---|---|---|---|
| P1 | High | Every web app parses its filter lists twice per cold start and compiles a throwaway regex per pattern rule | `refactor` |
| P2 | High | Home re-queries the package manager and re-rasterizes every icon on each build stage | `safe-local-fix` |
| P3 | Medium | Per-request ad-block path re-parses the URL and allocates on WebView's network thread | `safe-local-fix` |
| P4 | Medium | `:core` model types are unstable to Compose, so list rows cannot skip | `refactor` |
| P5 | Medium | Icon previews render a 432 px ARGB bitmap per row, uncached, on every re-entry | `safe-local-fix` |
| P6 | Medium | Settings sections measure, write state, then recompose every item (composition-phase feedback loop) | `refactor` |
| P7 | Medium | Ctrl + wheel zoom writes SharedPreferences and resets `textZoom` on every scroll event | `safe-local-fix` |
| P8 | Medium | File and download bridges move bytes as Base64 inside JSON | `architecture-migration` |
| P9 | Medium | On-device build re-reads the template several times and inflates/deflates every entry, per app in a batch | `refactor` |
| P10 | Medium | Site discovery runs every network and WebView step serially | `refactor` |
| P11 | Low | Smaller per-call allocations and regex compilation in repeated paths | `safe-local-fix` |
| P12 | Low | Edit page uses the icon-loading lookup only to test "installed" | `safe-local-fix` |
| P13 | Low | Every web app foreground does five SharedPreferences writes and a provider query | `safe-local-fix` |
| D1 | Medium | The app status and action-menu rules are written five times on Home and again on Edit | `refactor` |
| D2 | Medium | Hex color parsing and contrast logic are spread over four places in `:core` | `refactor` |
| D3 | Medium | `BuildController.start` duplicates `runBatch` | `refactor` |
| D4 | Low | Two identical minimum-duration pacers | `safe-local-fix` |
| D5 | Low | `AppSettings` repeats one persisted-StateFlow pattern ten times | `safe-local-fix` |
| D6 | Low | Six JS bridges repeat the same feature-checked install block; two scripts repeat the same Base64 helper | `safe-local-fix` |
| D7 | Low | Repeated small wiring: rebuild request, provider loop, live-settings override, one-shot messages, build sheet | `safe-local-fix` |
| R1 | Medium | Template `MainActivity` is a 1,681-line god class | `refactor` |
| R2 | Medium | `DesktopSessionController` mixes six concerns and is a dependency of profile code | `refactor` |
| R3 | Low | Oversized composables: `HomeScreen`, `AppItem`, `ProfileFormFields` | `refactor` |
| R4 | Low | Leaky layer placement: a business rule in a UI file, UI pacing in the build factory | `refactor` |
| R5 | Low | `EditViewModel.dirty` is a non-observable getter read during composition | `safe-local-fix` |

No over-engineered single-implementation interfaces or pass-through wrapper layers worth flattening were found: `Installer` has three real implementations, `IconSources` has a test seam and two production uses, and the ViewModels' pass-through setters to `AppSettings` are conventional and cheap.

---

## 2. Runtime and UI efficiency

- [SEVERITY: High] Every web app parses its filter lists twice per cold start and compiles a throwaway regex per pattern rule
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:108-123` (`rebuildIfNeeded`), `:72-75` (`start`, called from `MainActivity.onCreate`, `MainActivity.kt:240`); `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterRule.kt:98-99` (`FilterRule.parse`), `:31-41` (`Pattern.compiled`); `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/CosmeticFilter.kt:59` (`parse`); `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterLists.kt:42` (`countRules`)
  - Evidence: `rebuildIfNeeded` reads every list into a `String`, then runs `FilterEngine.parse(*texts)` and `CosmeticFilter.parse(*texts)`, two full `lineSequence()` passes over the same text. In the first pass, `FilterRule.parse` runs `ELEMENT_HIDING.containsMatchIn(line)` on every line, then for every non-host pattern rule calls `runCatching { toRegex(pattern, matchCase) }` only to check validity and discards the result; `Pattern.matches` later compiles the same regex again on first use (`compiled ?: toRegex(...)`). For non-`/regex/` patterns that validation cannot fail: `toRegex` escapes every non-letter-or-digit character with `\`, which Java's regex engine always accepts as a literal. `/regex/` rules are compiled twice in `parse` (`isRegexRule` is evaluated twice and `Regex(...)` built for the check). Shrimpl repeats the same two passes per download in `FilterList.countRules` (`FilterEngine.countRules` + `CosmeticFilter.parse`). The doc comment says "until it exists nothing is blocked".
  - Impact: EasyList plus EasyPrivacy hold tens of thousands of pattern rules; each web app process compiles one regex per rule at every cold start purely as a check, on its single `io` thread, while the first page is already loading. That is wasted CPU and battery on every launch of every ad-blocking web app, and it lengthens the start-up window in which no request is blocked.
  - Recommendation: (1) In `FilterRule.parse`, drop the `toRegex` validation for non-regex patterns, and for `/regex/` rules compile once and store the result in the `Pattern` (or keep the lazy compile and skip the check, catching `PatternSyntaxException` in `matches`). (2) Add a single-pass parser in `:core` that yields both the `FilterEngine` and the `CosmeticFilter` (and the rule count), and use it in `AdBlocker.rebuildIfNeeded` and `FilterList.countRules`. (3) Optional, larger: persist the parsed index (or have Shrimpl serve a pre-parsed form) so a cold start does not re-parse unchanged lists; that part changes the Shrimpl-to-app protocol and is `architecture-migration`. Add a `:core` benchmark-style test that parses a fixture list and asserts the regex count.
  - Scope Tag: `refactor` (steps 1-2); step 3 `architecture-migration`

- [SEVERITY: High] Home re-queries the package manager and re-rasterizes every icon on each build stage
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:194-198` (`LifecycleResumeEffect(Unit) { model.refresh(context) }` and `LaunchedEffect(records, buildState) { model.refresh(context) }`), `:683` (`remember(installed, px) { installed.icon.toBitmap(px, px).asImageBitmap() }`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:74-81` (`refresh`); `shrimpl/src/main/java/com/valghora/shrimpl/data/InstalledApps.kt:11,16-22` (`InstalledApp`, `find`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:104-110,160-175` (each stage assigns `_state.value`)
  - Evidence: `buildState` changes on every stage of every build (five stages per app, plus uninstall steps for Fix), and each change re-runs `refresh`. On first composition both effects fire, so `refresh` runs twice. Each `refresh` launches a new coroutine without cancelling the previous one and, for every record, calls `getPackageInfo` and `getApplicationIcon` (a binder call plus a fresh `Drawable`). `InstalledApp` is a data class holding that `Drawable`, so every refresh produces unequal values and a new map; `ItemIcon` keys its `remember` on `installed`, so every installed row then runs `Drawable.toBitmap` on the main thread during composition. `refresh` also re-reads the signing key (`container.keys.current()`) each time.
  - Impact: With N apps, one build costs about 5N package-manager calls and 5N main-thread icon rasterizations; Update all over N apps is O(N²). On a list of a few dozen apps this is visible jank on the Home list while the build sheet animates. Overlapping refresh coroutines can also finish out of order and publish a stale installed map.
  - Recommendation: Refresh only when the outcome can change: on resume, on `records` change, and when `buildState` becomes `Done`/`BatchDone`/`null` (key the effect on `buildState is BuildState.Running` or on a terminal-state counter, not the whole state). Keep one `refreshJob` and cancel it before launching another. Return the version code from `find` and load the icon only when the package's `lastUpdateTime` or version changed, reusing the previous `InstalledApp` otherwise, so equality holds and rows skip. Move `toBitmap` off composition (produce `ImageBitmap` in the ViewModel on `Dispatchers.Default`, or cache by package and version code).
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Per-request ad-block path re-parses the URL and allocates on WebView's network thread
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:69` (`lists()`), `:98-106` (`intercept`), `:57-62` (`blocksPopup`); `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:26-37` (`classify`), `:312-324` (`schemeOf`, `hostOf`, `matchesAny`); `core/src/main/kotlin/com/valghora/shrimpl/core/adblock/FilterEngine.kt:33-42` (`shouldBlock`); `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:1420-1425` (`watchServiceWorkers`)
  - Evidence: For every subresource, `intercept` calls `lists()`, which builds a new `List` via `FilterList.forSettings` (`forLevel(...) + listOfNotNull(...)`) just to test non-emptiness. It converts `request.url` (already a parsed `android.net.Uri`) to a `String`, then `classify` trims it, runs the `SCHEME` regex, and parses it again with `java.net.URI` to get the host; `matchesAny` allocates `".$it"` for every internal and sign-in domain. `FilterEngine.shouldBlock` then lowercases the URL, extracts the host a third time with `hostOf`, and lowercases `pageHost`. The service-worker client parses `WebApp.profile.startUrl` with `Uri.parse` on every service-worker request.
  - Impact: A page makes hundreds of requests; each pays two URL parses, several string copies and small lists on the thread WebView uses to fetch resources. Individually microseconds, collectively avoidable latency and GC churn on every page load of every ad-blocking web app.
  - Recommendation: Cache a `@Volatile val enabled: Boolean` (or the built-for list) when the engine is (re)built and test that in `intercept`/`blocksPopup`. Add `classifyHost(scheme, host)` to `DesktopSessionController` and pass `request.url.scheme`/`request.url.host` from the `Uri` WebView already parsed; precompute `".$domain"` suffixes once in `SessionConfig`. Add a `FilterEngine.shouldBlock(url, lowerUrl, host, pageHostLower, thirdParty)` overload so the caller's host is reused. Hoist the start-URL host to a field computed once in `watchServiceWorkers`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] `:core` model types are unstable to Compose, so list rows cannot skip
  - Location: `shrimpl/build.gradle.kts` (no `composeCompiler` block, no `stabilityConfigurationFiles`); `core/src/main/kotlin/com/valghora/shrimpl/core/records/WebAppRecord.kt`, `core/.../profile/Profile.kt`, `core/.../profile/ProfileForm.kt`, `core/.../records/WebAppDraft.kt`; consumers `shrimpl/.../ui/home/HomeScreen.kt:400-418` (`AppItem(record: WebAppRecord, installed: InstalledApp?, ...)`), `shrimpl/.../ui/form/ProfileFormFields.kt:88-100`
  - Evidence: `:core` is a plain Kotlin JVM module without the Compose compiler, so its classes are inferred unstable in `:shrimpl`. Under strong skipping, `AppItem`, `AppTile` and `ItemIcon` compare `record` and `installed` by identity; `InstalledApp` wraps a `Drawable` and is never equal across refreshes (see P2). `:core` cannot use `@Immutable` (AGENTS.md non-negotiable 4 forbids `androidx.*` imports there). `HomeScreen` also recomputes `shownInstalled`, `otherKey`, `outdated`, `toFix` (`HomeScreen.kt:167-174`) and `records.partition` (`:322`) on every recomposition of the screen, which happens for any of its 13 collected flows.
  - Impact: Any refresh or settings change recomposes every visible row and tile rather than only the ones whose data changed; the derived sets are rebuilt with `TestMode.tags` parsing per record in debug builds.
  - Recommendation: Add a Compose stability configuration file listing the immutable `:core` model classes (`com.valghora.shrimpl.core.records.*`, `com.valghora.shrimpl.core.profile.Profile`, `ProfileForm`, etc.) via `composeCompiler { stabilityConfigurationFiles.add(...) }` in `shrimpl/build.gradle.kts` (a Gradle change: follow `docs/BUILD_NOTES.md`). Make `InstalledApp` equality ignore the `Drawable` (key on package and version code) or keep the icon outside it. Wrap the Home derivations in `remember(records, installedApps, signingKey) { ... }` or move them into the ViewModel as a `combine`d `StateFlow<HomeUiState>`. Verify with a Compose compiler metrics report before and after.
  - Scope Tag: `refactor`

- [SEVERITY: Medium] Icon previews render a 432 px ARGB bitmap per row, uncached, on every re-entry
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/IconPreview.kt:37-52` (`rememberIconLayers`); `shrimpl/src/main/java/com/valghora/shrimpl/icons/IconRenderer.kt:67-78` (`foreground`, `IconLayout.LAYER_PX = 432`); callers `HomeScreen.kt:687` (`ItemIcon`, not-installed rows and tiles), `ui/icons/IconTiles.kt:125`
  - Evidence: `produceState` re-renders whenever the item enters composition, including each time a lazy-grid item scrolls back into view; there is no cache keyed by `(icon, background, foreground, updatedAt)`. Each render allocates a 432 x 432 ARGB_8888 bitmap (about 730 KB), decodes raster sources with `ImageDecoder`, and reads image files through `loadImage` on `Dispatchers.Default` (file I/O on the CPU pool). The preview is drawn at 48 to 56 dp times 1.5 (`AdaptiveIcon`, `requiredSize(size * 1.5f)`), about 250 px at xxxhdpi.
  - Impact: Scrolling a list of not-installed apps, or opening the icon picker, repeats decode and draw work and allocates large bitmaps, causing GC pressure and frames that wait on rendering.
  - Recommendation: Add a size parameter to `IconRenderer.foreground` and render previews at the displayed pixel size; add a small `LruCache<Key, ImageBitmap>` in the ViewModel or a process-wide holder keyed by icon, colors and `updatedAt`; read files with `Dispatchers.IO` before rendering on `Default`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Settings sections measure, write state, then recompose every item (composition-phase feedback loop)
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/SettingsItems.kt:79-92` (`WrapLine`, `mutableStateMapOf`), `:171-185` (`wrapLine?.widest` read in composition), `:215-221` (`onSizeChanged { ownTrailing = ...; wrapLine?.report(...) }`), `:116-140` (`SettingsSection` layout), `:145-150` (`groupShape`)
  - Evidence: Each item's trailing element reports its width from `onSizeChanged` into a snapshot map; every item in the section reads `widest` during composition to compute its text padding. The first frame of every section therefore lays out, writes state, and recomposes and re-lays out all items; any later trailing-width change (a `StatusButton` switching to its spinner, a value text changing) does the same. `SettingsSection`'s `placeWithLayer` block allocates a new `RoundedCornerShape` per item per layout pass via `groupShape`.
  - Impact: Settings, Create and Edit (which builds its whole form from `SettingsSection`s) pay an extra composition and layout pass per section on open and on each trailing-width change; with a form re-composed on every keystroke this multiplies. This is the pattern the `jetpack-compose-performance` skill calls "backwards writes" / reading in the wrong phase.
  - Recommendation: Read `widest` in the layout phase, not composition: apply the end padding through a `Modifier.layout { }` (or a custom `Layout` for the item row) that reads `wrapLine.widest` while measuring, so changes cause relayout only. Alternatively compute the widest trailing width inside `SettingsSection`'s own `Layout` with a `SubcomposeLayout`. Cache the four possible group shapes (`first`, `middle`, `last`, `single`) as constants.
  - Scope Tag: `refactor`

- [SEVERITY: Medium] Ctrl + wheel zoom writes SharedPreferences and resets `textZoom` on every scroll event
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:499-508` (`setOnGenericMotionListener`); `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:48-51,67-71` (`zoomIn`, `zoomOut`, `setZoom`); `template/src/main/java/com/valghora/shrimpl/webapp/SessionPrefs.kt:20` (`save`)
  - Evidence: Each `ACTION_SCROLL` with Ctrl and any non-zero `AXIS_VSCROLL` calls `zoomIn`/`zoomOut`, which always calls `zoomStore.save(textZoom)` (a `prefs.edit { }` apply) even when the value is clamped and unchanged, and the listener always assigns `webView.settings.textZoom`, which re-lays out the page.
  - Impact: Googlebook trackpads (the primary users, AGENTS.md) emit high-rate fractional scroll events, so one pinch-like gesture queues dozens of disk writes and page relayouts; `QueuedWork` can then stall the next `onPause`/`onStop` while the writes drain.
  - Recommendation: In `setZoom`, return early without saving when `snapZoom(value) == textZoom`; in the listener, assign `textZoom` only when it changed. Accumulate `AXIS_VSCROLL` and step once per whole notch (or per 1.0 of accumulated delta) so trackpads zoom at a controllable rate; persist on gesture end or `onStop`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] File and download bridges move bytes as Base64 inside JSON
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:352-377` (`read`: `Base64.encodeToString` per 512 KiB chunk into `JSONObject`), `:474-484` (JS `decode`/`encode`), `:432-435` (`post`: `message.toString()`); `template/src/main/java/com/valghora/shrimpl/webapp/PageDownloadBridge.kt:199-213` (JS `encode`, `CHUNK = 524288`); `template/src/main/java/com/valghora/shrimpl/webapp/DarkTheme.kt:59,193`
  - Evidence: Each chunk is Base64-encoded (+33 %), embedded in a `JSONObject`, serialized with `toString()` (a second full copy with escaping), posted, then `JSON.parse`d and decoded with `atob` plus a per-byte loop in JS. The reverse direction builds a binary string with `String.fromCharCode.apply` in 32 KiB slices, then `btoa`. Phase 2 already reported missing backpressure and caps on this path; this finding is about cost per byte.
  - Impact: Opening or saving a large file, or saving a page-generated download, roughly triples memory traffic and burns CPU on both sides for each MiB, which is noticeable on lower-end ARM and x86 Android devices.
  - Recommendation: Where `WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER` is supported, send chunks as `WebMessageCompat(byte[])` (and receive `ArrayBuffer` from the page), with each androidx.webkit call inside its own nested `isFeatureSupported` check per T1.3; keep the Base64 path as the fallback. This changes the bridges' JS protocol and adds a feature dependency, so update `docs/TEMPLATE_SPEC.md` T6.15/T6.17, raise `shrimpl.templateVersion`, and add or update emulator tests.
  - Scope Tag: `architecture-migration`

- [SEVERITY: Medium] On-device build re-reads the template several times and inflates/deflates every entry, per app in a batch
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/build/WebAppBuilder.kt:129-132` (`templateVersion`: own `ZipFile` and manifest decode), `:165` (call), `:223-257` (`rewrite`), `:260-271` (`iconReplacements`, `templatePackage`), `:90-94` (`iconFiles`: reads and parses `resources.arsc`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:145-206` (`runBatch` loop)
  - Evidence: For one build the template's binary manifest is read and decoded three times (`templateVersion`, `templatePackage`, and again for patching; `templatePackage` is called a second time in the error path), the template is opened twice, and `resources.arsc` is read fully for `iconFiles` and again for copying. `rewrite` copies every entry with `zip.getInputStream(entry).use { it.readBytes() }` and `ZipOutputStream`, which inflates and re-deflates every compressed entry (`classes*.dex`, assets including the vendored Dark Reader script) even though only the manifest, the profile and the icons change. In Update all and Fix all, all of this, which depends only on the unchanged template file, is repeated for each app.
  - Impact: Several hundred milliseconds of avoidable CPU per build on slower devices (not measured here: no template APK in this checkout), multiplied by the app count in batch updates, which also run under the UI's 500 ms per-stage pacing.
  - Recommendation: Read the template once into a small `TemplateInfo` (version code, package, icon file map, required-entry check), cached per template file and `lastModified` in `WebAppBuilder` or `TemplateProvider`, and pass it into `build`. Open the `ZipFile` once per build. For unchanged entries, copy raw compressed data instead of re-deflating; `java.util.zip` cannot do this, so it needs a raw-copy-capable zip writer (for example apksig's internal zip utilities or another pure-JVM library, which must stay native-free per R0). The caching part is `refactor`; the raw copy is a library change.
  - Scope Tag: `refactor` (caching); raw copy `architecture-migration`

- [SEVERITY: Medium] Site discovery runs every network and WebView step serially
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/discovery/SiteDiscovery.kt:61-146` (`discover`), `:188-199` (`scanScripts`); `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/SimpleIcons.kt:31-40` (`find`, up to `MAX_LOOKUPS = 4` sequential fetches); `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/IconChooser.kt:121-130` (mask-icon fetches in a loop)
  - Evidence: The page fetch, the manifest fetch, three hidden-WebView visits (12 s + 4 s + 4 s worst case), each script file (up to a 20 MB budget), each simple-icons slug lookup, and each icon candidate are awaited one after another. The manifest fetch and the dark-mode and WebView-mode visits do not depend on each other's results beyond the final URL; script and icon fetches are independent HTTP GETs.
  - Impact: Search latency is the sum of all round trips; on a slow network the user waits on the "Checking page" and "Finding icon" steps far longer than the slowest single request. `WebSettings.getDefaultUserAgent(context)` (`:64`) is also called on the caller's dispatcher, which is `viewModelScope` (Main) from `CreateViewModel.search`; its first call can initialize the WebView provider on the main thread.
  - Recommendation: Run the static manifest fetch concurrently with the rendered pass (`async` in the existing coroutine), fetch scripts with a bounded `Semaphore`-limited parallel map that still honors the byte budget, and issue the simple-icons slug lookups concurrently while keeping preference order (take the first success in list order). Move `getDefaultUserAgent` into the IO block. Keep each step's stage reporting.
  - Scope Tag: `refactor`

- [SEVERITY: Low] Smaller per-call allocations and regex compilation in repeated paths
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileForm.kt:149-157` (`color`: two `Regex(...)` built per call; called three times from `result()` and from `swatch` at `shrimpl/.../ui/form/ProfileFormFields.kt:392`); `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/IconChooser.kt:122,145-155` (`split(Regex("\\s+"))`, `Regex("(\\d+)x\\1")` inside loops); `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/Discovery.kt:262,285,288` (regex built per pattern per call); `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:743-753` (`greyedOut`: new `Paint` and `ColorMatrix` per draw); `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:399` (`isDark`: `"#%06X".format` then regex parse); `shrimpl/src/main/java/com/valghora/shrimpl/ui/form/ProfileFormFields.kt:99-100` (`draft.form.result()` and a new `Fields` per recomposition)
  - Evidence: As listed; each compiles or allocates on every call where the input is a constant pattern or the result could be cached.
  - Impact: Minor per-keystroke and per-frame GC churn; individually small.
  - Recommendation: Hoist the regexes to `companion object` constants (`WHITESPACE`, `SQUARE_SIZE`, precompiled `WEBVIEW_BLOCK_PATTERNS`); use `Modifier.drawWithCache` with a cached `Paint` in `greyedOut`; add `isDarkColor(rgb: Int)` to `:core` and call it directly; wrap `result()` in `remember(draft.form)`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Edit page uses the icon-loading lookup only to test "installed"
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditViewModel.kt:92-101` (`refresh`: `InstalledApps.find(context, record.packageName) != null`); `shrimpl/src/main/java/com/valghora/shrimpl/data/InstalledApps.kt:24-30` (`isInstalled`, documented "without loading its icon as [find] does")
  - Evidence: `refresh` runs on every resume of the Edit page and discards the `InstalledApp`, but `find` calls `getApplicationIcon`, which loads and decodes the icon drawable.
  - Impact: An unnecessary icon decode per resume of the Edit page.
  - Recommendation: Call `InstalledApps.isInstalled(context, record.packageName)`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Every web app foreground does five SharedPreferences writes and a provider query
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:307-315` (`onStart` -> `optionsSender.fetch(::applyAnswer)`), `:1544-1565` (`applyLiveSettings`: `prefs.userChoice = null` ... `prefs.appBannersChoice = null`); `template/src/main/java/com/valghora/shrimpl/webapp/SessionPrefs.kt:26-46` (each setter is its own `prefs.edit { }`); `template/src/main/java/com/valghora/shrimpl/webapp/AppOptionsSender.kt:74-96` (`queryIntentContentProviders` on each fetch)
  - Evidence: Every `onStart` triggers a fetch; every answer clears five keys with five separate `apply()` commits, whether or not any was set, then re-resolves the UA mode.
  - Impact: Five queued disk writes and a package-manager query each time the user switches back to a web app; `apply()` work is waited on in the next `onPause`/`onStop`.
  - Recommendation: Add `SessionPrefs.clearPanelChoices()` that removes all five keys in one `edit { }` and only when any is present; cache the resolved provider authority for the process and re-query only when a call fails.
  - Scope Tag: `safe-local-fix`

---

## 3. Meaningful deduplication

- [SEVERITY: Medium] The app status and action-menu rules are written five times on Home and again on Edit
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:432-447` (`pending`, `onTap`), `:496-502` (`rowAction`), `:538-543` (`appStatus`), `:627-634` (`AppTile` badge `when`), `:760-786` (`menuActions`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditScreen.kt:146-160` (`actions`, commented "as in the home menus")
  - Evidence: The precedence "signed with another key > not installed > update available" and the matching label, icon and tone are re-derived in each place, with different orderings (`appStatus` tests not-installed first; `rowAction` tests locked first; `pending` ignores not-installed). Edit builds the same Fix/Reinstall/Open/Rebuild/Uninstall-or-Remove menu independently. The consistency between row button and tile badge is held only by an `Invariant:` comment (`HomeScreen.kt:794-795`).
  - Impact: A change to the R2.2/R11.7 rules must be made in six places and kept consistent by hand; divergence would show users different actions for the same state on Home and Edit.
  - Recommendation: Add an `AppState` enum (`FIX`, `REINSTALL`, `UPDATE`, `NONE`) with `of(locked, installed, updateAvailable)`, carrying its status string, icon, tone and pending-action label, and a single `appActions(state, installed, callbacks)` builder used by Home's row, tile, menus and Edit's menu (Edit maps its `installed: Boolean?` unknown state explicitly). Cover it with a unit test over all state combinations.
  - Scope Tag: `refactor`

- [SEVERITY: Medium] Hex color parsing and contrast logic are spread over four places in `:core`
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt:281,293-310` (`HEX_COLOR`, `parseHex`, `isDarkColor`, `relativeLuminance`); `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileForm.kt:149-157` (`color`); `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileValidator.kt:15` (`HEX`); `core/src/main/kotlin/com/valghora/shrimpl/core/discovery/Discovery.kt:80-110` (`Colors.parse`); consumers `core/.../profile/ProfileDerived.kt:16` (`autoIconForeground` calls `DesktopSessionController.isDarkColor`), `template/.../MainActivity.kt:399`
  - Evidence: Three-digit expansion is implemented twice (`ProfileForm.color`, `Colors.parse`), the `#RRGGBB` check three times, and contrast math lives in the session controller although profile and icon code use it.
  - Impact: Inconsistent acceptance rules can drift between discovery, the form and the validator; profile code depends on the session controller for arithmetic.
  - Recommendation: Create `core/.../core/Colors.kt` (or rename discovery's `Colors` into a shared `HexColor` object) with `normalize`, `parseRgb(Int)`, `isValid`, `isDark(rgb: Int)` and `isDark(hex)`; make the four sites delegate to it.
  - Scope Tag: `refactor`

- [SEVERITY: Medium] `BuildController.start` duplicates `runBatch`
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:96-119` (`start`), `:145-206` (`runBatch`)
  - Evidence: Both resolve the installer, compute `kind`, define a local `running()` factory, branch on `simulated(request)`, call `container.factory.build`, and map `BuildOutcome` to `BuildState`. `runBatch` already special-cases `single` (`batchTotal == 1`) to end like a single build.
  - Impact: Fixes to outcome mapping (for example Phase 2's cancellation handling) must be made twice; the two paths already differ in small ways (single build ignores `onInstalled` ordering relative to state; batch uses `pendingBatch` for retry, single uses `lastRequest`).
  - Recommendation: Express `start(request, installer)` as a batch of one `BatchItem(request, uninstallFirst = false)` with an optional installer override, and drop `lastRequest` in favor of `pendingBatch` for retry. Keep the existing Robolectric tests for single builds green as the regression check.
  - Scope Tag: `refactor`

- [SEVERITY: Low] Two identical minimum-duration pacers
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/build/WebAppFactory.kt:141-166` (`StagePacer`, 500 ms); `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:124-136` (`StepPacer`, 500 ms)
  - Evidence: Same `shownAt` field, same `remaining()` formula, same `delay(remaining())` then show.
  - Impact: Two copies of one UX rule (R3.2, R3.4) to keep in step.
  - Recommendation: One `MinDurationPacer(minMs, clock)` in `ui/common` (or `:core` with an injected clock, which also makes it unit-testable on the JVM), used by both.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] `AppSettings` repeats one persisted-StateFlow pattern ten times
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/data/AppSettings.kt:41-178` (`_installMethod`, `_theme`, `_clickAction`, `_resolveOnTap`, `_badgeTheme`, `_hapticFeedback`, `_homeLayout`, `_keyBackedUp`, `_keyNoticeDismissed`, `_updateFrequency` and their setters)
  - Evidence: Each setting is a `MutableStateFlow(prefs.getX(KEY, default) ...)`, a public `asStateFlow()`, and a setter doing `prefs.edit { putX(KEY, value) }; _flow.value = value`; six enum settings repeat `runCatching { Enum.valueOf(it) }.getOrNull() ?: default`.
  - Impact: About 100 lines of boilerplate; adding a setting is copy-paste with room for key/flow mismatches.
  - Recommendation: Two private helpers, `enumSetting(key, default, legacy = ...)` and `booleanSetting(key, default)`, returning a small `PersistedSetting<T>(flow, set)`; keep the public API unchanged so callers and tests are untouched.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Six JS bridges repeat the same feature-checked install block; two scripts repeat the same Base64 helper
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:89-98`, `PageDownloadBridge.kt:69-78`, `ShareBridge.kt:32-41`, `NotificationBridge.kt:42-57`, `EmptySpaceMenuBridge.kt:43-53`, `PageColors.kt:30-40` (each: nested `WEB_MESSAGE_LISTENER` and `DOCUMENT_START_SCRIPT` checks, `addWebMessageListener`, `addDocumentStartJavaScript` with `WebApp.profile.allowedOriginRules`); JS `encode` in `FileAccessBridge.kt:480-484` and `PageDownloadBridge.kt:199-204`
  - Evidence: Identical blocks, including the identical `Invariant:` comment, differing only in bridge name, script and listener.
  - Impact: Six places to keep T1.3's nesting rule correct; a template-size cost (non-negotiable 5) for repeated code.
  - Recommendation: One `internal fun installBridge(webView, name, script, listener): Boolean` in the template holding the nested checks once (the lint `RequiresFeature` check still sees each call inside its own check), used by all six. Share one JS `encode` snippet as a Kotlin `const` concatenated into both scripts. Raise `shrimpl.templateVersion` with the change.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Repeated small wiring: rebuild request, provider loop, live-settings override, one-shot messages, build sheet
  - Location: `BuildRequest(record.profile, record.iconOptions, newImages = emptyMap(), existing = record)` in `shrimpl/.../ui/home/HomeViewModel.kt:133`, `shrimpl/.../ui/edit/EditViewModel.kt:168,174`; provider discovery and error handling in `template/.../AppOptionsSender.kt:45-63` and `:74-96`; `WebApp.takeLiveSettings(LiveSettings.of(WebApp.profile).copy(...))` six times in `template/.../MainActivity.kt:235-237,1455,1471,1483`; `controller.resolveUa(WebApp.profile.userAgentMode, isLargeOrPc, prefs.userChoice, prefs.learnedDesktop, WebApp.profile.userAgentOverride)` at `MainActivity.kt:248-254` and `:1556-1562`; five `unsent*` fields reset field by field at `MainActivity.kt:1432-1436,1518-1536`; message `StateFlow` + `messageShown()` + `LaunchedEffect(message)` in `HomeScreen.kt:199-204`, `EditScreen.kt:90-95`, `SettingsScreen.kt:96-101`; `buildState?.let { BuildSheet(...) }` in `HomeScreen.kt:386-395`, `EditScreen.kt:221-230`, `CreateScreen.kt:163-175`
  - Evidence: As cited: the same expressions or blocks, a few lines each, recur in two to six places.
  - Impact: Low individually; together they are where the next inconsistency will appear.
  - Recommendation: `BuildRequest.rebuildOf(record)`; `AppOptionsSender.firstProvider { authority -> ... }`; `MainActivity.overrideLive { it.copy(...) }` and `resolveMode()`; a `data class UnsentOptions` replaced wholesale; a `BuildSheetFor(controller, onOpen, onDone)` composable. Leave the three-line message effect as is unless a fourth copy appears.
  - Scope Tag: `safe-local-fix`

---

## 4. Refactoring and simplification

- [SEVERITY: Medium] Template `MainActivity` is a 1,681-line god class
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt` (97 functions; about 45 mutable fields from `:135` to `:1436`)
  - Evidence: One class owns header and system-bar colors and their animation (`:393-477`), WebView settings and UA metadata (`:545-600`), URL routing and store-redirect fallback (`:612-683`), popups (`:716-830`), web permissions and rationale dialogs (`:857-1062`), file chooser and camera capture (`:1063-1137`), downloads (`:1152-1185`), context menus (`:1187-1260`), keyboard shortcuts (`:1261-1414`), fullscreen (`:1315-1350`), the App options panel and live-settings sync (`:1439-1565`), and wake/sleep and cookies (`:1615-1645`).
  - Impact: High change-coupling: unrelated features share fields (`pageHost`, `resolvedMode`, `webViewAlive`) and lifecycle hooks; it is hard to unit test (emulator-only per `docs/TESTING.md`) and to review against T-requirements.
  - Recommendation: Extract plain classes that take the activity or narrow callbacks, mirroring the bridges already split out: `HeaderColors` (bars, animation, task description), `WebPermissions` (media, geolocation, notification, rationale), `FileChooser` (chooser, camera files), `AppOptionsController` (panel, unsent changes, live settings, shortcut), `KeyboardShortcuts`. Move pure decisions (for example permission planning, shortcut metadata) into `:core` where they can get JVM tests. Do it one extraction per commit, raise `shrimpl.templateVersion` once for the branch (R11.4, R11.8), and keep the emulator tests as the regression gate.
  - Scope Tag: `refactor`

- [SEVERITY: Medium] `DesktopSessionController` mixes six concerns and is a dependency of profile code
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/DesktopSessionController.kt` (348 lines: `classify` `:26`, zoom `:41-71`, key resolution `:79-110`, context menu `:112`, app options and link menu `:130-155`, build tracking `:157`, wake logic `:176-195`, UA resolution `:197-250`, shortcut validation `:252`, colors `:293-310`)
  - Evidence: URL classification, text zoom persistence, keyboard mapping, power/wake decisions, UA resolution and color math share one class and one constructor that needs `prefs`, `config`, `fontScalePercent` and `optionStore`. `ProfileDerived.autoIconForeground` (a profile concern) reaches into its companion for `isDarkColor`.
  - Impact: Every template feature depends on the whole object, and tests of one concern must construct all its collaborators.
  - Recommendation: Split into `UrlRouter` (classify, store redirect, intent fallback), `TextZoom`, `KeyMap`, `WakePolicy`, `UaResolver`, and move color helpers out (see D2). Keep `DesktopSessionController` as a thin facade during migration so the template changes in small steps.
  - Scope Tag: `refactor`

- [SEVERITY: Low] Oversized composables: `HomeScreen`, `AppItem`, `ProfileFormFields`
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeScreen.kt:141-397` (`HomeScreen`, about 255 lines; the file is 813), `:399-528` (`AppItem`, 17 parameters); `shrimpl/src/main/java/com/valghora/shrimpl/ui/form/ProfileFormFields.kt:205-390` (`Fields`, a class with `@Composable` member functions, recreated every recomposition)
  - Evidence: `HomeScreen` collects 13 flows, derives state, owns two dialogs, the FAB column, the grid and the build sheet. `AppItem` builds menus, gestures, status and the row layout. `Fields` members are called directly, so they cannot be skipped and every field recomposes on every keystroke.
  - Impact: Large recomposition scopes and long functions that are hard to review against R2.x.
  - Recommendation: For Home, a `HomeUiState` from the ViewModel (see P4) and split out `HomeFabColumn`, `HomeGrid`, `HomeDialogs`. For `AppItem`, pass the `AppState` from D1 and a single `AppItemActions` holder instead of seven lambdas. For the form, turn `Fields` members into top-level composables taking only the fields they show (for example `IdentitySection(name, startUrl, domains, errors, onChange)`), so sections skip when their inputs are unchanged.
  - Scope Tag: `refactor`

- [SEVERITY: Low] Leaky layer placement: a business rule in a UI file, UI pacing in the build factory, test playback in production controllers
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:179-180` (`signedWithOtherKey`, imported by `ui/edit/EditViewModel.kt:15`); `shrimpl/src/main/java/com/valghora/shrimpl/build/WebAppFactory.kt:151-154` (`StagePacer.nextBlocking`: `Thread.sleep` on the builder's IO thread); `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:208-243` (`simulated`, `simulate`)
  - Evidence: The R11.7 rule lives in a Home UI file and Edit depends on it; a UI display rule (R3.4) blocks a `Dispatchers.IO` thread for up to 500 ms twice per build; R13 test playback is interleaved with real build orchestration.
  - Impact: Cross-feature coupling; IO-pool threads held for UI timing; build orchestration harder to read. R13 playback is a spec requirement, so its existence is not the problem, only its placement.
  - Recommendation: Move `signedWithOtherKey` next to `WebAppRecord` (a `:core` extension) or into a `data/` helper. Apply minimum display time in the presentation layer (a `Flow` operator on `BuildController.state`) and let `WebAppFactory` report stages immediately. Move `simulate` into a `SimulatedFactory` that `BuildController` selects when `simulated(request)` is non-null.
  - Scope Tag: `refactor`

- [SEVERITY: Low] `EditViewModel.dirty` is a non-observable getter read during composition
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditViewModel.kt:59` (`val dirty: Boolean get() = ... _draft.value != draftOf(it)`); read at `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditScreen.kt:125` inside the top bar's `actions` lambda
  - Evidence: It reads `StateFlow.value`, which Compose does not track, and builds a full `ProfileForm` from the record each time. It shows correctly today only because the top bar happens to recompose when `draft` changes (`EditChangesTest` covers the visible behavior).
  - Impact: A future change that lets the top bar skip (for example the stability work in P4) could leave the Save button stale; the comparison allocates on every recomposition.
  - Recommendation: Expose `val dirty: StateFlow<Boolean> = combine(_record, _draft) { r, d -> r != null && d != draftOf(r) }.stateIn(...)`, cache `draftOf(record)` when `_record` changes, and collect it in `EditScreen`.
  - Scope Tag: `safe-local-fix`

---

## 5. Boundary discipline: what to do first

Safe, self-contained cleanups (`safe-local-fix`), each confined to one or two files with existing tests as the check: P2, P3, P5, P7, P11, P12, P13, D4, D5, D6, D7, R5.

Local refactors (`refactor`) that change internal structure but not behavior, libraries or protocols: P1 steps 1-2, P4 (adds a Compose stability config file: a build change), P6, P9 caching, P10, D1, D2, D3, R1, R2, R3, R4.

Broader structural or library changes (`architecture-migration`) that alter a protocol between Shrimpl and its web apps, a bridge's JS contract, or add a dependency: P1 step 3 (persisted or Shrimpl-served pre-parsed filter index), P8 (binary `ArrayBuffer` messaging for the file and download bridges), P9 raw zip copy (a raw-capable, pure-JVM zip writer).

Any change to the template (P1, P3, P7, P8, P13, D6, R1, R2's template side) raises `shrimpl.templateVersion` and `shrimpl.appVersion` once per branch (AGENTS.md non-negotiables 5 and 6) and needs an emulator test per `docs/TESTING.md`.
