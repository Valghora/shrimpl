# Web app template: specification

The behavior every web app has, implemented once in `:webapp-runtime` (package `com.valghora.shrimpl.runtime`), which
holds the window and all it does, `:template` (package `com.valghora.shrimpl.webapp`), the app around it, and `:core`'s
`DesktopSessionController`. Shrimpl never changes this code per site; a web app differs
only in its profile (`assets/shrimpl/profile.json`, fields from `core/.../profile/Profile.kt`), its
patched manifest and its icon files (docs/SHRIMPL_SPEC.md R7, R8).

Requirement IDs are T1 to T8; code comments in both cite them. T3 to T6 are how every web app
meets Google's adaptive and desktop app quality guidelines (multi-window, the header, keyboard,
mouse and zoom, context menus, drag and drop, full screen, printing); departures are in
docs/DEVIATIONS.md. MUST and SHOULD are used as in
docs/SHRIMPL_SPEC.md. Profile fields are written `profile.field`.

## T1 Build

- T1.1 Kotlin with AndroidX Views. Runtime dependencies are exactly `:webapp-runtime`, `:core`, androidx.core:core-ktx,
  androidx.appcompat, com.google.android.material, androidx.activity:activity-ktx, androidx.webkit
  and androidx.swiperefreshlayout (pure Java, for T5.12); tests use junit 4. No Compose (every web app is a copy of the template, and Compose
  would add megabytes to each), and no native code at all (docs/SHRIMPL_SPEC.md R0).
  *Outside code:* `template/build.gradle.kts` and `webapp-runtime/build.gradle.kts` (dependencies).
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
- T1.4 `:webapp-runtime` can show several sites in one process, each in windows of its own. A web app is an app with one.
  Nothing a site does or is told reaches another.
  - `SiteActivity` is a window. Each asks its app for a `SiteSession`, which all windows of a site share: its settings, its
    ad blocker, and the names of its files, notification channels and notifications. What only the app can decide, it
    asks the site's `SiteHost`, which also gives each window its link to the site's settings (`SettingsLink`, T5.9).
  - A window whose site the app no longer has closes at once, without a word. `SiteData.remove` takes away everything a site
    left in the app; WebView lets go of its profile only once the process that used it has ended.
  - An app whose sites can change without a new build answers T5.9 with the whole site: a window that can't take a change as
    it is, such as another name, address or permission, opens again with it.
  - A site in an app with several has a WebView profile of its own (`ProfileStorage`), which keeps its cookies, storage,
    databases, service workers and HTTP cache apart. Every WebView of the site, popups too, takes it before anything
    else is done with it. A WebView without `MULTI_PROFILE` can't keep sites apart, so the app opens none: it never falls
    back to shared storage. In a web app the one site has the app's own storage, as in every earlier version.
  - The app answers for each site whether it may use one of its permissions, as Android's answer counts for the whole app.
    One the site may not use is never asked for, nor called off: the page is turned down.
  - Before Android is asked, or where the app has the permission already, such an app asks for the site: "Use your camera?"
    ("example.com wants it for this page.") and, when its window opens, "Allow notifications?", with Don't allow and Allow. Allow is
    remembered for the site; Don't allow turns the setting off. Back or a tap outside turns down this request alone.
  - A site that may not reach the local network gets the empty 403 of a blocked request (T6.19) for a private host
    (`PublicAddress.isPrivateHost`) other than its start page's: for what its pages and service workers request, and for a
    page there, also one that a form opens. The window stays at the page it had, or goes back to it, with the error
    "Web apps can't open pages on your local network" and Open in browser. Where WebView can't go back, as from a form sent
    without a tap, the start page opens. Downloads from there fail as unsupported ones do (T6.3).
    This is a barrier against ordinary requests, no guarantee. What still gets there: a redirect, since WebView shows the
    app only the first address; a public name that leads to a private address; WebSockets and WebRTC, which don't pass
    through the app.
  - Sites with the same block lists read them once and share what they say, the largest thing a site keeps in memory.
  - Nothing in the library works on the whole process or on WebView's shared storage; the timers of all pages, which
    WebView has only for the process, are the app's (T8.3).
  *Outside code:* checked by `scripts/check_rules.sh` as well.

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
- d. The context menu for a press (`contextMenu`): the arrangement (T5.13) of the kind of press, an image's for one that is a link too, without
  what can't be used now: link items where there is no link, Save image where there is no image, and Back and Forward without a page to go to.
  Submenus with nothing left in them go too, and so do separators with nothing above or below them, or right under another.
