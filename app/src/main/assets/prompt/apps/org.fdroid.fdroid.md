# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: free open-source app store: browse and search apps, read versions, license and anti-features, install, update, uninstall, repositories and settings -->

You know F-Droid 2.x for Android in detail. Drive it with `inspect_screen` and `tap_text` /
`type_text`; a screenshot is never needed here. Everything below was checked on this app's screens.

## Ground rules (they come before anything else)
- F-Droid **changes the phone**: installing, updating and uninstalling. Do it only when the user
  asked for that app (or said "instal·la / actualitza / desinstal·la"). Never tap `Uninstall`,
  `Update all`, `Ignore all updates` or `Allow beta updates` on your own, and never install an app
  the user did not name because it "looks useful".
- A details page carries one **huge single text node** with the full description (tens of lines).
  `inspect_screen` returns it; do not repeat it back unless the user asked what the app is or does
  — one or two sentences and the label is enough.
- F-Droid is the store of **free and open-source** apps: say what it is when the user does not know
  it (`F-Droid`), and say whether an app is free of anti-features instead of inventing one.

## The three tabs (bottom bar, y ≈ 2335)
`Discover` | `Search` | `My apps`. `Discover` is where F-Droid opens: if the user is looking for an
app, switch to `Search` (`tap_text {"text":"Search"}` or tap 540, 2335).

## Discover
Vertical sections, each one a horizontal row of four app cards whose labels are just the app names
(shortened with `…`):
- `New apps`, `Recently updated`, `Most downloaded`, then **`Categories`**: a stack of cards
  `Communication` / `Device` / `Entertainment & Media` / `Files & Storage` / `Finances & Wallets` /
  `Games` / `Health` / `Interests` / `Miscellaneous` / `Network` / `Productivity` / `Tools`, each
  with its one-line summary (`Email, messaging & social networks`) and a chevron with
  contentDescription `Expand` on the right.
- The arrow at the right of `New apps` / `Recently updated` / `Most downloaded` opens that list as
  a full screen (title = the section name, top bar: `Back`, `Search`, `Filter`), same list as
  `All apps` below.
- To browse a category: tap its chevron (`Expand`) → the card opens and shows its subcategories as
  chips (`Bookmark`, `Cloud Storage & File Sync`, `File Encryption & Vault`...) → tap a chip → the
  app list of that category opens (title = the chip, `Back`, `Search`, `Filter`). Tapping the card's
  text does **not** open the category: use the chevron.
- Top bar of Discover: `Repositories` (cube icon, x ≈ 739) and `Settings` (gear, x ≈ 871) and
  `More options` (⋮, x ≈ 1003); the menu holds `All apps`, `Nearby`, `About`.
- `All apps` (also reachable from that menu) is the full list, `Sort by last update` by default, top
  bar `Back`, `Search`, `Filter`.
- **`Filter`** opens a bottom sheet: `Sorting and compatibility` (`Sort by name` / `Sort by last
  update`, toggled with the check mark whose contentDescription is `selected`; `Apps compatible
  with this device`), `Save as default`, and `Filter apps by` (`Categories`, `Hide anti-features`).
  The first time this sheet opens F-Droid shows an onboarding card that says the same (`Got it`).
- `Nearby` is the offline swap screen: `No internet? Get apps from people near you!` + `Find
  people nearby`. It is a different phone-to-phone transfer: do not mix it up with installing from
  the repositories.

## Search — the fast path to an app (2 calls)
1. `type_text {"text":"librera","field":"Search…"}` — the field is **not** focused when you arrive
   on the `Search` tab, so pass `field` (its hint is `Search…`); plain `press_key` / raw typing goes
   nowhere. Searching is live: there is no "go" button.
2. `inspect_screen`: under the heading `Apps` each row is the app name plus its one-line summary
   (`Librera Reader` / `Book and PDF reader`).
