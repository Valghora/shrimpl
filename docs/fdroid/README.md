# F-Droid

Shrimpl's F-Droid listing comes from `fastlane/metadata/android/en-US/` in this repository; its build
recipe lives in F-Droid's own repository, fdroiddata on GitLab. `com.valghora.shrimpl.yml` and
`srclibs/SheveryAPI.yml` here are drafts of those two files. They pass `fdroid lint`, `fdroid
checkupdates` and a local `fdroid build` of v1.2.5 (fdroidserver 2.4.6, see Testing locally).

## Submitting

Submit with the first release that builds reproducibly, 1.2.6 or later (Signing, below), and once the
repository has been public for six months, around 24 April 2027: fdroiddata's merge request checklist
asks for both.

1. Point the draft at that release: its version, code and full commit hash (fdroiddata wants the hash,
   not the tag), and add the reproducible build fields (Signing, below). Drop the template `sed`.
2. Fork fdroiddata on GitLab and copy the two drafts to `metadata/com.valghora.shrimpl.yml` and
   `srclibs/SheveryAPI.yml` there, without the comments: fdroiddata's pipeline fails a file that
   `fdroid rewritemeta` would change, and it removes comments, so their notes go in the merge
   request's description instead.
3. Run `fdroid lint`, `fdroid rewritemeta` and `fdroid build -v -l` with the package name (Testing
   locally), and fix what they report; `rewritemeta` must leave both files unchanged.
4. Open a merge request to fdroiddata titled "New app: Shrimpl", from a public fork, and fill in its
   template's checklist. Explain the srclib there: fdroiddata prefers a git submodule in the app's own
   repository, but Shevery-API is a library from a Maven repository F-Droid doesn't allow (Shevery-API,
   below), and a submodule would change how Shrimpl's own build gets it. If GitLab asks for a phone
   number or a card before running the pipeline, don't give one; say so in the merge request and
   F-Droid starts it.
5. Once Shrimpl is listed, add F-Droid's badge to the README, between the GitHub and Obtainium badges:
   `https://f-droid.org/badge/get-it-on.png`, linking to `https://f-droid.org/packages/com.valghora.shrimpl/`,
   with the alt text "Get it on F-Droid" and `height="60"` like the others.

## Testing locally

fdroidserver runs from a copy of fdroiddata's layout: `config.yml` with `sdk_path`, `java_paths` (21) and
`gradle` set to gradlew-fdroid (gitlab.com/fdroid/gradlew-fdroid), fdroiddata's `config/` directory
(`fdroid lint` checks categories against it), and the two drafts in `metadata/` and `srclibs/`. Then
`fdroid lint`, `fdroid checkupdates --allow-dirty` and `fdroid build -v -l` with the package name, from
that directory. The build writes the unsigned APK to `unsigned/`.

## Open items

- **First build.** F-Droid reads the listing from the tag it builds, so the build must be a release
  with `fastlane/` (from `v1.2.5`). The draft builds `v1.2.5`, which passed the local test; the
  submission builds the first reproducible release instead (Submitting).
- **Shevery-API.** It is published only on its own GitHub-hosted Maven repository, which F-Droid
  doesn't allow, so the recipe builds it from source as a srclib, at the tag that matches the version
  in `gradle/libs.versions.toml`, and publishes it to mavenLocal. Bump the srclib tag whenever that
  version changes. Shevery publishing to Maven Central would remove all of this; its build already has
  an OSSRH repository configured.
- **Update checks.** F-Droid's checkupdates can't run the build that computes the version code, so it
  reads `shrimpl.appVersionCode` and `shrimpl.appVersion` from `gradle.properties` (`UpdateCheckData`);
  the build fails when they disagree (R11.8). With that, each new `v<version>` tag is built on its own.
- **Toolchain.** F-Droid's buildserver must have what both builds use: AGP 9.5.3, Gradle 9.9.4, Kotlin
  2.5.0 and SDK platform 37.2 for Shrimpl, and AGP 9.4.0-alpha07 for Shevery-API. Shevery's wrapper pins
  Gradle 9.7.0-rc-2, for which gradlew-fdroid has no checksum, so the recipe builds it with 9.9.4; keep
  that version in step with Shrimpl's wrapper. New releases reach the buildserver late, which can hold
  the build back.
- **What the recipe changes.** In v1.2.5 the template was debug-signed, and F-Droid removes every
  signing config, so its APK came out as `template-release-unsigned.apk`; the recipe points
  `bundleReleaseTemplate` at that name. From 1.2.6 the template is unsigned in every build (R8.1) and
  that `sed` matches nothing; drop it once the recipe builds 1.2.6 or later.
  Shevery's `server-shared` module needs a Gradle plugin that isn't on Google's or Maven Central's
  repositories, and nothing Shrimpl uses depends on it, so the recipe leaves it out.
- **Signing.** Shrimpl goes in with reproducible builds, so F-Droid ships the GitHub release's APK,
  signed with the release key, and an install from F-Droid, GitHub or Obtainium updates from any of
  them. This can only be chosen at the first build: an app added without it stays signed with F-Droid's
  own key for good. The recipe then names the release APK and the release certificate:
  `Binaries: https://github.com/Valghora/shrimpl/releases/download/v%v/shrimpl-%v.apk` and
  `AllowedAPKSigningKeys: 56737529a5fbc77239cbe9ae2e4d35055af9224a57b09e266dec331d402873dd` (the
  SHA-256 of the release certificate, CN=Shrimpl). F-Droid builds the same commit, copies the release's
  signature onto its build, and publishes it only if they match. The local build of v1.2.5 matched the
  published APK in every file but the bundled template, debug-signed in ours and unsigned in F-Droid's
  (its contents matched); from 1.2.6 the template is unsigned in every build (R8.1). Confirm with a
  local `fdroid build` against the release before submitting.
- **Committed binaries.** F-Droid removes `gradle/wrapper/gradle-wrapper.jar` itself, and its scanner
  doesn't flag `shrimpl/debug.keystore`, so the recipe needs no `scanignore`.
