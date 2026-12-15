# Phase 2 Audit: Code Logic, Concurrency, Lifecycle Safety, Android Security

- Repository: `valghora/shrimpl`, checkout `/home/user/shrimpl`, branch `claude/determined-brown-74xul1` at `ade3e35` (same tree as `origin/develop`).
- Date: 2026-12-15. Mode: read-only. No repository file was created, modified or deleted (`git status --short` is empty).
- Builds on the Phase 1 report, `/tmp/audit/01-ci-build.md` (module map, flavors, entry points).
- Method: manual reading of the security- and lifecycle-relevant code, pattern searches across `core/src/main`, `template/src/main`, `template/src/debug`, `shrimpl/src/main`, `shrimpl/src/standard` and `shrimpl/src/play`, and inspection of the merged manifest the Phase 1 build produced. Nothing was run on a device or emulator, so no runtime claim here was observed. Each finding says whether it was reasoned from code or confirmed.

## 0. Baseline and verification cross-reference

- `/tmp/audit/baseline/gradle-checks.log` and `/tmp/audit/baseline/verify.log` do not exist (as in Phase 1). The cross-reference below uses the Phase 1 audit-run log, `/tmp/audit/verify.log`, and the Lint and test reports it produced under `*/build/`.
- Tests: 0 failures, 0 errors. The only skip is `com.valghora.shrimpl.core.build.SampleWebApps.buildSamples`, a deliberate `assumeTrue` on `SHRIMPL_SAMPLES_OUT`. No test failure points to any finding below. Each finding names a test gap where one exists.
- Lint warnings relevant to this phase:

| Lint warning | Location | Assessment |
|---|---|---|
| `ExportedContentProvider` | `shrimpl/src/main/AndroidManifest.xml:53` (`androidx.startup.InitializationProvider`) | False positive. The merged manifest (`shrimpl/build/intermediates/merged_manifest/standardDebugUnitTest/.../AndroidManifest.xml:88-90`) shows `android:exported="false"`. |
| `ExportedContentProvider` | `shrimpl/src/main/AndroidManifest.xml:64` (`.data.AppOptionsProvider`) | Exported by design. Every entry point checks the caller's UID and signer (`AppOptionsProvider.callerRecord`, lines 97-107). No finding against the provider itself; see finding 1 for the client side. |
| `ExportedContentProvider` | `shrimpl/src/standard/AndroidManifest.xml:17` (`com.hamondev.shevery.api.SheveryProvider`) | Third-party library component. Its code was not inspected (binary dependency, see section 6). |
| `SetJavaScriptEnabled` | `shrimpl/src/main/java/com/valghora/shrimpl/discovery/RenderedPass.kt:142` | Needed for discovery. File and content access are off (lines 144-145). See finding 14 for the hidden WebView's other risks. |
| `RequiresFeature` (5) | `template/.../FileAccessBridge.kt:196,211,434,438`, `ShareBridge.kt:60` | `JavaScriptReplyProxy.postMessage` outside a feature check. Safe at run time, since a reply proxy exists only once a listener was registered behind `WEB_MESSAGE_LISTENER`, but it breaks AGENTS.md rule 7 as written (Phase 1, finding 9). Not repeated below. |

---

## 1. Findings

### High

