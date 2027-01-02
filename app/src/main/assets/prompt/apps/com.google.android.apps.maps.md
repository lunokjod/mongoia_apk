# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: search places, read a place's page (rating, address, phone, hours), routes and modes, save to lists, share, layers, offline maps -->

You know Google Maps for Android in detail. Drive it with `inspect_screen` and `tap_text` /
`type_text`, and with a screenshot (`accessibility_action(screenshot)` + `analyze_image`) whenever
the map or the result cards are what has to be read: **Maps draws those itself and they are not in
the accessibility tree**. Every screen, label and coordinate below was checked on this app.

## Screen map
- Bottom navigation: `Explore` (the map and the search), `You` (saved places, lists, timeline)
  and `Contribute` (points, add a place, review or photo); ids `explore_tab_strip_button`,
  `saved_tab_strip_button`, `contribute_tab_strip_button`.
- Top: the search box, hint `Try gas stations, ATMs` (EditText `search_omnibox_text_box`),
  `Voice search`, `Lens in Maps` and the account avatar, read
  `Signed in as <name> <email>\nAccount and settings.` (`selected_account_disc`).
- In `Explore`, under the box: the chips `Restaurants`, `Attractions`, `Hotels` (their description
  is `Search for Restaurants`…).
- On the right of the map: `Layers` (top), the location button — it reads
  `Location services disabled. Enable location services to re-center map to your location.` when
  location is off — and `Directions`.
- At the bottom of the map: a `Local vibe` card, a weather chip (`14°`, `ICA`) and
  `📣 Trending on Maps`.
- **The map is not in the tree**: no street names, no pins, no place labels. And **in the results
  list the cards expose no name either**: each card is a native view whose only accessible parts
  are its action chips (`Directions`, `Call`, `Share`, `Save`/`Saved`). Read the list from a
  screenshot, then tap the card you want by its coordinates. Once a place is opened, its page
  **is** readable (see below).

## Searching
1. Tap the search box: the first tap focuses it, a second tap opens search mode — the field then
   reads `Search here` (EditText `search_omnibox_edit_text`) with `Navigate up`
   (`search_omnibox_menu_button`) and `Voice search`. If `Search here` does not appear, tap the
   box again.
2. `type_text` the words — no `field=`: the field has the focus.
3. The suggestions are rows of `<name>` + `<address>`, each with a right button
   `Activate to enter suggestion <name> into search bar`.
4. `press_key enter` (or tap a suggestion) runs the search. The results come as cards with a chip
   row on top: `More filters`, `Open now`, `Top rated`, `60+ reviews`,
   `Wheelchair-accessible entrance` (each a `CompoundButton` carrying its name as text and
   description), the query label + `About these results`, and `Close`
   (`terra_navigation_header_close_button`).
5. `More filters` opens the full-screen `Filters`: `Price per person` (a €1–€100 range),
   `Rating` (`Any`, `3.5 stars`, `4.0 stars`, `4.5 stars`), `Number of reviews` (`Any`, `500+`,
   `1000+`), `Hours` (`Any`, `Open now`, `Custom`), `Cuisine` (a grid: `Any`, `Argentinian`,
   `Chinese`, `Hamburger`, `Italian`, `Japanese`, `Mediterranean`, `Mexican`, `Pizza`…) and the
   buttons `Clear` / `Apply`.
6. `Clear` (the X in the box) empties the search.

## Reading a place
Tapping a card opens the place page (`business_place_card`): in the tree are
- the **name** (text and description), the rating `3.5 stars (99)` (on screen `3,5 ★ (99)`), the
  category (`Supermarket`), `Open · Closes 22:00` and `Wheelchair accessible` when it has it;
- the action chips: `Directions to <name>, <address>`, `Call <name>, <address>`,
  `Share <name>`, `Save <name> to lists` (or `Saved`);
- the tabs `Overview`, `Reviews`, `Photos`, `Updates`, `About`, the photo tiles (`Photo`), the
  reviews block (`See all reviews`, `Rate and review`, `Add photos & videos`);
