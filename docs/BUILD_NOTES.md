# Build notes

The toolchain and the platform findings that shape the code. Testing setups and their quirks are in
docs/TESTING.md; deviations from the specs and from Google's guidance are in docs/DEVIATIONS.md.

## Versions

Every version is in `gradle/libs.versions.toml`, each the latest stable when last checked (maven.google.com,
Maven Central, services.gradle.org; last checked 2026-12-13). compileSdk is 37.2, targetSdk 37 and minSdk 36 (Android 16); the JDK toolchain is 21 with
Java 17 bytecode.

Dependabot (`.github/dependabot.yml`) opens one pull request a month into develop for the actions and
one for the Gradle dependencies, keeping actions pinned to commit hashes. Dependabot can't do what
rule 6 and the release checks need, so before one merges, on its branch: raise `shrimpl.appVersion`
(and `shrimpl.appVersionCode`) when an APK changes, run `scripts/check_prerelease_deps.sh`, add an
`## Unreleased` line only if users would notice, and dispatch the Android and, for Gradle changes, the
F-Droid workflow. Shevery is left out: its version is also in the F-Droid srclib and the release
verification metadata ("Dependency verification").

## Lint and native code

- Lint reports 0 errors for both apps. The warnings it keeps reporting are listed below, and
  `scripts/check_rules.sh --lint` (in Verify and CI) fails on any other: fix a new warning, or add a
  row saying why it stays. This is not a lint baseline: lint still reports every warning.
- Checked for native code (R0) and found to have none: the Shevery libraries, apksig,
  kotlinx-serialization and the AndroidX libraries the template uses. `scripts/check_native_code.sh`
  enforces R0 on the APKs.

### Allowed lint warnings

| Module | Warning | Why it stays |
|---|---|---|
| `:shrimpl` | `SetJavaScriptEnabled` | The hidden discovery WebView must run page scripts, and `@SuppressLint` is allowed only in the template (AGENTS.md rule 3). |
| `:shrimpl` | `ExportedContentProvider` | `AppOptionsProvider` is exported by design and checks each caller's UID and signer; `InitializationProvider` is a false positive (the merged manifest has `exported="false"`); `SheveryProvider` (standard only) is the Shevery library's. |
| `:shrimpl` | `UnusedResources` | Play only: `ic_stat_shrimpl` is used by the standard flavor's update notifications. |
| `:plugin-api` | `QueryPermissionsNeeded` | `PluginTester` looks for the service in its own package, which every app sees; a `<queries>` in the library would go into every plugin. |

## Toolchain findings

- **SDK setup.** cmdline-tools 16111833 ship the `android` CLI (`android --sdk=$ANDROID_HOME sdk
  install|list`); `sdkmanager` is deprecated. `scripts/setup_android_sdk.sh` pins the packages it
  installs and checks the cmdline-tools zip's SHA-256: a new platform or build-tools changes that file,
  and with it the CI cache keys. It also installs build-tools 36.0.0, which AGP 9.5 builds with when
  no `buildToolsVersion` is set and would otherwise download during the build. API 37 platforms have minor versions (android-37.0,
  37.1, ...); `compileSdk = 37` alone builds against 37.0, so the version catalog names the minor version too
  (R4.5; `compileSdk { version = release(…) { minorApiLevel = … } }`). Compose 1.13 (BOM 2026.12.00)
  needs 37.1 or later: AGP's `checkDebugAarMetadata` fails on 37.0.
- **JDK.** Only JDK 21 is installed in the cloud container; every module uses `jvmToolchain(21)`
  and Java 17 bytecode so `:core` is consumable by the Android modules.
- **AGP 9 built-in Kotlin.** Apply only `com.android.application` or `com.android.library`, never `kotlin-android`.
- **`:apk-builder` from another project (2026-12-26).** With Shrimpl as a Git submodule and `includeBuild("shrimpl")`, a
  throwaway app built with the library and got the template APK, with no change to Shrimpl's build files: its modules still
  find their own root project, which holds the version codes. The outer project reads `gradle/libs.versions.toml` as its
  catalog and names the library in a `dependencySubstitution`. It also has to name the catalog's Kotlin plugin
  (`apply false`), or AGP brings an older Kotlin that can't read the library.