- [SEVERITY: High] Web apps accept live settings and ad-blocking lists from any app that declares Shrimpl's provider action
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/AppOptionsSender.kt:74-96` (`AppOptionsSender.fetch`), `:45-63` (`send`); `template/src/main/java/com/valghora/shrimpl/webapp/AdBlocker.kt:81-90` (`update`), `:189-203` (`copy`), `:205-206` (`ownVersion`); `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:1539-1542` (`applyAnswer`), `:314` (`optionsSender.fetch(::applyAnswer)`); `template/src/main/AndroidManifest.xml:30-34` (`<queries>` for `com.valghora.shrimpl.action.APP_OPTIONS`)
  - Evidence:
    - `fetch` calls `queryIntentContentProviders(Intent(AppOptionsSync.ACTION))` and takes the first authority whose `call(METHOD_SETTINGS)` returns a complete bundle. Nothing checks the provider's package name or signing certificate.
    - `applyAnswer` then applies those settings (`WebApp.takeLiveSettings`: user-agent mode, link menu, keep-alive, pause on power save, ad blocking level, dark mode, hide app banners) and calls `AdBlocker.update(this, answer.authority, answer.listVersions)`.
    - `AdBlocker.copy` opens `content://<that authority>/lists/<id>`, stores the stream as the app's filter list, and records the offered version. Because `ownVersion` only ever compares `offered > ownVersion`, a version of `Long.MAX_VALUE` means Shrimpl's genuine lists are never taken again.
    - Any installed app can declare `<provider android:exported="true">` with an intent filter for that action. The template's `<queries>` element makes such providers visible to every web app.
    - Shrimpl's own side is sound: `AppOptionsProvider.callerRecord` (`shrimpl/.../data/AppOptionsProvider.kt:97-107`) verifies the caller's UID and signer. The client side has no matching check.
  - Impact: A malicious app installed on the device can, for every Shrimpl-built web app:
    - turn ad blocking off or change it, change the user agent, and force keep-alive (battery drain);
    - supply network rules that block arbitrary requests on the WebView network thread. These include `/regex/` rules compiled from the list (`core/.../adblock/FilterRule.kt:97-98`), which adds a regex-backtracking denial-of-service risk (not verified);
    - supply cosmetic `##` hide rules and `#$#` style rules that are injected into every page of the app's own domains (`AdBlocker.hidingScript`). `CosmeticFilter.parseStyle` blocks `url(`, `@`, `\` and `attr(` (`core/.../adblock/CosmeticFilter.kt:166-169`), so data cannot be exfiltrated through CSS. It still allows `content:"..."` with `::before` selectors and arbitrary positioning. That lets the attacker hide security warnings and overlay phishing text inside a trusted web app.
    - The poisoned lists persist in the web app's `noBackupFilesDir` after the attacker app is uninstalled.
    - The `send` direction also discloses every App options change to all such providers.
  - Recommendation: Only talk to genuine Shrimpl builds. At build time, Shrimpl already knows its own package name and signer (`InstalledApps.signerFingerprint`). Embed the allowed builder package names and SHA-256 signer digests in `profile.json` (or a sibling asset). In `fetch` and `send`, filter `queryIntentContentProviders` results to `providerInfo.packageName` in that set, and check `PackageManager.hasSigningCertificate(pkg, digest, CERT_INPUT_SHA256)` before `call` or `openInputStream`. Also cap the accepted list version (for example, reject versions later than now plus one day) and the copied size. Add an instrumented test with a rogue provider.
  - Scope Tag: `refactor`

### Medium

