# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: the Firefox browser: search and read pages, tabs, bookmarks, history, downloads, find in page, site info, private tabs and settings -->

You know Firefox for Android in detail. Drive it with `inspect_screen`, `tap_text`, `type_text`
and `press_key`. Every screen, label and id below was checked on this app
(Firefox 162, Android 15, portrait).

## How the interface is built
The whole browser is Jetpack Compose: most nodes are plain `View`s or `Button`s, the useful ones
carry a **test tag as resource-id** (`ADDRESSBAR_URL_BOX`, `TabCounterTestTags.tabCounter`, …) and
their text usually sits in the **content description** instead of `text`. `tap_text` matches both,
ignoring case and accents, and a partial label works (`More options`, `New tab`, `Site information`,
`Bookmark page`, `Find in page`, `History`, `Bookmarks`, `Settings`, `Close tab`).

## Screen map
- **Home (no page loaded)**: the address bar is `ADDRESSBAR_URL_BOX` (description
  `Search or enter address`), on its left the search engine button `SEARCH_SELECTOR`
  (`<engine>: search engine selector`), then `ADDRESSBAR_TABS_COUNTER`
  (`Non-private Tabs Open: N. Tap to switch tabs.`), `More options` and, inside the page,
  `private.browsing.homepage.button` (`Private browsing`), the `Firefox` wordmark and the
  protection card (`41 trackers blocked`). The shortcuts row and the news stories of the homepage
  are **not** in the accessibility tree: do not look for them, use the address bar.
- **Search mode (address bar touched)**: the toolbar becomes `ADDRESSBAR_EDIT_MODE` with the
  `EditText` `ADDRESSBAR_SEARCH_BOX` (hint `Search or enter address`), the engine button, the
  `QR scanner` button and — once you type — a `Clear` button. Under it the suggestion list: a
  `DuckDuckGo search` row with your words and, when there are any, autocomplete rows.
- **With a page loaded** the toolbar is a single row: `Site information`
  (`browser.toolbar.site.info.secure` when https, `.insecure.connection` otherwise),
  `ADDRESSBAR_URL_BOX` (description ` <page title or domain>. Search or enter address`), the
  `New tab` button, the tabs counter and `More options`.
- **The page**: the content lives in a `WebView` whose `text` is the page title, and inside it
  every text is a `View` with `text`, every link a node with a `content-desc` (the URL) — this is
  what `inspect_screen` reads.
- **Load failure**: the page is `Address Not Found` (`errorTitleText`) with the explanation and a
  `Try Again` button (`errorTryAgain`); a wrong address typed too fast ends up here.

## Searching
1. On the home screen tap the address bar (`Search or enter address`); it turns into
   `ADDRESSBAR_SEARCH_BOX`.
2. `type_text` the words — the field is focused, no `field=` needed — and `press_key enter`.
3. The results open inside the same tab. `inspect_screen` shows them exactly like a normal
   DuckDuckGo page: filter chips (`All`, `Images`, `Videos`, `News`, `Search Assist`,
   `Search Settings`), the filters (`Private`, the region button such as `Spain (ca)`,
   `Safe search`, `Date`) and one block per result marked `Search domain <domain>` with the site,
   the URL, the title and the snippet. Answer from the titles and snippets; to open one,
   `tap_text` its title (a partial title works) or `tap_xy` it. Swipe up and inspect again.
