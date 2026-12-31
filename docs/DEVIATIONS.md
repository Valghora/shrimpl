# Deliberate deviations

Every place the project departs from its specs, Android's adaptive guidance, a vendored skill or a
vendored reference, and why. A deviation that isn't written here is a bug: add the row in the same
commit as the change. Anything not listed is followed as written.

## From the specs (docs/SHRIMPL_SPEC.md, docs/TEMPLATE_SPEC.md)

| Requirement | What we do instead | Why |
|---|---|---|
| R1.6 (a switch's description is fixed, says what it does when on and starts with a verb such as Keeps) | Pre-release builds (R14.8) says "Include…" when on and "Exclude…" when off. | The owner's wording: it says what checks do either way. |
| T3.1 (a web app follows the device's theme while it is open) | A dialog, the context menu or the Hide element bar that is open while the theme changes keeps its colors until it is opened again. | Building them again would lose what was typed or picked in them, and they are open only briefly. |
| T3.3 (header color from the first frame) | The starting window uses the system surface color until the app applies the profile's header color at launch. | The window background is a compiled resource; making it per app would mean patching `resources.arsc`. |

## From Android's adaptive guidance

The adaptive skill (`.claude/skills/adaptive/`) and the Adaptive app quality guidelines; what the app
meets is in docs/SHRIMPL_SPEC.md R1.1 and docs/TEMPLATE_SPEC.md T3 to T6.

| Guidance | What this project does | Why |
|---|---|---|
| Material's list-detail: two panes from the Expanded width class (840 dp) | Filling the screen (a tablet, an unfolded foldable), two panes from 840 dp, as Material. Sharing it (`isInMultiWindowMode`: snapped, split screen, a desktop window), two panes from 1200 dp. A separating hinge still splits the panes. | Shrimpl's primary users are on Googlebooks (docs/GOOGLEBOOKS.md), where a window snapped to half the screen is 849 dp (Dell XPS, confirmed) to about 956 dp (the 2880 px models). Beside Material's 412 dp list those widths leave the settings narrower than a phone or barely wider. From 1000 dp they still looked squashed on the owner's HP Googlebook, and had room at about 1225 dp, so the split waits for Material's Large width (1200 dp). Every snapped Googlebook window shows one pane and every full screen (1707 dp and up) two. Unfolded foldables fill their screen, so they keep Material's split. |
| Material's dialogs are at most 560 dp wide | Popups beside two panes are 720 dp wide (480 dp for build progress and Custom icon, docs/WINDOW_SIZES.md), and so are Quick Settings in web apps and Shrimpl's dialogs that hold a list in windows of that size. Small dialogs keep Material's width. | They hold lists and settings rather than a question, and on a laptop's window 560 dp left them narrow and tall. 720 dp is the settings column's own width, so lines stay readable. |
| Setting rows are at least 72 dp tall (docs/SHRIMPL_SPEC.md R3.3) | The apps to back up or restore are rows of at least 56 dp; a category of a restore, which has a text, has the 72 dp. | Each is one line, a name beside a checkbox, and more of them show at once. The touch target stays above 48 dp. |
| Material's connected button group and segmented list for picking one of a few (docs/SHRIMPL_SPEC.md R3.3, R11.12): joined, with small inner corners, only the selected one round all around | Options stand apart, 8 dp from each other, with the same corners all around, selected or not (the ui-design-standard skill's `references/components.md`, "Options"). Colors, toggle and radio button role are Material's. | The owner's choice: with two or three options the joined shapes look uneven, as one option always has two kinds of corners. |
| Material's snackbar for short messages, at the bottom | A card in the shape and colors of Shrimpl's notices, in Shrimpl and in the web apps (`MessageHost`, docs/SHRIMPL_SPEC.md R1.7, docs/TEMPLATE_SPEC.md T3.5). In Shrimpl one that stays until the user acts is at the top of the page or of its section (`StayingMessage`). It keeps a snackbar's behavior: one at a time, a polite live region, and the longer time Android's accessibility settings ask for. | The owner's design: a message says by its color and icon whether something worked, as the notices do. What waits for the user is where they start to read, by what it is about, and covers nothing. |
| Material's snackbar with an action, which stays until the user acts on it or dismisses it | A message with Undo, Open or Settings goes after 10 seconds, or later where the user asked Android for more time to act (docs/SHRIMPL_SPEC.md R1.7, docs/TEMPLATE_SPEC.md T3.5). An error stays, though it has no action but Dismiss. | The owner's choice: what worked needn't be cleared away by hand, while what failed must not be missed. |
| Settings text at a comfortable reading length (about 70 characters a line, the 720 dp column) | With one pane the settings grow to 924 dp, so some descriptions run past 100 characters. | The owner's choice for windows snapped to half a Googlebook's screen: the settings fill the window instead of leaving wide margins. Beside the list the 720 dp column stays. |
| Skill step 7: never add `android:configChanges` | The template declares `configChanges` for size, orientation, density, keyboard, UI mode and font scale, and handles them in `onConfigurationChanged`. | Recreating the activity would reload the WebView and lose page state (scroll, forms, media, sign-in flows) that `saveState` can't restore. The window still resizes freely and re-applies colors and insets. Shrimpl's own screens never opt out; its windows for web apps (`SiteWindow`, docs/SHRIMPL_SPEC.md R16.4) do, as they are the same window for the same reason. |
| Skill prerequisites: Compose and Navigation 3 everywhere | The template stays on AndroidX Views. | Every web app is a copy of the template; Compose would add megabytes to each one, and the UI is one WebView. |
| Adaptive skill: detail screens in a list-detail layout show no back arrow | Beside the list a page has a back arrow at the start of its top bar only where there is a page to go back to: Create app's address, the categories of an app's edit page, or a page under it from when the window had one pane (`PageTopBar`). | The owner's design: the arrow is where Windows and browsers have it, and never shows without somewhere to go. It goes back within the pane, never to the list. Nothing closes the page, as it covers nothing; Back still closes the detail first. |
| Skill step 3: `NavigationSuiteScaffold` | Not used. | Shrimpl has one top-level destination (the home list); there is no navigation bar to adapt. |
| Skill step 5.2: `Grid` for non-lazy lists | Settings and form sections stay `Column`s. | Their items are different kinds of settings, not repeated items. |
| Skill step 9: tabletop posture | Not used. | No media, camera or video-call screens in Shrimpl; web apps get the page's own layout. |
| Skill step 8: custom cursors | Default cursors. | Material components already show the right pointer; nothing is draggable or resizable in Shrimpl. |
| Transient `remember` state | In-flight search status, whether an app's menu on Home is open and where it was pressed, and derived bitmaps use plain `remember`. | They are not user input; losing them on a configuration change is correct. A menu belongs to the place pressed, which a resize moves. |

## From Android's reference

| Guidance | What this project does | Why |
|---|---|---|
| `WebViewClient.onReceivedSslError`: always cancel, and don't ask the user, who is unlikely to be able to decide it well | A web app asks about a private host's certificate and remembers a yes (docs/TEMPLATE_SPEC.md T6.25). | Routers and NAS devices at home often have a certificate no authority signed, and couldn't be opened at all. The cost: on a hostile network a user can continue to an attacker's device, which then sees what they enter. What limits it: only private hosts ask, a yes holds for that exact certificate at that host and port, and the question says to continue only on a network one trusts. |
| `PackageInstaller.EXTRA_INTENT`: start Android's install or uninstall question as it is given | Shrimpl adds `FLAG_ACTIVITY_CLEAR_TASK` when another question may be open (docs/SHRIMPL_SPEC.md R6.5). | Android would show the open one in place of the new one, and its Install does nothing any more. The cost: another app's open question closes too, unanswered, and that app has to ask again. |

## From the vendored skills

### testing-setup

| Guidance | What this project does | Why |
|---|---|---|
| Step 2: install a DI framework (Hilt) | Manual dependency injection: `AppContainer` builds the graph; tests construct ViewModels and fakes directly. | One activity and a small graph; Hilt would add KSP processing, generated code and build time without making the tests simpler. |
| Steps 3 and 8, and the adaptive skill's step 1: screenshot tests (Compose Preview Screenshot Testing, per form factor, at nine window sizes) | No screenshot comparison. `WindowSizeTest` (Robolectric) runs the whole app at the nine sizes (400, 610 and 900 dp wide by 400, 500 and 1000 dp high) and checks what each shows: one or two panes, the back arrow, New app inside the window; layout tests measure bounds. | Reference images need reviewing on a desktop, and the owner judges how it looks on the devices themselves; layout is checked by measurement instead (which panes show, what fits the window), with no reference images to keep current. |
| Steps 7, 12 and 13: instrumented tests, Dropshots, UI Automator | Instrumented tests and UI Automator run in the Emulator workflow (docs/TESTING.md). No Dropshots. | The cloud container has no KVM, so the emulator runs only in CI; screenshot comparison isn't used (the owner judges how it looks, and layout is measured in Robolectric tests). |
| Step 9: Espresso tests for Views | None for the template. | The template's UI is one WebView whose behavior depends on a real Chromium, which Robolectric doesn't run; its pure logic is unit tested. |
| Step 9: always verify state restoration | `StateRestorationTester` for screen state (an open menu), and activity recreation for a whole flow (`EditChangesTest`). Dialogs with a text field are tested on the emulator instead (`DialogDraftTest`). | Robolectric never goes idle once a text field in a dialog window can take focus ([TESTING.md](TESTING.md), "Robolectric"). |
| Step 11: `DeviceConfigurationOverride` for window sizes | Window-size tests set Robolectric's screen qualifiers and launch `ShrimplActivity`; `DeviceConfigurationOverride` is for font scale, dark theme and locale. Layout tests of one screen give it a pane width with a sized `Box`. | `ForcedSize` doesn't change `LocalWindowInfo`, which the window size class (and so the list-detail switch) comes from ([TESTING.md](TESTING.md), "Robolectric"). |
| Step 14: the `jacoco` plugin | Shrimpl's debug build sets `enableUnitTestCoverage` (AGP's JaCoCo integration), with no threshold. `:core` keeps its own JaCoCo report and 95 % rule. The template collects none. | AGP wires JaCoCo to the variant's classes. The template's few unit tests check its profile, the builder check and the slide's spring; the rest of its code runs in a WebView, on devices. |
| Final touches: `docs/testing.md` | The testing rules are in AGENTS.md, as the skill asks; commands and setup are in [TESTING.md](TESTING.md) ("Robolectric"), named like the other docs. | Every doc here is upper case; one place for the rules avoids two copies drifting. |