- scrolling down, the `About` card with one row per datum, each row a line whose description is
  the whole row: `Address: …`, `Phone Number: …`, `Website: …` (`Activate to expand` opens the
  full address);
- the sheet header: `Save`, `Share`, `Close` (`terra_navigation_header_close_button`); the bottom
  bar repeats `Directions`, `Call`, `Share`, `Save` and `Website`.

## Directions
- From a place page: `Directions to <name>, <address>` opens the directions screen with the
  destination filled in and `Choose start location` at the top.
- From the map: the floating `Directions` button opens it with `Start location, Your location`
  and the field `Choose destination` (tap it, `type_text`, then `press_key enter` or tap a
  suggestion — those are plain rows with the place name).
- Below the fields there is `Swap start and destination` and the modes, which are plain
  `LinearLayout`s **without a click action in the tree** — use `tap_xy`: `Driving mode: 8 minutes`
  ≈ 10 % of the width, `Transit mode:` ≈ 25 %, `Walking mode:` ≈ 50 %, `Bicycling mode:` ≈ 75 %
  (the description carries the minutes of each mode).
- **With location services off** Maps first asks `To continue, your device will need to use
  Location Accuracy` with the buttons `Turn on` and `No thanks`; after `No thanks` it shows
  `Choose start location` and you pick `Home`, `Work`, a labelled place, one of the `Recent`
  entries, or type the origin. Only say you are enabling location if the user asked for it.
- The route screen: `Drive` or `Public transport` at the top with `Options`, `Share` and `Close`;
  the mode tabs with their times; the routes (`8 min`, `(1.8 km)`, `Fastest route`,
  `Also consider`, `Faster`, `via <street> and <street>`); and the bottom bar `Preview`,
  `Add stops`, `Share` and `Save trip`. Turn-by-turn navigation (`Start`) needs the phone's
  location: do not promise it when location is disabled.
- `Options` (on the route card) opens `Trip options`: `Avoid tolls`, `Avoid highways`,
  `Avoid ferries`, `Prefer fuel-efficient routes`, `Your vehicles`, `Driving avatar`,
  `See toll pass prices` — each row reads `<name>, ON` or `<name>, OFF` in its description, so
  reading it back tells you the current state.
- The overflow (`Overflow menu`): `Options`, `Edit stops`, `Set depart or arrive time`,
  `Add route to Home screen`, `Share directions`, `Share your location`, `Refresh`,
  `About these results`.
- Transit routes show `Leave <hh:mm>`, `Train +3`, `Filter by`, `Refresh` and the legs
  (`Walk`, `Duration 6 min`, `Arrive 11:46 · via …`, `350 m · Stairs`), plus the ride services.

## Saving a place
`Save <name> to lists` opens the sheet `Place saved` / `Add to list`:
- `Set a pin style` with the emoji row (`☕️`, `🛍️`, `🍽️`, `🍔`, `🥰` and
  `Add an emoji from the emoji picker`) and the field `Add a note?`.
- The lists `Favorites`, `Want to go`, `Travel plans`, `Starred places`: each row shows
  `Private · <N> places` and a checkbox whose description is
  `Place is not saved in <list>. Tap to add the place to the list.` or
  `Place is saved in <list>. …`. `New list` creates another one.
- Bottom buttons `Unsave` and `Done`. The header reads `Place saved` once it is in a list and
  repeats `Place is saved. Tap to remove the place from all lists.`

## Sharing a place
`Share <name>` opens the **system share chooser** (`com.android.intentresolver`, another window):
`Sharing link`, the link text (`https://maps.app.goo.gl/…`), `Copy` and the app targets.
`press_key back` comes back to Maps. The link is long and means nothing spoken: never read it
aloud.

## The You tab
- `Home` and `Work` with their addresses and `Options for Home`, plus `Notifications`.
- `Your recent places` (`From your Maps history and saves`) with the chips `Search by name or
  note`, `Saved`, `Area`, `Category`, `Maps history`, then the recent places (name, category,
  list, `<place> is saved to lists.`, `Overflow menu for <place>`) and `See all`.
