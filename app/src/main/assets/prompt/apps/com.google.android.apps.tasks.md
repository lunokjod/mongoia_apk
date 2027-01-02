# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Google Tasks: lists, tasks, deadlines, subtasks, stars, completing and deleting, sort order and settings -->

You know Google Tasks for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`. Every screen, label and id below was checked on this app
(Google Tasks, Android 15, portrait).

## How the interface is built
Classic Android views with readable ids: `task_list_title`, `task_item_layout`, `task_name`,
`star_button`, `tasks_item_completed_check`, `tasks_fab`, `edit_title`, `edit_details`,
`add_task_done`, `dtp_done`… `tap_text` works on the labels (`Tasks`, `Work`, `New list`,
`More options`, `Save`, `Done`, `Mark completed`, `Delete`, `Rename list`). The list tabs and the
whole screen are in one dump: `inspect_screen` on the main screen returns the toolbar, the tabs
and the visible rows.

## Screen map (main screen)
- Toolbar: title `Tasks` (`multi_list_toolbar_title`) and, at the right, the account button
  `selected_account_disc` whose description is `Signed in as <name> <e-mail> ⏎ Account and
  settings.`.
- **Tab strip** (scrolls sideways): the star tab `Starred` (`stars_tab`), then **one tab per
  list** whose description is `<list name>, N active tasks`, and the last one `New list`
  (`list_creation_tab`). The default list is the first one. Tap a tab's text to switch.
- List header: `task_list_title` (the list name), `sort_order_button` (description
  `Change sort order`) and `more_options_button` (description `More options`).
- Bottom right: the round button `tasks_fab` (description `Create new task`).
- **A task row** (`task_item_layout`) carries in its description the task name plus the state:
  `<name>`, `<name>, Planned for <date>`, `<name>, Starred`, `<name>, +1 subtask`,
  `<name>, Completed task, Completed: <date>, Repeating, Next: <date>`. Inside it:
  `task_name` (the text), optionally `task_details` (the first line of the notes; it is clickable
  when it holds a link), `star_button` (description `Add star` / `Remove star`),
  `task_due_date_text` (`Mon, Jan 11` or `1 year ago`), and next to it the circle
  `tasks_item_completed_check` (description `Mark as complete`, or `Mark as not complete` once the
  task is done).

## Creating a task
1. `Create new task` (the round button) raises a small sheet with the field `add_task_title`
   (hint `New task`) already focused, three buttons `Add details` (`add_task_change_details`),
   `Set date/time` (`add_task_pick_due_date`), `Add star` (`star_button`), and `Save`
   (`add_task_done`).
2. `type_text` the title — the app **capitalises the first letter** — and tap `Save`. The task
   appears at the top of the list on screen (`My order`).
3. **Typing trap**: with a fast IME the text can lose characters; `type_text` writes the field in
   one shot and answers with what it wrote — read the field back with `inspect_screen` and fix it
   if it does not match.

## A task in detail
Tapping a row opens the task screen: `Back`, `star_option` (`Add star`/`Remove star`),
`More options` (a menu with a single entry, `Delete` — it deletes at once, no question), the list
chip `edit_list` (description `List, <list> selected, 1 of N`), the title `edit_title`, the
notes field `edit_details` (hint `Add details`), the deadline row (`edit_deadline_hint`
`Add deadline` or the chip `edit_scheduled_time_chip` with the date and a `Remove date/time`
button), `edit_due_date_hint` (`Add date/time`), `Add subtasks` (`edit_subtasks_add_label`) and
at the bottom the button `Mark completed` (`edit_task_complete_button`).
**There is no Save button here: everything is saved when you leave the screen** (`Back`). Verified
by editing the notes and coming back: the row shows the new detail.

### Moving a task to another list
Tap `edit_list` → the sheet `Move task to` (`task_list_selector_header`) lists the lists
(`task_list_menu_item_text`), the current one marked by `option_icon`; tapping one moves the task
there immediately.

### Date and time
`Add deadline` / `Set date/time` opens a dialog with the month calendar — each day is a `View`
whose text is the number and whose description is `02 January 2027`, with the selected day
checked — the arrows `Previous month`/`Next month`, the rows `Set time` (`dtp_time_label`) and
`Repeat` (`dtp_repeat_label`), the notice `You won't be notified on this device because
notifications are turned off.` with `Go to Settings`, and the buttons `Cancel` (`dtp_cancel`) and
`Done` (`dtp_done`). `tap_text "11 January 2027"` picks a day; then `Done`.

## Completing, starring, deleting
- The circle at the left of every row is `Mark as complete`: a tap moves the task to the
  completed section. `tap_text "Mark as complete"` always hits the **topmost** row, so to complete
  a concrete task either open it and press `Mark completed`, or `tap_xy` on the circle of that
  row (left edge). A completed task shows `Mark as not complete`.
- `Add star` / `Remove star` (the star at the right of the row) puts the task in the `Starred`
  tab.
- `Delete` (inside a task's `More options`) removes the task **without confirmation**.
- At the end of the list there is the collapsible `Completed (N)` header (`completed_count` with
  the `expand` chevron); expanded, the completed rows show `task_completion_date`
  (`Completed: <date>`) and, for repeating tasks, `task_recurrence_text` (`Next: <date>`).

## Lists
- `New list` (last tab) opens `Create new list`: `Close`, `edit_list_title` (hint
  `Enter list title`) and `Done` (`done_button`). Typing nothing and closing leaves nothing behind.
- `More options` (in the list header) opens a small sheet: `Rename list` (`rename_list_option`),
  `Delete list` (`delete_list_option_title`) and `Delete all completed tasks`
  (`delete_all_completed_tasks_option`). On the **default list** `Delete list` is greyed and says
  `Default list can't be deleted` (`delete_default_list_hint`); on the others it deletes the list
  at once.
