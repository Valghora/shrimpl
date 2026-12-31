# Components: which one, and how it looks

Sizes in dp. The labels are explained in `../SKILL.md`. Material 3's current components, unless a row says otherwise. Never
one that Material marks as replaced (segmented buttons, for example: use [options](#options)).

Contents: [Which component](#which-component) · [Which kind of message](#which-kind-of-message) · [Rows and tiles](#rows-and-tiles) ·
[Settings](#settings) · [Options](#options) · [Text fields and search](#text-fields-and-search) · [Buttons](#buttons) ·
[Sheets, popups and dialogs](#sheets-popups-and-dialogs) · [Menus](#menus) · [Notices and messages](#notices-and-messages) ·
[Badges and status buttons](#badges-and-status-buttons) · [Progress](#progress) · [Choices of pictures](#choices-of-pictures) ·
[Empty states](#empty-states)

## Which component

| The user | Use | Not | Label |
|---|---|---|---|
| looks through their things | rows. Tiles as an option where the picture tells them apart | cards with borders, dividers between rows | Default |
| opens a thing, settings or a form | a page: over the list at S and M, beside it at L and XL | a dialog, a new window | Fixed |
| turns something on or off, at once | a setting with a switch | a checkbox | Fixed |
| picks one of a few known values | a setting with a menu | radio buttons in a dialog | Fixed |
| picks one of two to five options that decide what the page or the task is | option cards, one above the other ([Options](#options)) | a setting with a menu, a group of settings, radio buttons | Fixed |
| picks one of two to five short words that change what is under them | option buttons, side by side ([Options](#options)) | tabs, segmented buttons, a connected button group | Fixed |
| picks one of several pictures | a grid of choices with a ring | a menu | Fixed |
| picks several of many | one-line items, 56 tall, with a picture of 32 and a checkbox at the end. "Select all" is one of its own, 12 over them | switches | Default |
| types a value, or a few that belong together | a setting that opens a dialog | a field in the page | Default |
| types the one thing a page is for (an address, a search, a note's text) | a field on the page | a dialog | Fixed |
| names a thing | "Rename" in its menu, which opens a dialog. Until then its name comes from what is in it (a first line, a site's title), one line of it with an ellipsis, else it is "Untitled" and the thing: "Untitled note". The dialog's field holds that name, but is empty for an untitled one, and Okay without a change changes nothing | a field in the top bar, a question before there is anything to name | Default |
| does something to one thing | its menu. The most likely action may be a button on the row | a bar of buttons under the thing | Fixed |
| does the one thing a page is for | the main button | an icon alone, a button in the top bar | Fixed |
| works through a list, a picker or a task over a page | a bottom sheet with one pane, a popup with two | a page, a dialog | Fixed |
| is asked before something that can't be undone | a dialog | a message | Fixed |
| is told what just happened | a message | a dialog, a system toast | Fixed |
| is told what holds for as long as they are here | a notice | a message, a badge on the title | Fixed |

## Which kind of message

**Fixed.** What happened decides what shows. "Stays" is until Dismiss.

| What happened | What shows | How long |
|---|---|---|
| Something worked | Success message | 4 seconds |
| Something worked and can be undone or opened | Success message with Undo, or a verb such as Open | 10 seconds |
| Something worked and leaves the user something to do | Success message | stays |
| Something is good to know | Info message | 4 seconds |
| Something is good to know, with a way to act | Info message with that action, a verb | 10 seconds |
| Something the user entered is wrong, and the page marks where | Error message | 4 seconds |
| Something failed otherwise | Error message | stays |
| A tip, once | Info message | stays |
| Something holds as long as this page or app is as it is | Notice: Info, Caution or Update | until it no longer holds, or Dismiss |
| Something is about to happen that can't be undone | Dialog with a verb and Cancel | until answered |
| An offer | Dialog with a verb and "Not now" | until answered |
| A task has steps, or goes over several things | Its own sheet or popup ("Progress") | until done |
| The app isn't on screen | System notification | the system's |

- **Where it shows follows from how long.** If it stays until the user acts, it is at the top: of the page, or under the heading of the
  section it is about. If it goes by itself, it is at the bottom. The same at every size (`layout.md`, "Where each element sits").
- What the screen shows by itself (a switch that moves, a row that goes, a new name) needs no message, unless it offers Undo. **Default.**
- What can be undone asks nothing first. What can't be undone asks.
- If the app itself can hold on to what goes for 10 seconds, it does, and offers Undo instead of asking. It asks where it
  can't: the system does it, or it goes from other devices or for other people too.
- A message that goes after 4 seconds has no button. One that stays has Dismiss.
- What worked needn't be cleared away by hand. What failed must not be missed.
- Every time is longer where the user asked the system for more time to read or act.
- Never a system toast. It can't stand in for a notification either: Android drops a toast from an app that isn't on screen and may
  not post notifications. What such an app has to say waits, and shows once it is back on screen.

## Rows and tiles

**A row** (Default, except what is marked in `size-shape-type.md`):

```text
|16|  picture 48  |16|  Name, Title Medium                 |16| [status 48x32] |16| (:) 48 |4|
                        second line, Body Medium
```

Without a status button the text ends 16 before "more".

- At least 72 tall, 10 over and under the picture or the text. No background, no line between rows.
- Hover, press and selection show as a pill, 4 in from both sides of the list, or of its column at M. In a row taller than
  72 its corners stay 36.
- The picture, the text, the status button and "more" stand in the middle of its height. Rows have no gap between them, and the list has no
  margin of its own: 4 is all there is beside a pill.
- **The open row** at L and XL has a pill of `primaryContainer`, a bold name, and everything on it in `onPrimaryContainer`. **Fixed.**
- A name the user gave wraps. It isn't cut off.
- A picture only where the thing has one of its own (an icon, a photo), never the same one on every row. Without one the text
  starts where the picture would, 16 from the edge, under the list's title, and the list has no tiles and no button for them.
- Status is never written on a row. The status button shows it, and screen readers hear it.
- A second line where it helps to tell rows apart (a date, a first line of text). As a setting's description: Body
  Medium, `onSurfaceVariant`, 2 under the name. One line, then an ellipsis, as rows are to be scanned.
- At its end at most one status button, then the "more" button.
- Rows go in name order, unless the app's things have a better one. Things that aren't there now come last, under a label
  (Label Large, `onSurfaceVariant`, 20 in, 16 over, 4 under).
- Several columns at M: at least 360 each, 8 apart, filled across and then down. Rows beside each other start at one line, each as tall as its
  own contents. One alone takes one column.
- Very many: the same rows. The app adds no scrollbar and no letters to jump by.
- The menu is the same on every row, the open one's too.

**A tile** (Default):

- A card of `surfaceContainer` with corners of 20. The picture, 56, over the name, Body Medium, both centered.
- 16 over and under, 8 at the sides, 8 between picture and name, 8 between tiles, 12 to the list's sides.
- No "more" button and no status button: a badge shows the status, right-click or long-press opens the menu.
- Rows or tiles is one icon button in the list's top bar. The choice is kept.

**Selecting** a row or tile opens the thing. A menu opens with "more", a right-click or a long-press, the same one each time.

## Settings

**Fixed.** A settings page is titled groups of items in the page's column.

```text
(icon) General                          section title: Title Medium, primary; 24 over it, 12 under, 4 in
.-----------------------------------.
| Name                            > |   Title Medium; at least 72 tall; 20 at the sides, 14 over and under
| Kitchen                           |   description or value: Body Medium, onSurfaceVariant
'-----------------------------------'   3 between items, corners 20 outside and 4 where they meet
.-----------------------------------.
| Sync                        [ o ] |
| Keeps your notes the same on ...  |   the text of all items wraps 24 before the widest control
'-----------------------------------'
```

| Item | At its end | Selecting it | Description |
|---|---|---|---|
| Switch | a switch: a check on its thumb when on, in `primary`, an X when off | anywhere on the item flips it | what it does when on, always the same |
| Choice | the value (Body Large, at most 160 wide), 8, an arrow down | opens a menu under the value, with a check at the selected one | what the selected value does |
| Text value | a chevron | opens a dialog with the field | the value, or "None" |
| Page | a chevron | opens the page | what is there, if the title doesn't say |
| Color, picture | a swatch of 32 or the picture, in place of the chevron | opens its picker | the value, if it has a name |
| Status with a way to act | a pill, 40 tall, 24 at its sides, in the status's badge colors, one word without an icon: what it does ("Check", "Update", "Retry"), or "Success" where all is done. As wide as its widest label, so nothing jumps | the button acts, not the item | the state in words, in the status's color for surfaces, unless the button says it ("Success"). While the button works: what it does ("Checking…"), and a spinner in place of the word, in the colors of Info, or of Update while an update is loaded |

- Everything applies at once, and needs no Save.
- A page whose changes start something bigger (a build, an upload) may gather them. Then Discard and Save float at its bottom end while
  there is something to save. After Save the page stays open. Discard drops the changes without asking, and so does leaving the page,
  by Back or by opening another. Both say "Changes discarded", with Undo. **Default.**
- A setting that depends on another always shows. While it can't be used it is at 38 %, and its description says what to
  change: "Turn on Sync to use this". **Fixed.**
- Nothing is collapsed, and there are no nested groups. The exception is a list where several of many are picked and what happens to them differs: it may
  have folded categories, each an item with a chevron at the start, its number of things, what happens to them, and a checkbox for all of them. A page that is too long gets categories, each a page of its own.
  They are items with an icon of 24 in `primary` before the title, and a chevron. Beside their settings they are separate cards
  ([Options](#options)). **Default.**
- A value that is wrong stays, with the error under the description, in Body Medium and the Error color for surfaces. A status button's
  failure is its description, without a message. A value that couldn't be kept goes back to the old one, with
  an Error message that stays. So does anything else that shows before it is done, such as a new name or a row that went. **Fixed.**
- Section icons are decoration. **Fixed.**
- A setting has no menu, so a right-click and a long-press on it do nothing. **Default.**
- This button is Success where all is as it should be (up to date, allowed), Update where a newer version of the app is there, and Info only
  while nothing is known or asked for yet (not checked, not requested). **Fixed.**

## Options

**Fixed.** Two to five things of which the user picks one, all in view. Each stands on its own: **every option has the same corners all
around, selected or not,** and 8 between it and the next. They are never joined like the items of a group, because a selected item in a
group has the corners of its place there, which cut into its color.

```text
.-----------------------------------.
| (icon)  Notebook                v |   selected: primaryContainer, name bold, a check at its end
|         Pages in an order         |
'-----------------------------------'   8 between options, corners 20 on every card
.-----------------------------------.
| (icon)  Board                     |   not selected: the color of an item, the check's place left empty
|         Cards you can move        |
'-----------------------------------'

(  Day  ) (  Week  ) (  Month  )        side by side: pills, 48 tall, as wide as each other, 8 apart
```

| What | Option cards | Option buttons |
|---|---|---|
| For | options that need an icon or a line to tell them apart | one short word each |
| Corners | `Item` | `Pill` |
| Contents | those of a setting: an icon of 24 in `primary`, 16, the name in Title Medium, what it does in Body Medium. At least 72 tall | the word in Label Large, in the middle |
| Selected | `color.md`, "Selection" | the same |
| Heard as | a radio button in a group | the same |
| Place | right under the title of the page, sheet or popup, 8 down, without a title of their own | over what they change, as wide as it |

- **Options that act at once** (the steps of a task: "Back up" or "Restore") are the same cards, but none is ever selected. Each is a
  button, with a chevron at its end if it opens another step.
- **Categories beside their settings** (`layout.md`, "Settings over one full-window content") are separate cards as well, 8 apart, however many there
  are, as one of them is always selected. They are items with an icon and a title. The selected one has no check: what shows beside it says
  which it is. Where they only open pages, with a chevron, none is selected and they stay a joined group.
- **One option alone isn't shown.** There is nothing to pick.
- **Not options:** a value of a setting (a menu), pictures ("Choices of pictures"), things to check off, and settings. The items of those
  groups stay joined.

## Text fields and search

| What | Value | Label |
|---|---|---|
| Shape, height | a pill, 56, one line. A longer text scrolls sideways in it | Fixed |
| Fill | `surfaceContainer` on a page, `surfaceContainerHighest` in a dialog, no line under it | Fixed |
| Edge | 2, in `primary` while typing, in the Error color when wrong | Fixed |
| Label | inside, moves up when the field is used (Material's filled field) | Fixed |
| Help or error | under the field, 8 down and 16 in, Body Small | Fixed |
| A button that belongs to it (search, add, reset) | round, tonal, 56, 8 after the field, off while there is nothing to do | Fixed |
| The keyboard's action key | does what that button does. In a search, which finds without it, it only closes the on-screen keyboard | Fixed |

- **Who has a search:** settings that are split into categories. One page of settings has none. For a list the project decides, and
  the list shows it only while there is something in it. **Default.**
- **Search** is always there, never opened by an icon: 8 under the top bar, 16 above what it searches, as wide as the column
  together with its button. A list's is as wide as the list, 16 from its sides. It finds as the user types. Its button is a magnifier that is off while the field is empty, then an X
  that clears it. What it finds looks and works as it does where it is, under the title of its group if it has one. Its label is "Search", its
  button is "Search" and then "Clear", also in the tooltip, which names no key. **Default.**
- **Nothing found** is one line in place of the results, which screen readers hear: "No settings found", in Body Large and
  `onSurfaceVariant`, 4 inside the column (in a list 16 from its sides), 24 under the search. It has no button of its own. The main button
  stays. **Default.**
- Making a new thing ends a search, so that the list shows it. An open page stays while a search hides its row. **Default.**
- A long text the user writes (a note, a message) is no pill. It has no fill and no edge: the page is the field, in Body
  Large, 4 inside the page's column and 24 under the top bar, as other text there. A click under
  the text goes to its end. What scrolls into view is the line being written, and the cursor is the mark that it has the focus. While it is empty a hint stands in it, in
  `onSurfaceVariant`, which is also the name screen readers hear. **Default.**

**Writing that is a thing of its own** (a note, a message). **Default:**

- It is kept as they write, without a Save.
- If it can't be kept, the text stays and one Error message that stays says so. The message stands still while every further change tries
  again, and goes once that works. Dismissed, it doesn't come back for the same failure. Leaving asks nothing: the app holds on to the
  text and keeps trying, and the message goes with the user, as the app's.
- A new one is in the list at once, and selected there at L and XL. If its page closes, or another takes its place, before it has a name or
  any text but spaces, it goes, and nothing is said. The same when it is deleted then. While such a one is open, "New" changes nothing.
- One that was written in before never goes by itself. With its text removed it stays, as "Untitled note".
- Its name in the list and in the top bar follows the text at once. Its place among the rows changes only when its page closes or another opens.

## Buttons

| Button | Looks | Where | Label |
|---|---|---|---|
| Main button of a list | filled, 56 tall, an icon and a verb, or "New" and the thing, shadow 3 | floats at the bottom end of the list | Fixed |
| Another floating button for the whole list | the same in `secondaryContainer` | above the main button, 12 apart, all as wide as the widest | Fixed |
| Action button of a page (Save, Create, Continue) | filled, 40 tall as in a sheet, an icon and a verb, 16 before the icon and 24 after the label, shadow 3 | floats at the bottom end of the page | Fixed |
| The way out beside an action button (Discard, Cancel) | a text button, 40 tall, Material's 12 at its sides | before the action button, 8 apart. Alone, it stands where the action button would | Fixed |
| The one that carries on in a sheet | filled, Material's 40 tall, verb only | last in the sheet's row | Fixed |
| All others in a sheet, and all in popups, dialogs and cards | text buttons | before it, or in a row at the end | Fixed |
| Beside a field | round and tonal | | Fixed |
| Icon alone | no container, 24 in a touch area of 48 | top bars, rows | Fixed |

- **The one that carries on is last**, at the end. Cancel, Dismiss, Discard, Done come before it. **Fixed.**
- One main or action button to a page at a time, besides the way out. As a form moves on, it changes its label and stays in place. **Fixed.**
- No outlined and no elevated buttons. **Fixed.**
- In a sheet, popup or dialog, a button that can't do anything yet is off (38 %). On a page it isn't there until it can: Save
  shows with the first change. **Default.**
- Okay stays on in a dialog that edits a setting: a wrong value is kept, and its error shows under the setting. It is off only where
  there is nothing to show the error on, such as a password that is too short. **Default.**
- Action buttons fade in and out where they stand, with the fade under them, and nothing else moves for them. A button that is
  fading out can't be selected any more, and the keyboard focus stays on the page. **Fixed.**

## Sheets, popups and dialogs

| | Bottom sheet | Popup | Dialog |
|---|---|---|---|
| Used | with one pane, or under 480 tall | with two panes | questions and single values, at every size |
| Width | the window's, at most 640 | 720 for lists and settings, 480 for a few short lines | at most 560. One that edits a value is always 560, or 24 from the window's sides where that is less |
| Height | as tall as its contents. One that fills (a long list, a changelog) stops 24 below the status or title bar, 56 below it from 600 wide, and right at it under 480 tall | as tall as its contents, at most 800, at least 56 from every side of the window | as tall as its contents |
| Color, corners | `surfaceContainer`, 28 | the same | `surfaceContainerHigh`, 28 |
| Title | Title Large, 24 in, 12 under it | Headline Small, 24 in and 24 from the top, 16 under it | Material's: Headline Small, 24 in, 16 under it. One that edits has the setting's name, or the words of the menu item that opened it |
| Contents | text 24 from the sides, cards and rows 16 | 24 from the sides | 24 from the sides |
| Buttons | the last filled, 24 from the end, 16 over and under | text buttons, 24 from the end, 16 over and 24 under | text buttons, Material's: 24 from the end, over and under |
| Closes with | a swipe, Back, Esc, selecting outside, its button | Back, Esc, selecting outside, its button | the same |
| Opens with | nothing typed in, no on-screen keyboard | the same | the same. The field has the value, and its label is the title's words |

| Name | Value | Where |
|---|---|---|
| `sheetTopGap` | 56 | above a full sheet, from 600 wide and 480 tall |
| `sheetTopGapSmall` | 24 | above a full sheet under 600 wide, from 480 tall. Under 480 tall there is no gap. **Fixed** |
| `sheetMax` | 640 | a sheet's width |
| `popupWidth` | 720 | a popup with lists or settings: the page column's own width |
| `smallPopupWidth` | 480 | a popup with a few short lines, where 720 would be mostly empty |
| `popupMaxHeight` | 800 | a popup's height |
| `popupMargin` | 56 | the least space around a popup, so the window stays recognizable and there is somewhere to select to close it |
| `dialogWidth` | 560 | Material's widest dialog |
| `dialogMargin` | 24 | beside a dialog in a narrow window |

- **The same thing in both.** A sheet and the popup that stands in for it have the same title, contents, steps and buttons. **Fixed.**
- **A sheet opens fully**, with a drag handle and no half-open stop. **Fixed.**
- **A short sheet of settings that apply at once** opens as tall as they are and can be dragged taller, up to the same
  gap below the status or title bar as a full sheet. Its contents end at the window's end at both heights. **Fixed.**
- **Whatever asks something has Cancel**, though a swipe closes it too. **Fixed.**
- **A question with two answers that both count** (Allow or Disallow) has Cancel at the start, its word in line with the text, and the two
  answers at the end, the one that carries on last. Cancel, like closing it, gives no answer, so it is asked again. Where the three don't
  fit on a line, they are under each other at the end, Cancel at the bottom. **Fixed.**
- **While a task runs, only Cancel ends it.** A swipe, Back, Esc and selecting outside do nothing. **Fixed.**
- **One height for all steps** of one task, so nothing jumps under the pointer. Only the end of the task may change it, and that
  eases. **Default.**
- **Steps slide** inside the sheet or popup as pages do. A step after the first has a back arrow before its title, 8 between. **Default.**
- **Parts of a dialog's contents are 16 apart.** 8 only between a text and its own checkbox or field. **Fixed.**
- **The contents scroll** between title and buttons, which stay, and fade out over the buttons (`layout.md`, "Floating buttons"). **Fixed.**

A dialog's question: the title asks it with the thing's name, however long, and a verb ("Remove Kitchen from all devices?"), the text says what is lost and
what isn't, a checkbox may offer one choice (the row 48 tall and 8 under the text, 12 between box and words, the whole row selects it), then
Cancel and the verb. The verb is a plain text button, not red.

## Lists the user changes

**A list the user adds to, takes from or puts in order isn't a group:** every row has an item's 20 on all its corners, whatever its place, and stands
4 from the next. A row then keeps its shape as others come, go and move. This holds in a dialog as on a page. What only shows things, or offers them to pick, stays a group
(`size-shape-type.md`, "Shape"). **Fixed.**

**An X at a row's end takes it out,** at once, with a tooltip and a spoken name that say what it does to which row. The focus goes to the next
row's X. **Default.**

### Lists the user puts in order

All rows here are **Derived**, from the first such list.

- **A handle at the row's start** (six dots, 24, `onSurfaceVariant`, a target of 48) drags the row. The rest of the row scrolls, so nothing is
  moved by accident.
- **While it is dragged** the row is `surfaceContainerHighest` and lifted by 4; a dashed outline of 1 in
  `outline` shows the place it would take, and the others slide out of its way with the usual spring (200 ms in Android Views). Near an edge the page scrolls along.
- **Selecting the handle opens a menu** with Move up and Move down, each only where the row can go, then "Move to" and each submenu's name. A drag is never the
  only way. A screen reader hears the row's place ("2 of 5").
- **What has to stay** has a lock in the X's place, in `onSurfaceVariant`, with a tooltip and a spoken name that say so. (The owner's.)
- **Add** (a plus icon) is the page's main button. It opens a page with everything the list can have, under headers: a plus adds it, and a
  check shows that it is there. (The owner's.)
- **Reset** is a text button beside the main button, off while nothing is changed. It doesn't ask. On a page that also has Discard and Save it is
  an icon in the top bar, before the gear, and the buttons are Discard, Add (tonal) and Save, together at the end at every size. (The owner's.)
- **A submenu** is a row with its name, how many items it has and a chevron, and opens as a page of its own. While a row that is dragged is over its middle half
  it is `primaryContainer` with an outline of 2 in `primary`, and takes the row. Submenus don't go in submenus. (A page of its own is the owner's.)
- **Rows are 56 tall** and hold an icon and a name, and at most one line about it. A separator is a line in a row as tall as the others, 120 long from where the icons start, never across the row (the owner's).
- **Settings of the whole list,** not of one row, are behind a gear at the end of the title. (The owner's.)

## Menus

| What | Value | Label |
|---|---|---|
| Color, corners, shadow | `surfaceContainerHigh`, 16, 8 | Fixed |
| Items | 48 tall, Label Large in `onSurface`, 18 from the menu's sides. Highlight with corners of 12, 6 in from the sides | Fixed |
| Width | as the longest item, 112 to 280 | Default |
| Order | what the thing needs now first, then open, change, anything else (rebuild, share), and what removes it last | Fixed |
| Divider | only in a menu over content, above what belongs to the app and not to the thing under the pointer (Settings), and only from three items on. In a menu whose order the user sets, where the user puts one. `outlineVariant`, 1, 12 in from the menu's sides, so it never reaches the edge | Default |
| Place | under its button, on the side where Material finds room. At the pointer or finger for a right-click or long-press | Fixed |

**A submenu** opens by the input in use: a finger gets its items in the place of the menu's, under a back arrow with its name; a mouse resting on it or a keyboard opens it
beside the menu, which grows by it: one shape with one shadow, no line or gap where they meet, and there an inner corner as round as the menu's own. **Fixed** (the owner's).

**A row of buttons in a menu** is for a few actions that belong together, such as back, forward and reload: 40 tall, 8 apart, as wide as each other, with icons
alone, `primaryContainer`, or `surfaceContainerHighest` on `surfaceContainer` where the user wants them gray. One that can't be used stays, off, so the others keep their place. **Derived.**

An action that can't be used now isn't in the menu. On the thing's own page neither is the one that opens that page. **Default.**

## Notices and messages

One card for both (`StatusCard` in `../assets/compose/DesignComponents.kt`). **Fixed.**

```text
one line, a pill             ( (i)  Backed up                              Open  )     label ends 28 from the end
two lines, one button        ( (i)  A text of two lines beside its one           )
                             (      button is fine                         Open  )
longer, or two buttons       ( (i)  Version 2 is available                       )
                             (                          Dismiss        Update    )     40 between labels, 48 with two panes
```

| Name | Value | Where |
|---|---|---|
| `cardSide` | 16 | before the icon, and after a text without a button |
| `cardGap` | 12 | icon to text, and text to a button beside it |
| `cardVertical` | 12 | over and under the text, and around the labels of buttons under it |
| `cardButtonsEnd` | 16 | a button to the card's end. With the 12 inside the button its label ends 28 in, where the corner begins to curve |
| `cardButtonGap` | 16 | between two buttons with one pane: 40 between the labels |
| `cardButtonGapTwoPanes` | 24 | the same with two panes: 48 |
| `messageWidth` | 600 | a message's width, at most. A longer line is slow to read across |
| `messageMargin` | 16 | a message to the edges of the window, or of its pane, and to the buttons under it |

- One button stands beside a text of at most two lines. One button of a longer text, and two of any, stand under it.
- Buttons that don't fit beside each other stack, the one that acts first.
- Paragraphs in a notice are 8 apart. Text is Body Medium, buttons Label Large. Only the icon has the status's color (`color.md`).
- **A notice** is the first thing on its page, or under the heading of the section it is about, as wide as the column, 12 over and under. It
  has Dismiss, and stays away until what it says is new again.
- **A message that stays** takes a notice's place, over the notices that are there. The page scrolls to it once, as it comes.
- **A message that goes by itself** stands over the page at the bottom, above the floating buttons, centered, and covers no notice.
- One message at a time, wherever it shows: a new one replaces it, and the old one doesn't come back.
- **Over a page that isn't the app's own,** such as a website, every message is at the bottom, as the top is the site's.
- A message about a page goes with that page, an error too: the user saw it there. An error also goes as what failed is tried again.
- One whose page is gone (a deleted thing, changes dropped by leaving), or that never had
  one, belongs to the app: it shows on the page in front at S and M, and on the list at L and XL, and stays when another page opens.
- All of them can be swiped away to either side, which selects none of their buttons. Only a card that asks something can't (a bar with
  Cancel and a verb over the content).
- Two buttons: Dismiss first, the one that acts last.

## Badges and status buttons

- **A badge** says that a thing needs something: round, 28 with a ring of 2 in the color behind it, a symbol of 16, on the top end
  corner of the picture, 7 over it. **Fixed.**
- **A row's status button** is the same on a row: a pill, 48 x 32, icon 18, in the badge's colors. Selecting it does what is needed. **Fixed.**
- Both show the same symbol for the same state, and the thing's menu has that action first. **Fixed.**
- Only one state at a time shows. Decide which goes first, and write it down. **Fixed.**
- Not for counts, news or "unread": this standard has no rule for those.

## Progress

| How long | Shows | Label |
|---|---|---|
| under about half a second | nothing: a list or page stays empty until it is there | Default |
| a control waits | a spinner of 18 with a line of 2 in the middle of the button, in place of its label and icon and in the label's color. The button keeps its size | Fixed |
| a picture or value loads | a spinner of 24 with a line of 3 in its place, which is kept, in `primary` | Fixed |
| a list or page loads for longer | the same spinner in the middle of its pane, heard as "Loading". After Try again it is in that button instead. The top bar is there from the start. While the list loads, the page pane beside it is empty and there is no main button | Default |
| a task with steps | a list of its steps, in a sheet or popup, or on the page | Fixed |
| a task over several things | a list of them, each with its own state, that stays until the end | Fixed |

A step is a mark of 24, 16, and its name in Body Large. Steps are 12 apart, and each shows for at least half a second.

| State | Mark | Name |
|---|---|---|
| waiting | an empty circle, its line 2 in `outline` | `onSurfaceVariant` |
| now | a spinner of 24 with a line of 3 | `onSurface` |
| done | Success icon in its color for surfaces | `onSurface` |
| failed | Error icon in its color for surfaces, the reason under the name in Body Medium | `onSurface` |

In a list of things, each is an item (picture 40, name, its state as the description) with the same marks at its end, but a
waiting one has no mark. The title says what is going on ("Updating notes…"), and in the end how it went ("All notes updated").

## Choices of pictures

**Fixed.** A picture of 56 in a ring of 72, its name 8 under it in Label Large, in a cell of at least 80. As many columns as fit and leave
no row short. Selected: the ring in `primary` with a line of 3, the name bold. The cell's own highlight has corners of 12.

## Empty states

**Fixed.** A title (Headline Small, `onSurface`) and one or two sentences (Body Large, `onSurfaceVariant`), centered, 24 apart, at least 32
from the sides. No picture. The title says what isn't there ("No notes yet"), the text what to do or what the app is for.

- At S and M both are in the middle of the space between the top bar and the main button, which stays where it always is.
- At L and XL the list pane has the title only. The page pane has the text, and the main button 24 under it. Title and text are
  each exactly in the middle of their pane, so they line up, and the button hangs below.
- With things in the list and none open, the page pane has one line in place of the text ("Select a note to open it") and the same button.
- While another page is open beside an empty list (the settings), the list pane has its title and the main button, and the text shows
  nowhere.
- What couldn't be loaded looks the same in its own pane: the title says what failed, the text what the user can do about it,
  and the main button is Try again. For a list that is as in an empty list at every size. For a page at L and XL title and text stand
  together in the middle of the page pane, the button 24 under them, and the list beside it stays as it is. **Default.**
- What doesn't fit, in a short window or with large text, scrolls.
