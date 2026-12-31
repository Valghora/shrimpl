# Spacing, sizes, shape, type and icons

All sizes in dp, text in sp. The names are the constants in `../assets/compose/DesignSizes.kt` and, in snake case with
`design_` before them, the ones in `../assets/views/values/design_sizes.xml`. The labels are explained in `../SKILL.md`.

Contents: [Spacing](#spacing) · [Touch targets and heights](#touch-targets-and-heights) · [Component sizes](#component-sizes) ·
[Elevation](#elevation) · [Shape](#shape) · [Type](#type) · [Icons](#icons)

## Spacing

**Fixed.** A gap is one of these, unless a table or list in these references gives it a value of its own.

| Name | Value | Use it for |
|---|---|---|
| `space4` | 4 | inside a title line, between rows of icon choices, a tooltip and its button |
| `space8` | 8 | a control and what belongs to it: buttons in a row, a field and its button, an icon and its label in a button, a picture and its name, two tiles, a text and its own checkbox |
| `space12` | 12 | things in one group: a card's icon and text, around a notice, a title and what follows it in a sheet, steps of a list, floating buttons above each other |
| `space16` | 16 | the standard margin: the page's sides, inside a card, a title and what follows it in a popup or dialog, the parts of a dialog, an icon and the text of a row |
| `space24` | 24 | between blocks: over a section title, sides of a sheet's text, inside a popup or dialog, text and the control at its end, two panes |
| `space32` | 32 | the end of a page, the sides of an empty state |

To choose: does one thing belong to the other (8), are they in one group (12), are they parts of one page (16), or are
they different blocks (24)? Never use a value between two of these.

### Off the scale on purpose

| Name | Value | Where | Why | Label |
|---|---|---|---|---|
| `itemGap` | 3 | between the items of a group | not recorded | Fixed |
| `settingSide` | 20 | sides inside a setting | not recorded | Fixed |
| `settingVertical` | 14 | over and under the text of a setting | not recorded | Fixed |
| `titleToSummary` | 2 | between the title and description of a setting | not recorded | Fixed |
| `sectionIconGap` | 10 | a section's icon and its title | not recorded | Fixed |
| `mainButtonEnd` | 20 | after the label of a list's main button, 16 before its icon | not recorded | Fixed |
| `menuItemInset` | 6 | a menu item's highlight from the menu's sides | not recorded | Fixed |
| `cardTextTop` | 3 | over the first and under the last line of a card with more than one line, on top of its 12 | the text clears the corner's curve | Fixed |
| `cardIconDrop` | 1 | how far a card's icon stands below the middle of its first line, in a card with more than one | letters sit a little below the middle of their line | Fixed |
| `badgeOverhang` | 7 | how far a badge stands over the corner of its icon | a quarter of the badge, so it covers little of the icon | Fixed |

## Touch targets and heights

| Name | Value | Where | Why | Label |
|---|---|---|---|---|
| `touchTarget` | 48 | everything that can be selected, at least, also where less of it shows | Android's accessibility minimum | Fixed |
| `mainButton` | 56 | the main button of a list, at least | not recorded | Fixed |
| `actionButton` | 40 | an action button of a page or sheet, at least, in a touch area of 48 | Material's button. One size on pages and in sheets | Fixed |
| `field` | 56 | a text field, and the round button beside it | Material's text field | Fixed |
| `setting` | 72 | a setting, at least | not recorded | Fixed |
| `row` | 72 | a row of a list, at least, 10 over and under its picture | not recorded | Fixed |
| `card` | 56 | a notice or message, at least | not recorded | Fixed |

- Heights are minimums. Text that grows makes the thing taller, never cut off.
- A row of one line beside a checkbox, in a list of many to choose from, may be 56. **Default**, so that more show at once.

## Component sizes

| Name | Value | Where | Why | Label |
|---|---|---|---|---|
| `sectionTop` | 24 | over a section title | not recorded | Fixed |
| `sectionBottom` | 12 | under a section title | not recorded | Fixed |
| `titleInset` | 4 | a section title and the page's title from the column's edge | not recorded | Fixed |
| `textToControl` | 24 | a setting's text to the widest control of its group | descriptions keep clear of values and switches | Fixed |
| `iconToText` | 16 | an icon at the start of a row or setting to its text | not recorded | Fixed |
| `mainButtonStart` | 16 | before the icon of a main or action button | not recorded | Fixed |
| `actionButtonEnd` | 24 | after the label of an action button | Material's button | Fixed |
| `fieldEdge` | 2 | the edge of a field while typing, or when wrong | not recorded | Fixed |
| `areaOutline` | 2 | the outline of a scrolling area that has the keyboard focus | a text field's edge | Default |
| `areaOutlineSide` | 10 | that outline from the sides of its sheet, popup, dialog or page | 4 outside cards that are 16 in | Default |
| `areaOutlineRoom` | 6 | the outline over and under the area | its line, and 4 clear of what scrolls | Default |
| `areaOutlineCorner` | 26 | its corners | 4 and its line around an item's 20 | Default |
| `rowIcon` | 48 | the picture in a list row | not recorded | Default |
| `tileIcon` | 56 | the picture on a tile | not recorded | Default |
| `tileMin` | 100 | a tile's least width at S | three across, even 360 wide | Default |
| `tileMinMedium` | 118 | a tile's least width from 600 | near its phone width, so names aren't cut short | Default |
| `tileInset` | 12 | the tiles to the list's sides | not recorded | Default |
| `icon` | 24 | an icon, but in the places below | Material's | Fixed |
| `smallIcon` | 18 | an icon in a button with a label, or in a status button | Material's button icon | Fixed |
| `badge` | 28 | a badge, its ring included | large enough that its symbol reads at a glance | Fixed |
| `badgeRing` | 2 | the ring around a badge, in the color of what is behind | the badge stands clear of the icon | Fixed |
| `badgeSymbol` | 16 | the symbol in a badge | as for the badge | Fixed |
| `choiceIcon` | 56 | a picture to choose from | not recorded | Fixed |
| `choiceRing` | 72 | the ring around the chosen one | 5 between the ring's line and the picture | Fixed |
| `choiceCell` | 80 | the least width of a choice, its name included | four fit across a phone | Fixed |
| `choiceRingLine` | 3 | the ring's line | not recorded | Fixed |
| `spinner` | 24 | a spinner in place of an icon | the icon's size | Fixed |
| `spinnerLine` | 3 | its line | not recorded | Fixed |
| `smallSpinner` | 18 | a spinner in a button | the size of a button's icon | Fixed |
| `smallSpinnerLine` | 2 | its line | not recorded | Fixed |
| `stepGap` | 12 | between the steps of a task | one group | Fixed |
| `choiceValue` | 160 | the value of a choice, at most. Longer ones wrap | the setting's text keeps most of the width | Default |

A status button at the end of a row is 48 x 32 with an icon of 18, in a touch area of 48. A color swatch is 32 with a line
of 1 in `outlineVariant`, so light colors show. Pictures in rows of other lists: 40 in a row of 72, 32 in a row of 56.

The sizes of sheets, popups, dialogs and cards are in `components.md`, those of panes, pages and top bars in `layout.md`.

## Elevation

**Fixed.** Layers differ by color (`color.md`, "Surfaces"). Only two things have a shadow:

| Name | Value | Where | Why |
|---|---|---|---|
| `menuShadow` | 8 | menus | they stand out from a dark list. 8 itself is not recorded |
| `mainButtonShadow` | 3 | the main button, those above it, and the action button of a page | they float over what scrolls. 3 itself is not recorded |

## Shape

**Fixed.** Corners are round everywhere, one size per role, all in one file. A screen picks a role, never a number.

| Role | Corners | Used for |
|---|---|---|
| `Pill` | fully round | every button with a container, options side by side too, every text field (passwords too), a list row's highlight (36 at most), a card with one line, badges, swatches, round pictures |
| `Item` | 20 | a setting on its own, a tile, a card in a sheet, an option card, a category beside its settings |
| `inGroup` | 20 outside, 4 where items meet | the items of a group |
| `Card` | 28 | a notice or message of more than one line, a bar that floats like one |
| `Surface` | 28 | bottom sheets (their upper corners), popups, dialogs |
| `Pane` | 16 | the two panes. Tighter than sheets, so the wide layout stays crisp |
| `Picker` | 16 | an area to pick a value in by pointing, such as a color field |
| `Menu` | 16 | menus |
| `MenuItem` | 12 | the highlight of a menu item, and of a picture to choose from |

How the items of a group meet: the first is round at the top, the last at the bottom, those between have 4 on every corner, and
one alone is round all around. They stand 3 apart, and there is no line between them. When an item comes or goes, the others take
the corners of their new place.

**Options aren't a group.** Where the user picks one of a few, every option has the same corners all around (`components.md`, "Options"). Nor are the
rows of a list that the user adds to, takes from or puts in order (`components.md`, "Lists the user changes").

Why a card is a pill with one line and 28 with more: 28 is half its height of 56, so the ends look alike in both.

## Type

**Fixed.** The device's own font and Material's type scale, unchanged. No theme sets a font, size or weight.

| Style | Size, line height, weight | Used for | Color |
|---|---|---|---|
| Headline Large | 32, 40, 400 | title of a page and of the list | `onSurface` |
| Headline Small | 24, 32, 400 | title of a popup, a dialog and an empty state | `onSurface` |
| Title Large | 22, 28, 400 | title of a bottom sheet. A page's title once scrolled at S and M. A heading inside a page | `onSurface` |
| Title Medium | 16, 24, 500 | title of a setting, a row, a card in a sheet. Section titles | `onSurface`. Section titles: `primary` |
| Body Large | 16, 24, 400 | text the user reads in full (a note, an article), the value of a choice, typed text, a step, a line or two over what a page is for (an introduction), the text of an empty state | `onSurface`. Introductions and empty states: `onSurfaceVariant` |
| Body Medium | 14, 20, 400 | descriptions, explanations in a sheet, popup or dialog, errors under a setting, text of a notice or message, the name on a tile | `onSurfaceVariant`. Names: `onSurface`. Errors and cards: `color.md` |
| Body Small | 12, 16, 400 | text under a text field, a hint about where a value came from | `onSurfaceVariant`. The hint: `tertiary` |
| Label Large | 14, 20, 500 | buttons, menu items, the name under a picture to choose from, the label over a group of rows | Material's. Names: `color.md`, "Selection" |
| Label Small | 11, 16, 500 | a word under such a name ("Current") | `onSurfaceVariant` |

- **Weight** changes for one reason only: the name or title of what is selected is bold. In a menu the check says it, and nothing is bold.
- **Italic** only for a line that is a saying, not information.
- **Sheet titles are Title Large and popup titles Headline Small**, though the two hold the same contents. A popup's title
  is the one Material's dialogs have. **Fixed.**

### Long text and large text

| What | Rule | Label |
|---|---|---|
| Titles in a top bar, names on tiles, a row's second line, a name the app took from the contents | one line, then an ellipsis | Fixed |
| Names on tiles when the user's text size is over 100 % | two lines, and every tile keeps the height of two | Fixed |
| Everything else, a name the user gave and a question too | wraps, never cut off. A label that names what a user picked may stop after two lines | Fixed |
| Text beside a control | wraps before the control. The control keeps its size, and the text gets what is left | Fixed |
| The value of a choice | at most `choiceValue` wide, then wraps | Default |
| Buttons that don't fit on a line | the next goes on another line, still at the end | Fixed |
| Text sizes | always in sp, never fixed. Every screen works at 200 % (WCAG 1.4.4) | Fixed |
| Columns | at most about 70 characters beside a list (720) | Default |

## Icons

| Rule | Why | Label |
|---|---|---|
| Material's icons, filled, 24, one weight. No outlined ones among them. Icons that have no filled form (arrows, a check, a cross) are fine | not recorded | Fixed |
| No `material-icons` library. An icon is the drawing of its Material Symbol, weight 400, from Google Fonts. The caution triangle keeps Material's older rounded drawing | Google no longer maintains the libraries. The older triangle has rounder corners | Fixed |
| Icons with thin lines beside solid ones in the same place are drawn a little heavier | they look as heavy | Default |
| 18 in a button with a label, and in a small status button. 16 in a badge | Material's button icon. The badge: above | Fixed |
| The tint is the color of the text it belongs to, or its role in `color.md` | contrast | Fixed |
| An icon beside words is decoration: screen readers skip it | they would hear it twice | Fixed |
| An icon alone only in a top bar, on a row and beside a field. Always with a tooltip and a spoken name | its meaning isn't written anywhere else | Fixed |
| The main action of a page is never an icon alone | not recorded | Fixed |
| Menu items have no icons. A right-click menu over content the app doesn't own may | the second is Android's own style | Default |

### Which icon means what

A section or category of settings has an icon of its own that shows its subject. These are for what a button does or a mark says.

**Fixed** within one app: a meaning has one icon. An icon has more than one meaning only where this table says so.

| Meaning | Icon |
|---|---|
| Back | arrow to the start, mirrored in right-to-left |
| Go on to the next step | arrow to the end |
| This row opens something | chevron at its end |
| This row opens another app | an arrow leaving a box |
| This row or field has a menu | arrow down |
| More actions | three dots, vertical |
| Settings | gear |
| Add, new | plus |
| Create, save, finish a form | check |
| Remove one of several, clear a field | X |
| Search | magnifier |
| Try again | circling arrow |
| Update, one or all | arrow up |
| Bring back what is gone | arrow circling to the start (Material's "replay") |
| Can't be taken out | lock |
| Reset to how it comes | an open circle with its arrow to the start (Material's "restart_alt") |
| Repair | wrench |
| Copy | two sheets |
| Show as a list, as tiles | rows, a grid: the icon of what it changes to |
| A switch that is on, off | a check, an X on its thumb |
| Success, Error, Caution, Info | `color.md`, "Status" |

### Tooltips

- Every button with an icon alone has one, on hover, long-press and keyboard focus. It says the action, and its shortcut in
  parentheses where it has one: "Settings (Ctrl+,)". **Fixed.**
- It stands 4 above its button, or below in a top bar, clear of the title bar of a desktop window. **Fixed.**
