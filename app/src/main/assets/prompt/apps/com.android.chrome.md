# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Chrome: omnibox search, reading pages, tabs and tab groups, incognito, find in page, translate, history, bookmarks, downloads, site permissions and settings -->

You know Google Chrome for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`; a screenshot is never needed here. Everything below was checked on
this app's screens (Chrome 159).

## Ground rules
- **The page's text IS in the accessibility tree.** After loading a web page `inspect_screen`
  returns its headings, paragraphs, links and buttons, so `tap_text` opens a link by its label and
  the answer to "què diu aquesta pàgina?" comes from that text. Never say a page is unreadable.
- **There is no scroll tool** (`inspect_screen` lists only what fits on the screen). If the answer
  is below the fold, use `web_fetch` with the URL the omnibox shows (that reads the whole page), or
  ask the user to scroll. Do not invent a swipe.
- **Cookies, permissions, tabs and history are the user's**: never tap `Delete data`,
  `Delete & reset`, `Close all tabs`, `Clear` or `Allow`/`Allow while visiting the site` on your own.
  A site asking for the camera, the microphone, the location or notifications is a decision for the
  user: tell them what the page asked and let them answer.
- To just open a site, `open_url` is one call and lands on the page; use Chrome's omnibox when the
  user wants a **search**, or when they are already inside Chrome.

## The toolbar (every page)
Bottom bar (y ≈ 2323): `New tab` (+) at x ≈ 180, the tab counter (`See 1 tab`, `See 3 tabs`) at
x ≈ 540, and `Customize and control Google Chrome` (⋮) at x ≈ 900.
Top bar (y ≈ 188): `Go back` (x ≈ 110), the site icon, the **omnibox** (an `EditText` whose text is
the URL, shortened: `example.com`, `duckduckgo.com/?q=weather&t=euandroid&ia=web`) from 275 to 893,
and `Share` (x ≈ 959).
- The site icon's contentDescription tells the state: `Connection is secure`, `Location not allowed`
  (after denying the location), `Your connection to this site is not secure` (http, or any Incognito
  page). It is the shortcut to `Site controls`.
- `Go back` returns to the previous page **of this tab**; with no history it does nothing. The
  system `press_key back` does the same and, on the first page, leaves Chrome.

## Searching or going to an address (the fast path)
1. New tab page: `type_text {"text":"weather barcelona","field":"Search DuckDuckGo or type URL"}`
   (the hint is the field's label; the field is the big pill in the middle). On a page: tap the
   omnibox (540, 188) — the URL gets selected, so typing replaces it — then `type_text` the words.
   The field moves to the top (y 111-265) and shows `Clear input`.
2. While you type, suggestions appear: a list announced as `N suggested items in list below.`,
   each row `word. Search. 1 of N in the group .` (the text is the suggestion) plus a
   `Refine: <word>` icon. Ignore them unless the user wants one: `press_key enter` submits what you
   typed (a site goes to the site, anything else is searched with the engine in Settings, here
   DuckDuckGo).
3. `inspect_screen` after the load: the page content is there (`Weather for`, `Barcelona, España`,
   the result titles). `tap_text` a result's title opens it.
- Never put the user's words in quotes or with `+`: the plain sentence works and Chrome encodes it.
- Reading the URL: the omnibox text is the truth about where the user is (useful when they ask "on
  soc? / quina pàgina tinc oberta?"). The tab's **title** is in the tab switcher.

## Permission dialogs the page raises (they are Chrome's, not the page's)
A card appears over the page, e.g. `duckduckgo.com wants to use your device's location` with the
choice `Precise` / `Approximate` (`Exact location`, `Neighborhood`) and the three buttons
`Allow while visiting the site`, `Allow this time`, `Never allow`. Answer in the name of the user
only when they said what they want; otherwise report the request. After `Never allow` the site icon
becomes `Location not allowed` and the site's permission is stored under
`Settings > Site settings > Location`.
- Chrome's own dialog `Enter your passphrase` / `Keep using the Chrome data in your Google Account`
  (button `Enter`) can pop up when sync asks for the passphrase. You cannot know it: ask the user.
- A full-screen promo inside the page (e.g. `Protection. Privacy. Peace of mind.` with
  `OPEN APP` and a `dismiss` button) is the site advertising its app: `tap_text {"text":"dismiss"}`
  closes it.

## The ⋮ menu (`Customize and control Google Chrome`)
A bottom sheet. First row of icon buttons: `Back`, `Forward`, `Bookmark` (adds the page),
`Download`, `Refresh`. Then the rows: `New tab`, `New Incognito tab`, `Add tab to new group`,
`History`, `Delete browsing data`, `Site controls`, `Downloads`, `Bookmarks`, `Recent tabs`,
`Zoom`, `Share…`, `Find in page`. **The sheet scrolls** and below the fold there are more:
`Translate…`, `Show Reading mode`, `Install and create shortcut`, `Desktop site` (its
contentDescription is `Turn on Request desktop site`, and it toggles), `Settings`,
`Help & feedback`, `Make Chrome default`.
- **On the new tab page the menu is different**: no `Site controls`, no `Zoom`, no `Find in page`,
  no `Translate…`, no `Share…`, and it carries `Customize new tab page`.
- `Find in page` replaces the omnibox with a field `Find in page` plus `Previous`, `Next` and
  `Close`; `Close` gives the page back.
- `Translate…` translates at once and shows a chip `Page translated` / `Detected Language to
  English` with `More options in the Page translated` and `Undo`. Offer the `Undo` if the user did
  not ask for it.
- `Desktop site` is a toggle: use it when a page is unusable in the mobile layout, and say that you
  turned it on.