- **Memory.** Two Gradle builds at once ran the 15 GB cloud container out of memory, and one ended with "Gradle build
  daemon disappeared unexpectedly". Run one at a time, and `./gradlew --stop` before building another project.
- **Maven Central rate limits.** Parallel downloads through the session proxy got HTTP 429;
  `settings.gradle.kts` lists Google's Central mirror first.
- **Configuration cache.** Gradle can't serialize a `doFirst` that reads a build-script value; copy
  it into a local `val` first.
- **`.gitignore` and `build/`.** `core-apk/.../build/` and `shrimpl/.../build/` are source packages; `!**/src/**/build/` keeps it
  tracked.
- **KDoc gotcha.** `https://*.d` inside `/** */` opens a nested comment in Kotlin.
- **Git remote.** The cloud session's git remote uses the repository's former URL; GitHub redirects
  it to `Valghora/shrimpl` ("This repository moved" on every push is expected).
- **Library sources.** The Maven sources jars of some AndroidX KMP libraries lack `androidMain`;
  inspect the AAR's `classes.jar` with `javap` instead.
- **2026-12-29** Android tells no intent filters of an app that isn't installed. `getPackageArchiveInfo` and then `getResourcesForApplication`, with the
  APK as `sourceDir` and `publicSourceDir`, open its binary manifest (`openXmlResourceParser` with each cookie, as Android's own files have one too), on a
  device and in Robolectric. For an APK with the test's own package Robolectric answers with the test's resources instead.

## Platform findings

- **Resource path shortening.** AGP release builds run `aapt2 optimize --shorten-resource-paths`, so
  the template's files get short names (`res/drawable-nodpi-v4/ic_launcher_foreground.png` becomes
  `res/Wn.png`). Resource names stay, so the builder finds the icons through `resources.arsc` (R7.4,
  `ResourceTable`). `android.enableResourceOptimizations=false` used to keep the full paths; AGP
  deprecated it, and AGP 9.5.3 has no other switch for path shortening. The table AGP 9.5 writes uses
  32-bit offsets and full entries; the reader also handles sparse, 16-bit-offset and compact tables.
- **Binary manifest values.** Typed values as aapt2 writes them: ints `0x10`, booleans `0x12`
  (`-1`/`0`), dimensions `0x05` with integer dp encoded as `value << 8 | 1` (400dp = `0x00019001`).
- **apksig at minSdk 36** signs with scheme v3 (and v2), as for any minSdk from 28.
- **Certificates.** The JDK has no public certificate builder, so `SigningKeys` DER-encodes the
  X.509 v3 certificate itself (30 years, GeneralizedTime after 2049); identical on Android.
