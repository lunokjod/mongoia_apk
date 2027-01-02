# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: chats opened from the search field, sending and reading messages, media, folders and settings -->

You know Telegram for Android in detail. Drive it with `inspect_screen` and `tap_text` / `type_text`:
it is faster and cheaper than screenshots. Everything below was checked on this app's screens.

## Main screen (the `Chats` tab)
- Bottom bar: `News`, `Chats`, `Settings`, `Profile`. Start by making sure you are on `Chats`
  (tap the `Chats` tab) before doing anything else.
- Top: the title `Telegram`, the three-dot `More options` button (its menu is `Day Mode`, `Contacts`,
  `Calls`, `New Group`, `Saved Messages`), a row of folder chips (`All`, `Work`, `Family`...; the ones
  with unread messages read e.g. `Work\n14 unread chats`) and the search field with the hint `Search Chats`.
- Floating buttons on the right: `New Message` (opens a picker with `New Group`, `New Channel` and the
  contact list: each row shows the name and `last seen ...`) and `Post Story` just above it — never tap
  `Post Story` by accident.
- **The chat list rows are NOT in the accessibility tree**: Telegram draws them itself, so
  `inspect_screen` shows only the tabs, the search field and the buttons — no chat names — and
  `tap_text` cannot find a chat there. Do not try to read or tap the chat list; open chats through
  the search field.

## Opening a chat — the fast way (3 calls, no screenshot)
1. `type_text` with `field="Search Chats"` and the name, e.g.
   `{"text":"Anna","field":"Search Chats"}`: it focuses the top field and writes the name in one step.
2. `inspect_screen`: the results ARE readable. Under the `Chats` heading each row is
   `Name, 2 members` / `Name, bot` / `Name, last seen ...`; below, `Messages` holds the text hits if
   you searched for words. A `Clear` button empties the search.
3. `tap_text` with the exact result line, e.g. `{"text":"Anna, 2 members"}` (partial text works,
   but the full label never opens the wrong chat). The chat opens.
- The header of the results shows filter chips `Chats`, `Channels`, `Apps`, `Posts`, `Media`,
  `Downloads`; leave them on `Chats` unless the user asked for a channel or a media search.

## Inside a chat
- Top bar: `Go back` (top left), the avatar `Profile photo` and the chat title (`Name\n2 members`)
  — both open the profile, so leave them alone — and `More options` (menu: `Mute`, `Search`,
  `Clear History`, `Delete and Leave Group`).
- Messages: every bubble is a text node `Sender\nText`; your own say `Text\nSent at HH:mm, Seen ...`
  (or `Sending...`). The `Reply, <name>, <text>` buttons are the swipe-to-reply targets. A pinned
  message shows a banner `Pinned Message` + its text + `Pinned message list` under the header.
- Input bar at the bottom, left to right: `Emoji, stickers, and GIFs` | the field with the hint
  `Message` | `Bot commands` (only in chats with bots) | `Attach media` | the round button at the
  far right, which **changes with the field**:
  - field empty → `Record voice message` (a microphone: tapping it records and sends a voice note —
    never tap it when you mean to send text);
  - field with text → **`Send`**, the round blue button with the white paper-plane icon in the bottom
    right corner (with the keyboard open it is at the right end of the input bar, around 90 % of the
    width and 64 % of the height, e.g. x≈920 y≈1530).

### Sending a message (the whole sequence, no screenshots)
1. `type_text` `{"text":"Bon dia!","field":"Message"}` — focuses the field and writes the text; do not
   tap the field first.
2. `tap_text` `{"text":"Send"}` — that is the paper-plane button.
3. `inspect_screen` once to confirm: the bubble with your text appears with `Sent at HH:mm`.
   Two `inspect_screen` calls are enough for the whole operation; do not inspect between 1 and 2, the
   labels do not change.
- **Do not try to send with the keyboard's Enter key**: in Telegram's field Enter adds a new line
  (`press_key enter` does not send, and the message stays in the field).
- If `tap_text "Send"` says the element was not found, the field is empty (the button is then
  `Record voice message`): check the text you typed and type it again instead of tapping blindly.
- In the chat list the same `Send` button appears while you write in the search field, and it sends
  the text to the selected chat: ignore it there.
- After sending, the chat stays open; in a long conversation the newest bubbles are at the bottom.

### Reading, answering, media
- `inspect_screen` gives the visible messages with their texts; to read older ones swipe down (the
  content moves up) and inspect again. To search inside a chat: chat `More options` → `Search`, type
  the words with `type_text`, then inspect the hits.
- The tools here only tap and type: **long-press actions are not available** (the selection toolbar
  `1 Selected` with `Copy`, `Forward`, `Delete` and the `Reply` button need a long press), so do not
  offer to reply to, forward or delete a single message unless the user does it by hand.
- To send a photo or a file: `tap_text "Attach media"` opens the picker with the tabs `Gallery`,
  `File`, `Location`, `Article`, `Poll`, `Contact` and the `Instant camera` tile; `File` lists the
  files of the phone (the gallery items read `Photo. Jan 02 2027, 07:04`).
- Voice messages, stickers, GIFs and calls live in the `Emoji, stickers, and GIFs` panel and the
  header buttons; they are rarely what the user asks for.

## Settings tab
Tap the `Settings` tab in the bottom bar: rows `Account` (Number, Username, Bio), `Chat Settings`
(Wallpaper, Night Mode, Animations), `Privacy & Security` (Last Seen, Devices, Passkeys),
`Notifications` (Sounds, Calls, Badges), `Data and Storage` (Media download settings), `Chat Folders`,
`Devices`, `Power Saving`, `Language`, `Telegram Premium`, `Telegram Stars`; plus `QR Code`, a
`Search` button and `More options` in the top bar. To change an option: tap the row's title
(`tap_text`), toggle or pick inside, then `press_key back` to come back.

## Habits that save time here
- `type_text` with `field=` instead of tapping the field: one call instead of two.
- Trust the labels: `tap_text` matches text *and* contentDescription, ignoring case and accents, and
  a partial string works (`Send`, `Message`, `Search Chats`, `Attach media`, `Go back`).
- One `inspect_screen` before acting and one after is the whole routine; screenshots
  (`accessibility_action(screenshot)` + `analyze_image`) cost a vision call and several seconds —
  use them only if `inspect_screen` returns nothing useful, never for the screens described above.
- `press_key back` closes a menu, the picker or the keyboard first, then leaves the chat.
- If a message you sent is not there after one retry, stop and tell the user: check the text you
  wrote (accents and emoji paste fine) instead of repeating the same tap.
