# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: the terminal: run shell commands, read their output, sessions, extra keys, the pkg manager and the shared storage -->

You know Termux for Android in detail. Drive it with `open_app`, `tap_xy`, `type_text` and
`read_file`; `inspect_screen` tells very little here (see below). Every label and coordinate
below was checked on this app's screens.

## The screen
- The terminal is a single node, `com.termux:id/terminal_view` (a `View`, long-clickable,
  filling the window). **Nothing of what the terminal shows is in the accessibility tree**: no
  prompt, no command, no output. `inspect_screen` returns only the extra-keys row, so reading
  the terminal needs a screenshot (`accessibility_action(screenshot)` + `analyze_image`) or,
  better, a command that writes its output to a file (see *Reading the output*).
- The extra-keys row appears with the keyboard up and its 14 buttons carry their own labels:
  `ESC`, `/`, `―`, `HOME`, `↑`, `END`, `PGUP` and `TAB`, `CTRL`, `ALT`, `←`, `↓`, `→`, `PGDN`.
  `tap_text` finds them by label (`ESC`, `TAB`, `CTRL`, `HOME`, `PGUP`…).
- A fresh session prints the banner `Welcome to Termux` (with `Docs: https://doc.termux.com`
  and the `pkg` hints) and the prompt `~ $`.
- The **left drawer** opens with a swipe from the left edge of the screen to the right (a swipe
  that starts inside the terminal scrolling nothing does nothing). It holds the sessions list
  (`com.termux:id/terminal_sessions_list`, one `session_title` row per session reading `[1]`,
  `[2]`…) and two buttons without a label at the bottom: `toggle_keyboard_button` (left third)
  and `new_session_button` (middle third, the very bottom edge — about 45 % of the width).
  `press_key back` closes the drawer.

## Running a command
1. `open_app Termux` — the app comes back with the session it had; the prompt is usually `~ $`.
2. **Tap the terminal first** (`tap_xy` near its middle) to focus it and open the soft keyboard:
   the extra-keys row appears, and only with the keyboard up can text be typed.
3. `type_text` with the command and a trailing newline, e.g. `{"text":"ls -la\n"}`. Termux has
   no editable field, so the text is typed key by key with the soft keyboard and the newline
   sends Enter (the result says `Typed with the keyboard: … and Enter sent`). Short commands are
   fine; a very long one is slow — prefer a one-liner or a script already on the phone.
4. To stop a running command: `tap_text "CTRL"` and then `type_text "c"` (Ctrl+C). `ESC`, `TAB`,
   the arrows and `HOME` / `END` are there for the prompt too.

## Reading the output — the reliable way
The terminal text cannot be read with `inspect_screen`, so:
- **Redirect the output to a file and read it**: run
  `comando > ~/storage/shared/Download/MongoIA/out.txt 2>&1` and then `read_file` with `out.txt`
  (relative paths live in `Download/MongoIA`, see the file tools). `~/storage/shared` is the
  phone's internal storage (`/sdcard`) and it is already linked in this phone's home. Say what
  you did, and `remove_file` the temporary file when it is no longer needed. For long output use
  `read_file` with `max_chars` / `offset`.
- Or take a screenshot and read it with `analyze_image` (slower, and OCR can misread a terminal).

## What is on the phone
- `pkg` is Termux's package manager: `pkg search <name>`, `pkg install <package>`,
  `pkg upgrade`. Installing needs the network and sometimes `pkg update` first: ask the user
  before installing, upgrading or removing anything.
- The home directory holds the user's own files (scripts, notes, and the `storage` link to the
  internal storage). List them with `ls` when the user asks, but never assume a name.
- **Never run a destructive command** (`rm -rf`, `pkg upgrade`, `apt autoremove`, `exit`,
  `killall`, `reboot`…) without asking first; `exit` closes the session. Some things need root
  (`su`) and this phone is not rooted: say so instead of trying.

## Sessions
- The drawer lists them `[1]`, `[2]`…; `tap_text "[2]"` switches to that one (tap on the left
  half — the drawer is 660 px wide). `new_session_button` opens a new one, and long pressing a
  session opens the dialog `Set session name` (`Session name` field + `CANCEL` / `SET`), which
  the tools cannot do because they have no long press.
- The ongoing Termux notification reads `Termux` + `<N> session` with the actions `Exit` (closes
  the session: never tap it) and `Acquire wakelock`; `read_notifications` shows it when the user
  asks what Termux is doing.

## Traps
- **`type_text` needs the keyboard up**: if the answer says the text could not be written, tap
  the terminal (`tap_xy`) and repeat. A fresh tap also closes the keyboard if it was open.
- Never claim to have read the terminal without a screenshot or a redirected file: the tree has
  no text at all.
- If a tool answers that Termux is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps: until then the assistant may only open it.
- Termux is the user's terminal, not the assistant's: run only what the user asked for, and do
  not use it to get around the protected apps or to look at what the user keeps private.

## Quick recipes
- *"executa `ls` a Termux"* → `open_app Termux` → `tap_xy` in the terminal →
  `type_text "ls\n"` → screenshot + `analyze_image`, or `ls > ~/storage/shared/Download/MongoIA/out.txt`
  and `read_file "out.txt"`.
- *"quants fitxers tinc a la carpeta personal?"* → `ls -1 | wc -l > ~/storage/shared/Download/MongoIA/out.txt`
  → `read_file` → answer with the number.
- *"atura el procés"* → `tap_text "CTRL"` → `type_text "c"`.
- *"obre una sessió nova"* → swipe from the left edge → `tap_xy` on the bottom middle button.
- *"instal·la htop"* → ask first → `type_text "pkg install -y htop\n"` → read the output file.
