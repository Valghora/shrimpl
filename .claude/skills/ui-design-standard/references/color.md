# Color

Contents: [Where colors come from](#where-colors-come-from) · [Surfaces](#surfaces) · [What stands on them](#what-stands-on-them) ·
[Status](#status) · [Selection, hover and off](#selection-hover-and-off) · [Fallback palette](#fallback-palette) ·
[Icon artwork](#icon-artwork) · [Contrast](#contrast)

## Where colors come from

| Rule | Why | Label |
|---|---|---|
| The palette comes from the user's wallpaper (dynamic color) where the platform has it | not recorded | Fixed |
| Where it doesn't, a tonal palette made from one seed color per project, light and dark. The default seed is `#2E7FB8` | the design then works with the same roles everywhere | Fixed: one seed. Default: which |
| Light or dark follows the system. A setting may override it (System, Light, Dark) | not recorded | Default |
| Use Material's roles by name. The only hex values in an app are the status colors and artwork | a role is right in light, in dark and with any wallpaper | Fixed |
| Don't make a color from another by mixing or alpha, except hover, selection and what is off (below) | contrast can no longer be known | Default |
| Never tell anything by color alone. An icon, a word or a shape says it too | color blindness | Fixed |

## Surfaces

**Fixed.** Every layer is at least one step from what it lies on, in light and dark alike. That step, not an outline or
a shadow, makes an item stand out. Only menus and the main button have a shadow.

| Layer | Role |
|---|---|
| A page, and a pane's card | `surface` |
| Behind and between the panes | `surfaceContainer` |
| Top bar of a page that scrolled under it (S and M) | `surfaceContainer` |
| On a page: groups of settings, tiles, text fields | `surfaceContainer` |
| Bottom sheets and popups | `surfaceContainer` |
| In a sheet or popup: cards, rows, groups | `surfaceContainerHigh` |
| Small dialogs | `surfaceContainerHigh` (Material's) |
| In a dialog: text fields, rows. In a sheet: the open one of several cards. Anywhere: a notice or message | `surfaceContainerHighest` |
| Menus | `surfaceContainerHigh`, with a shadow of 8 |

- Rows of a list on a page have no background of their own. A tile has one.
- In a new case, take the role one step after that of the layer below:
  `surface`, `surfaceContainer`, `surfaceContainerHigh`, `surfaceContainerHighest`.
- The scrim behind a sheet, popup or dialog is Material's.

## What stands on them

| What | Role | Label |
|---|---|---|
| Titles, names, a value at an item's end | `onSurface` | Fixed |
| Descriptions, explanations, secondary text, a list's group label | `onSurfaceVariant` | Fixed |
| Section titles and their icons | `primary` | Fixed |
| A hint about where a value came from | `tertiary` | Default |
| Main button | `primary` with `onPrimary` | Fixed |
| Another button floating over it | `secondaryContainer` with `onSecondaryContainer` | Fixed |
| Tonal icon button beside a text field (search, add) | `secondaryContainer` with `onSecondaryContainer` | Fixed |
| Text buttons, a switch that is on, a selected checkbox or radio button | `primary` (Material's) | Fixed |
| Icons in a top bar, "more" on a row, a chevron or arrow at the end of a setting | `onSurface` (Material's) | Fixed |
| A spinner | `primary`. In a button, its label's color | Fixed |
| Dividers in a menu | `outlineVariant` | Default |
| Edge of a text field | none at rest, `primary` while typing, the Error color for words on a surface (below) when wrong, 2 wide | Fixed |
| A button that destroys something (Delete, Uninstall) | the usual text button, not red. Red is for errors only | Fixed |

## Status

**Fixed.** Five kinds. Info follows the theme, as it has no urgency. The others have the same colors whatever the
wallpaper. None is mixed with the theme (harmonized): on purple, blue and red themes that turned Caution peach, too close
to Error.

| Kind | Means | Icon |
|---|---|---|
| Success | something worked, is done or is ready | a check in a circle |
| Error | something failed, or can't go on without a fix | a cross in an octagon |
| Caution | something works, but the user should act | an exclamation mark in a triangle with rounded corners |
| Info | good to know | an "i" in a circle |
| Update | a newer version of the app itself | an "i" in a circle |

| Status | Pastel | Deep | On a card | Bright | Darkest |
|---|---|---|---|---|---|
| Caution | `#FFF1BF` | `#664A00` | `#5C4300` | `#EEC061` | `#332300` |
| Error | `#FFDAD6` | `#8C1D18` | `#8C1D18` | `#FFB4AA` | `#540002` |
| Success | `#D4F5DC` | `#0F5223` | `#0F5223` | `#94D699` | `#002D0E` |
| Update | `#D6E3FF` | `#0B3D7A` | `#0B3D7A` | `#AAC7FF` | `#002551` |

| Where | Light | Dark | Info |
|---|---|---|---|
| Card (a notice or message): icon | on a card | bright | `onSurfaceVariant` |
| Badge, status button: background | pastel | bright | `secondaryContainer` |
| Badge, status button: symbol | deep | darkest | `onSecondaryContainer` |
| Words and icons on an ordinary surface | deep | pastel | `secondary` |

- **A card is neutral, whatever its status:** `surfaceContainerHighest`, its text `onSurface`, its buttons `primary` as text buttons
  everywhere. Only the icon has the status's color. Several cards on one page then stay calm, and their buttons look like all the others.
- Never a card in `secondaryContainer` or another role with much of the wallpaper's color: on a red wallpaper every card would look
  like an error, on a yellow one like a warning.
- "On a card" is deep, but for Caution, which is a little darker there: deep has less than 7:1 on a light card.
- A badge is bright in dark because it is small and has to be found.
- An error under a field or setting, the check of a finished step and the icon of a result are "on an ordinary
  surface".
- A finished step is Success green, not `primary`.
- Something new about the user's own things (an item that can be updated) is Success, not Update: it is ready.

## Selection, hover and off

| State | Look | Why | Label |
|---|---|---|---|
| The open row of a list, the selected one of several categories | `primaryContainer`, everything on it `onPrimaryContainer`, its name bold | not recorded | Fixed |
| The selected picture among choices | a ring of 3 in `primary` around it, its name bold and in `onSurface`, the others' in `onSurfaceVariant` | not recorded | Fixed |
| The selected value in a menu | a check at its end | Material's | Fixed |
| The selected option card | `primaryContainer`, everything on it `onPrimaryContainer`, its name bold, a check of 24 at its end | in the light theme the two colors are too close (about 1.1:1) to tell which is selected, so the check does | Fixed |
| The selected option button | `primary`, its word `onPrimary` and bold. The others: `surfaceContainer` and `onSurfaceVariant` | Material's toggle button. The two colors differ by more than 3:1, so it needs no check | Default |
| Hover, press | Material's state layers: `onSurface` at 8 % for hover, 10 % for press | | Fixed |
| Focus by keyboard | always visible, as Material draws it: `onSurface` at 10 %, on text fields the edge of 2. The app removes none, and adds only the outline in `primary` around an area that scrolls by keyboard (`interaction.md`) | not recorded | Default |
| A control that is off | its text and icon at 38 %, its fill as Material has it (about 10 %) | Material's | Fixed |
| A thing that isn't there now, but can still be used (an item whose file is missing) | its picture without color, picture and name at 65 % | dimmed, while its name keeps 4.5:1 | Default |
| A setting that is off because of another one | 38 %, and its description says what turns it on | not recorded | Fixed |

A list whose rows hold colored buttons may mark the selected row with 8 % of `onSurface` instead, so the buttons stay
visible on it. Write that down as the project's own exception.

## Fallback palette

Made from `#2E7FB8`. The full set is in `../assets/compose/DesignTheme.kt` and `../assets/views/`.

| Role | Light | Dark |
|---|---|---|
| `primary` | `#2D628B` | `#99CCFA` |
| `onPrimary` | `#FFFFFF` | `#003352` |
| `primaryContainer` | `#CDE5FF` | `#094A72` |
| `onPrimaryContainer` | `#094A72` | `#CDE5FF` |
| `secondaryContainer` | `#D4E4F6` | `#394857` |
| `onSecondaryContainer` | `#394857` | `#D4E4F6` |
| `surface` | `#F7F9FF` | `#101418` |
| `surfaceContainer` | `#EBEEF3` | `#1C2024` |
| `surfaceContainerHigh` | `#E6E8EE` | `#272A2E` |
| `surfaceContainerHighest` | `#E0E2E8` | `#313539` |
| `onSurface` | `#181C20` | `#E0E2E8` |
| `onSurfaceVariant` | `#42474E` | `#C2C7CE` |
| `outlineVariant` | `#C2C7CE` | `#42474E` |

For another seed, run `../scripts/palette.mjs` as its first lines say and replace both palettes. Status colors stay.

## Icon artwork

For an app that draws its own icon, and lets the user choose among colors of it. **Default.**

| Part | Value |
|---|---|
| Background | a vertical gradient, light at the top, deep at the bottom |
| Pattern | three waves over the lower part, each darker than the one above, at 90 % |
| Glyph | white, the same in every variant |
| Names | one word each |
| Layers | 108 x 108, of which the launcher shows the middle 72. A preview shows only that part |
| Order | by color, so neighbors are related, and as many as leave no row short |

Worked example, Shrimpl's own icon: gradient `#9EE7F5` to `#2E7FB8`, waves `#3B95C9`, `#2C7DB0` and `#1F6596`. A new
project takes colors of its own.

## Contrast

| What | At least | Label |
|---|---|---|
| Text on anything | 4.5:1 | Fixed |
| Icons, edges and marks that carry meaning, text from 24 (or 18.66 bold) | 3:1 | Fixed |
| Status colors on a card or badge, and a card's text | 7:1 at the system's usual contrast. The status colors follow neither the wallpaper nor the system's contrast setting, so nothing else would raise it. With that setting raised a card's background moves toward them, and its icon keeps 5:1 | Fixed |
| Buttons on a card | 4.5:1, as `primary` has on it. The system's contrast setting raises it | Fixed |
| What is off | no limit (WCAG) | |

Test the status colors with a unit test over every pair in both themes. Material's roles keep 4.5:1 between a color and
its `on` color by themselves.
