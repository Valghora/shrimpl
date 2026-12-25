# UI text and color

Rules for the text and colors of Shrimpl's screens. Settings wording is specified in
`docs/SHRIMPL_SPEC.md` R1.6; the accessibility skill covers labels and contrast.

## Text

- Settings descriptions (the text under a setting) end with a period when they are two or more
  sentences, or contain punctuation (a comma, hyphen, parentheses, a period; an apostrophe doesn't
  count); a single sentence without any goes without one.
- Other text (labels, titles, errors, messages, notifications, dialogs) has no ending period unless it
  is two or more sentences.
- Settings wording follows R1.6: a switch's label and description stay fixed (the description says
  what it does when on); a choice describes the selected value; descriptions start with a
  present-tense verb.
- All text says "select", not "tap" or "click", whatever the input: settings, notifications, hints
  and the change log alike. "Right-click" and "long-press" are the exception, as they name the
  gesture that opens a menu.
- Gestures that open a menu are "right-click" and "long-press", hyphenated as a verb and a noun: not
  "long press", "touch & hold" or "press and hold".
- A button that confirms says "Okay", never "OK", in Shrimpl and the template alike. Only dialogs have it.
  A card, a message or a notice, closes with "Dismiss", which comes before its other button, if any, as Cancel
  does in a dialog.
- A card says what happened in one line where it can: it leaves out the app's name, what its button says already
  and reasons the user can't do anything about.
- An offer the user can take up later is turned down with "Not now", never "Later" or "No thanks".
- What went wrong is a fixed sentence, such as "The signing key couldn't be saved", and Android's own message
  goes to the log. The failed install or uninstall of one app is the exception: it shows Android's reason, which
  Shrimpl can't know otherwise. The list of Update all and Fix all only says which apps failed.
- The key that signs web apps is the "signing key" everywhere, never the "certificate", which is a website's.
- Keep commas few: prefer two short sentences to one long one, and drop a clause before adding a
  third comma. This holds for the change log too, which Shrimpl shows after an update.

## Color

Info follows the Material theme (its secondary container). Caution, Error, Success and Update (blue,
Shrimpl's own updates) have fixed colors, one set for light themes and one for dark (`ui/common/Notice.kt`'s
`Tone`; `MessageHost` in web apps). None is harmonized with the wallpaper, except home badges and row
buttons under the Badge theme setting (R2.5).

| Where | Light theme | Dark theme |
|---|---|---|
| Card (a notice or a message): background | pastel | muted |
| Card: text | deep | pastel |
| Card: icon and buttons | deep | bright |
| Badge, status button, failed step: background | pastel | bright |
| Badge, status button, failed step: what is on it | deep | darkest |
| Status text on an ordinary surface | deep | pastel |

| Status | Pastel | Deep | Muted | Bright | Darkest |
|---|---|---|---|---|---|
| Caution | `#FFF1BF` | `#664A00` | `#3F2E04` | `#EEC061` | `#332300` |
| Error | `#FFDAD6` | `#8C1D18` | `#4C2521` | `#FFB4AA` | `#540002` |
| Success | `#D4F5DC` | `#0F5223` | `#1A361E` | `#94D699` | `#002D0E` |
| Update | `#D6E3FF` | `#0B3D7A` | `#20304C` | `#AAC7FF` | `#002551` |

In a dark theme a card is muted so that its width doesn't glare, and as dark as Info's; a badge or a button is
bright because it is small and has to be found. Everything on a card or a badge in these colors has
at least 7:1 contrast; Info has the contrast the theme gives it, which follows Android's contrast setting.

Each kind also has its own icon, whose shape or mark no other kind has, so it is told apart without its
color: Success a check in a circle, Error a cross in an octagon, Caution an exclamation mark in a triangle,
both with rounded corners, Info and Update an "i" in a circle.

## Which kind of message

What happened decides what shows, in Shrimpl and in web apps alike. "Stays" is until Dismiss.

| What happened | What shows | How long |
|---|---|---|
| Something worked | Success message | 4 seconds |
| Something worked and can be undone or opened | Success message with Undo, or a verb such as Open | 10 seconds |
| Something worked and leaves the user something to do | Success message | stays |
| Something is good to know | Info message | 4 seconds |
| Something is good to know, with a way to act | Info message with that action, a verb | 10 seconds |
| Something failed, and the screen shows where | Error message | 4 seconds |
| Something failed otherwise | Error message | stays |
| A tip, once | Info message | stays |
| Something holds as long as this page or app is as it is | Notice (R3.3), Info, Caution or Update; in a web app the pinned Info card (T5.13) | until it no longer holds, or Dismiss |
| Something is about to happen that can't be undone | Dialog with a verb and Cancel | until answered |
| An offer | Dialog with a verb and "Not now" | until answered |
| Something takes long | Its own sheet or popup (R3.4) | until done |
| The app isn't on screen | System notification | Android's |

- Never an Android toast. What a web app that isn't on screen and may not post notifications has to say waits
  until it is (T3.5).
- What can be undone asks nothing first; what can't be undone asks.
- Every message, notice and system notification can be swiped away. What waits for an answer can't: a dialog,
  Android's questions, "Hide this?" and Discard and Rebuild in a web app.

### Surfaces

Each surface takes one of Material's surface roles, the same in light and dark themes, so its items
stand one tone above what they sit on:

| Where | Background | Items, cards and groups | Above the items (open card, menu) |
|---|---|---|---|
| Pages (Settings, the edit page, Create) | `surface` | `surfaceContainer` | `surfaceContainerHigh` (menus) |
| Bottom sheets and popups in Shrimpl, and App options in a web app as a popup of one page | `surfaceContainer` | `surfaceContainerHigh` | `surfaceContainerHighest`; App options' menus `surfaceContainerHigh`, with a shadow |
| App options with two panes | `surfaceContainer` around and between the panes, `surface` in them | `surfaceContainer`; the selected category `primaryContainer` | `surfaceContainerHigh` (menus) |
| App options filling a phone's window | `surface` | `surfaceContainer` | `surfaceContainerHigh` (menus) |

- In Shrimpl a bottom sheet or popup takes `sheetColor()` (`ui/common/Sheets.kt`); in the template, App
  options sets its colors in `AppOptionsPanel` (docs/TEMPLATE_SPEC.md T5.8).
- In the template's Views, never put a sheet or dialog on `colorSurface`: Material lightens a
  `colorSurface` background with the primary color by its elevation, which in a monochrome theme turns
  it the items' grey. Name the container role (`colorSurfaceContainer`) instead.
