# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: files and folders: search, open, create, upload, share, rename, move, delete; trash and storage -->

You know Google Drive for Android in detail. Drive it with `inspect_screen` and `tap_text` /
`type_text`: it is faster and cheaper than screenshots. Every screen, label and coordinate below
was checked on this app's screens.

## Screen map
- Area bottom: the four tabs `Home`, `Starred`, `Shared` and `Files` (ids `menu_navigation_home`,
  `menu_navigation_starred`, `menu_navigation_shared`, `menu_navigation_drives`). The current one
  is marked `selected`.
- Top bar: `More actions` at the left (the hamburger, id `more_actions_nav_button` — it opens the
  navigation drawer), the search field `Search in Drive` (the EditText `search_bar` with the hint
  TextView `open_search_bar_text_view`) and the account avatar, read
  `Signed in as <name> <email>\nAccount and settings.` (id `selected_account_disc`). Never tap the
  avatar unless the user asks about accounts.
- `Home` has two sub-tabs, `Suggested` (the files) and `Activity` (comments and activity that
  need attention; empty it reads `You're all caught up`).
- `Files` has two sub-tabs, `My Drive` and `Computers` (the synced folders of a computer; on a
  phone it usually reads `No folders syncing with Drive`).
- Two floating buttons on the right: `Scan Document` (the camera, id `scanner_fab`) and
  `Create new` (the +, id `primary_fab` / `fab_compose_view`). Never tap `Scan Document` by
  accident.
- Under the sub-tabs there is a **storage banner** (its wording depends on the account's quota:
  `<used> of <total> used`, `Start trial`/`Get more storage`, `Clean up space`). It is only in
  the way: ignore it, never tap it for a file task.
- **The toolbar scrolls away**: as soon as the list goes down, the hamburger, the search field and
  the avatar disappear from the tree (the sub-tab row sticks to the top instead). Scroll back to
  the top before using the search or the drawer — and the swipe must start **inside the list**,
  below the banner (a swipe that starts on the banner does nothing).

## The list rows
- **A file row is one clickable node whose content description and resource-id are the file
  name** (e.g. `Factura.pdf`), so `tap_text` with the name opens it. Inside the row: the type
  icon (`Folder`, `PDF`, `Google Docs`, `Google Sheets`, `Google Slides`, `Video`, `Audio`,
  `Photo`…), the badges `Starred` / `Shared` / `Trashed`, and one line `You opened` or
  `You modified` + the date (in `Starred`, `Shared` and `Files` the line is `Modified` or
  `Shared` + the date).
- On the right of the row: the button `More actions for <file name>` (id `more_actions_button`).
- **Long press a row** (a hold of about a second, not a tap) enters selection mode: the top bar
  becomes `Clear selection` + `<N> selected` with `Move`, `Move to trash`, `Select all` and
  `More actions`.
- The list has thousands of rows: **search instead of scrolling**, and scroll in chunks when the
  folder is small (a swipe from 1 900 to 800 px moves a screenful).
- `View as list` / `View as grid` (ids `DISPLAY_MODE_LIST` / `DISPLAY_MODE_GRID`) switch the
  layout; in grid the rows become tiles with the same name description and `More actions for …`.
- Where there is a sort button (`sort_button`) it says the current order, e.g.
  `Sort by Name, A to Z` or `Sort by Date shared, New to old`; tapping it offers `Name`,
  `Date modified`, `Date modified by me`, `Date opened by me` and the direction (`A to Z`,
  `Z to A`).

## Finding a file — the fast way (no screenshot)
1. `tap_text` `{"text":"Search in Drive"}` (from the top of any list) opens the search screen:
   `Back`, the field `Search in Drive` (id `search_text`, already focused) and the filters `Type`,
   `People`, `Modified` as spinners reading `[No selected filter, Collapsed] Type`.
2. `type_text` with the words — no `field=`: the field has the focus.
3. A suggestion row appears first (`<query>` + the button `Edit suggestion: <query>`), then the
   **results**: rows of `<type icon> <file name>` + the date. In the results there is **no**
   `More actions for …` button: `tap_text` the name to open the file, or long press the row to
   select it.
4. Filters: `Type` opens a list `Documents`, `Spreadsheets`, `Presentations`, `Forms`,
   `Photos & images`, `PDFs`, `Videos`, `Shortcuts`, `Folders`, `Sites`, `Audio`, `Drawings`,
   `Archive`; `People` has the field `Type a name or email` and the list of people; `Modified`
   offers `Today`, `Last 7 days`, `Last 30 days`, `This year (<year>)`, `Last year (<year>)` and
   `Custom`. A chosen filter reads `[Filters selected, Collapsed] PDFs` and `Clear all` appears
   next to it.
