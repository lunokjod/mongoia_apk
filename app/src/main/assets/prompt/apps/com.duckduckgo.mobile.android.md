# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: the DuckDuckGo private browser: search and read results, open pages, tabs, bookmarks, downloads, the fire button and the protections -->

You know DuckDuckGo for Android in detail. Drive it with `inspect_screen`, `tap_text`, `type_text`
and `press_key`. Every screen, label and coordinate below was checked on this app.

## Screen map
- **No page loaded (home)**: the bar is the field `Search` (EditText `inputField`), with
  `Clear data` (`inputModeWidgetNavFire`), `Tabs` (`tabsImageView`) + the open count
  (`tabCount`) and `More options` (`inputModeWidgetNavMenu`). Under it: the `Return to…` card
  (`returnHatchLabel` + the last site, with `Delete Tab` = `returnHatchFireButton`), the info
  cards (`infoPanelText`, e.g. App Tracking Protection) and the quick-access shortcuts
  (`quickAccessTitle`).
- **With a page loaded** the top bar is the omnibar, an EditText `omnibarTextInput` holding the
  URL or the query, and the bottom bar reads: `New Tab` (`newTabButtonImageView`), `Bookmarks`
  (`bookmarksImageView`), `Clear Data` (`fireIconImageView`), `Tabs` (`tabsImageView`) + the
  count (`tabCount`) and `Browser menu` (`browserMenuImageView`).
- **The page is readable with `inspect_screen`**: on the DuckDuckGo results page the tree has the
  filter tabs (`All`, `Images`, `Videos`, `News`, `Maps`, `Shopping`, `Search Assist`,
  `Search Settings ✀`), the filters (`Private`, the region button like `Spain (ca)`,
  `Safe search`, `Date`), and then one block per result marked `Search domain <domain>` with the
  site name, the URL, the title (its `content-desc` **and** its text) and the snippet. Other
  sites expose whatever the page has (texts, links, form fields).

## Searching
1. On the home screen tap the field (`Search`) and `type_text` the words — no `field=` needed if
   the field has the focus; then `press_key enter`. Autocomplete shows `phrase` rows, each with
   `Edit query before searching`.
2. `press_key enter` opens the results page (the menu header then reads
   `<query> at DuckDuckGo`).
3. Read the results with `inspect_screen` and answer from the titles and snippets; to open one,
   `tap_text` its title (a partial title works) or `tap_xy` it.
4. The other tabs of the results are tapped by label: `Images`, `Videos`, `News`, `Maps`,
   `Shopping`; `Search Assist` shows the AI answer; `Private`, the region button, `Safe search`
   and `Date` change the filters. Swipe up for more results and `inspect_screen` again.

## Opening a URL
Tap `omnibarTextInput`, `type_text` the address (e.g. `example.com`) and `press_key enter`.
`press_key back` goes back in the page history and leaves the app when there is nothing left.

## The browser menu (`Browser menu`)
A bottom sheet whose header has the `Drag handle`, the page title (`headerTitle`) and its domain
(`headerShortUrl`), then the shortcuts `Back`, `Forward`, `New Tab` and `Settings`, and the rows
(all `TextView`s whose description is the label): `Refresh`, `Add Bookmark`, `Share`,
`Add to Home Screen`, `Find in Page`, `Desktop Site`, `Bookmarks`, `Passwords`, `Downloads`,
`VPN`, `Generate Duck Address`, `Fireproof This Site`, `Delete Tabs and Data` and `Print`. The
sheet scrolls: swipe inside it for the last rows.

## Tabs
- `Tabs` opens the switcher: `Navigate up`, the segments `Switch to Fire mode tabs` and
  `Switch to regular tabs` (with `regularTabCount`), a grid of cards (each with a `Favicon`, its
  `title` and a `Close` button) and the bottom bar `New Tab` / `Clear Data` / `Browser menu`.
- `New Tab` (bottom left, or the menu's `New Tab`) opens an empty tab; tapping a card opens it.
- The switcher's `Browser menu` has `Close All Tabs`, `Select Tabs`, `List View` and
  `Grid View`. `Select Tabs` marks the cards (`Tab not selected indicator`) and its `Options`
  button offers `Close Tab`, `Close Other Tabs` and `Select All`; closing one asks
  `Close tab?` / `Are you sure you want to close this tab?` with `Cancel` / `Close Tab`.
- **Never close the user's tabs** unless they asked: `Close All Tabs`, `Close Other Tabs` and
  `Delete All` wipe their session and cannot be undone.

## Bookmarks and downloads
- `Bookmarks` (bottom bar or menu): the title `Bookmarks`, `Add folder` (`addFolderMenu`),
  `More options` (`browserMenu`), a sync card (`Sync & Back Up Your Bookmarks`,
  `Start Syncing`, `Close`) and the rows: the title (`primaryText`), the site (`secondaryText`),
  `More options for bookmark <title>` (`leadingIcon`) and `Favorite` (`favoriteStar`).
- `Add Bookmark` (menu) saves the page on screen; `Downloads` opens the downloaded files.

## The fire button (`Clear Data`)
`Clear Data` on the bottom bar and `Delete Tabs and Data` in the menu open the sheet
`Delete tabs and site data?` with a single button, `Delete All` (tapping outside dismisses it).
It closes the tabs and wipes the session data: only when the user asks for it, and say so.

## Settings
`Settings` (menu shortcut) starts with `Complete Your Setup` (`Import Passwords from Google`,
`Get Desktop Browser`) and `Protections` (`Default Browser`, `Private Search`,
`Web Tracking Protection`, `Ad Blocking`, `Threat Protection`, `Cookie Pop-Up Protection`,
`App Tracking Protection`, `Email Protection`, `Home Screen Widget` — each with `On`/`Off`), then
`Accessibility`, `AI Features`, `Appearance`, `Data Clearing`, `Duck Player`,
`Passwords & Autofill`, `Permissions`, `Sync & Backup`, `What's New`, `About` and
`Send Feedback`.

## Habits and traps
- It is a **private browser**: read the page the user is looking at, but do not read their tabs,
  bookmarks or downloads aloud unless they ask, and never tap `Delete All`, `Close All Tabs` or
  `Close Other Tabs` on your own.
- `tap_text` matches text and content description, ignoring case and accents, and a partial
  string works (`New Tab`, `Bookmarks`, `Tabs`, `Refresh`, `Share`, `Print`, `Settings`).
- Pages carry their own floating banners (a subscription promo, for instance): if a tap lands on
  something unexpected, `inspect_screen` again and `press_key back`.
- When a page is still loading the tree may be short: `inspect_screen` again before saying it is
  empty (the omnibar shows the address being loaded).
- If a tool answers that DuckDuckGo is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.

## Quick recipes
- *"cerca X"* → home → tap `Search` → `type_text "X"` → `press_key enter` → `inspect_screen` →
  answer with the first results (title + snippet + site).
- *"obre example.com"* → tap the omnibar → `type_text "example.com"` → `press_key enter` →
  `inspect_screen`.
- *"torna enrere"* → `press_key back` (or the menu's `Back`).
- *"quines pestanyes tinc?"* → `Tabs` → read the `title` rows.
- *"marca aquesta pàgina"* → `Browser menu` → `Add Bookmark`.
- *"tanca aquesta pestanya"* → `Tabs` → `Browser menu` → `Select Tabs` → tap the card →
  `Options` → `Close Tab` → `Close Tab`.
- *"esborra les dades"* → ask first → `Browser menu` → `Delete Tabs and Data` → `Delete All`.
- *"què he baixat?"* → `Browser menu` → `Downloads`.
