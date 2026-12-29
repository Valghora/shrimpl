# Shrimpl

**Any website, as a real Android app, made on your device, to your specifications.**

Shrimpl is a PWA generator and manager. Provide a website and it will pick a name, generate an icon, determine the brand colors, and recommend the permissions the site needs. Modify anything to your liking, and let Shrimpl build you an APK straight from your device.

<p align="center">
  <a href="https://github.com/Valghora/shrimpl/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get it on GitHub" height="60"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Valghora/shrimpl"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60"></a>
</p>

## Features

- **Built on your device:** builds, signs, installs and updates apps right on your device, with no computer needed. Shevery or Root installs skip Android's confirmation prompts.
- **Desktop-class apps:** each app gets its own windows, launcher icon and dock pin, keyboard shortcuts, notifications, downloads and file access.
- **Customize everything:** brand glyphs, icon packs and themed icons, plus headers that follow your system theme, the site's colors or a color you choose.
- **Ad blocking:** blocks ads in any app, with an optional Strict level that blocks trackers too. Ad spaces are hidden, ad popups are closed, and the block lists stay up to date on their own. A separate switch hides the banners and popups that push a site's own app.
- **Element hiding:** hide any part of a site you don't want to see, and it stays hidden on every visit.
- **Dark mode:** shows any site in dark mode, using its own dark design where it has one, or Dark Reader when it doesn't.
- **Edit anytime:** change anything later and keep your sign-ins and data intact.
- **Stays current:** Shrimpl checks for its own updates on your schedule and keeps your apps updated as Shrimpl improves.
- **Every form factor:** designed for Googlebooks and adaptive on phones, tablets and foldables, following Google's Material 3 and adaptive design guidance.
- **Native on ARM and x86:** runs on 64-bit processors of both kinds (arm64-v8a and x86_64), with no translation layer.
- **Accessible:** screen reader labels, easy touch targets, full keyboard use, and WCAG AAA contrast.
- **Privacy-first:** no accounts, analytics or ads, ever.

<table>
  <tr>
    <td><a href="docs/screenshots/home-searching-blue.png"><img src="docs/screenshots/home-searching-blue.png" alt="Shrimpl finding settings for excalidraw.com, beside the app list" width="210"></a></td>
    <td><a href="docs/screenshots/home-create-blue.png"><img src="docs/screenshots/home-create-blue.png" alt="Create app" width="210"></a></td>
    <td><a href="docs/screenshots/edit-telegram-blue.png"><img src="docs/screenshots/edit-telegram-blue.png" alt="Editing Telegram's icon and colors" width="210"></a></td>
    <td><a href="docs/screenshots/list-settings-blue.png"><img src="docs/screenshots/list-settings-blue.png" alt="List view with Settings" width="210"></a></td>
  </tr>
</table>

<details>
<summary>More themes</summary>

| Red | Yellow | Green |
|---|---|
| <img src="docs/screenshots/edit-telegram-red.png" alt="Red theme" width="280"> | <img src="docs/screenshots/edit-telegram-yellow.png" alt="Yellow theme" width="280"> | <img src="docs/screenshots/edit-telegram-green.png" alt="Green theme" width="280"> |

</details>

## How is Shrimpl different from installing apps via Chrome or another wrapper?

Chrome can install any site as a web app (a PWA), and on a phone that's often enough. Shrimpl was made for the friction this causes on Googlebooks, where web apps sit in windows beside everything else. Chrome makes the app for you, so how it looks and how well it fits into Android are mostly up to the site and to Chrome, not to you. For example:

- **Icons may be missing or ugly.** Chrome uses whatever icon the site's manifest offers. A site without a good one gets a blurry or generic icon, often shrunk onto a white circle, and you can't pick another.
- **Window borders often ignore the system theme.** The title bar takes the site's single theme color, so a bright bar can sit on a dark desktop, or a dark one on a light desktop.
- **The name, icon and colors are fixed.** They come from the site, and you can't change them after installing.
- **It shares your browser.** The app uses Chrome's cookies and storage, so it's signed in to the same account as your browser, and you can't keep two accounts of one service side by side.
- **The site decides how well it works.** Some sites push you to their store app instead, and sites without a web manifest install as a bare page with a poor icon and name.
- **Other wrapper apps don't always behave like real apps.** Many run every site under their own app's identity, so Android treats all those sites as one app: their windows mix in the recents menu, and pinning one to the dock pins the wrapper instead of the site.

