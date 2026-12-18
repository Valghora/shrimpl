---
name: android-store-distribution
description: How to structure, build and release one Android app across Google Play, Obtainium (GitHub releases) and F-Droid (reproducible builds) - Gradle store flavors instead of store branches, one signing key for every store, Play policy triage, F-Droid recipes and reproducibility checks, and release gates. Use it when setting up, auditing or changing distribution in a project that ships, or plans to ship, through two or more of these channels, including a task inside such a project that names only one store (an F-Droid recipe or merge request, a Play policy split, a reproducible-build regression, an in-app updater, Android developer verification). Don't use it for an app that ships only on Play, for Gradle or R8 errors unrelated to reproducibility, or for Play Console account administration.
---

# Android store distribution: Play, Obtainium and F-Droid

One codebase, one version line, three ways to install. The method below keeps the stores from pulling
the code apart: what differs between stores is decided at build time by a product flavor, every store
gets an app signed with the same key, and every release is checked against what each store expects
before it ships, not after a store rejects it.

## The model

| Channel | What it installs | Who signs it | How it learns of a release |
|---|---|---|---|
| GitHub releases | the `standard` APK attached to a `v<version>` release | you (release key, in CI) | the release itself |
| Obtainium | that same GitHub APK | you | polls GitHub releases (skips pre-releases by default) |
| F-Droid | its own build from source, which must match the GitHub APK byte for byte apart from the signature; it then ships **your** signed APK (reproducible builds) | you | `checkupdates` finds every tag matching the recipe's pattern, pre-release or not |
| Google Play | the `play` app bundle (AAB) | Google, with **your** key uploaded to Play App Signing | you upload it to a track |

Three consequences drive everything else:

1. **GitHub, Obtainium and F-Droid get one binary.** Reproducible builds only work if F-Droid builds
   exactly what you publish, so they share the `standard` flavor. Anything F-Droid can't accept has to
   leave `standard` (or be made acceptable), not be patched out by the recipe. When that's impossible,
   see "When to deviate from this model".
2. **Same application ID, same signing key everywhere.** Then a user can update a Play install from
   F-Droid and the other way round, and never has to uninstall, which would delete the app's data
   (accounts, settings, any keys the app keeps). Play enrolls new apps in Google-generated keys by
   default, so using your own key is a step you take before the first open testing or production
   release (`references/play.md`, "Signing"). When the keys can't be the same, read
   `references/flavors.md`, "Version codes and application IDs", before choosing IDs.
3. **Play gets its own flavor for two things only:** removing what Play's policies forbid (typically a
   self-updater, a restricted permission or a privileged install path), and holding proprietary Play
   SDKs (Billing, In-App Review, Integrity) that F-Droid forbids in `standard`. Keep the difference
   between `play` and `standard` as small as possible.

## Flavors, not branches, not runtime flags

Decide store differences with a Gradle `store` flavor dimension (`standard`, `play`), with the
store-specific code in flavor source sets. Read `references/flavors.md` for the Gradle and code
patterns before writing any.

- **Not store branches.** Every change would be merged two or three times, conflicts pile up, and the
  spec, docs and tests drift per branch. F-Droid would also have to build from a branch, so a tag on
  the main line would no longer describe what it ships.
- **Not runtime flags alone** for anything a store's policy is about. The Play reviewer and its
  automated checks read the manifest and the code; a self-updater hidden behind `if (!isPlay)` is
  still in the bundle, its permission is still declared, and R8 can't remove code behind a value it
  doesn't know at build time. Runtime flags are fine for things no store cares about (an experiment,
  a server-side switch).
- **Compile-time constants are fine** (`BuildConfig.STORE_UPDATES`), because R8 then deletes the dead
  branch. Prefer an interface in `main` with one implementation per flavor, so the Play source set
  never contains the forbidden code at all.

Keep a **store feature matrix** in the repository (for example `docs/STORES.md`): one row per feature
that differs, with which flavor has it, why, and the policy that forces it. Update it in the same
commit as the code. It is what an agent reads before touching a store-specific feature, and what you
paste into a Play policy declaration.

## When to deviate from this model

