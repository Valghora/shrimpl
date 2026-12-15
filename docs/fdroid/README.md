# F-Droid

Shrimpl's F-Droid listing comes from `fastlane/metadata/android/en-US/` in this repository; its build
recipe lives in F-Droid's own repository, fdroiddata on GitLab. `com.valghora.shrimpl.yml` and
`srclibs/SheveryAPI.yml` here are copies of those two files, with comments that fdroiddata's copies
don't have.

## Status

Submitted to fdroiddata as merge request fdroid/fdroiddata!62141
(https://gitlab.com/fdroid/fdroiddata/-/merge_requests/62141), from the public fork
`Valghora/fdroiddata`, branch `com.valghora.shrimpl`. It builds v1.2.8 with reproducible builds
(Signing, below); a local `fdroid build` of it matched the published v1.2.8 APK, and `fdroid lint`
and the scanner passed (fdroidserver 2.4.6, see Testing locally). v1.2.8 changes only how the APK is
built, so it was published as a pre-release, which Shrimpl's update check and Obtainium don't offer.

- **Inclusion policy.** F-Droid's Inclusion Policy asks for six months of public development (as of
  December 2026; the period has changed before). The repository became public on 24 October 2026, so
  it meets that on 24 April 2027; the merge request says the policy isn't met yet and offers to wait.
- **Pipeline.** GitLab created the fork's pipelines with no jobs, as it does for an account not
  verified for shared runners. Following fdroiddata's template, no phone number or card was given, and
  a note on the merge request asks F-Droid to trigger the pipeline.
- **Once Shrimpl is listed,** add F-Droid's badge to the README, between the GitHub and Obtainium
  badges: `https://f-droid.org/badge/get-it-on.png`, linking to
  `https://f-droid.org/packages/com.valghora.shrimpl/`, with the alt text "Get it on F-Droid" and
  `height="60"` like the others.

## Changing the recipe

A change to the recipe goes to fdroiddata as a merge request from the fork, and into the copy here in
the same branch of this repository.

1. Edit the copy here, then copy it to the fork without the comments (`grep -v '^[[:space:]]*#'`):
   fdroiddata's pipeline fails a file that `fdroid rewritemeta` would change, and it removes comments.
   Without its comments the copy here is exactly what rewritemeta writes, line wrapping included; the
   F-Droid workflow checks that.
2. Run `fdroid lint`, `fdroid rewritemeta` and `fdroid build -v -l` with the package name (Testing
   locally); `rewritemeta` must leave both files unchanged.
3. Keep `commit` a full hash, not a tag: fdroiddata asks for it.

New releases need no change, with one exception: F-Droid's update check finds each `v<version>` tag
and adds its build (Update checks, below), copied from the last build entry. From 1.3.1 Shrimpl has a
build for each store (R12.8), so the first build entry for 1.3.1 or later needs `gradle:` set to
`standard` instead of `yes`, which would build every flavor; the entries copied from it keep that.

## The F-Droid workflow

`.github/workflows/fdroid.yml` (R12.7), run by hand, does what fdroiddata's CI does with the recipe,
for the commit it runs on: `fdroid lint`, `fdroid rewritemeta` (no changes allowed), and
`fdroid build` in F-Droid's build image, with the last build entry moved to this commit and version
and without `Binaries`. It then checks F-Droid's APK with `fdroid scanner` and compares it with our
release APK, built as the Release workflow builds it but signed with a key made for the run, using
`apksigcopier compare --unsigned`: F-Droid publishes our signed APK only when that holds. The moved
build entry builds the `standard` flavor (`gradle:` set to `standard`, R12.8), as the next one in
fdroiddata must. It also fails when a recipe line that edits this repository's files would stop
matching. Run it on a branch that changes Gradle files, dependency versions or the recipe, and on `develop` before a release
(R12.5). On a failure, the `fdroid-build` artifact holds both APKs and the build log;
`.claude/skills/android-store-distribution/scripts/compare_apks.py` lists what differs.

## Testing locally

`fdroid rewritemeta` wraps long lines the way its ruamel.yaml version does, and fdroiddata's CI uses
Debian's (0.18.10, as F-Droid's build image has it); a newer one wraps differently and isn't a
guide. In a virtual environment for fdroidserver, install `ruamel.yaml==0.18.10`.

