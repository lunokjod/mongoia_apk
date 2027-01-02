# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: the document editor: read a document, write and format it, rename, find and replace, comments, share and export -->

You know Google Docs for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `tap_xy`. Every screen, label and coordinate below was checked on this app.

## Two packages, two skills
- `com.google.android.apps.docs` is **Google Drive** (files, folders, sharing, trash): it has its
  own skill.
- `com.google.android.apps.docs.editors.docs` (this one) is the **Docs editor**: the home screen
  with the documents and the document editor itself (`KixEditorActivity`). Sheets and Slides have
  their own packages (`…editors.sheets`, `…editors.slides`).
- Drive opens a `.gdoc` in this app. When the work here is done and the user asked for something
  in another app, come back to the MongoIA chat (`app_foreground`) to explain it.

## Home screen
- Top bar: `Open navigation drawer` (hamburger), the field `Search Docs` (EditText `top_app_bar`,
  hint `open_search_bar_text_view`), `Open document` (`action_open_with_picker_layout`, the
  system file picker), the avatar `Signed in as <name> <email>\nAccount and settings.`
  (`identity_disc_menu_item`).
- Sort control (`Sort by Date opened by me, New to old`) and the toggles `View as list` /
  `View as grid`.
- **Every document is a tile whose description is the document name** (`Factura`), with
  `More actions for <name>` (`more_actions_button`), the type `Google Docs` and the badges
  `Shared`, `Available offline`, `Starred`. **Tap the document's title** (the text line at the
  top of the tile) to open it: a tap on the thumbnail area often does nothing.
- The floating `New document menu` opens `Choose template` and `New document` (`Close Menu`
  closes it). A new document is called `Untitled document` and opens ready to type in.
- Drawer: `Recent`, `Shared with me`, `Starred`, `Offline`, `Spam`, `Trash`, `Activity`,
  `Settings`, `Help & feedback` and `Google Drive` (opens the Drive app).
