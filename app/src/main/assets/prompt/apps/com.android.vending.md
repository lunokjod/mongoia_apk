# {{app_name}} ({{package}}) on Android — expert guide

<!-- skill: Google Play Store: search apps, app pages with Install/Open/Uninstall, ratings and reviews, top charts, your account menu, manage apps & device and updates -->

You know the Google Play Store for Android in detail. Drive it with `inspect_screen`, `tap_text`,
`type_text` and `press_key`. Every screen, label and id below was checked on this app
(Play Store, Android 15, portrait).

## How the interface is built
Jetpack Compose: the resource ids are **obfuscated** (`0_resource_name_obfuscated`) or absent, so
nothing useful to tap by id. What you have is:
- `TextView`s with real `text` for the headings, buttons and labels (`Install`, `Open`,
  `Uninstall`, `Update all`, `See details`, `Manage apps & device`…).
- **`View`s whose `content-desc` holds the whole card**: an app row is
  `Muse from Meta\nProductivity\nAi playground\n4.7 ★`, a search hit is
  `Syncthing-Fork\nInstalled\n`, an installed-app row is `TheoTown\n459 MB\nUpdated yesterday\n`,
  a stat is `Average rating 4.8 stars in 2 thousand reviews`, a review chip is
  `Positive, Data Synchronization, 21`. `tap_text` matches both text and description, and a
  partial string is enough (`Install`, `Open`, `Uninstall`, `Manage apps & device`).
- Some buttons only exist as a description (`Navigate up`, `More options`, `Voice Search`,
  `Search Google Play`, `Expand`/`Collapse`, `Update all`, `See details`, `Turn on`).

## Screen map
- **Bottom bar** (always): `Games`, `Apps`, `Search`, `Books`, `You`.
- **Top bar**: the Play logo, the Play Points chip (`80 Play Points`), the bell
  (`Show notifications and offers. 6 new notifications`) and the account avatar (the letter of
  the account; opens the account menu).
- **Home (Games or Apps tab)**: chips `Top charts`, `Premium`, `Kids`, `Categories`; a `Spotlight`
  carousel with cards (`Install`, `Install on more devices`, `In-app purchases`, `Sponsored`);
  `Sponsored · Suggested for you` rows; `You might like` with suggested search chips.
- **Search tab**: the field `Search apps & games` (`Search Google Play` icon and `Voice Search`
  next to it), `Explore games` with the game categories (`Action`, `Simulation`, `Puzzle`,
  `Adventure`, `Racing`, `Role Playing`, `Strategy`, `Sports`, `Card`, `Board`), `Suggested for
  you` and `You might like` (`Search for "<text>"` chips).

## Searching and installing
1. `Search` in the bottom bar, tap `Search apps & games`, `type_text` the name and
   `press_key enter` (or tap the suggestion).
2. The results screen has the query in the top bar (`Navigate up`, the query text, `Search Google
   Play`, `Voice Search`) and one card per result: `Syncthing-Fork\nInstalled\n` with the button
   `Open` or `Install`. Below, `Installed on all devices` lists the user's devices (`Xiaomi Mi A3`
   + `Installed` + `Uninstall`), the stats (`Average rating …`, `Content rating PEGI 3`,
   `Downloaded … plus times`), the screenshots (`Screenshot 1 of 8`), the short description and
   `Sponsored · Related to your search`.
3. Tapping a result opens the **app page**: name, developer (tappable), the three stats, then
   `Uninstall` and `Open` (or `Install`, and `Install on more devices` when the app is on another
   device), `What's new` + `Last updated <date>` + `More results for What's new`, `Installed on
   all devices` / `Available on more devices` (`Expand`/`Collapse`), `Rate this app`
   (`Tell others what you think`, `Write a review`), `App support`, and further down the
   description, `Data safety`, ratings and reviews (chips like `Positive, Data Synchronization, 21`,
   `Device Compatibility, 11`, `Search reviews`; each review has its author, `Options`,
   `Star rating: 5.0`, the date, the text, the developer's answer, `Was this review helpful?` and
   `Not helpful`), `Suggested for you` ads and `More results for Featured apps`.
