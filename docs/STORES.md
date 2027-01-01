# Stores

Where Shrimpl is published, and what each store allows of it. The method is the
android-store-distribution skill; this page is how it applies to Shrimpl. F-Droid's recipe and status are in `docs/fdroid/README.md`.

## Channels

| Channel | APK | Updates | State |
|---|---|---|---|
| GitHub releases | the Release workflow's signed APK (R12.6) | Shrimpl's own update check (R14) | published |
| Obtainium | the same APK, from GitHub releases | Obtainium | published |
| F-Droid | the same APK: F-Droid rebuilds it, checks it matches, and ships the owner's signature (reproducible builds) | F-Droid's client | under review |
| Google Play | the `play` flavor's build (R12.8), through Play App Signing | Play | planned; it makes web apps that open in its own windows (R16), and isn't published yet |

GitHub, Obtainium and F-Droid share one application ID, one signing key and one APK, so an install from any of them
updates from the others. The Play build is another app, `com.valghora.shrimpl.play` (R12.8, docs/DEVIATIONS.md), so it can
have a key that Google makes, sit beside the standard build on a device, and never replace it.

## Features by store

Shrimpl has two flavors of the `store` dimension (R12.8): `standard`, the APK for GitHub, Obtainium
and F-Droid, and `play`. A "no" in the Play column is code, texts, manifest entries and libraries the
`standard` source set holds and the `play` build leaves out; `shrimpl/src/testPlay` and
`scripts/check_play_bundle.py` check that they stay out.

| Feature | GitHub, Obtainium, F-Droid | Play | Why |
|---|---|---|---|
| Building, installing and uninstalling apps: `:apk-builder`, REQUEST_INSTALL_PACKAGES, REQUEST_DELETE_PACKAGES (R4.6, R6) | yes | no | Play allows the install permission only for an app whose core purpose is installing apps, with a declaration, and Shrimpl's Play build doesn't depend on that being granted. |
| The template APK in assets (R7) | yes | no | Play's policy on an app that carries other APKs may apply. |
| Shevery and Root install methods (R6.1) | yes | no | Silent installs through ADB or superuser fall under Play's device and network abuse policy. |
| Self-updater (R14) | yes | no | Play forbids an app updating itself from anywhere but Play. F-Droid allows it when the user opts in and is told that it bypasses F-Droid's checks: Shrimpl asks that before its first check (R14.9), and has no updater where an F-Droid client installed it (R14.10). |
| Searching a site on the local network, ACCESS_LOCAL_NETWORK (R9.4) | yes | no | From 25 August 2027 Play allows the permission only where an app's core function needs it, with a declaration in the Play Console. An app for a site at home needs the APK Builder anyway. |
| Seeing every app with a launcher icon (R2.2) | yes | no | Play counts it as the user's list of apps. The Play build sees web apps by the label they all have (docs/TEMPLATE_SPEC.md T4.6), beside browsers and icon packs. |
| Brand icons from simple-icons (R10.1) | yes | no | They are other companies' logos, which Play's impersonation and intellectual property policies are about. The website's own icon and the user's own picture stay. |
| Changelog notes about any of these (R14.7) | yes | no | Play's build names no other store and no other way to install. |
| Stay connected's foreground service in the apps Shrimpl builds (T8.5) | yes | no | The service and its permissions are in the web apps, which no store distributes, and in the template. |
| Certificates WebView can't confirm (T6.25) | yes | no | They are for private hosts, which only an installed app opens. The template proceeds only with the exact certificate the user continued with. |
| Camera, microphone and approximate location for sites in Shrimpl's own windows (R16.5) | no | yes | The standard build installs an app that has only the permissions its site needs. Play's build can't, so it has them itself and asks for each site. They go in the Play Console's data safety form. |
| Ad blocking lists (R15) | yes | yes | Lists are downloaded on the device; no APK carries one. Play's policy on interfering with other apps' ads applies to ads in other apps, not to sites in a web app's own WebView, but a reviewer may disagree. |
| Shevery's API library | yes | no, with Shevery | A `standardImplementation` dependency. It comes from Shevery's own Maven repository, which F-Droid builds from source (`docs/fdroid/srclibs/SheveryAPI.yml`). |

## Keeping in step

- A feature a store forbids goes behind the `store` flavor, not a runtime switch, and this table
  gets its row in the same commit.
- A new dependency is checked against F-Droid's trusted repositories (the skill lists them); one
  from elsewhere needs a srclib in the recipe.
- A note in `CHANGELOG.md` about something only one build has ends with `<!-- standard -->` or `<!-- play -->` (R12.8).
- A change to the update offer's wording keeps naming its source.
