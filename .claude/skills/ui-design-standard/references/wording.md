# Wording

For every text an app shows. The labels are explained in `../SKILL.md`. All rules are **Fixed** unless marked. A project adds
its own words (what its things are called) in its own document.

## Sentences

- **Labels are in sentence case:** "New note", not "New Note".
- **A setting's description** ends with a period when it is two or more sentences, or has punctuation in it (a comma, hyphen,
  parentheses or period; an apostrophe doesn't count). A single sentence without any has none.
- **All other text** (labels, titles, errors, messages, notifications, dialogs) has no period at its end unless it is two or
  more sentences.
- **Few commas.** Two short sentences before one long one, and no third comma.
- **Three dots** (…) at the end of a title or label while something is going on: "Updating notes…".

## Words

| Say | Not | Why |
|---|---|---|
| select | tap, click, press | touch, pointer and keyboard all do it |
| right-click, long-press | long press, touch & hold, press and hold | they name the gesture that opens a menu |
| Okay | OK | not recorded |
| Not now | Later, No thanks | an offer the user can take up later |
| Dismiss | Close, Got it, X | closes a notice or message |
| Cancel | Close, Back | leaves something before it has happened |
| Done | Close, Okay | leaves something after it worked |
| Close | Cancel, Done | leaves something that failed, or that has nothing to do |
| Undo | Restore, Revert | takes back what a message just said |
| Discard | Cancel, Reset | drops changes that weren't saved |

- **A button is a verb that says what happens:** Delete, Restore, Open settings. Never Yes or No. The one that makes a thing is "New" and the
  thing: New note.
- **Okay is only for dialogs that edit a value.** A dialog that asks has its verb.
- **The user's words, not the system's:** no names of internals, protocols or file formats where a plain word does.
- **Dates, times and numbers** are in the device's language and its own format: the time for today, the date for any other day, of medium length with the year. **Default.**
- **The hint in an empty text** says what to write: "Write your note". **Default.**

## Settings

- A switch has a fixed label that names what it controls, and a fixed description of what it does when on. The description says
  what off does only when that isn't simply "it doesn't happen".
- A choice's description says what the selected value does.
- A description starts with a verb in the present and has no subject: "Keeps your notes the same on every device".
- A setting that can't be used now says what to change: "Turn on Sync to use this".

## Messages, notices and errors

- **What happened, in one line where it can:** "Note deleted". Without the app's name, what the button says already, and reasons
  the user can't do anything about.
- **A failure is a fixed sentence:** "The note couldn't be saved". The system's own message goes to the log. **Default.** The exception is
  a reason that only the system knows and the user can act on.
- **A longer notice** says what is so, then what to do about it. Two sentences.
- **A list of several things** says which failed, and the thing's own page says why.

## Questions

- **The title is the question,** with the verb and the thing's name: "Remove Kitchen from all devices?". For several: "Remove 4 notes from
  all devices?".
- **The text says what is lost,** and what can be kept: "The note and its pictures will be deleted. A copy in your backup stays."
- **The buttons:** Cancel, then the title's verb.

## Empty states

The title says what isn't there ("No notes yet"). The text says what to do, or what the app is for, in one or two sentences.
