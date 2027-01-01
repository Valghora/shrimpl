# Interaction: motion, touch, pointer, keyboard, accessibility

The labels are explained in `../SKILL.md`. Contents: [Motion](#motion) · [Touch](#touch) · [Pointer](#pointer) ·
[Keyboard](#keyboard) · [Accessibility](#accessibility)

## Motion

| What | How | Label |
|---|---|---|
| Spring | Material's default spatial spring for what moves or grows (damping 0.9, stiffness 700), Material's defaults for fades | Fixed |
| A page at S and M | slides in from the end edge over the page it leaves, which moves a quarter of its width to the start. Back is the reverse, and the back gesture scrubs it with the finger | Fixed |
| A page at L and XL | slides in from the end of the page pane. The list stays still | Fixed |
| Steps in a sheet or popup | slide as pages do, inside it. Its handle and buttons stay | Fixed |
| A sheet | slides up, and slides away before it is gone, however it is closed | Fixed |
| A submenu | beside its menu it grows out of it and shrinks back into it, its items sliding with its edge; in its menu's place it slides a quarter of its width and fades, as the menu takes its size. 0.2 s | Default |
| A notice or message | grows and fades in, shrinks and fades out, so what is around it slides into its place | Fixed |
| Action buttons that come or go (`actionFading`) | fade where they stand, with the fade under them, at a third of the speed of Material's default for fades: damping 1, stiffness 178, about 0.45 s | Fixed |
| Any other button that comes or goes | fades where it stands, at Material's default | Default |
| Rows and tiles that come, go or move, contents that have loaded | at once, without motion | Default |
| A sheet or popup whose contents change at the end of a task | eases to its new height | Default |
| A sheet that needs more room for another option or step | grows into its new height, never jumps to it | Default |
| A large title | shrinks with the scroll itself, not on a timer | Fixed |
| Resizing the window | no motion of its own. What already moved doesn't move again | Default |
| Right-to-left | every slide is mirrored | Fixed |
| The system's "Remove animations" | everything switches at once | Fixed |

## Touch

| Gesture | Does | Label |
|---|---|---|
| Select (tap) | opens or does the most usual thing | Fixed |
| Long-press | opens the thing's menu under the finger, with a vibration. In a text, the platform's own text menu. On an icon button its tooltip, on anything else without a menu nothing | Fixed |
| Swipe to a side | takes a message or notice away: past 56, or thrown. Nothing else reacts to it so far | Fixed |
| Swipe down | closes a sheet | Fixed |
| Back gesture | see Keyboard and Back below | Fixed |

- **Vibration** only as a long-press opens a menu, never for a right-click, and a setting turns it off ("Haptic feedback"). **Fixed.**
- What can be selected is at least 48 tall and wide. **Fixed.**

## Pointer

- Right-click opens the same menu as a long-press, at the pointer, in a text too. **Fixed.**
- Everything that can be selected shows a hover state. An icon alone shows its tooltip. **Fixed.**
- What a right-click, a long-press or a swipe does, a button does too, on the thing or on its page. **Fixed.**
- The usual pointer shapes, no custom ones. **Default.**

## Keyboard

| Keys | Do | Label |
|---|---|---|
| Ctrl+N | makes a new thing, as the list's main button does, from every page, but not under a dialog, popup, sheet or menu, or before the list is there | Fixed |
| Ctrl+, | settings, from every page, but not under a dialog, popup, sheet or menu | Fixed |
| Esc | closes the menu, dialog, popup or sheet on top. With none of them it clears the search of the pane that has the focus. It never acts as Back | Fixed |
| Tab, Shift+Tab | go through controls in reading order, and leave a long text too | Fixed |
| Arrow keys | move in a menu, a group of choices and a grid of colors. Elsewhere they go to the nearest control that way, as the platform has it | Fixed |
| Enter | selects. In a field with a button it does what that button does (`components.md`, "Text fields and search"), in a search nothing, in a long text it starts a new line | Fixed |
| Enter in the only field of a dialog | Okay | Fixed |
| Enter in a dialog of several fields | in the last Okay, in any other the next field | Default |
| Back, by keyboard | the system's own key or shortcut. The app adds none | Default |
| Where a page has a use for them | the platform's usual ones: Ctrl+F goes to the search of what is open, or of the list beside it, Ctrl+S is Save, the Menu key or Shift+F10 opens the menu of what has the focus, at its "more". No others. The shortcuts helper lists them all, and tooltips don't name the Menu key and Shift+F10 | Default |

- Shortcuts are listed in the system's shortcuts helper and named in the button's tooltip, which a button with words then has too. A held
  key acts once. **Fixed.**
- Esc acts as it is released, so a held key doesn't go on to what is underneath. **Fixed.**
- When a control that has the focus goes away or is turned off, the focus stays on its page: with its neighbor (the next one,
  else the one before), the field beside it, or the page itself. It never jumps to the other pane. **Fixed.**
- What gets the focus scrolls clear of fades and floating buttons. **Fixed.**
- Contents with nothing to select, such as a long text or a list that only shows how far each thing is, scroll by keyboard too: while there
  is more than fits, they are a stop for Tab themselves, where the arrow keys scroll them, and so do Page Up, Page Down, Home and End from
  there and from a control in them. From the first key on an outline goes around the area, 10 in from the sides of its sheet, popup, dialog or
  page (`areaOutline`, `size-shape-type.md`), over the fade: the tint of focus on so large an area has too little contrast (WCAG 1.4.11 asks
  3:1). **Default.**
- A thing whose menu opens by keyboard is a stop for Tab, also when selecting it does nothing. **Default.**
- Opening a page puts the focus in no field and opens no on-screen keyboard, not even for a search. Neither does a dialog. At L and XL the focus stays on the row
  that opened it. A page opened to write something new starts in its text, with the on-screen
  keyboard, and a page that closes with the focus in
  it gives that back to its row. **Default.**

**Back** closes in this order: what is on top, the open page's search, a page over another, the page. At L and XL the page pane is empty
then, and the next Back leaves the app. A search of the list comes last, after the page, at every size and
whichever was opened first. **Fixed.**

## Accessibility

| What | Rule | Label |
|---|---|---|
| Titles | page, section, sheet, popup and dialog titles are headings, an empty state's isn't. Sheets and popups have a pane title | Fixed |
| An item with a switch or checkbox | one thing to hear: title, description, role and state | Fixed |
| A choice | says that it is a drop-down list, and its value. The open menu says which is selected | Fixed |
| One of several, options too | radio button role, in a group. Options that act at once are buttons | Fixed |
| An icon alone | named by its action, and by the thing when there are many: "Options for Kitchen" on a row, "More options" on Kitchen's own page | Fixed |
| An icon beside words, a badge, a swatch | skipped. The thing's state says what the badge shows ("Update ready") | Fixed |
| The selected row at L and XL | heard as selected | Fixed |
| A message, a notice | heard as it appears, politely, once. An error begins with "Error", since only its color and icon say so | Fixed |
| A step of a task | its name and state: "Done", "In progress", "Failed", "Not started" | Fixed |
| A long-press or swipe | also offered as an action ("Show options", "Dismiss") | Fixed |
| Contrast | `color.md`, "Contrast" | Fixed |
| Orientation, text size | every orientation, text up to 200 % (WCAG 1.4.4) | Fixed |