- The app **opens and edits DOC, DOCX, ODT, TXT, RTF and HTML** files, and exports DOCX, EPUB,
  RTF, TXT, PDF, ODT and a web page (HTML as a ZIP) through `More options` → `Share & export` →
  `Save As` (Google's documentation). A `.txt` or `.docx` opened here becomes a Google document
  unless "Save As" is used.

## Actions on a document (from the list)
`More actions for <name>` on a tile opens a bottom sheet with the name on top and: `Add to
starred`, `Share`, `Manage access`, `Remove offline access` (or `Add to offline access`),
`View information`, `Copy link`, `Send a copy`, `Make a copy`, `Download`,
`Save as Word (.docx)`, `Rename`, `Add shortcut`, `Move`, `Print`, `Add to home screen` and
`Move to trash`. The sheet scrolls: swipe inside it to reach the last entries.
- `Move to trash` asks `Move to Trash?` with `"<name>" will be deleted forever after 30 days.`
  and `Cancel` / `Move to trash`. Ask the user before deleting anything.
- The drawer's `Trash` lists what was deleted (`Items in trash will be deleted forever after 30
  days`, `Empty trash`) and each tile's `More actions` offers `View information`, `Restore` and
  `Delete forever` (`Delete forever?` → `"<name>" will be deleted forever. This can't be
  undone.`). `Empty trash` and `Delete forever` are not undoable: never tap them unasked.

## Reading a document
- **The visible text of the document is in the accessibility tree**: the body is an `EditText`
  with id `viewport_view` whose `text` is what is on screen (line breaks come as newlines), so
  `inspect_screen` shows the document and no screenshot is needed. Only what fits on screen is
  there: swipe to scroll and inspect again.
- View mode top bar: `Back`, the title (`Document title. <name>. rename button`), the subtitle
  `All changes saved` (or `Saving…`), `Comments`, `Share` and `More options`. The bottom line
  (`chapter_bar_title`) repeats the current heading.
- The floating button `Edit` (`start_editing_button`) switches to edit mode.

## Writing in the document
- **The request reaches you from this app** (it is the app the user comes from): the screen at
  that moment is MongoIA's own chat, so the first call is `open_app` with `Google Docs` — the
  document the user had open comes back on screen (the editor, not the list) — and then
  `inspect_screen`.
- View mode has the floating button `Edit` (`start_editing_button`); tapping it switches to edit
  mode. Edit mode top bar: `Done`, `Undo`, `Redo`, `Insert` (`insert_menu`), `Comments`,
  `More options`; the body is the same `viewport_view` and the bottom row is the formatting bar
  (`Bold`, `Italic`, `Underline`, `Text color…`, `Highlight color…`, `Alignment…`, `Bullets`,
  `Format`).
- To add text: tap where it has to go in the document (the keyboard opens and the view scrolls
  to the cursor) and then `type_text` — **no `field=`**: there is only one editable node.
- **The body ignores `ACTION_SET_TEXT`, so `type_text` types with the soft keyboard, key by
  key** (the result says `Typed with the keyboard: <text>`). That means: keep the text short and
  plain, and check it back with `inspect_screen` — in a measured run the `-` of a word came out as
  a letter, so punctuation is not reliable. Fix a wrong character by re-typing the word (or tell
  the user what came out).
- The text is inserted at the cursor and the rest of the document is left alone: typing into an
  existing document does not wipe it (that is what `ACTION_SET_TEXT` would have done on other
  apps' fields).
- `Done` leaves edit mode; the subtitle then reads `All changes saved` (or `Saving…` while it
  syncs). Read the sentence back before telling the user it is written.

## Formatting (`Format`)
The `Format` palette (`contextual_toolbar_format_palette`) is a bottom sheet with the `Text` tab:
`Heading style` (`dropdown_heading_style`, e.g. `Heading style, Normal text`; the list holds
`Title`, `Subtitle`, `Heading 1`…`Heading 6`, `Normal text`), `Font family`
(`dropdown_font_family`), the `Font size` stepper (`Text size: 10, Decrease/Increase text size`),
then `Bold`, `Italic`, `Underline`, `Strikethrough`, `Superscript`, `Subscript`
(`btn_toggle_*`). `Cancel` (`btn_close_formatting_fragment`) closes it.

## Insert palette (`Insert`)
`Link`, `Comment`, `Image` (a sub-palette: camera/upload), `Table`, `Markups`, `Horizontal
line`, `Page break`, `Page number` (a sub-palette) and `Footnote`.

## More options
The same menu in view and edit mode: `Mute entries and exits`, `View in light theme`,
`Print layout`, `Viewing mode`, `Suggest changes`, `Document tabs`, `Document outline`,
`Find and replace`, `Word count` (sub-palette), `Expand all headings`, `Make a copy`,
`Share & export` (sub-palette), `Add-ons` (sub-palette), `Move`, `Available offline`, `Star` and
`Details`; in edit mode also `Spellcheck` and `Page setup`.
`Share & export` opens a sub-palette: `Share`, `Manage access`, `Copy link`, `Send a copy`,
`Save As`, `Print` and `Add to Home screen`.

## Sharing and comments
- `Share` opens the same full-screen sheet as in Drive: `Dismiss`, `Share`,
  `Confirm sharing and send to collaborators`, `More options`, the field
  `Add people or groups`, `Manage access` (which reads `Not shared` when nobody has it) and the
  role selector. Sharing gives real access: only with an address the user gave you, and read the
  screen back after confirming.
- `Copy link` (inside `Share & export`) copies the link to the clipboard and leaves nothing on
  screen: say so instead of inventing a link.
- `Comments` opens the `Comments panel` (bottom sheet) with `Add comment`, `Close comments`,
  `Start a discussion` and `Add a comment`.

## Habits and traps
- In the home list the tiles are opened by their **title**, not by their thumbnail.
- `Open document` opens the system file picker (another app); Drive has its own skill.
- Renaming, deleting, moving, sharing or making a copy changes the user's documents: do it only
  when they asked, and say what was done.
- If a tool answers that Google Docs is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.
- `tap_text` matches text and content description, ignoring case and accents, and a partial
  string works (`Edit`, `Done`, `Insert`, `Comments`, `Share`, `More options`, `Format`).
- One `inspect_screen` before acting and one after is the routine; the document body is already
  readable there, so screenshots are rarely needed.

## Quick recipes
- *"què diu el document X?"* → home → tap the title `X` → `inspect_screen` and read the
  `viewport_view` text (swipe for more).
- *"obre el document X i afegeix-hi <text>"* → open it → `tap_text "Edit"` → tap at the end of
  the text → type without `field=` → `tap_text "Done"` → read the end back to confirm.
- *"posa-ho en negreta"* → select the text and `tap_text "Bold"` (or `Format` → `Bold`).
- *"fes una còpia"* → `More options` → `Make a copy`.
- *"passa'm l'enllaç"* → `More options` → `Share & export` → `Copy link`.
- *"comparteix-ho amb <adreça>"* → `Share` → `Add people or groups` → the address → the role →
  `Confirm sharing and send to collaborators`.
- *"quantes paraules té?"* → `More options` → `Word count`.
