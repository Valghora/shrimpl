# UI text and color

Rules for the text and colors of Shrimpl's screens. Settings wording is specified in
`docs/SHRIMPL_SPEC.md` R1.6; the accessibility skill covers labels and contrast.

## Text

- Settings descriptions (the text under a setting) end with a period when they are two or more
  sentences, or contain punctuation (a comma, hyphen, parentheses, a period; an apostrophe doesn't
  count); a single sentence without any goes without one.
- Other text (labels, titles, errors, notifications, toasts, dialogs) has no ending period unless it
  is two or more sentences.
- Settings wording follows R1.6: a switch's label and description stay fixed (the description says
  what it does when on); a choice describes the selected value; descriptions start with a
  present-tense verb.
- All text says "select", not "tap" or "click", whatever the input: settings, notifications, hints
  and the change log alike. "Right-click" and "long-press" are the exception, as they name the
  gesture that opens a menu.
- Gestures that open a menu are "right-click" and "long-press", hyphenated as a verb and a noun: not
  "long press", "touch & hold" or "press and hold".
- A button that confirms says "Okay", never "OK", in Shrimpl and the template alike.
- Keep commas few: prefer two short sentences to one long one, and drop a clause before adding a
  third comma. This holds for the change log too, which Shrimpl shows after an update.

## Color

Colors follow `ui/common/Notice.kt` and the theme: Info follows the Material theme; Caution, Error,
Success and Update (blue, Shrimpl's own updates) use pastel containers with dark text in both themes;
status text on plain surfaces is pastel in dark theme and deep in light theme. None is harmonized with
the theme, except home badges and row buttons under the Badge theme setting (R2.5).

A short message (docs/SHRIMPL_SPEC.md R1.7, docs/TEMPLATE_SPEC.md T3.5) takes the Success, Error or Info
colors, its button's label included.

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