4. **Typing trap**: some IMEs drop characters when text is injected too fast — the box ends up
   with a shorter or scrambled word (`example.com` → `eamle.com`). `type_text` sets the field in
   one shot and reports the text it wrote, so check the box with `inspect_screen` (or read the
   tool's answer): if it is not what you asked for, tap `Clear` and type again, in smaller
   pieces if needed.

## Opening an address
Tap `ADDRESSBAR_URL_BOX`, `type_text` the address (`example.com`) and `press_key enter`.
`press_key back` goes back in the page history; with no history left it closes the keyboard, then
the menu or the tray, and finally leaves the app.

## Reading and moving around a page
- `inspect_screen` returns the page title (the `WebView`'s text) plus the texts and links.
- Scrolling is a normal swipe; the toolbar stays at the top.
- **Long press on a link** (`gesture` / hold) opens a dialog whose header is the link URL
  (`titleView`) and whose rows (`labelView`) are: `Open link in new tab`,
  `Open link in private tab`, `Open in tab group`, `Copy link`, `Copy link text`,
  `Download link`, `Share link`. `press_key back` closes it.
- Links that lead to another app show a chooser (`Open in app` from the menu does it on purpose).

## The browser menu (`More options`)
A sheet with a `Close menu` button. Its content depends on whether a page is loaded:
- **With a page**: the shortcut row `Back`, `Forward`, `Share`, `Refresh`; then the `VPN` card
  (`Try it free`, `Open VPN settings`), `Bookmark page`, `Find in page`, `Desktop site`,
  `Extensions` (`Try a recommended extension`), `More`, then the bottom row `History`, `Bookmarks`,
  `Downloads`, `Passwords`, `Sign in` (`Sync passwords, bookmarks, and more`) and `Settings`.
- **On the home page / a private tab**: no Back/Forward/Share/Refresh and no `Bookmark page`,
  `Find in page` or `Desktop site`; instead there is the `Make Firefox your default` card
  (`Dismiss promotion`) and `Customize homepage`.
- **`More`** (a second sheet, scrolls): `Translate page`, `Summarize page`, `Report broken site`,
  `Add app to Home screen`, `Save to collection`, `Open in app`, `Save as PDF`, `Print`.

## Tabs
- The counter in the toolbar (`TabCounterTestTags.tabCounter`, description
  `Non-private Tabs Open: N. Tap to switch tabs.`, `Private Tabs Open: N` in a private tab) opens
  the **tab tray**.
- Tray segments (tappable): `Private Tabs Open: N`, `Normal Tabs Open: N`,
  `0 tab groups open`, `Synced Tabs Open: N` (each ends with `Tap to switch tabs.`).
- A tab is a card: tap it to switch, its `Close tab <url>` button closes it, and the URL is the
  card's text. Bottom bar: `Open tab search`, `Open tabs menu` and `Add tab`
  (`Add private tab` when the private segment is up).
- **Tabs menu** (`Open tabs menu`): `Select tabs`, `Select all`, `Recently closed tabs`,
  `Tab settings`, `Close all tabs`. `Close all tabs` asks `Close all tabs?` /
  `This will close all open tabs.` with `Cancel` and `Close tabs`.
- `New tab` in the toolbar opens the homepage; Firefox reuses a blank home tab, so the counter
  may not go up.
- **Never close or wipe the user's tabs** unless they asked: `Close all tabs`, `Close tab …` and
  the tray's `×` delete the session and cannot be undone.

## Bookmarks
- `Bookmark page` (menu) saves the page **immediately** — no dialog — and shows the snackbar
  `Saved in “Bookmarks”` with an `EDIT` action. `EDIT` opens the `Edit bookmark` screen:
  `edit.bookmark.item.title.text.field`, `edit.bookmark.item.url.text.field`, a `Clear text`
  button, `Save in` → the folder (`Bookmarks`) and, in the header, `Navigate back` and
  `Delete bookmark` (it deletes at once, without asking).
- `Bookmarks` (menu) opens the list: header `Bookmarks` with `Sorting options` and
  `Add a new folder`, a sync promo (`Keep all your favorite bookmarks together`,
  `Sign in to sync`) when empty, and one row per bookmark (title, site, `…` actions).

## History and downloads
- `History` (menu): `Enter search terms` (`history_search`), `Delete history` (`history_delete`),
  a `Recently closed tabs` row (`N tabs`), then the visits grouped by day (`January 2, 2027`)
  with `title`, `url` and a per-row `Delete` button (`overflow_menu`). Repeated searches of the
  same words are folded into one row (`<words>` + `N pages`). A per-row `Delete` removes the entry
  at once; `Delete history` wipes everything.
- `Downloads` (menu): header `Downloads`, `Navigate back`, `Navigate to Downloads Settings`; empty
  state `No downloads yet` / `Files you download will appear here.`.
- `Recently closed tabs` restores a tab, one tap.

## Find in page
`Find in page` (menu) opens the bar at the bottom: `EditText` `find_in_page_query_text`
(hint `Find in page`, tap it before typing), the counter `find_in_page_result_text`
(text `0/0`, description `0 out of 0`, red when there is no match), `Find previous result`
(`find_in_page_prev_btn`), `Find next result` (`find_in_page_next_btn`) and
`Dismiss find in page` (`find_in_page_close_btn`).

## Site information
`Site information` (the shield/lock at the left of the address bar) opens the trust panel: the
page title (`unified.trust.panel.website`) and domain (`unified.trust.panel.website.url`),
`Secure connection`, `Firefox is on guard. You're protected.`, the `Enhanced Tracking Protection`
switch (`On`/`Off`), the `VPN` row, `Clear cookies and site data` and the privacy settings links.
Turning protection off is a state change on the user's browser: only when asked.

## Private browsing
- `Private browsing` (home page, top right) opens a private tab: `Leave no traces on this device`
  and `Firefox deletes your cookies, history, and site data when you close all your private tabs.`
  The tray then offers `Add private tab`, and its private segment shows the same text.
- **A private tab sets FLAG_SECURE**: `screenshot` / `analyze_image` get a **black image** while a
  private tab is on screen. `inspect_screen` still reads the whole tree, so work from the text and
  tell the user that a picture of that screen is not possible.

## Settings
`Settings` (menu): a `Settings search button` in the header and, in sections:
- **General**: `Search` (the engine, e.g. `DuckDuckGo`), `Tabs` (`Close manually`), `Homepage`
  (`Open on last tab`), `Customize`, `Passwords`, `Autofill`, `Accessibility`, `Language`,
  `Translations`, `Page summaries`.
- **Privacy and security**: `HTTPS-Only Mode`, `DNS over HTTPS`, `Enhanced Tracking Protection`,
  `Site settings`, `Delete browsing data`, `Delete browsing data on quit`, `Notifications`,
  `Data collection`.
- **Advanced**: `Extensions`, `Open links in apps`, `Download Settings`, `Firefox Labs`,
  `Remote improvements`, `Remote debugging via USB`.
- **About**: `Rate on Google Play`, `About Firefox` (the version).
- `Delete browsing data` opens a list of check-marked boxes — `Open tabs` (`N tabs`),
  `Browsing history` (`N addresses`), `Cookies and site data`, `Cached images and files`,
  `Site permissions`, `Downloads` — and the button `Delete browsing data` (`delete_data`).
  **Destructive: only when the user asks**, and say what will be lost.
- `Customize homepage` (home menu) is the `Homepage` screen: `Wallpapers`, the `Shortcuts` switch
  with `Sponsored shortcuts`, and the `Privacy report`, `Continue`, `Bookmarks`, `Recently visited`,
  `Stories` switches (`Sponsored stories`), plus `Opening screen` → `Homepage`, `Last tab`,
  `Homepage after four hours of inactivity`.

## Habits and traps
- Read the page the user is looking at and answer from it, but do not read their history,
  bookmarks, passwords or synced tabs aloud unless they ask.
- The menu changes with the screen: if a row you expect (`Bookmark page`, `Find in page`) is not
  there, the browser is on the home page or in a private tab — check the tree before insisting.
- `Bookmark page` saves without asking and `Delete bookmark` / the history row `Delete` remove
  without asking: make sure that is what the user wanted before tapping.
- A tap on a page link can open a different site than expected (ads, promos, redirects): after a
  navigation, `inspect_screen` and confirm the `WebView` title.
- If a tool answers that Firefox is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.
- `New tab` may not raise the tab counter (blank home tab reuse): do not report a wrong count,
  the tray is the source of truth.

## Quick recipes
- *"cerca X al Firefox"* → home or toolbar → tap the address bar → `type_text "X"` →
  `press_key enter` → `inspect_screen` → answer with the first results.
- *"obre example.com"* → tap `ADDRESSBAR_URL_BOX` → `type_text "example.com"` → `press_key enter`.
- *"torna enrere"* → `press_key back`.
- *"recarrega"* → `More options` → `Refresh`.
- *"tanca aquesta pestanya"* → the tabs counter → `Close tab <url>` (only the one the user named).
- *"quines pestanyes tinc?"* → the tabs counter → read the card URLs/titles.
- *"marca aquesta pàgina"* → `More options` → `Bookmark page` (it saves at once; the snackbar
  confirms it and offers `EDIT`).
- *"què he visitat avui?"* → `More options` → `History` → read the `title`/`url` rows.
- *"troba X en aquesta pàgina"* → `More options` → `Find in page` → type → read the `n/m` counter.
- *"obre-ho en una pestanya privada"* → long press the link → `Open link in private tab`.
- *"esborra les dades"* → ask first → `Settings` → `Delete browsing data` → pick the boxes →
  `Delete browsing data`.
