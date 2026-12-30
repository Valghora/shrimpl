# Window sizes: thresholds, popups and sheets

Every size that decides a layout in Shrimpl and its web apps, in one place: what changes at which
width, how large popups and bottom sheets are, and why each number was picked. The specs say what the
screens do (docs/SHRIMPL_SPEC.md R1.1, R1.3 and R3.5, docs/TEMPLATE_SPEC.md T5.8); docs/GOOGLEBOOKS.md
has the screens these numbers were chosen for. A change to a number here changes its constant in the
same commit.

All sizes are in dp and are the window's, never the device's. A window is the whole app window, its
title bar included.

## At a glance

| Window | Shrimpl's panes | Shrimpl's Changelog, App icon, build progress and Custom icon | App options in a web app |
|---|---|---|---|
| Narrower than 600 | One | Bottom sheet that stops 24 below the status or title bar | Bottom sheet, as tall as its tiles; it can be dragged up to 24 below the status or title bar |
| 600 to 1199 (every Googlebook window snapped to half the screen) | One, its settings at most 924 wide | Bottom sheet that stops 56 below the title bar | Dialog, 560 wide, as tall as its tiles |
| From 1200 | Two | Centered popup | Centered popup, 720 wide, as tall as its tiles |
| Exception: filling a tablet or foldable, 840 to 1199 | Two | Centered popup | The same popup |
| Exception: shorter than 480 (a phone on its side) | By width, as above | Bottom sheet, up to the status bar | Bottom sheet that may fill the window |

Small dialogs (Uninstall, passwords, the color picker) are Material's own dialogs at every size, at
most 560 wide. Those that edit a setting's text, domains or window size, are always 560
wide, or 24 from the window's sides where it is narrower, so one is never wider than the next (`SettingDialog`).
Those that hold a list (Hidden elements, and Add, a submenu and Menu settings of a context menu) are that wide too, and as large as a popup, 720 wide
and up to 800 tall, where popups show (`WideDialog`).

## Names for the sizes

What the owner calls each kind of window in a request. A name covers only its own row, so a change asked
for on the phone leaves the others as they are. S, M, L and XL are the design standard's sizes (docs/DESIGN.md), which go by
the panes and aren't Material's width classes.

| Name | Size | Window | Panes |
|---|---|---|---|
| Phone | S | narrower than 600 | One |
| Snapped | M | 600 to 1199 sharing the screen (a Googlebook window snapped to half), or 600 to 839 filling it (a small tablet) | One |
| Tablet | L under 1200 | 840 to 1199 filling the screen (a tablet or an unfolded foldable) | Two |
| Desktop | L from 1200, and XL | 1200 to 1599 is large, from 1600 extra large; either word means only that one | Two |
| Landscape | any | a phone on its side: shorter than 480, whatever its width | One, or two from 840 |

"Single pane" is phone and snapped; "dual pane" is tablet and desktop. Landscape is in neither: it is
always named. A request that could still mean two of these, with different results, gets an answer that
says which one was used.

## Thresholds

| Size | What changes there | Why this number | Constant |
|---|---|---|---|
| 600 wide | Bottom sheets stop 56 below the title bar instead of 24; App options becomes a dialog | Material's Medium width class | `WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND`; `OptionsLayout.DIALOG_MIN_WIDTH_DP` |
| 840 wide | Shrimpl shows two panes when it fills the screen; App options becomes a popup in a web app that does | Material's Expanded width class | Material's `calculatePaneScaffoldDirective`; `OptionsLayout.POPUP_MIN_WIDTH_DP` |
| 1200 wide | Shrimpl shows two panes when it shares the screen; App options becomes a popup in a web app that does | Material's Large width class. The owner found it on the HP Googlebook: at 1000 the settings looked squashed, at about 1225 they had room (list 412, settings about 720) | `SHARED_TWO_PANE_MIN_WIDTH`; `OptionsLayout.SHARED_POPUP_MIN_WIDTH_DP` |
| 1600 wide | The list pane widens from 412 to 540, four tiles across | Material's Extra-large width class | `EXTRA_LARGE_WIDTH` |
| 320 tall, the page | Below it Discard, Save and Create app's buttons come after the last setting instead of floating | Under a top bar of 64, the buttons (48 with their touch area, and 16 under them) and their fade (40) leave 152 at 320, two settings. A phone on its side with the on-screen keyboard has about 200 | `FLOATING_MIN_HEIGHT` |
| 480 tall | Below it there are no popups and no gap over a sheet; App options is a sheet | Material's Medium height class. A phone on its side is wide enough for a popup and about 400 tall, so a popup would show barely two settings | `WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND`; `OptionsLayout.DIALOG_MIN_HEIGHT_DP` |

A separating hinge splits Shrimpl's panes whatever the width, and popups go with two panes there too.

## Shrimpl

