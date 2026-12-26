# Web app template: specification

The behavior every web app has, implemented once in `:template` (package `com.valghora.shrimpl.webapp`) and
`:core`'s `DesktopSessionController`. Shrimpl never changes this code per site; a web app differs
only in its profile (`assets/shrimpl/profile.json`, fields from `core/.../profile/Profile.kt`), its
patched manifest and its icon files (docs/SHRIMPL_SPEC.md R7, R8).

Requirement IDs are T1 to T8; code comments in the template cite them. T3 to T6 are how every web app
meets Google's adaptive and desktop app quality guidelines (multi-window, the header, keyboard,
mouse and zoom, context menus, drag and drop, full screen, printing); departures are in
docs/DEVIATIONS.md. MUST and SHOULD are used as in
docs/SHRIMPL_SPEC.md. Profile fields are written `profile.field`.

## T1 Build

- T1.1 Kotlin with AndroidX Views. Runtime dependencies are exactly `:core`, androidx.core:core-ktx,
  androidx.appcompat, com.google.android.material, androidx.activity:activity-ktx, androidx.webkit
  and androidx.swiperefreshlayout (pure Java, for T5.12); tests use junit 4. No Compose (every web app is a copy of the template, and Compose
  would add megabytes to each), and no native code at all (docs/SHRIMPL_SPEC.md R0).
  *Outside code:* `template/build.gradle.kts` (dependencies).
- T1.2 Release builds use R8 with code and resource optimization and the optimized default rules
  (`optimization { enable = true }`); keep rules only when code genuinely needs them, in
  `src/main/keepRules/*.keep` (there are none).
  *Outside code:* `template/build.gradle.kts` (release optimization).
- T1.3 SDK checks: minSdk is 36 (Android 16), so no `SDK_INT` guards for APIs at or below 36; an API
  from 37 is guarded, with a fallback. androidx.webkit
  features are checked at runtime, each call directly inside its own
  `if (WebViewFeature.isFeatureSupported(X))` (nested, never `a && b`: lint's RequiresFeature does not
  follow it).
  *Outside code:* lint's RequiresFeature check and AGENTS.md.

## T2 Core logic (`DesktopSessionController`, pure JVM)

Constructed with a `ZoomStore`, a `UaStore` and a `SessionConfig` built from the profile
(`Profile.sessionConfig()`). It provides:

- a. `classify(url)`: INTERNAL (`profile.internalDomains`), OAUTH (`profile.oauthDomains`),
  EXTERNAL, PASSTHROUGH (about:, blob:, data:, javascript:), SPECIAL_SCHEME (intent:, mailto:, tel:,
  sms:, market: and other non-http schemes) or BLOCKED (malformed, or http(s) without a host). Host
  matching is case-insensitive, `host == d` or ends with `.d`, ignores a trailing dot and user-info.
- b. Zoom (T5.7) at a desktop browser's levels, 50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200,
  250 and 300 %, default 100, persisted, a stored value snapped to the nearest level.
- c. `resolveKey(keyName, modifiers, repeatCount)`: RELOAD (Ctrl+R, F5), ZOOM_IN (Ctrl+= / + /
  numpad +), ZOOM_OUT (Ctrl+- / numpad -), ZOOM_RESET (Ctrl+0 / numpad 0), PRINT (Ctrl+P),
  NEW_WINDOW (`profile.newWindowShortcut`, only with `profile.enableMultiWindow`), or NONE. Modifiers
  must match exactly. RELOAD, PRINT and NEW_WINDOW resolve only when `repeatCount == 0`.
- d. Context menu actions per hit type, Hide element and then App options last wherever there are
  any: link → copy link, open link, hide element, App options; image link → copy link, open link, save
  image, hide element, App options; image → save image, hide element, App options; anything else
  → none of its own, so the app shows hide element and App options (T5.5).
- e. Wake state: awake = interactive and any display on and not (`profile.pauseOnPowerSave` and power
  save). Starts awake; emits SLEEP or WAKE only on change.
- f. User agent: `resolveUa` (user choice > learned desktop > `profile.userAgentMode`; AUTO is
  desktop on large screens or PCs, else mobile; reason "override" when `profile.userAgentOverride` is
  set), `buildUserAgent` (the override; desktop = Linux Chrome with the WebView's Chrome version;
  mobile = the WebView agent without `; wv` and `Version/x.y`), `isStoreRedirect` (market:, Play
  Store intent: and https URLs) and `toggleTarget`.
- g. `validateShortcuts()`: key names `KEYCODE_[A-Z0-9_]+`, non-blank labels, and no site shortcut
  or New Window shortcut that collides with a built-in from c.
- h. Colors are `HexColor`'s, which Shrimpl's profile form shares: `isDark` (WCAG contrast against
  white >= against black) and `rgb` (`#RRGGBB` only).

Unit tests cover every branch with a fixed fixture config, including look-alike hosts
(`notexample.com`, `example.com.evil.example`), user-info tricks and repeated key events.

## T3 Window, insets and header

- T3.1 The UI is built in code: a root `FrameLayout` holding one `DesktopWebView` (MATCH_PARENT). No
  action bar, toolbar or XML layout. The theme is `Theme.Wrapper` (Material3 DayNight NoActionBar)
  with the user's dynamic colors (`DynamicColors`), so the template's menus, dialogs, messages and
  App options panel follow the user's Material theme, as Shrimpl does. The app's own theme always
  follows the device's light or dark theme, also when that changes while the app is open; Dark mode (T6.21)
  changes only the site.
- T3.2 Edge to edge: system bar styles follow the header colors (dark or light icons as each color
  needs); the root pads for system bars, caption bar, display cutout and IME insets, and consumes them.