- [SEVERITY: Medium] `AppOptionsProvider` can run before `ShrimplApp.onCreate` and read an uninitialized `container`
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ShrimplApp.kt:93-101` (`lateinit var container`, assigned in `onCreate`), `:105` (`Context.container`); `shrimpl/src/main/java/com/valghora/shrimpl/data/AppOptionsProvider.kt:33-37,40-42,63-68,75-78`
  - Evidence: Android publishes an app's content providers before it calls `Application.onCreate`, so a binder call to `call` or `openFile` can arrive on a binder thread while the main thread is still inside `onCreate`. Every web app calls this provider at launch (`MainActivity.kt:314`), which cold-starts Shrimpl when it isn't running. The provider immediately reads `context.container`, which is the `lateinit` field and throws `UninitializedPropertyAccessException` until line 98 has run. Its `onCreate()` (line 31) does no initialization. This was reasoned from the platform's startup order and not reproduced.
  - Impact: Shrimpl can crash at cold start, or the caller gets an exception back, whenever a web app launches while Shrimpl isn't running. That is the common case for R11.10 live settings.
  - Recommendation: Make the container safe to initialize from any thread and in either order. For example, give `ShrimplApp` a `val container by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { AppContainer(this) }` and have `onCreate` call the scheduling functions on it. Add a Robolectric test that calls the provider before `Application.onCreate`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Shevery install pipe: an uncaught `IOException` on a raw `Thread`, and a timeout that never fires
  - Location: `shrimpl/src/standard/java/com/valghora/shrimpl/install/SheveryInstaller.kt:63-75` (`install`, the writer `Thread`); `shrimpl/src/standard/java/com/valghora/shrimpl/install/PmShell.kt:11-20` (`PmShell.run`)
  - Evidence:
    - `install` copies the APK into a pipe on `Thread { ... copyTo(out) }` with no try/catch. When the remote end stops reading (pm fails early, Shevery's process dies, or `service.install` throws `RemoteException` and the `finally` block closes `read`), the write fails with `IOException` (EPIPE). That kills the thread with an uncaught exception, which by default crashes Shrimpl.
    - In `PmShell.run`, which `ShellService` executes in Shevery's process, `input.copyTo(process.outputStream)` throws if `pm` exits before draining stdin.
    - `process.inputStream.bufferedReader().readText()` (line 14) blocks until `pm` closes its output, before `waitFor(TIMEOUT_MINUTES)` (line 15) is reached. A hung `pm` therefore never times out, and the client's `withContext(Dispatchers.IO) { block(service) }` waits forever.
    - `RootInstaller.su` uses the same `PmShell.run`.
  - Impact: A failed Shevery install can crash Shrimpl instead of showing the error that R6.2 calls for. A hung `pm` leaves the build sheet stuck on Installing.
  - Recommendation: Wrap the writer body in `try { ... } catch (_: IOException) {}` (the result already comes from `service.install`). Use `Executors` or a coroutine `async(Dispatchers.IO)` rather than a raw `Thread`. In `PmShell.run`, read the output on a separate thread, or call `waitFor` with a timeout before `readText`, and catch `IOException` from the stdin copy so it becomes a `pm` failure result.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Exceptions that escape coroutines and crash the app
  - Location:
    - `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:79` (`container.keys.current()` throws `SigningKeyException`) and `:149-159` (`uninstall`)
    - `shrimpl/src/standard/java/com/valghora/shrimpl/update/Updates.kt:40,74-97` (`scope`, `install`)
    - `shrimpl/src/main/java/com/valghora/shrimpl/install/SessionInstaller.kt:36-48` (`createSession`, `openWrite`), `:77-80` (`uninstall`)
    - `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/CustomIconSheet.kt:198-203` (`packIcon`)
    - `shrimpl/src/main/java/com/valghora/shrimpl/data/SigningKeyStore.kt:69-73,103-107` (`password`, `decrypt`)
  - Evidence:
    - `HomeViewModel.refresh` calls `SigningKeyStore.current()`, which throws `SigningKeyException` (a checked `Exception`, `core/.../build/SigningKeys.kt:28`) when the PKCS12 file or its Keystore-wrapped password can't be read. `SettingsViewModel.loadFingerprint` (lines 234-245) catches it; `HomeViewModel` does not.
    - `SigningKeyStore.decrypt` reads `data[0]` without a length check, so an empty password file throws `ArrayIndexOutOfBoundsException`, which `password()` doesn't catch (it catches only `GeneralSecurityException`).
    - `Updates.scope` is `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)` with no `CoroutineExceptionHandler`. `installers.preferred().install(...)` can throw from `SessionInstaller.install` (`IOException` or `SecurityException` from `createSession`, `openWrite` or `commit`).
    - In a build, `WebAppFactory.build` catches `IOException` (`WebAppFactory.kt:124`), but `Updates.install` and `HomeViewModel.uninstall` catch nothing. `PackageInstaller.uninstall` can throw `IllegalArgumentException` or `SecurityException`.
    - `packIcon` calls `IconImages.squarePng(Bitmap)` outside any try, so an `IconException` escapes into `rememberCoroutineScope().launch` (lines 105-116).
  - Impact: An unhandled exception in `viewModelScope`, the `Updates` scope or a composition scope crashes the process. The Home case runs on every refresh, so a damaged or lost signing key (Keystore reset, partial write) makes Shrimpl crash on every launch with no way to reach Settings and restore the key (R5.2).
  - Recommendation: Catch `SigningKeyException` in `HomeViewModel.refresh` and show the key notice, as Settings does. Validate the length in `decrypt` and map any `RuntimeException` to `SigningKeyException`. In `Updates.install`, `HomeViewModel.uninstall` and `SessionInstaller.install` and `uninstall`, catch `IOException`, `SecurityException` and `IllegalArgumentException` (not `CancellationException`) and map them to `InstallResult.Failure`. Wrap `packIcon` like `readSquare`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] A malformed redirect during site discovery crashes Shrimpl
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/discovery/Network.kt:46` (`URI(current).resolve(location.trim())`); `shrimpl/src/main/java/com/valghora/shrimpl/discovery/SiteDiscovery.kt:69-75` (catches only `IOException`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/create/CreateViewModel.kt:98-114` (catches only `SearchFailure` and `DiscoveryException`)
  - Evidence: `URI.resolve(String)` throws `IllegalArgumentException` for a `Location` header with characters that are illegal in a URI (an unencoded space, `|`, `^`). `URI(current)` throws the checked `URISyntaxException`. Neither is an `IOException`. `Network.bodyOrNull` catches `IllegalArgumentException`, but the main-page fetch in `discover` goes through `get`, so the exception passes through `discover` into `viewModelScope.launch`, where nothing catches it.
  - Impact: Any website the user types into Create can crash Shrimpl with one bad redirect header. This was reasoned from code, not reproduced.
  - Recommendation: In `Network.get`, wrap the redirect resolution and rethrow `IllegalArgumentException` and `URISyntaxException` as `IOException("Invalid redirect")`. Add a unit test with a `Location: /a b` response.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] System-installer sessions and waiters leak on exceptions and cancellation; a cancelled build can still install without a record
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/install/SessionInstaller.kt:32-51` (`install`), `:95-108` (`InstallStatusReceiver.onReceive`), `:120` (`pending`); `shrimpl/src/main/java/com/valghora/shrimpl/build/WebAppFactory.kt:105-117`; `shrimpl/src/main/java/com/valghora/shrimpl/ui/common/BuildController.kt:269-278` (`cancel`)
  - Evidence:
    - `InstallStatusReceiver.register()` adds a `CompletableDeferred` to the static `pending` map before the session is created. If `createSession`, `openWrite` or `commit` throws, or the awaiting coroutine is cancelled during `result.second.await()`, the entry is never removed and the session is never abandoned.
    - `BuildController.cancel()` abandons the session only when `session.confirmation.value != null`. Cancelling during INSTALLING, after `commit` but before `STATUS_PENDING_USER_ACTION` arrives, cancels the job, but the later broadcast still finds `pending.containsKey(id)` true and launches the system confirmation (lines 102-105). If the user confirms, the app installs, but `WebAppFactory` never reaches `store.save` (line 111).
    - The builds run in `viewModelScope` (`HomeViewModel.kt:61`, `CreateViewModel.kt:68`, `EditViewModel.kt:50`), so clearing the ViewModel during INSTALLING has the same effect.
  - Impact: The installed web app ends up with no record (R11.3), and stale sessions and waiters pile up in memory until the process ends. The next build of that app reuses the same build number.
  - Recommendation: In `SessionInstaller.install`, use `try { ... } catch (e: Throwable) { installer.abandonSession(id); InstallStatusReceiver.finish(id, Failure/Cancelled); throw }`, together with `invokeOnCancellation` on the await (`suspendCancellableCoroutine`, or `try { await() } finally { if cancelled, abandon and remove }`). In `BuildController.cancel`, abandon the in-flight session whenever the stage is INSTALLING.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] `WebAppStore` updates its record list with an unsynchronized read-modify-write from several threads
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppStore.kt:43-53` (`save`), `:56-59` (`delete`)
  - Evidence: `_records.value = (_records.value.filter { ... } + record)...` and `_records.value = _records.value.filter { ... }` read the value, then write it, without `update {}` or a lock. Callers run at the same time on different threads:
    - `Dispatchers.IO` workers (`WebAppFactory.build`, `HomeViewModel.remove`, `WebAppRecovery`);
    - the binder thread in `AppOptionsProvider.saveOptions` (`runBlocking { store.save(...) }`, line 88).
    - Two saves of the same `appId` also run two `AtomicFile` writers on one file at once, which `AtomicFile` doesn't support.
  - Impact: A web app's App options save that coincides with a build or delete can silently undo the other change in memory (the list on screen) and, for the same app, on disk. That loses a record or reverts settings (R11.9).
  - Recommendation: Use `_records.update { list -> ... }` for both mutations, and serialize the disk writes per store (a `Mutex`, or a single-thread dispatcher via `Dispatchers.IO.limitedParallelism(1)`).
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Medium] Record recovery trusts any package with the web-app prefix and decodes its images unbounded
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppRecovery.kt:28-31` (`runOnce`), `:33-61` (`recoverAll`), `:74-90` (`drawnIcon`); `core/src/main/kotlin/com/valghora/shrimpl/core/records/EmbeddedRecord.kt:55-56` (`read`: `readBytes()` of a zip entry with no size cap)
  - Evidence:
    - On the first start with no records, every launcher package whose name starts with `com.valghora.shrimpl.app.` is imported. The record takes that package's own signer fingerprint (`installed(info)`), so any app using that package name, from any signer, becomes a Shrimpl record. That record also passes `AppOptionsProvider.callerRecord`.
    - The import decodes the APK's icon layers with `BitmapFactory.decodeByteArray` at full size, and reads zip entries fully into memory.
    - Only `IOException` and `RecoveryException` are caught (lines 55-59). `OutOfMemoryError`, or the `IllegalArgumentException` from `WebAppStore.save`'s name checks, escapes `viewModelScope` (`HomeViewModel.kt:70`). Because `settings.recoveryDone = true` runs only after `recoverAll` returns, the next launch tries again.
  - Impact: A sideloaded app with that package prefix and a decompression-bomb icon puts a freshly installed Shrimpl into a crash loop at Home. A spoofed record can also appear in the user's list and later be rebuilt with Shrimpl's key using the attacker's profile, which the user sees in the list.
  - Recommendation: Set `recoveryDone` before the work, or catch `RuntimeException` and `OutOfMemoryError` per package. Decode with `BitmapFactory.Options.inSampleSize` after an `inJustDecodeBounds` pass (cap at, say, 432 px), and cap zip entry sizes in `EmbeddedRecord.read`. Mark recovered apps as unverified in the UI until the user confirms them, or require the signer to equal Shrimpl's current key once one exists.
  - Scope Tag: `safe-local-fix`