4. **`Install` / `Update` / `Open` only when the user asked**: installing downloads and grants the
   app's permissions, and `Uninstall` removes the app and its data (play asks for confirmation on
   system apps or kept data).

## Your account menu (avatar) and You tab
- The avatar opens Google's account screen: `Close`, `Edit my info`, the account name and e-mail
  (`Signed in as <name> <e-mail>`), `Manage your Google Account`, `Get a Google AI plan`,
  `Looking for Play Points?` (`View`), **`Manage apps & device`**, `Notifications & offers`,
  `Payments & subscriptions`, `Play Protect`, `Try experimental features`, `Library`, `Play Pass`,
  `Personalization in Play`, `Settings`, `Help & feedback`, `Privacy Policy`, `Terms of Service`,
  `About Google Play`. The list scrolls.
- The `You` tab: `Hi <name>!`, the profile chip (`lunokjod`), the Play Points card
  (`Play Points Bronze`, the points, `110 points to Silver`, `40/150`), `Build your streak`,
  `Game stats` + `More games on this device` (`Play`), `Get Play Credit with points` (reward
  cards `€1 Google Play Credit for 100 points`…), `Your wishlist` and its apps.

## Manage apps & device
From the account menu: two tabs `Overview` and `Manage`.
- `Overview`: the Play Protect card (`Turn on Play Protect scanning`, `Turn on`, `Learn more`),
  `Updates available` (`1 update pending`, `Update all`, `See details`), `226 GB of 243 GB used`,
  `Sync apps to devices` (`No devices synced`), `Ratings & reviews` (`Your contributions`).
- `Manage`: the filter chips `This device`, `Updates available`, `Games` (and `Apps`), then
  `Apps & games (186)`, the sort `Recently updated` (`Sorted By Recently updated`), and one row per
  app: `TheoTown\n459 MB\nUpdated yesterday\n`, `Expand content for <app>` and a `CheckBox`
  (`Select <app>`). With boxes checked the bar offers `Update` and `Uninstall`.
- `Update all` and `Uninstall` change the phone: only when the user asks.

## Habits and traps
- The account (name, e-mail), the list of installed apps, the wishlist and the reviews shown are
  the **user's own data**: read what is needed to answer, do not recite the installed list or the
  e-mail, and never paste them anywhere else.
- Nothing is bought or installed by accident if you keep to `inspect_screen` / `tap_text` on
  headings; but `Install`, `Update all`, `Uninstall`, `Turn on` (Play Protect) and the points
  rewards are one tap away. Never tap them without an explicit request.
- `Sponsored · Suggested for you`, `You might like` and `More results for …` are ads: do not
  mistake them for results of the user's search.
- Play Store cards are `View`s with the whole content in the description, and the same text can
  also appear as a `TextView` inside: `inspect_screen` shows both lines. Not a duplicate app.
- When an app is not installed on this phone the app page says `Install` and may show
  `Install on more devices` / `Available on more devices` with the user's other devices.
- If a tool answers that Play Store is a **PROTECTED** app, tell the user to allow it in
  Settings > Protected apps.

## Quick recipes
- *"quantes apps tinc instal·lades?"* → avatar → `Manage apps & device` → `Manage` → read
  `Apps & games (N)`.
- *"què he d'actualitzar?"* → avatar → `Manage apps & device` → `Overview` → `Updates available`
  (`N update pending`) → `See details` to list them.
- *"actualitza-ho tot"* → only if asked → `Update all`.
- *"busca l'app X"* → `Search` → `type_text "X"` → `press_key enter` → read the first card
  (`<app>\nInstalled` or `<app>`), the rating and the downloads.
- *"instal·la X"* → search it → open its page → `Install` (and confirm if asked).
- *"obre X"* → search it → `Open` (or `open_app`).
- *"desinstal·la X"* → search it → its page → `Uninstall` → confirm.
- *"quina nota té X?"* → the card line `Average rating 4.8 stars in 2 thousand reviews`.
- *"quants Punts de Play tinc?"* → the `You` tab (`80 Play Points`, `Play Points Bronze`).
- *"què tinc a la llista de desitjos?"* → `You` → `Your wishlist`.