| What | Size | Why | Constant |
|---|---|---|---|
| List pane | 412, or 540 from 1600 | Material's list pane, three tiles across; four of the same tiles | `LIST_PANE_WIDTH`, `WIDE_LIST_PANE_WIDTH` |
| Gap between the panes | 24 | Material's spacer | `PANE_GAP` |
| Settings beside the list | at most 720 wide, centered, at least 24 from the pane's sides | about 70 characters a line beside a value | `MAX_COLUMN` |
| Settings with one pane | at most 924 wide, 16 side margins | fills every snapped Googlebook window: 817 on the Dell (849), 849 on the HP (881), 924 at 956 | `MAX_ONE_PANE_COLUMN` |
| The edit page | its categories or one category, never side by side; the search as on the New app page, 16 above the categories | the app list is the second pane already, and beside it a third would leave the settings narrower than their 720 | `CategoriesPage`, `CategoryPage` |
| Popup: Changelog, App icon | 720 wide, at most 800 tall | one width for every Googlebook, the settings column's; the Changelog always takes the full height, so it never jumps as versions open and close, and App icon is as tall as its icons | `POPUP_WIDTH`, `POPUP_MAX_HEIGHT` |
| Popup: build progress, Custom icon | 480 wide, as tall as its contents | a few short lines or rows; 720 would be mostly empty | `SMALL_POPUP_WIDTH` |
| Popup: the list of apps to back up or restore | 480 × 520 | one height whatever is in it, about five apps before it scrolls | `LIST_POPUP_HEIGHT` |
| Popup: every other step of a backup or restore | 480 × 486 from Settings and 480 × 566 from an app's page, in the Google Play build 480 × 393 | as tall as its tallest step, the cards that ask what to back up with the note about moving to another Shrimpl, or without it three cards with Cancel, so it never changes size on the way | `OneHeight`, `STEP_POPUP_HEIGHT` |
| Bottom sheet: the list of apps to back up or restore | as tall as its apps need, at least as tall as the other steps, below, and at most as tall as any sheet | the sheet never shrinks from one step to the next, and a long list shows as much of itself as there is room for (the owner's choice) | `AtLeastAsTall`, `FullSheet` |
| Bottom sheet: every other step of a backup or restore | 530 over the navigation bar at the usual text size on a phone 411 wide and 610 from an app's page, which has a third card; 340 and 417 in the Google Play build, where the list alone can be taller, 348 with one app | the popup's cards and Cancel, under the drag handle; one height for all of them, measured, so large text keeps it | `OneHeight` |
| Beside the rows or tiles of a bottom sheet | 16, its title 24 | the Changelog's; the longest description fits one line on a phone 411 wide | `SHEET_SIDE`; `AppOptionsPanel.SIDE_DP`, `TITLE_SIDE_DP` |
| Message, and in web apps the hint and the Hide element bar | at most 600 wide, 16 from the edges; a message at least 56 tall; one that stays as wide as the column it is in, as a notice | a line much longer is slow to read across | `MESSAGE_WIDTH`; `MessageHost.MAX_WIDTH_DP`, `MARGIN_DP` |
| Between the labels of a card's two buttons | 40 with one pane, 48 with two | the owner's choice: apart enough to read as two, a little more where the window has room; it goes by the window, so cards beside each other match | `BUTTON_GAP`, `TWO_PANE_BUTTON_GAP`, each less the buttons' own 12 on both sides |
| Space around a popup | at least 56 from the window's sides, its title bar and its bottom | the window stays recognizable behind it, with somewhere to select to close it | `POPUP_MARGIN` |
| Bottom sheet | at most 640 wide | Material's limit | Material's `BottomSheetDefaults.SheetMaxWidth` |
| Gap over a bottom sheet, from 600 wide and 480 tall | 56 below the title bar | the sheet stays clear of the title bar | `SHEET_TOP_GAP` |
| Gap over a bottom sheet, under 600 wide and from 480 tall | 24 below the status or title bar | the owner's choice: with the status bar about 48 of the page stays in sight, enough to select and close the sheet; 56 would take over a tenth of a phone's height | `SMALL_SHEET_TOP_GAP` |
| Gap over a bottom sheet in a window shorter than 480 | none: it stops at the status bar | the sheet keeps the height it needs and never runs under the bar | `FullSheet` |
| App icons in a row | as many of at least 80 as fit and leave no row short: 8 in the popup, 6 in a wide sheet, 4 on a phone | 24 icons in even rows | `CELL_MIN` |
| New app, Fix all and Update all, floating on My Apps | 56 tall, 16 from the bottom, under a 56 fade | the fade is as tall as the buttons; the clearance is measured, so large text keeps it | `LONG_FADE`, `BUTTON_MARGIN` |
| Discard and Save on a web app's settings, and Cancel, Continue and Create on a new app's page, floating at the column's end | 40 tall, 16 from the bottom, under a 40 fade that comes and goes with them; the page's last 104 stay free without them too | the size of the sheets' buttons; nothing moves as they come | `ActionButtons`, `BUTTON_FADE`, `ACTION_BUTTON_ROOM` |
| Buttons floating in what fills its height: the Changelog's Done, App icon's Cancel and Apply, the list of apps to back up or restore | 16 from the bottom, under a 40 fade | as on those pages | `BUTTON_FADE`, `BUTTON_MARGIN` |
| Buttons under what is as tall as its contents: every other sheet, popup and dialog, in web apps too | 16 from the bottom of a sheet, Material's 24 in a popup and a dialog; what scrolls fades out over 56, or a quarter of its height where that is less, until its end | My Apps' fade, without taking a short window's few lines; none where all of it fits | `FadingColumn`, `FADE_SHARE`; `FadingScroll` |
| A new window | 1280 × 800, centered; on wider screens Android 17 makes it up to three quarters of the screen wide (docs/BUILD_NOTES.md) | room for two panes, and the size web apps open at | `<layout>` in `shrimpl/src/main/AndroidManifest.xml` |

## App options in web apps

| What | Size | Why | Constant |
|---|---|---|---|
| Sheet | at most 640 wide, as tall as its tiles | the owner's choice: every setting in sight without scrolling; about half of a phone 891 tall | `AppOptionsPanel.fit` |
| Sheet, dragged taller | up to 24 below the status bar or title bar; in a window shorter than 480 right below it | the owner's choice; the same gap as over Shrimpl's own sheets | `SHEET_TOP_GAP_DP`, `TallSheet` |
| Popup, where Shrimpl has two panes | 720 wide, as tall as its tiles, at most 800, and at least 56 from the window's edges and bars | the owner's choice: the size of Shrimpl's popups for lists and settings; 560 was small in a large window, and showed four lines of a menu | `POPUP_WIDTH_DP`, `POPUP_MAX_HEIGHT_DP`, `POPUP_MARGIN_DP` |
| Dialog, in between | 560 wide, or 24 from the window's sides; as tall as its tiles, up to 24 from the window's top and bottom | Material's widest dialog; two tiles beside each other need no more | `DIALOG_WIDTH_DP`, `DIALOG_MARGIN_DP` |
| Either in a window shorter than 480 | the tiles under Zoom three to a row | one row less, so nothing has to scroll on a phone on its side | `Grid` in `OptionTiles.kt` |
| Hidden, Menu and the pages under it, as a sheet or a popup | as tall as their contents, at least as App options in the same window, at most up to where a sheet can be dragged, or a popup's 800; not shorter while open | the owner's choice: as much of a long list in sight as the window has room for; a short one moves nothing | `Content.keepFrom` in `AppOptionsPanel.kt` |
| Hidden, Menu and the pages under it, as a dialog | as large as App options in the same window, measured; longer contents scroll | the owner's choice: one size, so nothing moves as one takes the other's place | `AppOptionsPanel.optionsHeight` |
| Tiles | two to a row, 8 apart, at least 72 tall; one to a row once text over 1.3 times its usual size no longer fits on a line | six settings in sight without scrolling on a phone; 72 is what every setting has | `GAP_DP`, `HEIGHT_DP`, `LARGE_TEXT` in `OptionTiles.kt` |
| Its title, and Done in the dialog | always in sight: the tiles scroll and fade out at their end | the design standard's, for contents over buttons | `AppOptionsPanel.Content`, `FadingScroll` |

`OptionsLayout` in `:core` picks the form from the window's width and height; the other sizes are in
`webapp-runtime/src/main/java/com/valghora/shrimpl/runtime/AppOptionsPanel.kt`.

## Standards behind the sizes

- **Material's width classes** start at 600, 840, 1200 and 1600, and its height classes at 480 and 900.
  Every threshold above is one of them; only what happens at 1200 differs from Material's list-detail,
  which splits at 840 (docs/DEVIATIONS.md).
- **Material's dialogs** are at most 560 wide. Popups go past that on purpose (docs/DEVIATIONS.md).
- **Material's bottom sheets** are at most 640 wide, which Shrimpl keeps. The 56 and 24 over them are
  Shrimpl's own.
- **Touch targets** are at least 48, and items of settings at least 72 tall, at every size. The domains in
  their dialog are 56, as the field over them, so that the dialog stays short.

## Resizing with something open

- Shrimpl keeps what is open when a resize turns a popup into a sheet or back: the open version of the
  Changelog, the icon chosen, and where a build waits for the user.
- A page beside the list keeps its place when the window goes to one pane and back: the category on screen,
  a search, how far it was scrolled and an open dialog.
- App options turns from a sheet into a dialog or a popup or back, and keeps what was scrolled to. So do Hidden and Menu.
