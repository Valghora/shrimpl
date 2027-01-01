# Shrimpl: specification

Shrimpl is an Android app in which the user enters a website address and, entirely on the device,
gets an installable app for that site. Each generated app is a separate Android package (its own
process, storage, launcher entry and windows) and behaves like an installed PWA on Android desktops
(desktop windowing, Googlebook OS), tablets, foldables and phones.

This file says what the project must be now. Requirement IDs (R0.1, R2.6) are stable: code cites them
(`scripts/spec_map.sh <ID>` lists where), so an ID is never renumbered or reused. Companion documents:

- [docs/TEMPLATE_SPEC.md](TEMPLATE_SPEC.md): what every web app does (T1 to T8).
- [docs/GOOGLEBOOKS.md](GOOGLEBOOKS.md): the primary devices' screens in dp.
- [docs/DEVIATIONS.md](DEVIATIONS.md): every deliberate deviation from this spec, TEMPLATE_SPEC,
  Google's guidance and the vendored skills.
- [docs/BUILD_NOTES.md](BUILD_NOTES.md): toolchain versions and platform findings.
- [docs/TESTING.md](TESTING.md): what is tested where.
- [docs/DESIGN.md](DESIGN.md): how every screen looks, on the design standard. That is the
  ui-design-standard skill (`.claude/skills/ui-design-standard/`), whose references the specs and the code cite by their file
  names, such as color.md.

## Terms

- **Shrimpl** (the manager): the app the user installs. Package `com.valghora.shrimpl`.
- **Template**: a prebuilt web app APK bundled inside Shrimpl, with all web app code and every
  capability any site may need.
- **Profile**: one site's settings (name, address, domains, colors, permissions, ...) as JSON.
- **Web app**: an APK Shrimpl produced by patching the template with a profile and icon, then
  signing it. User-facing text says "app", never "web app".
- **Record**: what Shrimpl stores about a web app it made (R11.1).
- **Build number**: a web app's version, starting at 1 and incremented on every rebuild.
- **Pending action**: the one thing an app needs, if any: Fix, Reinstall, Update or Rebuild (R2.2).

## Reading this spec

- MUST is mandatory. SHOULD means do it unless there is a technical conflict, and record why in
  docs/DEVIATIONS.md if you don't.
- Precedence when instructions conflict: R0; then platform correctness (builds, installs and runs on
  API 36 and later); then this spec and TEMPLATE_SPEC; then Google's guidance (R1.1). Every
  deviation from the last two is written down.
- Quoted text ("No apps yet") is the exact user-facing string; `<name>` and the like stand for values.
- A requirement met outside the Kotlin code ends with a line *Outside code:* saying where.
- Non-goals: Play Store distribution, analytics, crash reporting, cloud sync or accounts, push
  delivery while a web app isn't running, foreground services other than a web app's Stay connected
  (docs/TEMPLATE_SPEC.md T8.5), building web apps on a computer, and
  evading sites' WebView sign-in blocks.

## R0 Architectures (first and foremost)

The project targets two CPU architectures, 64-bit ARM (`arm64-v8a`) and 64-bit x86 (`x86_64`), the
two Googlebooks use. Every APK it produces MUST run natively on both, with no translation layer
(NativeBridge, Houdini, libndk_translation or any other binary translation). 32-bit devices
(`armeabi-v7a`, `x86`) aren't supported.

- R0.1 The template, and so every web app, contains **no native code**: zero `.so` files, no NDK,
  no JNI, no `abiFilters`, no ABI splits. Only dependencies without native code may be added to it.
  One small template then serves both architectures.
  *Outside code:* `template/build.gradle.kts`, `webapp-runtime/build.gradle.kts` and their dependencies; checked by `scripts/check_native_code.sh` in CI.
- R0.2 Shrimpl adds no native code of its own. A third-party library that ships native code is
  allowed only if it ships it for both ABIs. Today that is one library, `libandroidx.graphics.path.so`
  from Compose's androidx.graphics:graphics-path, which is loaded unconditionally on Android and can't
  be excluded. Its 32-bit copies are left out of Shrimpl's APK, so Android doesn't install Shrimpl on
  a 32-bit device.
  *Outside code:* Shrimpl's dependencies and `abiFilters` in `shrimpl/build.gradle.kts`; checked by
  `scripts/check_native_code.sh` in CI.
- R0.3 Building a web app on the device uses only Kotlin and Java code (apksig, the manifest
  patcher); no native tools such as aapt2 run on the device. Shrimpl MUST NOT bundle native
  executables.
  *Outside code:* the build pipeline (R8) uses only apksig and the manifest patcher.
- R0.4 Enforcement: `scripts/check_native_code.sh --none` on the template and `--both-abis` on both
  Shrimpl builds, in CI (R12.2), and the core test `webAppsHaveNoNativeCode` on every web app it
  builds.
- R0.5 The build host is not constrained by this rule (Android's aapt2 from Maven is x86_64 on
  Linux); only the APKs are.
  *Outside code:* a rule about the build host.

## R1 Shrimpl

- R1.1 Form factors and panes.
  - MUST work on phones, foldables, tablets, in desktop windows and on Googlebook OS (its primary
    devices, docs/GOOGLEBOOKS.md): freely resizable, no aspect ratio limits, no `configChanges`, edge
    to edge, with keyboard and pointer support, in every orientation (WCAG 1.3.4: no orientation
    lock, phones included).
  - It meets the adaptive skill, Google's adaptive app quality guidelines (Tiers 2 and 3) and the
    desktop app quality checklist, except where docs/DEVIATIONS.md says otherwise:
    - layout from window size classes and the pane rules below, never device type;
    - state survives configuration changes and process death: user input, open dialogs
      and the back stack are kept in saved state or a ViewModel;
    - 48 dp touch targets; every icon-only button has a tooltip, on hover, long-press and focus,
      that names its keyboard shortcut where it has one (Settings (Ctrl+,)); it opens below
      a top bar's button, clear of a desktop window's title bar, and above any other, or below that too
      where above would reach under the status bar or the title bar; on the configuration page, a
      control that is disabled or goes away while focused (the address field during a search, Cancel,
      Continue, the button that opened the page) leaves keyboard focus on the page (`PageFocus`), never
      on another pane's button;
    - a right-click menu on apps, the same as their long-press menu, which the Menu key and Shift+F10
      open too (R2.2);
    - app-wide keyboard shortcuts, Ctrl+N new app and Ctrl+, settings, and on an app's page Ctrl+F for
      its search and Ctrl+S for Save (R2.3; Ctrl alone, key repeat ignored), listed in the Keyboard
      Shortcuts Helper; Tab moves between controls, and Esc closes dialogs, menus, popups and sheets
      without acting as Back, and clears the search of an app's settings (R2.3); Enter in the last field
      of a dialog is its Okay or Continue, and goes from any other field to the next;
    - a single instance: Shrimpl is one manager, so it never opens a second window of itself.
  - Two panes show when the window has room:

    | Window | Two panes from |
    |---|---|
    | Filling the screen (a tablet, an unfolded foldable) | 840 dp, Material's Expanded width |
    | Sharing the screen (snapped, split screen, a desktop window) | 1200 dp, Material's Large width, so the settings have room beside the list and every Googlebook window snapped to half the screen shows one pane (docs/DEVIATIONS.md) |
    | With a separating hinge (a dual-screen phone, a foldable half-open like a book) | always: one pane on each side of the hinge |

  - With two panes, the list and the detail are rounded cards on the window background, 24 dp apart.

    | Window width | List pane | Tiles across (R2.6) |
    |---|---|---|
    | Below 1600 dp | 412 dp, Material's list pane | three, each about 119 dp (124 dp on a phone) |
    | From 1600 dp, Material's Extra-large (every Googlebook's full screen) | 540 dp | four of the same size, since the detail has room to spare beside its 720 dp column |

    The detail takes the rest, so an app's settings always get at least a phone's width. The panes
    can't be resized; resizing the window keeps what each pane shows and any unsaved changes.
  - The Changelog (R14.7), the App icon picker (R2.7), build progress (R3.4), the sources of a
    custom icon (R10.1) and backing up or restoring settings (R11.12) open as a centered popup where
    the window shows two panes and as a bottom sheet where it shows one. In a window shorter than
    480 dp (a phone on its side) they are bottom sheets either way. Resizing the window keeps what is
    open and what was picked in it. Small dialogs are Material's at every size.
  - A new window opens at 1280 by 800 dp, centered, where the system lets an app choose (a desktop
    window), so it has room for two panes. It has no smallest size of its own. Android has no standard
    way for an app to open maximized (docs/BUILD_NOTES.md).
    *Outside code:* `shrimpl/src/main/AndroidManifest.xml`.
  - Every width, height and threshold, with its reason, is in docs/WINDOW_SIZES.md.
  - The detail pane shows an app's edit page (R2.3), the configuration page (R3) or Shrimpl's
    settings (R2.5), each replacing the previous one. The list is always one Back away: Back closes
    what the detail pane shows and leaves it empty; it doesn't leave Shrimpl. No page in the detail
    pane has a button that closes it, as it covers nothing.
  - Pages slide, in Material's forward and backward motion on its default spatial spring. With one
    pane, an opened page slides in from the end edge over the page it leaves, which moves a quarter
    of its width toward the start; Back runs it in reverse, and the predictive back gesture follows
    the finger. With two panes the list stays still and a new page slides in from the end of the
    detail pane. With the system's Remove animations, pages switch at once.
  - Empty states. With nothing open, the detail pane says to pick an app, or with none yet "Provide
    a website, get a custom app." with *Shrimpl as that!* in italics on its own line, and offers New
    app (R2.4). Empty-state text is exactly centered in each pane, so the two panes line up. With one
    pane, "No apps yet" and that line are centered together as one block between the top bar and
    the top of the New app button.
- R1.2 Kotlin only. The single exception: discovery injects JavaScript into a hidden WebView to read
  what only exists in the rendered page (R9.3).
  *Outside code:* a rule for the whole repository.
- R1.3 Material 3 in Jetpack Compose (latest stable, Expressive components where stable), dynamic
  color, light and dark themes.
  - Bottom sheets, and the popups that stand in for them beside two panes (R1.1), are on
    surfaceContainer, their cards and items on surfaceContainerHigh, and an open card on
    surfaceContainerHighest, in both themes (the design standard, color.md, "Surfaces").
  - Every bottom sheet opens at full height, with no half-open stop, and has a drag handle. Full height
    stops 56 dp below the status bar (or a desktop window's title bar), 24 dp below it in a window narrower
    than 600 dp, and right at it in one shorter than 480 dp, so a sheet never runs under it. A sheet slides away
    before it closes, whether by Done, a swipe, Back or Esc.
  - Action buttons are at the bottom end, in reach of a thumb, at every window size, and stay there
    while the contents scroll. The top bar has only the page's icon buttons.
    - They float over a page, or a sheet that fills its height, whose contents fade out under them
      across the 40 dp above (56 dp on My Apps, whose buttons are taller) and scroll clear of the fade: My Apps (New app, Fix all, Update all;
      R2.4), a web app's settings (Save and Discard, R2.3), Create app (Cancel while it searches,
      then Continue, then Create; R3.2, R3.4), the Changelog, App icon, and the list of apps to back
      up or restore (R11.12), in its popup too. Beside the list, Create app's and a web app's are at
      the end of the settings column (R3.5).
    - My Apps fades out at the bottom while no button shows too with one pane; beside the other pane only while one does.
    - On a web app's settings and Create app the buttons and the fade under them come and go together, at every window size: they fade in
      where they stand with the first change, and out once there is nothing left to do with them, at a third of the speed of Material's
      default (about 0.45 s), and at once with animations removed. Buttons that fade out can't be selected any more. Without them the page
      shows down to its bottom edge. Its last 104 dp stay free all the time, so nothing moves as they come (`ActionButtons`).
    - A sheet, popup or dialog as tall as its contents has them under the contents, which scroll once
      the window is too short for them, and then fade out over 56 dp, at most a quarter of
      their height, until their end.
    - What gets keyboard focus scrolls clear of the fade, or of a message over the buttons (R1.7).
    - Buttons and messages stay above the on-screen keyboard.
    - In a page less than 320 dp tall, such as a phone's on its side with the on-screen keyboard open, Discard, Save
      and Create app's buttons come after the last setting and scroll with it, without a fade, as over it they would
      cover what is typed in. The one that has the keyboard focus keeps it as the on-screen keyboard opens or closes.
    - The button that carries on is last. It is filled on a page and in a sheet, and a text button in
      a popup and a dialog. Buttons that don't fit on a line go on to the next.
  - The keyboard scrolls contents that have nothing to select, such as the apps of a build (R3.4) or the
    Changelog. While there is more than fits, the contents themselves are a stop for Tab, where the arrow keys
    scroll them. Page Up, Page Down, Home and End scroll them from there and from a control in them.
    From the first key on, a 2 dp outline in the primary color shows that they have the focus (WCAG
    1.4.11), 10 dp in from the sides of the sheet, popup, dialog or page and down to the buttons.
  - A sheet that asks something has Cancel at the bottom end, as its popup does, though a swipe
    closes it too: the same step has the same buttons in both.
  - A popup is centered, with 28 dp corners, its title at the top, text buttons at the bottom end, and
    the contents scrolling between them. It is 720 dp wide and at most 800 dp tall (480 dp wide for
    build progress and the sources of a custom icon), and stays at least 56 dp from the window's sides,
    title bar and bottom. Back, Esc or selecting outside it closes it, except while a build runs
    (R3.4).
  - The status and navigation bars (the 3-button bar included) are transparent with no contrast
    scrim, so the screen's body color shows through; their icons follow Shrimpl's Theme setting.
  - Navigation is Jetpack Navigation 3 with Material's list-detail scene strategy
    (`adaptive-navigation3`), not `ListDetailPaneScaffold`.
  - Content descriptions on every icon; font scaling supported.
  - Where nothing is listed, a text with its buttons is centered over what floats at the bottom, and
    scrolls clear of the fade (R1.3) when it doesn't fit, as with large text or in a low window
    (`CenteredEmptyState`).
  - The template stays on Views (T1.1).
  - Shrimpl's launcher icon is a white shrimp, its eye a hole that shows the background, on the
    Original background of R2.7, with a monochrome layer for themed icons.
- R1.4 Three install methods behind one interface (R6): System (the platform installer), Shevery and
  Root.
- R1.5 Shapes: rounded corners from Material's shape scale, one size per role, all defined in
  `ui/theme/Shapes.kt`, which also sets Material's theme shapes so dialogs, sheets, chips and
  tooltips follow.

  | Role | Corners | Used for |
  |---|---|---|
  | Search | fully round | text fields (R3.1) |
  | Control | fully round | buttons with a container: New app, Create, Save, Update all, Fix all, row buttons, the round button beside a text field, buttons in sheets and settings |
  | (chips) | Material's 8 dp | chips |
  | Item | 20 dp outside, 4 dp where grouped items meet | home tiles, settings groups, the Changelog's versions |
  | Picker | 16 dp | the field of a color picker and its grid |
  | Row | fully round | a home row's press, hover and selection highlight (R2.1) |
  | Notice | a pill when one line, at any text size; 28 dp when taller | notices (R3.3), messages (R1.7) |
  | Menu | 16 dp, and 12 dp for an item's highlight inside it | menus; also the press highlight of icon option tiles and custom icon sources |
  | Pane | 16 dp, tighter than sheets so the desktop layout stays crisp | the two-pane cards |
  | Surface | 28 dp | bottom sheets and dialogs |
  | Round | circle | app icons, badges, color swatches, progress marks, icon-only buttons without a container |
- R1.6 Settings wording, on the web app form (R3.3) and in Settings (R2.5):
  - A switch has a fixed label naming what it controls and a fixed description of what it does when
    on; the switch shows the state, and accessibility services announce it. The description says what
    off does only when that isn't simply "it doesn't happen". Its check, when on, is drawn in the
    track's color, so it shows on the thumb under every wallpaper theme, monochrome included.
  - A choice (dropdown or list) shows a description of the selected value.
  - A setting that applies only while one above it is in a given state always shows, greyed out and
    not selectable while that setting isn't, and its description then says what to change above
    ("Turn on Stay connected to use this", "Set Header color to Custom to use this").
  - Descriptions start with a present-tense verb and no subject (Keeps, Opens), say what changes
    for the user, and use "app" and plain words, not internals such as the user agent or ADB.
  - "Select" is the pointing verb, since Googlebooks have touch and a trackpad; labels are sentence
    case.
  - Pre-release builds (R14.8) is worded as the owner chose (docs/DEVIATIONS.md).
  *Outside code:* the wording of `shrimpl/src/main/res/values/strings.xml`, kept by review.