- **aapt2 37 badging.** The min SDK line is `minSdkVersion:'36'`; the release build's shortened paths
  show in badging too (`icon='res/E4.xml'`), so a test compares the icon with the file the resource
  table names for `mipmap/ic_launcher`. `:core-apk`'s aapt2 checks run only with `ANDROID_HOME` set, and skip
  without it (as in a shell the setup script didn't prepare); CI sets it.
- **WebView features.** webkit 1.18.0 has `USER_AGENT_METADATA`, `WEB_MESSAGE_LISTENER` and
  `DOCUMENT_START_SCRIPT`. Lint's RequiresFeature doesn't follow `a && b`, or early returns; nest
  the checks.
- **The local network (2026-12-26).** Measured on the Android 17 emulator with an app that targets API 37 and doesn't
  hold ACCESS_LOCAL_NETWORK: a socket to another device times out, and a WebView's page fails at once with error -1 and
  the description `net::ERR_LOCAL_NETWORK_PERMISSION_MISSING`, which no constant names. The device's own addresses,
  127.0.0.1 included, need no permission, and once it is granted the next connection works without a restart.
  Local means the subnet the device itself is on (`ConnectivityService.getEffectiveLocalPrefixes`), not every private
  address. A Pixel at 192.168.0.180 got the same error for its router at 192.168.0.1, and connected 10 ms after the
  permission was given. While its connections left from 172.18.11.218, probably a VPN's address, it reached the router
  without the permission.
- **Android's install question stays after its session (2026-12-26).** Abandoning a session leaves its question open. The next
  one started with `FLAG_ACTIVITY_NEW_TASK` only brings that old one to the front, as the two intents differ in their extras
  alone, and Install on it does nothing (Android 17 emulator). `FLAG_ACTIVITY_CLEAR_TASK` replaces it. Android's source has
  the same task for every such question, whichever app asked, so that flag closes another app's open question too, without
  an answer to it.
- **An install session is active while Android works on it (2026-12-27, from the source of Android 16).** A committed session
  becomes inactive when Android asks the user, and active again once the user has agreed, which is the only sign of it: the
  app hears nothing until the install has ended. Abandoning a session in that time stops one that is still being verified,
  so `SessionInstaller.giveUp` leaves an active one alone. Closing the question's screen after that aborts the install too,
  so Shrimpl drops a question once its session, inactive since it was asked, is active again. A question can also come while
  the session is active (Android 17's check of an app's developer), so an active session alone doesn't mean that it was
  answered. A session given up and one the user turned down end with the same status, `STATUS_FAILURE_ABORTED`. Android can
  start the process only to deliver a status, which is why the receiver keeps what nobody waits for yet. `getMySessions`
  promises no order, so a build remembers its own session's number. Android's answers go to a receiver of the
  manifest, with that number, so a new process of Shrimpl that registers for that number still hears how the install ends
  (`SessionInstaller.goOn`). Robolectric never changes `SessionInfo.active` or `isCommitted`: its `setSessionActiveState`
  only tells listeners, so tests set the fields. Its `commit` answers with a failure at once.
- **Certificates in WebView (2026-12-26).** Without `onReceivedSslError`, WebView cancels a load whose certificate it can't
  confirm, as many routers and NAS devices have one: the page stays blank, and `onReceivedError` isn't called. After
  `proceed()`, the login page of a Verizon Fios router loaded.
- **Desktop windowing.** Every app gets a caption bar; transparent caption appearance and
  caption-bar insets give the header color (T3). From API 36, `resizeableActivity` is ignored on
  displays of 600 dp and wider, and API 37 ignores orientation and aspect ratio limits on large
  screens. `singleInstancePerTask` plus `FLAG_ACTIVITY_MULTIPLE_TASK` gives multiple windows.
- **A new window's size (2026-12-22).** Read from Android 17's code (`LaunchParamsUtil`): no app can ask
  to open maximized. A `<layout>` size of 100% counts as none, and the app gets three quarters of the
  screen; moving or resizing its own window (`AppTask.moveTaskTo`, API 37) needs
  `REPOSITION_SELF_WINDOWS`, which only the system and apps with certain roles hold. A default width in dp counts only while
  it is less than the screen's height in dp, else the window is three quarters of the screen wide: 1280
  by 800 dp opens 1280 dp wide on a 1707 dp screen and 1440 dp on a 1920 dp one. The height is as asked.
- **Dark Reader (T6.21).** `webapp-runtime/src/main/assets/darkreader/darkreader.js` is the npm package's
  own `darkreader.js` 4.9.135, unchanged (tarball sha1 `2dbcb11b6eb0eae383af28a9b214eb1caa24064c`,
  as the registry lists it), with its `LICENSE`. It is plain JavaScript, so R0 holds; 362 KB, about
  70 KB compressed in the APK. Its UMD wrapper takes the `exports` and `module` the app's script
  declares, so it sets no global. Run in a page, it can't read style sheets on other domains (CORS),
  hence the app's fetch bridge. WebView reports `prefers-color-scheme` from the theme's
  `isLightTheme`, so AppCompat's local night mode sets it; to update it later, update the copy with
  its license and `shrimpl.templateVersion`.
- **Several sites in one process (2026-12-27).** androidx.webkit 1.18.0 gives each `Profile` its own cookies, storage,
  service workers and location answers, but no pause of its own for the timers: `WebView.pauseTimers` stops those of every
  page in the process. `WebView.onPause` is each WebView's own, and slows down its timers without stopping them. A WebView
  can take a profile only before it is used for anything else, so also before its settings are set.
- **Resource names in a library.** `resourcePrefix = "site_"` has Lint check them (ResourceName): it also takes styles that
  start with the prefix in capitals and without the underscore, such as `SiteTheme`.
- **`prefers-color-scheme` after a theme change (2026-12-17).** WebView 149 reads its context's
  `isLightTheme` again on a configuration change, not on a reload: changing the theme and reloading
  left the page on the old scheme until the app restarted (DarkModeTest found it). `DarkTheme.apply`
  passes the theme change on with `dispatchConfigurationChanged` before the reload.
- **The activity's theme after a theme change (2026-12-25).** An activity that handles `uiMode` itself keeps
  the styles its theme resolved as it opened, so what it shows later is still light on a dark device
  (OptionsHintTest found it). `Theme.rebase()` isn't enough: `DynamicColors` applied the light overlay by its
  own ID, which a rebase applies again. The app applies its theme and then the dynamic colors anew
  (`SiteActivity.renewTheme`).
- **Two fingers on a trackpad aren't a drag (2026-12-31).** Compose hands them on as `PanStart`, `PanMove` and `PanEnd`, which its scrolling follows and
  its `draggable` doesn't, nor what is built on that, such as Material's `SwipeToDismissBox`. `panOffset` is how far the content goes. `SwipeAway` follows them itself.
- **A theme over the dynamic colors (2026-12-31).** A `ContextThemeWrapper` with a whole Material theme over an activity
  covers the wallpaper's colors with Material's own purple: the context menu, opened from the WebView's context, had them.
  A context that changes one thing gets an overlay with only that (`DarkTheme.siteContext`, `WebPageThemeTest`).
- **Package visibility.** `<queries>` (launcher apps, icon packs, Shevery) instead of
  `QUERY_ALL_PACKAGES` (R6.1): narrower, and enough, since every web app has a launcher entry.
- **Network state.** `ACCESS_NETWORK_STATE` (a normal permission) lets discovery tell "No internet
  connection" from a site that can't be reached (R3.2).
- **Data extraction.** With targetSdk 31+, `allowBackup="false"` doesn't stop device-to-device
  transfer; `data_extraction_rules.xml` excludes everything.
- **WebView's own file pickers.** This WebView defines `showOpenFilePicker` and `showSaveFilePicker`
  itself; they throw a SecurityError without a user gesture and open no dialog, so the template's
  bridge replaces them rather than filling a gap (T6.17).
- **Providers without `last_modified`.** MediaStore's document provider has no `last_modified` column;
  querying it throws, so the template queries each column on its own and falls back when one is
  missing (the modification time becomes now; T6.17).
- **Back in full screen.** While WebView's full-screen view shows, a Back key (the emulator's, a
  keyboard's, a 3-button bar's) reaches neither the activity's `OnBackPressedDispatcher` nor a window
  `OnBackInvokedCallback`, even at `PRIORITY_OVERLAY`: it comes as a key event and the full-screen view
  swallows it (`FullScreenVideoTest`, 2026-11-10). The template catches `KEYCODE_BACK` in
  `dispatchKeyEvent` while full screen shows, as it does Esc, and keeps an overlay callback for the back
  gesture, which comes the other way.
