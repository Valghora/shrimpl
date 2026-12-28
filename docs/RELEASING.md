# Releasing

A merge into `main` is a release (R12.5), and happens only when the owner says so. "Merge into main"
always means a release: if the version on develop is already released and the merge changes more than
documentation, ask first. Nobody pushes tags: the Release workflow makes them (cloud agent sessions
can't push them; docs/BUILD_NOTES.md, "CI decisions").

## Steps

1. On develop, rename `## Unreleased` in `CHANGELOG.md` to `## <version>` (`shrimpl.appVersion`): that
   section is the release's notes (R12.6), and the Release workflow fails without it. Add its summary,
   at most 500 characters, as `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for
   F-Droid (docs/fdroid/README.md).
2. Settle the design standard (the ui-design-standard skill, "Keeping it up to date"):
   - Give the owner a short list of the Derived rules added since the last release, each with a recommendation to keep,
     change or drop it, and write down what they decide. Without any, say so. They are in
     `git diff origin/main -- .claude/skills/ui-design-standard docs/DESIGN.md | grep -i '^+.*derived'`.
   - Run the skill's review checklist on every screen the release changes
     (`git diff --stat origin/main -- shrimpl/src/main/java/com/valghora/shrimpl/ui template/src/main webapp-runtime/src/main`). What doesn't follow
     is fixed, or gets a row under "Where the code doesn't follow yet" in `docs/DESIGN.md`.
3. Dispatch the Android, the Emulator and the F-Droid workflow on `develop` (pushes never run CI):

   ```bash
   gh api -X POST repos/Valghora/shrimpl/actions/workflows/android.yml/dispatches -f ref=develop
   gh api -X POST repos/Valghora/shrimpl/actions/workflows/emulator.yml/dispatches -f ref=develop
   gh api -X POST repos/Valghora/shrimpl/actions/workflows/fdroid.yml/dispatches -f ref=develop
   ```

   `docs/TESTING.md` says how to read a failure.
   Until a version is published on Google Play, set `shrimpl.playSince` in `gradle.properties` to this one: that build's
   Changelog starts there (R14.7).
   Also run every shared test on the Google Play build, which these workflows and the Verify list don't do
   (docs/TESTING.md, "Robolectric"): `./gradlew :shrimpl:testPlayDebugUnitTest -Pshrimpl.allPlayTests=true`.
4. Merge `develop` into `main` only with the Android, the Emulator and the F-Droid workflow green on
   develop's last commit, the Emulator one with `tests` left empty (the whole suite). Main takes
   changes only through a pull request with the Build check passing, so open one from `develop` once
   those runs pass (`gh api repos/Valghora/shrimpl/pulls -f head=develop -f base=main ...`): the check
   looks them up by develop's files, and so does the Release workflow. Merge it with a merge commit.
5. Until F-Droid builds Shrimpl as it is published, the merge publishes nothing on its own: once the
   owner says to publish, dispatch the Release workflow (R12.6) on main
   (`gh api -X POST repos/Valghora/shrimpl/actions/workflows/release.yml/dispatches -f ref=main`; add
   `-f 'inputs[prerelease]=true'` for one offered only to users who turned on Pre-release builds, R14.8). It tags the merge
   `v<version>` (`shrimpl.appVersion`) and publishes it; check that it published.
6. Until Shrimpl is listed on F-Droid, move the open fdroiddata merge request to the release, right
   after the Release workflow publishes it, without asking first (the owner's standing instruction)
   (docs/fdroid/README.md, "Status" and "Changing the recipe"): in `docs/fdroid/com.valghora.shrimpl.yml`
   on a branch from develop, set the build entry's `versionName`, `versionCode` and `commit` (the full
   hash the tag `v<version>` points to) and `CurrentVersion` and `CurrentVersionCode`, update "Status",
   run the F-Droid workflow on the branch, then push the copy without comments to the fork's branch
   and merge the branch into develop. Once Shrimpl is listed, F-Droid's update check does this.

   The fork is on GitLab (`gitlab.com/Valghora/fdroiddata`, branch `com.valghora.shrimpl`), not
   GitHub: a cloud session's git and GitHub access don't reach it, but its GitLab connector does.
   Commit the recipe change there in one commit (`add_commit` with every edit as one action), since
   each commit starts a merge request pipeline.

## A release build without publishing

Only when the owner asks for one: `./gradlew :shrimpl:assembleStandardRelease
-Pshrimpl.signWithDebugKey=true` (without the property it is unsigned), then the R0 check on it
(`scripts/check_native_code.sh --both-abis`). A published release comes only from the Release workflow,
run by hand on main.