### android-intent-security and android-permissions-security

| Guidance | What this project does | Why |
|---|---|---|
| Intent security 3: never launch a nested intent without an allowlist (`IntentSanitizer`) | Shrimpl launches the confirmation screen PackageInstaller hands back in `Intent.EXTRA_INTENT` as it is (`SessionInstaller`). | It is the platform's documented install flow. The receiver isn't exported and its mutable `PendingIntent` is explicit (component and package), and only the system installer holds it, so the nested intent can only come from the system. |
| Intent security 3: sanitize with an allowlist of components | The template's `intent:` links (a page's links to other apps) clear the component and selector, strip URI permission grant flags and add `CATEGORY_BROWSABLE`, as Chrome does, but name no allowed apps (TEMPLATE_SPEC T6.6). | A page may link to any app, as in a browser; the target must already accept browsable links, and the page can't reach the web app's own components or files. |
| Permissions security 3: exported components require a permission | `AppOptionsProvider` is exported without one. It checks each caller itself: its process, its package, the record Shrimpl has of it, and its signing certificate (docs/SHRIMPL_SPEC.md R11.9). | Web apps are signed with a key made on the device, so no permission in the manifest could name them. |
| Permissions 6: ask in context, with a rationale | The notification permission is asked when a web app first starts, if the site uses notifications (TEMPLATE_SPEC T7). | Pages assume notifications are allowed (the polyfill reports "granted"), and asking only when the first one arrives would lose it. Camera, microphone and location are asked for when the page asks. |