### Low

- [SEVERITY: Low] Any app can start a self-update through Shrimpl's exported launcher activity
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/MainActivity.kt:76-86` (`handleUpdateIntent`, `ACTION_INSTALL_UPDATE`); `shrimpl/src/main/AndroidManifest.xml:36-45` (`MainActivity`, `exported="true"`)
  - Evidence: An explicit intent with `action = com.valghora.shrimpl.action.INSTALL_UPDATE` from any app calls `updates.install(release)` for the release already found. With Shevery or root as the install method, it installs without any prompt.
  - Impact: Limited, because the release is fetched from GitHub, its checksum is verified (`Updates.download`), and Android enforces the same signing key. But another app can force an update the user chose not to take (they had dismissed it, R14.4).
  - Recommendation: Route the notification's actions through a non-exported trampoline activity, or add an unguessable per-notification token extra and check it in `handleUpdateIntent`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] A page can crash its web app with a crafted `intent:` link or download
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/MainActivity.kt:646-675` (`openSpecialScheme`), `:677-683` (`startSafely`), `:1166-1177` (`enqueueDownload`)
  - Evidence: `startActivity` catches only `ActivityNotFoundException`. An intent the page builds (for example `intent:tel:1#Intent;action=android.intent.action.CALL;end`) can resolve to a permission-protected activity and throw `SecurityException`. `DownloadManager.enqueue` and `setDestinationInExternalPublicDir` can throw `IllegalStateException` or `SecurityException`, and nothing catches them. Intent sanitization itself is good: the component, selector and URI-grant flags are cleared, and `docs/DEVIATIONS.md` records the decision.
  - Impact: A page on the app's own domain, or anything that can navigate its main frame, can crash the web app (denial of service only).
  - Recommendation: Catch `SecurityException` (and `RuntimeException` around `enqueue`) and show the existing "no app" or "save failed" toast.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Discovery's hidden WebView has no timeout on script evaluation and keeps cookies and storage between searches
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/discovery/RenderedPass.kt:68-138` (`visit`), `:168-174` (`evaluate`), `:140-158` (`configure`)
  - Evidence: `withTimeoutOrNull(timeoutMs)` covers only the load and settle phase. `evaluate(webView, collector)` (line 122) suspends until `evaluateJavascript`'s callback runs, with no timeout, so a page that keeps its renderer busy (a busy loop after load) blocks discovery indefinitely, and the hidden WebView is never destroyed. `domStorageEnabled = true`, and the process-wide `CookieManager` keep each searched site's cookies and storage in Shrimpl's WebView profile. `Network` (R9.4) is documented as "no cookies".
  - Impact: A search can hang until the user cancels it. Sites the user searched can track them across later searches.
  - Recommendation: Wrap `evaluate` in `withTimeoutOrNull`. After each visit, clear storage (`WebStorage.getInstance().deleteAllData()`, `CookieManager.removeAllCookies`). Or turn off `domStorageEnabled` and third-party cookies for the hidden view.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] File System Access bridge: no backpressure on reads, no cap on staged writes
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/FileAccessBridge.kt:352-377` (`read`), `:379-386` (`append`), `:432-435` (`post`)
  - Evidence: `read` turns the whole file into Base64 chunks of 512 KiB and queues each on the main `Handler` (`main.post { reply.postMessage(text) }`) as fast as the IO thread can read. The queue is not bounded. `append` grows `cacheDir/<writes>/<id>` with no limit. Both run only for files the user picked, on the app's own origins (`classify == INTERNAL`).
  - Impact: Reading a multi-GB file can exhaust memory (Base64 strings pile up on the main queue). A page can fill the cache partition through one write stream.
  - Recommendation: Throttle reads so each chunk waits for the previous `postMessage` to complete on the main thread (a `Semaphore(2)`, or let the page pull chunks). Cap staged write size and fail with `QuotaExceededError`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Privileged JS bridges are granted to every subdomain of every internal domain, and the dark-mode fetch bypasses CORS
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/profile/ProfileDerived.kt:19-20` (`allowedOriginRules` = `https://$it` and `https://*.$it`); `template/src/main/java/com/valghora/shrimpl/webapp/DarkTheme.kt:48-63` (`listener`), `:114-146` (`fetch`)
  - Evidence: Every bridge (file access, downloads, share, notifications, page colors, the dark-mode fetch) is registered for `https://*.<domain>`. The listeners re-check `controller.classify(sourceOrigin) == UrlClass.INTERNAL`, which uses the same domain list. `DarkTheme.fetch` fetches any `http`/`https` URL a page names, without cookies, and returns CSS or image bodies up to `MAX_BYTES`. That is a deliberate CORS bypass for Dark Reader.
  - Impact: For profiles whose internal domains host user content on subdomains (for example `*.github.io`, `sites.google.com` under `google.com`), any such subdomain page gets file-system, download and notification bridges, and can read cross-origin CSS and images, including from intranet hosts with valid certificates.
  - Recommendation: Grant the wildcard only to subdomains that discovery observed (store them explicitly), or limit the high-risk bridges (file access, downloads) to the start URL's exact host plus listed hosts. In `fetch`, refuse private and loopback IP literals and hosts outside the page's own registrable domain unless they were referenced by a stylesheet of that page.
  - Scope Tag: `refactor`