- R1.7 Messages: a short text about what just happened shows as a card. Where follows from how long it shows, at every window size:
  - One that stays until the user acts is at the top, in the column, over the notices (R3.3): first on the page, or under the heading of the
    section it is about, over that section's rows. In a sheet or popup it is under the title. The page scrolls to it once, as it comes.
  - One that goes by itself is at the bottom of the screen, over its contents and above its floating button, 16 dp in from the edges and at
    most 600 dp wide, centered.
  - It has the shape of a notice, its button where a notice has one (R3.3), an icon that is
    decoration, and the colors of what it is about: Success (a check in a circle), Error (a cross in
    an octagon) or Info (the design standard, color.md, "Status").
  - What it is about sets how long it shows (the design standard, components.md,
    "Which kind of message"), or longer where the
    user asked Android for more time to read or act:
    - something that worked or is good to know goes after 4 seconds, or after 10 with Undo, which
      takes it away when selected;
    - an error stays until its Dismiss is selected, or until what failed is tried again. One the
      screen shows too, as "Fix the highlighted settings first", goes after 4 seconds;
    - what worked but leaves the user something to do stays the same way: a restored signing key
      while apps are signed with the old one (R5.2), and restored settings while an app needs Fix
      (R11.12).
  - The card, as a notice's (R3.3), is neutral: the theme's highest surface container, with buttons in its primary color.
    Only the icon has the color of what the message is about (`ToneCard`; the design standard, color.md, "Status").
  - Any of them goes when swiped left or right, as a notice does (R3.3), which selects none of its
    buttons, and screen readers can dismiss it. It fades as it comes and goes, and where something is
    below or above it, that slides into its place.
  - It hides nothing for long: while one shows, the end of the page scrolls clear of it, and what has the keyboard
    focus on the page moves clear of it as it comes. When it goes with the keyboard focus on its button, the focus
    stays on the page, or in the sheet or popup, it was over.
  - One shows at a time, the newest: the one before it doesn't come back.
  - Screen readers hear it as it appears (a polite live region), an error with "Error" before it, as only
    its icon and color say so on screen. They hear a notice (R3.3) that appears the same way, once.
  - One that belongs to no screen shows on the screen in front, and with two panes on the list only.
  - The custom icon picker (R10.1), whose sheet or popup covers the page, has its own, under its title.
  - Shrimpl shows no Android toasts.
  - The web apps' messages look the same (docs/TEMPLATE_SPEC.md T3.5). They are all at the bottom, as the top is the website's.

## R2 Home

- R2.1 Layout and gestures.
  - A top app bar in the settings pages' large-title style (R3.5): the title "My Apps" in large
    type, then a layout switch ("Show as tiles" / "Show as list", R2.6) and a settings button at its
    end. With one pane the title shrinks to the usual bar size as the list scrolls; beside the detail
    pane the bar stays put.
  - Under it, an adaptive grid of the apps Shrimpl created: one column on phones, more on wide
    windows.
  - A row is borderless on the page background. Its pill (Row corners, R1.5) shows only as its press
    and hover highlight, and in two panes as the selection (the hover tint, so a tonal button on it
    stays visible).
  - A row holds: the installed icon (48 dp); the name, with no status text (accessibility services
    hear the status as the row's state, R2.2); the row button of its state (R2.2); and a
    more-options (three vertical dots) button (`Options for <name>`), lined up under the settings
    button, which opens the app's menu.
  - Build numbers are never shown.
  - A tap does what the app's state says (R2.2).
  - Right-click or long-press opens the same menu as the ⋮ button, and isn't a tap as well. A long-press vibrates as it opens,
    on rows and tiles alike, unless Haptic feedback is off (R2.5).
- R2.2 The list and app states.
  - The list comes from Shrimpl's records (R11) joined with the installed state, re-read on resume,
    when the records change and when a build or uninstall ends (not at each build stage). An empty
    list says "No apps yet". An app shows once its installed state was read, so one just created, or
    recovered after a reinstall (R11.6), never shows as not installed first. The list opens at its
    top and stays there as a notice or an app comes in above, unless it was scrolled.
  - Installed apps, and those in a window of Shrimpl's (R16), come first; apps that aren't installed follow under a "Not installed" label (as
    rows; tiles have no label, R2.6). Each group is in name order.
  - Each app is in one state, which sets everything below:

    | State | When | Row button | Tile badge (R2.6) | Accessibility state | Tap | Menu, in order |
    |---|---|---|---|---|---|---|
    | Another Shrimpl's | installed, built by another Shrimpl on this device (R11.14) | Migrate: Material's "swap_horiz", blue | blue "swap_horiz" | "Created by a different Shrimpl version" | opens the app (with Selecting fixes first: Migrate) | Migrate, Open, Uninstall |
    | Plugin unavailable | made by a plugin that can't be used now (R17.10) | a puzzle piece, yellow, which opens the plugin's page, or says what is missing when it isn't on the device | yellow puzzle piece | "Plugin unavailable" | the Default select action | Open, Edit, Uninstall |
    | Fix required | installed, signed with another key (R11.7) | Fix: a wrench, red | red wrench | "Fix required" | nothing (with Selecting fixes first: Fix) | Fix, Edit, Remove |
    | Update ready | installed, built from an older template (R11.4) | Update: an up arrow, green, right of the name | green up arrow | "Update ready" | the Default select action (with Selecting fixes first: Update) | Update, Open, Edit, Uninstall |
    | Rebuild ready | installed, with changes that wait for a rebuild (R11.12), and none of the above | Rebuild: Material's "refresh", green | green "refresh" | "Rebuild ready" | the Default select action (with Selecting fixes first: Rebuild) | Rebuild, Open, Edit, Uninstall |
    | Not installed | a record whose app isn't installed | Reinstall: Material's "replay", yellow | yellow "replay" | "Not installed" | nothing, and no tap is offered to accessibility services (with Selecting fixes first: Reinstall) | Reinstall, Edit, Remove |
    | Installed | none of the above | none | none | none | the Default select action (R2.5) | Open, Edit, Rebuild, Uninstall |
    | In a window (R16) | a web app in a window of Shrimpl's | none | none | none | the Default select action (R2.5) | Open, Edit, Add shortcut (while the launcher takes shortcuts, R16.8), Remove |

  - The ⋮ menu, the right-click menu and the long-press menu ("Show options") offer the same actions.
    With keyboard focus on an app, the Menu key and Shift+F10 open it at the ⋮ button, or on a tile where
    a long-press does. A tile that a tap does nothing on is a stop for Tab all the same, as it has no
    other way to its menu.
    The pending action is always first; Rebuild appears only when there is none.
  - Uninstall, here and on the edit page (R2.3), asks once: "Uninstall <name>?", "The app and its
    data will be completely removed from your device. You can select the box below to keep <name>
    in your app list if you wish to reinstall later.", with a checkbox "Keep in app list",
    unchecked, then Cancel or Uninstall. Once the app is uninstalled, it leaves the list
    unless the box was checked, which keeps it as Not installed. A turned-down or failed uninstall
    keeps it either way.
  - Remove, for an app in a window of Shrimpl's, asks once: "Remove <name>?", "The app and its data will be completely removed from
    your device. Its window closes, and its shortcut will stop working.", then Cancel or Remove (R16.6). For an app that isn't installed it doesn't ask.
  - Update rebuilds with the bundled template. Every build of an app, whichever button started it, has the changes that
    wait for one (R11.12). Reinstall builds the app signed with the current key,
    whatever key it had (R11.7).
  - A not-installed app's icon and name are greyed out (65 % opacity, so the name keeps 4.5:1
    contrast in both themes); its row button keeps its colors.
  - Row buttons are small icon-only buttons (48 x 32 dp, Control corners, a 48 dp touch target)
    whose tooltip names the action and the app. Each is in its status's badge colors
    (the design standard, color.md, "Status": one fixed pair for light themes and one for dark, 7:1 contrast; or as
    the Badge theme sets, R2.5), matching the tile badges. The two line icons (replay, up arrow) are
    weighted to match the solid wrench, as is refresh.
- R2.3 The edit page.
  - It offers every profile setting of R3.3 (the app ID is not shown) and the icon options (R10), on
    two levels: the seven categories, under the app's name, each
    with its icon and no description; then the settings of one, under its title. They show one level
    at a time in every window, as the app list takes the place of a second pane where there is one,
    and slide as pages do (R1.1), inside the detail pane beside the list. Save, once it shows, and
    messages stay in place.
  - Search is over the categories: the pill of R3.1's search
    and its round button, a magnifier that is off while the field is empty and an X, Clear, that empties
    it, 16 dp above the categories. Ctrl+F goes to the field, from a category back to the categories
    first. As the text changes it finds the settings with every
    word of it, as a part of a word and in any case, in their title, their descriptions, their
    menu's values or their category's title (`OptionSearch`), and shows them as working items under
    their category's title in the categories' place, or "No settings found" (a polite live region).
    The keyboard's search key hides the keyboard, and Esc clears the search. Keyboard focus on what
    it found, or on Clear, goes to the field then, never to another pane.
  - Back goes from a category to the categories, and ends a search first; only then does it leave
    the page. With one pane the top bar's arrow does the same.
  - The category on screen, the search and what is changed are kept as the window is recreated, also from two
    panes to one and back. Opening the page again starts at the categories.
  - Its ⋮ menu offers, pending action first as on home (R2.2): Reinstall (when not installed), Open
    and Rebuild (when installed), and Uninstall (when installed; asked as in R2.2, and the page closes
    when the app leaves the list) or Remove.
  - For an app in a window of Shrimpl's (R16) it offers Open, Add shortcut and Remove, as in R2.2.
  - General starts with the cards of R3.3 that pick how the app opens. Once another is saved, Save asks first, and an app opens
    one way at a time:
    - An installed app: "Convert <name> to a web app?", "You'll need to sign in again, because the native app's data will be
      deleted."; with settings in use that a window can't have (R16.5), "These settings won't
      work in a web app: Camera, Microphone and Stay connected."; and "Android will ask you to uninstall the native app.", a
      paragraph each, then Cancel or Convert.
      Android then asks to uninstall it. Once it is gone, its record is that of a window, and Android asks about a shortcut
      (R16.8). What it becomes is saved before Android asks: when Shrimpl ends meanwhile, or can't save the app after, it becomes a web app
      as soon as Shrimpl runs and finds it uninstalled, with no question about a shortcut. An app that is still installed an hour later was kept, and one that the
      user has edited, built, restored or uninstalled in Shrimpl since is what that made it. Turned down or failed,
      it stays installed, and the page is back at that card. One that isn't installed
      has nothing to uninstall.
    - An app in a window: "Convert <name> to a native app?", "You'll need to sign in again, because the web app's data will be
      deleted once the native app is installed.", then Cancel or Convert, which builds and
      installs it. The window goes with its data only once that has worked, and its shortcut then says
      "<name> is a native app now. Open it from your apps."; until then it stays as it was.
  - Saving the settings of an app in a window builds nothing: the window takes them when it next comes to the front.
  - For an installed app signed with another key (R11.7) it offers Fix, then Remove; a Caution
    notice says that saving or fixing uninstalls the app (its settings are kept, not its site data);
    and Save fixes it with the changes.
  - Changes that wait for a rebuild (R11.12) show as the app's settings, with nothing to save. Saving live settings leaves
    them waiting; setting one back to what the installed app has and saving takes it off the wait, with nothing built.
  - Rebuild, Reinstall and Fix in the menu build the saved settings. Changes that aren't saved stay on the
    page, still to be saved.
  - Once something is changed, Discard and Save appear: they float at the bottom end, as Create does
    (R1.3), on the categories and on each category, with one pane and beside the list. Ctrl+S does what
    Save does while it shows, as its tooltip says. Discard is a
    text button before Save. When a
    setting needs fixing first, Save says so and opens its category. When only live settings changed
    (R11.10) in an installed app, Save saves them at once, with nothing built. Otherwise Save first
    asks `Rebuild <name>?` ("Some of these changes only take effect once <name> is rebuilt. Shrimpl
    builds it again and updates it; the app's data stays."; Cancel or Rebuild), then rebuilds with
    the next build number and installs it as an update (same package and key, so the app keeps its
    data).
  - Changes not saved are discarded with Discard or on leaving the page, also for another app or page
    beside the list; recreating the window (rotation, resize) keeps them. A message (R1.7) then says
    "Changes discarded", with Undo, which brings them back unsaved, except where something newer was
    edited or saved since (`DiscardedChanges`). After leaving the page, the message shows on the screen
    in front and Undo opens the page again. It isn't said for an app that has left the list.
  - Keyboard focus stays on the page when Discard, Save or Undo go with it (R1.1).
  - The top bar of the categories has Backup or restore (R11.12) before the ⋮ button; a category's
    has neither. Menu's has its own (R3.3).
  - The page closes when its app leaves the list while it is open, from home or anywhere else.
- R2.4 New app, Update all.
  - "New app" opens the configuration page (R3), titled "Create app". Its tooltip names Ctrl+N.
  - New app, Fix all and Update all, 56 dp tall, and Create, Continue and Save, 40 dp tall as the buttons of sheets, share one design: a filled button with
    Control corners (R1.5) and an icon, in the theme's primary color (Update all in its secondary
    container color, with the up arrow of Update, R2.2).
  - Where New app sits: with one pane, at the bottom right of the list. With two panes, in exactly
    one place: in the empty detail pane, or at the bottom right of the list while the detail pane
    shows an app's settings or Shrimpl's settings (not while it shows the configuration page).
  - When two or more installed apps have a template update, "Update all" sits above New app in the
    list, the two the same width. It rebuilds those apps one after another; a failure doesn't stop
    the rest.
  - While Update all runs, the build sheet (R3.4) is titled "Updating apps…" and lists every app
    with its launcher icon, its name and where it is: "Waiting", the stage it is at with a spinner,
    "Updated" with the Success icon, or "Update failed" in the error color with the Error icon. Why
    goes to the log, and shows when that app is updated alone (R3.4). One whose installed copy is
    signed with another key says "Fix required", as in the list of apps (R2.2). The list and the buttons keep
    their place from the first app to the end, and a long list scrolls the app being built into sight.
  - Each app is built with the settings it has when its turn comes, also when trying again, as its
    own App options (R11.9) or another window can change them while the list is open. One that has left Shrimpl's list
    isn't built, and its row goes.
  - Screen readers hear what came of each app and when one waits for the user, not every stage (WCAG 4.1.3).
  - It ends on the same list, also when it is cancelled, here, in Android's installer or where it asks
    for "Install unknown apps" (R6.3), unless nothing has come of any app yet. The title
    reads "All apps updated", "Some apps updated" or "No apps updated", with no icon, since each row
    has its own. The app that was cancelled says "Cancelled", those after it "Not started", and the
    first that isn't updated scrolls into sight.
  - Done closes it. Try again beside it builds only the apps that aren't updated, in the same list.
    It isn't offered when each of those is signed with another key, since it would fail the same way
    (R3.4). When the chosen install method stopped working, a line over the list says so, and Use the
    system installer, before Try again, builds them with that (R6.2).
  - With the System install method, Update all first asks: "Android will ask you for permission to
    perform each update. To update your apps without prompts, switch your installation method to
    Shizuku or Root via Settings.", with Cancel and Update all. The Google Play build, which has only
    System, asks "Android will ask you for permission to perform each update" (R12.8).
  - Fix all (R11.7) sits in the same place and works the same way, and says "fix" where Update all says
    "update".
- R2.5 Settings, from the top bar button or Ctrl+,. Descriptions are quoted exactly and follow R1.6.
  Its top bar has Plugins (R17.9) and Backup or restore (R11.12) at the end.

  | Section | Setting | Values | Behavior |
  |---|---|---|---|
  | Appearance | Theme | System (default): "Follows the system's light or dark theme"; Light: "Always uses the light theme"; Dark: "Always uses the dark theme" | Light or dark only: every choice uses the wallpaper's dynamic colors (R1.3). |
  | Appearance | Badge theme | Shrimpl (default): "Each status keeps its own color"; Harmony: "Status colors are tinted toward your wallpaper's colors"; Mono: "Every status uses your wallpaper's main color" | Home badges and row buttons (R2.2, R2.6) only, not notices. Shrimpl: each status's fixed badge colors for a light or dark theme (docs/DESIGN.md, "Badge themes"). Harmony: both run through Material's harmonize with the theme's primary color, the hue turned up to 15 degrees and the tone kept, so 7:1 contrast holds. Mono: the theme's primary container and on-primary-container colors for every status, which the symbols then tell apart. |
  | Appearance | App icon | the current icon's name, with its preview at the end | Opens the App icon picker (R2.7). |
  | Installation | Method | System: "Android asks you to confirm each install"; Shizuku: "Installs silently through Shizuku/Shevery"; Root: "Installs silently with root access" (R6.2) | Shizuku and Root add the Request Shizuku / Request Root item. The Shizuku method is the Shevery method of R6.1, labeled with the name users know. The Google Play build has no Installation section (R12.8). |
  | Installation | Find installed apps | Find: "Adds apps built by Shrimpl that are missing from My Apps" | Adds them and says how many (R11.6). |
  | Behavior | Default select action | Edit (default): "Opens the app's settings"; Open: "Opens the app" | What a tap does on an installed app with no pending action, or with Selecting fixes first off. |
  | Behavior | Selecting fixes first | a switch, off by default: "When an app needs an update, fix or reinstall, selecting it does that instead." | On: tapping an app with a pending action (Fix, Update or Reinstall) does that action instead, in rows and tiles, and accessibility services hear the tap named after it ("Fix Example"). Off: the Default select action applies, and an app signed with another key or not installed still does nothing on a tap (R2.2). |
  | Behavior | Haptic feedback | a switch at the end of the section, on by default: "Vibrates when a long-press opens a menu" | On: a long-press that opens an app's menu vibrates (R2.1); the system's touch feedback setting still applies. |
  | About | "Shrimpl <version>" with the update state and "Select for changelog", which opens the Changelog, then Pre-release builds (R14.8) and Update check frequency; in the Google Play build "Shrimpl <version> for Google Play" alone (R12.8), where F-Droid installed Shrimpl the version alone (R14.10), and after Disallow the version and Update channel (R14.9) | R14.3 | Shrimpl's own updates from GitHub (R14). |