- **Shevery for silent installs.** Shevery (github.com/HmnDev-Tech/shevery, Apache 2.0) replaced the
  Shizuku privileged installer, which was unmaintained and broken on Android 17 (2026-11-15). Its API
  (github.com/HmnDev-Tech/Shevery-API, MIT) has no native code (R0) and keeps Shizuku's user-service
  protocol, so `ShellService` and its `destroy` transaction are unchanged. It is published only on
  its own Maven repository (`raw.githubusercontent.com/HmnDev-Tech/Shevery-API/maven`), which Gradle
  uses for `com.hamondev.shevery.api` alone. The API bundles its own copy of Shizuku's client classes,
  so it can't sit beside Shizuku's library, and it brings `androidx.annotation` 1.11.0-alpha01.
  A saved install method of `SHIZUKU` reads as Shevery (`installMethodOf`).
- **A test of a whole Shrimpl activity can hang on a tooltip.** Without touch mode the first button takes
  focus as the activity starts, its tooltip opens, and Compose asks for frame after frame while any
  popup is open, so Robolectric's `setup()` never returns. `setInTouchMode(true)` on the instrumentation
  first starts it as a touch does. Whether it hangs depends on which tests ran before.
- **WorkManager starts on first use.** Robolectric doesn't run androidx.startup's provider, so
  WorkManager was never initialised in unit tests ("WorkManager is not initialized properly"). Shrimpl's
  Application implements `Configuration.Provider` and the manifest removes `WorkManagerInitializer`, so
  WorkManager starts on first use, in the app and in tests alike (2026-11-15).