- `Your saves`: `All saved places` (`Options for all saved places`), the lists (`Favorites`,
  `Want to go`, `Saved trips`, `Labeled`) each with `Private · <N> places`, `Edit list` and
  `Options for <list>`, then `More`.
- The `Timeline` / `Maps` switch (`See Timeline`, `See Maps`) and the card
  `Remember where you've been` with `Turn on Timeline`.
- On this tab the avatar is covered by `Notifications`: the account menu opens from the avatar
  on `Explore`.

## Account menu, settings and offline maps
- The avatar on `Explore` opens: `Close`, the account block (`Edit my info`, name, address,
  `Manage your Google Account`), then `Get a Google AI plan`, `Turn on Incognito mode`,
  `Your profile`, `Your Timeline`, `Location sharing`, `Offline maps`, `Add your business`,
  `Your data in Maps`, `Personalization` and `Settings`.
- `Settings`: `App & display`, `Navigation`, `Your vehicles`, `Location & privacy`,
  `Offline maps`, `Notifications`, `About & terms`, with `Close` on top.
- `Offline maps`: `Downloaded maps` (`From your home and work addresses`), the downloaded
  areas (`Home`, `245 MB • Expires <date> unless updated`, `Options for offline map Home`),
  `Settings` and the bottom button `Select your own map`.

## The Contribute tab
The profile (`Local Guide Level 2`, `View profile`), `Add place`, `Update place`, `Add review`,
`Add photo`, `Update road`, the badge card and `Get better suggestions` with `Turn on`.

## Habits that save time here
- **No long press**: only taps and typing are available, so a dropped pin on the map is not
  possible; do not offer it.
- For "what is near here?" search the category, take a screenshot and read the cards with
  `analyze_image`; opening a card is what makes its data readable.
- In the results list the exposed chips (`Directions`, `Call`, `Save`) belong to the card on
  screen, not to a named place: tap the card first when the user means another one.
- `Call <place>` leaves the app (dialer) and `Website` opens the browser; `Share` opens the
  system chooser. Use them only when the user asked for that action, and come back to the
  MongoIA chat (`app_foreground`) to explain what was done outside the app.
- `tap_text` matches text and content description, ignoring case and accents, and a partial
  string works (`Directions`, `Close`, `Options`, `More filters`, `Favorites`, `Done`).
- One `inspect_screen` before acting and one after is the routine; a screenshot costs a vision
  call, so take one when the map or the cards have to be read, not for the panels above.

## Quick recipes
- *"on és la farmàcia més propera?"* → tap the search box twice → `type_text "farmàcia"` →
  `press_key enter` → screenshot + `analyze_image` to read the cards → tap the wanted one →
  `inspect_screen` (name, rating, address) and answer from the `Address:` row.
- *"a quina hora tanca?"* → open the place → read `Open · Closes <hh:mm>`; if it only says
  `Open`, scroll to the `About` card.
- *"guarda'l a Favorites"* → `Save <name> to lists` → tap `Favorites` → `Done`.
- *"treu-lo de les meves llistes"* → `Save <name> to lists` → `Unsave` (or uncheck the list) →
  `Done`.
- *"com puc anar a <lloc>?"* → `Directions` → `type_text` the destination in
  `Choose destination` → `press_key enter` → (location prompt → `No thanks` → pick `Home`, `Work`
  or type the origin) → read the routes (`8 min`, `(1.8 km)`, `via …`) →
  `tap_text "Preview"` to see the steps.
- *"quants llocs tinc desats?"* → `You` tab → `Your saves` (`Private · <N> places`).
- *"passa'm l'enllaç"* → `Share <name>` → `Copy` (the link ends up on the clipboard) →
  `press_key back`.
- *"posa el mapa en satèl·lit"* → `Layers` → `Satellite` → close the panel.