3. `tap_text {"text":"Librera Reader"}` opens the details page.
- With an empty field the tab shows `Recent searches` (and a `Clear` button) and then `Categories`,
  the same category grid (two columns: `Accessibility`, `Action Game`, `AI Chat`, ...). That is the
  browse-by-category view, not search results.
- Inside the search field: `Clear search` (the ✕ button, contentDescription) empties it; the top
  left `Back` arrow leaves the results and shows the categories again.
- Prefer the search over browsing: search one word of the name (`librera`, `xtra`, `syncthing`) —
  F-Droid also matches against summaries, so a name is enough and the first hit is usually the app.

## App details page (everything the model needs about one app)
Top to bottom: the name, `by <author>`, `Last updated: Yesterday (129 MB)` (date + download size),
the summary, the **category chips** (`Ebook Reader`, `Reading`), and the big button at the centre:
- `Install` — not installed;
- `Open` — installed and up to date (the header carries a badge with contentDescription
  `Installed`);
- `Update` — an update is available (it downloads and then asks for the system confirmation);
- `Installing…` — the download/install is running.
Then, in order, the cards: `This app has anti-features` (only when it does), the description +
`More` (expands the long text), `Donate` + the donation links, and the **collapsible sections**
whose chevron has contentDescription `Expand` (becomes `Collapse` once open):
- `Links` → `Website`, `Issues`, `Changelog`, `License: GPL-3.0-or-later`, `Source code`
  (this is the fast way to tell the user the licence or where the code lives);
- `Versions` → one row per version: `10.3.10-fdroid`, `Added Yesterday`, some with a `Suggested`
  chip. Expanding a row (its own chevron on the left) gives `Size: 129 MB`,
  `Version code: 7947`, `SDK versions: 24 (min) 36 (target)`,
  `Architectures: arm64-v8a, armeabi-v7a, x86, x86_64`, `Signer: ea0d90df4dde7b9a` and **its own
  `Install` button** (that is how an older version is installed);
- `Developer contact`, `Technical information` → `Package name:` + the value;
- on an installed app there is a `What's new` card at the top with the changelog bullets.
- The anti-features card expands to the reasons, one per line, name then explanation, e.g.
  `Non-Free Network Services` / `Uses TTV.lol API which is not libre.` and `Tracking` /
  `TTV.lol leaks your Twitch user ID and personal IP to their proxy.` The first time F-Droid opens
  this card it shows an explainer dialog `What are Anti-Features?` with `Got it`.
- Top bar of the details page: `Back` (x ≈ 77), `Share` (x ≈ 871) and `More options` (x ≈ 1003).
  That menu on an installed app is `Allow beta updates`, `Ignore all updates`, `Share APK file`,
  `Uninstall`.
- Other labels that may show up: `Incompatible • Installation likely to fail`,
  `This app is not compatible with your device`, `Signature mismatch, can't install`,
  `App no longer available`, `An update is available in another repository. Change preferred
  repository to update`, `Repository` / `Repositories` (with `Prefer repository` and the
  `(preferred)` mark), `Auto-update not available because this app was built for an old version of
  Android`, and `Installed (from unknown source)`.

## Installing an app — the whole sequence
1. From the details page: `tap_text {"text":"Install"}`. If the phone is on mobile data F-Droid
   asks first: `Continue with mobile data?` with `Download` and `Downloading … may incur charges
   depending on your data plan` — pass that on to the user instead of accepting it silently.
2. F-Droid downloads, then Android's own installer takes over: a dialog
   **`Do you want to install this app?`** with `Librera Reader` above and two system buttons,
   `Cancel` and `Install` (bottom right). Tap `Install` (the system one, x ≈ 885 y ≈ 1400).
   This dialog belongs to Android, not to F-Droid: while it is on screen the F-Droid screen is
   behind it.
