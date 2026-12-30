---
name: ui-design-standard
description: A complete UI design standard for apps - layout at four window sizes (S, M, L, XL) with one or two panes, color and surface roles in light and dark, status colors, spacing, component sizes, corner shapes, type, icons, placement, which component to use when, messages, motion, keyboard, accessibility and wording - with copyable Jetpack Compose and Android Views code. Use it when designing, building, changing or reviewing any screen, sheet, popup, dialog, menu, setting, notice or empty state in a project that follows this standard, when picking a color, gap, corner, text style or icon, and when taking a phone design to tablets and desktop windows. Don't use it for a project with a design system of its own, for web page design, or for marketing pages and artwork.
---

# UI design standard

One set of design choices for every app that uses it, so that a new screen looks and behaves like the ones before it without anyone
restating the rules. It builds on Material 3: where this standard says nothing, Material's current guidance holds.

**How it is written**

- Sizes are in dp (density-independent pixels), text in sp. On another platform, use its equivalents (points, CSS pixels).
- Colors are Material's roles (`surfaceContainer`), not values. Status colors are values.
- "Select" means tap, click or press Enter. "Page" is what a list opens: a detail, a form, the settings.
- The rules are for every platform. Only `compose.md`, `android-views.md` and `assets/` are Android's.

| Label | Means |
|---|---|
| **Fixed** | Never varies. A design that can't follow it is changed, or the person who owns the standard decides |
| **Default** | What to do unless there is a reason. Write the reason down in the project's design document |
| **Derived** | No shipped screen has needed it yet. It follows from the rules around it. Use it, and tell the owner that you did |
| **not recorded** | The value is meant and used everywhere, but nobody wrote down why. Keep it. Don't make up a reason |

A table or section with one label has it for all its rows.

## Read what the work needs

| Work | Read |
|---|---|
| Anything new: a screen, a setting, a status, a confirmation, an empty state, a design for larger windows | the guide for it in `references/guides.md`, which names the rest |
| Where things sit, window sizes, panes, top bars, floating buttons, edges | `references/layout.md` |
| Which component, sizes of sheets, dialogs, menus and cards, rows, tiles, settings, fields, messages, progress | `references/components.md` |
| Colors, surfaces, status, selection, disabled, contrast | `references/color.md` |
| Gaps, sizes, shadows, corners, text styles, icons, tooltips | `references/size-shape-type.md` |
| Motion, touch, pointer, keyboard, focus, screen readers | `references/interaction.md` |
| Any text on a screen | `references/wording.md` |
| Writing it in Jetpack Compose, or in Android Views | `references/compose.md`, or `references/android-views.md` |
| Reviewing a finished screen | the checklist below |

## The sizes at a glance

| Size | Window width | Panes | What covers a page |
|---|---|---|---|
| S | under 600 | one | bottom sheet, 24 below the status or title bar |
| M | 600 up to the two-pane threshold | one, its column at most 924 | bottom sheet, 56 below the title bar |
| L | the threshold to 1599 | two: a list of 412 and a page with a column of at most 720 | popup |
| XL | from 1600 | two: a list of 540, the same page | popup |

The threshold is **840** when the window fills the screen and **1200** when it shares it. A separating hinge from top to bottom always
gives two panes. Under 480 tall there are no popups. A design is finished when it is specified at all four, in light and dark.

## Starting a project with it

1. Copy the code for the platform (`references/compose.md` or `references/android-views.md`).
2. Choose the seed color for devices without wallpaper colors, or keep the default, and run `scripts/palette.mjs`.
3. Start a design document in the project with: the seed, what the app's things are called, its list of screens by size, what its
   states mean, its icons, and every departure from this standard with its reason. That document never repeats a rule from here.
4. Optional: `scripts/check_design_values.py` fails when a value in that document and its constant in the code differ, and with
   `--code` when the code has a size or color that no table has. Its first lines say how to write the tables.

## When nothing here fits

In this order. Stop at the first that gives an answer.

1. **The same role elsewhere.** Has the project, or a table here, something with the same job? Take its component, place, size, color
   and words, even if it looks different at first.
2. **The nearest rule.** Take the role one step on (surfaces), the next value of the scale (gaps), the corner of the closest role.
   Never a value between two.