- e. Wake state: awake = interactive and any display on and not (`profile.pauseOnPowerSave` and power
  save). Starts awake; emits SLEEP or WAKE only on change.
- f. User agent: `resolveUa` (user choice > learned desktop > `profile.userAgentMode`; AUTO is
  desktop on large screens or PCs, else mobile; reason "override" when `profile.userAgentOverride` is
  set), `buildUserAgent` (the override; else Chrome's reduced user agent with the WebView's major version:
  desktop = Chrome on Windows, mobile = Chrome on Android, with "Mobile" if the WebView's own has it) and `isStoreRedirect` (market:, Play
  Store intent: and https URLs).
- g. `validateShortcuts()`: key names `KEYCODE_[A-Z0-9_]+`, non-blank labels, and no site shortcut
  or New Window shortcut that collides with a built-in from c.
- h. Colors are `HexColor`'s, which Shrimpl's profile form shares: `isDark` (WCAG contrast against
  white >= against black) and `rgb` (`#RRGGBB` only).

Unit tests cover every branch with a fixed fixture config, including look-alike hosts
(`notexample.com`, `example.com.evil.example`), user-info tricks and repeated key events.

## T3 Window, insets and header

- T3.1 The UI is built in code: a root `FrameLayout` holding one `DesktopWebView` (MATCH_PARENT). No
  action bar, toolbar or XML layout. The theme is `SiteTheme` (Material3 DayNight NoActionBar)
  with the user's dynamic colors (`DynamicColors`), so the template's menus, dialogs, messages and
  App options panel follow the user's Material theme, as Shrimpl does. The app's own theme always
  follows the device's light or dark theme, also when that changes while the app is open; Dark mode (T6.21)
  changes only the site.
- T3.2 Edge to edge: system bar styles follow the header colors (dark or light icons as each color
  needs); the root pads for system bars, caption bar, display cutout and IME insets, and consumes them.
  - An app can put content of its own in a desktop window's caption bar, between Android's parts of it
    (`WindowInsets.getBoundingRects`), over the header color. A web app has none there.
- T3.3 Header colors, from `profile.headerMode`, a live setting (T5.9): a change recolors the header at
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
  (label `profile.name`, primary and background color) use the header color, and so does the WebView's background
  until the first page shows, so the window doesn't flash white. From then on it is white, as in a browser: a page
  without a background of its own, such as WebView's error page or a text file, has black text whatever the
  theme, the header color and Dark mode (T6.21) are. A page that asks for a dark `color-scheme` gets WebView's dark
  one. Night-mode changes re-apply all of this without recreating the activity.
- T3.4 Every user-visible string is a resource and every resource is used (zero UnusedResources).
  Labels that name the app (task description, notification channel, the site's shortcut group) use
  `profile.name`.
  The library's have the prefix `site_` (`Site` for styles), so that none takes the place of one of its app's.
  *Outside code:* the resources of both; lint's UnusedResources and ResourceName at 0.
- T3.5 Messages: a short text about what just happened shows as a card like Shrimpl's (docs/SHRIMPL_SPEC.md
  R1.7), with its shape, icons and colors, one at a time (`MessageHost`).
  - Over the page it is at the bottom of the window, 16 dp in from the edges and at most 600 dp wide, centred.
    While App options (T5.8) is open it waits: it shows once they close, the last if there are more.
  - Its colors are those of the device's light or dark theme (the design standard, color.md, "Status"), also when that
    changes while it shows.
  - How long it shows follows R1.7 there: 4 seconds, or 10 with a button such as Undo, and later
    where the user asked Android for more time to read or act. An error stays until its Dismiss, or its other button, is
    selected or until what failed is tried again.
  - One for a hidden window waits until the window is back, the last if there are more.
  - Any of them goes when swiped left or right (`SwipeAway`): let go of 56 dp from its place or thrown, it
    leaves, else it goes back. A swipe is the same as its Dismiss, and doesn't select another button.
    Screen readers can dismiss it too.
  - It fades as it comes and goes, rather than jumping (`Unfolding`), at once with the system's Remove animations.
  - When its button goes with the keyboard focus on it, the focus goes back to the page, which stays where it was
    scrolled to, not to the first link or control. The same goes as the "Hide this?" bar (T5.10) or full-screen video (T6.13) goes.
  - Only its icon has the color of what it is about. The card is the theme's highest surface container, and its buttons
    have the theme's primary color. They are where Shrimpl's are (docs/SHRIMPL_SPEC.md R3.3): one beside a text
    that takes at most two lines there, else in a row under it, its label ending 28 dp from the
    card's end either way. One that stays and has a button that acts has Dismiss before it, both under the text.
  - Screen readers hear it as it appears (a polite live region), an error with "Error" before it, as only
    its icon and color say so on screen.
  - The hint (T5.8) is the same card in the same place,
    Info with Dismiss, and holds for longer: another message takes its place for its own time, and then
    it comes back (`MessageHost.stand`), without screen readers hearing it again.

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
  not see every app with a launcher icon can still ask Android for web apps alone, as Google Play's build
  does (docs/SHRIMPL_SPEC.md R12.8). The standard build finds them by their launcher icon (R2.2, R11.6), since
  older ones don't have the label.
  *Outside code:* `template/src/main/AndroidManifest.xml`.