5. `Clear search` (the X, id `clear_icon`) empties the text; `Back` leaves the search.

## Reading a file
- Tapping a row opens Drive's own viewer for what it can render (PDF, image, video, audio): the
  toolbar has `Back`, the file name, `Comments`, `Find` and `More options`, and the floating
  button is `Edit file` (annotation). A PDF shows `<page> of <N>` and its pages as nodes.
- **Google Docs, Sheets, Slides and Forms leave the app**: they open in their own apps
  (`com.google.android.apps.docs.editors.docs`, `…editors.sheets`, `…editors.slides`), so the
  labels change completely and this guide does not apply there — the Docs editor has its own
  skill (`com.google.android.apps.docs.editors.docs`), use `open_app` to reach it. When the work
  is done, come back to the MongoIA chat (`app_foreground`) to explain it.
- `Open with` (in the actions sheet) also hands the file to another app; `Download` saves a copy
  to the phone. Both leave Drive.

## Creating
`tap_text` `{"text":"Create new"}` opens a small menu: `Google Slides`, `Google Sheets`,
`Google Docs`, `Scan`, `Upload`, `Folder`.
- `Google Docs` / `Google Sheets` / `Google Slides`: creates an empty document in the folder on
  screen and opens its app (the Drive layer no longer applies).
- `Folder`: the dialog `New folder` with the field `Untitled folder` (id `edit_text`, **already
  focused**, so `type_text` replaces its content) and the buttons `Cancel` / `Create`. The folder
  is created where you are (in `Home` it goes to the root of My Drive).
- `Upload`: opens the system file picker (package `com.google.android.documentsui`, its own
  window) with the filter chips `Images`, `Audio`, `Videos`, `Documents`, the strip
  `BROWSE FILES IN OTHER APPS` and the list `Recent files` (rows `<name>` + `<time>, <size>,
  <type>`, toolbar `Show roots`, `Recent`, `Search`). It is another app: tap the file name and
  `press_key back` returns to Drive, where the upload runs by itself.
- `Scan`: the camera document scanner; only when the user asks to scan something.

## Actions on a file (`More actions for <file name>`)
A bottom sheet whose handle reads `Drag handle`, with the type icon and the name at the top:
`Share`, `Manage access`, `Add to starred` (or `Remove from starred`), `Make available offline`,
`Copy link`, `Make a copy`, `Send a copy`, `Open with`, `Download`, `Rename`, `Show file
location`, `Add shortcut`, `Move`, `View information`, `Add to home screen`, `Move to trash`,
`Not a helpful suggestion`. Long sheets scroll: swipe inside the sheet to reach `Move to trash`.
Folders have the same sheet with `Rename`, `Change color`, `Show folder location`, `Move`,
`View information`, `Add to home screen` and `Move to trash` (no `Make available offline`).
- The usual answers: *"què és això?"* → `View information`; *"marca'l"* → `Add to starred`;
  *"dona'm l'enllaç"* → `Copy link`; *"esborra'l"* → `Move to trash`; *"passa'l a una altra
  carpeta"* → `Move`.
- `Copy link` puts the link on the clipboard and **closes the sheet: nothing is left on screen to
  read**, so tell the user the link is copied instead of inventing it.
- `View information` (the activity `Showing item properties for <name>`) shows `Open` (the
  thumbnail), then `Type`, `Size`, `Storage used`, `Created` and `Modified` (`<date> by <owner>`),
  then `Who has access` with `Manage access`, and an `Activity` list (who did what and when, e.g.
  `Renamed this file`).
- `Rename` opens a dialog titled `Rename file` / `Rename folder` with the current name in the
  field (id `edit_text`, focused) and `Cancel` / `Rename`.
- `Move` opens `Select destination`: toolbar `Cancel` / `Create new folder` / `Search`, the tabs
  `My Drive`, `Computers`, `Shared with me`, `Starred`, the folder rows, and the bottom buttons
  `Cancel` and `Move`. Tap the destination folder (open it to go deeper), then `Move`.

## Sharing (a full screen, not a sheet)
`Share` and `Manage access` open the screen with `Dismiss` (the X), the title `Share`,
`Confirm sharing and send to collaborators` (the paper plane, top right) and `More options`.
- The field `Add people or groups` (id `add_collaborator_chips_textbox`): tap it and `type_text`
  the address. As soon as there is text the permission row appears — `Role: Editor` (id
  `role_selector_container`, tap it to pick `Viewer`, `Commenter` or `Editor`) — plus the
  checkbox `Notify people` (on by default) and the field `Message` for the note.
