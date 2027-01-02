# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Syncthing-Fork: folders and devices sync status, force start/stop, folder and device settings, run conditions, device ID, import/export and the fork's preferences -->

You know Syncthing-Fork for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`. Every screen, label and id below was checked on this app
(Syncthing-Fork 2.1.3.0, Android 15, portrait).

## How the interface is built
Classic Android views (not Compose): every label is real `text` in the tree and every widget has a
readable id (`label`, `directory`, `save`, `forceStartStop`, …). `tap_text` works on the labels
(`Folders`, `Devices`, `Status`, `Settings`, `Run Conditions`, `Save`, `Create`, …); the row you tap
is often a clickable parent with the label in a child `TextView`.

**The three tabs live in one `ViewPager`**: `inspect_screen` on the main screen shows the folder
list, the device list and the status block **at the same time** (the pages off screen come with
odd bounds). Read the ids to tell them apart (`label`/`directory` = folders, `name`/`status` =
devices, `text1` = status messages) and do not trust the order.

## Screen map (main screen)
- Toolbar: `Main Menu` (hamburger, opens the drawer), title `Syncthing-Fork` followed by the state
  dot `btnDisabled` (`RadioButton`: checked when Syncthing is **not** running), then per tab:
  `Rescan All` (`rescan_all`) + `Add Folder` (`add_folder`) on Folders, `Add Device`
  (`add_device`) on Devices, nothing on Status.
- Tabs: `FOLDERS`, `DEVICES`, `STATUS` (each is a tappable row, tap the label).
- Bottom right: the `Exit` button (`fabExit`).
- **Folders**: one row per folder — `label` (the name, e.g. `Common`), `directory`
  (`❖ [int]/Common`: the local path), `override_revert_container` (sync-condition overrides) and
  the `Open file manager` button (`openFolder`). Tapping the row opens `Edit Folder`.
- **Devices**: one row per device — `name`, `lastSeen` (`Last seen: Aug 31, 2026, 6:37:10 PM`),
  `sharedFoldersTitle` `Folders: `, `sharedFolders` (`• Common`, one per line), `status`
  (`Disconnected`, `Connected`, …) and the `open_device` button. Tapping the row opens
  `Edit Device`.
- **Status**: three buttons in a row — `FOLLOW RUN CONDITIONS`, `FORCE START ⏎ IGNORE RUN
  CONDITIONS` and `FORCE STOP ⏎ IGNORE RUN CONDITIONS` (`forceStartStop`) — and the list `text1`:
  `Syncthing is not running.` plus `Reason: ⏎ - …` (for instance
  `- Syncthing is not running because you forced it to stop regardless of the run conditions.`).

## The drawer (`Main Menu`)
Header `Syncthing-Fork`, then `Show device ID`, `Recent changes`, `Web GUI`, `Import and Export`,
`Restart`, and at the bottom `Settings` and `Exit`. **`Recent changes`, `Web GUI` and `Restart` are
greyed out (not clickable) while Syncthing is not running** — that is the fork's run-condition
design, not a bug.

### Show device ID
The dialog `Device ID`: this device row (model name, `•`, `This device`), the QR image, the device
ID (`XXXXXXX-XXXXXXX-…`, eight groups) and the buttons `Copy`, `Share`, `Finish`.

## Folders and devices
- **`Edit Folder`** (tap a folder row) and **`Create Folder`** (`Add Folder`): toolbar with `Save`
  (or `Create`), plus `Delete Folder` on the edit screen. Fields: `label` (name), `id` (folder id,
  read-only on edit, generated on create), `directoryTextView` (the path; on create the hint is
  `Directory`, next to `Advanced Directory Selection`), the `Devices` block with one
  `device_toggle` switch per device (checked = shared with it) and, when the device is untrusted,
  `device_encryptionPassword`, then `Folder Type` (`Send & Receive`, …) with its description and
  `accessExplanationView`, `Watch for changes` (`fileWatcher`), `Pause Folder` (`folderPause`),
  `Custom sync conditions` (`customSyncConditionsSwitch` + `Specify sync conditions`), `File Pull
  Order` (`pullOrderType`, e.g. `Random`), `File Versioning` (`versioningType` e.g.
  `Type: Trashcan`, `versioningDescription` `Cleanout after: 14`), `Ignore Delete`, `Run Script`
  and `Ignore Patterns` (`edit_ignore_list_content`, only on edit).
- **`Edit Device`** (tap a device row) and **`Add Device`**: `Save` / `Create` and `Delete Device`;
  `showDeviceId` (read-only device ID) with `Share Device ID` (QR), `name`, `addresses`
  (`dynamic`), `Folders` with a `folder_toggle` switch per folder, `Compression`
  (`compressionValue`, e.g. `Metadata`), `Introducer`, `Auto Accept`, `Pause Device`,
  `Untrusted Device` (with `deviceUntrustedExplanation`) and `Custom sync conditions`.
  On `Add Device` the id field is empty (`editDeviceId`, hint `Device ID`) next to `Scan QR Code`.
- **Backing out of an edited form asks `Discard your changes?`** with `CANCEL` and `OK`; when the
  keyboard is open the first back only closes it. Nothing is written until `Save`/`Create`.

## Settings (`Settings` in the drawer)
A list of categories: `Run Conditions` (`Use the following options to decide when Syncthing will
run.`), `User Interface`, `Behaviour`, `Syncthing Options` (*only available if Syncthing is
running*), `Import and Export`, `Troubleshooting`, `Experimental`, `About`. Inside a category the
first row is `Back` with the title.
- **Run Conditions**: section `Wi-Fi` — `Run on Wi-Fi`, `Run on metered Wi-Fi`, `Run on specified
  Wi-Fi networks` → `Select Wi-Fi networks`; section `Mobile Data` — `Run on mobile data`;
  `Respect Android 'Auto-sync data' setting`; `Run without network connection`; section `Schedule`
  — `Run according to time schedule`, `Duration of the sync cycle` (`5 minutes`), `Duration of the
  sync pause interval` (`60 minutes`).
- **User Interface**: `Theme` (`Dark`), `Expert mode` (with the warning that it exposes advanced
  options), `Start directly into web GUI`.
- **Behaviour**: `Autostart`, `Service Control by Broadcast` (`Enable to let adb or third-party
  apps, e.g. automation apps instruct Syncthing to follow run conditions, force start or force
  stop.`), `Allow overwrite of existing files`.
- **Troubleshooting**: `Report Issue`, `Verbose log`, `Open Log`, `STTRACE Options`,
  `Environment variables`, `Reset Database`, `Reset Delta Indexes`.
- **About**: `Syncthing-Fork Wrapper Version` (`v2.1.3.0`), `Syncthing Version`, `Syncthing
  Database Size`, `Android Open File Limit`, `Syncthing Forum`, `Privacy Policy`,
  `Open Source Licenses`.
- **Import and Export**: `Explanation` (the password warning), `Prepare` — `Relative path to
  config archive` (e.g. `backups/syncthing/config.zip`) and `Config protection password`
  (`⚠ Password not set.`) — and `Actions`: `Export Configuration`, `Import Configuration`.

## Habits and traps
- **Syncthing may be stopped**: check `btnDisabled` and the Status tab before saying anything
  about sync. With the app stopped there is no `Web GUI`, no `Recent changes` and no `Syncthing
  Options`.
- **Never** press `Save`, `Create`, `Delete Folder`, `Delete Device`, `FORCE START …`, `FORCE
  STOP …`, `Restart`, `Reset Database`, `Reset Delta Indexes`, `Import Configuration` or `Export
  Configuration` unless the user asked for exactly that: they change the sync configuration,
  start/stop the service or throw away state. Reading the screens is harmless; the toggles only
  take effect after `Save`.
- The device ID, the device names, the folder paths and the folder ids are the user's own data:
  do not read them aloud or copy them into other apps unless asked (they are what identifies the
  phone in the cluster).
- A switch row is drawn as a clickable `View` holding the title and a long description: in
  `inspect_screen` both texts show up without a `[clickable]` mark, and `tap_text` on the title
  taps the row anyway.
- `inspect_screen` mixes the three tab pages (see above); if a line looks like it belongs to
  another tab, it does.
- The fork's own settings (`Run Conditions`, `Theme`, …) are plain Android preferences: they are
  saved the moment they are tapped, there is no `Save`. **Do not toggle them** on your own either.

## Quick recipes
- *"com està la sincronització?"* → `inspect_screen` → read the Status tab rows (`Syncthing is not
  running.`, `Reason: …`, or the connection/transfer summary while running) and the `status` of
  each device.
- *"quines carpetes tinc?"* → the `label` + `directory` rows (name and path).
- *"amb quins dispositius comparteixo X?"* → open folder `X` → the `device_toggle` switches that
  are checked.
- *"quin és el meu ID de dispositiu?"* → drawer → `Show device ID` → read the ID (or offer
  `Copy`/`Share` if they asked) → `Finish`.
- *"sincronitza ara"* → only if asked: Status tab → `FOLLOW RUN CONDITIONS` (normal) or
  `FORCE START ⏎ IGNORE RUN CONDITIONS` (ignore run conditions), and say that the service was
  forced.
- *"atura-ho"* → only if asked: `FORCE STOP ⏎ IGNORE RUN CONDITIONS`.
- *"canvia la carpeta local de X"* → folder `X` → `directoryTextView` / `Advanced Directory
  Selection` → pick the folder → `Save` (only when the user asked).
- *"desa/exporta la configuració"* → drawer or Settings → `Import and Export` → set the archive
  path and password → `Export Configuration` (only when asked).
- *"mira els registres"* → Settings → `Troubleshooting` → `Open Log`.