## T5 Input

- T5.1 The WebView is focusable (also in touch mode) and takes focus at start.
- T5.2 Drag and drop: on drop, `requestDragAndDropPermissions(event)`; the WebView still handles it.
- T5.3 Keys: `dispatchKeyEvent` resolves key-down events through T2c and consumes only built-ins;
  every other key, site shortcuts included, reaches the page unchanged. Esc first leaves full-screen
  video (T6.13), then stops a page that is loading (T6.23).
- T5.4 The Keyboard Shortcuts Helper lists two groups: the site's shortcuts (titled `profile.name`)
  and Window (Reload, Stop loading (Esc), Zoom in, Zoom out, Reset zoom, Print, App options, Context
  menu (Shift+F10) and New window when enabled).
- T5.5 Context menu, always on: no setting turns it off, and a stored profile's old
  `nativeContextMenu` is dropped. What it has is up to what is pressed, a link, an image or neither, and to the user (T5.13); "Settings"
  (App options) is always there. Image links copy the anchor's
  href (`requestFocusNodeHref`), not the image URL. Its actions:
  - Copy link, Open in browser and Save image, for what is pressed. Hide element (T5.10).
  - Back, Forward and Reload. Copy page link and Share page, with the address of the page showing. Print.
  - Navigation: Back, Forward and Reload as three buttons in one row, off where they can't be used. The menu closes after each.
  - Zoom: zoom out, the percentage, which goes back to 100 %, and zoom in, in one row, off at the ends (T5.7). The menu stays open.
  - Every right-click and long-press opens a menu that has Settings. Anything but a link or an image counts as
    empty: empty space, buttons, video, frames, email links, text
    with nothing selected. Only another menu takes its place:
    - Android's text menu, on selected text (a long-press selects the word under it, a button's
      label too) and in fields, has Settings as its last item (`DesktopWebView`), whatever the user arranged.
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
    items whose highlight is a pill of the theme's secondary container 6 dp from the menu's sides, and a Material Symbols icon each in the theme's primary color, unless the user turned icons off. The buttons of Navigation
    and Zoom always have theirs. Long-press, right-click
    and the keyboard open the same popup, at the finger or pointer, kept inside the window, and closed when that changes size or theme;
    `DesktopWebView` hands the system's context menu call to it, and a call that opens nothing goes on as
    WebView's own.
  - A submenu opens by the input in use at that moment. A finger that selects it gets its items in the place of the menu's, under a back
    arrow with its name. A mouse or touchpad opens it beside the menu by resting on it, on the side with room, and moving to
    another item closes it. There the menu grows by the submenu: one shape with one shadow, its first item beside its own, and rounded where the two meet; without room on either side it opens as with a finger. On a keyboard Right or Enter opens it and moves the focus into it, and Left or Esc closes it alone, with the
    focus back on its item. Left moves between the buttons of a widget first.
  - Opening and closing one moves for 0.2 s: beside the menu the shape grows out of it and shrinks back into it, or changes to the next submenu's, and the
    items slide with its edge; in the menu's place the submenu comes from the end and the menu goes to the start, and back the other way, as the shape takes
    the new size. What closes takes no presses or focus meanwhile. With the system's animations off it happens at once.
  - The menu key and Shift+F10 open it for the link or image in focus, or the menu for empty. Arrow keys move, Enter selects, Esc or Back closes; accessibility services hear a pane
    titled "Context menu".
