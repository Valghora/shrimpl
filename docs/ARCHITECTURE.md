# Architecture

How the parts fit together, for a first look. What each part must do is in `docs/SHRIMPL_SPEC.md` (IDs such as R4.6) and
`docs/TEMPLATE_SPEC.md` (T1.4), which win where this page differs. A change to the modules, to who may use whom, or to where data is
kept updates this page in the same commit.

## In short

Shrimpl turns a website into an Android app, on the device itself. It holds a finished but empty web app, the template. To build an app it copies the template, puts in the site's settings and icon, signs the copy with the user's own key and asks Android to install it. No server of ours takes part.

An installed web app is an app of its own. It runs without Shrimpl and only asks it for changed settings and ad blocking lists.

## How the parts fit together

```mermaid
flowchart LR
  subgraph S["Shrimpl, the manager (:shrimpl)"]
    direction TB
    UI["<b>Pages</b><br/>My Apps, Create, Edit, Backup, Settings"]
    DISC["<b>SiteDiscovery</b><br/>reads a site: name, icon, colors"]
    BC["<b>BuildController</b><br/>runs builds and shows how they go"]
    DATA["<b>Data on the device</b><br/>records, builds under way, settings, block lists"]
    PROV["<b>AppOptionsProvider</b><br/>answers installed web apps"]
    UI --> DISC
    UI --> BC
    DISC ~~~ DATA
    BC --> DATA
    DATA --- PROV
  end
  BI{{"<b>Backend interface</b>"}}
  subgraph B["What makes web apps work"]
    direction TB
    AB["<b>APK builder</b> (:apk-builder, :core-apk)<br/>standard version only<br/>template, signing key, installers"]
    SW["<b>Shrimpl's own windows</b> (:sites process)<br/>nothing is installed"]
    PL["<b>Plugin apps</b> (:plugin-api)<br/>separate apps the user installs and allows"]
    AB ~~~ SW ~~~ PL
  end
  subgraph W["Each installed web app"]
    direction TB
    T["<b>Template</b> (:template)<br/>one site, one app"]
    R["<b>Web app library</b> (:webapp-runtime)<br/>window, WebView, Quick Settings,<br/>ad blocking, files"]
    T --> R
  end
  UI -->|"open, save, remove"| BI
  BC --> BI
  BI --> AB
  BI --> SW
  BI --> PL
  AB ==>|"builds, signs, installs"| T
  PROV <-->|"changed settings, block lists"| R
  SW ==>|"opens a site with"| R
```

Thin arrows mean "uses". The thick one is what makes a web app. Two things are left out to keep it readable: the pages also read the data directly, and all parts use the shared rules in `:core`.

## The Backend interface

A backend is a way to have web apps. Shrimpl's pages ask it what it can do and never which one it is, so a new one needs no change to them.

| | Builds (`BuildingBackend`) | Has nothing to build (`DirectBackend`) |
|---|---|---|
| Example | The APK builder, a plugin that makes apps | Shrimpl's own windows |
| Making or changing an app | A piece of work that `BuildController` follows and the build sheet shows | `DirectApps` saves the record, then tells the backend |
| Removing an app | Android uninstalls it | The backend removes its data with the record |

Both have a card on Create, and say which settings their apps can have, whether these are apps on the device, whether they can open the local network, whether one has an update, and why the backend can't work now.

An app whose backend is gone, as of a plugin that was uninstalled, stays in the list with Edit and Remove. `BackendsTest` runs the pages with a backend they know nothing of.

The pages (`ui`) use what builds, stores, installs and updates, and none of that uses them: a build goes on without a page (`scripts/check_rules.sh`).

## Modules

| Module | What it is | Depends on |
|---|---|---|
| `:core` | The rules, as plain Kotlin that knows nothing of Android: the settings of a web app, records, backups, discovery, ad blocking, icons, zoom and layout. At least 95 % of its lines are tested. | nothing of ours |
| `:core-apk` | Makes an APK from the template: rewrites the manifest, swaps settings and icons, signs, verifies. Plain Kotlin too, with the same test coverage. | `:core` |
| `:apk-builder` | The APK builder as an Android library. It holds the template and the signing key, and installs and uninstalls through Android. It knows nothing of Shrimpl, so the plugin app can use the same code. Its settings are those of a plugin (`KeySettings`), so both have the same page. | `:core`, `:core-apk`, `:plugin-api` |
| `:webapp-runtime` | The window of a web app: the WebView, messages, Quick Settings, downloads, files and permissions. It can show several sites in one app and keeps them apart. | `:core` |
| `:plugin-api` | What a plugin app and Shrimpl share: the types, the connection and its rules (docs/SHRIMPL_SPEC.md R17). A plugin's author needs only this. In Shrimpl, the package `plugins` finds them (`Plugins`), builds through one (`PluginBuilder`) and reads its settings (`PluginRows`), which `ui/plugins` draws. | nothing of ours |
| `:template` | The empty web app: a thin shell around `:webapp-runtime`. It has no native code and names no site. | `:core`, `:webapp-runtime` |
| `:shrimpl` | The manager the user sees, in two versions. | `:core`, `:webapp-runtime`, `:plugin-api`, and `:apk-builder` in the standard version |