3. **Material 3's current guidance** for that component, with this standard's colors, corners and spacing on it.
4. **The platform's own way,** as its system apps do it.
5. **Ask the person** who owns the project, with one recommendation and what it would look like at S and at L.

Whichever it was, say so: name the choice, the step that gave it and the rule it leans on, and add it to the project's design document as
Derived. Don't present it as a rule of this standard.

Two standards can clash. Accessibility wins over looks, the platform's safety and privacy patterns win over this standard, and this
standard wins over Material's defaults.

## Keeping it up to date

- **A decision is written down in the commit that builds it.** One that would hold in any app goes in the reference with its
  subject, and a size or color also in `assets/`. One about the project's own things goes in its design document. If it
  isn't clear which, it is the project's.
- **Only the owner makes a rule Fixed or Default, or changes one.** Whoever else needs a new one adds it to the project's design
  document as Derived and says so.
- **Before a release the owner sees every Derived rule since the last one** and keeps, changes or drops it. One that is kept becomes
  Default or Fixed, and moves here if it would hold in any app.
- **A project with a copy** replaces the whole folder with a newer one, never parts of it, and then runs the check.

## Review checklist

Run it against a finished screen, at 400, 700, 1000 filling the screen, 1000 sharing it, 1280 and 1920 wide, and at 400 tall. In light and
dark. For each line answer yes, no or doesn't apply, with where you looked.

**Layout**

1. One pane at S and M, two at L and XL, by the threshold of 840 or 1200, not by the kind of device.
2. The page's column is at most 924 with one pane and 720 beside the list, centered.
3. Every page has a back arrow with one pane, and with two only where there is a page to go back to in the pane. No X closes a page.
4. The top bar has the title, then icon buttons, with "more" or Settings last. It keeps its height as the page scrolls, except with large text.
5. The main button of a list (56 tall, over a fade of 56) and the action buttons of a page (40 tall, over a fade of 40, which comes and goes with
   them) float at the bottom end, of the list or of the page's column, 16 from the bottom, and the end scrolls clear of them. Only in a page pane that is empty or couldn't load it is under the text in
   the middle.
6. A task over a page is a sheet with one pane, a popup with two, a sheet under 480 tall, with the same contents and buttons. A
   question or a single value is a dialog at every size.
7. The listed edges line up (`layout.md`, "Which edges line up").
8. Resizing across 600, 840, 1200 and 1600 loses nothing that was open, typed, chosen or scrolled.

**Color, shape, type**

9. Every color is a role or a status color. No other hex value.
10. Every layer has the role in `color.md`, "Surfaces", so it differs from the one under it in both themes.
11. The status colors only for a status, each with its icon or, on a setting's status button, with the state in words on it or beside it. Nothing
    is told by color alone.
12. Every gap is on the scale, or has a value of its own in one of the tables.
13. Every corner is a role's. Options have the same corners all around, selected or not.
14. Every text has a style from the table, and none has its own size or weight. Bold only for what is selected.
15. Icons are filled, 24 (18 in a button with a label), and mean what the table says.

**Components**

16. Each is the one in "Which component", and is current in Material.
17. The button that carries on is last. Filled on a page and in a sheet, text in a popup, dialog and card. None is outlined.
18. Whatever asks something has Cancel. What can be undone doesn't ask.
19. Messages and notices follow "Which kind of message": kind, time, buttons.
20. Empty, loading, failed, one item, very many items and very long names all have a look.

**Interaction and words**

21. Everything that can be selected is at least 48 by 48.
22. Every icon alone has a tooltip and a spoken name.
23. Right-click, long-press and "more" on a thing's row or tile open the same menu. In a text the platform's own opens.
24. Everything works with the keyboard alone. The focus is visible, and never lost when a control goes away.
25. Esc closes what is on top and never acts as Back. Back closes in the order `interaction.md` gives, and leaves the app only from the list.
26. Titles are headings, items are heard as one thing with their state, messages are heard as they appear.
27. At 200 % text nothing overlaps, and only what the table under "Long text and large text" names ends in an ellipsis.
28. With animations removed everything switches at once.
29. Texts follow `wording.md`: periods, "select", verbs on buttons, "Okay" only in dialogs that edit.
30. Whatever follows no rule here is written down in the project's design document.