- T5.6 Back goes back in the page history while it can (`OnBackPressedCallback` kept in sync in
  `doUpdateVisitedHistory`); full-screen video takes Back first.
- T5.7 Zoom: the Zoom tile of App options (T5.8), Ctrl+= and Ctrl+-, and Ctrl + scroll wheel or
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
- T5.8 App options: the few settings worth changing beside the page, which users see as "Quick Settings", but as
  "Settings" in the context menus (App options is their name in the code and these documents). Everything else about the app is set on its edit page
  in Shrimpl (docs/SHRIMPL_SPEC.md R3.3), which All settings opens. They are opened by Ctrl+, (once per press, T2c), by
  "Quick Settings" in the app icon's launcher shortcuts, and by "Settings", in the context menu (T5.5), whatever is pressed.
  - The window's size picks the form, never the device type (`OptionsLayout`; the sizes and their reasons are in
    docs/WINDOW_SIZES.md): a bottom sheet in a window narrower than 600 dp or shorter than 480 dp, a popup in the middle where Shrimpl
    has two panes (from 840 dp in a window that fills the screen, from 1200 dp in one that shares it), 720 dp wide and at least 56 dp from the window's edges and bars, and
    in between a dialog in the middle, 560 dp wide or as wide as the window has room for. Each is as tall as its
    tiles, which scroll only where the window itself is too short for them. Resizing changes the form in place and
    keeps what was scrolled to.
  - The sheet can be dragged taller, by its handle or its contents, until 24 dp below the status bar or a desktop window's
    title bar, or right below it in a window shorter than 480 dp. It rests only there and at the height it opened with,
    and dragging it down from there closes it. Selecting the handle, or Enter on it, switches between the two.
  - Hidden (T5.11) and Menu (T5.13) take its place, in the same form. As a sheet each opens as tall as its contents, at least as tall as
    App options and at most up to the height a sheet can be dragged to, and doesn't get shorter while it is open; what is longer
    scrolls. Over App options dragged taller they are as tall as that. As a popup each opens the same way, at most 800 dp tall.
    As a dialog each is exactly as large as App options in the same window.
  - The title "Quick Settings" is over the tiles, with **All settings**, a text button, at its end. It closes App options and
    opens the app's edit page in Shrimpl (docs/SHRIMPL_SPEC.md R11.11), after any change made here is saved there. When
    Shrimpl gives no page, as an older one doesn't, or one that doesn't know the app, a message (T3.5) says "Shrimpl can't
    open this app". Without the Shrimpl that built the app the button is greyed out and "Shrimpl isn't installed" is under
    the title.
  - Hidden and Menu have a back arrow before their title, and Back does the same: App options are there again, as tall as they were.
  - The dialog and the popup have Done under the tiles, and none on the pages with a back arrow. The sheet has none: swiping it down closes it, with a mouse too. The title and Done are always in
    sight; only the tiles scroll, fading out at the end while there is more.
  - Its tiles, in order:
    - Zoom (T5.7), which only the app has and Shrimpl never sees, in a row of its own.
    - Site layout, when the profile allows the toggle (T6.11), whose every press takes the other of Desktop and Mobile, with a laptop or a phone as its icon;
      Pull to refresh (T5.12), which selecting turns on or off.
    - Dark mode (T6.21), which selecting turns on or off; Ad blocking, whose every press takes the next of Off, Standard (EasyList) and Strict (EasyList and EasyPrivacy, T6.19), then Off again.
    - Hidden, which opens the list of hidden elements (T5.11); Menu, which opens the arrangement of the context menus (T5.13).
  - Closing: Esc, on any of its pages, Back on App options, selecting outside, swiping the sheet down, or Done in the dialog.
  - It is in the app's own theme, the device's light or dark one (T3.1), whatever Dark mode (T6.21) is: on the surface container
    color, with its tiles on surface container high.
  - Tiles are two to a row, 8 dp apart, with 20 dp corners and at least 72 dp tall; one left over takes the whole row. Each has an
    icon in the primary color, its title, and under that its value. One that is on has the primary
    container color and a bold title, so neither color nor words alone say it.
    - In a window shorter than 480 dp the tiles under Zoom are three to a row where each fits on one line.
    - With a font scale over 1.3, once a title or value no longer fits on one line, every tile takes a whole row.
  - Screen readers hear the title as it opens, and as a heading.
  - Each option applies at once and is remembered in `SessionPrefs`. A whole tile is one control: accessibility services
    hear Dark mode and Pull to refresh as a switch with its state, Site layout and Ad blocking
    as a button with its value as the state, which is heard as it changes, and Hidden and Menu as buttons, which end in a chevron. The Zoom tile has its title, then Zoom out, the zoom in percent
    ("125%", on one line) and Zoom in, the buttons round and tonal, each a 48 dp target with a
    tooltip; the percentage resets to 100 % ("Reset to 100%") and is a polite live region, and a
    button that can't zoom further is disabled.
  - A hint makes it known: once per app, after its first page loads, an Info message (T3.5) says
    "Right-click or long-press for Settings".
    It stays until its Dismiss, App options opened any other way, or Hide element (T5.10) chosen from the
    menu it names; then it never shows again in that app (kept in `SessionPrefs`, which a new build
    keeps). Apps built before it show it once too.
  - Changes are sent together as App options closes, however it closes, and when the app leaves the screen, as Android can end it there without a word, off the main thread, to the App options provider
    (found by the action `com.valghora.shrimpl.action.APP_OPTIONS`) of the Shrimpl that built the app (T5.9), which saves
    them, so the edit page always matches (docs/SHRIMPL_SPEC.md R11.9). Without it, the choice holds in the app until its next build.
  - A new build (a new versionCode) forgets these choices: Shrimpl saved them, so the build
    carries them, or what the user changed on the edit page since.
  - The launcher shortcut carries a random token kept in the app's preferences; a launch without it
    (another app starting the exported activity) doesn't open App options.