## The two versions of Shrimpl

Both come from one branch and share almost all code. Each has a `Store` object that says what its version adds.

| | Standard (GitHub, Obtainium, F-Droid) | Google Play |
|---|---|---|
| App ID | `com.valghora.shrimpl` | `com.valghora.shrimpl.play` |
| APK builder, signing key and install methods | Yes | No |
| Shrimpl's own updates | Yes | No, Google Play updates it |
| Brand icons and search on the home network | Yes | No |

The Play version isn't published. Its web apps open in windows of Shrimpl's own. With the APK builder as a plugin app it can have installed ones too.

## What happens when

**Creating a web app (standard)**
1. `SiteDiscovery` loads the page and its manifest, then opens it in a hidden WebView. The rules in `:core` turn what it found into a name, icon, colors and settings.
2. The user changes what they like and selects Create.
3. `BuildController` writes the build down in `WorkLog`, so that it survives if Android ends Shrimpl, and gives it to the backend.
4. The APK builder patches the template, signs it with the user's key and checks the result.
5. Android, Shizuku or Root installs it.
6. `WebAppStore` saves the app's record.

**Changing a setting**
- Settings that need no rebuild, such as dark mode or ad blocking, are saved in the record. The web app asks for them each time its window comes into use.
- The others, such as the name, icon and permissions, are part of the APK. They need a rebuild.
- A change made in the web app's Quick Settings applies there at once and is sent back to the record.

**A web app in a window of Shrimpl's (both versions)**
- Nothing is built or installed. `DirectApps` saves the record, which names the backend and a random key, under which the site's data is kept.
- All these windows run in one process of their own, `:sites`, so that a site that crashes leaves Shrimpl and its builds alone. That process reads records. Only Shrimpl's main process writes them.
- When that process ends with windows open, Shrimpl offers to open them again.

**Installing an app through a plugin**
1. `Plugins` finds the plugin apps, and connects only to one the user allowed, after a look at its certificate.
2. `PluginBuilder` sends one app at a time, with its settings, icon and files, and asks how it goes.
3. The plugin builds the app. What Android asks opens from Shrimpl's window.
4. Shrimpl looks on the device for the app and its certificate, then saves the record.

**After Shrimpl was reinstalled:** its records are gone, but each web app carries its own settings. Shrimpl reads them back from the installed apps.

## Where things are kept

| What | Where |
|---|---|
| A record for each web app, with its images | Shrimpl's private files, `webapps/<app ID>/` |
| Block lists | Shrimpl's private files, `adblock/` |
| Builds under way | Storage that is never backed up, `work/` |
| The signing key | An encrypted file in storage that is never backed up. The key to its password stays in the Android Keystore. |
| Cookies and sign-ins of an installed web app | In that app alone, never in Shrimpl |
| Cookies and sign-ins of a site in a window of Shrimpl's | A WebView profile of its own in Shrimpl, named by the app's key |
| Which windows were open, and those offered to be opened again, with the addresses of their pages | Storage that is never backed up, `open-windows/`, and the settings file `closed-windows` |
| The keys of removed web apps whose data is still to go | Storage that is never backed up, `removed-sites/` |
| What each window keeps for itself, such as its zoom and what the site was allowed | Settings files named by the app's key |
| Which plugins the user allowed, what they said last, and the name each gives a site | Storage that is never backed up, `plugins.json` |
| A plugin's own work, and the APK builder app's signing key | In that app alone, in storage that is never backed up, `shrimpl-plugin/work/` and `signing/` |
| Shrimpl's own settings | A settings file of Shrimpl's |

## Boundaries that must hold

- **Pages don't know what makes an app.** They reach it only through the `Backend` interface (R4.6). For the builder `scripts/check_rules.sh` checks this.
- **The Play version holds nothing of the builder.** `scripts/check_play_bundle.py` checks the finished release (R12.8).
- **`:core` and `:core-apk` never use Android** (R4.2).
- **The template has no native code** and runs on both processor types (R0).
- **A web app gets answers only about itself.** `AppOptionsProvider` checks its package and signature (R11.9).
- **Sites that share an app don't share data.** Each has its own WebView profile (T1.4).
- **Shrimpl and a plugin don't trust each other's words.** Each checks the other's package and certificate as Android gives them (R17.5, R17.7). What the device
  has installed is read from the device (R17.8).
- **No plugin code runs inside Shrimpl.** A plugin describes its settings, and Shrimpl draws them (R17.6).

## What the plugin plan changes

- **Now:** plugins that make apps. The first is the APK builder for the Play version, a thin app around `:apk-builder` in a repository of its own that has
  this one as a submodule.
- **Next:** plugins that add something to a web app's menu, a guide and an example for authors, and the library where others can get it.
- **Later:** plugins that work alongside one site, and possibly one that shows sites with Firefox's engine.