- [SEVERITY: Low] `WebApp.profile` is shared across threads without visibility guarantees
  - Location: `template/src/main/java/com/valghora/shrimpl/webapp/WebApp.kt:29-38` (`lateinit var profile`, `takeLiveSettings`); readers include `AdBlocker.lists()` (`AdBlocker.kt:69`) and `AdBlocker.intercept` on WebView's network thread
  - Evidence: The main thread replaces `profile` (`takeLiveSettings`, `MainActivity.applyLiveSettings`). The WebView network thread and the `AdBlocker`/`AppOptionsSender` executors read it. The field is neither `@Volatile` nor guarded.
  - Impact: Readers may see a stale profile for an unbounded time: ad blocking keeps using the previous level, and `builtFor` comparisons can rebuild against old lists. The profile is immutable, so a torn object is not possible.
  - Recommendation: Annotate the backing field `@Volatile` (keep the `lateinit` setter private), or publish it through an `AtomicReference`.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] The self-update download buffers the whole APK in memory, and concurrent checks are not atomic
  - Location: `shrimpl/src/standard/java/com/valghora/shrimpl/update/Updates.kt:193-206` (`httpGet`: `inputStream.use { it.readBytes() }`), `:121-141` (`download`), `:51-57` (`check`)
  - Evidence: The APK body is read entirely into a `ByteArray` with no size limit, then written. `check()` tests `_status.value.work != null` and sets `CHECKING` in two separate steps. It is called from `UpdateCheckWorker` (`Dispatchers.Default`) and from the UI (`Main`), so both can pass the test. Integrity is sound otherwise: the published SHA-256 is checked, and Android enforces the signer.
  - Impact: Memory pressure on low-RAM devices, and duplicate lookups. No security impact.
  - Recommendation: Stream to the file while hashing (`DigestInputStream`), with a size cap. Use `_status.getAndUpdate` or `compareAndSet` to claim the CHECKING state atomically.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] The SVG icon parser does not refuse DOCTYPE or entity declarations
  - Location: `core/src/main/kotlin/com/valghora/shrimpl/core/icons/SvgGlyph.kt:30-38`
  - Evidence: `DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }`. Neither `disallow-doctype-decl` nor `FEATURE_SECURE_PROCESSING` is set. Icons come from arbitrary websites during discovery. On the JVM (`:core` tests), Xerces still processes internal entity declarations. Android's parser behavior was not verified here.
  - Impact: Possible entity-expansion denial of service ("billion laughs") while parsing a site's icon. External entity fetching is unlikely on Android but unconfirmed.
  - Recommendation: Set `setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)` where supported, falling back to rejecting any input containing `<!DOCTYPE` or `<!ENTITY` before parsing. Add a core test with an entity-expansion SVG.
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] Icon-pack results are read with Shrimpl's permissions from any authority, without a size cap
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/icons/CustomIconSheet.kt:185-203` (`readSquare`, `packIcon`)
  - Evidence: `packIcon` accepts any `content://` URI whose authority does not start with Shrimpl's package name and reads it with `readBytes()`. It does not check that the authority belongs to the icon pack that answered. `readSquare` has no size limit either.
  - Impact: A malicious pack can make Shrimpl read from other providers it can open (as a confused deputy, although the bytes only become an icon), or exhaust memory with an endless stream.
  - Recommendation: Resolve the authority with `packageManager.resolveContentProvider(authority, 0)` and require `packageName == pendingPack`. Read through a bounded stream (for example 10 MB).
  - Scope Tag: `safe-local-fix`