- T5.9 Live settings (docs/SHRIMPL_SPEC.md R11.10): whenever the app's window becomes the one in use
  (`onTopResumedActivityChanged`), so also on coming back to it from Shrimpl beside it, the app asks the Shrimpl that built it for
  its live settings, on the same thread that sends App options
  changes, so a change just sent is read back. An answer replaces those settings in the profile and
  the choices made in the app; a new layout reloads the start URL, and the header color (T3.3), Pause
  when the screen is off and Pause in battery saver (at the next wake event, T8.3), ad blocking and
  Hide app banners (T6.19, T6.22, with any newer list copied), the hidden elements (T5.10, without a
  reload), the arrangement of the context menu (T5.13, from the next time it opens), dark mode (T6.21, reloading the page when it changed) and pull to refresh (T5.12, from
  the next touch) apply at once, and App options shows them if open. What differs from the build is kept in the app (`SessionPrefs`), so without an answer,
  as when Shrimpl was uninstalled, it keeps what it has, also when it starts again, until its next build; an answer from a
  Shrimpl older than Pause when the screen is off leaves that setting as the app has it, and one
  without Pull to refresh (no choice stored yet, or an older Shrimpl) leaves the app following the
  input connected.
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
  - The list is a choice like App options' (T5.8): kept in `SessionPrefs` and applied at once, until
    Shrimpl answers (T5.9) or a new build carries it. Each change (a hide, Undo, Show again) sends the
    whole list to the builder's App options provider at once, so the app's edit page shows it
    (docs/SHRIMPL_SPEC.md R11.9) and a rebuild keeps it. Live settings carry it back; an answer
    without it, from an older Shrimpl, leaves the app's own list and its choice in place.
- T5.11 Hidden elements: what Hide element hid, oldest first, in a sheet or dialog of its own that takes the place of App
  options (T5.8, with its size there), titled "Hidden", with a back
  arrow. That and Back go back to App options; closing it goes to the page.
  - Each row is as those of the domains on Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): an item's corners all around, 4 dp from the next, with the element's label, on at most two lines, and an X, a 48 dp icon
    button with the tooltip "Show again", which shows the element again and which screen readers
    hear as "Show again:" and the label. Changes apply to the page showing at once, without a
    reload. With a keyboard, focus moves to the next row's X.
  - With nothing hidden it says "Nothing is hidden. To hide part of a page, right-click or
    long-press it. Then select Hide element.", a polite live region, so it is heard when the last row
    goes.
    While Hide element is in none of the menus (T5.13) it says instead "Nothing is hidden. Hide element isn't in the menu. To put
    it back, select Menu in Quick Settings."