- T3.3 Header colors, from `profile.headerMode`, a live setting (T5.8, T5.9): a change recolors the header at
  once, to Dynamic with the colors of the page showing:
  - **System:** the system surface container color for the current light or dark theme.
  - **Custom:** `profile.headerColor`.
  - **Dynamic:** in windows without a caption bar (phones, full-screen tablets) a document-start
    script on internal domains samples the page background along its top and bottom edges,
    ignoring overlays (dialogs, `aria-modal`, fixed panels narrower than 90 % of the window, colors
    below 94 % opacity; where nothing is opaque, the color the page's canvas shows: the root's
    background, else the body's, else white), after loads, history navigation, resizing and theme changes. The status bar
    takes the top color and the navigation bar the bottom color, cross-fading over 250 ms. Desktop
    windows, and pages that haven't reported, use the System color.

  The caption bar is transparent with icon contrast matching the header; the task description
  (label `profile.name`, primary and background color) and the WebView background use the header
  color. Night-mode changes re-apply all of this without recreating the activity.
- T3.4 Every user-visible string is a resource and every resource is used (zero UnusedResources).
  Labels that name the app (task description, notification channel, the site's shortcut group) use
  `profile.name`.
  *Outside code:* the template's resources; lint's UnusedResources at 0.
- T3.5 Messages: a short text about what just happened shows as a card like Shrimpl's (docs/SHRIMPL_SPEC.md
  R1.7), with its shape, icons and colors, one at a time (`MessageHost`).
  - Over the page it is at the bottom of the window, 16 dp in from the edges and at most 600 dp wide, centred.
    While App options is open it is there instead, at the bottom of its page above Discard and Rebuild, as
    wide as the settings.
  - Its colors are those of the device's light or dark theme (the design standard, color.md, "Status"), also when that
    changes while it shows.
  - How long it shows follows R1.7 there: 4 seconds, or 10 with a button such as Undo, and later
    where the user asked Android for more time to read or act. An error stays until its Dismiss, or its other button, is
    selected or until what failed is tried again, except "Fix the highlighted settings first", which
    the settings show too. One App options still shows as they close goes on over the page, and back with
    them when they open again.
  - One for a hidden window waits until the window is back, the last if there are more.
  - Any of them goes when swiped left or right (`SwipeAway`): let go of 56 dp from its place or thrown, it
    leaves, else it goes back. A swipe is the same as its Dismiss, and doesn't select another button.
    Screen readers can dismiss it too.
  - It fades as it comes and goes, and what it is over or under slides rather than jumps (`Unfolding`):
    in App options the fade behind it, the room at the page's end, and Discard and Rebuild, which come
    and go the same way. At once with the system's Remove animations.
  - When its button goes with the keyboard focus on it, the focus goes back to the page, which stays where it was
    scrolled to, or to what had it in App options, not to the first link or control. The same goes for Discard and
    Rebuild (T5.13), and for the page as the "Hide this?" bar (T5.10) or full-screen video (T6.13) goes.
  - Its buttons are in the color of the card's icon, as is their background under a pointer, a
    press or keyboard focus. They are where Shrimpl's are (docs/SHRIMPL_SPEC.md R3.3): one beside a text
    that takes at most two lines there, else in a row under it, its label ending 28 dp from the
    card's end either way. One that stays and has a button that acts has Dismiss before it, both under the text.
  - Screen readers hear it as it appears (a polite live region), an error with "Error" before it, as only
    its icon and color say so on screen.
  - The hint (T5.8) and the notice that Shrimpl is needed (T5.13) are the same card in the same place,
    Info with Dismiss, and hold for longer: another message takes their place for its own time, and then
    they come back (`MessageHost.stand`), without screen readers hearing them again.

## T4 Manifest and windowing

- T4.1 No `screenOrientation`, `minAspectRatio`, `maxAspectRatio`, `resizeableActivity="false"` or
  `setRequestedOrientation`.
  *Outside code:* `template/src/main/AndroidManifest.xml`.
- T4.2 Features, all `required="false"`: type.pc, touchscreen, microphone, camera,
  camera.autofocus, location, location.gps. Permissions: INTERNET, POST_NOTIFICATIONS, RECORD_AUDIO,
  MODIFY_AUDIO_SETTINGS, CAMERA, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, ACCESS_LOCAL_NETWORK (T6.24, in every app), and for Stay connected
  (T8.5) FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_MICROPHONE and
  FOREGROUND_SERVICE_CAMERA. Shrimpl's patcher removes those the profile doesn't enable
  (docs/SHRIMPL_SPEC.md R7.3, R8.2).
  *Outside code:* `template/src/main/AndroidManifest.xml`.
- T4.3 `<application>`: label, icon, round icon, theme, hardware acceleration, `allowBackup="false"`,
  data extraction rules that exclude everything from cloud backup and device transfer (sign-ins never
  leave the device), `enableOnBackInvokedCallback="true"`, no cleartext traffic.
  *Outside code:* `template/src/main/AndroidManifest.xml` and `res/xml/data_extraction_rules.xml`.
- T4.4 `MainActivity`: exported launcher, icon and round icon, `resizeableActivity="true"`,
  `configChanges` for orientation, size, layout, keyboard, navigation, UI mode, density, font scale,
  color mode and touchscreen (a deliberate deviation from the adaptive guidance, see
  docs/DEVIATIONS.md), launch mode, `<layout>` default and minimum sizes, and the multi-instance
  property.
  *Outside code:* `template/src/main/AndroidManifest.xml`.
- T4.5 Multi-window: with `profile.enableMultiWindow` the launch mode is `singleInstancePerTask`,
  `PROPERTY_SUPPORTS_MULTI_INSTANCE_SYSTEM_UI` is true, and NEW_WINDOW starts `MainActivity` with
  `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_MULTIPLE_TASK` at the start URL. Otherwise `singleTask`.
- T4.6 A label for web apps: `MainActivity` has an intent filter with the action
  `com.valghora.shrimpl.action.WEB_APP` and no category. Nothing starts it. With it a Shrimpl that may
  not see every app with a launcher icon can still ask Android for web apps alone. Shrimpl finds them by
  their launcher icon for now (docs/SHRIMPL_SPEC.md R2.2, R11.6), since older ones don't have the label.
  *Outside code:* `template/src/main/AndroidManifest.xml`.

## T5 Input

- T5.1 The WebView is focusable (also in touch mode) and takes focus at start.
- T5.2 Drag and drop: on drop, `requestDragAndDropPermissions(event)`; the WebView still handles it.
- T5.3 Keys: `dispatchKeyEvent` resolves key-down events through T2c and consumes only built-ins;
  every other key, site shortcuts included, reaches the page unchanged. Esc first leaves full-screen
  video (T6.13), then stops a page that is loading (T6.23).
- T5.4 The Keyboard Shortcuts Helper lists two groups: the site's shortcuts (titled `profile.name`)
  and Window (Reload, Stop loading (Esc), Zoom in, Zoom out, Reset zoom, Print, App options, Context
  menu (Shift+F10) and New window when enabled). While App options is open it lists that window's: Search
  (Ctrl+F, T5.8).
- T5.5 Context menu, always on: no setting turns it off, and a stored profile's old
  `nativeContextMenu` is dropped. Copy link, Open in browser and Save image, per T2d, then Hide
  element (T5.10), then "Settings" (App options) under the menu's only divider, 1 dp in the outline
  variant color. With only Hide element and Settings there is none. Image links copy the anchor's
  href (`requestFocusNodeHref`), not the image URL.
  - Every right-click and long-press opens a menu that has Settings. On anything but a link or an image the
    app's menu has Hide element and Settings: empty space, buttons, video, frames, email links, text
    with nothing selected. Only another menu takes its place:
    - Android's text menu, on selected text (a long-press selects the word under it, a button's
      label too) and in fields, has Settings as its last item (`DesktopWebView`).
    - The site's own menu. Many sites block the browser's menu (`preventDefault`) and show none, so
      that alone doesn't count: a document-start script on the internal origins (`PressMenuBridge`)
      compares what is on screen at a grid of points from the press to 0.3 s after the block, and
      the site keeps the press only if something changed. A canvas that blocks the menu always keeps
      it, as what it draws can't be compared.
  - Where the page can't answer (inside a frame, or on another site's page) the menu opens 0.6 s after the
    press, once the finger has lifted, unless a menu is open by then. So it does in a field, for a mouse or a
    key on selected text, or in a web component that is closed to scripts and has the focus or selected text, where
    Android's menu may not open. For text a finger selected it always does, so the
    app's menu leaves that press to it, however long a slow device takes, and also as Android widens the
    selection, such as to a whole email address, or its handles are moved.
  - Drawn as Android's own menus (`ContextMenuPopup`): the theme's dynamic colors (T3.1), a 16 dp
    container on the surface container color, as wide as its longest item (112 to 280 dp), 48 dp
    items with 12 dp rounded highlights and a Material Symbols icon each. Long-press, right-click
    and the keyboard open the same popup, at the finger or pointer, kept inside the window;
    `DesktopWebView` hands the system's context menu call to it, and a call that opens nothing goes on as
    WebView's own.
  - The menu key and Shift+F10 open it for the link or image in focus, or with Hide element and
    Settings. Arrow keys move, Enter selects, Esc or Back closes; accessibility services hear a pane
    titled "Context menu".
- T5.6 Back goes back in the page history while it can (`OnBackPressedCallback` kept in sync in
  `doUpdateVisitedHistory`); full-screen video takes Back first.
