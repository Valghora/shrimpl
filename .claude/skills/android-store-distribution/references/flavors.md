# Store flavors: Gradle and code patterns

## Contents
1. Gradle setup
2. Store-specific code: interface plus per-flavor implementation
3. Manifests: keeping out what Play mustn't see
4. Dependencies
5. Constants for the UI
6. Tests, lint and CI
7. Version codes and application IDs
8. Anti-patterns

## 1. Gradle setup

```kotlin
android {
    flavorDimensions += "store"
    productFlavors {
        create("standard") {
            dimension = "store"
            // GitHub, Obtainium and F-Droid: one binary, so F-Droid can reproduce it.
            buildConfigField("boolean", "STORE_UPDATES", "true")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "STORE_UPDATES", "false")
        }
    }
    buildFeatures { buildConfig = true }
}
```

- Variants become `standardDebug`, `standardRelease`, `playDebug`, `playRelease`; tasks become
  `assembleStandardRelease`, `bundlePlayRelease`, `testStandardDebugUnitTest` and so on. Update CI,
  scripts, docs and the F-Droid recipe in the same change. The recipe names the flavor in block style,
  which is what `fdroid rewritemeta` writes:

  ```yaml
      gradle:
        - standard
  ```

- Adding flavors to an app that is already on F-Droid changes the recipe: land it before F-Droid
  merges the app if you can, or send a recipe update with the first release that has them.
- Check that adding a flavor dimension doesn't change the `standard` release output beyond what you
  intended: build before and after and compare the two APKs (`apksigcopier compare`, then
  `<skill_dir>/scripts/compare_apks.py` to see what differs). A renamed output file is expected; different dex is
  worth understanding.
- If the project has other dimensions (for example `abi` or `tier`), every combination is a variant;
  keep the store dimension the only one if you can.

## 2. Store-specific code

Put an interface in `src/main`, and one implementation per flavor in `src/standard` and `src/play`
with the same fully qualified name, so `main` code never mentions a store:

```
src/main/java/.../update/Updates.kt          interface Updates { val available: Boolean; ... }
src/standard/java/.../update/StoreUpdates.kt object StoreUpdates : Updates { /* GitHub updater */ }
src/play/java/.../update/StoreUpdates.kt     object StoreUpdates : Updates { override val available = false; ... }
```

- The `play` implementation is a stub with no reference to the forbidden code, so the code isn't in
  the Play bundle at all, not merely unreachable.
- With dependency injection (Hilt, Dagger, Koin), a per-flavor module that binds the interface is often
  cleaner than same-named classes. Android Studio indexes only the active variant's source set, so
  refactors can miss the other flavor's copy; build both flavors after one.
- Workers, receivers and services that exist only for one store are declared in that flavor's
  manifest, not in `main`.
- Settings and screens that only make sense in one flavor read `available` (or a `BuildConfig`
  constant) and hide the whole row or screen; don't show a disabled control that can never be
  enabled.
- Keep the split small: if more than a few files differ, look for a seam you missed.

## 3. Manifests

Flavor manifests merge over `src/main/AndroidManifest.xml`. The cleanest way to keep something out of
Play is never to declare it in `main`: put the store-specific permission, `<queries>` entry or
component only in `src/standard/AndroidManifest.xml`.

When `main` or a library declares something the `play` flavor must not have, remove it in the Play
manifest with the merger's `tools:node="remove"`:

```xml
<!-- src/play/AndroidManifest.xml -->
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="com.example.permission.PRIVILEGED" tools:node="remove" />
</manifest>
```

Either way, check the merged result (`build/intermediates/merged_manifests/<variant>/`, or
`aapt2 dump badging` on the built APK), since a library can bring a permission back, and the
merger's support for `tools:node` differs between elements.

## 4. Dependencies

```kotlin
dependencies {
    implementation(libs.androidx.core)            // both
    "standardImplementation"(libs.privileged.api) // only standard
    "playImplementation"(libs.play.review)        // only play: proprietary, never in standard
}
```

- Proprietary Play libraries (In-App Review, In-App Updates, Integrity, Billing, Firebase) belong in
  `playImplementation` only; F-Droid's scanner rejects them in `standard`.
- A dependency only one flavor uses is a reason to check that its code doesn't compile into the other.

## 5. Constants for the UI

`BuildConfig.STORE_UPDATES` and similar constants are known at compile time, so R8 removes the branch
that can't run. Use them for small UI decisions; use the interface pattern for whole features.

## 6. Tests, lint and CI

- Run unit tests and lint for both flavors before each merge (`testStandardDebugUnitTest`,
  `testPlayDebugUnitTest`, `lintStandardRelease`, `lintPlayRelease`); shared code is tested once in
  `src/test`, flavor code in `src/testStandard` and `src/testPlay`.
- Add a test per flavor that pins what the flavor must not contain: for example that the merged Play
  manifest has no `REQUEST_INSTALL_PACKAGES`, or that the Play stub reports no updates. A future
  change that brings the code back then fails the build instead of a Play review.
- Instrumented tests can run on `standard` only, plus a smoke test of `play`.

## 7. Version codes and application IDs

- One `versionCode` sequence for both flavors. Play rejects a code it has seen; F-Droid and Obtainium
  need it to increase. Building `standard` and `play` from the same commit with the same code is fine.
- **Same `applicationId` for both flavors when Play uses your key** (the normal case, and the reason to
  upload your key to Play).
- **When the keys differ** (Play kept a Google-generated key, or F-Droid already signs the app with
  its own key), the builds can't update each other. Two trade-offs:
  1. Keep one `applicationId` and document that switching stores means backing up the app's data and
     reinstalling. Common when the app is already live, since a Play application ID can never change.
  2. Use distinct IDs, so both can be installed side by side without signature errors. Give `play` the
     new ID only if the app isn't on Play yet; for an app already on Play, give the non-Play flavor the
     new ID (for example a `.foss` suffix). Each ID is a separate app for Android developer
     verification, `assetlinks.json`, OAuth clients and API keys, and users can end up with two copies.

## 8. Anti-patterns

- `if (BuildConfig.FLAVOR == "play")` scattered through `main`: use the interface.
- The F-Droid recipe deleting code or permissions with `sed`: move it into a flavor.
- A long-lived `play` branch: use the flavor.
- Detecting the installer at runtime (`getInstallSourceInfo`) to decide what's allowed: fine for
  wording ("Updates come from F-Droid"), not for policy, because the code is still in the binary.
