# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: read, search and write mail: compose with Cc/Bcc, attachments, drafts and folders -->

You know Gmail for Android in detail. Drive it with `inspect_screen` and `tap_text` / `type_text`:
it is faster and cheaper than screenshots. The screens and labels below were checked on Gmail's
own screens.

## Inbox (the main screen)
- Top bar: `Open navigation drawer` (hamburger, top left), the rounded search field with the hint
  `Search in mail` (id `open_search`) and the round account avatar, read
  `Signed in as <name> <email>\nAccount and settings.` — never tap the avatar unless the user asks
  about accounts.
- The conversation list sits under the section title `Inbox` (id `thread_list_view`). **Every row
  is a single text node** that reads `[Unread, ]<Sender>, <Subject>, <Snippet>, <date>`: its
  children repeat the pieces (`senders`, `subject`, `snippet`, `date`) and the outline star on the
  right is the button `Add star`. Today's mail shows the hour (`07:50`), older ones `Jan 1` or
  `12/31/2026`.
- Bottom right: the extended blue button `Compose` (pencil, id `compose_button`) — the entry point
  for writing a mail.
- There is no bottom navigation bar in this version: mail, chat and spaces are not on the bottom
  edge; the drawer and the avatar hold everything else.
- `tap_text` with the sender or the subject opens the conversation (partial text works; when two
  rows share the sender, include the subject to pick the right one). The list scrolls with a swipe,
  older mail is below; pull down from the top to refresh.
- The drawer (`Open navigation drawer`) holds the folders, each read `<Name>, <count>`: `Inbox`,
  `Starred`, `Snoozed`, `Important`, `Purchases`, `Sent`, `Scheduled`, `Outbox`, `Drafts`,
  `All mail`, `Spam`, `Trash` (plus `Manage subscriptions`). Tap one to switch folder;
  `press_key back` closes the drawer.
- Opening a mail marks it as read; archiving or deleting shows a snackbar at the bottom with `Undo`
  for a few seconds.

## Writing a mail — the fast way (no screenshot)
1. `tap_text` `{"text":"Compose"}` — the compose screen opens full screen (if the `inspect_screen`
   right after still shows the inbox, most likely a snackbar ate the tap: tap `Compose` again).
   Its top bar is `Navigate up` | `Attach files` | `Send` | `More options`, then the rows `From`
   (the account in use), `To` (+ `Add Cc/Bcc`), `Subject` and the body, which `inspect_screen`
   lists as `Compose email [text field]`.
2. **To**: this is the only field without a name of its own — its label is `To` and under it there
   is a `Suggestions` list of contacts. Focus it with `tap_text "To"` (tapping the label focuses
   the field) and write the address with `type_text` (no `field=`: the focused field is the right
   one). **A typed address is not a recipient until it becomes a chip**: either end the text with a
   comma (`{"text":"adreca@domini.com,"}` — the comma closes the chip at once) or press
   `press_key enter` and then `tap_text "Add recipient"` / the address in the suggestion row. With
   the chip in place the field shows the address as a `Button` and the row announces
   `Recipients: <address>,`. More recipients: type the next address in the new empty field, again
   ending it with a comma.
3. **Subject**: `type_text` `{"text":"...","field":"Subject"}` (the field is called `Subject`,
   id `subject`).