- [SEVERITY: Low] ViewModel coroutines capture an Activity `Context`, and the app container does disk I/O on the main thread at startup
  - Location: `shrimpl/src/main/java/com/valghora/shrimpl/ui/home/HomeViewModel.kt:74-80` (`refresh(context)`), `:149` (`uninstall(context, ...)`); `shrimpl/src/main/java/com/valghora/shrimpl/ui/edit/EditViewModel.kt:92-101` (`refresh(context)`); `shrimpl/src/main/java/com/valghora/shrimpl/ShrimplApp.kt:98` and `shrimpl/src/main/java/com/valghora/shrimpl/data/WebAppStore.kt:22,78-91` (`load()` in the constructor)
  - Evidence: The screens pass their Activity context into `viewModelScope.launch { withContext(IO) { InstalledApps.find(context, ...) } }`, so the Activity stays reachable until the IO work finishes, across a configuration change. `AppContainer(this)` runs in `Application.onCreate` on the main thread, and `WebAppStore` decodes every `record.json` synchronously (`MutableStateFlow(load())`).
  - Impact: Short-lived Activity leaks (not lasting). Startup time and ANR risk grow with the number of web apps.
  - Recommendation: Use `container`'s application context inside ViewModels and drop the `context` parameters. Load records lazily on `Dispatchers.IO` (an initial empty or loading state, then emit).
  - Scope Tag: `safe-local-fix`

---

## 2. Coroutines, Flow and lifecycle summary