- **`standard` can't be fully free software** (an optional proprietary push service, Cast or maps SDK
  that GitHub users should keep): add a third `fdroid` flavor without it. Attach both APKs to each
  GitHub release with distinct names, point F-Droid's `Binaries` at the `fdroid` APK, and give
  Obtainium users an APK filter (README, or an Obtainium link with the filter in it).
- **The app is already signed with F-Droid's key, or with a Google-generated Play key:** that lineage
  can't be switched to your key without breaking updates; see `references/flavors.md`, section 7.
- **Large native libraries (NDK, Rust, Flutter):** Play takes one AAB, while F-Droid expects per-ABI
  builds (several `Builds` entries with `VercodeOperation`), the same NDK and flags, and consistent
  16 KB page alignment. Plan the version-code scheme for ABI splits before the first release.
- **Billing or integrity checks:** Play Billing goes in `playImplementation`, with Play's payment rules
  applying only to `play`; a server-side Play Integrity check needs a path that works for `standard`
  installs.
- **Waiting out F-Droid's inclusion period:** IzzyOnDroid's repository publishes your signed GitHub APK
  with the same Fastlane metadata and similar free-software rules, and is a common way to reach F-Droid
  client users sooner.
- **Accrescent, Wear OS, Android TV:** separate packaging, tracks and target API rules; check each
  before assuming the phone flavor carries over.

## Workflows

### A. Setting up a project (or auditing an existing one)

Work through these in order; for an audit, report each as done, missing or wrong, with the file and
line.

1. **Versions.** One `versionName` and one monotonically increasing `versionCode`, stored in a file
   F-Droid's `checkupdates` can read with a regex (`gradle.properties` works well), and the build
   fails if the two disagree. Tags are `v<versionName>`.
2. **Flavors.** A `store` dimension with `standard` and `play` (only `standard` until Play is in
   reach). Both flavors build, lint and test in CI, green on the exact commit, before each merge
   (`references/github-obtainium.md`, "Pipeline layout").
3. **Signing.** One release key, kept as a CI secret (base64 keystore plus passwords as separate
   secrets), never in the repository or chat. The release build type has no silent fallback to the
   debug key (`references/fdroid.md`, "Making the recipe boring"). Debug builds get an
   `applicationIdSuffix` so they install beside a release.
