# GitHub releases, Obtainium and the release workflow

## Contents
1. Release assets
2. Obtainium
3. An in-app updater
4. The release workflow
5. Pipeline layout

## 1. Release assets

- One release per version, tagged `v<versionName>` on the commit the version was built from.
- Attach the `standard` release APK with a stable name, `<app>-<version>.apk`, and its checksum,
  `<app>-<version>.apk.sha256`. F-Droid's `Binaries` URL and Obtainium's filter both depend on that
  name; don't change it casually.
- Don't attach the Play bundle or a debug APK: Obtainium and users pick the wrong file. If the project
  has a separate `fdroid` flavor (SKILL.md, "When to deviate from this model"), attach both APKs with
  names that say which is which.
- Release notes come from the change log section for that version, written for users (no internal
  IDs, CI notes or contributor lists).

## 2. Obtainium

- Obtainium polls GitHub's releases, picks the APK by a regex filter (`apkFilterRegEx`), and by default
  ignores pre-releases. With one APK per release no filter is needed.
- Offer an "Add to Obtainium" badge in the README. Obtainium's deep links (`obtainium://add/<url>`,
  or the `https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://...` redirect for browsers)
  can carry the app's settings, including the APK filter when a release has several APKs; Obtainium's
  documentation has the format.
- Obtainium relies on Android refusing an update signed with another key; it doesn't check your
  `.sha256`.

## 3. An in-app updater

Only in `standard`, never in `play` (Play forbids self-update).

- Check `releases/latest` (which skips pre-releases and drafts) as an anonymous client; send nothing
  about the user.
- Download only when the user asks, and say in that control that the update comes from GitHub rather
  than the store (F-Droid's consent rule, fdroid.md section 1). Verify the SHA-256 before installing,
  and let Android refuse an APK signed with another key.
- An F-Droid install runs the same binary and so sees the same updater. With reproducible builds the
  GitHub APK is the same app with the same signature, so updating from GitHub works; let the user turn
  the check off, and word it neutrally.
- Debug builds have another key: refuse to install a release over them with a clear message.

## 4. The release workflow

One workflow, run on the release branch (by hand, or on a push to it), only after the release gates
in SKILL.md, Workflow C, pass on the same commit. It follows the tag and pre-release rules in
Workflow C, step 5, so each channel receives only the builds meant for it:

1. Read the version; fail if the tag already exists, or if the change log or the Fastlane changelog
   for it is missing.
2. Restore the release keystore from secrets into the runner's temp directory; fail if missing.
3. Build `assembleStandardRelease`. Check that it's signed with the release certificate (compare the
   SHA-256 with a value committed in the workflow); that it has no native code you don't expect
   (transitive AARs can add `.so` files, which affects ABI coverage, 16 KB alignment and
   reproducibility); and that its signing block holds only signatures
   (`<skill_dir>/scripts/check_signing_blocks.py`).
4. Create the GitHub release with the APK, its `.sha256` and the notes; tag it.
5. When Play is set up: build `bundlePlayRelease` signed with the upload key and upload it to the
   internal track.
6. F-Droid needs nothing from the workflow: it finds the tag.

The workflow holds the app signing key, the upload key and the Play credentials, so harden it:

- Secrets: the keystore (base64), its passwords and alias, the upload keystore, the Play credentials.
  Never print them, never commit them, never paste them in chat.
- Pin every third-party action to a full commit hash, not a tag a third party can move.
- Give the workflow only the permissions it needs (`permissions:` with `contents: write` on the
  release job alone).
- Delete the decoded keystore files in a final step that runs even on failure (`if: always()`), and
  never upload the temp directory as an artifact.

## 5. Pipeline layout

Every check runs at a defined point, and what counts is that it's green on the **exact commit** being
merged or released: a pass on an earlier commit of the same branch says nothing about the last one.

| When | Checks | Blocks |
|---|---|---|
| Each change, before it merges into the integration branch | Both flavors: build, unit tests, lint; the repository's own checks (native code, signing block of a signed build, docs) | the merge |
| The same, when the change touches Gradle files, dependency versions, R8 or AGP, or the F-Droid recipe | The F-Droid check (fdroid.md, section 7) | the merge |
| Before a release, on the commit to be released | Everything above, plus instrumented tests and the F-Droid check | the release |
| The release | The release workflow (section 4): GitHub release for `standard`, internal-track upload for `play` | nothing; F-Droid picks up the tag |
| After a release | F-Droid's build of the new tag (its build log, or the app's page on f-droid.org a few days later) | the next release, if F-Droid's build didn't match |

Choose how the checks are triggered; both meet the rule above:

- **On every push or pull request.** Simplest, and problems show up early. Costs CI time on every
  intermediate commit; skip expensive jobs (instrumented tests, the F-Droid check) unless the paths
  they guard changed.
- **Dispatched by hand before each merge or release.** Saves CI time on projects with many small
  commits or long jobs: nothing runs on push, and the branch's workflow is started when it's ready
  to merge, which happens only once it's green on the branch's last commit. Needs the discipline that
  no merge happens without that run; a branch protection rule requiring the check enforces it.

Either way:

- Changes that touch only documentation can skip the build jobs, if the workflow checks which files
  changed against the merge target.
- A workflow can skip a build already done for the same commit (look up an earlier successful run for
  that commit), so re-running a gate costs nothing.
- Expensive or emulator-based jobs can be required only before a release rather than before every
  merge, as long as the release gate runs them on the release commit.