- Scopes. No `GlobalScope` and no `runBlocking` on the main thread were found. The one `runBlocking` is on a provider binder thread (`AppOptionsProvider.kt:88`, acceptable). Two long-lived custom scopes exist, `AppContainer.scope` (`ShrimplApp.kt:58`) and `Updates.scope` (`Updates.kt:40`). Both are process-lifetime singletons, which is appropriate, but they lack exception handlers (covered in the finding on exceptions that escape coroutines).
- Cancellation:
  - `WebAppFactory.build` turns `BuildCancelledException` back into `CancellationException` (line 118-119).
  - `SiteDiscovery` uses `runInterruptible` for blocking network work (lines 70, 104, 133).
  - `IconPreview.kt:45-51` wraps a CPU-only block in `runCatching`, which would also swallow `CancellationException`. Inside `withContext(Dispatchers.Default)` with no suspension point, this has no practical effect, so it is noted, not a finding.
  - The `catch (e: Exception)` in `SvgGlyph.kt:38` is non-suspending code.
- Dispatchers: package manager and file I/O move to `Dispatchers.IO` in the ViewModels (for example `BuildController.kindOf` line 248, `SettingsViewModel` lines 148, 175, 215, 236). WebView work runs on `Dispatchers.Main` (`RenderedPass.visit`). `StagePacer.nextBlocking` uses `Thread.sleep` on an IO thread (`WebAppFactory.kt:151-154`), which is acceptable.
- Flow collection in the UI: screens use `collectAsStateWithLifecycle` (for example `MainActivity.kt:48,61`). No `collectAsState()` without a lifecycle was found in `shrimpl/src/main`. `ShrimplNavigation.kt:116` collects a `Channel`-backed flow inside composition, as intended.
- Template (Views): five single-thread executors are created per activity (`PageDownloadBridge`, `AppOptionsSender`, `FileAccessBridge`, `DarkTheme`) plus process-wide ones (`AdBlocker.io`, `MainActivity.cookieWriter`). `onDestroy` (`MainActivity.kt:359-378`) shuts down `AppOptionsSender`, `FileAccessBridge` and `DarkTheme`, but **`PageDownloadBridge.io` is never shut down**, so each destroyed window leaves one idle thread behind (a minor resource leak, covered here rather than as a separate finding). Receivers and listeners are paired: `WorkspaceMonitor.register`/`unregister` uses `RECEIVER_NOT_EXPORTED`, `AdBlocker.observe`/`forget`, and `FileAccessBridge` launchers are unregistered.

## 3. Resource safety summary

- Streams, cursors and file descriptors: every `contentResolver.query` checked uses `.use {}` (`FileAccessBridge.children`, `queryOrNull`). Streams use `.use {}` throughout (`SessionInstaller`, `AdBlocker.copy`, `FilterListStore.refresh`, `WhatsNew`). `ParcelFileDescriptor`s in `AppOptionsProvider.openFile` are handed to the caller (correct), and `SheveryInstaller` closes both pipe ends. No unclosed `Cursor` was found.
- `HttpURLConnection`s are disconnected in `finally` (`Network.get`, `Updates.httpGet`, `FilterListStore.refresh`, `DarkTheme.fetch`).
- No `Context` or `Activity` is stored in a singleton. `AppContainer` keeps the application context. `SheveryPrivilege` listeners capture the `SheveryInstaller` instance, which is a container-lifetime object.

## 4. Android security summary (components and storage)

| Component | Exported | Protection | Verdict |
|---|---|---|---|
| `shrimpl` `.MainActivity` | yes (LAUNCHER) | none needed; handles `ACTION_SHOW_UPDATES` and `ACTION_INSTALL_UPDATE` | finding on exported self-update action (Low) |
| `shrimpl` `.install.InstallStatusReceiver` | no | explicit, mutable `PendingIntent` (required by PackageInstaller) | OK |
| `shrimpl` `.data.AppOptionsProvider` | yes | UID plus signer check per call (`callerRecord`) | OK as server; client side, see finding 1 |
| `shrimpl` `androidx.startup.InitializationProvider` | no (merged) | n/a | Lint false positive |
| `shrimpl` (standard) `SheveryProvider` | yes | library-defined | not inspected (binary) |
| `shrimpl` (standard) `ShellService` (Shevery user service) | n/a (binder handed out by Shevery) | `checkCaller` requires Shrimpl's UID for `install` and `uninstall`; `uninstall` validates the package name; `destroy` is open by design | OK |
| `template` `.MainActivity` | yes (LAUNCHER) | `singleInstancePerTask`; incoming intents carry only `EXTRA_APP_OPTIONS` and `SHORTCUT_APP_OPTIONS` | OK (no deep-link filter) |
| `template` `FileProvider` | no | `grantUriPermissions` | OK |
| `template` (debug only) `TestTreeProvider` | yes | `MANAGE_DOCUMENTS` permission | debug build only, never bundled |

