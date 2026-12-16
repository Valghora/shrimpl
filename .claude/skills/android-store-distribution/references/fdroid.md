# F-Droid

## Contents
1. What F-Droid requires
2. The recipe, with reproducible builds
3. Making the recipe boring
4. Reproducibility: causes and fixes
5. Testing locally with fdroidserver
6. The merge request
7. CI check in your own repository
8. After the app is listed

## 1. What F-Droid requires

Read the current Inclusion Policy (https://f-droid.org/docs/Inclusion_Policy/) before submitting;
the essentials as of December 2026:

- A free software licence for the app and every dependency it ships, and the full source in a public
  repository. No proprietary libraries in the shipped build (Google Play Services, Firebase,
  proprietary analytics, crash reporting or ads SDKs), which is why `standard` must not depend on them.
- Built from source on F-Droid's servers; no prebuilt binaries (`.jar`, `.aar`, `.so`, `.apk`)
  committed to the source the build uses.
- Dependencies come from the policy's trusted Maven repositories (Maven Central, Google Maven, OSS
  Sonatype, OSS JFrog, JitPack.io and Clojars at the time of writing), and must still be freely
  licensed; being in one of those repositories isn't enough. Prefer Maven Central and Google's; a
  dependency from anywhere else is built from source (a git submodule in your repository is
  preferred; a `srclib` in the recipe works).
- No downloading executable code (add-ons, auto-updates) without explicit user consent. The policy
  defines consent as opt-in: "it must not be harder to decline than to accept or presented in a way
  users are likely to press accept without reading", and "structured in a way that clearly explains to
  users that they're choosing to bypass F-Droid's checks if they activate it". An updater that
  downloads automatically fails this; one that downloads only when the user selects an Update control
  that says the update comes from outside F-Droid meets it.
- Active public development for a minimum period: currently 6 months (December 2026), unless the app
  has proven users, the author already maintains apps on F-Droid, or the app is made only for an
  event. The period has changed before and the merge request template has stated other lengths, so
  check the live policy. Find the repository's first public commit (`git log --reverse`, or the
  hosting service's API for when it became public), work out the date the project qualifies, say in
  the merge request whether it meets the period, and offer to wait if it doesn't.
- Anti-features are declared rather than refused for some things (tracking, non-free network
  services, ads, non-free dependencies of optional features). Don't rely on them for `standard`;
  remove the cause instead.

## 2. The recipe

The recipe is `metadata/<applicationId>.yml` in fdroiddata. With reproducible builds, F-Droid builds
your source, downloads your signed APK from `Binaries`, copies your signature onto its build and
publishes your APK only if the signature verifies on it, which it does only if the two are identical
apart from the signing data.

```yaml
Categories:
  - System
License: GPL-3.0-or-later
AuthorName: Example Author
SourceCode: https://github.com/example/app
IssueTracker: https://github.com/example/app/issues
Changelog: https://github.com/example/app/blob/HEAD/CHANGELOG.md

AutoName: Example
RepoType: git
Repo: https://github.com/example/app.git
Binaries: https://github.com/example/app/releases/download/v%v/app-%v.apk

Builds:
  - versionName: 1.2.0
    versionCode: 120
    commit: 0123456789abcdef0123456789abcdef01234567
    subdir: app
    gradle:
      - standard

AllowedAPKSigningKeys: <sha256 of the release certificate, lowercase hex, no colons>

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9.]+$
UpdateCheckData: gradle.properties|app\.versionCode=(\d+)|gradle.properties|app\.versionName=(.+)
CurrentVersion: 1.2.0
CurrentVersionCode: 120
```

- `commit` is a full hash, not a tag; reviewers ask for it.
- `AutoUpdateMode: Version` without a `v%v` pattern makes `checkupdates` write the tag's full commit
  hash into new builds. Recipes written for older fdroidserver versions use `Version v%v`, which writes
  the tag name instead; don't copy that.
- `UpdateCheckMode: Tags <regex>` picks up every matching tag, whatever GitHub says about the release.
  Choose the pattern so tags you don't want F-Droid to build (release candidates, test builds) don't
  match it.
- `AllowedAPKSigningKeys` is the SHA-256 of the signing **certificate**
  (`apksigner verify --print-certs app.apk`, "certificate SHA-256 digest").
- `UpdateCheckData` lets `checkupdates` read the version from a file when Gradle computes it; without
  it, a computed `versionCode` can't be read and every update needs a manual recipe change.
