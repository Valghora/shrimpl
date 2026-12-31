# Android Views

Copy the files of `../assets/views/` into the module. They need Material Components for Android 1.12 or newer. The names are the
Compose ones in snake case with `design_` before them.

| File | Holds |
|---|---|
| `values/design_sizes.xml` | every size and corner |
| `values/design_colors.xml`, `values-night/design_colors.xml` | the fallback palette and the status colors, light and dark |
| `values/design_theme.xml` | `Theme.Design`: Material 3's day and night theme with the palette and the corners of sheets and dialogs |
| `DesignViews.kt` | `shapeGroup` for groups of settings, `dialogField` for text fields, `FadingScroll` for what scrolls over buttons |

Wallpaper colors: `DynamicColors.applyToActivitiesIfAvailable(application)` in the application's `onCreate`. The palette shows where the
device has none.

## What to use for what

| For | Use | Watch out |
|---|---|---|
| Colors | `MaterialColors.getColor(view, attr)` with the role's attribute: `colorSurfaceContainer`, `colorOnSurfaceVariant` | resolve them again when the theme changes while a view lives |
| Sheets, popups, dialogs | `colorSurfaceContainer` or `colorSurfaceContainerHigh` as the background | **never `colorSurface`:** Material lightens that one with the primary color by its elevation, which in a monochrome theme turns it the items' gray |
| Status colors | `design_<status>_on_card`, `_badge`, `_on_badge`, `_on_surface`. Info: `colorOnSurfaceVariant` on a card, else `colorSecondaryContainer` and `colorOnSecondaryContainer` | |
| Text | `textAppearanceTitleMedium` and the like from the theme, never a size | set the color by role: a text appearance has none |
| A group of settings | a vertical `LinearLayout`, then `shapeGroup` after every change to its items | measure the controls first, and end every text of the group 24 before the widest |
| Options | a vertical `LinearLayout` of rows with corners of 20 each and 8 between them, never `shapeGroup` | give each the radio button's class name and its checked state |
| Sheet | `BottomSheetDialog`, `STATE_EXPANDED`, `skipCollapsed`. Its contents at most the window less the bar at its top and `design_sheet_top_gap_small`, or `design_sheet_top_gap` from 600 wide | set the corners through the theme |
| Dialog and popup | `MaterialAlertDialogBuilder`, its window's width set on show and on every resize | Material draws it in from its window's sides |
| Text field | `dialogField` in `DesignViews.kt` | set the shape after the input is added: the box takes Material's corners before, and is square at the bottom |
| Menu | a `PopupWindow` or `ListPopupWindow` with a rounded background, elevation 8 and focusable | arrow keys and Esc work only if it is focusable |
| Switch | `MaterialSwitch` with a thumb icon, not clickable itself, in a row that is | give the row the switch's class name and state for screen readers |
| Buttons | `materialButtonTonalStyle`, `borderlessButtonStyle`. An icon alone: 24 in 48 with `tooltipText` and `contentDescription` | a `MaterialButton` has insets of its own over and under |
| Messages | a card in the window's root, not `Snackbar` | `accessibilityLiveRegion` polite |
| Motion | `SpringAnimation` with damping 0.9 and stiffness 700 | do nothing where `ValueAnimator.areAnimatorsEnabled()` is false |
| Window size | the configuration's `screenWidthDp` and `screenHeightDp`, `isInMultiWindowMode` | the same thresholds as in Compose |