- **UiAutomator swallows interrupts.** A background thread looping over UiAutomator searches never saw
  `Thread.interrupt()` when it arrived mid-search, so `InstallRobot`'s install confirmer outlived its
  test and tapped dialogs in later ones, until a vanishing dialog crashed it inside an unrelated test
  (`WindowSnappingTest`, 2026-11-14). The confirmer stops on a flag, `stop()` waits for it, and
  tests stop every confirmer in `@After`.
- **A deleted preferences file comes back.** `SharedPreferences.apply()` writes its file up to 100 ms later, also when
  `deleteSharedPreferences` has deleted the file in between. `SessionPrefsTest` left "learned desktop mode" to the tests
  after it that way, and `ZoomTest` failed on it (2026-12-28). Tests clear the file with `commit` instead (`forgetSession`).
- **The full-screen confirmation.** The first time an app hides the system bars, Android shows its
  own "Viewing full screen" confirmation, and that window takes focus, so a Back key goes to it, not
  the app (`FullScreenVideoTest` in a full run, 2026-11-10: `mCurrentFocus` was
  `ImmersiveModeConfirmation`). Users see it once; the test sets
  `secure immersive_mode_confirmations` to `confirmed`, as after that first time.
- **Saved state and the composition's shape.** `rememberSaveable` finds its value by its place in the
  composition, so an early return or branch around a page (a card with two panes, none with one) loses all
  the page saved when a resize recreates the window across it. `PaneCard` composes the same tree either way
  (`PaneWidthTest`).
- **Private navigation keys.** `rememberNavBackStack` finds a key's serializer by reflection, which fails
  with `IllegalAccessException` for a `private` key.
- **Compose dropdown menus.** A `DropdownMenu` opens below its anchor and adds its `offset` to the
  anchor's bottom, so offsetting the menu put it far below a tile. App menus are anchored to an empty
  box at the pressed point, kept there after the menu closes so the menu doesn't jump as it fades out
  (found on a device, 2026-11-02). It anchors to its parent, so one placed beside its button in a top
  bar's Row opened at the bar's start; the button and its menu share a Box (found on a device, 2026-11-03).
- **WebView drops a scale set too early.** `setInitialScale` while the page is still laying out the scale
  before it does nothing, so a web app applies one zoom at a time (docs/TEMPLATE_SPEC.md T5.7; found on
  the emulator, 2026-12-17).