- The summary, description, icon, screenshots and changelogs come from `fastlane/metadata/android/` in
  your repository; don't put them in the recipe.
- Keep a commented copy of the recipe in your repository (`docs/fdroid/`). fdroiddata's copy can't
  keep comments: `fdroid rewritemeta` strips them, and the pipeline fails a file it would change.

## 3. Making the recipe boring

Every `prebuild` line is a place where your next commit can break F-Droid silently: `sed` exits 0
when its pattern no longer matches, so the build goes on with the original line, and you only find
out when F-Droid's build fails or doesn't match, after the release. Move each patch into the build
instead:

| Recipe patch | Build-side fix |
|---|---|
| Removes `signingConfig` because release falls back to the debug key | Release has no fallback; a local release build with the debug key needs an explicit property (`-PsignWithDebugKey`) |
| Deletes a non-free dependency or feature | Put it in the `play` flavor |
| Swaps a custom Maven repository for `mavenLocal()` | Get the dependency onto a trusted repository, or build it from a submodule |
| Turns off a Gradle setting to make the build deterministic | Fix the build so it's deterministic everywhere (section 4) |

What can't be moved (building a dependency from a `srclib`) stays, commented in your copy, and gets a
check in CI that the lines it edits still exist.

## 4. Reproducibility: causes and fixes

Check by building the release twice from a clean tree (clear the Gradle build cache or run with
`--no-build-cache`, or the second build just reuses the first's outputs). Compare two unsigned builds
with `<skill_dir>/scripts/compare_apks.py`, or sign one (with a throwaway key) and run
`apksigcopier compare --unsigned <signed.apk> <unsigned.apk>`; when that fails,
`<skill_dir>/scripts/compare_apks.py` lists what differs. Then
build once more in a different directory or container, since a path or user name can leak into the
output. Typical causes, roughly by how often they bite:

- **Different inputs.** Rule these out first: JDK, AGP, Kotlin, Gradle and build-tools versions,
  generated code, timestamps. Pin them, and match the JDK F-Droid's build image uses (or say which you
  need in the recipe).
- **R8 itself.** Some R8 versions give one of several outputs on identical inputs (for example a
  parameter typed as `Continuation` in one run and `ContinuationImpl` in another; `classes.dex` and
  `baseline.prof` differ). Thread count, daemon and JVM settings don't reliably fix it. If clean
  rebuilds on one machine still alternate, test a newer R8 on the root `buildscript` classpath
  (`buildscript { repositories { google() }; dependencies { classpath("com.android.tools:r8:<version>") } }`);
  AGP then runs it instead of its bundled one. Keep it close to AGP's bundled version (a much newer
  R8 can be incompatible with the AGP release), rerun the full release tests (a different R8 can shrink
  differently), verify across 10 or more clean builds, and remove the override once AGP bundles a
  fixed version. To test R8 alone, `-Dcom.android.tools.r8.dumpinputtofile=<file>` dumps its inputs
  for a standalone replay; the replay flags (such as passing the merged resources) vary by R8 version,
  so check the pinned R8's command-line help.
- **Baseline profiles** follow from dex differences; fix the dex first.
- **AGP's dependency metadata** (`dependenciesInfo`) is an encrypted signing block F-Droid rejects:
  `includeInApk = false`.
- **Version control info** (`META-INF/version-control-info.textproto`) holds the commit. It reproduces
  from a clean checkout of the same commit, but not from a source tarball without `.git`, a tree with
  local changes, or a build cache shared between commits. If it's the entry that differs, disable it
  (`buildTypes { release { vcsInfo.include = false } }`).
- **Timestamps, absolute paths, build machine names** in generated code, resources or assets: use
  fixed values, or derive them from the commit.
- **File order** from listing a directory (zip entry order, generated lists): sort it.
- **Signing outside AGP:** `apksigner` from build-tools 35 or later re-aligns entries unless given
  `--alignment-preserved`, after which the signature can't be copied onto F-Droid's build. Signing
  through AGP's `signingConfig` avoids this.
- **Native code**: reproducing an `.so` needs the same NDK, flags and 16 KB page alignment; transitive
  AARs can bring `.so` files in without you noticing.

## 5. Testing locally with fdroidserver