fdroidserver runs from a copy of fdroiddata's layout: `config.yml` with `sdk_path`, `java_paths` (21) and
`gradle` set to gradlew-fdroid (gitlab.com/fdroid/gradlew-fdroid), fdroiddata's `config/` directory
(`fdroid lint` checks categories against it), and the two files in `metadata/` and `srclibs/`. Then
`fdroid lint`, `fdroid checkupdates --allow-dirty` and `fdroid build -v -l` with the package name, from
that directory. The build writes the unsigned APK to `unsigned/`; with `Binaries` set, it also
downloads the release APK and compares the two.

## Notes

- **Signing.** Shrimpl goes in with reproducible builds, so F-Droid ships the GitHub release's APK,
  signed with the release key, and an install from F-Droid, GitHub or Obtainium updates from any of
  them. This can only be chosen at the first build: an app added without it stays signed with F-Droid's
  own key for good. The recipe names the release APK and the release certificate:
  `Binaries: https://github.com/Valghora/shrimpl/releases/download/v%v/shrimpl-%v.apk` and
  `AllowedAPKSigningKeys: 56737529a5fbc77239cbe9ae2e4d35055af9224a57b09e266dec331d402873dd` (the
  SHA-256 of the release certificate, CN=Shrimpl). F-Droid builds the same commit, copies the release's
  signature onto its build, and publishes it only if they match, so a release that doesn't build
  reproducibly doesn't reach F-Droid. The bundled template is unsigned (R8.1) so that it is the same
  in every build.
- **Shevery-API.** It is published only on its own GitHub-hosted Maven repository, which F-Droid
  doesn't allow, so the recipe builds it from source as a srclib, at the tag that matches the version
  in `gradle/libs.versions.toml`, and publishes it to mavenLocal. Bump the srclib tag whenever that
  version changes. fdroiddata prefers a git submodule in the app's own repository; the merge request
  explains why Shrimpl uses a srclib. Shevery publishing to Maven Central would remove all of this; its
  build already has an OSSRH repository configured.
- **What the recipe changes.** Shevery's `demo`, `rish` (native code) and `server-shared` modules are
  left out: `server-shared` needs a Gradle plugin that isn't on Google's or Maven Central's
  repositories, and nothing Shrimpl uses depends on any of them. In Shrimpl's own files the recipe
  changes one thing: `settings.gradle.kts` gets Shevery from mavenLocal instead of its GitHub
  repository. That can't move into the build behind a switch, since F-Droid's scanner rejects any
  build file that names a repository outside its list, whether the build uses it or not; Google's
  Maven Central mirror is on that list, so the recipe leaves it. The recipe also deletes the release
  `signingConfig` line, which in v1.2.8 fell back to the debug key; later versions build unsigned
  without a release key (R12.3), so in them the line matches nothing, and `shrimpl/build.gradle.kts`
  keeps it that way. The build entry for the next release can leave that line out; v1.2.8's needs
  it. F-Droid's build of v1.2.7 didn't match the
  release, as R8 9.5.29 gave either of two outputs; 1.2.8 builds with an R8 that doesn't
  (docs/BUILD_NOTES.md, "R8").
- **Update checks.** F-Droid's checkupdates can't run the build that computes the version code, so it
  reads `shrimpl.appVersionCode` and `shrimpl.appVersion` from `gradle.properties` (`UpdateCheckData`);
  the build fails when they disagree (R11.8). With that, each new `v<version>` tag is built on its own.
- **Toolchain.** F-Droid's buildserver must have what both builds use: AGP 9.5.3, Gradle 9.9.4, Kotlin
  2.5.0 and SDK platform 37.2 for Shrimpl, and AGP 9.4.0-alpha07 for Shevery-API. Shevery's wrapper pins
  Gradle 9.7.0-rc-2, for which gradlew-fdroid has no checksum, so the recipe builds it with 9.9.4; keep
  that version in step with Shrimpl's wrapper. New releases reach the buildserver late, which can hold
  the build back.
- **Committed binaries.** F-Droid removes `gradle/wrapper/gradle-wrapper.jar` itself, and its scanner
  doesn't flag `shrimpl/debug.keystore`, so the recipe needs no `scanignore`.