Shrimpl puts you back in control:

- **You pick the icon.** Choose the brand's glyph, the site's own icon, a standalone image, or an icon pack. Shrimpl turns it into a proper adaptive icon, with the monochrome layer Android's themed icons use.
- **The header follows your theme.** The title bar and system bars use your light or dark theme, the site's own colors or a color of your choosing.
- **Change anything later.** Rename, recolor or re-icon an app at any time; it updates in place and stays signed in.
- **Every app stands alone.** Each site becomes its own Android app, with its own storage and sign-ins, its own windows, its own entry in recents and its own pin on the dock.
- **It works around the site.** When a site has no web manifest, Shrimpl finds a name, icon and colors from the page itself. When a site sends you to the Play Store, the app switches to the desktop site instead.
- **Clean up any site.** Hide the parts of a page you never use, such as a sidebar, a cookie notice or a promo, and they stay hidden on every visit.

## Limitations

- **No Google sign-in:** Google blocks it inside embedded browsers, and workarounds put your account at risk.
- **No background push:** notifications arrive only while the app is running and awake.
- **WebView gaps:** no Push API, WebUSB, Web Bluetooth or some passkey flows.
- **Sideloaded:** some certified devices will warn about or block installs from outside an app store.
- **Personal use:** don't publish apps of other people's services.

## Permissions

Shrimpl asks for as little as it can. It has no accounts, analytics or ads, and nothing it does is sent anywhere except the sites you make apps for and, in the GitHub and F-Droid build, GitHub's release page when it checks for its own updates.

- **Internet** (`INTERNET`): loading a site's page, web manifest and icons when you search for it, downloading ad blocking lists, and checking for Shrimpl updates.
- **Network state** (`ACCESS_NETWORK_STATE`): showing the right message when a search fails, and waiting for a connection before refreshing ad blocking lists.
- **Local network** (`ACCESS_LOCAL_NETWORK`, Android 17 and later): searching for a site on your own network, such as a NAS. Android asks, as "nearby devices", only when you search for one.
- **Install apps** (`REQUEST_INSTALL_PACKAGES`): installing and updating your apps through Android's installer, which asks you to confirm each one. Android also asks you once to allow "Install unknown apps" for Shrimpl.
- **Uninstall apps** (`REQUEST_DELETE_PACKAGES`): uninstalling an app you choose, after Android asks you to confirm.
- **Notifications** (`POST_NOTIFICATIONS`): telling you when a new version of Shrimpl is available. Android asks before Shrimpl can show one.
- **Shevery** (`PRIVILEGED_API`): installing and updating apps without a confirmation prompt each time. Shevery asks you to allow it.
- **Run in the background** (`WAKE_LOCK`, `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED`): refreshing ad blocking lists once a day, and Shrimpl's own update check, keeping those schedules after a restart. Nothing else runs in the background.

Root installs ask your root manager (such as Magisk) for access when you choose that install method; they need no Android permission. The Google Play build, which isn't published yet, has none of these but running in the background: it doesn't install apps.

### The apps Shrimpl builds

Each app asks only for what its site needs, such as camera, microphone, location or notifications. Shrimpl suggests these when you create the app, and you can change them on the app's edit page. Android still asks you before an app uses any of them, and the site must ask too, as it would in a browser.

From Android 17, an app whose site is on your own network, such as a NAS, asks for the local network (`ACCESS_LOCAL_NETWORK`, "nearby devices") when it opens. Other apps never ask for it.

An app with Stay connected turned on also gets permission to run a foreground service (`FOREGROUND_SERVICE`, with its special use, microphone and camera types), so it keeps chats, calls and audio going while its window is hidden. It shows a notification while it runs.

## Credits and license

Shrimpl is licensed under the [Apache License 2.0](LICENSE) and was co-developed with Claude.

A huge thanks to the following projects:

