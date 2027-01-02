# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: the agenda by day, week and month: create, edit, move and delete events, reminders and search -->

You know Google Calendar for Android in detail. Drive it with `inspect_screen` and `tap_text` /
`type_text`: it is faster and cheaper than screenshots. Everything below was checked on this app's
screens.

## The screens and the top bar
- Top bar, left to right: `Show Calendar List and Settings drawer` (hamburger), the title with the
  month (`January`, id `date_picker_button` — tapping it opens the year + month chips: `Jan`
  `Feb` `Mar`…), `Search`, `Jump to Today`, `Open Tasks` (Google Tasks, not the calendar) and the
  round avatar, read `Signed in as <name> <email>\nAccount and settings.`.
- **Month view is the default and it does NOT show event titles**: each day is one node
  `Saturday 02 January: 2 items` (the coloured chips you see on screen are not in the
  accessibility tree). Tapping a day cell opens **Day view** for that day.
- **Schedule view is the agenda and is the one to read**: each day is a header
  `Saturday 02 January 2027, Open Day View` and under it every event is one line
  `Title, 08:00 – 17:30, <place if any>, <calendar or account>` (all-day ones read `Title, All day:
  , <account>, …`). `tap_text` on that line opens the event.
- **Day view** shows one day in an hourly grid; the events are also readable there
  (`Title, 11:00 – 12:00, <your account>`) and the date header becomes
  `Saturday 02 January 2027, Open Schedule View`.

## Switching view (the drawer is NOT in the accessibility tree)
1. `tap_text` `{"text":"Show Calendar List and Settings drawer"}` opens the drawer on the left.
2. **`inspect_screen` will still show the calendar behind it**: the drawer's rows are not exposed,
   so the only way to touch them is `tap_xy`. They are always at the same place: `Schedule` ≈ 14 %
   of the height, `Day` ≈ 19 %, `3 days` ≈ 25 %, `Week` ≈ 31 %, `Month` ≈ 36 % of the screen
   height; `Refresh` ≈ 42 %; then the accounts and their calendars (`My calendar`, `Tasks`,
   `Show more`) with checkboxes, one block per account.
3. After the tap call `inspect_screen` to confirm the view changed (the tree changes completely:
   day headers or the hourly grid appear).

## Creating an event — the fast way (no screenshot)
1. `tap_text` `{"text":"Creation menu"}` — the blue round **+** at the bottom right. It opens a
   menu with `Birthday`, `Task` and `Event`; then `tap_text` `{"text":"Event"}`. (If the menu does
   not appear the first time, tap `Creation menu` again.)
2. The event sheet opens **with the title field already focused**: `type_text` `{"text":"Reunió d'equip"}`
   (no `field=` needed; the field's hint is `Add title`, id `title`).
3. Under the title there are the type buttons `Event` (selected) | `Task` | `Birthday`, then the
   calendar row (`My calendar` + the account) — tap it to pick another calendar or account.
4. The rows are: `All-day` (a switch), `Start date: Sat, Jan 2, 2027` + `Start time: 10:30`,
   `End date: …` + `End time: 11:30`, the time zone, `Does not repeat` (recurrence),
   `Add people`, `View schedules`, `Add video conferencing`, `Add location`, the reminder
   `10 minutes before` (with `Remove notification`), `Add notification`,
   `Label: Default color`, `Add description` (id `description`) and
   `Add Google Drive attachment`.
5. `tap_text` `{"text":"Save"}` (top right, id `save`) saves it; `Cancel` (the X, top left) throws
   it away; `Collapse event sheet` / `Expand event sheet` (the little handle) folds the sheet.
- **Never press Enter to save**: it only moves inside the title.
- **Changing the time**: tap the time row (`Start time: 10:30`) → a `Select time` dialog: the hour
  dial is a list of `N hours` (tap the wanted one), it then switches to the minutes dial
  (`55 minutes`, `00 minutes`…), pick one and `tap_text` `{"text":"OK"}`. The end time keeps the
  duration (10:30–11:30 with the start moved to 11:00 becomes 11:00–12:00). `Cancel` leaves the
  time as it was.
- Tapping an **empty slot** in Day or Week view also creates: the sheet opens collapsed with
  `Add title` and a line like `Today • 09:00 – 10:00` (`Expand event sheet` shows the rest).
- For an all-day event: set the title the same way and turn the `All-day` switch on (the time rows
  disappear).

## Opening, editing and deleting an event
- In Day or Schedule view `tap_text` with the title (or with `Title, 11:00`) opens the detail:
  `Close` (the X), `Edit`, `More options`, the title, `Today • 11:00 – 12:00`, `Invite via link`,
  the reminder row (`Calendar Notifications\n10 minutes before`) and the calendar row
  (`Calendar Name\nMy calendar\n<your account>`).
- `Edit` (top right) opens the same sheet as the creation one, with the fields filled.
- `More options` (top right) holds `Delete`, `Duplicate`, `Copy to…`, `Help & feedback`. `Delete`
  then asks `Delete this event?` with `Cancel` and `Delete`: confirm only if the user asked.
- **Deleting, moving, inviting people or adding a video conference changes real commitments**:
  do it only when the user asked for it, and read the event back with `inspect_screen` after
  saving to confirm the title, the day and the times.

## Search
`tap_text` `{"text":"Search"}` opens the search field (`Search`, id `search_text`, already focused),
`type_text` writes the words and the results come listed by day (`Monday 04 January 2027` +
`Title, 08:00 – 17:30, <street and number>…`); `Clear search` (the X) empties it and `Back`
returns to the calendar.

## Habits that save time here
- To answer "what do I have tomorrow?", switch to **Schedule** (drawer → `tap_xy` at 14 % of the
  height) and read the agenda lines: one `inspect_screen` gives the titles, hours, places and
  calendars. Do not try to read events in Month view: it only has the item counts.
- `type_text` for the title (it is focused when the sheet opens); for `Add description` (id
  `description`) tap it first and then type (its field has no other name to match).
- `tap_text` matches text and content description, ignoring case and accents, and a partial string
  works (`Creation menu`, `Event`, `Save`, `Search`, `Jump to Today`, `Expand event sheet`,
  `Does not repeat`, `Add location`).
- One `inspect_screen` before acting and one after is the whole routine; screenshots
  (`accessibility_action(screenshot)` + `analyze_image`) cost a vision call and several seconds —
  use them only if `inspect_screen` returns nothing useful (the open drawer, for instance).
- `press_key back` closes a dialog or the event sheet first, then leaves the screen; from the main
  view it leaves the app (Back on the main view goes to whatever app was open before).
- If the user says a date like "divendres" or "el 15", use `Jump to Today` and the month chips to
  land on it, then `tap_text` the day cell (`Saturday 15 January`) to open Day view of that day.
