# Design: how Shrimpl applies the standard

The rules for every screen are the ui-design-standard skill's (`.claude/skills/ui-design-standard/SKILL.md`): layout at the four
sizes S, M, L and XL, color, spacing, shape, type, icons, components, interaction and wording. This document has what is Shrimpl's
own: which screens there are and where their parts sit, what departs from the standard or adds to it, and where the
code keeps each value. It repeats no rule.

| Question | Where |
|---|---|
| What a screen does | docs/SHRIMPL_SPEC.md, docs/TEMPLATE_SPEC.md |
| Why each window size, popup and sheet has its number | docs/WINDOW_SIZES.md |
| Departures from Google's and Material's guidance | docs/DEVIATIONS.md |

Sizes are in dp. "Web app" is an app Shrimpl builds. Its own screens are Android Views in the template and follow the same standard.

## The choices a project makes

| Choice | Shrimpl's |
|---|---|
| Its things | web apps ([Shrimpl's own words](#shrimpls-own-words)) |
| Default seed | `#2E7FB8`. Every device Shrimpl runs on has wallpaper colors (Android 16 and up), so the fallback palette isn't in the code |
| Light and dark | Shrimpl: its Theme setting (System, Light, Dark). Web apps: the device's |
| Rows or tiles | both, with a switch in the list's top bar |
| Second task over the list | Update all, or Fix all when an app needs a fix |
| Web apps' settings | a few that change the page, in a sheet or dialog over it (the owner's); all the others are on the app's page in Shrimpl. The standard's "Settings over one full-window content" isn't used |

## Screens in Shrimpl

One pane is S and M, two panes L and XL. The list is always My Apps. "Page" is what covers it or stands beside it.

"In the code" is the function or class that opens the window, or the page's key. `scripts/check_docs.py` fails when the code opens a
page, sheet, popup, dialog or menu that has no row here, and when a row names one that is gone.

| Screen | Is | Top bar, after the title | Main button and others at the bottom end | Two panes | Spec | In the code |
|---|---|---|---|---|---|---|
| My Apps | the list | layout switch, Settings | New app, over it Update all or Fix all | the list pane. New app moves to the empty page pane | R2.1, R2.4, R2.6 | `HomeKey` in `ShrimplNavigation.kt` |
| Nothing open | the empty page pane | none | New app, in the middle | "Select an app to edit it", or with no apps what Shrimpl is for | R1.1 | in the same place as My Apps |
| Create app: address | page | none | Cancel while it searches, then Continue | no back arrow | R3.1, R3.2 | `CreateKey` in `ShrimplNavigation.kt` |
| Create app: configuration | page under a page | none | Create | back arrow | R3.3, R3.4 | the same |
| An app's settings: categories | page | Backup or restore, "more" | Discard, Save, once something changed | no back arrow | R2.3 | `EditKey` in `ShrimplNavigation.kt`, `CategoriesKey` in `EditScreen.kt` |
| An app's settings: one category | page under a page | none | the same | back arrow | R2.3 | `CategoryKey` in `EditScreen.kt` |
| An app's settings: Menu | the same page: Empty, Link and Image as options over the lines of that menu | Reset, off while the menu is as it comes, then the gear of Menu settings (the owner's) | Add, tonal. Discard, Add, Save once something changed (the owner's) | back arrow | R3.3, T5.13 | the same |
| A submenu of an app's context menu | page under Menu | a pencil that renames it | the same as Menu | back arrow | R3.3, T5.13 | `SubmenuKey` in `EditScreen.kt` |
| Add to an app's context menu | page under Menu or a submenu: a plus or a check at each | none | Discard, Save, once something changed | back arrow | R3.3, T5.13 | `MenuAddKey` in `EditScreen.kt` |
| Menu settings | page under Menu: Icons, Widget colors | none | the same as Add | back arrow | R3.3, T5.13 | `MenuSettingsKey` in `EditScreen.kt` |
| Settings | page | Plugins, Backup or restore | none, all applies at once | no back arrow | R2.5 | `SettingsKey` in `ShrimplNavigation.kt`, `SettingsListKey` in `SettingsScreen.kt` |
| Plugins | page under Settings | none | none, each plugin has a button of its own where it needs the user | back arrow | R17.9 | `PluginsKey` in `SettingsScreen.kt` |
| A plugin's page | page under Plugins | none | none, all applies at once | back arrow | R17.9 | `PluginKey` in `SettingsScreen.kt` |

## Sheets and popups in Shrimpl

| What | S and M | L and XL | Width as a popup | Buttons | Spec | In the code |
|---|---|---|---|---|---|---|
| Changelog | sheet, full height | popup, always 800 tall at most | 720 | Done | R14.7 | `ChangelogSheet` in `ChangelogSheet.kt` |
| App icon | sheet, full height | popup | 720 | Cancel, Apply | R2.7 | `AppIconPicker` in `AppIconPicker.kt` |
| Custom icon | sheet | popup | 480 | Cancel | R10.1 | `CustomIconSheet` in `CustomIconSheet.kt` |
| Build progress, one app | sheet | popup | 480 | Cancel. Then Done and Open, or Close and Try again or Fix | R3.4 | `BuildSheet` in `BuildSheet.kt` |
| Build progress, Update all and Fix all | sheet | popup | 480 | Cancel. Then Done, and Try again while an app isn't updated | R2.4 | the same |
| A build whose end nobody has seen, over any page | sheet | popup | 480 | as the build's own end: Close and Try again | R11.13 | the same, from `InterruptedBuilds.kt` |
| Backup or restore | sheet | popup | 480 | Cancel, then what the step does | R11.12 | `BackupWindow` in `backup/BackupPage.kt` |

Under 480 tall all of them are sheets.

## Dialogs and menus in Shrimpl

| Dialog | Asks or edits | Buttons | Spec | In the code |
|---|---|---|---|---|
| Uninstall | asks, with "Keep in app list" | Cancel, Uninstall | R2.2 | `UninstallDialog` in `UninstallDialog.kt` |
| Remove a web app in a window of Shrimpl's | asks | Cancel, Remove | R2.2 | `ConfirmDialog` in `UninstallDialog.kt` |
| Save after another way to open was picked | asks | Cancel, Convert | R2.3 | `ConfirmDialog` in `UninstallDialog.kt` |
| Build with something else, where the app's plugin was uninstalled | asks | Cancel, Change | R17.10 | `ConfirmDialog` in `UninstallDialog.kt` |
| Allow updates from GitHub? | asks for one of two answers, over any screen | Cancel, apart at the start, then Disallow, Allow | R14.9 | `UpdateQuestion` in `UpdateQuestion.kt`, `AnswerButtons` |
| Rebuild after changes | asks | Cancel, Rebuild | R2.3 | `EditScreen` in `EditScreen.kt` |
| Update all with the System method | asks | Cancel, Update all | R2.4 | `UpdateAllDialog` in `HomeScreen.kt` |
| Migrate apps of another Shrimpl's | asks | Cancel, Migrate | R11.14 | `ConfirmDialog` in `UninstallDialog.kt` |
| Rebuild of apps found after a reinstall | asks | Cancel, Rebuild | R11.6 | `RecoveredAppsConfirmation` in `RecoveredAppsConfirmation.kt` |
| Allow a plugin, or allow it more | asks, with what it can do and who made it | Cancel, Allow | R17.7 | `AllowDialog` in `PluginQuestions.kt` |
| Stop using a plugin | asks | Cancel, Stop | R17.9 | `ConfirmDialog` in `UninstallDialog.kt` |
| Password of a plugin's file, such as the signing key's backup | asks for a value, before a longer step | Cancel, and Continue or the verb the plugin gives | R5, R17.6 | `PasswordDialog` in `PasswordDialog.kt` |
| A plugin's own question, such as "Replace the signing key?" | asks | Cancel, and the verb the plugin gives | R17.6 | `ConfirmDialog` in `UninstallDialog.kt` |
| Back up your signing key, after the first app | offers | Not now, Back up now | R5 | `BackupReminderDialog` in `BackupReminder.kt` |
| A text value, domains, window size | edits, 560 wide | Cancel, Okay | R3.3 | `TextDialog` in `SettingsItems.kt`; `DomainsDialog` in `DomainsDialog.kt`; `SizeDialog` in `ProfileFormFields.kt` |
| Color | edits: Hues, Grid and Slider as option buttons | Cancel, Okay | R10.1 | `ColorDialog` in `ColorDialog.kt` |
| Hidden elements | a list, as large as a popup where those show | Show all again, Done | R3.3 | `HiddenElementsDialog` in `HiddenElementsItem.kt` |
| New submenu, Rename submenu | edits | Cancel, Okay | R3.3, T5.13 | `NameDialog` in `MenuArrangement.kt` |

| Menu | Opens with | Items, in order | Spec | In the code |
|---|---|---|---|---|
| An app's | "more" on its row, right-click, long-press | what it needs now, Open, Edit, Rebuild, Uninstall or Remove | R2.2 | `AppItem` in `HomeScreen.kt` |
| A web app's in a window of Shrimpl's | the same | Open, Edit, Add shortcut, Remove | R2.2 | `AppItem` in `HomeScreen.kt` |
| An app's, on its own page | "more" in the top bar | the same without Edit | R2.3 | `EditScreen` in `EditScreen.kt` |
| An item's, on the Menu page of an app's settings and in the app itself | selecting its handle | Move up, Move down, each only where the item can go, then Move to and each submenu's name | R3.3, T5.13 | `Handle` in `MenuLines.kt`; `MenuRows.kt` |
| A setting's values | selecting the setting | the values, a check at the selected one | R3.3 | `DropdownItem` in `SettingsItems.kt` |

## Web apps

| What | S, or under 480 tall | M | L and XL | Spec | In the code |
|---|---|---|---|---|---|
| Quick Settings: tiles, with All settings at the end of the title | sheet, as tall as its tiles, and can be dragged taller. No Done | dialog, 560 wide, as tall as its tiles. Done | popup, 720 wide, as tall as its tiles. Done | T5.8 | `sheet` in `AppOptionsPanel.kt`; `dialog` in `AppOptionsPanel.kt` |
| Hidden: the hidden elements | the same, in the place of Quick Settings: as tall as its contents, at least as Quick Settings, at most up to 24 below the status or title bar; then it scrolls. A back arrow to Quick Settings at every size (the owner's) | the same, exactly as large as Quick Settings; a longer list scrolls | popup, as tall as its contents, at least as Quick Settings, at most 800; then it scrolls | T5.11 | the same |
| Menu, with a back arrow as Hidden: Empty, Link and Image as options, the lines of that menu 16 under them, without a heading (the owner's). A gear at the end of the title. A line that isn't available here says so in the Error color, as status text (the owner's). Reset and Add at the bottom over a fade | the same as Hidden | the same as Hidden | the same popup | T5.13 | the same, with `MenuPages.kt` and `MenuRows.kt` |
| Menu settings, a submenu of the menu, and Add: pages under Menu, with a back arrow. A submenu has a pencil at the end of its title and Add at the bottom | in the place of Menu, never shorter | in the place of Menu, as large, without Done | in the place of Menu, never shorter, without Done | T5.13 | the same |

| What | Where, at every size | Spec | In the code |
|---|---|---|---|
| The site | the whole window. No bar of the app's own | T3.1 | not a window of its own |
| Title bar of a web app's window | only in Shrimpl's own windows on a desktop, after Android's icon and arrow: 8, the site's icon 24 and round, 8, its name in `titleSmall`, cut off with an ellipsis. `onSurface`, or `onSurfaceVariant` while the window isn't in front; black or white on a Custom color. Derived | R16.4 | `SiteTitleBar.kt` |
| Messages, those that stay too | bottom, 16 from the edges, at most 600, as the top is the website's (the owner's). One that comes while Quick Settings is open shows once it closes | T3.5 | the same |
| The hint on first start | a message that stays: Info, Dismiss. It comes back after another message took its place | T5.8 | the same |
| "Shrimpl isn't installed" | under the title Quick Settings, with All settings greyed out | T5.8 | not a window of its own |
| Right-click menu | at the pointer or finger, in the user's order. A submenu opens in its place for a finger, and for a mouse and a keyboard beside it, as a part of the menu that sticks out | T5.5, T5.13 | `show` in `ContextMenuPopup.kt` |
| New submenu, Rename submenu | dialog with a field: Cancel, Okay | T5.13 | `askName` in `MenuPages.kt` |
| "Hide this?" bar | bottom, 16 from the edges, at most 600. Smaller and Larger, under them Cancel and Hide | T5.10 | not a window of its own |
| Questions of the site and permissions | dialogs with an icon before the title. In Shrimpl's own windows, the one for the site first: Don't allow, Allow (Derived) | T6.5, T6.24 | `askOverPage` in `SiteActivity.kt` |
| "Continue to 192.168.0.1?" | the same, its icon a shield with an exclamation mark (Material's `gpp_maybe`): Cancel, Continue | T6.25 | the same |
| A site that didn't open for its certificate | a message: Info with Try again after Cancel, Error with Dismiss and Try again on the internet | T6.25 | not a window of its own |
| A window the site opens | over the site, 90 % of its width and height | T6.6 | `show` in `SiteActivity.kt` |

**The header** isn't a surface of the standard: the status bar, the title bar and the space behind the page take the site's color, a color
the user picks, or the system's `surfaceContainer` (T3.3).

## Shrimpl only

What departs from the standard, or adds something other projects have no use for.

### States of an app

One at a time. The first that applies wins.

| State | Symbol | Status | What fixes it |
|---|---|---|---|
| Built by a different Shrimpl version | arrows to both sides ("swap_horiz") | Info | Migrate |
| Plugin unavailable (R17.10) | puzzle piece | Caution | allow, update or install the plugin |
| Fix required | wrench | Error | Fix |
| Not installed | arrow circling to the start ("replay") | Caution. Icon and name at 65 %, last in the list | Reinstall |
| Update ready | arrow up | Success | Update |

An update of a web app is Success, as the standard has it for the user's own things. An update of Shrimpl itself is Update.

### Selection

The selected app is marked by 8 % of `onSurface` on a row, so that the colored button on it stays visible, and by
`surfaceContainerHighest` on a tile. Categories and icons are marked as the standard says.

### Where the user picks one of a few

The standard's options (the skill's `references/components.md`, "Options"), and what isn't one.

| Where | Is | Selected |
|---|---|---|
| Color dialog: Hues, Grid, Slider | option buttons | yes |
| Create, and General of an app's settings: Native app, Web app | option cards, a radio group | yes: `primaryContainer`, a bold name and a check. One alone isn't shown |
| Backup or restore: every step with two or three rows | option cards that act at once | no, each opens the next step or starts |
| Categories that open a page: an app's settings | items of a group, joined | no |
| Theme, Badge theme, Method, Site layout, Header color, Ad blocking and the like | a setting with a menu | a check in the menu |
| App icon, a web app's icon | pictures with a ring | the ring |
| Apps to back up | a list to check off, joined, under Select all | checkboxes |
| Apps to restore | the same in categories that fold | checkboxes, a dash on a category with only some selected |

### Badge themes

The Badge theme setting (R2.5) changes badges and status buttons, never notices or messages.

| Theme | Colors |
|---|---|
| Shrimpl (default) | the standard's |
| Harmony | the standard's, each hue turned up to 15 degrees toward `primary` (Material's harmonize). The tone stays, so 7:1 does too |
| Mono | `primaryContainer` with `onPrimaryContainer` for every status. The symbols tell them apart |

### Action buttons

- **Only My Apps has main buttons:** New app, Update all and Fix all are 56 tall, over a fade of 56 that is always there. Set by the owner.
- **Save, Discard, Create, Continue and Cancel are action buttons,** 40 tall as in the sheets. They and their fade of 40 come with the first
  change and go together, over about 0.45 s, at every size. Set by the owner.
- **Sheets that fill their height** (Changelog, App icon, the list of apps to back up or restore) have the fade of 40 under buttons that are always
  there.
- **What is drawn while they fade,** such as their shadow and a message over them that comes down with them, is Derived.

### General's sections

- **Variant** is the title over the cards Native app and Web app, and **Identity** over Name, Address and Domains, in an app's General and on Create.
  Variant has Material's "category" as its icon, Identity the person of General. With one way to open an app alone there is no Variant. Set by the owner.
- A setting that search finds stands under General still, as the other categories' do under theirs (Derived).

### Rebuild

- **Rebuild ready** (R2.2) is the state of an app with changes a restore left for its next build (R11.12): Success, like Update ready,
  as both build the app again. (Derived)
- **Its symbol** is Material's "refresh", with the outline of Reinstall's "replay". Fix keeps the wrench: red and green alone wouldn't tell the
  two apart. (Derived)
- **Another Shrimpl's app** (R11.14) is Info, with Material's "swap_horiz" (the owner's). Nothing is wrong with it, so it opens as any other.
- **The mark of an app update** in the Changelog is a ring of 10, its line 2 (R14.7).

### Plugins

- **The icon is a puzzle piece in the top bar of Settings, before Backup or restore,** and always there. It has a dot of 8 in `primary` with a
  ring of 2 cut out around it while a plugin needs the user's permission. Its tooltip and spoken name say so in words. Set by the owner.
- **A plugin's settings look like Shrimpl's.** The plugin gives the texts and picks from Shrimpl's kinds of rows and section icons. It can't
  choose a color, a size or a component (Derived).
- **A plugin's card stands over the rows of the section it is about,** as Shrimpl's own notices do: the section of the row that its button selects.
  Without one it is at the top of the page. What came of a row stands there too (Derived, from the owner's rule for notices and messages).
- **A message that stays is over the notices of My Apps,** as it is the newest (Derived).
- **What needs the user is a status button** in the Info colors on the plugin's row: Allow, Review or Try again. Set by the owner.
- **A button too long for its row goes under the text,** at the end, 12 under it, once it takes more than half of the row's width (the owner's, from the
  pictures; the half is Derived). This goes for a button in any setting, as a plugin can write what it likes on its own.
- **A question a plugin asks says whose it is** in its first line, with the package, as a plugin can call itself anything (the owner's, from the pictures).
- **Plugins with the same name show their packages** as the row's text, and how they stand under it (the owner's, from the pictures).
- **An app whose plugin can't be used** (R17.10) has the puzzle piece of Plugins, filled, as its row button and tile badge, of the size, shape and colors of
  every other one (the owner's). It is Caution and not Error, as the app still opens (the owner's). The button opens the plugin's page, or an Info message
  when the plugin isn't on the device (Derived).
- **Where cards pick how an app opens, those that install it come first,** whichever is selected (the owner's, from the pictures of Create). A missing
  plugin's card stays for its own apps alone, and can be selected again (Derived).
- **What a plugin does is said in the build sheet** in one gray line under the title, not in a notice: nothing is wrong (the owner's).
- **A plugin that Shrimpl has no need for** says so in its row, "Not needed, as Shrimpl already includes it", and has no button there (the owner's).
- **A plugin the user has stopped gives the icon no dot,** as they have answered already (Derived).
- **A row that opens the plugin's own page, or Android's App info, ends in "open in new"** instead of a chevron, as it leaves Shrimpl. The row
  says whose page it is, unless the plugin describes it (the icon at App info is the owner's, the rest Derived).

### The list of a restore

Folded categories in this order: Already installed, Pending creation, Requires plugin (R11.12). All of this is the owner's, from the pictures, unless it says Derived.

- **A category** is an item with a chevron at the start, a title with its number of apps, a text that says what happens, and a checkbox for all its apps. Its apps are
  joined to it as they unfold, and have only their icon, name and checkbox. Categories are 8 apart. There is no Select all over them.
- **Selecting the item folds or unfolds it,** and only the checkbox selects. Opening one doesn't close another. One that is alone is open (Derived).
- **The chevron is centered in the 32 of an app's icon,** so titles and names start at the same place.
- **Requires plugin has the Caution icon** in place of the checkbox. The text keeps its usual color, as the icon says enough.
- **What nothing can be done with** isn't in the button's number, and with nothing else there is only Close.
- **Apps come and go at once** as a category unfolds, as rows do everywhere (Derived).

### Settings that are greyed out

An item that turns on or off, such as Custom header color, eases to its new height when what it says takes more or fewer lines (the owner's),
on Material's default spatial spring. Nothing else about it moves, and a resize or a new value applies at once, so text never
lags behind the window (Derived).

### Shrimpl's own words

All other text follows the skill's `references/wording.md`.

- **"App"** on screen is an app Shrimpl builds (R1.6).
- **"Convert"** is what makes a native app a web app, or the other way around. "Change" is for a value. Set by the owner.
- **"Quick Settings"** is a web app's own sheet, with both words capitalized: it is a name, as My Apps is. The item that opens it in the context menus is "Settings". "All settings" there and "Settings" in
  Shrimpl are other places. Set by the owner.
- **"Plugin", never "addon":** an app of its own that does something for Shrimpl, or the APK Builder in it. "Addon" is Stremio's word for its own
  extensions. Set by the owner.
- **"Signing key", never "certificate":** the key that signs web apps. A certificate is a website's.
- **The change log** follows the wording rules too, "select" and few commas included, as Shrimpl shows it after an
  update (R14.7).
- **"Shrimpl closed before the build was done. Your choices are saved until you close this."** (the owner's): why a build
  failed that the end of Shrimpl's process or window interrupted, under "Something went wrong" (R11.13). It says what
  happened, not why: Shrimpl can't know whether Android or the user ended it. The sheet closes as every sheet does, also
  with a tap outside, and that forgets the choices, so the text says how long they stay.
- **The specs quote every setting's text exactly.** `scripts/check_docs.py` reports a quote that no string resource has.

### Other departures

| What | Shrimpl | The standard | Why |
|---|---|---|---|
| Right-click menu in web apps | `surfaceContainer`, icons in `primary` before the items, a highlight in `secondaryContainer`, shadow 3 | `surfaceContainerHigh`, no icons, shadow 8 | It takes the place of Android's own menu over the site (T5.5). The colors are the owner's: the menu shows the wallpaper's theme |
| Icons of Reinstall and Rebuild | Material's older "replay" and "refresh" | the drawings of their Material Symbols | with the outline that makes them as heavy as the wrench beside them, the arrow of the current ones is hard to make out |
| The "Hide this?" bar | `surfaceContainerHigh`, shadow 3 | a card has no shadow | not recorded. It floats over a site |
| Rows of an app's context menu, where it is arranged | 56 tall, a separator's too, the X and the plus without a color of their own | items of settings are 72 | The owner's: a name alone, and as many as possible in sight to drag |
| The highlight of an item in an app's context menu | a pill | corners of 12 | The owner's choice, as the buttons of Navigation and Zoom over it are |
| Navigation and Zoom in web apps' menus | buttons 40 tall and 8 apart in one row, always with icons, `primaryContainer`, or `surfaceContainerHighest` with Widget colors on Tonal | a menu has items only | The owner's choice: what is used most in one press, and one line |
| Quick Settings in web apps | tiles, two to a row, each with an icon; one that is on has `primaryContainer` | rows without icons, with the control at the end | The owner's choice: six settings in sight without scrolling, over as much of the page as can stay |
| Site layout and Ad blocking in Quick Settings | a press takes the next value: the other of Desktop and Mobile, or the next of Off, Standard and Strict | one of a few is picked from a menu or options | The owner's choice: one press in place of two |
| Done in Quick Settings in web apps | only in the dialog and the popup, and not on its pages, which have a back arrow | a sheet and what stands in for it have the same buttons | The owner's choice: the sheet has a handle to swipe, and stays shorter |
| Pre-release builds | the description changes with the switch | it stays | docs/DEVIATIONS.md |
| Options beside each other, such as the tabs of the color dialog | shrink to 11 sp before they are cut off | text keeps its size | R3.3 |
| Failed install or uninstall of one app | shows Android's reason. In the list of Update all and Fix all: only which apps failed | a fixed sentence | Shrimpl can't know it otherwise |

### App icon

24 to choose from, all with the same white shrimp (R2.7). The first two colors are the gradient from top to bottom, the others the
three waves from the back to the front, at 90 %. Clear, the last, has no background.

| Icon | Value | In the code |
|---|---|---|
| Original | `#9EE7F5` `#2E7FB8` `#3B95C9` `#2C7DB0` `#1F6596` | `drawable/ic_launcher_background.xml` |
| Crimson | `#F23A3A` `#4A0A12` `#C21E28` `#94141F` `#6B0E18` | `drawable/ic_launcher_background_crimson.xml` |
| Poppy | `#FF8A7A` `#D7261E` `#FF5A4A` `#F03F33` `#D7261E` | `drawable/ic_launcher_background_poppy.xml` |
| Volcano | `#FF9A1F` `#B3001E` `#F2541B` `#D9261C` `#B3001E` | `drawable/ic_launcher_background_volcano.xml` |
| Coral | `#FFD3B8` `#E0605A` `#EE7F6E` `#DB6259` `#C24A4A` | `drawable/ic_launcher_background_coral.xml` |
| Flamingo | `#FF4FA3` `#FF7A1A` `#FF5E7A` `#FF6A50` `#F2541B` | `drawable/ic_launcher_background_flamingo.xml` |
| Sunburst | `#FFE14D` `#F2380F` `#FFA41F` `#FA7A14` `#E8470E` | `drawable/ic_launcher_background_sunburst.xml` |
| Honey | `#FFD54F` `#E08A00` `#F2A516` `#E39309` `#C97A00` | `drawable/ic_launcher_background_honey.xml` |
| Lemon | `#FFE45C` `#D99A00` `#F7C21A` `#EBAA0A` `#D18F00` | `drawable/ic_launcher_background_lemon.xml` |
| Lime | `#D4FF3A` `#12A150` `#7FE03A` `#3EC447` `#14A34A` | `drawable/ic_launcher_background_lime.xml` |
| Kelp | `#CFF2A8` `#3E8A4E` `#5EA85C` `#4A914F` `#357A44` | `drawable/ic_launcher_background_kelp.xml` |
| Jade | `#3DFFB0` `#007A78` `#00D18F` `#00AD86` `#008A7D` | `drawable/ic_launcher_background_jade.xml` |
| Tropic | `#9FF0F0` `#0F8A6E` `#25B39A` `#17997F` `#0D7D66` | `drawable/ic_launcher_background_tropic.xml` |
| Lagoon | `#A6F2E4` `#1E8C8A` `#2FA6A0` `#218F8C` `#16736F` | `drawable/ic_launcher_background_lagoon.xml` |
| Electric | `#00E5FF` `#1747E0` `#0FA3F5` `#1477EB` `#1A4FD6` | `drawable/ic_launcher_background_electric.xml` |
| Midnight | `#5E8DD6` `#16204A` `#2E4A8F` `#243B78` `#1A2C5E` | `drawable/ic_launcher_background_midnight.xml` |
| Twilight | `#D6C8FF` `#4B3F9E` `#7A68C9` `#6253B3` `#4A3F99` | `drawable/ic_launcher_background_twilight.xml` |
| Dusk | `#FFC99A` `#7A4FB0` `#B06AA8` `#8F58A8` `#6E449A` | `drawable/ic_launcher_background_dusk.xml` |
| Ultraviolet | `#B266FF` `#3A0CA3` `#8A3FFC` `#6A23D9` `#4C12B5` | `drawable/ic_launcher_background_ultraviolet.xml` |
| Candy | `#FF5CC8` `#2D5BFF` `#B35CF5` `#7A55FA` `#3F5AFF` | `drawable/ic_launcher_background_candy.xml` |
| Magenta | `#FF3DD8` `#7A0FA8` `#E01FC6` `#B514B8` `#8A0FA6` | `drawable/ic_launcher_background_magenta.xml` |
| Rose | `#FFC6D9` `#C23F78` `#E06A99` `#CC5288` `#B03C73` | `drawable/ic_launcher_background_rose.xml` |
| Arctic | `#DDF0F7` `#4F6E8A` `#7FA2BC` `#6688A3` `#4F6E8A` | `drawable/ic_launcher_background_arctic.xml` |

## Values in the code

`.claude/skills/ui-design-standard/scripts/check_design_values.py` compares these tables with the code, and the skill's own tables with
its copyable code. It also fails when Shrimpl's or the template's code has a size or color that is in no table, here or in the
skill. It runs with the documentation checks (AGENTS.md, "Verify"), so a value changes here, in the skill and in the code in one
commit. A value without a name in the code (72, 20 and 14 in settings, for example) can't be compared: the check only
sees that the number is in a table, not that it is the right one in that place. It doesn't see a size that is worked out
(`(10 + 3).dp`) or given another way (`Dp(13f)`, a corner in percent), or a color from its parts or by its name (`Color.Red`).

| Standard | Value | In the code |
|---|---|---|
| `mediumWidth` | 600 | `DIALOG_MIN_WIDTH_DP` in `OptionsLayout.kt` |
| `twoPaneSharingWidth` | 1200 | `SHARED_TWO_PANE_MIN_WIDTH` in `Adaptive.kt` |
| `extraLargeWidth` | 1600 | `EXTRA_LARGE_WIDTH` in `ShrimplNavigation.kt` |
| `popupMinHeight` | 480 | `DIALOG_MIN_HEIGHT_DP` in `OptionsLayout.kt` |
| `listPane` | 412 | `LIST_PANE_WIDTH` in `ShrimplNavigation.kt` |
| `wideListPane` | 540 | `WIDE_LIST_PANE_WIDTH` in `ShrimplNavigation.kt` |
| `paneGap` | 24 | `PANE_GAP` in `ShrimplNavigation.kt` |
| `paneMargin` | 16 | `PANE_MARGIN` in `PaneCard.kt` |
| `paneTopMargin` | 8 | `PANE_TOP_MARGIN` in `PaneCard.kt` |
| `columnBesideList` | 720 | `MAX_COLUMN` in `FormColumn.kt` |
| `columnOnePane` | 924 | `MAX_ONE_PANE_COLUMN` in `FormColumn.kt` |
| `columnMin` | 360 | `MIN_COLUMN` in `FormColumn.kt` |
| `columnSide` | 24 | `SIDE_MARGIN` in `FormColumn.kt` |
| `pageMargin` | 16 | `FULL_WIDTH_MARGIN` in `FormColumn.kt` |
| `topBar` | 64 | `BAR_HEIGHT` in `FormColumn.kt` |
| `titleCollapse` | 56 | `COLLAPSE_DISTANCE` in `FormColumn.kt` |
| `titleInset` | 4 | `SECTION_LABEL_INSET` in `FormColumn.kt` |
| `sheetTopGap` | 56 | `SHEET_TOP_GAP` in `Sheets.kt` |
| `sheetTopGapSmall` | 24 | `SMALL_SHEET_TOP_GAP` in `Sheets.kt`; `SHEET_TOP_GAP_DP` in `AppOptionsPanel.kt` |
| `popupWidth` | 720 | `POPUP_WIDTH` in `Sheets.kt`; `POPUP_WIDTH_DP` in `DialogWidth.kt` |
| `smallPopupWidth` | 480 | `SMALL_POPUP_WIDTH` in `Sheets.kt` |
| `popupMaxHeight` | 800 | `POPUP_MAX_HEIGHT` in `Sheets.kt`; `POPUP_MAX_HEIGHT_DP` in `DialogWidth.kt` |
| `popupMargin` | 56 | `POPUP_MARGIN` in `Sheets.kt`; `POPUP_MARGIN_DP` in `DialogWidth.kt` |
| `dialogWidth` | 560 | `DIALOG_WIDTH` in `SettingsItems.kt`; `DIALOG_WIDTH_DP` in `DialogWidth.kt` |
| `dialogMargin` | 24 | `DIALOG_MARGIN` in `SettingsItems.kt`; `DIALOG_MARGIN_DP` in `DialogWidth.kt` |
| `messageWidth` | 600 | `MESSAGE_WIDTH` in `common/MessageCard.kt`; `MAX_WIDTH_DP` in `runtime/MessageCard.kt`; `MAX_WIDTH_DP` in `ElementHider.kt` |
| `messageMargin` | 16 | `MESSAGE_MARGIN` in `common/MessageCard.kt`; `MARGIN_DP` in `runtime/MessageCard.kt` |
| `touchTarget` | 48 | `TOUCH` in `ColorDialog.kt`; `TOUCH_TARGET_DP` in `ElementHider.kt` |
| `mainButton` | 56 | `NEW_APP_BUTTON_HEIGHT` in `NewWebAppButton.kt` |
| `mainButtonFade` | 56 | `LONG_FADE` in `Sheets.kt`; `FADE_DP` in `FadingScroll.kt` |
| `buttonFade` | 40 | `BUTTON_FADE` in `Sheets.kt` |
| `floatsFrom` | 320 | `FLOATING_MIN_HEIGHT` in `PageScaffold.kt` |
| `buttonMargin` | 16 | `BUTTON_MARGIN` in `Sheets.kt`; `SHEET_BOTTOM_DP` in `AppOptionsPanel.kt` |
| `field` | 56 | `FIELD_HEIGHT` in `AppTextField.kt`; `FIELD` in `ColorDialog.kt` |
| `fieldEdge` | 2 | `EDGE_DP` in `DialogField.kt` |
| `areaOutline` | 2 | `FOCUS_LINE` in `Sheets.kt` |
| `areaOutlineSide` | 10 | `FOCUS_SIDE` in `Sheets.kt` |
| `areaOutlineRoom` | 6 | `FOCUS_ROOM` in `Sheets.kt` |
| `areaOutlineCorner` | 26 | `FOCUS_CORNER` in `Sheets.kt` |
| `space8` | 8 | `OPTION_GAP` in `SettingsItems.kt`; `GAP_DP` in `OptionTiles.kt` |
| `itemGap` | 3 | `ITEM_GAP` in `SettingsItems.kt`; `ITEM_GAP_DP` in `OptionRows.kt` |
| `textToControl` | 24 | `TEXT_GAP` in `SettingsItems.kt`; `TEXT_GAP_DP` in `OptionRows.kt` |
| `card` | 56 | `MIN_HEIGHT` in `ToneCard.kt`; `HEIGHT_DP` in `runtime/MessageCard.kt` |
| `cardSide` | 16 | `SIDE` in `ToneCard.kt`; `SIDE_DP` in `runtime/MessageCard.kt` |
| `cardGap` | 12 | `GAP` in `ToneCard.kt`; `GAP_DP` in `runtime/MessageCard.kt` |
| `cardVertical` | 12 | `VERTICAL` in `ToneCard.kt`; `VERTICAL_DP` in `runtime/MessageCard.kt` |
| `cardTextTop` | 3 | `TEXT_TOP` in `ToneCard.kt` |
| `cardIconDrop` | 1 | `ICON_DROP` in `ToneCard.kt`; `ICON_DROP_DP` in `runtime/MessageCard.kt` |
| `cardButtonsEnd` | 16 | `BUTTONS_END` in `ToneCard.kt`; `BUTTON_END_DP` in `runtime/MessageCard.kt` |
| `cardButtonGap` | 16 | `BUTTON_GAP` in `ToneCard.kt` |
| `cardButtonGapTwoPanes` | 24 | `TWO_PANE_BUTTON_GAP` in `ToneCard.kt` |
| `rowIcon` | 48 | `ROW_ICON_SIZE` in `HomeScreen.kt` |
| `tileIcon` | 56 | `TILE_ICON_SIZE` in `HomeScreen.kt` |
| `tileMin` | 100 | `MIN_TILE_WIDTH` in `HomeScreen.kt` |
| `tileMinMedium` | 118 | `WIDE_MIN_TILE_WIDTH` in `HomeScreen.kt` |
| `tileInset` | 12 | `TILE_INSET` in `HomeScreen.kt` |
| `icon` | 24 | `ICON_SIZE` in `ToneCard.kt`; `ICON_DP` in `runtime/MessageCard.kt` |
| `badge` | 28 | `BADGE_SIZE` in `HomeScreen.kt` |
| `badgeRing` | 2 | `BADGE_RING` in `HomeScreen.kt` |
| `badgeSymbol` | 16 | `BADGE_SYMBOL` in `HomeScreen.kt` |
| `badgeOverhang` | 7 | `BADGE_OVERHANG` in `HomeScreen.kt` |
| `choiceIcon` | 56 | `ICON_SIZE` in `AppIconPicker.kt`; `ICON_SIZE` in `IconTiles.kt`; `SOURCE_SIZE` in `CustomIconSheet.kt` |
| `choiceRing` | 72 | `RING_SIZE` in `AppIconPicker.kt`; `RING_SIZE` in `IconTiles.kt` |
| `choiceCell` | 80 | `CELL_MIN` in `AppIconPicker.kt` |
| `spinner` | 24 | `STEP_MARK` in `StepLine.kt` |
| `spinnerLine` | 3 | `SPINNER_LINE` in `StepLine.kt` |
| `smallSpinner` | 18 | `SPINNER_SIZE` in `SettingsItems.kt` |
| `Pill` | fully round | `Search` in `theme/Shapes.kt`; `Control` in `theme/Shapes.kt`; `Row` in `theme/Shapes.kt`; `NoticeOneLine` in `theme/Shapes.kt`; `Round` in `theme/Shapes.kt` |
| `Item` | 20 | `ItemRadius` in `theme/Shapes.kt`; `OUTER_RADIUS_DP` in `OptionRows.kt`; `RADIUS_DP` in `OptionTiles.kt` |
| `Card` | 28 | `Notice` in `theme/Shapes.kt`; `CORNER_DP` in `runtime/MessageCard.kt`; `CORNER_DP` in `ElementHider.kt` |
| `Surface` | 28 | `Surface` in `theme/Shapes.kt` |
| `Pane` | 16 | `Pane` in `theme/Shapes.kt` |
| `Picker` | 16 | `Picker` in `theme/Shapes.kt` |
| `Menu` | 16 | `Menu` in `theme/Shapes.kt`; `CORNER_DP` in `ContextMenuPopup.kt` |
| `MenuItem` | 12 | `MenuItem` in `theme/Shapes.kt` |

Shrimpl's own values:

| Shrimpl only | Value | In the code |
|---|---|---|
| The line that stands for a separator, where the menu is arranged | 120 | `SEPARATOR_WIDTH` in `MenuLines.kt`; `SEPARATOR_DP` in `MenuRows.kt` |
| Between the rows of a list the user changes (domains, hidden elements, a menu's lines): the owner's | 4 | `LIST_GAP` in `SettingsItems.kt`; `LIST_GAP_DP` in `OptionRows.kt` |
| An app's context menu: the corners of an item's highlight, a pill | 24 | `ITEM_CORNER_DP` in `ContextMenuPopup.kt` |
| Over the first item's highlight there, and under the last one's | 8 | `END_DP` in `ContextMenuPopup.kt` |
| Beside an item's highlight there | 6 | `ITEM_INSET_DP` in `ContextMenuPopup.kt` |
| From the menu's sides to an item's icon there, or its name without one: the owner's, so an icon has 12 to the highlight on three sides | 18 | `SIDE_DP` in `ContextMenuPopup.kt` |
| Between an item's icon and its name there | 12 | `ICON_GAP_DP` in `ContextMenuPopup.kt` |
| Beside a separator in an app's context menu | 12 | `SEPARATOR_INSET_DP` in `ContextMenuPopup.kt` |
| Corners where items meet | 4 | `ItemInnerRadius` in `theme/Shapes.kt`; `INNER_RADIUS_DP` in `OptionRows.kt` |
| Space at the sides of an item in the list of apps to back up or restore | 20 | `ROW_SIDE` in `BackupPage.kt` |
| Between the parts of such an item | 16 | `ROW_GAP` in `BackupPage.kt` |
| An app's icon in it | 32 | `APP_ICON` in `BackupPage.kt` |
| How much further a category's checkbox reaches than an app's, as it is a target of 48 of its own | 12 | `CHECK_INSET` in `BackupPage.kt` |
| List of apps to back up or restore, as a popup | 520 | `LIST_POPUP_HEIGHT` in `BackupPage.kt` |
| Every other step of a backup, as a popup, at least | 393 | `STEP_POPUP_HEIGHT` in `BackupPage.kt` |
| Columns of rows on My Apps, at least | 360 | `MIN_CELL_WIDTH` in `HomeScreen.kt` |
| Between tiles | 8 | `GRID_GAP` in `HomeScreen.kt` |
| Over the first app on My Apps | 8 | `LIST_TOP` in `HomeScreen.kt` |
| Over and under a notice or a message that stays | 12 | `NOTICE_MARGIN` in `FormColumn.kt` |
| Under one on My Apps and over the first setting, where the next row has a gap of its own | 4 | `NOTICE_UNDER` in `FormColumn.kt` |
| Between a setting's text and a button that goes under it | 12 | `BUTTON_UNDER` in `SettingsItems.kt` |
| Kept in sight over a message that the page scrolls to, for the heading of its section | 60 | `HEADING_ROOM` in `common/MessageCard.kt` |
| Beside the text of an empty page | 32 | `EMPTY_SIDE` in `NewWebAppButton.kt` |
| Between that text and its button | 24 | `EMPTY_GAP` in `NewWebAppButton.kt` |
| Icon of a web app, in a row of three | 96 | `TILE_WIDTH` in `IconTiles.kt` |
| An app that isn't installed | 0.65 | `GREYED_ALPHA` in `HomeScreen.kt` |
| A control that is off | 0.38 | `DISABLED_ALPHA` in `SettingsItems.kt` |
| Selected or hovered row | 0.08 | `HOVER_ALPHA` in `HomeScreen.kt` |
| App icon in Settings | 40 | `APP_ICON_PREVIEW` in `SettingsScreen.kt` |
| Dot on the Plugins icon | 8 | `DOT` in `PluginsPage.kt` |
| Space around that dot | 2 | `DOT_RING` in `PluginsPage.kt` |
| What the icon and its dot are drawn in | 32 | `DOTTED` in `PluginsPage.kt` |
| From its corner to the dot | 3 | `DOT_INSET` in `PluginsPage.kt` |
| Handle of the color picker | 28 | `HANDLE` in `ColorDialog.kt` |
| Least text of options beside each other | 11 | `MIN_TEXT` in `OptionButtons.kt` |
| Over and under the handle of a sheet in web apps, as Material has it in Shrimpl's | 22 | `HANDLE_ROOM_DP` in `AppOptionsPanel.kt` |
| Swiping a message away in web apps: distance | 56 | `FAR_DP` in `runtime/SwipeAway.kt` |
| Swiping a message away in web apps: speed a second | 125 | `FLING_DP` in `runtime/SwipeAway.kt` |
| Over a message's text with its button under it, in web apps: `cardVertical` and `cardTextTop` | 15 | `TEXT_TOP_DP` in `runtime/MessageCard.kt` |
| Under the last app while the list has no buttons over it | 168 | `NO_BUTTONS_END` in `HomeScreen.kt` |
| From the middle of the backup icon to the end of its circle, which lines up with the column | 9 | `BACKUP_ICON_HALF_WIDTH` in `FormColumn.kt` |
| Gaps in the dashed ring around "Custom", with dashes of 6 | 5 | without a name, in `IconTiles.kt` |
| A new window on a desktop: width, 800 tall | 1280 | without a name, in both manifests (docs/WINDOW_SIZES.md) |
| A web app's smallest window: width | 400 | without a name, in the template's manifest |
| Its height | 500 | the same |

Colors of statuses, in the standard's order of shades:

| Standard | Value | In the code |
|---|---|---|
| `Caution` | `#FFF1BF` `#664A00` `#5C4300` `#EEC061` `#332300` | `CAUTION` in `Notice.kt` |
| `Error` | `#FFDAD6` `#8C1D18` `#8C1D18` `#FFB4AA` `#540002` | `ERROR` in `Notice.kt` |
| `Success` | `#D4F5DC` `#0F5223` `#0F5223` `#94D699` `#002D0E` | `SUCCESS` in `Notice.kt` |
| `Update` | `#D6E3FF` `#0B3D7A` `#0B3D7A` `#AAC7FF` `#002551` | `UPDATE` in `Notice.kt` |

| Shrimpl only | Value | In the code |
|---|---|---|
| Icon of a Success message in a web app, light | `#0F5223` | `SUCCESS_LIGHT` in `runtime/MessageCard.kt` |
| The same, dark | `#94D699` | `SUCCESS_DARK` in `runtime/MessageCard.kt` |
| Icon of an Error message in a web app, light | `#8C1D18` | `ERROR_LIGHT` in `runtime/MessageCard.kt` |
| The same, dark | `#FFB4AA` | `ERROR_DARK` in `runtime/MessageCard.kt` |
| Text of an Error in a web app, dark; in the light theme it is the icon's color | `#FFDAD6` | `ERROR_TEXT_DARK` in `runtime/MessageCard.kt` |
| Squares behind an icon without a background, darker | `#3C4043` | `CHECKER_DARK` in `AppIconPicker.kt` |
| The same, lighter | `#5F6368` | `CHECKER_LIGHT` in `AppIconPicker.kt` |
| Cover over a page until it is dark | `#181A1B` | without a name, in the page's script in `DarkTheme.kt` |
| Box around the part of a page to hide | `#0B57D0` | without a name, in the page's script in `ElementHider.kt` |

## Where the code doesn't follow yet

Decided, but not built. A row goes in the commit that makes the code follow. The check above insists on it for values with a name.

Nothing now.
