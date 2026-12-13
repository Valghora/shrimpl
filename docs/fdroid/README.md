# F-Droid

Shrimpl's F-Droid listing comes from `fastlane/metadata/android/en-US/` in this repository; its build
recipe lives in F-Droid's own repository, fdroiddata on GitLab. `com.valghora.shrimpl.yml` and
`srclibs/SheveryAPI.yml` here are drafts of those two files. They pass `fdroid lint`, `fdroid
checkupdates` and a local `fdroid build` of v1.2.5 (fdroidserver 2.4.6, see Testing locally).

## Submitting

1. Fork fdroiddata on GitLab and copy the two drafts to `metadata/com.valghora.shrimpl.yml` and
   `srclibs/SheveryAPI.yml` there.
2. Run `fdroid lint com.valghora.shrimpl` and `fdroid build -v -l com.valghora.shrimpl` (fdroidserver),
   and fix what they report.
3. Open a merge request to fdroiddata. A Request For Packaging issue is the alternative, where F-Droid's
   volunteers write the recipe.
4. Once Shrimpl is listed, add F-Droid's badge to the README, between the GitHub and Obtainium badges:
   `https://f-droid.org/badge/get-it-on.png`, linking to `https://f-droid.org/packages/com.valghora.shrimpl/`,
   with the alt text "Get it on F-Droid" and `height="60"` like the others.

## Testing locally

fdroidserver runs from a copy of fdroiddata's layout: `config.yml` with `sdk_path`, `java_paths` (21) and
`gradle` set to gradlew-fdroid (gitlab.com/fdroid/gradlew-fdroid), fdroiddata's `config/` directory
(`fdroid lint` checks categories against it), and the two drafts in `metadata/` and `srclibs/`. Then
`fdroid lint`, `fdroid checkupdates --allow-dirty` and `fdroid build -v -l` with the package name, from
that directory. The build writes the unsigned APK to `unsigned/`.

## Open items

- **First build.** F-Droid reads the listing from the tag it builds, so the first build is `v1.2.5`
  (code 125), the first release with `fastlane/`; the draft builds that tag.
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
- **Signing.** F-Droid signs its build with its own key, so it can't update a release installed from
  GitHub, or the other way round. Reproducible builds would let F-Droid ship the APK signed with the
  release key instead. The local build of v1.2.5 matched the published APK in every file but one: the
  bundled template, debug-signed in ours and unsigned in F-Droid's (its contents matched). From 1.2.6
  the template is unsigned in every build (R8.1), which closes that gap.
- **Committed binaries.** F-Droid removes `gradle/wrapper/gradle-wrapper.jar` itself, and its scanner
  doesn't flag `shrimpl/debug.keystore`, so the recipe needs no `scanignore`.