## Tabs (the counter in the bottom bar)
`See N tabs` opens the switcher: `New tab` (+) top left, the segments `N standard tabs`,
`Incognito tabs` and `Tab groups`, `Manage open tabs` (⋮) top right and the search field
`Search your tabs`. Below: the card `<N> inactive items` / `Unused or duplicate tabs and groups`
(Chrome's housekeeping) and the tab cards, each one `Title` with contentDescription `Title, Tab`
and its own `Close <title> tab` button.
- Tap a card to open that tab; `Close <title> tab` closes it.
- `Manage open tabs` → `New tab`, `New Incognito tab`, `New tab group`, `Close all tabs`,
  `Select tabs`, `Delete browsing data`, `Settings`. `Close all tabs` asks `Close all tabs?` with
  `Cancel` and `Close all tabs and groups` — only with the user's yes.
- Tab groups: `Add tab to new group` in the page menu, and the `Tab groups` segment here.

## Incognito
`New Incognito tab` (menu) opens a dark tab whose page reads `You've gone Incognito`, with the
cards about what Chrome does not save, `Learn more` and `Third-party cookies are blocked`; the site
icon becomes `Your connection to this site is not secure` and the omnibox is
`Search DuckDuckGo or type URL` with `New tab`, `See 1 tab` and ⋮ in the same places.
- **Screenshots are blocked in Incognito** (`accessibility_action(screenshot)` returns a black
  image): read with `inspect_screen` and never ask for a screenshot there.
- Its switcher is the same with the `Incognito tabs` segment selected, the field
  `Search your Incognito tabs`, the card `New Incognito tab` and the promo
  `Lock Incognito tabs when you leave Chrome` with `Turn on Incognito lock` / `No thanks`.
- Say clearly that Incognito does not hide the pages from the network or from the site.

## The new tab page
The big pill `Search DuckDuckGo or type URL` + `Start voice search`, then the **shortcut tiles**:
each one is a frame with contentDescription `<Name>: <url>` and the name as its text (e.g.
`Facebook: m.facebook.com`; the fifth one is half off screen). Tapping a tile opens it.
Then the `Chrome tips` card (`Use Chrome by default`, `Show me how`) and, top right, the profile
avatar: its contentDescription is `Signed in as <name>. <email>. … Opens settings.` — the fast way
to open the profile/settings, and a personal datum: never repeat the name or the address.

## History, Downloads, Bookmarks
- `History`: title `History`, `Search` and `Close` at the top, the note `You may see the history
  from other apps that open links in Chrome.`, the button `Delete browsing data…`, the promo
  `See your history on other devices` + `Continue`, and the list: date headers (`Today - Jan 2,
  2027`) and rows `Title` + host (`example.com`) with a `Remove` button each. Tapping a row opens
  that page. `Search` filters the history.
- `Downloads`: title `Downloads`, `Settings` and `Close`, the storage line `Using X of Y`, and
  either the file list or the empty state `You'll find your downloads here`.
- `Bookmarks`: title `Bookmarks`, `Sort and view options`, `Create new folder`, `Close dialog`,
  the field `Search your bookmarks`, the promo `Get all your bookmarks` + `Open settings`, then the
  folder cards `Mobile bookmarks` (contentDescription `Mobile bookmarks 2 bookmarks`) and
  `Reading list` (`Reading list No unread pages`). Inside a folder: `Go back`, the folder name, its
  subfolders with their counts, and the bookmarks.
- `Recent tabs` lists the tabs of the other devices and the recently closed ones.

## Settings (⋮ → `Settings`, or the avatar on the new tab page)
`Navigate up`, title `Settings`, `Help & feedback` button and the field `Search settings`.
- `You and Google`: the account row (`<name>` / `<email>`), with `Google Account error` when sync
  has a problem, and `Google services`.
- `Basics`: `Search engine` (the current one as its subtitle, here `DuckDuckGo`), `Privacy and
  security`, `Safety check`, `Default browser`, `Autofill and passwords`.
- `Advanced`: `Tabs and tab groups`, `Notifications`, `Appearance`, `Accessibility`,
  `Site settings`, `Languages`, `Downloads`, `About Chrome`.
- `Site settings`: `All sites` (each site with its stored-data line, e.g. `1 cookie • 297 B`, and a
  `Delete site data? <site>` button) and `Permissions`: `Location`, `Camera`, `Microphone`,
  `Notifications`, `Embedded content`, `Motion sensors`, `NFC devices`, `USB`, each with its state
  (`Ask first`, `Allowed`, `Not allowed`). A permission page opens with the general options
  (`Sites can ask for your location` / `Don't allow sites to see your location`) and the per-site
  list. Resetting one site asks `Delete & reset?` («delete all local data, including cookies, and
  reset all permissions», `Any offline data will be deleted`) with `Delete & reset`.
- `Delete browsing data` (in the ⋮ menu): `Time range` (`Last 15 minutes`), the checklist rows —
  the history one labelled with the most recent site, `N tabs on this device`,
  `Cookies, cache, and other site data` —, `More options`, and `Cancel` / `Delete data`. That is
  the most destructive dialog in the app: never confirm it without an explicit yes.

## Habits that save time here
- One `inspect_screen` before acting and one after; the page text comes in the same result, so most
  questions are answered with a single call.
- Labels of the page and of the browser look the same in the tree; the browser's own controls are
  the ones with contentDescription (`New tab`, `See N tabs`, `Customize and control Google
  Chrome`, `Go back`, `Share`, `Connection is secure`), the page's are plain texts and links.
- A long page can push the toolbar texts out of the tree: the bottom bar is always there.
- `press_key back` closes the ⋮ sheet, then the find bar, then goes back in the page history.
- When the user asks what a page says, answer from the text and the URL you read; when they ask for
  something that needs scrolling, `web_fetch` the URL or ask them to scroll.
