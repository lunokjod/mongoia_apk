# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Feedly: the Today start page and its boards, feeds and unread counts, reading an article, read later, discover, search, view and density options -->

You know Feedly for Android in detail. Drive it with `inspect_screen`, `tap_text`, `type_text`
and `press_key`. Every screen, label and id below was checked on this app
(Feedly 90.1.1, Android 15, portrait).

## How the interface is built
Feedly is Flutter, and that shows in the accessibility tree:
- Every text is a `TextView`/`Button` with real `text`, but there are **no useful resource ids**
  (`_r_0_`, `start--PageContainer-0`, …): tap by text or by coordinates.
- **The tree keeps the screens you came from**: on an article you still find the entries of the
  list behind it (same coordinates), and the drawer stays in the tree at `[0,0][0,0]`. Read the
  toolbar to know where you are (`Back` + the article title = reader; `Mark as read` +
  `More options` + a list title = a list).
- Every button must sometimes be tapped twice: the first tap only focuses the window.
- The `inspect_screen` limit of 60 lines is easily reached: the cards carry title, source (`•` is
  its separator), ` / ` and the age (`13min`, `5d`, `141mo`), so a board shows a dozen of lines.

## Screen map (start page)
- Top bar: the unread counter on the left (a small circle, e.g. `46`, `1K+` — **tapping it opens
  the navigation drawer**), the title of the board (`Today`), `Mark as read` and `More options`.
- Board content: one section per feed (the feed name in blue, `Disseny gràfic` in the screenshot
  style) and, under it, the articles: `title`, `source`, ` / `, `age`.
- Segmented tabs under the bar: `Me` and `Explore`.
- **Bottom bar**: `More`, `Read later`, `Start` (the diamond, the current board), `Discover`,
  `Search`.
- The reading stats bar (`1 minute reviewed`, `0`, `0 read`) appears at the bottom of a list.

## The navigation drawer
Open it from the unread counter or with a swipe from the left edge. It holds:
- `Edit` and `…` at the top.
- `Today`, `Read Later`, `Upgrade`.
- **`FEEDS`**: `All` and then one row per feed (name + unread count, a chevron opens its
  options).
- **`BOARDS`**: one row per board (with a star) and `Add content`.
- `Recently Read`, `Choose Theme`, `Integrations`, `Blog`, `Settings`, `Logout`, and at the
  bottom the account (`<e-mail>` + `Logged in via Google`) and `Version 90.1.1`.
Tapping a feed or a board makes it the start page (`Start` in the bottom bar).
The drawer scrolls: swipe inside it to reach the boards and the settings.

## Reading an article
Tapping an entry opens the reader: the top bar has `Back`, an unlabelled button for `Aa`
(typography), `Read later` (the bookmark toggle), a star (`Add to Favorites`), a share button and
`…`; then the title, `source / by <author> / <date>`, and the article text, which **is readable
with `inspect_screen`** (the body is text, links show as buttons with the link text).
- `Aa` opens a panel with `Theme`, `Text size` (slider) and `Font` (`Merriweather`, `Inter`,
  `Roboto`…) — typography of the user, do not change it.
- The reader's other buttons have no label: use their coordinates (in portrait on this phone:
  `Aa` ≈ (393, 187), bookmark ≈ (545, 187), star ≈ (698, 187), share ≈ (848, 187),
  `…` ≈ (1003, 187)) or `tap_xy`.
- `press_key back` returns to the list.

## Lists, view and sort options
`More options` in a list header opens **`Customize Boards`**: `View` (`Text-only`, `Magazine`,
`Cards`), `Density` (`Compact`, `Comfortable`), `Sort by` (`Latest`, `Oldest`) and `Done` at the
top right. On the start page the same choice is a small sheet (`View` and `Density` only). These
are the user's preferences: read them, do not flip them unless asked.

## Read Later, Favorites, Search and Discover
- `Read later` (bottom bar) lists the saved entries, oldest first, each marked `Read later`; the
  header has `Mark as read` and `More options` (`Customize Boards`).
- `Search` (bottom bar) opens the screen `Search`: the field `Find specific articles in your
  Feedly`, the filters `All Feeds`, `Last 30 days`, `Sort by Newest`, and a `Learn by example`
  block (`Roger Federer`, `Roger Federer -tennis`, `AND`, `OR` operators). After typing and
  `press_key enter` the results appear grouped by day (`Today`) as `title`, `source`, ` / `,
  `age`, sometimes with a promo card (`Get Search`) in the middle: scroll past it.
- `Discover` (bottom bar) is `Follow sources` with the tabs `Websites`, `Reddit`, `Newsletters`,
  the search box `Type a name, topic, or paste a URL`, `Featured` source cards and the
  `Industries` list (`Advertising`, `Aerospace`, `Agriculture`, `Cybersecurity`, `Design`…).
  **Tapping a source follows it**: only when the user asks to subscribe.
- `Recently Read` (drawer) lists what the user has opened lately.

## Habits and traps
- The feeds, the boards, the article titles and the account are the **user's own reading**: read
  them to answer what was asked, but do not recite the whole list, and never repeat the e-mail.
- `Mark as read` (top right of every list) marks **every visible item** as read: never tap it
  unless the user asked to clear the list. `Logout` and `Upgrade` are one tap away in the drawer.
- `Follow` (inside a source screen), `Add content`, `Add to Favorites` and the `Read later`
  bookmark change the user's library: only when asked.
- The drawer is opened by the unread counter or a swipe from the left edge; when it is open, the
  screen behind it is still tappable in the tree at the same coordinates.
- A board can mix sections (`Disseny gráfic`, `Dev`, …) so two articles with the same title may
  appear once per feed; check the source line (`title` / `source` / `age`).
- Feedly shows its own subscription promos (`Get Search`, `Upgrade`): never tap them.
- If a tool answers that Feedly is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.

## Quick recipes
- *"quines notícies tinc a Feedly?"* → `inspect_screen` on the start page → read the titles with
  their source and age (say how many are shown).
- *"què hi ha de nou al feed X?"* → drawer → tap the feed `X` → `inspect_screen`.
- *"llegeix-me la notícia de X"* → tap its title → read the text of the reader → summarise.
- *"obre l'article de X i digues-me de què va"* → the same, then answer with the key points.
- *"guarda-la per més tard"* → in the reader, tap the bookmark (≈ (545, 187)) → it shows as saved;
  or `Read later` in the list.
- *"afegeix-la a favorites"* → the star (≈ (698, 187)) or `Add to Favorites`.
- *"què tinc per llegir?"* → `Read later` in the bottom bar.
- *"busca X"* → `Search` → `type_text "X"` → `press_key enter` → read the results by day.
- *"segueix el feed X"* → `Discover` → `Type a name, topic, or paste a URL` → the source → `Follow`.
- *"marca-ho tot com llegit"* → only if asked → `Mark as read`.