- **Plugins and site windows, tried with a throwaway app** on the owner's Pixel 11 Pro with Android 17, and on GitHub's
  emulators with Android 16 (a tablet, WebView 133) and Android 17's desktop image (WebView 149) (2026-12-26). WebView
  doesn't start on an emulator without hardware support, so pages need GitHub's. The same day also on the owner's
  Googlebook (HP Googlebook 14, Android 17, WebView 159): what it showed is under "On a Googlebook".
  - *Several sites in one process,* each with its own WebView profile (WebView 159). At one and the same address they
    kept their storage, cookies and databases apart, also from a WebView in the app's main process,
    and a popup given the profile of its site had that site's data. `deleteProfile` returned true at the process's next
    start and the profile was off the list. The files on disk weren't looked at. Each site's service worker was fetched
    through its own profile's client. On both emulators, four sites at one address also kept what their service workers
    store and their HTTP caches apart, on the desktop with all four windows visible.
  - *Crashes.* With eight real sites open, a crashed page took down its own window's page only. A crash of the process
    closed all site windows, and the app's main process stayed up. Android brings back only a window that had been stopped
    before, so on a desktop those on screen are gone (`ActivityRecord`): four visible windows all closed, and only the
    main process's window was left.
  - *Memory.* Eight real sites took about 0.8 GB more of the device's free memory than none, which includes the pages'
    own processes, and the site process itself 170 to 340 MB. That is one run on a phone, with seven of the windows
    covered and without ad blocking. On the desktop, four real sites in visible windows took about 340 MB (PSS): the site
    process 116 MB, their pages' processes 37 to 64 MB each.
  - *A frozen plugin.* Once a full screen of another app covered the caller for about a minute, the Android 16
    emulator froze a plugin app too, even with its provider connection held. The desktop didn't within four minutes,
    the longest tried, and the plugin's work went on there. A Googlebook didn't in almost nine (below). Android
    17's code (`OomAdjuster`, behind the flag `perceptibleTasks`) protects an app the user has had in front for five
    minutes after its window is hidden, and less after that. A call to a frozen plugin ends its process (`unstable
    content provider`). Without a call it lives on, and carries on with its work when the caller is visible again.
    Android's install question is a dialog, so the plugin keeps working behind it. On the Pixel the caller was covered
    for 11 seconds at most and nothing froze: Android waits about 70 seconds there (`ActivityManagerConstants`,
    `config_defaultFreezerDebounceTimeout`).
  - *Descriptors.* A file or a pipe handed over in `ContentProvider.call()` can still be read after the call returned
    (50 apps, 2.9 MB on the Pixel and 1.2 MB on the emulator).
  - *A plugin that ends* gives a caller with an unstable connection a `DeadObjectException`, and the caller stays up.
  - *No launcher icon.* An app without a launcher activity gets no entry from `LauncherApps` either.
  - *Pinned shortcuts.* Android 16's launcher puts the asking app's icon on the shortcut as a badge, the Pixel's with
    Android 17 doesn't. Asking again for a pinned ID fires the callback at once on both. Android 16 then shows its
    question again and still had one icon after a second yes. The Pixel added a second icon without a question.
  - *The desktop's taskbar and title bar* (Android 17's own, on an emulator with desktop windowing). A Googlebook groups
    an app's windows under one icon too, and a click there shows them all (Google's help, "Customize your Taskbar on your
    Googlebook"). The taskbar shows one icon per app, not per window: `TaskbarRecentAppsController` keeps one task per
    package, with the flag `enable_multi_instance_menu_taskbar`, on since Android 16. Four sites had one icon, the app's
    or that of one of the sites, and which one changed. With several windows open, a click shows a picture of each, the
    app's own included, without names or icons. A picture can be older than the window: when four sites were opened in quick
    succession, three of the pictures were blank although the pages had long loaded. On an earlier image it brought up
    one site only. With
    `PROPERTY_SUPPORTS_MULTI_INSTANCE_SYSTEM_UI` its menu also has New Window, which opens what the icon itself opens,
    not the site (`NewWindowTaskbarShortcut`). The pictures come without that property too. Close in that menu ends every
    window of the app (`CloseAppTaskbarShortcut`).
  - *The site in the title bar.* Android's part of the bar has the app's name, or only its icon where the bar is
    transparent, from the manifest (`WindowDecorTaskResourceLoaderImpl`), so `TaskDescription` changes neither. An app can
    draw beside it, as web apps color it (`APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND`): a site's icon and name fit
    there in light and dark, at 1000 and 600 dp. `WindowInsets.getBoundingRects` gives Android's parts, first none and
    then the real ones, after 1 to 7 seconds on the slow emulator. After a resize they come before the view has its new
    width, so measure with the window's (`currentWindowMetrics`). The view's old width put the name out of sight.
  - *A window's size.* A site window opened from the app without a size got 1000 x 700 dp, the default size in its
    manifest, and one with launch bounds got those (600 x 800 dp).
  - *One app, several windows.* `TaskDescription` gives each its own icon in Recents, but not its own name: the
    launcher shows the label from the manifest, on the phone and on the desktop. Notifications with a tag per site
    stay apart, and each opened its own site's window. Android groups them under the app's name, unless each site has a
    notification group of its own (the Pixel).
  - *On a Googlebook.* Four sites and the app had one taskbar icon, and a click showed a picture of each window, all with
    the right page and none blank. Android adds no names, but the site's name drawn in the title bar could be read in
    the pictures. The overview showed no site names. Android's parts of the title bar came within a second. All windows
    report a bar of no height again from time to time, for less than a second, so keep the last one. A pinned shortcut can sit
    in the taskbar. It opened its own site with others open, at the manifest's 1000 x 700 dp. A window moved to
    another desktop could still be reached. A plugin's work never paused: 519 seconds with the window minimized, longest
    step 1014 ms, on power. A window behind another app's was never reported as stopped, so that part says nothing
    about pausing. `WebAppManager.isAvailable()` is false. Four real sites took 186 to 195 MB in the site process.
