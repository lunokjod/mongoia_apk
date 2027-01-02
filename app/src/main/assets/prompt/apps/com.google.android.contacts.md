# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: find, read, create, edit, favourite and delete contacts; labels, filters and accounts -->

You know Google Contacts for Android in detail. Drive it with `inspect_screen` and `tap_text` /
`type_text`: it is faster and cheaper than screenshots. Every screen, label and coordinate below
was checked on this app.

## Screen map
- Bottom navigation: `Contacts` (the list, the screen the app opens on), `Highlights`
  (favourites, suggestions, birthdays, recents) and `Organize` (account, sync, merge, backups).
  In the tree they are the nodes `Contacts` (id `contacts`), `Highlights` (id `highlights`) and
  `Organize, New notification` (id `nav_organize`).
- Top bar: the search field `Search contacts` (id `open_search_bar`) and the account avatar, read
  `Signed in as <name> <email>\nAccount and settings.`.
- Under the search field: `All contacts` (account/source filter, a bottom sheet), `View labels`
  (the labels sheet) and `Show list filters` (the chip row).

## Contacts tab (the list)
- `Your info` + the user's own name (+ `Share`), then the `Favorites` section, then the contacts
  in alphabetical order with letter headers (`A`) — **each contact is one text node with its
  name** (`Anna Puig Serra`), so `tap_text` with the name opens it.
- The blue **+** button at the bottom right is `Create contact` (id `floating_action_button`).
- **Long-press a row** (a selection gesture, not a tap) enters selection mode: the bar shows
  `1 selected`, `Close`, `Share`, `Delete` and `More options` → `Select all`.
- The list holds hundreds of contacts: **search instead of scrolling**.

## Finding a contact — the fast way (no screenshot)
1. `tap_text` `{"text":"Search contacts"}` — the field becomes a real search box (its id changes
   to `open_search_view_edit_text`) and the keyboard opens.
2. `type_text` `{"text":"Anna"}` — no `field=`: the search field is focused.
3. The results are plain rows with the contact name; `tap_text` `{"text":"Anna Puig Serra"}`
   opens the contact. The search is live and forgiving (accents, partial words, second surnames).
4. `Clear text` (the X, id `open_search_view_clear_button`) empties it; `Back` (id/desc `Back`,
   top left) leaves the search and returns to the list.

## Reading a contact
The detail screen, top to bottom:
- Top bar: `Navigate up` (back), the star (`Add to Favorites` / `Remove from Favorites`),
  `Edit contact` (the pencil, id `menu_insert_or_edit`) and `Scroll to Contact settings` (the
  gear, id `menu_settings`).
- The photo (`Contact photo`), the name in big letters and the company/role line under it.
- Action row: `Call`, `Message`, `Make video call`, `Email`, `Share location` — these **leave the
  app** (dialer, Messages, Gmail, Maps); never tap them just to read a number.
- A calling-card promo (`Try adding a calling card`, `Close calling card promo banner`) — ignore
  it or close it.
- The **labels** of the contact as chips (`Family`, `Work`…).
- One block per **phone**: the number as text, spaced digits (e.g. `123 456 789`) and its label under it
  (`Home · Default`, `Mobile`, `Work`…), with `Make video call <label> <number>` and
  `Message <label> <number>` buttons on the right.
- One block per **email** (address + `Other`/`Home`/`Work`) and per **address** (multiline text +
  its label + `directions to location …`).
- `Recent activity` (calls and messages with that contact).
- Scrolling down reaches the settings part (the gear jumps here): `Verify end-to-end encryption
  with this contact`, `Share contact`, `Add to home screen`, `Move to another account`,
  `Send to voicemail`, `Block numbers`, `Delete`, `Contact info from <account>`,
  `Help & feedback`, `Report profile content`.
- To answer "what is X's phone?" read the number line with `inspect_screen`: it is the text right
  above its label (`Mobile`, `Home · Default`).

## Creating a contact (no screenshot)
1. `tap_text` `{"text":"Create contact"}` — the form titled `Create contact` opens.
2. Top bar: `Cancel` (the X), `Save` (top right), the star `Add to Favorites` and
   `More options for contact menu` (only `Help & feedback`).
3. `Picture & calling card` card: `Add contact photo`, `Add calling card`,
   `More options for photo editor menu` — never needed for a plain contact.
4. **Name**: `type_text` `{"text":"Anna Puig","field":"Name"}` (the field's content description
   is `Name`, so `field=` finds it). The chevron next to it (`Show more`) splits the name into
   `First name`, `Middle name` and `Last name` (each row gets a `Delete <part>` button).
