# Layout: the four sizes and where everything sits

All sizes are the window's, never the device's, in dp. The labels **Fixed**, **Default** and "not recorded" are
explained in `../SKILL.md`.

Contents: [The four sizes](#the-four-sizes) · [Other names](#other-names-for-the-same-sizes) ·
[Diagrams](#diagrams) · [What changes at each step](#what-changes-at-each-step) ·
[Where each element sits](#where-each-element-sits) · [Which edges line up](#which-edges-line-up) ·
[Settings over one full-window content](#settings-over-one-full-window-content) · [Resizing](#resizing) ·
[Not covered](#not-covered)

## The four sizes

**Fixed.** S and M show one pane. L and XL show two: the list, and a page beside it.

| Size | Window | Panes | List pane |
|---|---|---|---|
| S | narrower than 600 | one | |
| M | 600 up to the two-pane threshold | one | |
| L | the two-pane threshold up to 1599 | two | 412 |
| XL | 1600 and wider | two | 540 |

The two-pane threshold depends on whether the window has the screen to itself:

| The window | Threshold | Why |
|---|---|---|
| fills the screen (tablet, unfolded foldable, maximized) | 840 | Material's Expanded class |
| shares the screen (snapped, split screen, a desktop window) | 1200 | Material's Large class. A window snapped to half a laptop screen is about 850 to 960 wide. Beside a 412 list that leaves a settings page narrower than a phone or barely wider, and at 1000 it still looked squashed on a real laptop |
| is split by a separating hinge that runs from top to bottom (two screens, or a foldable half open like a book) | always two panes, each filling its side of the hinge, which takes the place of the gap. The margins at the window's edges stay. A hinge from side to side changes nothing | Material's own hinge policy |

Two exceptions belong to the model:

- **A window shorter than 480 has no popups (Fixed).** What would be a popup is a bottom sheet, at every width. The
  panes still go by the width. A phone on its side is wide enough for a popup but only about 400 tall, so a popup would
  show barely two settings.
- **Settings over one full-window content split at 1200, never at 840 (Fixed).** See
  [below](#settings-over-one-full-window-content).

| Name | Value | Where |
|---|---|---|
| `mediumWidth` | 600 | S to M |
| `twoPaneFillingWidth` | 840 | M to L, filling the screen |
| `twoPaneSharingWidth` | 1200 | M to L, sharing it |
| `extraLargeWidth` | 1600 | L to XL |
| `popupMinHeight` | 480 | below it no popups, and no gap over a sheet |

## Other names for the same sizes

S, M, L and XL are not Material's width classes: L starts at 840 or at 1200.

| Material's width class | Filling the screen | Sharing the screen |
|---|---|---|
| Compact, under 600 | S | S |
| Medium, 600 to 839 | M | M |
| Expanded, 840 to 1199 | **L** | **M** |
| Large, 1200 to 1599 | L | L |
| Extra-large, from 1600 | XL | XL |

People ask for changes in words. Each covers only its own row, and a request that could mean two of them gets an answer
that says which was used.

| Word | Means |
|---|---|
| Phone | S |
| Snapped | M |
| Tablet | L narrower than 1200, which fills its screen |
| Desktop | L from 1200, and XL |
| Landscape | shorter than 480, whatever the width |
| Single pane, dual pane | S and M, L and XL |

## Diagrams

`[<]` back arrow, `(=)` rows or tiles, `(*)` Settings, `(:)` "more", `o` a thing's picture, here a recipe's photo
(a thing without one has none), `[+ New]` the main button, here "New recipe".
Discard and Save show only on a page that gathers its changes (`components.md`, "Settings").

```text
S, 411 x 891: one page at a time            M, 850 x 900: one page at a time, wider

+---------------------------+               +--------------------------------------------------+
| Recipes          (=) (*)  |  64           | Recipes                                 (=) (*)  |
| o  First recipe      (:)  |               | o  First recipe  (:)   o  Second recipe     (:)  |
| o  Second recipe     (:)  |               | o  Third recipe  (:)   o  Fourth recipe     (:)  |
| o  Third recipe      (:)  |               |                                                  |
|                           |               |                                                  |
| ~ ~ ~ ~ fade 56 ~ ~ ~ ~ ~ |               | ~ ~ ~ ~ ~ ~ ~ ~ ~ fade 56 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ |
|                  [+ New ] |  56 + 16      |                                          [+ New ]|
+---------------------------+               +--------------------------------------------------+

A page covers the list: [<] Settings       The page's column is at most 924 wide, centered,
16 at the sides, all of the width           at least 16 from the sides

L, 1280 x 800: two panes on surfaceContainer, each a surface card with 16 corners

+-----------------------------------------------------------------------------------+
| 8                                                                                 |
|16+---- 412 -------+  24  +------------------ the rest ------------------------+ 16|
|  | Recipes(=) (*) |      |        | Page title                    (:) |        |  |
|  | o First    (:) |      |        | at most 720 wide, centered,       |        |  |
|  | o Second   (:) |      |        | at least 24 from the pane's sides |        |  |
|  |                |      |        |                                   |        |  |
|  | ~ ~ fade ~ ~ ~ |      |        | ~ ~ ~ ~ ~ ~ fade ~ ~ ~ ~ ~ ~ ~ ~  |        |  |
|  |        [+ New] |      |        |                 Discard   [Save ] |        |  |
|  +----------------+      +----------------------------------------------------+   |
| 16                                                                                |
+-----------------------------------------------------------------------------------+

XL, 1920 x 1080: the same, with a list of 540. The page's column stays 720.
```

## What changes at each step

### S to M

| Changes | Why |
|---|---|
| Rows go into as many columns of at least 360 as fit. Tiles are at least 118 wide in place of 100 | Tiles stay near their phone width, and names aren't cut short |
| A page's column stops growing at 924 and is centered | 924 is the widest window snapped to half a laptop screen, less its margins: such a window is filled, and a wider one doesn't stretch |
| A bottom sheet stops 56 below the title or status bar in place of 24, and is at most 640 wide | It stays clear of a desktop window's title bar. 640 is Material's limit |
| Settings over one full-window content become a popup of 720 x 480 | The content stays in sight around them |

| Stays | Why |
|---|---|
| One pane. A page covers the list and has a back arrow | Beside a 412 list, a page would be narrower than a phone or barely wider |
| Bottom sheets, not popups | Popups go with two panes. Not recorded why |
| Spacing, type, component heights, corners, colors | They go by role, never by window |

### M to L

| Changes | Why |
|---|---|
| The list becomes a 412 card at the start, the page a card beside it, on surfaceContainer | Material's list-detail. 412 is Material's list pane, and fits three tiles |
| The page's column is at most 720 instead of 924 | About 70 characters a line beside a value |
| Large titles stay put as the page scrolls under them | Not recorded |
| The back arrow shows only where there is a page to go back to inside the pane | The list is never covered, so there is nothing to close |
| Bottom sheets become popups centered in the window | Not recorded why. They are wider than Material's 560 dialogs, because they hold lists rather than a question, and 560 left them narrow and tall on a laptop |
| A page opens in the page pane. Its row in the list is marked as selected | The user sees what the page belongs to |
| The main button moves from the list to the empty page pane while no page is open | It shows once, not in both panes |
| The space between the labels of a card's two buttons goes from 40 to 48 | A little more where the window has room |

| Stays | Why |
|---|---|
| Rows look the same, tiles too, three across | The list is as wide as a phone |
| Buttons sit at the bottom end of the page's column, over the same fade | In reach of a thumb on every device that is held, and in one place on all |
| Dialogs, menus, messages, notices | They look the same. Dialogs are in the middle of the window, messages and notices on the page they are about |

### L to XL

| Changes | Why |
|---|---|
| The list pane is 540 instead of 412, and holds four tiles across | The page has room to spare beside its 720 column |

Everything else stays. The page's column stays 720, because a line much longer than 70 characters is slower to read.

| Name | Value | Where | Label |
|---|---|---|---|
| `listPane` | 412 | list pane at L | Fixed |
| `wideListPane` | 540 | list pane at XL | Fixed |
| `paneGap` | 24 | between the panes. Material's spacer | Fixed |
| `paneMargin` | 16 | panes to the window's start, end and bottom edge | Fixed |
| `paneTopMargin` | 8 | panes to the title or status bar. Not recorded | Default |
| `columnBesideList` | 720 | the page's column at L and XL, at most | Fixed |
| `columnOnePane` | 924 | the page's column at S and M, at most | Default |
| `columnSide` | 24 | the column to the pane's sides, at least, while that leaves it `columnMin` | Fixed |
| `columnMin` | 360 | a pane too narrow for this and 24 at both sides: the column fills it, 16 at the sides | Default |
| `pageMargin` | 16 | the page to the window's sides at S and M | Fixed |

**The window's edge** is where the system leaves off: a distance to it starts inside the system bars, a camera cutout and a desktop
window's title bar. What scrolls goes on behind the bar at the bottom, and ends above it. **Fixed.**

## Where each element sits

| Element | S | M | L and XL | Label |
|---|---|---|---|---|
| The list | the whole window | the whole window, in columns of at least 360 | a card at the start | Fixed |
| The list's title | start of its top bar, large, shrinks as the list scrolls | the same | large, stays put | Fixed |
| The list's actions | end of its top bar, icon buttons only. Settings is the last | the same | the same, in the list pane | Fixed |
| Search, where there is one (`components.md`) | a field that is always there, first under the top bar. It scrolls away with what it searches | the same | the same | Default |
| The main button of the list | floats at the bottom end of the window, 16 from both edges, over a fade | the same | bottom end of the list pane while a page is open. In the empty page pane while none is, 24 under the text in its middle | Fixed |
| Other buttons for the whole list | over the main button, 12 apart, all as wide as the widest | the same | bottom end of the list pane | Default |
| A page (detail, settings, a form) | covers the list | covers the list, its column at most 924 | the page pane, its column at most 720, centered | Fixed |
| The page's title | start of its top bar after the back arrow, large, shrinks as the page scrolls | the same | start of the column, large, stays put | Fixed |
| Back arrow | on every page, at the start of its bar. The list has none | the same | only with a page to go back to inside the pane | Fixed |
| A button that closes a page (X) | never | never | never: Back and selecting something else do | Fixed |
| The page's actions | end of its top bar, icon buttons only: the one used most, then "more" with the rest. Renaming and deleting are always in "more". With no other action there is only one of the two | the same | the same, ending with the column | Fixed |
| The page's action buttons (Save, Discard, Create, Continue, Cancel) | float at the bottom end of the column, 16 from the bottom, over a fade | the same | the same | Fixed |
| Notices and messages that stay | first on the page they are about, in the column. About one section: under its heading, over its rows. In a sheet or popup: under its title | the same | the same, in the pane they are about. One that belongs to no page shows on the list | Fixed |
| Messages that go by themselves | bottom, 16 from the edges, above the floating buttons | the same, at most 600 wide, centered | over the page they are about. One that belongs to no page shows on the list | Fixed |
| Longer tasks over a page (progress, a picker, a changelog) | bottom sheet that stops 24 below the status or title bar | bottom sheet that stops 56 below it | popup, centered in the window | Fixed |
| Questions and single values | dialog, centered in the window | the same | the same, across both panes | Fixed |
| Menus | at the button, or at the pointer for a right-click or long-press | the same | the same | Fixed |
| Badges | on the top end corner of an icon | the same | the same | Fixed |
| Empty list | title and text in the middle between the top bar and the main button | the same | list pane: the title only. Page pane: the text in its middle, the main button 24 under it | Fixed |
| No page open, list not empty | | | page pane: a short line in its middle, the main button 24 under it | Fixed |

- **Which page is open at L.** None at first. **Default.**
- **Whole-app settings are a page like any other.** At L they open in the page pane, and no row is selected. Selecting what is open
  already changes nothing. **Fixed.**
- **A page that belongs to another** (one category of the settings, the second step of a form) opens over it, and gets the back
  arrow at every size. Back goes to the one it belongs to. **Fixed.**
- **Any other page opened while one is open** (the settings, a new thing): at L and XL it takes the place of the open one, without a back
  arrow, so the list is always one Back away. At S and M it opens over it, and Back goes to the one before. Only a thing
  that is in the list already, opened from another one's page, takes that one's place at every size. **Fixed.**
- **A thing that is deleted** takes its page with it: at L and XL the page pane is empty then. Undo brings the thing back, and
  opens its page again if it was open and nothing else has been opened since. **Default.**
- **Where things scroll to.** A page opens at its top. The list keeps its place, also after Back, and doesn't follow a row that is new or
  moves. Only a list that is at its top stays there, so a new first row shows. **Default.**
- **Never a third pane.** Beside a list it would leave the page narrower than its 720. **Fixed.**
- **A new desktop window** opens 1280 x 800, centered, where the platform allows it: room for two panes. **Default.**

### A page's top bar

| Name | Value | Where | Why |
|---|---|---|---|
| `topBar` | 64 | height, one at every scroll position | the arrow and the actions don't move as the title shrinks |
| `titleCollapse` | 56 | the title goes from Headline Large to Title Large over this much scrolling, at S and M | not recorded |

- The list's bar starts and ends 4 from the window's or the pane's edges, as Material's does. A title without a back arrow starts
  16 in, over the rows' icons.
- A page's bar goes with its column. At S and M it starts and ends 12 outside the column, which is 4 from the window's edges until
  the column stops growing. At L and XL its title starts 4 inside the column. With a back arrow the arrow itself starts there, and the
  title comes after its touch area of 48 and a gap of 8.
- A title too long for the bar ends in an ellipsis. **Fixed.** One the user wrote can be read in full where they write it. **Default.**
- **Under the bar** rows, tiles and a search start 8 down, and text 24. A section title and a notice bring their own space. **Default.**
- The bar is `surface`. At S and M it turns to `surfaceContainer` along with the shrinking title.
- The bar belongs to its page and slides with it. Bars of all pages have one height and place.
- Text at 200 % may make it taller, and then it gets lower as the title shrinks.

### Floating buttons

| Name | Value | Where | Why |
|---|---|---|---|
| `buttonFade` | 40 | what scrolls fades out over this height above the action buttons of a page, or of a sheet that fills its height | as tall as the buttons are. The text never runs into a button, and shows there is more |
| `mainButtonFade` | 56 | the same above the main button of a list, and in sheets and dialogs as tall as their contents | as tall as the main button is |
| `actionRoom` | 104 | the end of a page that can have action buttons stays free, with or without them | the fade (40), a button with its touch area (48) and the 16 under it, so nothing moves as they come |
| `buttonMargin` | 16 | under the buttons of a page or sheet, and over them where the contents end above them | what Material leaves around a floating button |
| `buttonGap` | 8 | between two buttons in a row | not recorded |
| `floatsFrom` | 320 | the lowest page the buttons float over. In a lower one they come after its last item | lower, the bar, the buttons and the fade leave less than one setting to read. Default |
| `pageEnd` | 32 | under the last item of a page or list without floating buttons | not recorded |

- The fade is one gradient in the color of the page, 16 taller than its value: clear that far above the buttons, 94 % at 0.7 of its height,
  and solid from 16 below the buttons' upper edge.
- **Action buttons bring their fade with them.** The two come and go as one, over `actionFading` (`interaction.md`). Without them the page
  shows down to its bottom edge, and only its last item ends above `actionRoom`. **Fixed.**
- A list with a main button has its fade all the time. **Fixed.**
- The end of the page scrolls clear of the fade. Measure the buttons instead of assuming a height, so large text
  keeps it. The same goes for what gets keyboard focus: it scrolls clear of the fade.
- A message that stands over the page counts too: while it shows, the page's end and what gets the focus scroll clear of it.
  **Default.**
- The on-screen keyboard makes the page smaller and never covers it: the page ends above it, buttons and messages stand 16 over it,
  and the field being typed in scrolls into view. **Fixed.**
- In a page less than `floatsFrom` tall (a phone on its side with the keyboard open) the buttons don't float: they come after the last item and
  scroll with it, 16 over and under, without a fade and without `actionRoom`. Floating, they and their fade would cover the field being typed in.
  Where the only field is a search at the top, they and the fade may go until the keyboard closes. **Default.**
- Sheets and dialogs as tall as their contents fade over 56 or a quarter of the scrolling part, whichever is less, and
  only while there is more to scroll to.

## Which edges line up

**Fixed**, all of them. An edge is what shows, not a touch area.

| Edge | Lines up with |
|---|---|
| Title of a page at L and XL, or the back arrow before it | the section titles, 4 inside the column |
| Last icon in the page's top bar at L and XL | as far inside the column's other end, by the icon itself |
| A row's "more" button | the last button of the list's top bar |
| A list title without a back arrow | the rows' icons, 16 from the edge |
| The page's buttons | the column's end, not the window's |
| Title of a sheet | 24 from the edge. Text under it too. Cards in it stand 16 from the edge |
| Title and contents of a popup or dialog | both 24 from the edge |
| Text of the settings in one group | all wrap at one line, 24 before the widest control in the group |
| Labels of a card's buttons | 28 from the card's end, beside the text or under it |
| Tiles in a line | one height, also where one name takes two lines |

## Settings over one full-window content

For an app without a list, whose window is one thing that must stay in sight: a web page, a video, a drawing. Its
settings open over it, with their categories as the list.

| Window | Settings are | Categories |
|---|---|---|
| S, or shorter than 480 | the whole window. The column is at most 924 | a page of their own, then one category at a time with a back arrow |
| 600 to 1199, 480 or taller | a popup, 720 x 480 | the same |
| from 1200, 480 or taller | a popup, 1040 x 720, 16 around and 24 between two cards | 328 wide at the start, the category beside them |

- **Fixed:** the split at 1200. The popup of two panes takes 1040 and 56 on both sides, 1152, so filling the screen
  makes no difference.
- **Default:** the sizes. One size for every category, so the popup never jumps. At least 56 of the content shows around it,
  so the window stays recognizable, with somewhere to select to close the popup.
- **Closing (Fixed):** filling the window, with the back arrow. A popup, with an X at the end of its title, with Esc, or by
  selecting outside it.
- Beside a category's settings the categories are separate cards, 8 apart, each with corners of 20 all around (`components.md`, "Options").
- The selected category is `primaryContainer` with a bold title. The first is selected at first.

## Resizing

**Fixed.** A window changes size while things are open.

- Everything the user did survives: the page that is open, how far it is scrolled, what is typed or searched for, an open dialog,
  sheet or menu and what is chosen in it, a message, a running task. Only a menu at the pointer closes, as its place is gone.
- A sheet becomes a popup in the same state, and back.
- From two panes to one, an open page covers the list. Without one, the list shows.
- From one pane to two, a page that was opened over another stays over it, with its back arrow.

## Not covered

No rule has been decided for these. Use `../SKILL.md`, "When nothing here fits", and tell the person asking.

- Several top-level places (a navigation bar, a rail, tabs of a window).
- Choosing several things in a list to do something with all of them. A long-press is taken: it opens the menu.
- A page without a list at 1200 and wider that isn't settings over content.
- Charts, tables, media controls, maps, and anything drawn with a pen.