- R2.6 Tiles: the layout switch shows the apps as tiles instead of rows, and the choice is kept.
  - Tiles flow three across on phones (at least 100 dp wide, 8 dp apart, 12 dp in from the sides),
    more on wide windows. From the Medium width class (600 dp) a tile is at least 118 dp wide, near
    its phone width, so names aren't cut short: three across beside the detail pane, four from
    1600 dp (R1.1), six across a window snapped to half a laptop screen (about 850 dp).
  - A tile is a card with Item corners (R1.5) in the theme's container color, with no tint of its
    own: the icon (56 dp) and the name, 16 dp of space above and below. The name's line spacing above
    its first line and below its last is trimmed, so the space under it looks the same as the space
    above the icon.
  - With a font size above the default, a name may take a second line instead of being cut short.
    Every tile keeps two lines' height, so the tiles in a line match, with a one-line name centred;
    the number across doesn't change.
  - No status text: accessibility services hear the status (R2.2) as the tile's state.
  - A round badge on the icon's corner (28 dp with a 16 dp symbol), ringed in the tile's color,
    marks an app with a pending action, in the row buttons' colors (R2.2). The Not installed badge
    sits outside the dimmed icon, so it keeps its colors. Accessibility services skip the badge.
  - Uninstalled apps follow the installed ones in the same grid, greyed out as in rows.
  - Tiles have no ⋮ button or row buttons: a tap does what it does on a row, and right-click or
    long-press opens the row's menu (R2.2).
  - In two panes the selected tile takes the highest container color.

- R2.7 App icon: Shrimpl's own launcher icon, chosen from 24 that share the white shrimp of R1.3 and
  its monochrome layer.
  - The icons, in the picker's order: Original (the default: sky blue down to sea blue with three
    waves), then the same waves in Crimson, Poppy, Volcano, Coral, Flamingo, Sunburst, Honey, Lemon,
    Lime, Kelp, Jade, Tropic, Lagoon, Electric, Midnight, Twilight, Dusk, Ultraviolet, Candy, Magenta,
    Rose and Arctic, and last Clear, which has no background, so the wallpaper shows through.
  - Each icon is an activity alias of Shrimpl's activity, and exactly one is enabled. Original keeps
    the name the launcher entry had before (`.MainActivity`), so a home screen shortcut to it survives
    the update that brought the choice. The package manager's component states are the only record:
    a reinstall starts from Original.
  - The picker is a full-height bottom sheet, or a popup as tall as its icons beside two panes
    (R1.1, R1.3), titled App icon, with the note "Your home screen may take a moment to show the new
    icon. Some launchers remove a shortcut you placed." Its icons sit in as many columns of at least
    80 dp as fit and leave no row short (four on a phone, six in a wide sheet, eight in the popup):
    each a 56 dp circle with its name below, the one in use also labeled Current, and Clear on a
    grey checkerboard so its white shrimp shows. Tapping one selects it and rings it, as the web app
    icon tiles do (R10.1); the icons are one radio group.
  - Apply, enabled once the selection differs from the icon in use, switches the launcher entry
    without stopping Shrimpl; Cancel, Back, Esc, a swipe or selecting outside leaves it. In the sheet,
    Cancel and Apply float at the bottom end over the icons, which fade out under them (R1.3).

## R3 Configuration page

- R3.1 Address.
  - A Website field (URI keyboard, `https://` assumed without a scheme) with a search button beside
    it; the IME action searches too.
  - Text fields everywhere are filled Search pills (R1.5), with
    16 sp text and no outline; typing draws a primary edge, an error a red one with the message
    below. A field keeps one height whether its label rests in it or sits above the text, so a
    dialog never resizes when its field is focused.
  - The search button is a circle of the field's height, in the tonal container color.
  - Input that isn't a web address shows an error under the field, before any search.
- R3.2 Discovery (R9) progress and errors.
  - A checklist under "Searching…": Loading the site, Consulting the manifest, Researching
    permissions, Searching for icon. Finished steps get a check in the Success color, the current one
    a spinner, the others an empty circle, as in the build sheet (`StepLine`); each step shows for at least 0.5 s. Cancel floats where
    Continue does.
  - Only loading the site can fail, with a plain message under the step:

    | Cause | Message |
    |---|---|
    | 404, or an unknown host | "The site could not be found" |
    | another 4xx | "The site responded with an error" |
    | 5xx | "The site is unavailable" |
    | no connection | "No internet connection" |
    | no answer in 15 s | "The site took too long to respond" |
    | a certificate problem | "The site's certificate is invalid" |
    | the same at a private host, where the app asks (docs/TEMPLATE_SPEC.md T6.25) | "Android can't confirm this site's certificate. You can still continue, and the app will ask when it opens the site." |
    | on the local network, which Android keeps from Shrimpl (R9.4) | "This site is on your local network. Allow nearby devices for Shrimpl in Android's settings to search it." |
    | anything else | "The site couldn't be loaded" |

  - A 403 continues to the rendered pass, since bot protection often refuses plain requests but lets
    a browser in. Only if the rendered page is refused too does Researching permissions fail, with
    "The site denied the request".
  - On failure the heading reads "Search failed"; the search button becomes Retry (a refresh icon)
    until the address is edited; and a Continue button (defaults for the address) floats at the
    bottom, at the end of the settings column (R3.5) rather than of the pane. The Google Play build has no Continue for a site on
    the local network, which it can't open (R9.4, R16.7).
  - The address and the checklist are in the settings column, under the page's title: the field and the
    search button fill its width, and the words start where the section labels do.