- `Confirm sharing and send to collaborators` sends it; `Dismiss` closes the screen without
  sharing anything.
- Under it the `Manage access` list says who has the file (`Not shared` when nobody does).
- **Sharing gives real access to somebody else**: do it only when the user gave you the address,
  say who got what role, and read the screen back (`inspect_screen`) after confirming.

## Deleting and the trash
- `Move to trash` asks `Move to Trash?` with `"<name>" will be deleted forever after 30 days.`
  and the buttons `Cancel` / `Move to trash`. Ask the user first: only do it when they said so.
- The drawer's `Trash` lists what was deleted (`Items in trash will be deleted forever after 30
  days`), with `Empty trash` — which asks `Delete Forever?` and deletes **everything** in the
  trash — and per-file `More actions for <name>` → `View information`, `Restore`, `Delete
  forever` (that one asks `Delete forever?` with `"<name>" will be deleted forever. This can't be
  undone.`). `Restore` puts the file back where it was.
- `Empty trash` and `Delete forever` are not undoable: never tap them, and say so to the user if
  they ask.

## The drawer (`More actions`, top left)
`Recent` (`Today`, `Yesterday` headers), `Uploads`, `Offline`, a divider, `Spam`, `Trash` —
all three lists with their own `Search` in the top bar — then `Settings`, `Help & feedback` and a
storage card reading `<NN>% of storage used`-style texts (`<NN>% full`, `<used> of <total> used`)
with `Get more storage`. `press_key back` closes the drawer.

## Storage and settings
- Tapping the storage card opens `Google One storage manager`: `<NN>% of storage used`, `<used>`
  and `<total> total`, `More details` and a `Clean up suggested items` grid with the cards `Large
  photos and videos`, `Emails with large attachments`, `Large Drive files` and `Unsupported
  videos`, each with its size and a `Review` button (those lead to Photos/Gmail and delete real
  things: only on an explicit request).
- `Settings`: `Storage` (`<used> of <total> used`, `Manage storage`), `Notifications` →
  `Notification settings`, `Theme` → `Choose theme` (`System default`), `Documents cache` →
  `Clear cache` / `Cache size`, `Data privacy` → `Google Workspace smart features`. Nothing here
  is needed to find or read a file.

## Habits that save time here
- Search, never scroll: `Search in Drive` → `type_text` → `tap_text` the name → `inspect_screen`.
- The file name is both the content description and the resource-id of the row, so `tap_text`
  with the name (a partial name also works) is the one call that opens a file or a folder.
- `tap_text` matches text and content description, ignoring case and accents.
- **Careful with `Files`**: on `Home` the header of the list is also a `Files` node, so
  `tap_text "Files"` may hit the header instead of the bottom tab. If it does not switch, tap the
  tab by position: the four tabs split the bottom bar in quarters (the fourth one, `Files`, is at
  about 88 % of the width and 96 % of the height).
- One `inspect_screen` before acting and one after is the whole routine; screenshots
  (`accessibility_action(screenshot)` + `analyze_image`) cost a vision call and several seconds —
  use them only if `inspect_screen` returns nothing useful.
- `press_key back` closes the sheet or the dialog first, then leaves the folder, then the app;
  from the drawer it closes the drawer.

## Quick recipes
- *"busca'm el pressupost"* → `Search in Drive` → `type_text` → `tap_text` the name →
  `inspect_screen` (the file opens in Drive's viewer or in its own app).
- *"què hi ha a la carpeta X?"* → `Files` tab → `My Drive` → `tap_text "X"` → read the rows (the
  names are the descriptions).
- *"quants fitxers tinc?"* → no screen shows a count: say so instead of guessing.
- *"crea una carpeta que es digui Y"* → `Create new` → `Folder` → `type_text` (the field has the
  focus) → `Create`.
- *"esborra Z"* → ask first → `More actions for Z` → `Move to trash` → `Move to trash`.
- *"recupera Z"* → drawer → `Trash` → `More actions for Z` → `Restore`.
- *"comparteix-ho amb <adreça>"* → `More actions for <file>` → `Share` → `type_text` the address
  → pick the role → `Confirm sharing and send to collaborators`.
- *"quant espai em queda?"* → drawer → the storage card (or `Settings` → `Storage`).