- T5.7 Zoom: the zoom row of App options (T5.8), Ctrl+= and Ctrl+-, and Ctrl + scroll wheel or
  trackpad scroll (one level per whole wheel notch; a trackpad's small scrolls add up to one) step
  through the zoom levels (T2b); the row's percentage and Ctrl+0 go back to 100 %. The zoom is kept
  across launches, and applies to the page showing at once, without a reload.
  - A page laid out at the window's width (Mobile, and Desktop on a PC or a screen at least 600 dp
    across, T6.1) zooms whole, as in a desktop browser: its scale (`setInitialScale`) makes the window
    fewer CSS pixels wide, so the page reflows and its media queries answer. Once the page has laid
    out at the new width, its visual scale is set to the zoom, since WebView keeps a reloaded page's
    scale. Changes apply one at a time, since WebView drops a scale set while the page lays out the
    one before; a scale the page never lays out is set once more.
  - A wide overview (Desktop on a smaller screen, T6.1) keeps fitting the page to the window, so
    there the zoom goes to the text zoom instead.
  - Page text follows the system font size (font scale 1.3 is a text zoom of 130 %, to the nearest
    10 %) and its changes, on top of the zoom.
  - Pinch zoom on touch (built-in controls, no on-screen buttons) magnifies on top of the zoom, until
    the next page or zoom change.
- T5.8 App options: the app's own settings, which users see as "Settings" wherever they open them
  (App options is their name in the code and these documents), opened by Ctrl+, (once per press,
  T2c), by "Settings" in the app icon's launcher shortcuts, and last in the context menu (T5.5),
  whatever is pressed.
  - Two levels: a list of categories titled with the app's name (as built, on one line; screen
    readers hear "Settings" as it opens, then the name as its heading), then the settings of one
    category, titled with its name. The title of the categories has Backup or restore (T5.14) at its
    end, before the X where there is one. The categories, in order: General, Page, Blocking, Menu
    (it has no settings yet and says so), Permissions, Power and Window, each with a decorative 24
    dp icon, Shrimpl's own for the sections they share, and no description.
  - Search, over the categories: the search of Shrimpl's New app page (docs/SHRIMPL_SPEC.md R3.1), a
    pill labeled "Search" in the rows' color and, 8 dp after it, a round tonal button of its height
    (56 dp), 16 dp above the categories. It finds settings as the text changes (`OptionSearch`):
    those with every word of it, as a part of a word and in any case, in their title, their
    description, their menu's values or their category's title. The keyboard's search key only hides
    the keyboard. The button is a magnifier that is off while the field is empty, and an X that clears it.
    Ctrl+F goes to the field, from a category's settings back to the categories first where they show one
    level at a time; the page has its own Ctrl+F while App options is closed.
    - What it finds shows as the settings' own rows, working as on their category's page, each group under
      its category's icon and title, with the legend of T5.13 above them; "No settings found" (a polite live
      region) when there are none. A setting changed there stays until the text changes.
    - One level at a time, they take the categories' place. With two panes they are beside the categories,
      on a page titled "Search results", with no category selected; selecting one ends the search.
    - Back, and the back arrow of a layout that fills the window, end the search first, and Esc
      clears it. Keyboard focus on what it found, or on the button, goes to the field then. A resize
      keeps the search.
    - The keyboard makes App options smaller, never covers it. With a hardware keyboard, focus
      doesn't start in the field.
  - The window's size picks the layout, never the device type (`OptionsLayout`; the sizes and their
    reasons are in docs/WINDOW_SIZES.md):

    | Window | App options |
    |---|---|
    | Narrower than 600 dp, or shorter than 480 dp | fills the window, one level at a time: a back arrow and a large title that shrinks as the page scrolls (32 to 22 sp over 56 dp, still centered on its line), as Shrimpl's settings pages with one pane |
    | From 600 dp | a centered popup, 720 by 480 dp on every page: one level at a time, with a back arrow on a category's settings and an X that closes it |
    | From 1200 dp | a centered popup, 1040 by 720 dp, with two panes: the categories, one selected (General at first), and its settings, with an X that closes it and no back arrow. There the categories are cards of their own, 8 dp apart; those that open a page are one group |

    A popup keeps at least 56 dp from the window's sides, title bar and bottom, and shrinks to do so. Its
    contents scroll under its title. Resizing the window changes the layout in place and keeps the
    category on screen; from two panes to one level, that category's settings show.
  - Closing: X, Esc (with a search, the second time), or selecting outside a popup. Back goes from a
    category's settings to the categories where they show one level at a time, and otherwise closes
    it.
  - Pages slide as Shrimpl's do (docs/SHRIMPL_SPEC.md R1.1), on the same spring (`PageSlide`). One level at
    a time, a category's settings slide in from the end edge, the window's or the popup's, over the
    categories, which move a quarter of the width toward the start; Back runs it in reverse, the back
    gesture follows the finger, and the categories keep their scroll. With two panes the categories stay
    still and the settings slide in from the end of their pane. What floats over the bottom of the window
    stays in place. With the system's Remove animations, pages switch at once.
  - It is in the app's own theme, the device's light or dark one (T3.1), whatever Dark mode (T6.21) is.
    A popup of one level is on the surface container color with its items on surface container high.
    With two panes the popup is on the surface container color too, which shows as a 16 dp border and
    a 24 dp divider around two cards on the surface color with 16 dp corners, as Shrimpl's panes are
    (docs/SHRIMPL_SPEC.md R1.1), their items on surface container and the selected category on primary
    container, with its title in bold and heard as selected. Filling the window it is on the surface color
    with items on surface container, as Shrimpl's settings pages. Titles are in the on surface color, as
    Shrimpl's, and descriptions in the on surface variant color. Icon buttons have Shrimpl's 24 dp icons in a
    48 dp target, the back arrow and X in the title's color.
  - It looks like Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): the rows are one group of items 3
    dp apart, the group's outer corners 20 dp and the inner ones 4 dp, each row at least 72 dp tall
    with its title over its description and its control 24 dp after them. The descriptions are the
    edit page's (R1.6): a switch's says what it does when on, and a menu's describes the selected
    value. Zoom's is "Makes the page larger or smaller". The text of a category's rows shares one
    wrap line, 24 dp before its widest control, as on the edit page; Zoom, whose three controls
    would leave the others no room on a phone, wraps before its own (docs/DEVIATIONS.md). A row that
    opens a dialog ends in a chevron (the dialogs are the edit page's, docs/SHRIMPL_SPEC.md R3.3,
    the same width and with the same fields and the same Enter, keep that width as the window resizes, and fade out over
    their buttons when there is more to scroll to), one that
    opens Shrimpl in an arrow leaving a box, and a color in a 32 dp swatch.
  - Switches are Shrimpl's, with a check when on and a cross when off, the check in the primary
    color. Menus are shaped like Shrimpl's (R1.5): 16 dp corners, 8 dp above and below the items,
    each item's text 18 dp from the menu's sides and its highlight a 12 dp shape 6 dp in from them;
    as wide as its longest item (112 to 280 dp), on surface container high in every layout, with a shadow.
  - Screen readers hear the title of each page as it opens, and as a heading. With a keyboard, focus
    moves to the page that opened, and back to the category it came from.
  - Each option applies at once and is remembered in `SessionPrefs`. A switch has a fixed label; the
    whole row toggles it, and accessibility services hear one switch with its label, description and
    state. A menu has its label, then the value and a down arrow at the end; the whole row opens a
    menu that checks the selected value, and accessibility services hear one drop-down list with the
    label, value and description. The zoom row has its label, then Zoom out, the zoom in percent
    ("125%", on one line) and Zoom in, the buttons round and tonal, each a 48 dp target with a
    tooltip; the percentage resets to 100 % ("Reset to 100%") and is a polite live region, and a
    button that can't zoom further is disabled.
  - Its options, in order; those marked ○ wait for a rebuild (T5.13), the others apply at once:
    - **General:** Name ○, Address ○ (the start address) and Domains ○, each edited in a dialog, and Icon ○,
      which opens the app's edit page in Shrimpl (docs/SHRIMPL_SPEC.md R11.11).
    - **Page:** Site layout, when the profile allows the toggle (T6.11), a menu of Desktop and Mobile; Zoom
      (T5.7), the app's own, never sent to Shrimpl; Header color, a menu of System, Dynamic and Custom
      (T3.3); Custom header color, greyed out unless Custom, which opens Shrimpl's color dialog on the edit
      page; Dark mode (T6.21); Pull to refresh (T5.12).
    - **Blocking:** Ad blocking, a menu of Off, Standard (EasyList) and Strict (EasyList and EasyPrivacy,
      T6.19); Hide app banners (T6.22); then the Hidden elements group (T5.11).
    - **Permissions:** Microphone ○, Camera ○, Notifications ○ and Location ○ (T6.5, T7).
    - **Power:** Stay connected ○ (T8.5); Pause when the screen is off, greyed out while Stay connected is
      off, waiting changes included; Pause in battery saver (T8.3).
    - **Window:** Allow multiple windows ○, Default window size ○ and Minimum window size ○, the sizes edited
      in a dialog.
  - A hint makes it known: once per app, after its first page loads, an Info message (T3.5) says
    "Right-click or long-press for app settings".
    It stays until its Dismiss, the panel opened any other way, or Hide element (T5.10) chosen from the
    menu it names; then it never shows again in that app (kept in `SessionPrefs`, which a new build
    keeps). Apps built before it show it once too.
  - There is no Done and no Reset: each change applies as it is made, and is also saved to the app's
    edit page in Shrimpl (docs/SHRIMPL_SPEC.md R11.9), so the edit page always matches the panel.
  - Live changes apply in the app at once, and are sent together when App options closes, however it
    closes, so the edit page never misses one. They go, off
    the main thread, to the App options provider (found by the action
    `com.valghora.shrimpl.action.APP_OPTIONS`) of the Shrimpl that built the app (T5.9), which saves
    them. Without it, the choice holds in the app until its next build.
  - A new build (a new versionCode) forgets the panel's live choices: Shrimpl saved them, so the build
    carries them, or what the user changed on the edit page since. Changes waiting for a rebuild stay until
    a build has them (T5.13).
  - The launcher shortcut carries a random token kept in the app's preferences; a launch without it
    (another app starting the exported activity) doesn't open the panel.