- R3.3 Review: a form prefilled from discovery, laid out like the system settings.
  - Right under the page's title, below the section title Variant, cards pick how the app opens, one of them selected, those that install an app first. A new app starts with
    the native one of the standard build, and in Google Play's, where that needs a plugin, with the web app:
    - Native app, "Builds and installs a standalone APK on your device (recommended)", which only the standard build has (R12.8). A
      plugin that makes apps (R17.8) has one too: "Installed on your device by <plugin>".
    - Web app, "Runs in its own window without installing an app" (R16). For a site on the local network or this device it can't be
      selected and says "Can't open sites on your local network" (R16.7); the address is an error where it is selected already.
    - With one way alone, as in the Google Play build without a plugin, there are no cards, and no title.
    - A setting that only the other way has is greyed out and says "Select Native app to use this" (R1.6). One that no way has isn't
      on the page. The app keeps its value (R16.5).
  - Titled sections of tonal items 3 dp apart, each group with Item corners (R1.5): the first item
    rounded at the top, the last at the bottom, a lone item all round. Settings (R2.5) uses the same
    sections.
  - A section's title is in the primary color at 16 sp (Title Medium), after a 24 dp icon in the
    same color with 10 dp between them. The icon is decorative: a screen reader hears the title
    alone, as a heading. Variant has a triangle, a circle and a square, Identity a person, as the category General, Icon an image, Page a page, Blocking a block sign,
    Menu a menu, Permissions a shield, Power a bolt, Window a browser window; in Settings,
    Appearance has a palette, Behavior tune sliders, Installation a download arrow and About an info
    circle. The signing key's section on the APK Builder's page (R5.4) has a key.
  - Each item shows its value (summary, switch, menu value or color swatch); text, color, domain and
    window size values open dialogs. Nothing is collapsed. A text, domain or window size item ends
    in a chevron.
  - The dialogs of text, domains and window sizes have their fields under the title, then Cancel and
    Okay. They share one width, whatever they hold: 560 dp, or 24 dp from the window's sides
    (docs/WINDOW_SIZES.md). A window size has two fields, width and height, side by side.
  - The domains dialog says what the domains are for, then has a field that adds one, with a round
    tonal add button beside it as on Create (R3.1), off while the field is blank; the keyboard's
    Done adds too, and Okay adds what is still in the field. Under it are the domains, each a row
    of its own (Item corners all around, 4 dp apart, 56 dp tall as the field is), with an X that removes it and
    names it to a screen reader. Keyboard focus moves to the field after adding, and to a
    neighboring X after removing.
  - The color dialog has three tabs, buttons of one size and shape side by side, 8 dp apart (one choice,
    each button read as a radio button, the selected one's label bold), opening on Hues: Hues, hue across and white through the full color to black down;
    Grid, 12 by 10 swatches, grays on top and then each hue from pale to deep, read by name and shade
    ("Blue, shade 4"); and Slider, hue, saturation and brightness with their values. The labels are
    short so the three fit across a phone's dialog at the largest text size, shrinking (down to 11 sp)
    before they would be cut. Every tab's picker fills the same 12 by 10 area with 16 dp corners, so
    switching tabs doesn't resize the dialog; Slider centers its sliders in it, and at large text sizes
    the area grows to hold them. Hues and Grid each take a tap or drag anywhere on them, so the whole
    area is their touch target, and arrow keys move the choice. Under every tab: a circle of the chosen
    color (decoration: the field says it), the hex field (labeled "Hex") as a pill, and a round reset button the field's height, as on Create (R3.1). Reset
    sets the color found on the site when the app was created (the brand color for Background color,
    the theme color for Custom header color, R11.1), Shrimpl's default for an app created before these
    were kept, and the automatic black or white for Glyph color; it is off while the color is already
    that. The buttons are Cancel and Okay.
  - Each section has one wrap line for its items' text (description, error, discovery hint): 24 dp
    before the widest value, switch or chevron of any of its items, so no description runs into one
    and the section's text has one right edge. The line is measured, not fixed, so a longer value or
    a larger font moves it. The icon options are not items and are exempt.
  - The sections, in order, are the categories of the edit page (R2.3), with the same
    names, icons and order, all on the configuration page and one at a time on the edit page (R2.3):
    - **General:** under the title Identity, the name, Address (the start address) and Domains (the internal domains).
    - **Icon**, part of General with a title of its own: the icon options as preview tiles, then the selected
      option's settings (R10.1): Glyph color (`#FFFFFF` by default) and Background color (the site's brand
      color by default) for Brand and for a Website letter, Fill icon canvas for a Website image, Background
      color for Custom.
    - **Page:** Site layout, the user agent (Desktop, "Asks for the site's desktop layout";
      Mobile, "Asks for the site's mobile layout"). There is no Auto: a new app gets Desktop on a PC
      or a screen at least 600 dp across and Mobile otherwise, the rule the template's Auto uses
      (T6.12); an app stored with Auto shows that layout and keeps Auto until its page is saved.
      Header color (System, "Matches the system's light or dark theme"; Dynamic,
      "Uses the site's own colors", the default, T3.3; Custom, "Uses the color you choose below") and
      Custom header color (greyed out unless Custom, R1.6); Dark mode, a switch ("Shows the site dark, using
      its own dark design where it has one."), off for a new app and apart from the device's theme
      (T6.21); Pull to refresh, a switch ("Reloads the page when you pull down from its top", T5.12): an app
      with no choice stored, new or existing, shows it off while a mouse or trackpad is connected and on with
      touch alone (pointer precision, as the adaptive guidance decides, never the device type), and is
      stored only once the user flips it, so showing the default changes nothing.
    - **Blocking:** Ad blocking (Off, "Loads everything the site asks for"; Standard, "Blocks ads
      with EasyList", the default; Strict, "Blocks ads and trackers with EasyList/EasyPrivacy";
      T6.19, R15); Hide app banners, a switch, on for a new app ("Hides banners and popups that ask
      you to use the site's app", T6.22); last, Hidden elements, what the app hides with Hide
      element (T5.10), its count as the summary ("3 hidden", or "None"), opening a dialog that lists
      each element's label with an X, as the domains' does ("Show again" in its tooltip, heard with the
      label after it); its buttons are
      Show all again, which closes the dialog and says "Every hidden element shows again" with Undo
      (R1.7), and Done. With nothing hidden it says how to hide something in the app, or that
      Hide element isn't in any of the app's menus and where to put it back (T5.13). Elements are
      hidden only in the app; the page shows them again, and like any change, that waits for Save.
    - **Menu:** the app's context menus, arranged as on the Menu page in the app (T5.13): the buttons Empty, Link and Image, the lines of the
      menu they pick. A submenu, Add and "Menu settings" are pages under it, as in the app. Reset is an icon in the page's top bar, before the gear that opens "Menu settings".
      Add floats at the bottom end of the menu's page and of a submenu's, between Discard and Save once something is changed (R2.3).
      In search results Menu is one item that opens its page. As with any setting a change waits for Save (R2.3), and an installed app takes it without a rebuild (R11.10).
      With a plugin that doesn't follow the setting it is one greyed item, "Context menu", with the reason.
      The configuration page leaves the category out.
    - **Permissions:** Microphone ("Lets the site ask to use the microphone"), Camera, Notifications and
      Location, off by default, described as in the app's own settings (T5.8); one that discovery turned
      on shows the line naming where that came from instead.
    - **Power:** Stay connected, a switch, off by
      default ("Keeps chat, calls and audio going while the app is hidden. Shows a
      notification.", T8.5); Pause when the screen is off, a switch greyed out unless Stay connected is on (R1.6),
      on by default ("Pauses the site when every screen is off. A closed lid with a monitor
      connected keeps it running.", T8.3); Pause in battery saver, a switch, on for a new app. An existing app
      keeps the values it has.
    - **Window:** Allow multiple windows ("Lets the app open in more than one window", off by
      default), default and minimum window size.
  - Site keyboard shortcuts (`appShortcuts`) are not editable in the form; a profile keeps any it has.
  - Values discovered with low or medium confidence say where they came from (a permission only when
    discovery turned it on); discovery's notes appear as Info or Caution notices at the top, over Variant, and the status code or
    words of a site that refuses web apps go to the log.
  - Every field is validated as the user types, by the core validator (R4.2).
  - Notices (here and on home, R11.7) have Notice corners (R1.5):
    - Every notice has a Dismiss button (never an X) and is also dismissed by swiping it left or
      right, with a finger, a mouse or two fingers on a trackpad; it fades on the way (`SwipeAway`). Only what asks for a decision, such as a dialog, can't be
      swiped away.
    - A notice that goes shrinks and fades away, its spacing with it, so what follows slides up into
      its place. So does one that no longer holds, such as the notice of apps signed with another key
      once they are fixed; one that turns up on an open page grows into its place (`NoticePresence`).
    - Where its buttons go, and a message's (R1.7), depends on how many there are and how long the text is:
      - one button is beside a one-paragraph text that takes at most two lines there, both centered;
      - one button of a longer text is in a row of its own under it, and so are two, however short the text;
      - two are never split: Dismiss, then the other (such as Open settings), together at the end,
        their labels 40 dp apart in a window with one pane and 48 dp with two
        (docs/WINDOW_SIZES.md);
      - where two don't fit on one line, as with large text on a phone, the other goes above Dismiss.
    - The last button's label ends 28 dp from the card's end, where the corner begins to curve,
      wherever the button is. A text has at least 12 dp above and below it, and so do the labels
      under it: a card of one line is 56 dp tall, and one of two lines beside its button 64 dp.
    - A site that needs a Google sign-in gets a Caution notice: "Google blocks signing in from web
      apps. To use your account, install the site from Chrome's menu." Its button, Open in Chrome,
      opens the start address in Chrome, where the user can sign in and install the site as an app
      (Android lets no other app start that install). Without Chrome it reads Open in browser, the
      text says "the browser's menu", and the default browser opens; with no browser, a message
      (R1.7) says so. Create stays available.
- R3.4 Create builds, signs and installs (R8, R6), in a bottom sheet, or a popup beside two panes (R1.1).
  - A web app in a window of Shrimpl's (R16) is only saved: the page closes, the list says "<name> created", and Android
    asks about its shortcut (R16.8). Where WebView can't keep sites apart (R16.4), nothing is saved and a message says "Web apps need a
    newer version of Android System WebView", as when one is opened there.
  - Its title: "Creating an app for <name>…", "Updating <name>…" for an update, or "Reinstalling
    <name>…" for a known app that isn't installed. Update all and Fix all have a list of their apps in
    place of all this (R2.4).
  - It shows each stage (drawing, building, signing, checking, installing; each on screen for at least
    0.5 s) with the marks of a search's steps (R3.2), or the failure with the Error icon (R1.7).
  - While a plugin builds, a line under the title says so, and that it may pause while Shrimpl is in the background. When the plugin fails or
    doesn't answer, the failure adds "Your choices are saved until you close this."
  - While it builds, only Cancel ends it: Back, Esc, a swipe and selecting outside do nothing. At any
    other step they do what its Cancel, Close or Done does.
  - While it builds, one row of buttons sits under the stages at every step, so the sheet or popup keeps
    one height until the build ends (R6.5); Cancel there is unavailable while the system's own screen is
    in charge. Only the change to the result changes the height, and it eases there.
  - On success: "App updated", or "App installed" for one that wasn't installed and "App fixed" after
    Fix (R11.7), over the app's launcher icon and name with the Success icon, then Done and Open, which starts the app and closes the sheet. No
    build number (build numbers are internal, R11.3). A new app from the Create app page instead drops
    the user back on the app list, after the one-time backup prompt (R5.3). When the build fails or is
    cancelled, that page stays, with everything entered on it.
  - When Android refuses the install because the installed copy is signed with another key (every
    install method passes on the code `INSTALL_FAILED_UPDATE_INCOMPATIBLE`), the failure reads "Can't
    update this app" and explains, in place of Android's message, that a different Shrimpl install
    created the app: import that signing key on the APK Builder's page (R5.2), or select Fix (R11.7) to uninstall
    and rebuild it, keeping its settings but not its site data. Fix shows only when Shrimpl has the
    app's record; without it the text says to uninstall the app and create it again. Try again isn't
    offered, since it would fail the same way. For an app that a plugin made, the text names the plugin's key and the plugin's page instead.
- R3.5 The page layout, shared by the configuration page, the edit page and Settings (R2.5): one
  column and one top bar from the same code, so the pages always match.
  - Beside the list (two panes) the column is at most 720 dp wide, so a description beside a value
    runs about 70 characters a line, and centred, at least 24 dp from the pane's sides. A floating
    button (Continue, Create, Save) is over the column's bottom end, and the page fades out under it (R1.3).
  - With one pane (a phone, or any window too narrow for two panes), or in a pane too narrow for a
    360 dp column, the form takes the full width (16 dp margins), its floating button and fade the
    same. With one pane it is at most 924 dp wide, centred, with the top bar's arrow and buttons
    over it and the floating button at its end, so the settings fill every Googlebook window snapped
    to half the screen (docs/WINDOW_SIZES.md).
  - The top bar holds the page's title (the app's name, Settings, or Create app) in large type and the page's
    buttons on one line.
  - With one pane a back arrow always starts the bar; as the page scrolls, the title shrinks to the usual size
    and the bar takes the container color.
  - Beside the list the bar stays put while the page scrolls under it, in the pane's color, with no
    divider, also in a pane too narrow for the column, where the page fills the pane. The title
    starts where the section labels do, over their icons, 4 dp inside the column, and the bar's last
    button ends as far inside the column's other end, going by what shows of its icon. The bar has
    no X: opening something else takes the page's place, and Back closes it. A back arrow starts
    the bar, where the title does on other pages and with the title after it, only where there is a
    page to go back to: from Create app's settings to its address, from a category of the edit page
    to the categories, or to a page this one was opened over with one pane.

## R4 Modules

- R4.1 The Gradle modules: `:core` and `:core-apk` (Kotlin JVM), `:apk-builder` (Android library, the APK
  builder), `:webapp-runtime` (Android library, the window of a web app, docs/TEMPLATE_SPEC.md T1.4), `:template`
  (Android app, the web app around it) and `:shrimpl` (Android app, the manager). Both apps
  depend on `:core`. `:webapp-runtime` names neither app and declares no activity. `:apk-builder` depends on `:core-apk`, which makes the APKs, and bundles the
  template's release APK (R8.1); neither depends on `:shrimpl`, and `:core` on none of them, so that a
  Shrimpl without the APK Builder has none of it, and another app can hold it.
  *Outside code:* `settings.gradle.kts` and each module's build file.
- R4.2 `:core` and `:core-apk` MUST NOT import `android.*`, `androidx.*` or `com.google.android.*`. `:core-apk` holds
  `ManifestPatcher`, `WebAppBuilder` and `SigningKeys` (R5, R8). `:core` holds:
  - the profile model, JSON codec (kotlinx.serialization) and validator with field-level messages
    (at most 200 domains, an https start address covered by them, colors, window sizes,
    shortcuts), and derived values (header darkness, automatic glyph color, allowed origin rules,
    notification channel ID, the session config);
  - `DesktopSessionController` (T2);
  - the discovery rules (R9.2), icon geometry and SVG glyph handling (R10);
  - the web app records (R11) and the editing model (`WebAppDraft`);
  - what is where in a web app's APK (`WebAppApk`), which records and recovery (R11.6) need without a builder.
- R4.3 The tests of `:core` and of `:core-apk` each reach at least 95 % line coverage (JaCoCo, verified by their
  `check` tasks); they include the patcher and builder run against the real template release APK, and
  discovery on stored fixtures of three real sites and a made-up one.
  *Outside code:* `core/build.gradle.kts` and `core-apk/build.gradle.kts` (JaCoCo verification in `check`).
- R4.4 Dependencies are those in `gradle/libs.versions.toml`: for `:core` only kotlinx-serialization-json,
  for `:core-apk` only `:core` and apksig, for `:apk-builder` only those two modules and
  kotlinx-coroutines, for `:template` and `:webapp-runtime` exactly T1.1's. A new runtime dependency MUST satisfy R0 and is recorded
  in docs/BUILD_NOTES.md.
  *Outside code:* `gradle/libs.versions.toml` and the modules' build files.
- R4.5 The minimum, target and compile SDK are named in one place, `gradle/libs.versions.toml`, which every
  Android module reads, so they always change together.
  *Outside code:* `gradle/libs.versions.toml`; checked by `scripts/check_rules.sh`.
- R4.6 A backend is a way to have web apps. The APK Builder (`:apk-builder`), included in the standard build
  (R12.8), makes installed apps; Shrimpl's own windows (R16) are another.
  - Shrimpl's pages, and its records, know only the `Backend` interface, and never ask which backend it is, so another one needs no
    change to them. It opens an app, has the card that offers it (R3.3), says which settings its apps can have, whether they are apps on
    the device, whether they can open the local network (R16.7), whether one has an update (R11.4), whether Android asks about each
    install (R2.4) and, in its own words, why it can't
    make or open any now, and holds the key it signs with (R5), if it signs.
  - A backend is one of two kinds. One that builds (`BuildingBackend`) does a piece of work for one or several apps and says how each
    goes, and uninstalls an app. One with nothing to build (`DirectBackend`) is told of each app that is saved: a new one, a changed one
    or one that was another backend's, and removes an app with its data; such an app is there at once and nothing of it ever waits for a
    build. When an app moves to another backend, the one it leaves is asked first and cleans up afterwards. Shrimpl draws the
    icons, keeps the records and works out from the device what is installed. Settings chooses among the install
    methods (R6.2) through `InstallMethods`. Outside the standard build's packages `backend`, `store`, `install` and
    `update`, nothing in Shrimpl names a class of the builder's, or a class or member of Shrimpl's that leads to
    them (`scripts/check_rules.sh`).
  - An app whose backend this Shrimpl doesn't have, as of a later version's kind, stays in My Apps with Open, Edit and Remove. Open
    says "This version of Shrimpl can't open this app", edits are saved, and Remove takes it off the list. One that was built keeps its key, and
    what needs a build waits for one, so that nothing is lost when the backend is back. A build that needs a
    builder this Shrimpl doesn't have ends with a text that says so. An installed app opens without its builder. R17.10 has more for
    the apps of a plugin.
  - What another version of Shrimpl wrote is read as far as this one knows it: a setting it doesn't know is left out, and a choice it
    doesn't know is the default. Only what a person wrote by hand is read strictly.
  - A backend may ask for an app before the one before it has ended. For each it asks first and says how it ended
    last, once.
  - A web app's record names its backend (R11.1), which builds it again and uninstalls it. One saved before
    there were backends belongs to the included APK Builder.
  - `:apk-builder` names nothing of Shrimpl's: the installers of R6 that need a store's permission (Shizuku,
    Root) are passed to it, and so is who may answer the apps it builds (R11.9).
- R4.7 Shrimpl's own work, such as following installs, scheduling checks and keeping the block lists, starts in its main
  process alone. Android creates the application in each process an app has.

## R5 Signing key

- R5.1 On first use Shrimpl generates one RSA 3072 key with a self-signed certificate (CN=Shrimpl
  apps; an older key keeps its own, CN=Shrimpl web apps), stored as PKCS12 in app-private
  storage; the file's random password is encrypted with an AES key in the Android Keystore.
- R5.2 The key's settings are on the APK Builder's page under Plugins (R17.9), where it is the same whether the builder is part of Shrimpl or a
  plugin app. "Export…" writes the PKCS12 through the Storage Access Framework, protected by a
  password the user types twice (at least 8 characters). "Import…" replaces the key after
  its password. Password fields hide what is typed, briefly showing each character only when the
  system setting to show passwords is on, and hold it in memory only, never in saved state. Import
  asks for confirmation when apps exist and the imported key differs (they could no longer be
  updated), and when the current key can't be read, which a copy can replace then. The question says it when there is no copy of the current key. An import that fails or is cut short leaves the current key as it was. A message (R1.7) says what came of either in a fixed sentence, whatever Android's
  reason, which goes to the log.
- R5.3 After the first app is created whose signing key has no backup, a prompt explains why to back up, with "Back up now", which opens the page of the builder
  that keeps the key (R17.9), and "Not now". It names what the key would go with: Shrimpl, or the plugin that keeps it. So it does after one that Android installed without Shrimpl (R11.13), or that was in the list but never built, as a
  restore leaves it (R11.12). It comes once: a window that
  opens shows it again only as long as nobody has answered or closed it, as when Shrimpl ended before that.
- R5.4 The APK Builder's page shows the start and the end of the signing key's SHA-256 fingerprint (its certificate's), with a button that copies all of it. On screen
  the key and its certificate are both "signing key".

## R6 Install methods

- R6.1 One `Installer` interface (install, uninstall, availability) with three implementations, all in
  the standard build only (R12.8):
  - **Session:** `PackageInstaller` sessions; REQUEST_INSTALL_PACKAGES. Sessions ask for
    `USER_ACTION_NOT_REQUIRED`, but Android still asks the user to confirm every install and every
    update (the emulator's `BuildAndInstallTest` taps Update), hence R2.4's warning.
  - **Shevery:** a Shevery user service running `pm install -S` with the APK piped in; no prompts.
    The service refuses every install and uninstall that doesn't come from Shrimpl's own app ID, so no
    other app can use the shell's permissions through it.
  - **Root:** `su -c pm install -S` with the APK piped in; `pm uninstall` for uninstalls.
- R6.2 Settings has one Method choice: System (default; every install asks for confirmation),
  Shizuku (the Shevery method, silent, through ADB) or Root (silent, through superuser), described
  in R2.5. The Google Play build installs nothing, so its Settings has no Installation section (R12.8).
  - Choosing Shizuku or Root shows a Request item (Request Shizuku with "Asks Shizuku for access",
    or Request Root with no description; button Request). Success turns the button into Success (green); failure shows "Failed to
    acquire root" / "Failed to acquire Shizuku" in red and the button becomes Retry (red). The button keeps
    one size in every state, a spinner in its centre while the request runs, so it doesn't move.
  - If the chosen method fails at install time, Shrimpl says so and offers the system installer for
    this install, or for the rest of an Update all or Fix all (R2.4). Once chosen, it holds for that
    run: also when "Install unknown apps" comes up, and for trying again.
- R6.3 The Session method needs "Install unknown apps"; if it's missing, the build sheet explains it,
  opens the setting and continues when the user returns. Fix finds out before it uninstalls the app
  (R11.7).
- R6.4 Uninstall uses the selected method (Session: the system's uninstall dialog).
- R6.5 With the Session method, the install waits for the system's confirmation.
  - Turning it down ends the build quietly: the sheet closes and nothing is saved (Update all
    stops and lists what became of each app, R2.4). Only a Fix that has already uninstalled the app says so
    instead (R11.7).
  - If the user leaves the confirmation unfinished and comes back to Shrimpl, the waiting step reads
    "Waiting for you" in place of Installing (or Uninstalling), Show installer (opens the confirmation
    again) fades in beside Cancel, and Cancel becomes available.
  - Once the user has agreed, there is nothing to bring back, and closing Android's screen would stop the install: the
    step reads Installing again without Show installer, however long Android takes, and Cancel stays available. A
    question that Android asks while it works, as Android 17 can about an app's developer, shows as before.
  - A build waits only for its own confirmation, also with a build in each of two windows: "Waiting for you",
    Show installer and Cancel are about that one.
  - Android doesn't tell two confirmations apart and would show the one that is open again in place of a new one.
    So opening another one closes the open one first, another app's included, without answering it. Show installer
    brings back one of Shrimpl's; showing the same one again closes nothing.
  - Cancel abandons the install session and waits for Android's last word, as Android finishes an
    install that is already running. The step reads "Cancelling" meanwhile, and another Cancel changes nothing.
    The build ends as installed then, with its record, and as cancelled otherwise. When Android says nothing
    (10 s for an install, 2 s for an uninstall), what is installed decides. Either way the run stops there.
  - It counts as left unfinished once Shrimpl has stayed in front for 1.5 s after the confirmation
    covered it (approving also brings Shrimpl back, and the install usually ends first), or for 3 s
    when it was never covered (a confirmation in a window beside Shrimpl). The confirmation opening
    doesn't count.

## R7 The template in Shrimpl

The template's behavior is docs/TEMPLATE_SPEC.md. What Shrimpl relies on:

- R7.1 The template reads its profile from the asset `assets/shrimpl/profile.json` once at
  application start and fails loudly (a crash with a clear message) if it is missing or invalid.
- R7.2 Labels come from the patched manifest (application label) and the profile (task description,
  notification channel, the site's shortcut group).
- R7.3 The manifest declares the superset of permissions and features (T4.2); code for a disabled
  capability never requests its permission. Stay connected's foreground service permissions (T8.5)
  count as a capability: the builder keeps them only with Stay connected on, and the microphone and
  camera service types only when the profile also allows that device.
- R7.4 The launcher icon is an adaptive icon whose background, foreground and monochrome layers, and
  the notification icon, are `nodpi` PNG drawables, placeholders in the template. The release build
  shortens resource paths (`res/K8.png`), so the builder, and recovery (R11.6), find each icon's file
  through the APK's resource table (`resources.arsc`) by its resource name; a core test checks that the
  template's table names all four and that the template has their files.
- R7.5 `<layout>` sizes, the launch mode and the multi-instance property are manifest values the
  patcher rewrites.
- R7.6 The template's package is the placeholder `com.valghora.shrimpl.template`; its namespace is
  fixed at `com.valghora.shrimpl.webapp`, and the library's at `com.valghora.shrimpl.runtime`, so classes keep their
  names in every web app.
  *Outside code:* `template/build.gradle.kts` (applicationId and namespace), `webapp-runtime/build.gradle.kts` (namespace).

## R8 Building a web app (on the device)

- R8.1 `:apk-builder` bundles the template's release APK, built in the same Gradle invocation, as
  `assets/template/template.apk`, with its version (R11.4). It is unsigned: every web app is signed
  with Shrimpl's key (R8.3), and with no key in it the template is the same whoever builds it, which
  keeps Shrimpl's own builds reproducible. Shrimpl copies it out once per install
  of itself (an update included), never keyed on the version alone, so a new build of Shrimpl always
  builds web apps from its own template.
- R8.2 Manifest patching (binary XML, in `:core-apk`): package `com.valghora.shrimpl.app.<appId>` (and
  every string derived from the template package), the literal label, versionCode = build number,
  versionName = `<template version>.<build>` (for example `1.0.0.12`, R11.8), removal of disabled permissions
  and features, launch mode, `<layout>` sizes and the multi-instance flag.
- R8.3 Assembly replaces `assets/shrimpl/profile.json` and the icon PNGs, keeps every other entry and
  its compression, drops old signatures, and signs with the Shrimpl key using apksig (v2 and v3 as
  apksig chooses for minSdk 36).
- R8.4 Before installing, verify the signature (`ApkVerifier`) and that the package and label read
  back from the patched manifest are the intended ones; fail with a clear message otherwise.
- R8.5 Host tests in `:core-apk`, against the real template release APK: package rename, label,
  versions, permission stripping, window values, profile and icon replacement, signature, stable icon
  paths, no native code (R0), and `aapt2 dump badging` when the SDK is present.
- R8.6 Building runs off the main thread, can be cancelled before install, and reports its stages.

## R9 Discovery (on the device)

- R9.1 Input: a URL. Output: a draft profile in which every field carries a source and a confidence
  (high, medium, low), plus notes with a level (info or caution).
- R9.2 Static pass (rules in `:core`, network in `:shrimpl`): fetch the page following redirects and
  read the HTML head (title, `application-name`, `apple-mobile-web-app-title`, `og:site_name`,
  `theme-color` with media, manifest link, `mask-icon`, icon links, `apple-touch-icon`) and the web
  manifest (name, short_name, start_url, theme_color, background_color, icons). Rules:
  - name: manifest short_name and name, then the head's names, then a cleaned title;
  - start address: the manifest's start_url on the same site, else the requested address; an auth
    redirect keeps the requested path;
  - internal domains: the registrable domain from the bundled Public Suffix List;
  - simple-icons, by name and not bundled: the slugs of the site's own names, then the domain word,
    looked up at `https://cdn.simpleicons.org/<slug>` (at most 4 requests), in the standard build (R12.8);
  - icon: the simple-icons glyph, then mask-icon, a maskable manifest icon, the largest icon, a letter;
  - icon background, the brand color: the simple-icons color, else the first colorful value among
    the mask-icon color, manifest theme_color, theme-color meta, CSS brand variables (R9.3), button
    colors and manifest background_color, else any non-white theme color, else blue gray;
  - no header color is suggested (apps default to System);
  - notes for pages that refuse WebViews and for Play Store redirects;
  - instead of the WebView note, a Google sign-in note carrying the start address (R3.3) when the
    site is google.com or one of its subdomains, the WebView pass went to accounts.google.com, or the
    rendered page shows Google's refusal (`disallowed_useragent`, `Couldn't sign you in`, `This
    browser or app may not be secure`).
- R9.3 Rendered pass (SHOULD), in a hidden WebView with desktop (light and dark, as a web app's Desktop layout presents itself, docs/TEMPLATE_SPEC.md T6.1) and phone viewports:
  CSS custom properties named brand, primary or accent (ranked in `:core`), visible button colors,
  and use of getUserMedia, Notification, Push, WebRTC and geolocation (suggesting microphone,
  camera, notifications and location). At most 20 s in total; on timeout the static result stands.
  Reading a loaded page has its own 3 s bound, so a page that keeps its renderer busy ends its visit.
  The three visits share cookies; the search deletes every cookie and all web storage when they end,
  however it ends. The dark and phone visits run side by side after the desktop one, and the static
  manifest loads during the visits.
  WebView exposes no per-request resource type, so request types come from resource timing (`xhr`,
  `fetch`, `script`, ...) and WebSocket hosts aren't seen; the visit's HTTP status is known only when
  it is an error (400 or above).
- R9.4 Network: HTTPS only (http is upgraded), 15 s per request, 5 MB per response (scripts have a
  20 MB budget, fetched four at a time without passing it), no cookies kept.
  - From Android 17, a site on the local network (a private address, a name that leads to one, or a
    `.local` name) needs ACCESS_LOCAL_NETWORK. Shrimpl asks for it once such a site is searched, and
    never for another. Turned down, the search ends with R3.2's message, unless a VPN is on, which may
    lead to the address without it. Retry asks again, as long as Android lets it.
  - The Google Play build doesn't have the permission (R12.8): there a search of such a site ends with "This version of
    Shrimpl can't open sites on your local network", on every version of Android, also when a public address
    redirects there. The hidden browser gets the empty 403 of a blocked request for a private host
    (`PublicAddress.isPrivateHost`). What it can still reach there before Android 17: a redirect, a public name that
    leads to a private address, WebSockets and WebRTC, as in docs/TEMPLATE_SPEC.md T1.4.

## R10 Icons

- R10.1 Options, shown as a row of preview tiles labeled Brand, Website and Custom; tapping one
  selects it and rings it (no other mark). The Google Play build has no Brand: it looks up no brand, and a new app gets the
  Website icon (R12.8).

  | Option | What it is | Its settings |
  |---|---|---|
  | **Brand** | the simple-icons glyph (or the site's mask-icon glyph) in the Glyph color on the Background color. The default when found; not shown when the site has no brand glyph. | Glyph color, Background color |
  | **Website** | the site's own icon: the best square web manifest icon, apple-touch-icon or icon link of at least 192 px (R9.2); a letter on the background color when the site has none. Selected when there is no brand glyph. Changing the name updates a letter icon. | for a letter, Glyph color and Background color, as for Brand; for an image, Fill icon canvas: a switch, on for maskable manifest icons, that enlarges the image to fill the whole icon shape instead of keeping it inside the safe zone |
  | **Custom** | a dashed tile with a plus until an icon is picked. Tapping it (empty, or again once selected) opens a sheet, or a popup beside two panes (R1.1), with Cancel, of sources: Photos (the Photo Picker) and Files (any image), cropped to a centered square and filling the icon shape, and every installed icon pack (R10.2). What goes wrong, such as an image that can't be read, is said in the sheet or popup itself (R1.7). | Background color, behind and around the picked image |

  An image can be any size: a large one is made smaller as it is read, so that a camera's photo or a website's icon takes
  at most 64 MB. Android has some files whole in memory first: an interlaced PNG, a progressive JPEG, a lossless or
  transparent WebP, a GIF or a HEIF photo. Such a file may have as many pixels as a photo of 50 megapixels, 8192 x 6144,
  which takes up to 192 MB. A file over 20 MB, or an image too large or too long for these limits, counts as one that
  can't be read.

  The selected option's settings show under the tiles.
- R10.2 Icon packs: installed apps answering the launchers' `org.adw.launcher.icons.ACTION_PICK_ICON`
  request, shown with their own app icon and name. Choosing one opens the pack's own icon picker,
  which hands back a bitmap (or an image URI the pack itself serves; any other URI is ignored); the
  icon keeps its own shape. Packs that don't answer
  that request aren't listed.
- R10.3 Rendering: adaptive background and foreground layers at 432x432 px (foreground inside the
  66 % safe zone, or 80 % for maskable images), a monochrome layer (the glyph or letter; a letter for
  images), and a 96x96 px white notification icon. Letters use the system bold font; none is bundled.

## R11 Data and versions

- R11.1 A record per web app, as JSON in app-private storage, written atomically:
  - the profile;
  - the icon options (brand glyph, website icon, custom icon, which is selected), images as centered
    square PNGs of at most 512 px next to the record (unused ones deleted on save), and the icon the
    last build used;
  - the package name, the build number, the template version it was built with, and created and
    updated times;
  - the colors discovery found on the site when the app was created (its brand color and theme
    color), which the color dialog's reset button returns to (R3.3); a record saved before they were
    kept has none;
  - the changes a restore left for the next rebuild (R11.12);
  - the backend that made it (R4.6).

  Older profiles and records are upgraded when read.
- R11.2 The app ID comes from the name (lowercase letters and digits, starting with a letter),
  deduplicated with a numeric suffix, and is fixed at creation. The IDs of installed web apps that aren't in the
  list are taken too: the new app would otherwise replace one, or be refused for its key. So are those of new apps
  whose builds the user hasn't closed, which Try again can still install (R11.13).
- R11.3 A rebuild's number is one more than the record's or the installed copy's version code, whichever is
  higher, as another Shrimpl can have built the app since and Android refuses an older one; a failed
  install doesn't use one up. A live setting (R11.10) changed while the app is rebuilt keeps its newer value.
- R11.4 The template version is `shrimpl.templateVersion` in `gradle.properties` (R11.8), and its code
  is the template's versionCode.
  - It MUST be raised whenever template code or resources change (R11.8).
  - A version is never reused, even for a build that was thrown away (apps built with it would show
    no update). A raise with no template change is allowed, to offer every installed app an Update.
  - Records built with an older version are in the Update ready state (R2.2); Update rebuilds with the
    bundled template.
- R11.5 Shrimpl never reads or modifies web apps' private data.
  *Outside code:* a rule that no code reads web apps' data.
- R11.6 Recovery after Shrimpl is reinstalled, with a builder: the included one or a plugin's (R4.6).
  - Each built web app carries what is needed to list it again: its profile, and its icon options as
    `assets/shrimpl/icons.json` with their images beside it (from template version 7; the builder
    adds them, `WebAppSpec.extras`, not the template).
  - On its first start with no records, Shrimpl reads every installed `com.valghora.shrimpl.app.*`
    APK and rebuilds its record: profile, icon options, build number (versionCode), template version
    (versionName) and signer. Apps built before icons.json come back with their drawn launcher icon
    as a Custom icon. An APK that can't be read, or whose entries are too large, is skipped.
  - This search runs once on its own, so apps removed from the list stay removed.
  - A recovered app belongs to the builder that signs with its key (R4.6).
  - Any app can take a web app's package name, so a recovered record whose APK isn't signed with
    a builder's current key is unverified until a build installs it (`WebAppRecord.unverified`,
    `trusted`). The App options provider (R11.9) doesn't answer an unverified app, and any build of
    one (Reinstall, Fix, Update, Save, the all-apps buttons) first asks "Rebuild <name>?" (or how
    many apps, when several): Shrimpl found it after it was reinstalled but can't tell a Shrimpl
    made it. Rebuild goes ahead; Cancel builds nothing. Migrate asks its own question in place of this one (R11.14).
  - Find installed apps, in Settings (R2.5) while this Shrimpl has a builder, searches again when the user asks: "Adds apps built by Shrimpl that are missing
    from My Apps", with Find. It adds what is installed and isn't in the list, but for an app that is being made (R11.2), and says
    "3 apps found" or "No other apps found" (R1.7).
  - Apps signed with another key are handled by R11.7.
- R11.7 An app last signed with a key other than Shrimpl's current one keeps its record either way.
  - Installed, it is in the Fix required state (R2.2). Save on the edit page fixes it (R2.3). Update
    all skips it.
  - Fix uninstalls the app (the system asks), then rebuilds it from the saved settings signed with
    the current key (the system asks again). The build sheet adds an Uninstalling step before the
    build's stages; turning the uninstall down stops with nothing changed.
  - When the app is uninstalled and isn't built again, by a failure or a cancel, the end says so: its
    row in Fix all reads "Uninstalled, not rebuilt" in the error color, one app's failure adds "The
    app is uninstalled. Try again to install it.", and one app's cancel ends with the same words under "App not
    fixed".
  - With two or more such apps, Fix all (a button above New app, like Update all, R2.4) fixes them one
    after another and ends with what became of each. Trying again doesn't uninstall an app twice, and an app that
    was uninstalled meanwhile is only built.
  - Not installed (say, its Fix stopped after the uninstall), the key no longer matters: it is shown
    and reinstalled like any app that isn't installed (R2.2).
  - Home shows a Caution notice explaining both ways out (import the signing key's backup, R5.2, or
    Fix, keeping the settings but not the site data), with Dismiss (or a swipe) and Open settings,
    which opens the APK Builder's page (R3.3, R17.9). Dismiss hides it for the apps it covered; another such app shows it again.
  - Only installed apps count for the notice and Fix all.
  - Where the record doesn't say what the app was signed with, the installed app does.
  - Importing a key beside the list shows at once which apps it signed. Right before an uninstall the builder compares the keys
    again, so Fix never uninstalls an app that can be updated.
- R11.8 Versions. Shrimpl (`shrimpl.appVersion`) and the template (`shrimpl.templateVersion`) each
  have a version `major.minor.patch`, in `gradle.properties`, minor and patch each 0 to 9.
  - Each change merged to `develop` (R12.5) raises the version of the APK it changes by one in its last part,
    carrying at 9: 1.0.0, 1.0.1 … 1.0.9, 1.1.0 … 1.1.9, 1.2.0 … 1.9.9. Shrimpl's version rises with any
    change to Shrimpl's APK, including a new template (which Shrimpl bundles); the template's rises with
    any change to template code or resources (R11.4). A merge that changes neither APK, such as docs,
    tests or CI only, leaves both.
  - A branch raises each version once, by one step, however many commits it takes: further changes
    on the same branch keep the version it already has.
  - Only the owner names a version for Shrimpl that isn't the next step, a new major version (2.0.0) included. It is
    also written as `shrimpl.namedVersion`, and `scripts/check_rules.sh` accepts that one. It may be lower
    than `develop`'s as long as no version from it on was published. A change that would go past x.9.9
    waits for the owner's decision.
  - Each version is stored as a code, major × 100 + minor × 10 + patch (1.0.0 is 100, 1.2.3 is 123):
    the APK's versionCode, and what Shrimpl compares to offer an Update. Codes only rise, so Shrimpl
    always installs over itself. Shrimpl's code is also written out as `shrimpl.appVersionCode`, for
    the stores' update checks (F-Droid's reads it from there); the build fails when it isn't the code
    of `shrimpl.appVersion`. The codes are those of the earlier `major.minor` versions (Shrimpl
    1.1 is 1.0.1, the template's 1.0 is 1.0.0), and the whole-number template versions from
    before (1 to 19) are older than every version since, so their apps are offered an Update once.
  - Recovery (R11.6) reads a web app's template version from its versionName in any of its forms:
    `1.0.0.12` (template 1.0.0, build 12), `1.0.12` (a `major.minor` template) or `19.12`.
- R11.9 App options changes (docs/TEMPLATE_SPEC.md T5.8) reach the app's record, so its edit page
  shows them: Site layout sets the user agent to Desktop or Mobile, and Dark mode, Pull to refresh and Ad blocking set
  theirs, as does Hide app banners from an app that still has it in App options. Hide element and the
  app's Hidden elements (T5.10, T5.11) send the whole list of hidden elements at once, which
  replaces the record's; only entries the app could have made are kept (the checks of T5.10). The Menu page (T5.13) sends the
  whole arrangement, of which only the lines that a menu can have are taken. A web
  app sends them to Shrimpl's exported App options provider. It saves a change only for the caller
  itself: a package of one of its records, signed with the key that record names. An edit page that
  is open takes the new settings at once; with edits of its own, it takes only what the app changed: of
  the arrangement each of the three menus, the icons and the widget colors by itself, and the app's where both changed the same one.
  The change applies in the app already, so saving it needs no rebuild. One that can't be saved, as
  with full storage, lasts until the app next asks for its settings (R11.10).
- R11.10 Live settings: the settings of Page, Blocking and Power that need no rebuild (Site layout,
  Pull to refresh, Ad blocking, Hide app banners, Pause when the screen is off, Pause in battery
  saver), Header color, Custom header color, Hidden elements, the arrangement of the context menu (T5.13) and Dark mode reach an installed app
  without a rebuild; Pull to refresh is left out of the answer while the record has no choice, so
  the app follows the input connected (T5.12); Stay connected, which changes the manifest (R7.3),
  needs one. Older apps require some values in the answer: the old Run in background, sent as off
  (built before Stay connected, they pause when hidden), and the context menu setting, sent as on
  (T5.5). Save stores them in the record (R2.3); the app asks the same provider for them whenever its
  window becomes the one in use (docs/TEMPLATE_SPEC.md T5.9), and the provider answers only the caller about
  itself, as in R11.9. Everything else (identity, icon, window, permissions, shortcuts) is in the
  APK and needs a rebuild.
- R11.11 All settings in a web app's App options (docs/TEMPLATE_SPEC.md T5.8) opens the app's edit page (R2.3), over
  the screen Shrimpl shows:
  - The app asks the App options provider, which answers only the caller about itself (R11.9), with
    a `PendingIntent` the app launches. Shrimpl's activity is reachable by any app (R2.7's launcher
    entries), so the intent names the app by a random token that opens once and that Shrimpl keeps
    in memory (`AppScreens`); an intent made up by another app opens nothing.
  - It opens at the categories. When the same app's edit page is open already, it goes back to the categories and keeps
    what isn't saved.
- R11.12 Backing up and restoring settings, of several apps at once, of one, or Shrimpl's own: from
  Settings (R2.5) and the edit page (R2.3).
  - **Backup or restore**, an icon button in the top bar of both, asks which
    first, on two cards with an icon, 8 dp apart and with the same corners, then whose settings: Apps or Shrimpl in Settings, and
    This app, Multiple apps or Shrimpl on the edit page of an installed app, the only page with an
    app for This app to mean. This app skips the list: a backup goes straight to the file picker,
    named after the app, and a restore goes on to "Restore <name>", or says "This app
    isn't in this file". With no file picked it asks again.
  - Under the cards that ask what to back up, an Info card says what to do before moving to a different version of Shrimpl: update all apps, back
    them up here and export the APK Builder's signing key, without which sign-in data is lost. A restore has none, nor has the Google Play build, which has no signing key.
  - **Shrimpl** has no list either. A backup goes straight to the file picker, and "Shrimpl settings
    backed up" says so (R1.7). A restore applies as soon as the file is picked, as
    nothing needs a rebuild, and says "Shrimpl settings restored".
    - It holds every choice in Settings (R2.5), the app icon (R2.7) and the home layout (R2.6), but not the
      signing key, which has its own export behind a password (R5.2).
    - A restore changes only what the file has and this version and build know: the Google Play
      build leaves out the install method and the update settings (R12.8), and takes neither. A
      restored update check asks whether to allow updates (R14.9) and notifications, as choosing it does (R14.5). Shizuku or
      Root that isn't allowed yet shows its Request item.
    - A file of apps says "No Shrimpl settings in this file", and Shrimpl's own, picked for several
      apps, "No app settings in this file".
  - **The file** is JSON (`SettingsBackup`): a format
    name, a version, and Shrimpl's settings, or for each app its ID and its settings, those that
    apply at once and those that need a rebuild. The changes waiting for a rebuild are in it as if
    they were made, unless they make no valid app (R4.2). So are the app's icon options with their colors and pictures
    (`IconBackup`), and what made it (R4.6), by kind and ID and for a plugin also its package and certificate: they are for adding the app where it is missing,
    and an app on the device keeps its own. There is room for a text from each plugin, which the record keeps and
    the next backup has again: Shrimpl never reads it. A large picture is compressed, and where a file would get longer than
    8 MB, the websites' pictures are left out, then the user's. The page zoom isn't in it, nor is
    anything of the site's, such as sign-ins. It is called "App settings", or "Shrimpl settings" for
    Shrimpl's own, the date and ".json". Android's file picker chooses where it goes and which one
    is read, so Shrimpl needs no storage permission.
  - A file comes from anywhere: at most 8 MB are read, anything but a backup says "This file isn't a
    settings backup", a later format "Update Shrimpl to use this file", and each app's
    settings are checked as the edit page checks them. A setting the file doesn't have stays as it
    is, as does one with a choice this version doesn't know. An app whose settings can't be read, as those of a later version, or
    whose plugin has a package that Android would give no app, is left out and counted in the message, "3 apps restored. 1 app in this file couldn't be read", and one whose icon
    can't comes back without it.
  - One file picker opens at a time. With no app to pick files with, a message says "No app can
    pick files".
  - **Backup** lists the installed apps and those in a window of Shrimpl's, with their icons, under Select all; all are selected at first.
    Cancel and Backup with the number selected, off at none, float under the list. Then the file picker
    opens, and a message (R1.7) says how many apps were backed up.
  - **Restore** opens the file picker first, then lists the apps the file has valid settings for,
    with Cancel and Next. With none it says "No app in this file can be restored", and has Close.
    - They are in up to three categories, each with its number of apps, what a restore does with them, and a checkbox for all of its apps: "Already installed (3)", which
      it updates, "Pending creation (2)", which it builds or, where nothing is built for them, adds, both selected at first, and "Requires plugin (1)". A category is folded
      until it is selected, and unfolds to its apps, by name. Unfolding one leaves the others as they are. One that is alone is open from the start.
    - An app that is in My Apps but not installed is changed as any other. One that isn't there gets
      a record with the file's settings, icon (a letter where that can't be used) and plugins' texts.
    - What made the app makes it here too, and a restore never makes an app something else. One that isn't on this device and was made by a plugin that can't be used here (R17.10) is
      under "Requires plugin", a category for each plugin, with the plugin's name: and what to do first: "These apps require the APK Builder plugin. Install it, then restore this file
      again.", or "Allow it under Plugins", or update Shrimpl when the plugin needs a newer one. Those have a Caution icon
      in place of the checkbox, and nothing is done with them; the user restores the file again once the plugin is there. The name is the plugin's own if it is installed, or else the one in the file, which also names the
      builder that is part of the standard build. The message at the end says how many were left out: "4 apps
      restored. 2 need APK Builder." With nothing else in the file the list has only Close. A plugin of the same package that is allowed with another key takes them at once.
    - Where this Shrimpl has no APK Builder, as the Google Play build (R12.8), a plugin that makes apps takes that builder's apps. Without one they require a plugin. An app of something else that
      this Shrimpl doesn't know is left out: "Update Shrimpl to restore Figma." No shortcut is asked for (R16.8), as there may be many; the app's menu has Add shortcut.
    - An installed app that isn't in My Apps, as after Shrimpl's data was cleared, is read from its APK first (R11.6) and is on this device like any
      other, also while the plugin that made it can't be used: unless a builder here has its key, it belongs to the plugin the file names, and it is updated like
      any other once that is allowed. "Already installed" says then that settings that need a rebuild wait until the plugin is available. An app that is being made right now (R11.2) is left out, as are web apps where none opens (R16.4), which the message says.
    - "Restore 4 apps" has two rows: Import ("Rebuild or install apps later in My Apps") and Rebuild
      ("Rebuilds and installs apps if needed"). For the one app of an edit page they say "If needed, rebuild later in My Apps" and "App will
      automatically be rebuilt if needed".
    - The Google Play build has nothing to rebuild (R12.8), so the list has Restore in place of Next, which restores the apps at once, and one app
      from its own page is restored as soon as the file is picked.
    - Import saves each app's live settings to its record, which the app takes the next time it asks (R11.10), and
      keeps the rest there as changes that wait for a rebuild, in place of any that waited. My Apps then offers to rebuild
      the app (R2.2), and its next build has them, whatever it is for. They wait no more once a build with them is installed.
      A new app is not installed in My Apps, where Reinstall builds it.
    - An app in a window of Shrimpl's (R16) has all of them at once, as it has no build to wait for. The list leaves it out
      when its new address is on the local network (R16.7), also when it is a new app.
    - Rebuild does the same, then builds the apps that need it and those that aren't installed, as Update all does (R2.4). It asks
      first, "Rebuild 4 apps?", "Install 4 apps?" or "Rebuild 2 apps and install 2?": "Open apps close while they are rebuilt. Save your work in them
      first." where there is one to rebuild and, with the System method (R6.2), "Android asks you to allow each update." (or "each install", or
      "each update and install"). The button is Rebuild, or Install when all are new. When none needs a build, it is an Import.
    - An app signed with another key (R11.7) can't be updated, only fixed, which removes its site
      data, so a Rebuild leaves it out: its settings are restored, its changes wait, and the
      question says "1 app needs Fix first, so its changes wait." The message, "4 apps
      restored. 1 needs Fix first.", stays until Dismiss is selected. One of another Shrimpl's (R11.14) is left out in the same way, and
      both say Migrate for it, whichever settings changed and also after an Import, as it takes none from this one. What is restored goes on top of
      what its APK says. One this Shrimpl can't read is left out: "Update Shrimpl to restore Figma."
    - When a record can't be saved, as with full storage, the restore stops there, nothing is
      rebuilt, and a message says how many apps were restored.
  - The page is one step at a time, in a popup or a bottom sheet (R1.1) of two heights: the list's,
    and one for every other step, however many rows it has (docs/WINDOW_SIZES.md). In a sheet the list is at least as tall as
    the other steps and grows with its apps. Every step has
    Cancel at the bottom end. The back arrow and Back go one step back, to the first question where
    there was one. Esc or selecting outside closes the page from any step, as Cancel does.
  - Steps slide as pages do (R1.1), inside the popup or the sheet: the title and what is under it
    move, and the sheet's handle and Cancel stay. A button that carries on fades in beside Cancel.
    The height eases to the list's and back on the same spring.
  - The step, the file and what is selected survive recreation and Shrimpl's process ending.
  - The provider answers only a web app Shrimpl built (R11.9), and tells it nothing about the others.
- R11.13 Builds whose end nobody has seen. Android can end Shrimpl's process during a build, above all while its own
  question is open, and can finish an install without it. The window can be closed during a build too.
  - Shrimpl writes each run down before it starts, and each app before its build: what is built, with the new
    images, its number, its signing certificate and Android's install session, in no-backup storage. A run stays until
    the user has closed its end, also one that failed, so it shows again however often Shrimpl ends before that. A newer
    build of an app takes the place of what is left of an earlier one.
  - Shrimpl compares what is left with the device at every start of its process, and whenever Android says that a web
    app was installed. An app whose installed copy has the build's package, signing certificate and version code is
    saved to the list as if Shrimpl had seen the install end. The package and the certificate alone don't tell: before
    an update they match already.
  - An install can also finish after its build has ended: Shizuku, Root or Android can stop answering and go on. So what
    of a closed run can still turn out to be installed is kept for a day, and one that is installed but couldn't be
    saved, as when storage is full, until it is. The day begins as the user closes the end, however long the build took.
    A build sheet that says that an app failed corrects itself when Android installs the app after all.
  - When a window opens, Shrimpl first gives up the installs that nobody has answered, so that none can finish later
    unnoticed. Then the build sheet (R3.4) shows how each run ended, one after another, as it would have: an app that
    isn't installed wasn't built, "Shrimpl closed before the build was done. Your choices are saved until you close
    this.", one that Fix (R11.7) had uninstalled says that it is uninstalled,
    and the apps whose turn hadn't come wait.
    Try again builds what is left, with the live settings changed since. Close forgets it. A run whose apps are all
    installed shows nothing.
  - An install the user has agreed to goes on without Shrimpl, also when the window is closed just as Install is
    selected. The build sheet then shows it at Installing, for as long as Android takes, and the build ends as
    any other: installed, or with what Android says went wrong, also when it said so before a window was open to hear
    it. Nothing of Android's is open that could cancel it, so Cancel is there from the start (R6.5), and stops every
    install of a list that goes on. Android can still ask something, which shows as in R6.5; left unanswered as Shrimpl
    ends again, it is given up. The build waits for its own install, also when Android has another of the same app.
  - A run waits for its turn until no other build sheet, and no reminder to back up the key (R5.3), is open in the
    window. With several windows, each run shows in one.
  - A build cancelled during its install (R6.5) counts as cancelled at once, also when Shrimpl ends before the last word
    of Android, Shizuku or Root, and shows nothing more.
  - Storage that fails, as when it is full, never keeps Shrimpl from starting or from showing how a build ended. When
    it can't be written down that the user has closed an end, the run is deleted, so it doesn't come back; an install
    of it that finishes later isn't in the list then. Saved
    builds that are damaged are deleted. One that is whole but can't be read, as another version's, stays for 30 days, and one that
    only can't be opened at the moment stays.
- R11.14 Apps of another Shrimpl, such as the Google Play build beside this one, or a debug build, in a build with the APK Builder.
  Each app says which Shrimpl built it (`assets/shrimpl/builder.json`, R11.9), and only that one can change its settings and answers it.
  - An installed app in the list that names another Shrimpl is in the state Another Shrimpl's (R2.2), whatever else is so of it. Update all, Fix all
    and a restore's Rebuild leave it out. It has no Edit in its menu, and where its page is open all the same, Save never saves
    live settings alone, which wouldn't reach the app.
  - An Info notice in My Apps, after the one of an update, says "Discuss was created by a different Shrimpl version. Migrate it here?", or
    with several "One or more of your apps were created by a different Shrimpl version. Migrate them here?", then "Your data will be
    preserved." or, for apps with a different signing key, "You'll need to sign in to it again." (or "to some of them", or "to them"). It has
    Dismiss, which hides it for the apps it covered, and Migrate, for all of them.
  - Migrate asks first: "Migrate Discuss?" or "Migrate 3 apps?", that this Shrimpl rebuilds the app and the other one can't change it any more.
    For an app with a different signing key it says which site it opens, that any app can claim to be made by Shrimpl, so to migrate it only if
    the user knows it, that everything the site saved in it will be deleted, and how to avoid that. Then that an app made with a newer version
    goes back to an older one, that settings changed since the last build may be lost and how
    to keep them (not for an app with settings newer than its build, as after a restore) and, for several with the System method, that Android
    asks each time. Then Cancel or Migrate. Where the other Shrimpl is no longer
    installed, it doesn't say to export or back up there. It stands in for the question of R11.6, which such an app would get too.
  - It takes the app's settings and icon from its APK, as the other Shrimpl can have changed them since, unless the record's are newer; what
    an APK doesn't hold, such as the site's colors, stays. Then it builds the app as an update (R3.4, R2.4), with the next build number and its own identity, so
    from then on the app is this Shrimpl's. One with a different key is uninstalled first, as Fix does (R11.7).
  - An app this Shrimpl can't read, as one of a newer version, stays as it is, and a message says "Update Shrimpl to migrate Discuss."
  - A build of another Shrimpl's never counts as one of this one's (R11.13), though number and key can be the same.
  - One that fails says "App not migrated".

## R12 Repository, CI and releases

- R12.1 The repository builds exactly two apps, the template and Shrimpl (in a build for each
  store, R12.8), from the modules of R4.1. Developer scripts are in `scripts/`:
  setup (`scripts/setup_agent_env.sh`, `scripts/setup_android_sdk.sh`), the Verify checks of AGENTS.md
  and the workflows' helpers.
  *Outside code:* the repository layout and `scripts/`.
- R12.2 CI (`.github/workflows/android.yml`) runs by hand, never on a push: on a branch when it is
  about to merge into develop, and on develop before a release (R12.5); and on pull requests from
  forks. It runs the
  comment and document checks (new lines measured against the branch it comes from, R12.5), then a
  Build job (skipped for a commit whose files already passed Build, as develop's after a merge of a
  branch that passed, and for a change to documentation only, docs/ and Markdown) that tests
  `:core` and `:core-apk` with coverage, the APK Builder, the web apps' library, the template and both of Shrimpl's store builds (R12.8), lints both libraries' and both apps'
  release variants (each of Shrimpl's) to 0 errors, builds the template's release APK and Shrimpl's
  two debug APKs, and checks them all for R0 and 16 KB page alignment (`scripts/check_page_alignment.sh`).
  Shrimpl's release APK is built by the Release workflow (R12.6), not here. Test and
  lint reports are uploaded only when a step fails; APKs are never uploaded.
  *Outside code:* `.github/workflows/android.yml`.
- R12.3 Shrimpl release builds use R8, at a version that gives the same output on every run (F-Droid
  ships the release only when its own build matches it). The Release workflow (R12.6) signs them with the release key,
  passed in `SHRIMPL_RELEASE_KEYSTORE`, `SHRIMPL_RELEASE_STORE_PASSWORD`, `SHRIMPL_RELEASE_KEY_ALIAS`
  and `SHRIMPL_RELEASE_KEY_PASSWORD`. Without them a release build is unsigned, as F-Droid builds it;
  `-Pshrimpl.signWithDebugKey=true` signs a local one with the debug key instead. No build falls back
  to a key on its own.
  Debug builds are "Shrimpl Debug", `com.valghora.shrimpl.debug`: the keys differ, so a debug build
  can never update a release or take one (R14), and it installs beside a release instead. Each keeps
  its own web app signing key (R5), so web apps one built show as signed with another key in the
  other. The debug key is `shrimpl/debug.keystore`, committed (password `android`, alias
  `androiddebugkey`), so every machine signs debug builds alike and each installs over the last.
  The APK's signing block holds only its signatures: the Android Gradle Plugin's dependency
  metadata stays out of it (app bundles keep it for Google Play), since F-Droid ships the release
  APK as it is and rejects extra blocks (`scripts/check_signing_blocks.sh`).
  *Outside code:* `shrimpl/build.gradle.kts` (the signing configs and build types), `build.gradle.kts`
  (the R8 version), `shrimpl/src/debug/res/values/strings.xml`, `shrimpl/debug.keystore`.
- R12.4 The Emulator workflow runs the instrumented tests of `:webapp-runtime`, `:template` and `:shrimpl` (its standard
  build, R12.8) on an x86_64 Android 37 emulator, by hand; those of `:webapp-runtime` on Android 16 as well. A full run
  divides them over five emulators. It also installs and launches both
  minified Shrimpl releases (standard and Play), so a missing keep rule shows before a release. It is required on `develop` before a merge into `main` (R12.5): main
  only receives a commit it passed on, or one that changes only documentation after such a commit. How
  it runs and what it covers: docs/TESTING.md.
  *Outside code:* `.github/workflows/emulator.yml`.
- R12.5 Branches. `develop` is where work lands; `main` holds releases and changes only when the owner
  says so.
  - New work branches from `develop` and merges back into it once the owner says so and the Android
    workflow (R12.2), run then, is green on the branch's last commit.
  - A branch is named by its kind, then a few hyphenated words: `feat/`, `fix/`, `docs/` or `chore/`.
  - A merge of `develop` into `main` needs the Android workflow, run on `develop` by hand, and the
    Emulator workflow (R12.4) green on `develop`. A release of a version not released before is
    published from main by hand (R12.6).
  - A branch that changes Gradle files, dependency versions or the F-Droid recipe also needs the F-Droid
    workflow (R12.7) green before it merges into `develop`, and a merge into `main` needs it on
    `develop`.
  - A change to documentation only (docs and Markdown) needs no workflow before either merge.
  - The pull request of `develop` into `main` is checked by the Android workflow's Build job, which
    never skips: it passes only when the Android, the Emulator (whole suite) and the F-Droid workflows
    passed, run by hand, on a commit with the same files, or on one of the 20 commits before it when
    only documentation changed since. A pull request into `develop` needs the Android workflow the same
    way.
  *Outside code:* the workflow in AGENTS.md, `.github/workflows/android.yml`, `scripts/verified_commit.sh`.
- R12.6 The Release workflow publishes a release when run by hand on `main`; until F-Droid builds
  Shrimpl as it is published (docs/fdroid/README.md), a merge into main doesn't run it. Run as a
  pre-release, the release reaches only those who turned on Pre-release builds (R14.8):
  `releases/latest` (R14.1) and Obtainium skip it, while F-Droid still downloads its APK by tag. It
  names the release after `shrimpl.appVersion`, publishes nothing when that version is already
  released (a merge of documentation only) and fails when its tag exists without a release. It
  builds Shrimpl's standard release APK (R12.8) with the release key from the repository secrets
  `RELEASE_KEYSTORE` (the keystore in base64), `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and
  `RELEASE_KEY_PASSWORD`, fails if the debug key signed it, checks it for R0, 16 KB page alignment
  and extra signing blocks (R12.3), and creates the GitHub release `v<version>`, and with it the
  tag, on the merged commit, with `shrimpl-<version>.apk` and `shrimpl-<version>.apk.sha256`
  attached (R14.1). Its notes, from `scripts/release_notes.sh`, are the section of `CHANGELOG.md`
  for that version: only the changes users notice, as the Changelog shows them (R14.7). Before
  building, the workflow fails when the change log has no section for the version, when F-Droid's
  changelog for the version code (`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`) is
  missing, empty or over 500 bytes, or when no passing Android, Emulator (whole suite) and F-Droid
  runs, by hand, exist for a commit with the same files, or for a recent one with only documentation
  changed since (R12.5). It builds with no Gradle cache from other runs, and the Shevery artifacts
  must match their recorded checksums (`gradle/release-verification-metadata.xml`). Only the job
  that publishes can write to the repository, and every action the workflows use is pinned to a full
  commit hash. When no release is published yet, the notes read `Initial Release`. The key exists
  only in the job's temporary directory.
  *Outside code:* `.github/workflows/release.yml`, `scripts/release_notes.sh`,
  `scripts/check_signing_blocks.sh`, `scripts/verified_commit.sh`.
- R12.7 The F-Droid workflow, run by hand, builds the commit the way F-Droid will and fails when
  F-Droid's build wouldn't match ours (docs/fdroid/README.md). It builds Shrimpl's release APK as the
  Release workflow does, signed with a key made for the run, and checks it as that workflow does (R0,
  16 KB page alignment, extra signing blocks); lints the recipe in `docs/fdroid/` with
  fdroiddata's tools and fails when `fdroid rewritemeta` would change it; checks that the recipe's
  edits of this repository's files still apply; runs `fdroid build` of the commit in F-Droid's build
  image, as fdroiddata's CI does; scans F-Droid's APK; and compares the two APKs without their
  signatures (`apksigcopier compare --unsigned`). Both APKs and the build log are kept for a week only
  when it fails.
  *Outside code:* `.github/workflows/fdroid.yml`, `docs/fdroid/`.
- R12.8 Shrimpl is built for each store from one branch, as two Gradle flavors of the `store`
  dimension (docs/STORES.md): `standard`, for GitHub, Obtainium and F-Droid, and `play`, for Google
  Play. Each is an app of its own, `com.valghora.shrimpl` and `com.valghora.shrimpl.play`, with its own
  signing key, so both fit on one device and neither updates the other. They share the version.
  - `standard` adds, in its own source set: the APK Builder (R4.6) with every install method (R6.1), their
    permissions, Shevery's library and provider, the template, and the settings of the install method and
    the signing key; Shrimpl's own updates (R14) with the update notification; Brand icons
    (R10.1); the search of sites on the local network with its permission (R9.4); and the query that sees every
    app with a launcher icon. Each flavor's `Store` object implements `StoreFeatures` with what it adds,
    and its `StoreSettings` has the items of Settings.
  - `play` adds the permissions of a site in a window for camera, microphone and approximate location (R16.5), as it can't
    install an app that has them. Of the rest it adds nothing, since Play allows no app that installs others or updates itself. No text of its names an
    APK, GitHub, F-Droid, Obtainium, Shizuku or Root, and neither text nor code asks to let Shrimpl install apps
    (`InstallHelp`). The texts about the signing key and Fix stay, though nothing shows them, for an APK Builder that is an
    app of its own. Settings has an Installation section only while a plugin makes apps, with Find installed apps alone (R11.6),
    no plugin comes with it (R17.9), and About shows only "Shrimpl <version> for
    Google Play", since both can be on one device under one name and icon. Home never shows an update notice. It sees browsers, icon packs and, by their label
    (docs/TEMPLATE_SPEC.md T4.6), web apps.
  - Its web apps open in its own windows (R16), and with a plugin that makes apps (R17.8) they can be apps on the device too. Without one, work that needs a
    builder (Create app, Reinstall, Rebuild, Uninstall) ends with "This version of Shrimpl can't install or uninstall apps".
  - `play` loads no code from outside its package, and treats every plugin alike: its code names none.
  - A note in `CHANGELOG.md` that ends with `<!-- standard -->` or `<!-- play -->` is in that build's Changelog alone
    (R14.7), and the release's notes on GitHub leave out Play's (R12.6). Play's Changelog also leaves out the
    releases before its first one (`shrimpl.playSince`).
  - The Release and F-Droid workflows build `standard`; a Play release isn't built by a workflow yet.
    Tests in `shrimpl/src/testStandard` and `shrimpl/src/testPlay` pin what each must and must not
    contain, and `scripts/check_play_bundle.py` looks for the same in Play's release bundle.
  *Outside code:* `shrimpl/build.gradle.kts` (the flavors, their IDs and dependencies, and the bundled notes),
  `shrimpl/src/standard/AndroidManifest.xml`, `shrimpl/src/play/AndroidManifest.xml`, `shrimpl/src/play/res/values/strings.xml`.

## R13 Test tags (debug builds only)

Debug builds can put the app list and the search into states that are hard to set up for real.
Release builds never read tags or test addresses.

- R13.1 An app whose name starts with a comma-separated list of tags, such as "update,cert Example",
  "update, cert Example", "[update,cert] Example" or just "update,cert", shows the states they name.
  - Every part must be a known tag, so an ordinary first word is never read as one.
  - The tags override what Home works out for each app (installed, update available, signed with
    another key) in one place, before the usual rules, so the list shows only states real users can
    reach: update,cert shows Fix required, as a real mismatch would. Nothing is stored.

  | Tag | Effect |
  |---|---|
  | `update` | Update ready (R2.2); the app counts for Update all |
  | `cert` | signed with another key (R11.7): Fix required, the notice and Fix all, on an installed app; with `missing` it changes nothing |
  | `missing` | Not installed |

- R13.2 A build of an existing app whose name has tags, and keeps them, plays back: the sheet goes
  through every stage (and Uninstalling for Fix) at 0.5 s each without uninstalling, building,
  installing or saving, then ends as installed, or as its tags say. Creating an app, or saving one
  with its tags removed, builds for real.

  | Tag | Effect |
  |---|---|
  | `fail` | fails at installing |
  | `cancel` | the install is turned down (R6.5) |
  | `wait` | waits for confirmation until Cancel (R6.5) |
  | `unknown-sources` | asks for "Install unknown apps" (R6.3) |

- R13.3 Searching for a test address goes through the steps up to its failing one without going
  online, then fails as a real search would (R3.2): 404.test, 400.test, 500.test, offline.test,
  nohost.test, timeout.test, certificate.test, home-certificate.test and unloaded.test fail at
  Loading the site; 403.test fails at Researching permissions. The .test domain is reserved and never
  resolves.

## R14 Shrimpl updates

Shrimpl finds and installs its own new releases from GitHub, the repository's releases (R12). Only
the standard build does (R12.8), and only once the user has allowed it (R14.9). Google Play updates its
build, and F-Droid what it installed (R14.10).

- R14.1 A check asks GitHub's API for the latest release (`releases/latest`), as an anonymous client
  named "Shrimpl" that sends nothing about the user. A release is one tagged `v<version>` (R11.8) with
  `shrimpl-<version>.apk` and `shrimpl-<version>.apk.sha256` attached. Its version code is compared with
  the installed one: higher is available; otherwise Shrimpl is up to date. GitHub's "not found" (no
  release yet), another HTTP status, no connection, or a release without those files is a failed check,
  each with its reason. What a check found survives restarts.
- R14.2 Background checks run with WorkManager as often as Update check frequency says (every hour, 6
  hours, 12 hours, day or week), only on a network connection. It is Disabled by default, so Shrimpl
  asks GitHub nothing until the user picks an interval or selects Check. Disabled stops them, and
  checks then run only by hand. Android may run one later than due to save battery.
  Changing the setting reschedules at once.
- R14.3 Settings' About section holds Shrimpl's updates:
  - The version row, titled "Shrimpl <version>" (the installed version, R11.8), shows the update state
    on one line in its tone, and one button:

    | State | Line | Tone | Button |
    |---|---|---|---|
    | before the first check | "Not checked yet" | neutral | Check |
    | checking | "Checking…" | neutral | spinner |
    | no newer release | "Up to date" | green | Check |
    | a newer release | "Update available on GitHub" | blue | Update |
    | downloading, installing | "Downloading…", "Installing…" | blue | spinner |
    | the install waits for the user (R14.6) | "Waiting for you" | blue | Update (opens Android's question again) |
    | the check failed | "Update check failed" | red | Retry (checks again) |
    | the update failed | "Update failed" | red | Retry (updates again) |

    The line, in the tone's text color, gives no reasons. Check works whatever the frequency says. The
    button keeps one size in every state, its spinner centred, so it doesn't move. Blue is the Update tone (`ui/common/Notice.kt`).
    Under the line, a second one in the usual summary color says "Select for changelog": selecting
    the row anywhere but its button opens the Changelog (R14.7). In the Google Play build the row has
    no state or button, only that line, and opens the Changelog the same way (R12.8).
  - "Pre-release builds", a switch (R14.8).
  - "Update check frequency", a choice: Disabled ("Never checks for updates automatically", the default), 1 hour
    ("Checks every hour"), 6 hours ("Checks every 6 hours"), 12 hours ("Checks every 12 hours"), 1 day
    ("Checks once a day") or 1 week ("Checks once a week").
  - Choosing an interval, or Check, asks for the notification permission when Shrimpl lacks it.
- R14.4 Home shows a notice in the Update colors (docs/DESIGN.md) for a release found and not
  dismissed: "Shrimpl <version> is available on GitHub", with Dismiss and Update (R3.3), above the
  apps or above the empty state. Dismiss hides it until a newer release.
- R14.5 The background check posts a notification once per release, on an "Updates" channel: "Shrimpl
  <version> is available on GitHub", "Select to see it in Settings", with an Update action. Selecting it opens
  Settings; Update opens Settings and starts the update. Update goes through an activity that isn't
  exported (`UpdateActionActivity`), so no other app can start an update. It has the blue of Shrimpl's icon,
  and goes when the update is dismissed on Home or started in Settings; a release dismissed before a check
  has none. Without the notification permission, Home's notice and the Settings row still show the release.
- R14.6 Update downloads the APK and its checksum file, installs the APK with the chosen install method
  (R6) only when its SHA-256 matches, and Android refuses an APK not signed with Shrimpl's key. The APK
  streams to a file, up to 256 MiB (the release answer and checksum file up to 1 MiB); a larger one
  fails as a download failure and leaves nothing behind. A check or an update that starts while one runs
  does nothing, except while Android asks about the install: Update, in Settings or on My Apps, then opens its
  question again. The user, or another question of Android's (R6.5), can have closed it, and it counts as left
  unfinished, and as agreed to, as in R6.5. Debug builds, signed with another key, refuse with "Debug builds can't install a
  release. Install the release APK from GitHub instead."
- R14.7 Changelog: the releases of `CHANGELOG.md` (bundled into the APK at build time, each store's build with its own notes, R12.8), titled
  "Changelog", with Done. A bottom sheet, where Done floats at the bottom end over the notes, which
  fade out under it (R1.3), or a popup beside two panes (R1.1), where it is at the bottom end as in
  every popup (R1.3). Either fills its full height whatever its cards hold, so opening or closing
  one never moves it. The three newest releases are listed, newest first, each in a card titled
  "Shrimpl <version>" (`## Unreleased` takes the installed version) that opens to its notes under
  their headings. The newest card opens first, and opening one closes the one that was open and
  scrolls the list to the opened card's top; the open card takes the higher container color. A
  card's header is a 56 dp button that screen readers hear as expanded or collapsed, and the notes
  start right under it. Each note has a small dot in the primary color, except a note that requires
  an app update: one ending with "Update your apps to get this." (which the release notes leave out)
  shows a 10 dp ring in the primary color in place of that sentence, and screen readers hear
  "Requires app update" first. When any listed note has the ring, a legend under the title shows it
  with "Requires app update". It shows by itself the first time Shrimpl opens after an update that
  brought releases newer than the last version whose notes it showed, once per update: Done or
  dismissing records the version. About's version row (R14.3) opens it at any time, and closing it
  there records nothing. A first install doesn't show it (Android's first install and last update
  times are equal) and starts from its own version; an update from a version before this feature
  counts the newest release as new. `## Unreleased` counts as the installed version.
- R14.8 Pre-release builds, a switch under the version row, off by default: "Exclude pre-release
  builds in update checks", or on "Include pre-release builds in update checks". On, a check reads
  GitHub's 10 most recent releases and takes the highest version, whether it is a pre-release
  (R12.6) or not; everything after that is the same. A change forgets what the last check found, as
  it may not hold any more, so the version row says "Not checked yet" and Home's notice goes. With a
  check frequency set, Shrimpl then checks again at once. Turning it off leaves an installed
  pre-release in place until a higher release comes out.
- R14.9 Shrimpl asks before it updates itself, since F-Droid lets an app do so only when the user
  knows that it bypasses F-Droid's checks: "Allow updates from GitHub?", with "This self-updater
  retrieves new builds directly from GitHub. If you installed Shrimpl from another store like F-Droid,
  allowing this bypasses its checks." Its buttons are Cancel, apart at the start, then Disallow and Allow.
  - It shows over any screen, before the first Check, Retry, Update (Settings, My Apps or the
    notification, which opens Settings) or interval in Update check frequency. A backup that would turn
    on the checks (R11.12) asks after it was restored. Disabled asks nothing.
  - Allow does what was selected, says "Updates from GitHub allowed" in a message, and Shrimpl never
    asks again.
  - Disallow says "Updates from GitHub disallowed" in a message. It forgets what a check found, stops the
    scheduled checks, and takes away Home's notice, the notification, the version row's update state and
    button, Pre-release builds and Update check frequency. Nothing asks again. Under the version is
    "Update channel" instead, "You've opted out of updates from GitHub. Select the button to restore
    them.", with Restore. Restore allows updates without the question, says the same message as Allow, and
    brings back both settings as they were, with the scheduled checks. A backup restored meanwhile
    (R11.12) changes the settings and starts nothing.
  - Cancel, Back, Esc or selecting outside gives no answer and has no message:
    no check runs and the frequency stays as it was, and the next time asks again.
  - Allow asks for the notification permission after it where R14.3 does, not before.
  - Checks that were on before Shrimpl had this question go on. It comes with the user's next Check,
    Update or change of the frequency.
- R14.10 A Shrimpl that F-Droid installed or last updated has no updates of its own, as F-Droid brings them.
  Android names the installer: F-Droid (`org.fdroid.fdroid`), F-Droid Basic (`org.fdroid.basic`),
  Droid-ify (`com.looker.droidify`) or Neo Store (`com.machiav3lli.fdroid`, `com.machiav3lli.fdroid.neo`).
  - Settings' About shows the version alone, as in the Google Play build (R14.3), there is no notice
    or notification, scheduled checks stop, and a backup leaves the settings of update checks out.
  - An APK downloaded from F-Droid's website, or installed with `adb`, can't be told from one of
    GitHub's, so R14.9 covers it.

## R15 Ad blocking lists

Web apps block ads and hide app banners with lists Shrimpl keeps for them (docs/TEMPLATE_SPEC.md
T6.19, T6.22); no app downloads a list, and no APK carries one.

- R15.1 The lists are EasyList (Standard) and EasyList with EasyPrivacy (Strict), and at both levels
  the Adblock Warning Removal List, which lets bait files load and hides the walls that ask to turn ad
  blocking off. All are the EasyList project's, under GPL-3.0 or CC BY-SA 3.0. Shrimpl keeps the lists some app's Ad blocking uses, in
  `files/adblock/`. Shrimpl doesn't credit them: their licenses ask for credit (The EasyList authors)
  only where the lists are distributed, and each device downloads them itself. A list ever shipped in
  an APK brings the credit and license notice back. Hide app banners adds AdGuard's Mobile App Banners
  filter (GPL-3.0), kept the same way while some app has it on.
- R15.2 Downloads run with WorkManager: once a day while any app uses a list, and at once when an app
  starts using one Shrimpl doesn't have; none when no app blocks ads. Each is a conditional GET
  (`If-None-Match`, `If-Modified-Since`), so an unchanged list costs a 304. A download over HTTPS
  replaces the last good copy only when it holds at least the list's minimum of rules the app applies,
  network and element hiding together (1,000 for EasyList, EasyPrivacy and the app banners list, 200
  for the warning list) and at least half as many as
  the copy it replaces; otherwise the copy stays. Its version is when it was saved.
- R15.3 Apps get the lists from the App options provider (R11.9's caller check): the live-settings
  answer (R11.10) carries the version of each list the app's level and Hide app banners use (0 before
  Shrimpl's first copy), and `openFile` on `content://<authority>/adblock/<list>` hands the caller a
  read-only file, only of a list its settings use. Lists go by file, since a `call` answer is capped near 1 MB.
  Each app talks only to the Shrimpl that built it (docs/TEMPLATE_SPEC.md T5.9): the build adds this
  Shrimpl's package name and signing certificate digest as `assets/shrimpl/builder.json`.

## R16 Web apps in Shrimpl's own windows

A web app needn't be installed: Shrimpl can open its site in a window of its own. The app's pages call such an app a "web
app" and an installed one a "native app".

- R16.1 The backend of these apps is Shrimpl itself (R4.6): it builds, signs and installs nothing, so they never need Fix,
  Reinstall, Update or Rebuild (R2.2).
- R16.2 Each app has a random key, made with it and kept in its record (R11.1), that names everything the app keeps: its
  WebView profile, files, cache and notification channels. A key is never used again, so an app made later with the same name
  finds nothing of an earlier one.
- R16.3 The windows run in a process of their own, so a site that brings it down leaves Shrimpl and a running build alone. It
  has its own WebView folder, and reads the records and block lists itself; Shrimpl's main process alone writes them, and
  takes what a window changes (docs/TEMPLATE_SPEC.md T5.9) only from Shrimpl.
- R16.4 A window is that of an installed web app (docs/TEMPLATE_SPEC.md T1.4), for Shrimpl and its shortcuts to open. Opening an app
  whose window is there brings that window back. On a desktop a new one has the app's default window size, no larger than the screen, and
  opens in the middle; each further one opens a title bar's height down and to the right of the last, so none hides another's title bar.
  - A desktop window's title bar shows the site's icon and name after Android's own icon and arrow, and Recents shows them too.
    The name is softer while the window isn't in front. On a color the user chose it is black or white. The window's title is
    the name as well, by which a screen reader tells windows apart.
  - A window for an app that was removed, which an old shortcut can ask for, closes at once. So does every window where
    WebView can't keep sites apart: there is no shared storage to fall back to.
- R16.5 What a window can't have: Stay connected and a minimum window size, as all windows share one manifest, and the local
  network (R16.7). The record keeps these settings.
  - Camera, microphone and approximate location only in the Google Play build (R12.8), which can't install an app with
    permissions of its own.
  - Each site is asked for by itself, notifications included (docs/TEMPLATE_SPEC.md T1.4), as Android's answer counts for all of
    Shrimpl. Don't allow turns the setting off in the record. What was allowed counts for the host of the address the app had
    then: with another, from the edit page or a backup, it is asked again.
  - A notification has the site's icon and name, and each site has channels of its own (docs/TEMPLATE_SPEC.md T7.4).
- R16.6 Removing an app closes its windows and removes everything of R16.2. The key is written down first, before the record
  goes or becomes an installed app's, so what can't go at
  once goes the next time the process starts, before any window opens. WebView lets go of a profile only when the process
  ends: it ends itself for that once no window is left. When the key can't be written down, as with full storage, the app stays as it was
  and a message says that it couldn't be removed.
  - As a safety net the process also deletes, as it starts, each profile whose key no record has, unless a record can't be read.
- R16.7 A site on the local network can't open in a window, in either build: Android would give the permission to every site
  at once. The pages of Shrimpl don't offer it (R3.3), and a page that leads there is refused (docs/TEMPLATE_SPEC.md T1.4).
- R16.8 An app has a shortcut where the launcher takes them, with its icon and name, which follow the record. Android asks the user, and
  Shrimpl never hears of a no: at the end of creating the app (R3.4), once it was changed to open in a window (R2.3), and with
  Add shortcut in its menu. Android refuses to ask once Shrimpl has left the screen, which changes nothing else. Android lets no app take a shortcut away, so that of a removed app stays and says so.
- R16.9 All windows run in one process, so a crash of it, or an update of WebView, closes them at once. Shrimpl then offers to
  reopen those that were on the screen, each where its page was; others are still in Recents. It never does so by itself, as
  the site that caused a crash could do it again.
  - The process writes down its windows on the screen (`OpenWindowsLog`). Shrimpl's main process learns at once that it ended, or
    when it next starts, and Android says why. Force stop, or anything else the user did, offers nothing, nor does what was
    open before the device started anew.
  - The offer is a notice, first in My Apps: "<names> closed unexpectedly", or "<names> closed for an update", with Dismiss and Reopen.
    It names three apps and how many more there are. While no window of Shrimpl's shows, a notification says the same, "Web apps closed
    unexpectedly" or "Web apps closed for an update" over the names, with Reopen, if Shrimpl may notify; it doesn't ask for that.
  - An app that was open in two crashes within two minutes, or two minutes after it was reopened, isn't offered again. A Caution
    notice says "<names> closed unexpectedly again. Open them one at a time to find the one that causes this.", without the advice for one
    app alone, after what it says of the others. Reopen is there only for those others.
  - What closes while an offer is open is added to it. An offer ends after a day, and what it has of an app goes when that
    is removed. The part of an address after "#" isn't kept.
  - A window whose page crashes opens the start page then, also when it was reopened somewhere else (docs/TEMPLATE_SPEC.md T6.7)
    and is opened again from Recents after the process ended.

## R17 Plugins

A plugin is an app of its own that does something for Shrimpl, such as making an app for each site. Its author writes it with the library
`:plugin-api`, which has nothing of Shrimpl's in it. This section is the connection between the two.

- R17.1 A plugin works only through this connection: it gets the sites Shrimpl gives it and nothing else of Shrimpl's, neither the list of
  apps nor other records, and it can't ask for more by itself.
- R17.2 A plugin says in its manifest what it can do, so Shrimpl can list or refuse it without any of its code running: a service with the action
  `com.valghora.shrimpl.action.PLUGIN`, whose `com.valghora.shrimpl.plugin` metadata names an XML file with the version of the connection and
  the plugin's abilities. Each ability has a version of its own.
  - Shrimpl can't use a plugin that is written for a newer connection, or needs an ability or a version of one that Shrimpl doesn't know. An
    ability that isn't needed is left out instead. Of the XML for a newer connection only that version is read, so it can have another form, and the
    plugin still shows as one that needs a newer Shrimpl.
  - Each ability answers for itself, so a plugin can have any of them alone, and one it gets with an update needs the user's permission (R17.7). Shrimpl
    never asks for something of a later version of an ability than the plugin names.
  - Abilities: `make-apps`.
  - Why a plugin's manifest can't be used is in the log, and a plugin's own tests fail with it. That is so for a value in the XML that isn't a number,
    or isn't true or false, too, and in the tests for an ability that the library doesn't know.
- R17.3 With `make-apps` a plugin makes an app on the device for a site, brings it in line with changed settings, and removes it. It says which settings it
  follows, whether a site can be on the local network, whether Android asks about each, which version makes them, and whether the user has a copy of its key, all
  without a default: one that doesn't say so counts as not copied (R5.3). A result without a version has the version it named.
  - A site comes with a name made up for it and this plugin, its name, address, icon, and settings, each by a name that keeps its meaning,
    and with the package, the version code and the files the app has to have.
  - The app needs an activity that the launcher shows, as Shrimpl opens it by that, and one with the action `com.valghora.shrimpl.action.WEB_APP`
    (docs/TEMPLATE_SPEC.md T4.6), without which Google Play's build doesn't see it (R12.8). The library can check an app that a plugin made for all of this
    in the plugin's tests, and for the key it is signed with (`PluginTester.checkApp`). It doesn't look into the files.
  - An app that Shrimpl wants replaced and that has the plugin's own key is updated and not removed, so the user stays signed in.
  - Before a plugin removes an app to make it again it looks whether Android lets it install apps, as nothing would be left of the app otherwise (R11.7).
  - Before the first of some work it is asked to get ready, such as to make its key, and says which one it signs with.
  - One key signs all apps of a plugin. An app with another certificate than the plugin named ends its build with an error, as Shrimpl would offer Fix
    for it for ever. A key that can't be read is said to be there, so that no app needs Fix for it.
  - An older side ignores a setting, step or field that it doesn't know. A result it doesn't know counts as interrupted.
- R17.4 Work has a name that Shrimpl chooses, so asking twice starts it once. Shrimpl asks how it goes; the plugin never calls Shrimpl.
  - The plugin writes down how each site's work ended and keeps it until Shrimpl says that it has heard of it. Work that was cut short
    because the plugin's process ended says so, and isn't taken up again by itself. An error in the plugin's code ends only the work, as failed.
  - What Android asks for a site is an activity that the plugin names and Shrimpl opens, since only the app the user sees may open one. Android tells
    which app named it, not what it opens, so each step of the work opens one by itself, and any other waits for the user (R6.5).
  - The plugin learns which Shrimpl gave it the work, by its package as Android names it, since both versions can be on the device. Each sees and ends
    only its own work.
  - Each call has a time limit, and the work, each file and the number of sites have a largest size. What can't be read is an error with a code of its
    own, never a crash. A plugin's texts are cut to a length and one line, without characters that can't be seen or turn around the text after them. A
    question can have up to four paragraphs. Its name is at most 30 characters, and its package stands in for a name with nothing to see.
- R17.5 A plugin answers only a Shrimpl it knows, by package and certificate as Android gives them for the caller, and never by what the caller says.
  A plugin's debug build also answers debug builds of Shrimpl, whose certificate is that of whoever built them.
- R17.6 A plugin describes its settings as rows of a few kinds, which Shrimpl draws as its own: switch, choice, note, button, a file to save or to
  open, with a password or without, a page of the plugin's own, and a card for what needs the user's attention, over the rows of the section of
  the row its button selects, or at the top of the page. Rows can stand under a section's title with one of Shrimpl's section icons, and be greyed
  out. Files and passwords go through Shrimpl, which keeps neither.
  - A question, also one for a password, says first whose it is: "From APK Builder (com.example.builder)". That of a plugin that is part of Shrimpl doesn't.
    The question for a password can name what comes of it, such as Import. Without that its button is Continue.
  - A button, or what came of a change, can ask a question first, which Shrimpl shows as its own. What came of a change is a message (R1.7), which goes where that row's card would when it stays.
  - A change is asked for once: when the plugin goes in the middle of it, Shrimpl says so and doesn't try it again.
  - A plugin's own page opens only when that plugin named it. Android doesn't tell whether the activity is its own.
  - The plugin fails with the name of a row that is wrong, so its author meets that first. Where Shrimpl can't read a row, it leaves out only that one.
  - The plugin's process is kept while the user answers a question of its own.
  - The page shows its other sections, such as About, together with the plugin's. After half a second they show without it, under a spinner in the place of the settings.
- R17.7 Shrimpl calls no plugin before the user has allowed it. What is allowed is the plugin with the certificate it had then, for the abilities it
  asked for then. One that had no time to answer before Shrimpl's process ended is asked again at the next start.
  - Another app under its name isn't the plugin, and isn't called: Shrimpl looks before and after it connects. One that wants to do more isn't used either, until the user allows that too.
  - One that can't be used any more, as after an update that wants more or needs a newer Shrimpl, gets no more work: what it has ends, and each app that is
    left says why.
  - The question says what the plugin can do and what it gets, its package, the start and end of its certificate's fingerprint, and which app installed
    it, as far as Android tells: the name of an app that came with the device, or the name and the package of any other. For one that was allowed before, it says what is new.
  - When the user takes it back, its work ends and the names of its sites are forgotten. Shrimpl waits for nothing of it any more and opens nothing it
    names, also when it goes on. Its apps stay in the list (R4.6). One that was stopped and doesn't answer when it is allowed again stays stopped.
  - With full storage, what a plugin says counts until Shrimpl's process ends. Allowing one or taking that back fails then, and says why.
  - Shrimpl looks for plugins when it starts and whenever an app on the device changes, and asks one again what it can do
    once it was updated, installed again or lost its data. So Fix shows (R11.7) when a signing key went with it.
- R17.8 A plugin that makes apps builds and installs them as the APK Builder does, for the same pages and with the same steps (R3.4). Shrimpl gives it
  one app at a time, and opens what Android asks while a window of Shrimpl's shows.
  - Whether an app is installed, which build it is and who signed it is what the device says, never what the plugin says.
  - A build that outlives Shrimpl's process is found again under the app's ID and its number (R11.13).
  - A plugin that Android doesn't let install apps ends the build with a text that says so: the setting is the plugin's, not Shrimpl's (R6.3). Fix looks
    for that before it uninstalls anything (R11.7).
  - Cancel waits for a plugin that doesn't stop for half a minute, and for ten minutes while Android's question is open, which can still be answered. Then the
    device says what became of the app.
  - After a change on the plugin's page Shrimpl asks it again what it can do, so that a key imported there counts at once.
- R17.9 Plugins has a page of its own, which opens from an icon in the top bar of Settings, before Backup or restore. The icon has a dot while a plugin
  needs the user's permission, and its name says how many do ("Plugins, 1 needs your permission").
  - It lists the plugins that are part of Shrimpl ("Included with Shrimpl"), which is the APK Builder in the standard build and none in Google Play's
    (R12.8), then those on the device. Each says how it stands, with a button for what the user can do:

    | It says | Button |
    |---|---|
    | "Needs your permission" | Allow |
    | "Allowed" | none, it opens the plugin's page |
    | "Doesn't answer" | Try again |
    | "Asks for more than you allowed" | Review |
    | "Signed with a different key than before" | Review |
    | "Needs a newer Shrimpl" | none, it opens the plugin's page |
    | "Not needed, as Shrimpl already includes it" (R17.11) | none, it opens the plugin's page |

  - Plugins with the same name, whatever its case, have their packages under it.
  - A text under the list says that plugins are separate apps, and that Shrimpl doesn't check them. With no plugin the page says "No plugins" and that.
  - A plugin's page has its settings (R17.6), under Access the switch "Allowed", and under About its version, its package and "App info", where Android
    uninstalls it. The page of one that is part of Shrimpl has no switch and no App info. Turning the switch off asks first.
  - A plugin the user has stopped gives the icon no dot, until it was uninstalled and installed again.
  - A plugin that is uninstalled takes its page with it.
- R17.10 The apps of a plugin that can't be used stay in My Apps, open as before, and wait for it: one that was uninstalled, that isn't allowed (any
  more, or again after its key changed or it asked for more), or that needs a newer Shrimpl.
  - They are in the state Plugin unavailable (R2.2), over every state but Another Shrimpl's. Nothing that would need the plugin is offered. Uninstall opens
    Android's App info of the app, where the user can uninstall it, as Shrimpl can't without the plugin.
  - A notice in My Apps (R3.3) says which plugin is missing, how many of its installed apps can't be updated and until when. For one that was uninstalled it says
    how to go on: install it again, and import the copy of its signing key; without a copy, use something else that can build the apps, if there is any, in the app's settings, or install the plugin again, whose new key means Fix. For one that isn't allowed
    it has Open settings, which opens the plugin's page. Dismiss hides it until the plugin was back. There is none for a plugin the user has stopped.
  - The categories and General of the app's settings (R2.3) have a Caution notice that says so: settings that need a rebuild wait. Where the plugin was uninstalled and something else can build
    the app, Shrimpl or another plugin, the notice has "Build with Shrimpl", with its name. It asks "Build Example with Shrimpl?" first, then Cancel or Change. An app that is installed usually has
    another key, so Android asks to uninstall it before the new one is installed, as Fix does (R11.7), and the question says so. One that has the key of what is to build it, as after an
    import of that key, is updated, and the question says that the user stays signed in. The question also lists the settings in use that this one doesn't follow, as the one before a web
    app becomes a native one does. What can't open the local network isn't offered for a site there. The saved settings are built; changes that aren't saved
    stay on the page. Saving with the card of another builder does the same with the changes. Until the new app is installed the old plugin stays the app's.
  - In General, under the notice, the app keeps its card, "Native app",
    "Made by <plugin>", which no other app is offered. Changing it to a web app says that the user has to uninstall it first, and opens App info.
  - What needs a build waits as after a restore (R11.12), its icon too, and the app is Rebuild ready once the plugin is back.
  - Shrimpl keeps the name of a plugin that was allowed once, or that an app found again in a restore needs (R11.12), for these texts, for as long as an app in the list is
    that plugin's.
  - An app whose plugin, or whose builder, isn't there goes over to the one that has taken its place: the plugin with that package, once the user has allowed it with
    another key, or a builder that signs with the key the app was signed with. It is Fix required (R11.7) if that has another key. A certificate can be
    read from any app, so a plugin that only names it doesn't count until an app it made has it.
- R17.11 The standard build doesn't use the APK Builder that is an app of its own, as it has the same one (R12.8). It never calls it, offers no card for it, and doesn't ask the user
  to allow it. Its page has the switch "Allowed", which is off and can't be changed, and App info to uninstall it.
  - An app that it made, as in a backup from the Google Play build, belongs to the included one, and is Fix required (R11.7) if that has another key.

## Known limitations

- Shevery and Root installs, hinges, window snapping, TalkBack, and how Shrimpl looks and feels are
  verified only on the owner's devices (docs/TESTING.md).
- Google's developer verification for sideloaded apps may block or warn about installs on certified
  devices.
- The WebView limitations in docs/TEMPLATE_SPEC.md (sign-in blocks, no background push).
- Losing the signing key without a backup makes web apps impossible to update.
