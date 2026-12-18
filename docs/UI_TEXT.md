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
  present-tense verb; "select", not "tap" or "click".
- Gestures that open a menu are "right-click" and "touch & hold", as Android writes them: not "long
  press", "long-press" or "press and hold". In a string resource, write the ampersand as `&amp;`.

## Color

Colors follow `ui/common/Notice.kt` and the theme: Info follows the Material theme; Caution, Error,
Success and Update (blue, Shrimpl's own updates) use pastel containers with dark text in both themes;
status text on plain surfaces is pastel in dark theme and deep in light theme. None is harmonized with
the theme, except home badges and row buttons under the Badge theme setting (R2.5).