- T5.9 Live settings (docs/SHRIMPL_SPEC.md R11.10): whenever the app comes to the front (onStart),
  it asks the Shrimpl that built it for its live settings, on the same thread that sends App options
  changes, so a change just sent is read back. An answer replaces those settings in the profile and
  the panel's own choices; a new layout reloads the start URL, and the header color (T3.3), Pause
  when the screen is off and Pause in battery saver (at the next wake event, T8.3), ad blocking and
  Hide app banners (T6.19, T6.22, with any newer list copied), the hidden elements (T5.10, without a
  reload), dark mode (T6.21, reloading the page when it changed) and pull to refresh (T5.12, from
  the next touch) apply at once. Without an answer the app keeps what it has; an answer from a
  Shrimpl older than Pause when the screen is off leaves that setting as the app has it, and one
  without Pull to refresh (no choice stored yet, or an older Shrimpl) leaves the app following the
  input connected.
  - The app sends the changes waiting for a rebuild (T5.13) as it asks, and with App options'
    changes, so a backup made in Shrimpl has them (docs/SHRIMPL_SPEC.md R11.12).
  - Only the builder answers: Shrimpl puts its package name and the SHA-256 digest of its signing
    certificate in `assets/shrimpl/builder.json` at build time, and the app sends App options changes
    to (T5.8), asks for live settings from, and copies lists from (T6.19) only a provider in that
    package still signed with that certificate. An app without the file talks to no provider.
- T5.10 Hide element: the context menu's Hide element (T5.5) hides a part of the site
  on every site of the app (its internal domains), at every ad blocking level, Off included (T6.20).
  - It outlines the element under the press (`ElementHider`): a page script, run on demand and never
    at page start, finds it with `elementFromPoint` at the press (in the visual viewport, so pinch zoom
    counts), or the element in focus when the menu key opened the menu. An element inside an SVG
    counts as its outermost `svg`; inside a shadow root or a frame from another site, as its host or
    frame. Not the page's `body`: with nothing there to outline, the bar below opens titled "Hide
    element", with "Select part of the page to hide it." and only Cancel on, and a tap outlines what
    it lands on. Only on the app's own sites; on any other page a message (T3.5) says "Nothing here can be
    hidden".
  - It then outlines the outermost box that holds nothing else that shows (no text, and no other
    element with a size that isn't hidden), such as an ad's slot that keeps its height or a padded
    wrapper, so hiding it leaves no empty space. It stops below the page's main areas: a `main`
    element (or role), a child of `body`, or a box larger than half the window. Smaller steps back in
    to the element pressed. A later tap (below) picks the same way.
  - A bar floats at the bottom of the window, 16 dp in from the edges, at most 600 dp wide and
    centred as messages are (T3.5), on the high surface container color with 28 dp corners: "Hide this?"
    and, 4 dp below, the element's label (a polite live region), then a row of Smaller and Larger
    (filled tonal buttons, as App options' zoom buttons, T5.7) and a row of Cancel and Hide (text
    buttons), each at least 48 dp tall. Smaller and Larger start 20 dp below the words, and the
    labels of Cancel and Hide sit 12 dp above the bar's bottom, as on Shrimpl's notices
    (docs/SHRIMPL_SPEC.md R3.3). Larger outlines the nearest ancestor of another size (never
    `body`), Smaller goes back down, and each is off where it can't go. Up and Down do Larger and
    Smaller, Enter hides unless a button of the bar has focus, and Esc or Back cancels;
    accessibility services hear a pane titled "Hide element". A new page in the main window closes
    the bar.
  - While the bar shows, a tap or click on the page (`DesktopWebView.tapHandler`) outlines the element
    under it instead of reaching the page, so another element can be chosen, such as text, whose long
    press selects it; a tap on nothing that can be hidden keeps the outline, or the bar's request to select. A press that moves past
    the touch slop, or a second finger, goes to the page with its held-back down event, so the page
    still scrolls and zooms.
  - The outline is a fixed, click-through box over the element: a 2 dp #0B57D0 border with an 18 %
    fill and a 1 dp white ring, so it shows on light and dark pages alike, following scrolls and
    resizes.
  - The page builds the element's selector, one that matches it alone: a hand-written id (no run of
    three digits, no mix of letters and digits five long, unique on the page), else a path of tags and
    up to three classes that don't look generated or like states (`active`, `is-open`, `css-1x2y`),
    from the element up to the nearest such id or `body`, as short as still unique, with
    `:nth-of-type()` only where siblings would match too. Without one, Hide is off.
  - The label is the element's `aria-label`, `alt`, `title` or first text, one line of at most 80
    characters, else its kind: Image, Video, Embedded content, Navigation, Sidebar, Header, Footer,
    Dialog, Form, Button, Link or Page element.
  - Hide adds the element to `profile.hiddenElements` (selector and label; `core/.../adblock/
    HiddenElements.kt`) and hides it at once; a message (T3.5) says "Hidden", with Undo. The app takes only
    a selector a list's `##` rule could be (T6.20), at most 1,000 characters; the list keeps at most
    200, dropping the oldest, and a selector hidden again moves to the end.
  - The list is a choice like the panel's (T5.8): kept in `SessionPrefs` and applied at once, until
    Shrimpl answers (T5.9) or a new build carries it. Each change (a hide, Undo, Show again) sends the
    whole list to the builder's App options provider at once, so the app's edit page shows it
    (docs/SHRIMPL_SPEC.md R11.9) and a rebuild keeps it. Live settings carry it back; an answer
    without it, from an older Shrimpl, leaves the app's own list and its choice in place.