4. **Reproducibility.** Release builds are deterministic (`references/fdroid.md`, "Reproducibility:
   causes and fixes"). Local release builds are unsigned (step 3), so before the first F-Droid
   submission build twice from clean and either compare the two unsigned APKs with
   `<skill_dir>/scripts/compare_apks.py`, or sign one with a throwaway key and run
   `apksigcopier compare --unsigned <signed.apk> <unsigned.apk>`.
5. **The APK's signing block** holds only signatures: `dependenciesInfo { includeInApk = false;
   includeInBundle = true }` (Play reads it from bundles; F-Droid's scanner rejects it in an APK).
   AGP writes that block only when it signs, so check a **signed** APK (the CI release build, or a
   local one signed with a throwaway key) with `<skill_dir>/scripts/check_signing_blocks.py`.
6. **Free software only in `standard`.** No Google Play Services, Firebase, proprietary analytics,
   crash reporting or ads SDKs. Dependencies come from F-Droid's trusted Maven repositories
   (preferring Maven Central and Google's) or are built from source. Play-only libraries go in
   `playImplementation`.
7. **Store metadata** lives once, in `fastlane/metadata/android/<locale>/`, with `en-US` present
   (title, short and full description, icon, screenshots, and `changelogs/<versionCode>.txt`: plain
   text, under 500 bytes, since some tools count bytes, not characters). F-Droid reads it from the
   repository; Play can be fed the same files by fastlane `supply` or an upload action. If the project
   also keeps a `CHANGELOG.md`, each release's Fastlane changelog is a summary of its section there,
   and the release workflow checks that both exist.
8. **Release workflow and gates:** `references/github-obtainium.md`.
9. **Docs.** The store feature matrix; a `docs/fdroid/` folder with a commented copy of the recipe and
   how to test it; Play policy declaration texts once they exist.

### B. Changing a feature: does a store care?

Before writing the code, check whether the change touches anything a store polices:

- installing, updating or deleting packages; downloading or loading code (APK, dex, JAR, `.so`,
  scripts run outside a WebView); self-update;
- a restricted or sensitive permission (install packages, all-files access, query all packages,
  accessibility service, SMS or call log, location, photos and videos, exact alarms, full-screen
  intents, foreground service types, VPN service, local network); see `references/play.md`, "Policy
  triage";
- privileged paths that bypass the user (root, ADB-shell services such as Shizuku-like APIs);
- a new dependency (licence, which repository it comes from, native code, tracking);
- network calls the user didn't ask for, ads, tracking, or anything that blocks other apps' ads;
- the build itself: R8 or AGP version, Gradle plugins, code generation, timestamps, file order.

If it does: decide per flavor, record it in the feature matrix, and if it changes the build, run the
reproducibility check before merging. When unsure whether Play allows something, read the current
policy page rather than relying on memory; the policies change several times a year.

### C. Before every release

1. Both flavors build, lint and test.
2. The `standard` release APK is reproducible (`apksigcopier compare` against a second clean build, or
   the F-Droid check in `references/fdroid.md`, "CI check in your own repository") and its signing
   block holds only signatures.
3. The F-Droid recipe in the repository still applies to this commit (every `sed` it runs still
   matches; better, it runs none), and srclib tags match the dependency versions.
4. The changelog files exist (Workflow A, step 7).
5. Know how each channel treats the tag you're about to push:
   - A build meant only for F-Droid (an onboarding build before the app is listed, or a build-only
     fix so F-Droid's build matches) can be a GitHub **pre-release** tagged `v<versionName>`:
     Obtainium and a `releases/latest` updater skip it, and F-Droid builds it and, once the app is
     listed, ships it to F-Droid users.
   - A build that **no** user should get (a test build, a release candidate) needs a tag the recipe's
     `UpdateCheckMode` pattern excludes, such as `v1.2.1-rc1` with `Tags ^v[0-9.]+$`, as well as being
     a pre-release.
   - A maintenance release of an older line (a 1.x fix after 2.0) must not be marked as the latest
     release on GitHub.

Onboarding to a store follows its reference file end to end (table at the end).

## Google's developer verification (all channels)

Google is rolling out mandatory developer and package registration for apps installed on certified
Android devices, including apps from outside Play, across installation sources during 2026 and 2027
(ADB installs are exempt). Read `references/developer-verification.md` for the rollout as last
checked, and Google's own pages for the current state. What it changes for repository work:

- Keep the release signing key safe: registering the package, and later proving you own it, depend on
  it.
- Prefer reproducible F-Droid builds: F-Droid then ships your signed APK, so your registration covers
  F-Droid installs too.
- Keep the number of application IDs down: each one is registered separately.
- If the app installs other apps, check Google's guidance for distributors and installers before
  shipping.

## Tools and scripts

`<skill_dir>` is this skill's folder (here `.claude/skills/android-store-distribution`); its scripts
are not the project's `scripts/`, which may hold a stricter version of the same check.

- `apksigcopier compare --unsigned <signed.apk> <unsigned.apk>` (or two signed APKs without
  `--unsigned`): the reproducibility check F-Droid itself relies on. Install it with
  `pip install apksigcopier`; it needs `apksigner` (from the Android build-tools) on the `PATH`.
  fdroidserver contains its own copy as a module, not as this command.
- `<skill_dir>/scripts/compare_apks.py <a.apk> <b.apk>`: when apksigcopier fails, shows what differs (zip
  entries, with hints about the usual causes). A quick check for v2/v3-signed APKs; not a substitute
  for apksigcopier with v1-signed APKs.
- `<skill_dir>/scripts/check_signing_blocks.py <apk>...`: fails if an APK's signing block holds anything but
  signatures and padding (for example AGP's encrypted dependency metadata, which F-Droid rejects).

## References

| Read | When |
|---|---|
| `references/flavors.md` | writing or reviewing flavor setup, store-specific code, manifests, dependencies, tests, application IDs |
| `references/fdroid.md` | onboarding to F-Droid: the inclusion policy, the recipe, reproducible builds, local testing, the merge request, a CI check |
| `references/play.md` | onboarding to Play: signing, policy triage, in-app requirements, uploads, tasks for the developer |
| `references/github-obtainium.md` | which CI checks run when (pipeline layout), the release workflow, GitHub release assets, Obtainium, in-app updaters, CI safety |
| `references/developer-verification.md` | Google's developer verification: rollout, exemptions, what it means for installs |
