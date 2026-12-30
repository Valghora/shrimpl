# Jetpack Compose

Copy the files of `../assets/compose/` into the app and change their package. They need Compose Material 3 1.5 or newer and
nothing else. They are the standard's values in one place: change a value there, never in a screen.

| File | Holds |
|---|---|
| `DesignSizes.kt` | `Space` (the scale) and `Sizes` (everything with a role) |
| `DesignShapes.kt` | the corners by role, `inGroup` for groups of items, Material's shapes |
| `DesignTheme.kt` | `DesignTheme` with wallpaper colors, or the fallback palette in light and dark |
| `StatusColors.kt` | `Status`, with the colors of its icon on a card, its badge and its words |
| `StatusIcons.kt` | the four status icons |
| `WindowSize.kt` | S, M, L and XL, and whether a popup or a sheet shows |
| `DesignLayout.kt` | `LargeTitleBar`, `pageColumn`, `pageBarPadding`, `SheetOrPopup` |
| `DesignComponents.kt` | section title, setting and group of settings, main button, icon button with tooltip, fade, notice and message card |

The code leaves these to the project. Their sizes are in `DesignSizes.kt`:

- **Contents with nothing to select** are a stop for Tab, scroll by keyboard and show an outline (`areaOutline`,
  `interaction.md`, "Keyboard"). `SheetOrPopup`'s contents do none of it.
- **A page less than `floatsFrom` tall** has its buttons after its last item (`layout.md`, "Floating buttons"). The button that
  has the keyboard focus keeps it as it changes place.

## Setting up

```kotlin
setContent {
    DesignTheme(dark = /* the app's Theme setting, or */ isSystemInDarkTheme()) {
        // isInMultiWindowMode changes while the activity lives: read it again in onMultiWindowModeChanged.
        val size = windowSize(windowWidth(), sharesScreen = isInMultiWindowMode, separatingHinge = hinge)
        App(size, popups = showsPopups(size, windowHeight()))
    }
}
```

- Edge to edge (`enableEdgeToEdge()`), with transparent system bars. What scrolls goes on under the navigation bar and ends above it.
- Never fix the orientation or the aspect ratio, and don't handle configuration changes in the manifest.
- A project with its own seed color runs `../scripts/palette.mjs` and replaces the two palettes in `DesignTheme.kt`.

## What to use for what

| For | Use | Watch out |
|---|---|---|
| Two panes | Navigation 3 with Material's list-detail scene strategy (`adaptive-navigation3`). Give it `calculatePaneScaffoldDirective` with `maxHorizontalPartitions = 1` while the size is S or M, the list `preferredWidth` of 412 or 540, and a spacer of 24 | `windowSize` decides, not Material's default of 840 |
| A pane's card | a `Surface` with `DesignShapes.Pane` on a `surfaceContainer` background | one composition with one pane or two, or saved state is lost on a resize |
| Top bar | `LargeTitleBar`. Pass how far the page is scrolled at S and M, null at L and XL. `pageBarPadding` for a page | it is one height, so nothing in it moves. Wrap what you pass in `remember` |
| Settings | `SettingItem`s in a `SettingGroup`, under a `SectionTitle` | count only the items that show, or the corners are wrong |
| Options | `OptionCard`s in an `OptionGroup`. Side by side: `ToggleButton`s, 8 apart, with `ToggleButtonShapes(Pill, Pill, Pill)` | Material's own shapes change a button as it is pressed and selected, and those of a connected group differ by place |
| Page column | `pageColumn`, inside a scroll area as wide as the pane | a width set after `fillMaxSize` on the same modifier doesn't shrink it |
| Floating buttons | the scaffold's floating button slot, for a list `MainButton`, for a page `ActionButton` and text buttons in a `Row`. Under it a box of the fade's height with `Modifier.buttonFade`. A page's row and box share one alpha (`actionFading`) | measure the buttons, and end the page's padding above the fade |
| Sheet or popup | `SheetOrPopup` | keep what the user did above it. Material's sheet ignores Esc: close it on the key's release. A task that may not be left needs `dismissible = false` |
| Dialog | `AlertDialog`. Give one that edits a value `Modifier.width(min(560, window - 48))` and `usePlatformDefaultWidth = false` | its contents need a scroll of their own |
| Menu | `DropdownMenu` with `shape`, `containerColor` and `shadowElevation`, and items clipped to `DesignShapes.MenuItem` | it opens under its parent: put button and menu in one `Box`. For a right-click, an empty box at the pointer |
| Right-click and long-press | `combinedClickable` for the long-press, `pointerInput` and `isSecondaryPressed` for the right-click | both call the same function |
| Switch | `Switch(onCheckedChange = null)` inside an item with `Role.Switch` and `toggleableState`, the check in `primary` | else it is heard twice |
| Text field | `TextField` with `shape = DesignShapes.Pill`, transparent indicators, its own 2 dp border | Material sizes it from its label: keep one height |
| Messages | a `Box` at the bottom of the page with `StatusCard`, in `AnimatedVisibility` | the scaffold's snackbar slot puts it above the floating button |
| Page motion | `slideInHorizontally` and `slideOutHorizontally` with `MaterialTheme.motionScheme.defaultSpatialSpec()`, the page under it by a quarter | mirror both in right-to-left |

State the user made (typed, opened, chosen, scrolled) is in `rememberSaveable` or a ViewModel, above anything a resize swaps.