- T5.12 Pull to refresh (`profile.pullToRefresh`, set in App options, T5.8, and on Shrimpl's edit
  page; a live setting, T5.9): a finger dragged down while the page is at its top pulls Material's
  refresh circle out under the header (`PullToRefreshLayout`, androidx.swiperefreshlayout), and
  letting go past its threshold reloads the page, as Reload does. The circle stays until the reloaded
  page shows; the loading bar (T6.23) carries on with the rest.
  - With no choice stored (null, as every app has until the user flips the switch), it follows the
    input, as the adaptive guidance decides by pointer precision, never by device type: off while a
    mouse or trackpad is connected (`hasFinePointer`), as on a Googlebook or a tablet in a keyboard
    case, and on with touch alone, as on a phone or tablet. It is read at each touch, so plugging a
    mouse in or out counts from the next one. App options' switch shows that default; flipping it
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
- T5.13 Menu: the context menus as the user arranges them (`profile.menu`, `core/.../profile/MenuLayout.kt`), on a page that takes the
  place of App options (T5.8, with its size there), titled "Menu", and on the app's edit page in Shrimpl (docs/SHRIMPL_SPEC.md
  R3.3), which has the same parts.
  - Three buttons over the page pick the menu it shows, one for each kind of press: "Empty", which it opens with, "Link" and "Image". An image that is a link has the
    menu of "Image". The page's own items (Back, Forward, Reload, Copy page link, Share page, Print) can be in any of them, link items not in "Empty", and Save image
    only in "Image".
  - As they come: Empty has Navigation, Share page, Hide element, Settings; Link has Copy link, Open in browser, a separator, Hide element,
    Settings; Image has Save image before these. An item that a later version brings is only under Add.
  - Under the buttons are the menu's lines in order, each with a handle, its icon, its name and an X that takes it out. Every line has the same height and corners, wherever it is. A separator shows as a line. A submenu says
    how many items it has. Settings can be moved but never taken out or put in a submenu, and has a lock in the place of the X, which is heard and has the tooltip "Always on", so that App options can always be reached.
  - The handle drags its line to any place. The line lifts, a dashed outline shows the place it would take, and
    the others slide out of its way. Held over the middle of a submenu it goes into it, which the submenu's highlight says. Near the top or bottom of what scrolls the
    page scrolls along. The rest of a line scrolls the page or drags the sheet, as elsewhere.
  - Selecting a handle opens a menu with Move up and Move down, each only where the line can go, and "Move to" with each submenu's name: the way to
    arrange with a keyboard or a screen reader, which hears the line's place with its name ("2 of 5").
  - Add, at the bottom over a fade, opens a page with what the menu can have: under "Organization" Submenu and Separator, under "Widgets" Navigation and Zoom, and under
    "Actions" the rest. A plus adds one right above Settings, or at a submenu's end, from wherever else it is in the menu; a check says that it is here, and selecting it again takes it out. A menu
    can have any number of submenus and separators, and every other item once.
  - Reset, beside Add, brings back the menu in view as it comes, and is off while it is that. It leaves the other menus, and the settings of all menus.
  - A submenu is asked its name first ("New submenu"), at most 40 characters, in a dialog 560 dp wide at most. Selecting it opens a page of its own, titled with its name, with a pencil that renames
    it, its lines and Add. A submenu can't have submenus. Taking one out puts its items in its place.
  - The gear at the end of the title opens "Menu settings", which counts for all menus of the app: Icons, on as it comes, and Widget colors, the buttons of Navigation and Zoom in
    "Theme", the primary container of the theme, or "Tonal", in the grays of the menu.
  - A submenu that Shrimpl takes out or puts another in the place of while its page is open closes with any question about its name. The question for a name goes on
    with what was typed when the window takes another form.
  - Each of these pages has a back arrow, and Back goes to the page before. The sheet or popup never gets shorter on the way.
    Where a page, another kind of press or Reset needs a taller sheet, it grows into that height in 0.2 s, and at once with the system's animations off.
  - Items are kept by identifiers that keep their meaning, not by their place in a list, such as "copy-link" and "settings". One that this app
    doesn't know, as from a newer Shrimpl, is kept in its place: the menu leaves it out, and the page has a line for it that says "Not available here" in the red of an error, to move or take out like
    the others. What is wrong with a line of a stored arrangement, such as an item that is there
    twice, costs that line alone, in the app, in Shrimpl and in a backup. A menu nobody changed isn't stored, so it follows what later versions bring.
  - Each change applies the next time the menu opens, is remembered and sent as App options' other changes are (T5.8), and comes back
    with the live settings (T5.9). An answer without it, from an older Shrimpl, leaves the app's own.