### edge-to-edge

| Guidance | What this project does | Why |
|---|---|---|
| Prerequisites: Compose | Applies to Shrimpl only. The template (Views) handles insets itself ([TEMPLATE_SPEC.md](TEMPLATE_SPEC.md)). | The skill covers Compose only; the template stays on Views (T1.1). |

### navigation-3

| Guidance | What this project does | Why |
|---|---|---|
| Recipes: dialogs and bottom sheets as scenes | Confirmation dialogs, the build sheet and the backup page are screen or ViewModel state, not destinations. The backup page's steps are a `NavDisplay` of their own inside its popup or sheet. | The build sheet follows a build that keeps running whatever the user opens, and dialogs belong to the screen that asked; both survive configuration changes (R1.1). |

### anr-audit-and-fix

| Guidance | What this project does | Why |
|---|---|---|
| Path B: diagnose ANR traces | Path A (static audit) only, unless the owner sends a trace. | No device here to produce traces. |

### r8-analyzer

| Guidance | What this project does | Why |
|---|---|---|
| Write analysis files under `tmp/` | `tmp/` is ignored by git. | Keeps the skill unchanged without committing its output. |

### jetpack-compose-performance

| Guidance | What this project does | Why |
|---|---|---|
| Prerequisite 3: Baseline Profiles | None. | Generating them needs a device or emulator (Macrobenchmark); none here. Revisit if cold start or the home list feels slow on devices. |