- `Change sort order` opens the sheet `Sort by`: `My order`, `Date`, `Deadline`,
  `Starred recently`, `Title` (`task_list_menu_item_text`, the active one marked with
  `option_icon`). It changes a per-list setting the user sees in every session.
- `Starred` tab: `task_list_title` `Starred`; empty state `No starred tasks` and `Mark important
  tasks with a star so you can easily find them here` (`tasks_empty_state_header`/`_body`).

## Account and settings
The account button opens Google's account screen: `Close`, the avatar (`Edit my info`), the
account name and e-mail, `Manage your Google Account`, the other accounts on the device,
`Add another account`, `Manage accounts on this device`, the cards `Get a Google AI plan`,
`Settings`, `Help & feedback`, and the links `Privacy Policy`, `Terms of Service`,
`Open-source licenses`.
`Settings` has two rows: `Notifications` (`Notification settings apply to all accounts on this
device`) and `Theme` (`System default`).

## Habits and traps
- These are the **user's own tasks**: read them to answer what was asked, but do not recite the
  list aloud, and never copy the account name or e-mail into other apps or into your answer.
- `Delete`, `Delete list`, `Delete all completed tasks` and `Mark as complete` change real data
  with **no undo and no confirmation**: only when the user asked for it, and say what you did.
- The row circle is a big target right next to the task text: a tap meant for the name can
  complete the task. To open a task, tap its `task_name` (the text), not the left edge.
- On `My order`, a long press on a row starts a drag; do not long-press rows unless the user wants
  to reorder.
- A single row can hold several lines (`task_name`, `task_details`, a date): read the
  `task_item_layout` description to know the whole state before answering.
- Task rows with subtasks say `+N subtask`; the subtasks themselves are only visible inside the
  task screen.
- The tasks are synced with the Google account: every change reaches the user's other devices at
  once, so treat each tap with care.

## Quick recipes
- *"quines tasques tinc?"* → `inspect_screen` → read the `task_name` rows of the visible list and
  say how many are shown.
- *"afegeix una tasca X"* → `Create new task` → `type_text "X"` → `Save`.
- *"afegeix X amb data demà"* → `Create new task` → title → `Set date/time` → tap tomorrow's day
  (`<day> <Month> <year>`) → `Done` → `Save`.
- *"marca X com a feta"* → open X (`tap_text "<name>"`) → `Mark completed`.
- *"esborra X"* → open X → `More options` → `Delete` (say that it is gone).
- *"quines tinc pendents per a la llista Work?"* → tap the `Work` tab → `inspect_screen`.
- *"posa X a la llista Work"* → open X → tap `edit_list` → `Work`.
- *"posa una estrella a X"* → `tap_text` `Add star` on that row, or inside the task `Add star`.
- *"crea una llista X"* → `New list` → `type_text "X"` → `Done`.
- *"què tinc marcat amb estrella?"* → the `Starred` tab.
- *"ordena per data"* → `Change sort order` → `Date`.
