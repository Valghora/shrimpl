# F-Droid

Shrimpl's F-Droid listing comes from `fastlane/metadata/android/en-US/` in this repository; its build
recipe lives in F-Droid's own repository, fdroiddata on GitLab. `com.valghora.shrimpl.yml` and
`srclibs/SheveryAPI.yml` here are drafts of those two files. Nothing here has been run through
fdroidserver yet.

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

## Open items

- **First build.** F-Droid reads the listing from the tag it builds, and no release tag has
  `fastlane/` yet, so the first build is the next release; the draft's 1.2.2 (code 122) is a placeholder
  for it.
- **Shevery-API.** It is published only on its own GitHub-hosted Maven repository, which F-Droid
  doesn't allow, so the recipe builds it from source as a srclib, at the tag that matches the version
  in `gradle/libs.versions.toml`, and publishes it to mavenLocal. Bump the srclib tag whenever that
  version changes. Shevery publishing to Maven Central would remove all of this; its build already has
  an OSSRH repository configured.
- **Update checks.** F-Droid's checkupdates can't run the build that computes the version code, so it
  reads `shrimpl.appVersionCode` and `shrimpl.appVersion` from `gradle.properties` (`UpdateCheckData`);
  the build fails when they disagree (R11.8). With that, each new `v<version>` tag is built on its own.
- **Toolchain.** F-Droid's buildserver must have what both builds use: AGP 9.5.3, Gradle 9.9.4, Kotlin
  2.5.0 and SDK platform 37.2 for Shrimpl, and AGP 9.4.0-alpha07 with Gradle 9.7.0-rc-2 for Shevery-API.
  New releases of these reach the buildserver late, which can hold the build back.
- **Signing.** F-Droid signs its build with its own key, so it can't update a release installed from
  GitHub, or the other way round. Reproducible builds would let F-Droid ship the APK signed with the
  release key instead.
- **Committed binaries.** `gradle/wrapper/gradle-wrapper.jar` is handled by F-Droid; if its scanner
  flags `shrimpl/debug.keystore`, add a `scanignore` entry for it (the release build doesn't use it).