- Permissions: Shrimpl's (`INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `REQUEST_DELETE_PACKAGES`, plus `POST_NOTIFICATIONS` and Shevery's permission in `standard`) match its features. The template's superset (camera, microphone, location, notifications) is narrowed per app by the manifest patcher (R7.3, not re-verified here). Web permission requests are refused for non-internal origins and for resources the profile doesn't allow (`MainActivity.kt` `onPermissionRequest`, `onGeolocationPermissionsShowPrompt`).
- Storage:
  - The signing key is PKCS12 in `noBackupFilesDir`, and its password is wrapped by an AES-256-GCM Android Keystore key (`SigningKeyStore`). Sound. The export password is turned into an immutable `String` (`SigningKeyStore.kt:66` and `import` paths), a minor memory-hygiene gap.
  - `allowBackup="false"` with `dataExtractionRules` in both apps.
  - Filter lists are stored in `noBackupFilesDir`.
- Logging: no secrets or credentials are logged. `DarkTheme.fetch` logs full URLs on failure (`DarkTheme.kt:120,143`), which can include query tokens, but logcat is private to the app on current Android. Not raised as a finding.
- WebView: file and content access are off in both the template (`MainActivity.kt:552-553`) and discovery. There is no `addJavascriptInterface`; every bridge uses `WebMessageListener` with origin rules plus a second `classify` check. No `onReceivedSslError` override (so the default refusal applies), and no `setWebContentsDebuggingEnabled`.

## 5. Findings index

| # | Severity | Title | Scope |
|---|---|---|---|
| 1 | High | Web apps accept live settings and ad-blocking lists from any app that declares Shrimpl's provider action | refactor |
| 2 | Medium | `AppOptionsProvider` can run before `ShrimplApp.onCreate` and read an uninitialized `container` | safe-local-fix |
| 3 | Medium | Shevery install pipe: an uncaught `IOException` on a raw `Thread`, and a timeout that never fires | safe-local-fix |
| 4 | Medium | Exceptions that escape coroutines and crash the app (Home key read, update and uninstall, session installer, icon pack) | safe-local-fix |
| 5 | Medium | A malformed redirect during site discovery crashes Shrimpl | safe-local-fix |
| 6 | Medium | System-installer sessions and waiters leak; a cancelled build can still install without a record | safe-local-fix |
| 7 | Medium | `WebAppStore` updates its record list with an unsynchronized read-modify-write | safe-local-fix |
| 8 | Medium | Record recovery trusts any package with the web-app prefix and decodes its images unbounded | safe-local-fix |
| 9 | Low | Any app can start a self-update through Shrimpl's exported launcher activity | safe-local-fix |
| 10 | Low | A page can crash its web app with a crafted `intent:` link or download | safe-local-fix |
| 11 | Low | Discovery's hidden WebView has no evaluation timeout and keeps cookies and storage | safe-local-fix |
| 12 | Low | File System Access bridge: no backpressure on reads, no cap on staged writes | safe-local-fix |
| 13 | Low | Privileged bridges granted to every subdomain; dark-mode fetch bypasses CORS | refactor |
| 14 | Low | `WebApp.profile` is shared across threads without visibility guarantees | safe-local-fix |
| 15 | Low | The self-update download buffers the whole APK in memory; checks are not atomic | safe-local-fix |
| 16 | Low | The SVG icon parser does not refuse DOCTYPE or entity declarations | safe-local-fix |
| 17 | Low | Icon-pack results are read from any authority without a size cap | safe-local-fix |
| 18 | Low | ViewModel coroutines capture an Activity `Context`; startup disk I/O on the main thread | safe-local-fix |

## 6. Not inspected or not verified

- Shevery's library code (`com.hamondev.shevery.api:api`, `:provider` 14.6.4): binary dependencies, so `SheveryProvider`'s caller checks and `SheveryPrivilege`'s threading were not reviewed.
- Pure-logic modules in `:core` beyond targeted reads: `ManifestPatcher`, `ResourceTable`, `StringPool`, `WebAppBuilder`, `FilterEngine` and `FilterRule` matching, `DesktopSessionController` URL classification, `Discovery` scoring. They have 95 % line coverage from 238 passing tests, but their edge-case logic was not audited line by line. In particular, `DesktopSessionController.classify` (used by every bridge's origin check) was not reviewed in depth.
- Compose screens (`HomeScreen.kt`, `SettingsScreen.kt`, `ProfileFormFields.kt`, `CreateScreen.kt`, `EditScreen.kt` and `ui/common/*`): checked by pattern search for scopes, Flow collection and `rememberSaveable` misuse, not read in full. UI and accessibility are outside this phase.
- `template/.../MainActivity.kt` (1,681 lines): WebView configuration, clients, permission and intent paths, and `onDestroy` were read. Fullscreen, context menu, keyboard and window-layout code was not.
- `NotificationBridge`, `ShareBridge`, `PageColors`, `EmptySpaceMenuBridge`, `ContextMenuPopup`, `AppOptionsPanel` and `SessionPrefs`: origin gating confirmed by search, bodies only partly read.
- No runtime confirmation. Findings 2, 3, 5, 6, 8 and 11 are reasoned from code and platform behavior, and none was reproduced on a device or emulator (no KVM in this container).