- T5.11 Hidden elements: what Hide element hid, oldest first, the last group of App options' Blocking
  category (T5.8), under a heading of that name.
  - Each row is an item with the element's label, on at most two lines, and an X, a 48 dp icon
    button with the tooltip "Show again", which shows the element again and which screen readers
    hear as "Show again:" and the label. Changes apply to the page showing at once, without a
    reload. With a keyboard, focus moves to the next row's X.
  - With nothing hidden it says "Nothing is hidden. To hide part of a page, right-click or
    long-press it. Then select Hide element.", a polite live region, so it is heard when the last row
    goes.
- T5.12 Pull to refresh (`profile.pullToRefresh`, set in App options, T5.8, and on Shrimpl's edit
  page; a live setting, T5.9): a finger dragged down while the page is at its top pulls Material's
  refresh circle out under the header (`PullToRefreshLayout`, androidx.swiperefreshlayout), and
  letting go past its threshold reloads the page, as Reload does. The circle stays until the reloaded
  page shows; the loading bar (T6.23) carries on with the rest.
  - With no choice stored (null, as every app has until the user flips the switch), it follows the
    input, as the adaptive guidance decides by pointer precision, never by device type: off while a
    mouse or trackpad is connected (`hasFinePointer`), as on a Googlebook or a tablet in a keyboard
    case, and on with touch alone, as on a phone or tablet. It is read at each touch, so plugging a
    mouse in or out counts from the next one. The panel's switch shows that default; flipping it
    stores a choice.
  - Only a finger starts it: a mouse, trackpad or stylus drag reaches the page as before. Reload
    (Ctrl+R, in the Keyboard Shortcuts Helper, T5.4) stays, so the gesture is never the only way.
  - Never while full-screen video (T6.13) or the Hide element bar (T5.10) shows.
  - The page's own scrolling comes first: the WebView scrolled down, or an element under the finger
    scrolled down inside the page (a chat list or a feed in a box), keeps the drag as a scroll, and so
    does an element whose `touch-action` leaves the page no vertical panning (maps, drawing
    canvases). WebView tells only the first, so a document-start script on the internal origins
    (`PageScrollBridge`) answers each `touchstart` with whether something under the finger holds the
    drag; a page off the app's sites, which has no script, is taken to hold nothing once 150 ms pass
    without an answer.
  - The circle takes the device's Material colors (T3.1): the theme's primary color on its high
    surface container color, read at each touch, never the site's colors, the header color or Dark
    mode (T6.21).
- T5.13 Changes that need a rebuild: the name, address, domains, icon, permissions, Stay connected and window
  settings are in the APK, so a change to one waits in the app (`SessionPrefs`, `RebuildChanges`) until
  Shrimpl rebuilds it with all of them at once.
  - Each such setting has a 10 dp mark after its title: a ring, or a filled dot once a change of it
    waits. A category's title has the dot while a change in it waits. Above the settings of a
    category with marks, a legend says "Requires app rebuild" beside a ring, and "Waiting for
    rebuild" beside a dot while any change waits. It lines up with the settings' titles in a layout
    that fills the window, and with the left edge of the page's title, or its back arrow, in a
    popup. Screen readers hear the same words with the setting or category.
  - A row shows the value it will have. Set back to what the build has, it waits no more.
  - While anything waits, every page has Rebuild with the number of settings, a filled button, and
    Discard, a text button before it, at the bottom end of the window or the popup, floating over
    the page; with two panes, over the settings.
  - In a layout that fills the window, the categories and every category's settings fade out across
    the 56 dp above what floats at the bottom, and at the bottom of the window while nothing does,
    and scroll clear of the fade, as does a row that gets keyboard focus. The notice that Shrimpl is
    needed floats there too. In a popup the same fade is there while something floats at its bottom,
    and only then.
  - While the on-screen keyboard leaves App options less than 320 dp, as on a phone on its side, the fade, Discard
    and Rebuild are gone, as they would cover the search that is typed in.
  - Closing App options, or the app, keeps what waits; Discard forgets all of it and leaves the live
    settings alone. A message (T3.5) then says "Changes discarded", with Undo, which brings it back;
    a setting changed since keeps its newer value. A build drops only the changes it has
    (`RebuildChanges.against`), so an update made for another reason loses none.
  - Values are checked as the edit page checks them (docs/SHRIMPL_SPEC.md R4.2): what is wrong shows in the
    setting's row in the error color, and Rebuild then says "Fix the highlighted settings first".
  - Rebuild asks the builder's provider for its rebuild page and opens it (docs/SHRIMPL_SPEC.md
    R11.11). The changes stay in the app until the rebuilt app starts, so turned down or failed they
    are still waiting. When Shrimpl gives no page (an older one, or an app it doesn't know), a
    message (T3.5) says "Shrimpl can't open this app".
  - Without the Shrimpl that built the app, the settings that need it are greyed out, Rebuild and
    Discard don't show, and a notice pinned under those categories says "Shrimpl isn't installed"
    (T3.5). Its Dismiss hides it on every category until App options opens again.
- T5.14 Backup or restore: a 48 dp icon button at the end of the categories' title (T5.8) backs up
  and restores the app's settings, or opens Shrimpl's page for several apps or for Shrimpl's own
  settings.
  - It is a step at a time, each two or three cards with an icon, 8 dp apart and with the same
    corners: "Backup or restore" with Backup and Restore; each of those with This app, Multiple apps
    and Shrimpl; and "Restore <name>" with Import and Rebuild, once a file is picked. A back arrow and Back go one step back.
  - It is a bottom sheet where App options fills the window, and elsewhere a centered popup, both
    with Cancel at the bottom end, on the surface container color with its cards on surface container
    high. Every step has the same height, that of Shrimpl's own steps (docs/WINDOW_SIZES.md). In a
    window too short for them the cards scroll, and fade out over Cancel as in Shrimpl
    (docs/SHRIMPL_SPEC.md R1.3).
  - Steps slide as App options' pages do (T5.8, `PageSlide`), and the back gesture moves them with
    the finger. The sheet's handle and Cancel stay.
  - The file is Shrimpl's (docs/SHRIMPL_SPEC.md R11.12, `SettingsBackup`): the live settings (T5.9)
    and the changes waiting for a rebuild (T5.13), called the app's name, "settings", the date and
    ".json". Not the icon, the page zoom or anything of the site's. Android's file picker chooses
    it, so the app needs no permission.
  - Backup, This app asks where to save the file. "Settings backed up" says so (T3.5).
    With a setting to fix (T5.13) it says so instead.
  - Restore, This app asks for a file. What is wrong with it shows under This app in the error
    color: "This file can't be read", "This file isn't a settings backup", "Update this app to use
    this file" for a later format, or "This app isn't in this file".
  - Import ("If needed, rebuild later in Settings") applies the live settings at once and puts the
    rest in place of the changes waiting. "Settings restored" has Undo, which brings back both;
    a setting changed since keeps its newer value.
  - Rebuild ("App will automatically be rebuilt if needed") does the same, then opens Shrimpl's
    rebuild page (T5.13) when any setting needs it. Otherwise it is an Import.
  - Multiple apps and Shrimpl open Shrimpl's backup page (docs/SHRIMPL_SPEC.md R11.12). Without the
    Shrimpl that built the app, both and Rebuild are greyed out and say "Shrimpl isn't
    installed".
  - A restore made in Shrimpl comes with the live settings (T5.9), numbered: the app takes its
    waiting changes once, and tells Shrimpl at once which it took.

## T6 WebView, routing and media

- T6.1 One function, `applyWebSettings(webView, mode)`, configures every WebView (main, popups, user
  agent switches): JavaScript, DOM storage, media without a gesture, multiple windows, no file or
  content access, zoom and text zoom (T5.7), and the user agent (`userAgentString` is assigned nowhere
  else). In desktop mode without an override it also sets user agent metadata to a non-mobile Linux
  platform when `USER_AGENT_METADATA` is supported, and uses a wide viewport on small screens; mobile
  mode restores the original metadata. The mode is resolved once in `onCreate` and changes only by
  T6.10 and T6.11, never on resize.
- T6.2 Cookies, including third-party ones, are accepted; they are flushed to disk in onStop and on
  SLEEP (T8.3), on a background thread (`flush()` blocks on file I/O).
- T6.3 Downloads (http and https) go to `DownloadManager` with the page's cookies and user
  agent, into Downloads, with a completion notification; a message (T3.5) says "Downloading <name>" if the app is on
  screen, or "<name> couldn't be saved" when it won't take the address. Files the page made itself (`blob:`, `data:`)
  follow T6.15; for other schemes a message says "This file can't be downloaded". "Save image" takes the same
  routes.
- T6.4 File chooser.
  - The page's chooser intent (multiple when asked); results from clip data and data; the callback is
    called exactly once.
  - An input that takes images (or names no type) also offers the camera for a photo, one that takes
    video for a video (`CaptureChoice` in `:core`), beside the files. With the `capture` attribute
    the camera opens on its own.
  - The camera app writes a full-size file into the cache (`camera/`, shared through the template's
    FileProvider, `<package>.files`, which the patcher renames with the package); files a day old
    are cleared when a chooser opens.
  - A web app that declares the camera permission (camera allowed, R7.3) must hold it to start a
    camera app: a `capture` input asks through T6.5's flow first and falls back to the file picker
    if refused, and a plain input leaves the camera out until it is granted. One that doesn't
    declare it starts the camera freely.
- T6.5 Media and location permissions.
  - Media: only for internal origins and only the resources the profile allows (microphone, camera,
    protected media); Android's runtime permission is requested when missing, and only granted
    resources are passed on.
  - Location (with `profile.allowLocation`): internal origins only; Android's location permission
    (precise or approximate) is asked for, and the page is answered with the result.
  - A missing permission is handled in three steps (`PermissionPlan` in `:core`):
    1. the first time, Android asks directly;
    2. after one "Don't allow", a dialog explains first ("Use your camera and microphone?", the
       page's host and the app's name; Not now or Continue). Continue brings Android's prompt back;
       Not now, Back or tapping outside turns the page down;
    3. once Android no longer asks (a second "Don't allow"), the page is turned down and a message (T3.5)
       says so ("Camera and microphone are off") with Settings, which opens the app's info
       page. It shows once per window for each permission.
  - The app remembers which permissions it asked for, since Android can't tell "never asked" from
    "Don't allow" twice; a permission seen granted is forgotten, so a later revoke asks again.
- T6.6 Routing through T2a. Main frame: INTERNAL, OAUTH and PASSTHROUGH load in place; EXTERNAL
  opens the browser (`ACTION_VIEW`, `CATEGORY_BROWSABLE`); SPECIAL_SCHEME intents are sanitized
  (no component or selector, no URI permission grant flags, `CATEGORY_BROWSABLE`) with a
  `browser_fallback_url` fallback; BLOCKED does nothing. Popups
  (`onCreateWindow`) get a child WebView configured like the main one; on its first real navigation
  it is handed off (EXTERNAL, SPECIAL_SCHEME), shown in a dialog at 90 % of the window (INTERNAL,
  OAUTH, or a dialog popup), or destroyed. A WebView is never destroyed inside its own callback; the
  teardown is posted.
- T6.7 Renderer crash: the main WebView is removed and destroyed and the activity recreated; a popup
  is dismissed.
- T6.8 History is saved and restored (`saveState` / `restoreState`); the start URL loads only when
  nothing was restored.
- T6.9 Every WebView is removed from its parent and destroyed in onDestroy.
- T6.10 Store-redirect fallback (`profile.uaStoreRedirectFallback`, no override): in mobile mode,
  without a user choice or a learned preference, a Play Store redirect in the first 10 s after start
  is blocked, desktop mode is learned, and the start URL reloads. At most once per install.
- T6.11 Desktop/mobile toggle (`profile.uaUserToggle`, no override): the Site layout menu of App
  options (T5.8), which saves the choice and reloads the start URL: Desktop is the Desktop user agent,
  Mobile the Mobile one.
- T6.12 One startup log line: `UA mode=<mode> reason=<reason> metadata=<applied|unsupported|default>`
  (tag `profile.appId`).
- T6.13 Full-screen video: the page's custom view covers the window with the system bars hidden (swipe
  shows them briefly); in a desktop or split-screen window the activity also asks for full screen
  (`requestFullscreenMode`). Esc and Back leave it.
