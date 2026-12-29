# Stores

Where Shrimpl is published, and what each store allows of it. The method is the
android-store-distribution skill; this page is how it applies to Shrimpl. F-Droid's recipe and status are in `docs/fdroid/README.md`.

## Channels

| Channel | APK | Updates | State |
|---|---|---|---|
| GitHub releases | the Release workflow's signed APK (R12.6) | Shrimpl's own update check (R14) | published |
| Obtainium | the same APK, from GitHub releases | Obtainium | published |
| F-Droid | the same APK: F-Droid rebuilds it, checks it matches, and ships the owner's signature (reproducible builds) | F-Droid's client | under review |
| Google Play | the `play` flavor's build (R12.8), through Play App Signing | Play | planned |

GitHub, Obtainium and F-Droid share one signing key and one APK, so an install from any of them
updates from the others. A Play install is signed by Play's key unless the owner's key is uploaded
before the first open testing or production release; until then it can't update from, or be
updated by, the other three.

## Features by store

Shrimpl has two flavors of the `store` dimension (R12.8): `standard`, the APK for GitHub, Obtainium
and F-Droid, and `play`. A "no" in the Play column is code, manifest entries and libraries the
`standard` source set holds and the `play` build leaves out; `shrimpl/src/testPlay` checks that they
stay out.

| Feature | GitHub, Obtainium, F-Droid | Play | Why |
|---|---|---|---|
| Self-updater (R14) | yes | no | Play forbids an app updating itself from anywhere but Play. F-Droid allows it when the user opts in and is told that it bypasses F-Droid's checks: Shrimpl asks that before its first check (R14.9), and has no updater where an F-Droid client installed it (R14.10). |
| Shevery and Root install methods (R6.1) | yes | no | Silent installs through ADB or superuser fall under Play's device and network abuse policy. |
| System install method, REQUEST_INSTALL_PACKAGES (R6.1) | yes | to declare | Play allows the permission only for an app whose core purpose is installing apps, declared in the Play Console; building and installing web apps is Shrimpl's purpose. |
| The template APK in assets (R7) | yes | open question | Play's policy on bundling other APKs in an app's assets may apply. Undecided. |
| Stay connected's foreground service in the apps Shrimpl builds (T8.5) | yes | yes | The service and its permissions are in the web apps, which no store distributes, not in Shrimpl. The template APK in Play's assets declares them, so they join that open question. |
| Searching a site on the local network, ACCESS_LOCAL_NETWORK (R9.4) | yes | to declare | From 25 August 2027 Play allows the permission only where an app's core function needs it, with a declaration in the Play Console. |
| Certificates WebView can't confirm (T6.25) | yes | yes | Play wants `proceed()` only for a certificate that meets the app's expectations, and `cancel()` otherwise ([its page](https://support.google.com/faqs/answer/7071387)). The template proceeds only for private hosts, with the exact certificate the user continued with. Play's page doesn't say whether the user's answer is enough, and Play hasn't reviewed it yet. |
| Ad blocking lists (R15) | yes | yes | Lists are downloaded on the device; no APK carries one. Play's policy on interfering with other apps' ads applies to ads in other apps, not to sites in a web app's own WebView, but a reviewer may disagree. |
| Shevery's API library | yes | no, with Shevery | A `standardImplementation` dependency. It comes from Shevery's own Maven repository, which F-Droid builds from source (`docs/fdroid/srclibs/SheveryAPI.yml`). |

## Keeping in step

- A feature a store forbids goes behind the `store` flavor, not a runtime switch, and this table
  gets its row in the same commit.
- A new dependency is checked against F-Droid's trusted repositories (the skill lists them); one
  from elsewhere needs a srclib in the recipe.
- A change to the update offer's wording keeps naming its source.