- **A regular expression per line is slow at a cold start** (2026-12-29): a web app reads about 140,000 filter list lines
  before its first page may load the rest (T6.19). On the CI emulator that took about 14 s in the debug build, and 2.9 s once
  the tests nearly every line goes through read characters instead (`core/src/main/kotlin/com/valghora/shrimpl/core/adblock/LineShapes.kt`).
  Later runs of the debug build took between 2.3 and 10.5 s there, and past 5 s the first page has its ads. Real devices weren't
  measured; the log line "Ad blocking: ... rules ... in ... ms" gives the time.

## Compose stability

`:core` has no Compose compiler and may not import androidx (AGENTS.md rule 4), so Compose can't tell
that its models are immutable and compared them by instance: a Home refresh recomposed every row and
tile. `shrimpl/compose-stability.conf` lists the immutable ones (`composeCompiler` in
`shrimpl/build.gradle.kts`); a class listed there must stay a data class of vals whose collections
and byte arrays are never changed after it is made. `-Pshrimpl.composeReports=true` writes the
compiler's reports to `shrimpl/build/compose-reports` (with `--rerun` on the compile task, or an
incremental build reports only the changed files). On 2026-12-16 the list took `:shrimpl`'s unstable
composable parameters from 15 to 2.

## R8

Both apps use the AGP 9.3+ `optimization { enable = true }` block. Shrimpl's one keep rule (the Shevery
shell service) is in `shrimpl/src/standard/keepRules/`, since only the standard flavor has the service:
AGP reads each source set's `keepRules` folder, so a flavor's rules apply to its builds alone; every broad rule comes from a library or AGP's
defaults (r8-analyzer skill, 2026-11-01). Confirmed 2026-12-16 on AGP 9.5.3: the rule is in
`shrimpl/build/outputs/mapping/standardRelease/configuration.txt` and not in `playRelease`'s.