- T6.14 Printing: Ctrl+P prints the page (`PrintManager` with the WebView's print adapter), which can
  also save a PDF.
- T6.15 Page-made downloads (`blob:` and `data:`, such as an editor's Export or Save to disk).
  - A document-start script on the internal origins (nested `WEB_MESSAGE_LISTENER` and
    `DOCUMENT_START_SCRIPT` checks, as T7.1) remembers the `download` name of each link the page
    clicks and takes hold of a `blob:` file at once, since sites often revoke the link right after the
    click.
  - When WebView reports the download, the template asks the page for the file, which arrives in
    512 KiB base64 chunks over a `WebMessageListener` (`AndroidDownload`, internal origins only) and
    is written in order, off the main thread, to a pending MediaStore entry in Downloads (no storage
    permission). A transfer over 1 GiB is dropped.
  - The name is made safe: no path, no reserved characters, at most 120 characters, an extension from
    the type when it has none, "download" when the page gave none. MediaStore numbers a duplicate.
  - While the app is on screen, a message (T3.5) says "<name> saved to Downloads", with Open, or
    "<name> couldn't be saved"; before that "Downloading <name>", once that takes half a second. When it
    isn't, a low-importance "Downloads" notification titled with the name says "Saved to Downloads" and
    opens the file, or "Couldn't be saved" and opens the app; each file has its own. Without notification
    permission the message waits until the app is on screen (T3.5).
  - A failure removes the partial file. A page that is reloaded, left or closed before all of its file has arrived
    is one, and leaves the files of the app's other windows alone.
  - A page outside the internal origins, or a WebView without the features, gets "This file can't be
    downloaded".
  - The protocol and naming are `PageDownloads` in `:core`.
- T6.16 Web Share API (WebView has none).
  - A document-start script on the internal origins (nested checks, as T7.1) adds `navigator.share`
    and `navigator.canShare`, replacing any the WebView has.
  - A share of a title, text or link posts to a `WebMessageListener` (`AndroidShare`, internal origins
    only), which opens Android's share sheet: the text with the link on its own line after it (not
    repeated when the text has it), or the title when there is neither; the title as subject.
  - The promise resolves once the sheet opens (Android doesn't report whether the user shared) and
    rejects with AbortError when no app can share.
  - Files aren't shared: `canShare` returns false and `share` rejects with NotAllowedError, so sites
    offer a download instead (T6.15).
  - Parsing is `PageShare` in `:core`.
- T6.17 Single-file File System Access (WebView's own pickers throw a SecurityError without a user
  gesture and open no dialog; folders are T6.18).
  - A document-start script on the internal origins (nested checks, as T7.1) adds
    `showOpenFilePicker` and `showSaveFilePicker`, replacing the WebView's.
  - Open shows Android's Open dialog for any file (sites' own types are often unknown to Android),
    several with `multiple`. Save shows its Save dialog with the suggested name made safe (as T6.15)
    and the first plain MIME type from `types`, else a generic type so Android adds no extension.
  - One picker at a time; backing out rejects with AbortError.
  - Each picked file gets a handle key for this session (`FileAccessBridge`, main thread). The site
    reads it with `getFile`, sent in 512 KiB parts with its name, type and modification time; at most
    two parts wait to go to the page at once, so a large file isn't held in memory whole.
  - Saving back is silent: `createWritable` gives a WritableStream with `write`, `seek` and `truncate`
    (strings, buffers, Blobs and write commands; `keepExistingData` starts from the file). On close it
    sends the whole content in parts to a temporary file, then replaces the picked file (`wt`, else
    `w`), so a failed save leaves it as it was. A save larger than 1 GiB fails with
    QuotaExceededError, since its copy sits in the app's cache until then.
  - Permission queries answer "granted".
  - Handles don't survive a restart of the app: a handle the site kept elsewhere fails with
    NotFoundError, and the site asks again.
  - Parsing is `FileAccess` in `:core`.
- T6.18 Folders.
  - `showDirectoryPicker` shows Android's folder picker (read and write). Android doesn't offer the
    top of internal storage, of Downloads, or `Android/data`, and some cloud providers offer no
    folders.
  - The folder's handle and every entry found in it get keys for the session, one per document, so
    `isSameEntry` holds.
  - Folder handles list entries (`entries`, `keys`, `values`, `for await`); get or create a file or
    folder (`getFileHandle`, `getDirectoryHandle`; a TypeMismatchError when the name is the other
    kind, NotFoundError without `create`); remove one (`removeEntry`; a folder with entries only with
    `recursive`, else InvalidModificationError); and `resolve` a descendant's path (handles keep their
    path from the picked folder).
  - `move` renames an entry or moves it to another folder of the same picked folder, never over an
    existing name; a picked file or folder can't move.
  - Names follow the standard: empty, `.`, `..` and names with a separator are a TypeError.
  - Files are created with a generic type so Android keeps the name as given; reads and writes are
    T6.17's.
  - All of it goes through `DocumentsContract` on the IO thread, one call per listing, so a folder of
    thousands of entries is slow to walk. Changes other apps make aren't reported.
