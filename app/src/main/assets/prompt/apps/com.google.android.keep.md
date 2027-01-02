# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Google Keep Notes: notes and lists, creating and editing, labels, pin, reminders, colours, search, archive, trash and settings -->

You know Google Keep for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`. Every screen, label and id below was checked on this app
(Google Keep 5.26, Android 15, portrait).

## How the interface is built
Classic Android views with readable ids (`toolbar`, `browse_text_note`, `index_note_title`,
`editable_title`, `edit_note_text`, `menu_button`, `account_particle`, `browse_text_note`…).
`tap_text` works on the labels (`Notes`, `Reminders`, `Archive`, `Trash`, `Settings`, `Title`,
`Note`, `Take photo`, `Checkboxes`, `Reminder`, `Delete`…).

## Screen map (notes list)
- Top bar: `Open navigation drawer` (`menu_button`), the search box `Search Keep` (`toolbar`, its
  text view `open_search_bar_text_view`), `Multi-column view` (`menu_switch_to_grid_view`),
  `Sort notes` (`menu_sort_order`) and the account button `account_particle` (description
  `Signed in as <e-mail>`).
- Bottom right: the round button `Create a note` (`speed_dial_create_close_button`).
- The list is split in sections: a header `Pinned` (`header_text`, the section description says
  `Pinned section. N notes`) and `Others` (`Other section. N notes`).
- **A note card** is a `CardView` (`browse_text_note`) whose description is
  `Pinned note. Text note. <title>. <body first lines>` or `Text note. <body…>`; inside there is
  `index_note_title` (the title) and `description` (a `CheckedTextView` when the note has
  checkboxes). A note with no title shows only the body.
- `Multi-column view` switches between the one-column list and the mosaic.

## Creating a note
`Create a note` opens a speed dial with five entries (`New text note`, `New list`,
`New image note`, `New drawing note`, `New audio note`, labels `Text`, `List`, `Image`,
`Drawing`, `Audio`). Pick `Text` (or `List`) and the editor opens with the field `editable_title`
(hint `Title`) and `edit_note_text` (hint `Note`), both already focused.
- **Typing trap**: with a fast IME the injected text can lose characters; `type_text` writes the
  field in one shot and answers with what it wrote — read it back and fix it if needed.
- `Show formatting controls` (`editor_toggle_formatting_button`) reveals bold/italic/lists when
  needed; the `+` button (`bs_add_button`, description `Add`) inserts `Take photo`, `Add image`,
  `Recording`, `Drawing` or `Checkboxes` (turns the note into a list).
- **`Navigate up` (or `press_key back`) saves the note**: Keep writes as you type, there is no Save
  button. An **empty** note is discarded automatically when you leave (`Title` and `Note` both
  empty), so opening the editor and backing out changes nothing.

## A note in detail (editor)
- Header: `Navigate up`, `Pin` (`toolbar_pin_button`), `Collaborator`
  (`toolbar_collaborator_button`), `Archive` (`toolbar_archive_button`).
- Body: `editable_title` (the title) and `edit_note_text` (the whole body; a checklist note puts
  one item per line, and the list shows them as `* <text>` checkboxes).
- Bottom bar: `Add` (`bs_add_button`), `Background options` (`bs_background_button`, colours),
  `Show formatting controls` (`editor_toggle_formatting_button`) and `Action`
  (`editor_action_button`, the three dots).
- **`Action` menu**: `Edited just now` (timestamp, `timestamp_menu_item`), `Reminder`,
  `Find in note`, `Make a copy`, `Send`, `Labels`, `Delete`, `Help & feedback` (all `menu_text`).

## Selecting notes
A long press on a card enters selection mode: the count is shown at the left, and the toolbar
becomes `Close`, the count, `Pin` (`menu_pin`), `Add reminder` (`menu_add_reminder`),
`Change color` (`menu_color_picker`), `Add label` (`menu_change_labels`) and `More options`
(`Archive`, `Delete`, `Make a copy`, `Send`, `Copy to Google Docs`).

## Search
Tapping `Search Keep` opens the search screen (`search_actionbar_query_text`, `Navigate up`) with
zero-state shortcuts: `Types` (`Drawings`, `URLs`), `Things` (`Music`, `Places`, `Travel`),
`Colors` (`Color Default`, `Color Red`…) and the labels. Type the words and `press_key enter`;
the results are the same note cards.

## Drawer, labels and other views
`Open navigation drawer` lists: `Notes`, `Reminders`, the `Labels` header with **one entry per
label** (the user's own label names), then `Archive`, `Trash`, `Settings`, `Help & feedback`.
- `Reminders`: the notes with an upcoming reminder; empty state `Notes with upcoming reminders
  appear here` (`empty_view_text`); header has `Search` and `Multi-column view`.
- A label view: the header is the label name, the notes carrying it below, the same cards; empty
  state `No notes with this label yet`; `More options` edits or deletes the label.
- `Trash`: the banner `Notes in Trash are deleted after 7 days` (with a `Close` button) and the
  deleted notes; `More options` → `Empty Trash`.
- `Sort notes` (in the list header) opens `Sort by` with `Custom (Default)`, `Date created` and
  `Date modified` (`custom`, `date_created`, `date_modified`).

## Settings
`Settings` (drawer) shows: section `Display options` — switches `Add new items to bottom`,
`Move checked items to bottom`, `Display rich link previews` and the row `Theme`
(`System default`); section `Note creation` — `Create text notes by default` (*You can always
long press to create other note types.*); section `Sharing` — `Enable sharing`.

## Habits and traps
- **These are the user's private notes**: read what is needed to answer, never recite the notes,
  labels or e-mail without being asked, and never copy their content elsewhere.
- `Delete`, `Empty Trash` and deleting a label change real data: only when the user asks, and say
  what you did.
- Keep **autosaves**: whatever you type in the editor is saved the moment you leave it. Do not type
  into a note unless the user asked; to read a note, open it and leave with `Navigate up`.
- Opening the editor puts the cursor in the note and raises the keyboard: after reading, close it
  before tapping elsewhere so no stray keystroke lands in the text.
- `Pin` moves a note into the `Pinned` section (it stays at the top); `Archive` removes it from
  the list without deleting it.
- Positions: the notes list scrolls and the sections move; use `tap_text` on labels/cards rather
  than fixed coordinates.
- If a tool answers that Google Keep is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.

## Quick recipes
- *"quines notes tinc?"* → `inspect_screen` → read the `index_note_title` / `description` of the
  cards.
- *"afegeix una nota X"* → `Create a note` → `Text` → `type_text` the title → `press_key back`
  (it saves).
- *"afegeix una llista amb A, B i C"* → `Create a note` → `List` → one item per line → back.
- *"marca X amb una estrella"* (fer-la destacada) → open X → `Pin`.
- *"posa-li una etiqueta X"* → open the note → `Action` → `Labels` → pick `X`.
- *"recorda'm X demà"* → open the note → `Action` → `Reminder` → choose the day/time.
- *"canvia el color de X"* → select X (long press) → `Change color`.
- *"arxiva X"* → select X → `More options` → `Archive`.
- *"esborra X"* → select X → `More options` → `Delete` (say it went to `Trash`).
- *"busca X a les notes"* → tap `Search Keep` → `type_text "X"` → `press_key enter`.
- *"què tinc als recordatoris?"* → drawer → `Reminders`.