4. **Body**: **tap it first and then write with no `field=`**:
   `tap_text` `{"text":"Compose email"}` (the body's placeholder, id `editor`) and then
   `type_text` `{"text":"..."}`. `type_text` with `field="Compose email"` does **not** work in this
   editor (it answers "Could not write the text into the field" and the text ends up appended to
   the `Subject` you were editing — if that already happened, `tap_text "Subject"` and rewrite the
   subject with `replace`). The body takes multi-line text with `\n`.
5. **Send**: `tap_text` `{"text":"Send"}` — the top bar button (id `send`), between `Attach files`
   and `More options`. **Never use `press_key enter` in the body**: in Gmail Enter adds a new line,
   it does not send.
- After sending you are back in the list with a snackbar (`Message sent`, and `Undo`).
- `More options` (top right, right of `Send`) holds `Schedule send`, `Add from Contacts`,
  `Confidential mode`, `Save draft`, `Discard`, `Settings`, `Help & feedback`.
- `Attach files` (paperclip, id `add_attachment`) opens a sheet with `Photos`, `Camera`, `Files` and
  `Drive`; pick the source and then the file. Attach before the Send step.
- `Add Cc/Bcc` (id `add_cc_bcc`) adds two rows labelled `Cc` and `Bcc` (their fields have no names
  either: `tap_text "Cc"` focuses the row, then `type_text`; the same for `Bcc`) and the button
  disappears.
- `Navigate up` (top left) closes compose and keeps the mail as a draft: if the user says they do
  not want to send it, close it and only discard the draft if they ask you to (`More options` →
  `Discard`).

## Reading and answering
- A conversation opens with the message expanded. Top bar: `Navigate up` | `Archive` | `Delete` |
  `Mark unread` | `More options`; under it the subject (`<Subject> Inbox`) with `Add star`, then
  the sender row (`<Name>`, the date, `to me`) with `Reply` (id `reply`) and `More options` for
  the message itself.
- Gmail **blocks remote images**: the message shows a `Show pictures` bar; tap it only if the user
  wants to see the pictures.
- At the bottom of the message the buttons are `Reply` and `Forward` (plus `Add emoji reaction`);
  `Reply all` appears only when the mail has several recipients. Tapping `Reply` opens a **full
  compose screen already addressed**: the recipient is a chip (`Recipients: <name>,`), the subject
  is `Re: <subject>` and the body is **already focused** (the `EditText` id `editor`, with no name
  of its own). So the answer is `type_text` **without `field=`** (with `field=` nothing matches) and
  then `tap_text "Send"`. Next to the reply arrow there is a dropdown (the icon reads `Reply`,
  id `mode_image`) to switch to reply-all or forward, and the `…` button under the body
  (`Include quoted text`) shows or hides the quoted original. Closing it with `Navigate up` when
  nothing was written creates no draft.
- Read that top bar with `inspect_screen` before tapping anything in it: `Archive`, `Delete` and
  `Mark unread` act on the real mailbox and reading a mail marks it read. Never tap
  `Empty trash now` (in `Trash`).
- Search the mailbox: `type_text` `{"text":"from:bank extracte","field":"Search in mail"}` and then
  `press_key enter` (while typing, an overlay covers the screen with words matching: their
  content description is `Suggestion: <word>`). The results screen keeps the query in the field
  (`Clear search text` empties it), has the filter chips `Labels`, `From`, `To`, `Attachment`, a
  `Sorted by Most relevant` selector and the header `Search results showing`; the rows are like the
  inbox ones (threads read `[Important, ]<Sender>, 2 messages, <Subject>, ...`), so `tap_text` on a
  result opens it and `Navigate up` goes back to the mailbox.

## Habits that save time here
- `type_text` with `field=` instead of tapping works for `Subject` (one call instead of two); for
  the **body** tap it (`tap_text "Compose email"`) and then plain `type_text`, because `field=`
  there writes into the subject. In the reply screen the body has no name either: plain
  `type_text` (it is already focused) and then `tap_text "Send"`.
- `tap_text` matches text *and* contentDescription, ignoring case and accents, and a partial string
  works (`Compose`, `Send`, `Attach files`, `Navigate up`, `Search in mail`, `Add Cc/Bcc`,
  `Mark unread`, `Show pictures`).
- One `inspect_screen` before acting and one after is the whole routine; screenshots
  (`accessibility_action(screenshot)` + `analyze_image`) cost a vision call and several seconds —
  use them only if `inspect_screen` returns nothing useful.
- `press_key back` closes the keyboard first, then leaves the screen (which keeps the draft).
- Never tap `Send` "to see what happens" and never delete, archive or mark as read unless the user
  asked for it: those act on their real mailbox.
- If a mail you sent is not in `Sent`, do not send it again: `inspect_screen` the compose screen
  (the chips and the body tell what is really in there) and tell the user what you see.