- T6.19 Ad blocking (`profile.adBlocking`: Off, Standard with EasyList, Strict with EasyList and
  EasyPrivacy, both with the Adblock Warning Removal List; the Ad blocking choice of App options, T5.8, overrides it until Shrimpl answers).
  - Every request of the main window, popups and service workers goes through
    `shouldInterceptRequest`; a blocked one gets an empty 403 with status text `Blocked`. The page's
    own document is never blocked, nor anything on a sign-in domain (T2a).
  - The filter is pure Kotlin (`core/.../adblock/FilterEngine.kt`, R0): Adblock Plus network rules
    (`||`, `|`, `*`, `^`, `/regex/`, `@@`), with `$third-party` (a request off the app's internal
    domains), `$domain=` (the main page's host), `$match-case`, `$important` and negated types.
    Rules that need a request type WebView doesn't report, `$document` and unknown options are left
    out, so a list only ever blocks less. `$popup` rules and element hiding are T6.20's.
  - The app keeps its own copy of each list in `no_backup/adblock/`, copied from Shrimpl when its
    live-settings answer (T5.9) names a newer version (docs/SHRIMPL_SPEC.md R15.3), no more than a
    day ahead of the device's clock and no larger than 20 MB (an own copy from further ahead counts as
    none). The filter is
    built off the main thread; until it exists nothing is blocked. Without Shrimpl the copy stays.
  - Changing the level in App options reloads the page, so it loads as the new level allows.
