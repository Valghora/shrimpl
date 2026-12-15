# Google Play

Play's policies change several times a year. Treat this as a code and repository checklist, and read
the current policy page (https://support.google.com/googleplay/android-developer/) before deciding an
edge case.

## Contents
1. Tasks for the developer
2. Signing
3. Code and permission triage
4. Repository assets and in-app requirements
5. Building and uploading

## 1. Tasks for the developer

Play Console work an agent can't do but should raise when planning, with how long each takes:

- A developer account with identity verification (an organization account also needs a D-U-N-S
  number).
- For a personal account created after November 2023: a closed test with at least 12 testers opted in
  for 14 consecutive days before production access. It's the longest step; start it early.
- Switching the app to the developer's own signing key before the first open testing or production
  release (section 2).
- The content rating questionnaire, target audience, ads declaration, Data safety form and any
  permission declaration forms, filled in from the notes in `docs/play/` (section 4).

## 2. Signing

- `bundlePlayRelease` is signed with a dedicated **upload key**, a separate CI secret from the
  `standard` release key. The app signing key and the upload key must both be RSA keys of at least
  2048 bits (`apksigner verify -v --print-certs` shows the algorithm and size).
- Play enrolls new apps in Google-generated keys. For Play to match GitHub and F-Droid, the developer
  chooses "Provide a copy of your app signing key" on Play Console's app signing page, encrypting the
  key with Google's PEPK tool (delete the local PEPK output afterwards), **before** the first open
  testing or production release.
- Register the app signing certificate's fingerprints wherever the certificate matters
  (`assetlinks.json`, API keys restricted by certificate): the same certificate as `standard` if the
  key was uploaded; Play Console lists them if Google manages the key (its hybrid signing has several).
- If the keys can't match, see `flavors.md`, section 7.

## 3. Code and permission triage

Decide per feature, record the decision in the store feature matrix, and keep any declaration text in
`docs/play/`. Summary as of December 2026.

| Category | Features and APIs | Action for `play` |
|---|---|---|
| **Keep out of `play`** | Self-updater; downloading executable code (dex, JAR, `.so`; code run by an interpreter such as JavaScript in a WebView is treated differently); silent installs through root or ADB-shell services; local-VPN or cross-app ad blockers; payment or donation links for digital goods | `standard` only. Ad blocking inside your own WebView or browser is generally allowed. |
| **Put in `playImplementation`** | Play Billing (required for digital goods in `play`), In-App Review, In-App Updates, Integrity | Never in `standard`; a server-side Integrity check needs a path that works for `standard` installs |
| **Replace the API unless it's core** | `QUERY_ALL_PACKAGES` → `<queries>`; `MANAGE_EXTERNAL_STORAGE` → Storage Access Framework; `READ_MEDIA_IMAGES`/`READ_MEDIA_VIDEO` → photo picker; `USE_EXACT_ALARM` → `SCHEDULE_EXACT_ALARM` or WorkManager; `ACCESS_FINE_LOCATION` → coarse location or the system location button (a minimum-scope policy applies from 27 January 2027); local network access (API 37) → platform device pickers | Replace in `main`, or keep in `standard` only; otherwise draft the justification in `docs/play/` |
| **Core-use declarations** | `REQUEST_INSTALL_PACKAGES` (only when sending or receiving app packages and user-initiated installs are core; never for self-update, and not for "bundling other APKs in the asset file"); accessibility service (`isAccessibilityTool="true"` only for disability support; otherwise disclosure, consent and a demo video); SMS and call log; background location; `USE_FULL_SCREEN_INTENT` (alarms and calls); foreground service types (with user impact and a demo video); `VpnService` (must encrypt traffic to the VPN endpoint) | Avoid unless core. If kept: minimal manifest entries, the required in-app disclosure, and the declaration drafted in `docs/play/` |

Check `targetSdk` against Play's annual target API requirement: API 36 from 31 August 2026, with lower
targets for Wear OS, Android Automotive and TV.

## 4. Repository assets and in-app requirements

- **Privacy policy:** an active, public, non-editable web page (GitHub Pages works; not a PDF), linked
  inside the app as well as in the listing, even when the app collects no data.
- **Account deletion:** if users can create an account, both in the app and on the web.
- **Metadata:** reuse `fastlane/metadata/android/<locale>/` and add a 1024 x 500 feature graphic
  (JPEG or 24-bit PNG). Describe the core functionality clearly, since restricted-permission
  declarations are judged against the listing.
- **`docs/play/`:** permission declarations and Data safety notes, written from the `play` flavor's
  actual libraries and network calls, so they change with the code.

## 5. Building and uploading

- Build `bundlePlayRelease`, signed with the upload key, with
  `dependenciesInfo { includeInBundle = true }` (Play uses it for SDK warnings).
- Upload to the **internal** track from CI with fastlane `supply` or a maintained upload action pinned
  to a commit hash. Prefer Google Cloud Workload Identity Federation over a long-lived service account
  JSON key; a JSON key, if used, is a CI secret. Promotion to closed, open or production happens in
  Play Console.
- "What's new" comes from `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` (under 500
  bytes), the same file F-Droid uses.
- Play rejects a `versionCode` it has seen, including from a discarded draft; never reuse one. A GitHub
  pre-release meant only for F-Droid gets no Play upload.