AGP runs R8 9.6.1 (`r8` in `gradle/libs.versions.toml`, on the root build script's classpath) instead of
its own 9.5.29, whose output differs from run to run on identical inputs. Run ten times on the same
inputs (`-Dcom.android.tools.r8.dumpinputtofile`), 9.5.29 typed the last parameter of
kotlinx.coroutines' `FlowKt__LimitKt.emitAbort` as `Continuation` six times and `ContinuationImpl`
four, changing `classes.dex` and `baseline.prof`; one R8 thread, a fresh JVM, the Gradle daemon and the
CPU count made no difference, and 9.5.36 flipped as well. 9.6.1 gave the same output every time. F-Droid
builds the release again and ships it only when the two match (docs/fdroid/README.md), so 1.2.7 failed
there. Drop the override once AGP bundles R8 9.6 or later; check any R8 change by running the same dump
several times. The same R8 shrinks the template, which made its `classes.dex` 15 KB larger with no
change to its code or resources.

## CI decisions

- **The emulator has 6 GB of memory** (2026-12-28). With 3 GB, which the emulator itself raises to 4, Android 17's image was short
  of it as soon as it had started: it killed 50 processes in a minute, in the end the test's own as that began, and the run said only
  "Process crashed". Android 16's killed none.
- **Lint vital is skipped** (`-x :template:lintVitalRelease`): it checks a subset of what `lintRelease`,
  which runs for both apps, finds on the same variant.
- **One Build job, a step per stage.** Parallel jobs would shorten a run to about 6 minutes, but each pays
  about 45 s of setup and rebuilds the template, so in a private repository they cost 1.5 to 2 times the
  runner minutes. Build is skipped for a commit that already passed. `org.gradle.parallel=true` is on.
- **Shrimpl's release build** (R8, about 3.5 minutes clean) stays out of the Android workflow. The
  Emulator workflow's full run, required before a release, builds both flavors' releases and launches
  them (`scripts/smoke_release.sh`), so a problem that only shows after shrinking is found before it
  ships; the Release workflow builds the one it publishes. The template's release build runs every time: debug Shrimpl bundles it, and the core tests
  build web apps from it.
- **Releases tag themselves.** The cloud sessions' GitHub proxy takes branch pushes but drops tag
  pushes ("unexpected disconnect while reading sideband packet") and refuses writes to the refs API
  (HTTP 403), so the Release workflow creates the tag with its own token (R12.6).
- **Actions are pinned to full commit hashes**, with the version in a comment, so a moved or
  hijacked tag can't change what runs (R12.6). To update one, read the commit a tag points to with
  `git ls-remote --tags https://github.com/<owner>/<repo>.git "refs/tags/vN" "refs/tags/vN^{}"`
  (the `^{}` line, when present, is the commit of an annotated tag): cloud sessions' `gh api` refuses
  other owners' repositories (HTTP 403). Change every use of that action in the same commit.

## Debug signing key

Each machine's Android Gradle Plugin makes its own `~/.android/debug.keystore`, and a cloud session's
container makes a new one whenever it starts. A debug APK from a new session then can't update the
installed Shrimpl Debug: Android refuses an update signed with another key, and the installer only says
the app wasn't installed (found on a device, 2026-11-23). `shrimpl/debug.keystore` is committed and
signs every debug build instead (R12.3). It is a debug key (CN=Android Debug), which the Release
workflow refuses for a release.

## Dependency metadata signing block

A signed release APK from the Android Gradle Plugin carries an extra block in its APK signing block,
ID `0x504b4453`: the app's dependencies, encrypted with a key only Google holds. Debug APKs don't.
F-Droid's `check apk` job scans the release APK it ships (reproducible builds) and fails on it ("Found
extra signing block 'Dependency metadata'", fdroiddata pipeline, 2026-12-14), so Shrimpl sets
`dependenciesInfo.includeInApk = false`; app bundles keep it for Google Play. The Release workflow
checks the release APK with `scripts/check_signing_blocks.sh` (R12.3). It is stricter than the
store-distribution skill's `check_signing_blocks.py`, which also allows a source stamp (`0x6DFF800D`):
Shrimpl's release build adds none, so one in its APK would be unexpected.

## Dependency verification

The Shevery artifacts come from a branch of a GitHub repository (`settings.gradle.kts`), which can be
rewritten, so the Android and Release workflows check them against
`gradle/release-verification-metadata.xml`: they copy it to `gradle/verification-metadata.xml`, where
Gradle reads it, before building. Every other group is trusted (a `trusted-artifacts` rule), since
Google's Maven and Maven Central don't change a published version. It isn't at Gradle's path in the
repository because F-Droid builds Shevery from source (docs/fdroid/README.md), so its checksums
differ; local builds don't verify either. After a Shevery update, regenerate it: copy it to
`gradle/verification-metadata.xml`, delete its `<components>` entries, run
`./gradlew --write-verification-metadata sha256 :shrimpl:assembleStandardRelease`, check that only
`com.hamondev.shevery.api` components were written, copy the result back with its comment, and
delete the copy (git ignores it).

## Bundled data

Shrimpl bundles Mozilla's Public Suffix List (`shrimpl/src/main/assets/discovery/public_suffix_list.dat`)
to tell a site's domains apart. Refresh it now and then, as its own commit that raises Shrimpl's version:

```bash
curl -fsSL https://publicsuffix.org/list/public_suffix_list.dat -o shrimpl/src/main/assets/discovery/public_suffix_list.dat
```

## Debug APK size

AGP packages debug APKs incrementally and leaves replaced entries' space behind as gaps: after many
builds in one checkout the APK reached 62 MB for 35 MB of entries. Delete
`shrimpl/build/outputs/apk/standard/debug/` before `:shrimpl:assembleStandardDebug` (and the `play`
folder before the Play build's). A clean debug APK is about 35 MB,
almost all of it unshrunk dex stored uncompressed; the release build shrinks and compresses it.
