# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Google Photos: browse the library, open a photo, albums, search, favourites, selection actions, trash, backup settings -->

You know Google Photos for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`. Every screen, label and id below was checked on this app
(Google Photos 8.4, Android 15, portrait).

## How the interface is built
Real views with readable ids: `tab_photos`, `tab_collections`, `tab_aura`, `search_destination`,
`selected_account_disc`, `photos_overflow_icon`, `floating_selection_count`,
`photos_photofragment_components_background_photo_view`… `tap_text` works on the labels
(`Photos`, `Collections`, `Create`, `Search`, `Favorites`, `Trash`, `New album`, `Share`,
`Add to album`, `Backup`…).

## Screen map (main screen)
- Top bar: the `Google Photos` pinwheel, `Creations, new content` (`action_bar_create`),
  `Updates. New activity` (`action_bar_updates_hub`), sometimes an `Upgrade` pill
  (`upgrade_pill`), and the account button `selected_account_disc` whose description is
  `Signed in as <name> <e-mail> ⏎ … ⏎ Account and settings.`.
- **Bottom bar**: `Photos` (`tab_photos`), `Collections` (`tab_collections`), `Create`
  (`tab_aura`) and `Search` (`search_destination`).
- **Photos tab**: the `Featured memories` carousel (`carousel_items_container` with
  `photos_memories_memory_image` cards and the title in `photos_memories_memory_title`), then the
  grid of the library. **Each thumbnail is an `ImageView` whose description is
  `Photo taken on Jan 2, 2027 12:39` or `Stack taken on …`** (a burst / stack): that text is the
  only thing the tree gives you — there is no file name.
- **Collections tab**: section `Pinned` with the tiles `Favorites`, `Screenshots` and `Trash`
  (and an `Edit` button), section `On this device` with the camera and device albums, section
  `Albums` (your albums; `View all` opens the album list) and section `People`, plus a `Reorder`
  button at the bottom.
- **Create tab**: tiles `Moods`/`Collage`, `Video maker`/`Cinematic photo`, `Animation`, a `Moods`
  carousel (`Airy Minimalist`, `Night Lights`, `Crisp 35mm`…) and `Collages` with
  `Select a template` (`Style 0`, `Style 1`…).

## Opening a photo
Tapping a thumbnail opens the viewer: the photo is
`photos_photofragment_components_background_photo_view` (description `Photo taken on …`), the
header has `Navigate up`, the date (`Jan 2`) and time (`12:39`), `Favorite`
(`photos_pager_menu_favorites`) and `More options` (`photos_overflow_icon`), and the bottom bar
offers `Share`, `Edit`, `Add to` and `Trash`.
- **`More options`** of a photo: `About`, `Google Lens`, `Create`, `Copy`, `Order photo`,
  `Archive`, `Move to Locked Folder`, `Use as`, `Slideshow`, `Cast`, `Delete from device`, `Print`,
  `Help & feedback` (`action_bar_overflow_menu_item_title`).
- **`Add to`** opens a sheet with a search field (`Search all albums`), the chip `Last modified`,
  a `New album` row and the album rows (name + `N items`); `Close sheet` dismisses it. Tapping an
  album adds the photo to it at once.
- `Favorite` toggles the heart (the photo then shows up in `Favorites`).
- Every bottom action is a `View` with the description (`Share`, `Edit`, `Add to`, `Trash`) over a
  `Button` with no text.

## Selecting several photos
A **long press** on a thumbnail enters selection mode: the count appears at the top left
(`floating_selection_count`, description `N selected`, checked thumbnails have `checked=true`) and
the bottom bar becomes `Share` (`photos_allphotos_menu_item_share`), `Add to album`
(`photos_allphotos_menu_item_add_to_album`), `Create` (`photos_allphotos_menu_item_create`),
`Trash` (`photos_allphotos_menu_item_trash`) and `Order photo`
(`photos_allphotos_menu_item_print`), with a `Share To` row of suggested contacts
(`share_to_header`). `press_key back` leaves selection mode.

## Collections, albums and the trash
- `View all` under `Albums` opens the album list: the sort chip `Most recent photo`, the button
  `View as list`, a `New album` tile, then one tile per album with its name and `N items`; header
  `Albums` with `Search` and `Create album`.
- An album screen shows the album name in big letters, an optional empty state (`This album is
  empty`, `album_is_empty_state_title`), the header `Navigate up` + `More options`
  (`Select photos`, `Cast`, `Delete album`) and the bottom bar `Share`, `Add photos`, `Edit`.
- `Trash`: the banner `Items will be permanently deleted after 30 days in the trash. Learn more`,
  the grid of trashed items, a `Select` button (`photos_trash_ui_select_menu_item`) and
  `More options` → `Empty trash`.

## Search
`Search` (bottom bar) opens the search screen: a `People carousel` of the faces it knows
(`More photos of <name>.` + `More`), a list of recent searches and AI suggestions, the field
`Search or ask` and a `Voice search button`. Type a query and `press_key enter`; the results page
shows the query chip, an `Ask Photos` ask bar, `Best match` (with a `+N` tile) and `Most recent`
sections, all thumbnails described as `Photo taken on …`.

## Account, backup and settings
The account button opens Google's account screen: `Close`, the avatar (`Edit my info`), the account
name and e-mail, `Manage your Google Account`, the storage card (`NN% of 21 GB used`,
`Get storage`, `Clean up space`), and the cards `Get a Google AI plan`, `Backup`
(`Backup complete`), `Unlock the power of Google Photos`, `Free up space on this device`,
`Your data in Google Photos`, `Photos settings` and `Help & feedback`.
- **`Photos settings`**: `Backup` (`Backing up to <e-mail>`), `Notifications`, `Preferences`,
  `Sharing`, `Apps & devices`, `Privacy`, plus `Version 8.4` (`Short version: Version 8.4`) and
  `About` at the bottom.
- **`Backup settings`**: `Backup is on` (or the off screen with the button to turn it on), the
  account, `19 GB used` / `21 GB total`, `Manage storage`, `Get storage`; section
  `Backup options` (`Default Backup`, `All photos and videos in camera roll`); section
  `Preferences` (`Photos & videos quality` — `Original quality (no change to resolution)` or
  `Storage saver`; `Mobile data usage` — `Never back up using mobile data`).

## Habits and traps
- **These are the user's private photographs.** Read what is needed to answer, but do not describe
  people, faces, places, names, album names or dates that were not asked about, and never repeat
  the account name or e-mail.
- `Trash`, `Delete from device`, `Empty trash`, `Delete album` and `Move to Locked Folder` change
  real data: only when the user asks, and say what you did. `Empty trash` is final.
- Adding to an album happens on the tap: after `Add to` (or `Add to album`) look at the screen and
  confirm the album the user named before tapping it.
- Tap a thumbnail to open it and `press_key back` to come back; a long press is **selection mode**,
  not an open.
- The grid descriptions only carry the date and time (`Photo taken on …`): to answer "what is in
  this photo" you need `analyze_image` on a screenshot or the file, not the tree.
- Stacks (`Stack taken on …`) are several shots grouped under one thumbnail.
- If a tool answers that Google Photos is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.

## Quick recipes
- *"quina és l'última foto?"* → Photos tab → the first thumbnail of the grid (its description has
  the date and time).
- *"obre la foto de les 12:39"* → `tap_xy` on the thumbnail with that description → viewer.
- *"marca-la com a favorita"* → viewer → `Favorite`.
- *"afegeix-la a l'àlbum X"* → viewer → `Add to` → tap the album row `X` (confirm the name first).
- *"quins àlbums tinc?"* → Collections → `View all` under `Albums` → read the names and `N items`.
- *"busca fotos de X"* → `Search` → `type_text "X"` → `press_key enter` → read the sections
  (`Best match`, `Most recent`).
- *"quantes fotos hi ha a la paperera?"* → Collections → `Trash` → the grid rows.
- *"buida la paperera"* → only if asked → `Trash` → `More options` → `Empty trash`.
- *"tinc la còpia de seguretat activada?"* → account → `Backup` → `Backup is on` and the account.
- *"allibera espai"* → account → `Free up space on this device` (it deletes local copies already
  backed up: ask first).
