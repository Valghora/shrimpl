# Step by step

Each guide names the reference with the values. Do the steps in order, then run the checklist at the end of `../SKILL.md`.

Contents: [A new screen](#a-new-screen) · [A setting](#a-setting) · [A status](#a-status) · [A confirmation](#a-confirmation) ·
[An icon-only button](#an-icon-only-button) · [An empty state](#an-empty-state) · [From S and M to L and XL](#from-s-and-m-to-l-and-xl)

## A new screen

1. **Name what it is** (`components.md`, "Which component"): a list, a page, a sheet or popup, or a dialog. A thing the user opens is a page. A
   task over a page is a sheet or popup. A question is a dialog.
2. **Place it at S, M, L and XL** (`layout.md`, "Where each element sits"). Write the four down before any code. Then a window under 480
   tall, and a separating hinge.
3. **Top bar:** its title, its icon buttons at the end with "more" last, and the back arrow where the table has one.
4. **The one thing it is for** is the main button, at the bottom end of the column, over the fade. No such thing: no button.
5. **Contents:** in the page's column. Settings as groups. Things as rows or tiles. Notices and messages that stay first, or under the
   heading of the section they are about.
6. **Surfaces:** the page is `surface`, what lies on it one step on (`color.md`, "Surfaces").
7. **Gaps** from the scale (`size-shape-type.md`, "Spacing"), text styles by role, corners by role.
8. **Its other states:** loading (`components.md`, "Progress"), empty or failed ("Empty states"), very long names and 200 % text
   (`size-shape-type.md`, "Long text and large text"), nothing selected at L.
9. **Leaving:** what Back and Esc do (`interaction.md`), what happens to what was typed (`components.md`, "Settings").
10. **Keyboard, screen reader, motion** (`interaction.md`).
11. **Words** (`wording.md`).

## A setting

1. **Pick the kind** (`components.md`, "Settings"): on or off, one of a few, a value, a page.
2. **Put it in the group** it belongs to, after what it depends on. A new group needs a title and a filled icon.
3. **Label:** what it controls, in sentence case, without a verb. **Description:** `wording.md`, "Settings".
4. **If it depends on another setting:** it shows at 38 % with "Turn on … to use this", and never disappears.
5. **Apply it at once.** What shows when it fails: `components.md`, "Settings".
6. **Check** that every text of the group still wraps at one line, 24 before the widest control.

## A status

1. **Is it one of the five kinds?** (`color.md`, "Status"). A thing's own state is Success (ready), Caution (should act) or Error (can't go
   on). A setting's status button has two more: Update and Info (`components.md`, "Settings"). Use no other color.
2. **Where it shows:** a badge on a tile, a status button on a row, a mark in a list of steps, words on a page.
3. **Its symbol** says what to do about it (a wrench to repair), and is the same in all these places.
4. **The action** it leads to is the thing's first menu item, and the status button's job. The tooltip names it.
5. **Screen readers** hear it as the thing's state, in words.
6. **Which state wins** when two are true: write the order down.

## A confirmation

1. **Can it be undone?** Then don't ask. Do it, and show a Success message with Undo for 10 seconds.
2. **Otherwise a dialog.** Title: the question with the verb and the thing's name. Text: what is lost, and what isn't.
3. **One choice** at most, as a checkbox 8 under the text, off unless keeping things is the safe answer.
4. **Buttons:** Cancel, then the title's verb, both plain text buttons.
5. **Afterwards:** a message only if the screen doesn't show the result itself.

## An icon-only button

1. **Is it allowed here?** Only in a top bar, on a row or beside a field. Never the page's main action.
2. **The icon** from "Which icon means what" (`size-shape-type.md`). A new meaning gets a new icon, and a row in the project's own list.
3. **Label:** what it does or opens, and the thing's name when there are several (`interaction.md`, "Accessibility"). It is the spoken name and the tooltip, which adds the shortcut.
4. **48 of touch area,** the icon 24, no container (beside a field: tonal, 56, round).
5. **Place:** in a top bar before "more" and before Settings. The tooltip opens below it there, above it anywhere else.

## An empty state

1. **Title:** what isn't there. **Text:** what to do, in one or two sentences.
2. **S and M:** both centered between the top bar and the main button, 24 apart, 32 from the sides.
3. **L and XL:** the title in the list pane, the text in the page pane with the main button 24 under it.
4. **Things there but none open** (L and XL): one line in the page pane, and the same button.
5. **Nothing found by a search** is one line where the results would be, and is heard by screen readers. No button.

## From S and M to L and XL

Taking a design made for one pane to two:

1. **Split it:** what is the list, and what is a page? The list goes in the start pane, pages in the other. A page under a page stays
   in the page pane.
2. **Panes:** two `surface` cards on `surfaceContainer`, 16 around (8 at the top), 24 between, corners 16. List 412, or 540 from 1600.
3. **The page's column:** at most 720 instead of 924, centered, at least 24 from the pane's sides.
4. **Top bars:** titles stay large. The back arrow goes, except on a page under a page. The title starts 4 inside the column, the last
   icon ends 4 inside it.
5. **Sheets** become popups, 720 or 480 wide, with text buttons.
6. **The open row** gets the look in `components.md`, "Rows and tiles", and is heard as selected.
7. **Nothing open:** the page pane's empty state, with the main button, which leaves the list pane meanwhile.
8. **Notices and messages** show in the pane they are about, at the same place as with one pane.
9. **Back** closes in one order (`interaction.md`, "Keyboard"), so it empties the page pane before it leaves the app.
10. **Resize** across 840, 1200 and 1600, with something typed, scrolled and open. Nothing may be lost.

What doesn't change: rows, spacing, type, corners, colors, where buttons sit in their column.