- T6.20 Ad popups and element hiding, with T6.19's lists and level.
  - A window the page opens (T6.6) whose address a `$popup` rule names never shows and never
    reaches the browser; a popup that turns into one later (a redirect, a popunder) closes then.
    Only `$popup` rules decide, as in Adblock Plus; sign-in windows (T2a) always open.
  - Element hiding (`core/.../adblock/CosmeticFilter.kt`): the `##` rules, generic ones and those of
    the app's own domains, their subdomains and parents, with `#@#` exceptions and the
    `$generichide` and `$elemhide` page exceptions. A document-start script on the main window, for
    the app's internal domains, picks the rules for the page's host and adds a stylesheet hiding
    them; installed when the filter is built, it also runs once on the page already showing.
    Selectors go in groups of 200 inside `:is()`, whose forgiving list drops a selector WebView can't
    parse without its group.
  - Style rules (`#$#selector { declarations }`, AdGuard's syntax), generic and per site as `##`
    rules are, go into the same stylesheet, each its own CSS rule. Only plain declarations are kept:
    none that loads, imports or escapes (`url(`, `@`, `image-set(`, `attr(`, a backslash, a comment).
  - Left out: procedural rules (`#?#`, `:has-text()` and the like), scriptlets (`#%#`, `+js()`, and
    Adblock Plus's `#$#` snippets, which have no braces), entity rules (`example.*##`) and site rules
    that also exclude subdomains, so a list only ever hides less.
  - What the user hid (T5.10) is a stylesheet of its own, at every level, Off included: a
    document-start script on the main window for the internal domains, installed while anything is
    hidden, and run on the page showing whenever the list changes, so Undo and Show again apply
    without a reload. Its selectors go in groups of 200 inside `:is()` as the lists' do; no list's
    exception (`#@#`, `$generichide`, `$elemhide`) applies to it.
- T6.21 Dark mode (`profile.darkMode`: Light, the default, or Dark; the Dark mode switch of App
  options, T5.8, overrides it until Shrimpl answers), for the site alone and apart from the device's
  theme, which the app's own screens follow (T3.1).
  - One switch, on for Dark (`DarkMode.of`). System, which older builds stored to follow the device,
    counts as off.
  - The page's `prefers-color-scheme` says dark when it is on and light when it is off, whatever the
    device's theme. WebView takes it from its context's theme, so the WebView has a context of its
    own (`DarkTheme.siteContext`) whose `isLightTheme` Dark mode sets. A site with a dark design of
    its own shows it.
  - A site that stays light is darkened by Dark Reader 4.9.135 (MIT, `assets/darkreader/`, with its
    license), which rewrites the page's colors instead of inverting it. A document-start script on
    the main window's top frame, for the internal origins, holds the library inside a function, so
    the page has no `DarkReader` global. While the page loads, a dark cover keeps it from flashing
    white; once the document is parsed the script reads the site's own background, with the cover
    set aside: a dark one, or a transparent one on a dark `color-scheme`, is the site's dark design
    and is left as it is; anything else gets Dark Reader. Frames and popups (T6.6) keep their own
    colors.
  - Dark Reader reads the site's style sheets; those on other domains it asks the app for through a
    `WebMessageListener` (`AndroidDarkFetch`) on the internal origins, which fetches them off the main
    thread without cookies, answering only with style sheets and images of at most 4 MB, and only from
    hosts whose addresses are all public (no loopback, private, link-local or carrier-grade NAT
    address; redirects are checked the same way), so a page can't read the device's or a local
    network's servers through it.
  - Changing it in App options reloads the page. A change of the device's theme leaves the page as
    it is.
- T6.22 Hide app banners (`profile.hideAppBanners`, off by default; the switch of App options, T5.8,
  overrides it until Shrimpl answers): AdGuard's Mobile App Banners filter, which hides the banners and
  overlays that ask to use a site's app, and with its style rules undoes the scroll lock they leave.
  - Apart from the ad blocking level: it works with Ad blocking Off. The app's lists are those of its
    level and, with this on, this one (`FilterList.forSettings`), copied and built as T6.19 says; its
    network, `$popup` and hiding rules apply as T6.19 and T6.20 say.
  - Script rules (`#%#`) and extended selectors (`#?#`) are left out (T6.20), so an overlay that only
    those reach, such as one inside a shadow root, still shows.
  - Changing it in App options reloads the page.

- T6.23 Loading bar: a 4 dp Material 3 determinate bar along the top of the page (`LoadingBar`), with
  rounded ends, a 4 dp gap before its track and no stop mark, inset 4 dp from the sides and 2 dp from
  the top, drawn over the page so it never moves, while the main window loads a page (a popup's loads
  don't count).
  - It shows as soon as WebView reports progress under 100 %, starting with a sliver filled, fills as
    the progress grows (never moving back within a load), and at 100 %, when the page has loaded or
    the load stopped, fills and fades out.
  - Its color is the header color (T3) where that has 3:1 contrast (WCAG 1.4.11) with the page's top
    color, the page's own once known (T3's dynamic colors), else white, or #121212 with Dark mode on
    (T6.21); elsewhere white or black, whichever contrasts more with the page's top, which is always
    at least 4.5:1. The track behind it is the same color at 40 %.
  - Accessibility services hear "Loading" once when it shows (a polite live region).
  - Esc stops a load in progress, as in a desktop browser (T5.3); when nothing is loading, Esc goes to
    the page.

- T6.24 A site on the local network, such as a NAS. Android 17 keeps an app from other devices there
  until the user allows it (ACCESS_LOCAL_NETWORK, in Android's Nearby devices group), the pages in
  its WebView too. No other site's app ever asks.
  - When the page in the main window fails for want of the permission, the app gets it in T6.5's three
    steps, with "Use your local network?" as the question that explains, then loads the page again. On
    a fresh launch it asks after T7.5's question is answered, since Android turns down a second one meanwhile.
  - Turned down, the page's error stays, and a message says "Local network access is off", with
    Settings, once per window. Allowed in Android's settings, the page loads again as soon as the
    window is back.
  - The app loads it again by itself once per window. If it fails for the same reason after that, its error stays.
  - Only the main window's own page asks. What a page on the internet requests from the local network,
    and a popup there, fail without a question until the permission is given.

- T6.25 A site whose certificate WebView can't confirm, as routers and NAS devices often have.
  - Only a private host asks (`PublicAddress.isPrivateHost`): an address that isn't public, a name without a dot, or
    one under a domain that is reserved for private networks or commonly used there, such as `.local`, `.home.arpa` and
    `.lan`. Any other name stays blocked, also one that leads to a private address, since whoever runs the network decides where names lead.
  - The question is "Continue to 192.168.0.1?", with the whole host in it however long, Cancel and Continue. It
    says "Android can't confirm which device answers at this address. That's usual for routers and servers at home.
    Continue only on a network you trust." and "You won't be asked again unless the site's certificate changes."
  - Continue is remembered for this certificate at this host and port (its SHA-256, in `SessionPrefs`), also after a new
    build. With another certificate there it asks again and says so: "This site's certificate has changed since you
    last continued. That's usual after an update or reset of the device. Otherwise another device may have taken its
    place." The app has no way to take a yes back: it holds until the certificate changes or the app's storage is cleared.
  - When the page under the question opens another one, the question goes without a message.
  - After Cancel, Back or selecting outside, the page that was there stays, or an empty one, and an Info message (T3.5)
    says "192.168.0.1 wasn't opened", with Try again. Without a page, reloading (T5.3, T5.12) tries again too.
  - A site that stays blocked has an Error message: "This site's certificate isn't valid", with Dismiss and Try again.
    Either message goes as another page shows, also from App options or while the window is hidden.
  - Only the main window's own page asks or says so. What a page loads from elsewhere, and a popup, get in only with a
    certificate the user continued with before. Downloads Android makes (T6.3) from such a site fail, as Android's
    download manager checks certificates itself. The site's service workers get nothing from it either: WebView turns
    down requests that come from no page without asking the app.

## T7 Notifications (with `profile.allowNotifications`)

- T7.1 Needs `WEB_MESSAGE_LISTENER` and `DOCUMENT_START_SCRIPT` (nested checks); without them it is
  skipped and logged once. Installed before the first load.
- T7.2 A `WebMessageListener` (`AndroidNotify`) limited to the internal domains' origin rules, which
  re-checks the origin, parses `{title, body, tag}` (title up to 200 characters, body up to 1000) and
  posts a notification.
- T7.3 An idempotent document-start polyfill: `window.Notification` (permission "granted"),
  `ServiceWorkerRegistration.showNotification`, and `navigator.permissions.query` for notifications.
- T7.4 Channel named `profile.name`, high importance; small icon `ic_stat_notify`, accent
  `profile.iconBackground`, big text, auto-cancel, tapping brings the app to the front. Notification
  ID from the tag, else a counter. Dropped silently without POST_NOTIFICATIONS.
- T7.5 POST_NOTIFICATIONS is requested on a fresh launch when not granted.
- T7.6 No `addJavascriptInterface` or `@JavascriptInterface` anywhere.
  *Outside code:* a rule that no JavaScript interface exists.

## T8 Power and visibility

- T8.1 `WorkspaceMonitor` feeds T2e from interactive state, display states and power save mode, via
  a `DisplayListener` and a non-exported receiver (screen on/off, power save changes), registered in
  onCreate and unregistered in onDestroy. The workspace is awake while the device is interactive and
  any display is on, so closing a laptop's lid with an external monitor on doesn't sleep it.
- T8.2 `DesktopWebView` reports the window's own visibility, so a hidden window's page knows it is
  hidden, and GONE while the workspace sleeps.
- T8.3 SLEEP: flush cookies, pause the WebView and its timers. WAKE: resume both and dispatch
  `online` and `focus` events to the page. With Stay connected and `profile.pauseWhenScreenOff` off
  (Pause when the screen is off, a live setting, T5.9), the displays and interactive state don't
  count, so the page runs with every display off; battery saver still sleeps it when
  `profile.pauseOnPowerSave`. No WakeLocks.
- T8.4 Lifecycle methods never call `pauseTimers()` / `resumeTimers()` (process-wide). Without
  `profile.stayConnected`, onStop pauses the WebView; onStart resumes only what onStop paused. When a
  hidden window shows again, onStart dispatches the WAKE events (T8.3) to its page, since Android may
  have frozen the app while it was hidden.
- T8.5 Stay connected (`profile.stayConnected`, set on Shrimpl's edit page, needs a rebuild):
  `ConnectionService`, a non-exported foreground service, runs while any window of the app is open,
  so Android doesn't freeze the hidden app and its pages keep their connections, calls and audio.
  - Each window starts it in onStart, while it shows, since Android allows a foreground service to
    start only then, and again after the user allows the microphone or camera, so the new type
    applies. It stops when the last window is destroyed; a window recreated for a configuration
    change keeps it.
  - Type special use, with the microphone and camera types while the app holds both their foreground
    permission and the runtime one (docs/SHRIMPL_SPEC.md R7.3). A start Android refuses is logged and
    the app runs as without Stay connected.
  - Its notification, on a channel of minimum importance named "Stay connected": the app's icon in
    `profile.iconBackground`, no title (Android's header names the app), "Staying connected in the
    background. Select to hide.", ongoing and silent, with no buttons. Selecting it opens Android's
    settings for that channel, since only the user can hide it for good. With the channel or
    notifications off, Android hides it and the service still runs.
  - A window that shows again doesn't post it again unless its types changed, so a notification
    the user swiped away stays away until the app closes or a call adds the microphone or camera.

## Known limitations

- Google and some other identity providers block sign-in inside embedded WebViews
  (`disallowed_useragent`); the template doesn't try to evade this.
- Web features WebView lacks (Push API, WebUSB and Web Bluetooth, some passkey
  flows) don't work, and a desktop user agent can expose site features that need them.
- Without Stay connected, Android freezes a hidden app within seconds: real-time connections drop and
  notifications arrive once the app is shown again. While the workspace sleeps, timers are paused
  with the same result. No delivery while the app isn't running.
- With Stay connected and the screen off, Doze still limits network access once the device has been
  idle for a while, so messages can arrive late.
- The notification polyfill always reports "granted"; if Android's permission is denied, notifications
  are dropped silently.
- A user agent toggle applies to the current window; other windows change on relaunch.
- Ctrl+P is the template's Print shortcut, so a site's own Ctrl+P (some editors use it for quick
  open) doesn't reach the page.
- Page-made downloads (T6.15) work only on the internal origins, and only from the main frame or a
  same-origin frame.