5. `Company` (the field's hint).
6. **Phone**: the field already holds the country prefix (`+34`, with the flag reading
   `Spain +34`) and has **no name of its own in the tree** (its text is `+34`), so `field=` does
   not find it. Scroll until the row is on screen, `tap_xy` on the field — or `tap_text` the label
   `Phone (Mobile)`, which sits inside it — and then `type_text` the plain number, e.g.
   `123456789`; the app adds the country prefix and groups the digits. The `⊖` button on the right deletes the
   row (`Delete Mobile phone: +34…`) and `Add phone` adds another one.
7. `Notes` (a text area) and `Add more info` at the bottom for the rest of the fields.
8. `tap_text` `{"text":"Save"}` writes the contact and opens its detail screen. `Cancel` (the X)
   throws the whole form away.
- The keyboard shrinks the form: `inspect_screen` again before tapping anything below the fold,
  and `press_key back` closes the keyboard without leaving the form.

## Editing a contact
`tap_text` `{"text":"Edit contact"}` (or the pencil) opens the same form with the values filled in
(the fields then read `<value>, <label>`; the name may already be split into
`First name`/`Middle name`/`Last name`). Change what is needed and `Save`; `Cancel` leaves the
contact as it was.

## Favourites
- In the detail: the star `Add to Favorites` / `Remove from Favorites`.
- In the form: the star next to `Save`.
- In `Highlights`: the `Favorites` header has an `Add` button.
- Favourites are the section at the top of the Contacts list.

## Deleting (ask the user first)
- From the detail: `Scroll to Contact settings` (the gear) then `tap_text` `{"text":"Delete"}`.
  The confirmation depends on where the contact lives:
  - phone-only contact → `Delete contact?` / `This contact will be permanently deleted from your
    device`, buttons `Cancel` and `Delete`;
  - contact synced with a Google account → `Move to Trash?` / `This contact will be removed from
    all your synced devices`, buttons `Cancel` and `Move to Trash` (it can be recovered from
    contacts.google.com or `Organize` → `Restore contacts`, but not from this app).
- Or long-press the row in the list and use `Delete` in the selection bar.
- Deleting is not undoable from the app: only do it when the user asked, and say what happened.

## Labels, filters and accounts
- `View labels` opens a bottom sheet (`Drag handle`): `New label`, then every label with its count
  (`Work` + `12 contacts`, `Friends` + `3 contacts`…). Tapping a label filters the list to
  the contacts that have it; `press_key back` closes the sheet.
- `Show list filters` unfolds a row of chips under the header: `Phone contacts`, `Email contacts`
  and `Company` (each with a check box) — they filter which rows the list shows.
- `All contacts` opens the account/source sheet: `All contacts` (with the total) and then every
  account and source with its own count (`<you>@example.com` / `Google Contacts` — `<N>`,
  `<other>@example.com` / `Google Contacts` — 0, a SIM entry — 0…). Tapping one switches the list to
  it; `Close sheet` closes it without changing anything.

## Highlights tab
`Favorites` (tiles of the favourites), `Suggestions` (rows with `Reject suggestion`,
`Add suggestion to favorites` and `Open information about suggestions`), `For you` (cards such as
`🎂 Anna Puig Serra's birthday` + the date, with `More options`, `Add notification`, `Message`) and
`Recents` (the contacts seen lately, with `More options`).

## Organize tab
The account card (`Google`, the address, `More information`, `<N> contacts in your Google
Account`, `Last sync …`), then the rows `Google Contacts sync settings`, `Merge & fix`,
`Reminders`, `Emergency contacts`, `Family group` and `Restore contacts`.

## Habits that save time here
- Search, never scroll: `Search contacts` → `type_text` → `tap_text` the name → `inspect_screen`.
- In the create/edit form `type_text field="Name"` works; the phone field needs a tap first.
- `tap_text` matches text and content descriptions, ignoring case and accents, and a partial
  string works (`Create contact`, `Search contacts`, `View labels`, `Show list filters`,
  `Edit contact`, `Add to Favorites`, `Delete`, `Move to Trash`, `Add phone`, `Save`).
- One `inspect_screen` before acting and one after is the whole routine; screenshots
  (`accessibility_action(screenshot)` + `analyze_image`) cost a vision call and several seconds —
  use them only if `inspect_screen` returns nothing useful.
- `press_key back` closes the keyboard, then the sheet, then the contact, then the search; from
  the list it leaves the app.
- `Call`, `Message`, `Email` and `Share location` hand over to other apps, and the calling-card
  tiles open the dialer: use them only when the user asked for that action, and if you do leave
  the app to do something for the user, come back to the MongoIA chat afterwards
  (`app_foreground`) to explain.

## Quick recipes
- *"quin és el telèfon de l'Anna Puig Serra?"* → `tap_text "Search contacts"` → `type_text` →
  `tap_text "Anna Puig Serra"` → `inspect_screen` → read the number above its label.
- *"crea un contacte amb el nom X i el telèfon 123456789"* → `tap_text "Create contact"` →
  `type_text {"text":"X","field":"Name"}` → scroll to the `+34` field → tap it → `type_text`
  `"123456789"` → `tap_text "Save"`.
- *"posa'l a preferits"* → in the detail, `tap_text "Add to Favorites"`.
- *"esborra'l"* → ask first → detail → gear → `Delete` → `Delete` / `Move to Trash`.
- *"quants contactes tinc?"* → `All contacts` sheet (the total) or `Organize` (`<N> contacts in
  your Google Account`).