- [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Jetpack Compose, Material 3, Navigation 3, WorkManager, WebKit) and [Material Components](https://github.com/material-components/material-components-android), Apache License 2.0
- [apksig](https://android.googlesource.com/platform/tools/apksig/) from the Android Open Source Project, which signs and verifies the apps, Apache License 2.0
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization), Apache License 2.0
- [Shevery-API](https://github.com/HmnDev-Tech/Shevery-API) by HmnDev-Tech, for installs without prompts, MIT License
- [Dark Reader](https://github.com/darkreader/darkreader) 4.9.135, bundled in every web app for its dark mode, MIT License
- [EasyList](https://easylist.to), [EasyPrivacy](https://easylist.to) and the [Adblock Warning Removal List](https://easylist.to) by The EasyList authors, which ad blocking downloads and keeps up to date (none are bundled), GNU GPL 3.0 or Creative Commons BY-SA 3.0
- The [AdGuard Mobile App Banners filter](https://github.com/AdguardTeam/AdguardFilters) by AdGuard, which Hide app banners downloads and keeps up to date (not bundled), GNU GPL 3.0
- The [Public Suffix List](https://publicsuffix.org) from Mozilla, bundled to tell a site's domains apart, Mozilla Public License 2.0
- [simple-icons](https://simpleicons.org), whose brand glyphs Shrimpl looks up when you make an app (none are bundled), CC0 1.0. The brands themselves are trademarks of their owners, used under their own guidelines.
- Google's [Android skills](https://github.com/android/skills), vendored in `.claude/skills/` to guide the work on this project, Apache License 2.0
- Tests use [JUnit](https://junit.org/junit4/), Eclipse Public License 1.0, and [Robolectric](https://robolectric.org), MIT License

Shrimpl isn't affiliated with Google or with any of the sites people make apps for.

## For developers

### How it works

- `webapp-runtime/`: the window of a web app (Kotlin, AndroidX Views, WebView) as an Android library, with all it does for the site: navigation, permissions, downloads, notifications, ad blocking and its settings.
- `template/`: the web app around that window. It reads its site from `assets/shrimpl/profile.json` and declares every capability any site may need.
- `core/`: pure-JVM logic, unit tested with a 95% line-coverage rule. For the web app: URL routing, zoom, keys, user agent, wake state, ad blocking (`adblock`), downloads, file access and sharing. For Shrimpl: the profile model and validator, discovery rules, icons, the app records and the changelog.
- `core-apk/`: pure-JVM too, with the same coverage rule: the builder that patches the template's manifest (package, label, versions, permissions, window sizes), replaces the profile and icons, and signs with apksig.
- `apk-builder/`: the APK Builder as an Android library: it builds each app from the template it bundles (the `BundleTemplate` task), keeps the signing key in the Android Keystore and installs through Android's installer. It names nothing of Shrimpl's, whose pages reach it through one interface.
- `shrimpl/`: the manager app in Compose (Material 3, Navigation 3 with a list-detail layout on wide windows): discovery (a page fetch plus a hidden WebView), the icon renderer, the record store and the builds that run. It has two flavors ([docs/STORES.md](docs/STORES.md)): `standard` (GitHub releases and F-Droid) adds the APK Builder with every installer, the self-updater, Brand icons and sites on the local network; `play` (Google Play, not published yet) has none of them.

### How to build

You need JDK 21, an Android SDK with platform `android-37.2` and build-tools 37.0.0 and 36.0.0, and network access to `raw.githubusercontent.com` (Shevery's Maven repository). `scripts/setup_android_sdk.sh` installs the SDK packages (into `ANDROID_HOME`, default `/opt/android-sdk`) and checks the tools.

```bash
scripts/setup_android_sdk.sh
./gradlew :shrimpl:assembleStandardDebug   # GitHub and F-Droid build: shrimpl/build/outputs/apk/standard/debug/
./gradlew :shrimpl:assemblePlayDebug       # Google Play build: shrimpl/build/outputs/apk/play/debug/
```

A debug build installs beside a release as "Shrimpl Debug", with its own signing key, so apps one builds can't be updated by the other.