```bash
python3 -m venv fd && . fd/bin/activate && pip install fdroidserver apksigcopier
git clone --depth 1 https://gitlab.com/fdroid/fdroiddata.git && cd fdroiddata   # default branch: master
cp /path/to/recipe.yml metadata/<appId>.yml
fdroid lint <appId>
fdroid rewritemeta <appId> && git diff --exit-code   # must change nothing
fdroid build -v -l <appId>                           # builds the latest version locally, compares with Binaries
fdroid scanner --verbose --exit-code unsigned/<appId>_<versionCode>.apk
```

- `fdroid build` reports "...successfully verified" when your signature fits its build; anything else
  means the two APKs differ. Keep both and run `<skill_dir>/scripts/compare_apks.py` on them.
- Delete `unsigned/<appId>_<versionCode>.apk` before rebuilding, or it's reused.
- Plain `fdroid scanner` exits 0 even when it finds something; use `--exit-code`.
- A local fdroidserver older than fdroiddata's CI can format `rewritemeta` output differently
  (line wrapping, trailing spaces after long keys). The CI's version wins: copy its formatting.
- `fdroid checkupdates` needs the app in a local fdroiddata checkout and network access to the tags.

## 6. The merge request

1. Fork fdroiddata on GitLab (a public fork; the branch can't be protected). Branch name: the
   application ID.
2. Add `metadata/<appId>.yml` without comments, in `rewritemeta`'s formatting.
3. Open the merge request titled "New app: <name>", fill in the template completely (it's a checklist
   reviewers read), and explain every unchecked box: a `srclib` instead of a submodule, the inclusion
   period, anti-features.
4. The pipeline: GitLab may create a fork's pipelines with no jobs when the account isn't verified for
   shared runners. fdroiddata's template says not to give a phone number or card for that; ask in the
   merge request for a maintainer to run it.
5. Jobs that matter: `fdroid lint`, `fdroid rewritemeta`, `checkupdates`, `fdroid build` (which does
   the reproducibility check) and `check apk`. When the build doesn't verify, download the job's
   artifacts and compare them with your release.
6. When pushing through an API, send the file as plain text and check the stored file afterwards
   (`/-/raw/<sha>/metadata/<appId>.yml`, compared with `cmp`); some tools store base64 literally.

## 7. CI check in your own repository

Run F-Droid's build of the release commit before a release, so a change that breaks reproducibility
or the recipe fails in your CI, not on F-Droid's servers after users have the release. This follows
what fdroiddata's own `.gitlab-ci.yml` does; read that file when setting it up, since images and
commands change.

1. Build the `standard` release APK and sign it with a throwaway key generated in the job (the
   reproducibility check doesn't care which key).
2. Check out fdroiddata at `master` and copy your committed recipe into `metadata/<appId>.yml`. Run
   `fdroid lint <appId>` and `fdroid rewritemeta <appId>` (expecting no diff) on that unmodified
   recipe.
3. For the build, edit the copied recipe: `Repo` points at the local checkout (the commit under test
   may not be pushed yet), `commit` is that commit, the version matches your version file, and
   `Binaries` is removed.
4. In F-Droid's build image (`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` at the time
   of writing), set up fdroidserver the way fdroiddata's CI does (it clones fdroidserver and sets
   `ANDROID_HOME=/opt/android-sdk`, `PATH`, `PYTHONPATH` and `serverwebroot=/tmp`), then run
   `fdroid build --verbose --on-server --no-tarball <appId>:<versionCode>`. Without `--on-server`,
   `fdroid build` tries to start a build VM.
5. Run `fdroid scanner --verbose --exit-code unsigned/<appId>_<versionCode>.apk` and
   `apksigcopier compare --unsigned <your-signed.apk> unsigned/<appId>_<versionCode>.apk`; on failure,
   `<skill_dir>/scripts/compare_apks.py` on the same two files shows what differs.

It takes about as long as one F-Droid build (roughly ten minutes for a mid-sized app). Make it
required before a release, and also run it on changes to Gradle files, dependency versions or the
recipe.

## 8. After the app is listed

- New releases need no recipe change: `checkupdates` finds the tag, F-Droid builds it within days.
- When the build changes how F-Droid must build (a new flavor name, a new srclib version, a new
  prebuild step), send a recipe update with that release.
- Add F-Droid's badge to the README (`https://f-droid.org/badge/get-it-on.png`, linking to
  `https://f-droid.org/packages/<appId>/`).