### android-store-distribution

| Guidance | What this project does | Why |
|---|---|---|
| One application ID and signing key in every store, so that an install from any of them updates from the others | The Play build is `com.valghora.shrimpl.play`, with a key of its own (docs/SHRIMPL_SPEC.md R12.8). | The two builds do different work: the standard one builds and installs apps, and Play's can't. An update from one to the other would take away what the user had, and Play's build doesn't need the owner's key. Both fit on one device. |

### android-permissions-security

| Guidance | What this project does | Why |
|---|---|---|
| Guard a service for other apps with a `signature` permission | A plugin's service has no permission; it checks each caller's package and certificate (docs/SHRIMPL_SPEC.md R17.5). | Plugins are signed with their authors' keys, not with Shrimpl's, so a `signature` permission would keep Shrimpl out. |

## From the accessibility reference

Drjacky's reference behind the accessibility skill (`.claude/references/claude-android-ninja/`).

| Guidance | What this project does | Why |
|---|---|---|
| The rest of claude-android-ninja (Hilt, Room 3, multi-module, Retrofit) | Only the two accessibility files are vendored, behind this project's own skill. | The full skill would apply to all Android work and contradict the architecture and the Google skills in use. |
| Links to `INDEX-sections.md` and `android-i18n.md` | Not vendored; the table of contents in `android-accessibility.md` replaces the index. | Only accessibility is taken. |
| Testing: Espresso accessibility checks, Accessibility Scanner | Google's Accessibility Test Framework runs on the emulator against the real screens (`AccessibilityChecksTest`, with a negative control); Robolectric semantics tests (labels, roles, toggle state, headings, touch size); TalkBack on the owner's devices. | ATF doesn't run under Robolectric ([TESTING.md](TESTING.md), "Robolectric"); the emulator can't judge reading order or announcements, which TalkBack on a device does. |
| Compose only | The template's own Views follow Android's View accessibility guidance; web content is the site's. | The template stays on Views (T1.1). |