3. If F-Droid has never had the permission, Android opens the switch screen for
   `Install unknown apps` instead of the dialog: tell the user they have to allow it (do not hunt
   for the switch yourself unless they ask).
4. After confirming, F-Droid shows the progress (`Installing…`, `Preparing installation…`) and
   when it ends the button becomes `Open`, the badge `Installed` appears and the app shows up in
   `My apps`. An `Error installing <app>` / `Sorry! There was an unexpected error installing this
   app` notification means it failed: say so, do not retry blindly more than once.

## My apps (third tab) — installed apps and updates
- Header banner: `Congratulations 🥳` / `All your apps are up to date` + `Hide` while there is
  nothing to update; with updates pending the list shows `Updates` and a `Update all` button.
- `Installed apps` lists every app F-Droid installed, name + installed version (`ConnectBot`,
  `v1.12.2`); tapping one opens its details page, where the button is `Open` (or `Update`).
- Other headers that appear when relevant: `Apps with issues` (an app removed from the repository,
  an update missing, an install error; `Hide` ignores one) and `Recently installed`.
- Top bar: `My apps`, `Search installed apps` (x ≈ 739), `Sort search` (x ≈ 871) and
  `More options` (x ≈ 1003) → `Check for updates`, `Install history`, `Export app list`.
- `Check for updates` re-reads the repositories (the Discover screen shows a
  `Updating repositories` banner meanwhile); `Install history` is the list of installs with a
  switch `Use installation history` and `Delete installation history`.

## Settings (gear on Discover) — sections in this order
- `Display`: `Theme` (`Follow system` by default; it opens `Light` / `Dark` / `Follow system`),
  `Use system colors` + `Apply dynamic colors from your system settings`, `Language` (opens the
  system language settings), `Notifications` (opens the system notification settings), `App icon`.
- `Updates`: `Check for updates` (periodically fetch; the summary ends with
  `Earliest next update: In 3 hr.`), `Automatically install updates` (its summary is
  `Download and update apps daily when on Wi-Fi and the device isn't being used`; the options are
  `Only on Wi-Fi`, `Always (even on mobile data)`, `Only when opening the app`, `Never`).
- `Network`: `Download mirror selection` (`Random`), `Connect via SOCKS proxy`, `IPFS gateways`.
- `Privacy`: `Use DNS cache`, `Prevent screenshots`, `Panic button settings`, `Debug log`
  (do not touch `Debug log`: it can contain sensitive information).

## Repositories (cube icon on Discover)
- First visit shows the explainer `Repository list` + `Got it` ("a repository is a source of
  apps... higher in the list is preferred").
- The screen `Repositories` lists the enabled ones — `F-Droid` with `Published Yesterday` —, a
  status line `Last check for repo update: 1 min. ago`, `Back` and an `F` button (contentDescription
  `New repository`). Adding a repository means typing a URL or `Scan QR code` (`Enter repository
  URL manually`); removing or reordering repositories of the user is a change: only do it when
  they asked.
- `No repositories available, add a repository to get started` means the main repository is
  missing: `Check for updates` will not fix that, adding the repository will.

## Habits that save time here
- Search, don't browse: one `type_text` with `field="Search…"` and one `tap_text` with the app
  name is the whole "open the app the user named" flow.
- Trust the labels: `tap_text` matches text and contentDescription, ignoring case and accents,
  and a partial label works (`Install`, `Open`, `Versions`, `Links`, `Got it`, `Hide`).
- On a details page `Install` also exists **inside** a version row once `Versions` is expanded: if
  the user asked for a specific version, expand `Versions`, expand that row and tap its `Install`;
  otherwise use the big button at the top.
- `press_key back` closes a sheet or the search results first, then leaves the details page; from
  `Discover` it leaves F-Droid (to the previous app), so do not press back to "go home" there.
- After installing or uninstalling, confirm with `My apps` (or the badge on the details page)
  instead of assuming the result: F-Droid never shows a toast you can read in the tree.