## T6 WebView, routing and media

- T6.1 One function, `applyWebSettings(webView, mode)`, configures every WebView (main, popups, user
  agent switches): JavaScript, DOM storage, media without a gesture, multiple windows, no file or
  content access, zoom and text zoom (T5.7), and the user agent (`userAgentString` is assigned nowhere
  else). Without an override it also sets the client hints (`ClientHints`), when
  `USER_AGENT_METADATA` is supported, so that they say the same as the user agent: Google Chrome in place of Android WebView,
  and in desktop mode 64-bit Windows, not mobile, without a model, with the Desktop form factor when
  `USER_AGENT_METADATA_FORM_FACTORS` is supported. In mobile mode the rest stays the device's own. Desktop mode uses a wide viewport
  on small screens. The mode is resolved once in `onCreate` and changes only by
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
    (precise or approximate, those of the two that the app declares) is asked for, and the page is answered with the result.
  - A missing permission is handled in three steps (`PermissionPlan` in `:core`):
    1. the first time, Android asks directly;
    2. after one "Don't allow", a dialog explains first ("Use your camera and microphone?", the
       page's host and the app's name; Not now or Continue). Continue brings Android's prompt back;
       Not now, Back or tapping outside turns the page down;
    3. once Android no longer asks (a second "Don't allow"), the page is turned down and a message (T3.5)
       says so ("Camera and microphone are off") with Settings, which opens the app's info
       page. It shows once per window for each permission.
  - Android allows the app, not its site, which an update can change. The app keeps the host of the start page (`AddressPermissions`), and once it starts with another one
    it asks again for each of camera, microphone, location and notifications that it has, as an app with several sites does (T1.4): when the page wants it, and for notifications
    when the window opens. Don't allow holds until the next build, as any choice in the app (T5.8), or until the user allows it after all: a page that
    wants it again is turned down, and the message of step 3 says that it is off, with Allow in place of Settings, once per window for each
    permission. The page has its answer by then, so the user selects the site's button again. An app that never kept a host, as before this was built, keeps the one it has
    now without a question. The local network isn't asked for again: once Android allows it, WebView opens such addresses without asking the app.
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
- T6.7 Renderer crash: the main WebView is removed and destroyed and the activity recreated, at the start page, as the page
  could crash again; a popup is dismissed.
- T6.8 History is saved and restored (`saveState` / `restoreState`); the start URL loads only when
  nothing was restored.
- T6.9 Every WebView is removed from its parent and destroyed in onDestroy.
- T6.10 Store-redirect fallback (`profile.uaStoreRedirectFallback`, no override): in mobile mode,
  without a user choice or a learned preference, a Play Store redirect in the first 10 s after start
  is blocked, desktop mode is learned, and the start URL reloads. At most once per install.
- T6.11 Desktop/mobile toggle (`profile.uaUserToggle`, no override): the Site layout tile of App
  options (T5.8), which saves the choice and reloads the start URL: Desktop is the Desktop user agent,
  Mobile the Mobile one.
- T6.12 One startup log line: `UA mode=<mode> reason=<reason> hints=<applied|unsupported|default>`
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
  - A window that closes deletes what it had of a save that hasn't ended. What an app that Android ended left goes when a
    window opens a day later or more, so that it never takes a part that another window is still writing.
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
    built off the main thread, and what the first page asks for waits for it, 5 seconds at most, so that page has no ads
    either; the page's own document never waits. Without a copy nothing waits or is blocked. Without Shrimpl the copy stays.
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
  ID from the tag, else a counter that the site's windows share. Dropped silently without POST_NOTIFICATIONS. In an app with
  several sites (T1.4) each has its channels in a group called by its name, a notification never replaces another site's,
  and tapping it brings its site's window to the front.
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
  `online` and `focus` events to the page. WebView stops the timers of all pages in the process or none, so they stop once
  every open window sleeps, and run again when one wakes or opens (`PageTimers` in `:core`). With Stay connected and `profile.pauseWhenScreenOff` off
  (Pause when the screen is off, a live setting, T5.9), the displays and interactive state don't
  count, so the page runs with every display off; battery saver still sleeps it when
  `profile.pauseOnPowerSave`. No WakeLocks.
- T8.4 Lifecycle methods never stop or resume the timers (process-wide). Without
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
