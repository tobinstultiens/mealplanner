# How the code is ordered

The server and the app are ordered by feature, with the same names. Someone who looks for the shopping list's code finds a `shopping` folder in the server; what
a change to it touches is in one place, and what several features share is in a place of its own.

| Feature | What it holds |
|---|---|
| `shopping` | The list of the week's picks with what is eaten often to stock up on, the shops, the sections of a shop |
| `recipes` | The bank and the account's own recipes, their pictures, the cooking site, the week's picks and the recipes ranked by the week's offers |
| `ingredients` | The account's ingredients, their foods (NEVO), products found by label or barcode, a food's products at the stores compared by their values |
| `prices` | Offers, regular prices, the price history, deal verdicts, the stores' sources |
| `tracking` | What was eaten, the weighings and the weigh-in that is due (the notifications), and the progress against the targets |
| `accounts` | Login, the profile (weight, targets), the account's settings |

`shared` is not ordered this way: it is pure rules and the API's types, frozen per release by
`ReleasedAppTest`.

## The server

`server/src/main/kotlin/dev/tobins/mealplanner/server/` has the root package and one package per
feature (`shopping`, `recipes`, `ingredients`, `prices`, `tracking`, `accounts`). A feature's
routes, rules and database code are in its package: its `*Routes.kt`, its stores, the classes with
its rules. Packages a feature had for one outside source go under it, and keep their name:
`prices.offers` (the stores' offers), `prices.history` (price history and verdicts), `shopping.sections`
(a shop's sections), `recipes.links` (a linked page fetched and its recipe read, with what keeps that fetch off the
server's own network), `ingredients.products` (label and barcode lookup, and the stores' products of a word compared). The `.sq` files and the generated `db` package
stay where they are: the tables are shared, not a feature's.

### What stays in the root package

Only what starts the server, or what several features share:

| File | Why it is in the root |
|---|---|
| `Application.kt` | Starts the server and puts the routes together; the login (`call.user`, `call.accountId`) |
| `Database.kt` | Opens the database and the write lock every feature's changes take |
| `UserScope.kt` | Builds one account's stores and the classes with their rules, so it names every feature |
| `Errors.kt` | The errors every route maps to an answer |
| `BackgroundJobs.kt` | The scheduled loops that refresh the shared data and sync the cooking sites |
| `BuildInfo.kt` | What version and commit run |
| `ServerToday.kt` | The server's today (Amsterdam), for recipes, shopping and tracking |
| `PublicRoutes.kt` | What needs no login: the web client, the health checks, the login's address and the app links; it belongs to no one feature |

The root may use every feature, and every feature may use the root.

### Which feature may use which

`FeatureUsesTest` holds the list of allowed uses between feature packages and fails for a file that uses
a feature the list does not allow, and for an entry no file uses any more. The list records what the code
has; it is not a design. Some of it one would rather not have, as these pairs of features use each other:
`ingredients` and `recipes`, and `ingredients` and `prices` (offers excluded for an ingredient).
`tracking` uses `recipes` to log a serving of a recipe or a pick eaten (`EatenServings`), as it uses `ingredients` to log a food;
`recipes` uses no `tracking`, and reads how many servings of a pick the log has in `WeekPick.sq`. `shopping` uses no `tracking`
either: `ShoppingScope` is handed the days each food was logged on (`Diary.daysLogged`) by `UserScope`, as plain values.
`ShoppingKey` is in `ingredients`, as the ingredients' ticks read it and the list uses it; the cooking site's sync routes are
`recipes`' (`RecipeRoutes.kt`), and `DueNotifications` is handed the days of the weighings by `UserScope`, not `Weights`.
Removing such a use is later work; adding one is a reason to ask where the thing belongs instead.

### Where a new file goes

- Into the package of the feature it is about. A file that several features use goes to the feature
  with most of its users; in the root only when it starts the server or is part of what every feature
  stands on (the database, the errors, the account's scope).
- A route goes next to the rules it calls, in `<Name>Routes.kt`; a route stays thin: it reads the request,
  calls one thing and answers.
- A test is in the package of what it tests, with the same name plus `Test`. Tests that cover every
  feature stay in the root test package: accounts kept apart (`AccountsTest`), the migrations
  (`MigrationTest` and the `*RealDataTest`s that migrate a copy of a real database), the released app
  (`released/`, which is only ever added to, never edited), the write lock and `ApplicationTest`.
- Test helpers go with the feature that uses them most; `TestTokens`, `RefusingWrites` and
  `TestRecipes` are used by every feature and stay in the root.
- New data for an installed app goes in new routes and types, not in changed ones (README, "API
  compatibility").

### Rules and SQL go in different classes

A feature's rules (what to do) and its database code (what to read and write) are in different classes: the class
with the rules calls no query, and the class with the queries, the feature's store, holds no rule and takes and gives
values. The route calls the rules, and the rules the store. The store is built for one account and filters every
query by it, so no rule and no route passes an account's id. A change that must be stored together is one transaction
that takes the write lock: a rule opens it with its store's `writing` (`Database.kt`), which joins a transaction the
thread has open already, so a rule that calls another rule's change still makes one transaction of the two.

`QueryCallersTest` holds this as a rule on every file under `server/src/main`, by its name and its text, with no list
of files, so that a new file is checked as it is added:

- a file calls a query (`db.planQueries`, ...) only when it is a store, named `<Name>Store.kt`, or `Database.kt`;
- a file that is no store holds no database (it does not import the generated `Database`), unless it builds the
  stores and the classes with rules from it: `Database.kt`, `Application.kt` and the `*Scope.kt` classes;
- a store names no class with rules, which the test takes to be a class built on a store, or on another such class.

Every feature is split so: the recipes (#386), the shopping list (#387), the ingredients (#409), the prices (#410), and
the tracking and the accounts (#412). (The plan, split in #385, went with the features issue 479 removed.)

A feature's remaining classes, split after its first ones, go through the store the feature has, not one of their own:
their queries are added to it. A feature gets a second store only for tables its store does not read, named after them,
or when its store would pass about 400 lines.

The recipes (`recipes`), as their classes came out of `RecipeRepository` and `RecipePictures`:

| Class | What it does |
|---|---|
| `RecipeStore` | The store: reads and writes the recipes, their lines, their own photos and what is stored of their pictures for one account, and opens their transactions |
| `RecipeView` | The recipes as the app shows them: my recipes, the bank, one recipe with its lines, nutrition and this week's cost, which every change answers |
| `MyRecipes` | Which recipes are mine: adds them from the bank, in the rotation or not, and puts them back, deleting one; a recipe of another account or only in the bank is refused here (404, 409) |
| `RecipeEdits` | Writes a recipe: a new one, an edit, a copy of one of mine ("<name> (copy)"), the lines of one being edited as they would be saved, its rating, kind and slots |
| `RecipeDeletions` | Deletes one of my recipes so that it can be brought back (issue 535): keeps what the deletion takes (the row, lines, own photo, picks with the servings eaten) in `DeletedRecipes` for five minutes, puts a cooking-site recipe not changed in the app back in the bank, and brings a recipe back as it was, once, for the account that deleted it |
| `DeletedRecipes` | What the recipes deleted in the last five minutes took, by account, in the server's memory: made once by `Application` and handed to every account's scope, so that "Undo" works across requests; a restart forgets it |
| `RecipeCandidates` | The recipes as the list of the week's picks reads them: their lines with the ingredient each one means |
| `BankSync` | Brings the account's bank in line with its cooking site as `CookingSync` read it: new, changed and removed recipes |
| `RecipePictures` | The web-sized copies of the bank's pictures in the account's folder: brings them in line with the cooking site, finds one, forgets the bank's or a deleted recipe's |
| `RecipePhotos` | The photo an account gives one of its recipes (issue 538): takes only a picture it can read, keeps the reduced copy in the database within the account's room, replaces and removes it; `WebPicture` reduces it as it does the site's |
| `WeekOffers` | A week's prices with the offers of some stores, all of them and the best one per ingredient: what a recipe costs that week and the offers it uses, each with what it alone saves, which the picks and the ranking name alike; the list chooses among the same offers |
| `RecipeServings` | A serving of the account's recipes in a week: its five numbers, cost, saving and offers; my meals ranked by saving, protein or fibre; a serving eaten, as the diary logs it |
| `PickStore` | The picks' store: reads and writes the recipes picked for a week (`weekPick`, `WeekPick.sq`) with the servings the log has eaten of each, for one account, and writes back those of a recipe brought back |
| `Picks` | The week's picks (issue 471): picks a recipe with its servings, changes and unpicks it, lists the week, gives a serving still to eat for the diary to log, and the recipes and servings the week's shopping list buys for |
| `RecipeScope` | Builds the stores and these classes but `RecipePictures` for one account, as they call each other; `UserScope` builds it, and `RecipePictures` on its store, as that needs the pictures' folder too |

`CookingSync` was a class of its own before and calls no query.

The shopping list (`shopping`), as its classes came out of `ShoppingListRepository` and `ShopsRepository`:

| Class | What it does |
|---|---|
| `ShoppingStore` | The store: reads and writes a week's ticks, the dismissed suggestions to stock up and the foods to buy though probably at home among them, the own items, the products taken for the account's foods with their copies (`Shopping.sq`; it reads the shared stored products for those) and the foods always at home or always to buy, and which stores the account shops at with what an extra one must save to be a stop (`userMeta`), for one account, and opens their transactions |
| `WeekTicks` | A week's ticks as the list reads them, with what each remembers of its row |
| `WeekShoppingView` | The list of the week's picks (`WeekShopping`, issue 474), which its changes answer: what the picks need, by `shoppingNeeds`, and the own items, in a group per store of the offer each row goes by (`WeekOffers`, at the stores that `stops` in `Stops.kt` finds worth going to), or of the product taken for its food (`ChosenProducts`), and "Any store", with what the offers save and the products cost; the bought rows no pick needs any more; the suggestions to stock up (`EatenOften`) by the same offers; which rows are probably at home, by what the account set (`AlwaysChoices`), else by `ProbablyAtHome` in `shared`; the packs to pick up for a row, by `packsToPickUp`, and what it costs, by `priceOf` in `RowPrice.kt` |
| `WeekShoppingChanges` | Ticks a row off and on and again, adds and deletes own items, through `Ticking.insertTick` and `OwnItems`; puts a suggestion to stock up on the list as an own item, or dismisses it for the week; puts a food that is probably at home on the list as to buy, and back; takes a product for a food, or clears it, through `ChosenProducts`; sets a food to always at home or always to buy, or leaves it to the rule again, through `AlwaysChoices` |
| `ChosenProducts` | The products the account takes for its foods (issue 711): one per food, of those the comparison stored, kept every week; brings a choice's copy up to date as the list shows it; what a row costs at its product (`ChosenProduct.on`) |
| `AlwaysChoices` | The foods the account always has at home or always buys (issue 784), kept every week and apart from the ingredient; an ingredient marked as a staple is always at home while nothing is set for it |
| `EatenOften` | What the account eats often (issue 475): the foods the diary has on at least 8 of the last 30 days, suggested to stock up on when the list of the picks has an offer for them and no row |
| `Ticking` | What a tick remembers of its row: what the phone showed of it as it was ticked, within bounds (`LateTick.kt`), else what the row says; and what its offer saved, by the phone only for a tick of an earlier day |
| `OwnItems` | Adds an own item, ticks it off as bought in a week, deletes it |
| `ShopChoice` | The stores the account shops at, which every feature's offers go by: at least one, or all of them; and from what saving an extra one is a stop on the list (issue 786) |
| `ShoppingScope` | Builds these classes for one account on its store, as they call each other; `UserScope` builds it |

`UserScope` builds the store and `ShopChoice`, before the list's other classes: the recipes and the deal verdicts read
the stores the account shops at, and the list's rules are built from those features. The shops are one of the account's
settings in `userMeta`: a value read with the list, so it is in the list's store rather than one of its own.
`ShoppingNeeds` and `ShopSections` were classes of their own before and call no query.

The ingredients (`ingredients`), as their classes came out of `IngredientRepository` and `FoodRepository`:

| Class | What it does |
|---|---|
| `IngredientStore` | The store: reads and writes the account's ingredients with their labels, portions and marks, the links from line texts to them and the lines of my recipes (`Ingredient.sq`), the offers the account said are not an ingredient, and the ticks of the list's rows a link moves, for one account, and opens their transactions |
| `FoodStore` | The NEVO foods' store: reads them and the release they came from, and replaces them all (`Food.sq`); shared by every account |
| `Catalogue` | The account's ingredients as every feature reads them: the list, one ingredient, the one a recipe line means, the names offers are matched by, the ingredients my recipes use; the shop section other features set; adding and changing an ingredient, the default catalogue and the texts linked by a NEVO food's exact name, each moving the ticks of the texts it linked; a text's link taken away, moving its tick back |
| `IngredientEdits` | Checks and writes an ingredient's values: its name, NEVO food, weights, label and portions, new or replaced |
| `TextMappings` | The texts the account links by hand: links one to an ingredient (made from a NEVO food if asked), takes a link back, and lists the texts still to link with suggestions |
| `NevoFoods` | The NEVO foods: looks one up, searches them, imports a release; built once for every account |
| `ProductSearchStore` | The store of the stores' products compared by their values (`ProductSearch.sq`, issue 678): a store's list of a word and its products with their values; shared by every account |
| `ProductComparisons` | The stores' products of a word with their values: answered as stored while younger than the set time, else fetched one word at a time, each call in the store's one turn (`StoreTurn`, issue 687), once for accounts asking together, within each account's limit of new words; built once for every account in `Application.kt` |
| `ProductScans` | What a scanned barcode is (issue 708): the stores' products that have it, from what is stored, else from AH's and Jumbo's barcode calls side by side (`BarcodeSource`, each a person's call in the store's turn), else Open Food Facts; stores what they answered in the comparison's table, remembers a barcode a store does not have for a day, counts a scan against the account's limit, and makes the word for products like it (`likeWord`); built once for every account in `Application.kt` |
| `ProductVerdictStore` | The verdicts' store: reads and writes the account's "Good", "Fine" and "Not again" on the compared products (`ProductVerdict.sq`, issue 681), for one account |
| `ProductVerdicts` | The account's verdicts on the compared products: gives, changes and takes one back, and adds them to a comparison's shared answer for the account that asks, never to what is stored |
| `ProductFoods` | Which of the account's foods each compared or scanned product already is (issue 715): by the label's source (`LabelSource.ofProduct`, which the app writes too: `ah:<id>`, and `jumbo:<sku>` since issue 720) or the barcode, never the name alone, the first made of several; reads the account's foods through `IngredientStore` once per answer and adds them to the shared answer for the account that asks, never to what is stored |
| `IngredientScope` | Builds the account's stores and these classes, as they call each other; `UserScope` builds it |

The ingredients have four stores, by the rule above. `FoodStore` has the NEVO foods and `ProductSearchStore` the
stores' products compared, which are not an account's: they are built once for the server, while `IngredientStore` and
`ProductVerdictStore` are built for one account. The verdicts are a table `IngredientStore` does not read, so they have
a store of their own. Every other feature takes `Catalogue`, as it
took the repository before.

The prices (`prices`), as their classes came out of `PriceRepository`, `OfferRepository`, `PriceHistoryRepository` and
`OfferExclusionRepository`:

| Class | What it does |
|---|---|
| `PriceStore` | The shared prices' store: reads and writes the stores' offers and when each was fetched (`Offer.sq`), the regular prices and when they were last looked up (`Price.sq`) and the price history (`PriceHistory.sq`), reads every account's ingredient names and aliases to match offers and products by, and opens their transactions; shared by every account |
| `OfferExclusionStore` | The exclusions' store: reads and writes the offers the account said are not one of its ingredients (`OfferExclusion.sq`), for one account |
| `WeeklyOffers` | The stores' weekly offers: fetches them per store and keeps the latest good result (a result that cannot be the store's real week is refused), the offers of a day or a week, matched to an account's ingredients or as stored, and what is wrong with them for the health check |
| `PriceLookup` | Looks up the regular price of every ingredient name of every account in the store's product search, weekly or when asked, its searches in the store's turn behind people's calls (`StoreTurn.Background`), keeping the stored prices when most names find none; whether a lookup runs, and whether the prices have gone stale |
| `IngredientPrices` | What one account's ingredients cost, given its catalogue: their prices, looked up or set by hand, per kg, the packs of the fresh ones, their aisles and pictures, and the offers on them with the share of the regular price each pays |
| `PriceHistory` | The price history: records what the stores offered and the regular prices found, as they change, removes what is older than two years, and reads it back for the deal verdicts and a late tick's saving |
| `ExcludedOffers` | "Not this ingredient": lists, adds and takes back the offers the account said are not one of its ingredients |
| `OffersBySaving` | The offers of a week at the stores the account shops at, the biggest saving first and cut short, for the request to a chat assistant; built in `UserScope` with the account's choice of stores |
| `PriceScope` | Builds the shared store and the shared classes once for the server, as they call each other; `Application.kt` builds it |

The prices have two stores, by the rule above. The offers, the regular prices and their history belong to no account
and are read and written together: a looked-up price goes into the history in the transaction that stores it, an
offers' refresh records what it stored, and an account's prices read the offers with the regular prices. So they are
one store, `PriceStore`, built once for the server as `FoodStore` is, and the classes with their rules are built once
in `PriceScope`; `IngredientPrices` is given an account's `Catalogue` with every call. What an account excluded is its
own: `OfferExclusionStore` is built for one account, and `ExcludedOffers` with it, in `UserScope`. (`IngredientStore`
reads the same table, to leave the excluded offers out of the account's matches.) Every other feature takes
`WeeklyOffers`, `IngredientPrices` or `PriceHistory`, as it took the repositories before. `DealVerdictRepository` calls
no query: it reads the history through `PriceHistory`, in one transaction of `PriceStore`'s `reading`, so that every
verdict of a request is judged on one snapshot.

The tracking (`tracking`), as its classes came out of `TrackingRepository`:

| Class | What it does |
|---|---|
| `TrackingStore` | The store: reads and writes the food eaten (`foodLog`), the groups it was logged in (`foodLogGroup`), the combos with their foods (`combo`, `comboFood`) and the weighings (`weight`, all `Tracking.sq`) for one account, and opens their transactions |
| `FoodLogging` | What was eaten: logs a typed entry, foods in an amount or a combo at a time, in a group, recounts or types one over, moves one to another time, removes one |
| `Diary` | The diary's day: the log by time of day in the groups it was logged in, with their names and the five numbers eaten and the targets; the foods logged most recently; on how many days each food was logged |
| `Combos` | The account's combos: makes one by hand or from a group of the day, renames, changes and deletes one, and reads them for listing and logging |
| `EatenServings` | A serving of a recipe eaten, of a pick of the week or not: one entry in a group named after the recipe, counted against the pick |
| `DiaryChanges` | The diary's changes that can be undone: copies a meal or an entry to a day and time, moves an entry into a meal or a group of its own (or without a time, in none), removes entries keeping them for Undo, and puts back what a removal's key kept, with its own ids |
| `RemovedEntries` | The entries removed in the last five minutes, of every account, kept in the server's memory under a random key for Undo; built once for the server, each account reaching only its own |
| `DiaryWeeks` | A week of the diary for the Progress tab: each day's totals and how many entries it has |
| `Scanning` | The account's own food of a scanned barcode, with how often and in what amount it was logged, for the diary's scanner: the account's foods first, AH only for a food saved from AH before its barcode was kept |
| `Weights` | What was weighed: the weighings with their trend, the target they and the diary of the same weeks suggest (`TargetAdvice` in `shared`), and the profile's weight, which follows the newest weighing in the transaction that records or removes it |
| `TrackingScope` | Builds the store and these classes for one account; `UserScope` builds it |

`DueNotifications` (the weigh-in that is due, `GET /api/notifications`) is handed `Weights.lastWeighed` and `Weights.weighedOn`
by `UserScope`.

The accounts (`accounts`), as their classes came out of `UserRepository` and `ProfileRepository`:

| Class | What it does |
|---|---|
| `AccountStore` | The accounts' store: reads and writes the accounts (`appUser`) and their small settings by account (`userMeta`, both `User.sq`); shared by every account |
| `ProfileStore` | The profile's store: reads and writes, for one account, its profile (one JSON value in `userMeta`) and the day its own save last moved the calorie target in use |
| `Logins` | Logging in: the account of an identity the provider vouched for, made or claimed (the data from before accounts) on its first login, its names kept as the provider says them; whether an identity is an account already; which account is the owner's |
| `ServerLoginStore` | The store of the server's own logins (`serverLogin`, `ServerLogin.sq`, issue 578): finds one by its selector, writes, renews and deletes them; shared by every account |
| `ServerLogins` | The server's own login of a device (issue 578): made from a fresh access token of the provider, the account a token logs in while it was used in the last 90 days (renewing it), "Log out", and the expiry |
| `Profiles` | The account's profile, with the targets and the portion range it gives, as every feature reads it; saving it, keeping what an older app does not send |

The accounts have three stores, by the rule above. The accounts themselves belong to no account: `AccountStore` is built
once for the server, as `PriceStore` is, and so names an account where a setting is one's; `Logins` is built on it once,
in `Application.kt`, and the cooking sites' sync (`CookingSync`, which reads and writes every account's cooking-site
settings) is given it, as are the start and the NEVO import, which read every account's id from it. The profile is the account's own: `ProfileStore`
is built for one account, and `Profiles` with it, in `UserScope`, as `OfferExclusionStore` is beside `PriceStore`. The
server's own logins are found by their token before any account is known, so `ServerLoginStore` is built once for the
server too, and `ServerLogins` on it and `AccountStore`, in `Application.kt`, where the login is checked. Every
other feature takes `Profiles`, as it took the repository before. The login (`Auth.kt`) and the app's login pages
(`AppLogin.kt`) call no query and were classes of their own before.

A store is a class, not an interface: no test needs another store. The tests run on an in-memory SQLite database, and
a write that fails halfway is made by the driver (`RefusingWrites`, as `RecipeEditsTest` and `PricesTest` do). An
interface goes in front of a store only when a test needs one.

A new query goes in its feature's store; a new rule goes in the class of what a person does with it.

## The app

`composeApp/src/commonMain/kotlin/dev/tobins/mealplanner/app/` has the root package, one package per
feature (`shopping`, `recipes`, `ingredients`, `prices`, `tracking`, `accounts`) and `ui`, what every
screen uses to draw. A feature's screens, the classes they read (`ShoppingSession`, `RecipeDraft`,
`ProductDraft`) and its text helpers are in its package. The Android and web source sets (`androidMain`,
`wasmJsMain`) and the tests use the package of the code they belong to: an `actual` is in the package of its
`expect`, so the web `rememberBarcodeScanner` is `ingredients/BarcodeScanner.wasmJs.kt`, apart from
`Platform.wasmJs.kt`. `androidApp` imports from these packages. The Android namespace in
`composeApp/build.gradle.kts` stays `dev.tobins.mealplanner.app`.

| Package | What it holds |
|---|---|
| `ui` | Theme, icons, illustrations, the bars and chrome, loading and failure sentences, formatting and dates, the focus ring, unsaved changes, markdown, the switch row, the layer over the whole app (`Overlay`), the sheet of a few choices (`ChoiceSheet`); it uses no feature |
| `shopping` | The Shopping tab: the week's list of the picks, its rows, ticks, cache, server calls and the shops in use |
| `recipes` | The Recipes tab and a recipe's page with its menu and "Undo", the bank, my recipes, the recipe editor and draft, the ingredient search, pictures, cook mode |
| `ingredients` | The product form and its lookups, the new-food form, the barcode scanner and the camera part of the scanner that the diary and the recipe editor draw (`ScanCamera.kt`), the comparison of the stores' products of a word (`Compare*.kt`) and the food a found product becomes (`ProductFood.kt`) |
| `prices` | The queue of excluded offers and "not this ingredient" |
| `tracking` | The diary, the log-food screen and the progress screen |
| `accounts` | Login, the account's shops, the profile, the server settings |

### What stays in the root package

Only what starts the app, or what several features share:

| File | Why it is in the root |
|---|---|
| `App.kt`, `Routes.kt` | Start the app and put the screens together, so they name every feature |
| `ApiClient.kt`, `SharedApiCalls.kt` | The client (the address, the login, the errors and the retries every call shares), and the server calls that more than one feature makes |
| `FoodNames.kt` | The names a food of the account is found by, and the search in them that the recipe editor and the shopping list share |
| `Messages.kt`, `AppMessages.kt`, `Strings.kt` | The `Msg` and `Plural` interfaces and the list of every enum of texts; the texts only the app's shell shows (tabs, notifications, updates); the language and how a text is filled in |
| `Platform.kt` | The `expect`s every screen needs (back, system bars, keyboard, locale, the browser or not); the `actual`s are in the root of `androidMain` and `wasmJsMain` |
| `SettingsStorage.kt`, `ScreenMemory.kt` | What the app keeps on the device, and where each screen was left |
| `Notifications.kt`, `NotificationsServer.kt` | When to tell of a newer app and of a weigh-in due, which the Android app posts, and the one call the check makes to the server |
| `HealthWeights.kt` | The Settings switch for weighings from Health Connect and what the Android platform says of it (also for reading in the background); the import itself is `tracking`'s |
| `AppUpdates.kt`, `StayCurrent.kt` | Checking for a newer app; they belong to the app, not to a feature |

The root may use every feature, and every feature may use the root. Test helpers that tests of several
features share (`FakeBackend`, `FakeImageLoader`, `UnreachableServer`), the screenshot test, and tests of
root files stay in the root test package, like the web client's files in `wasmJsMain`. `FakeBackend` keeps
its state, its server and its routing table there; each feature's sample data and routes are extension
functions of it in `<feature>/Fake<Name>.kt` of the test source set.

### Which feature may use which

`FeatureUsesTest` (`composeApp/src/androidHostTest`) holds the allowed uses between feature packages
(`ui` counts as one) and reads the imports of the main source sets. It fails for a file that uses a feature
the list does not allow, for an entry no file uses any more, and for a file whose package is not its folder.
The list records what the code has; it is not a design. What looks wrong in it is recorded here, as later
work, not as a rule:

- `ui` uses no feature: the building blocks every screen draws with, and the texts, helpers and small components
  that several features share (`CommonMsg`, `plainReason`, `shortName`, `SwitchRow`), are in it.
- These pairs use each other: `recipes` and `ingredients` (the editor opens the product form, which reads amounts and
  the ingredient search's `Found` of `recipes`), `shopping` and `prices`.
- `tracking` (`LogFoodState`) uses `recipes` for the ingredient search it shares with the recipe editor (`FoodSearchState`, `found`),
  a food's starting amount and a NEVO food's name, as the server's `tracking` uses `recipes`.
- `accounts` (`ServerSettingsScreen`, `ShoppingCard`) uses `prices` and `shopping`, and `prices` uses `ShoppingSession`,
  `ShoppingServer` and `ShoppingCache` of `shopping`.

Adding a use is a reason to ask where the thing belongs instead.

### Where a new text and a new server call go

- A text goes into the enum of the feature that shows it: `RecipesMsg` in `recipes/RecipesMessages.kt`, `ShoppingMsg`
  in `shopping/ShoppingMessages.kt`, and so on, with a count-dependent one in the feature's `*Plural`. Give
  it English and Dutch side by side and the same `{0}` placeholders in both; `StringsTest` checks every enum
  that `messageTables` and `pluralTables` (`Messages.kt`) list, and `MessageTablesTest` fails for an enum
  that is not in them. A text that two features show goes to `CommonMsg` in `ui/CommonMessages.kt`; one
  that only the app's shell shows (tabs, notifications, updates) to `AppMsg`, as `TAB_TODAY` is. A feature never imports
  another feature's enum: that would be a use `FeatureUsesTest` does not allow.
- A server call is an extension function of `ApiClient` in `<feature>/<Name>Calls.kt`, using `http` (and
  `unlessUnknown` for a route an older server lacks); the client itself stays in `ApiClient.kt`. A call that
  two features make goes to `SharedApiCalls.kt` in the root. A new file of texts or calls of a feature that
  passes about 400 lines is split by screen.

### Where a new file goes

- Into the package of the feature it is about; a file several features use goes to the feature with most
  of its users, and what every screen draws with goes to `ui`. In the root only when it starts the app or
  is shared by features as the table above shows.
- A test is in the package of what it tests, with the same name plus `Test`; an `actual` or a platform file
  is in the package of the code it belongs to.

### A screen's state class

What a screen loads, what it sends to the server and what it shows while that runs or fails is in a class of
its own, not in the composable: the composable reads the class and tells it what the person did. The class
is tested without drawing, with a server that answers what the test says. `ShoppingSession`, `RecipeDraft`,
`ProductDraft` and, the example to follow, `RecipePageState` (`recipes/RecipePageState.kt`, the recipe's page) are such classes.

How the recipe's page's is made:

- **The server it asks** is an interface of its own, `RecipePageServer` (`recipes/RecipePageServer.kt`), with one method per
  call the page makes and `ApiClient.recipePageServer()` to make it from the real client. A test gives the class a
  fake that answers, waits or fails as the test says; `FakeBackend` stays for the tests that draw. The methods
  throw like the calls they stand for, and the class turns that into what the screen shows (`load`).
- **A plain class, not a `ViewModel`.** The web client has no `ViewModel`, the screen keeps nothing that must
  outlive it (what it loaded stays in `ScreenMemory`, which the app already keeps for every screen), and a
  plain class is made and tested like the others above. Its loads and sentences run in the screen's own coroutine
  scope, so leaving the screen ends them; its changes of the recipe do not (below). The screen makes it with `remember`.
- **What it holds** is what the screen draws and nothing of Compose's drawing: the recipe with what lies beside it (the
  week's serving, the pick, today's diary) as `LoadState` (so that it is kept in `ScreenMemory` and a failed refresh keeps
  what was shown), the rating tapped while it is on its way, the number of servings shown, and whether a choice of the menu
  is on its way (`acting`). Cook mode and whether the menu is open stay in the composable, saved with `rememberSaveable`:
  it is what the person is doing, not what was loaded. What lies beside the recipe is shown only when it could be read, so
  that the recipe is never lost to a failure of those.
- **Changes one after another.** Every change of the recipe (the rating, "Add to my recipes", "Duplicate", "Not a meal",
  "Delete" and their "Undo") takes its turn behind a `Mutex` (`ChangeQueue.inTurn`, in `ui`), in the order it was made, and
  runs in the queue's scope. A rating tapped while another runs is sent after that one, not dropped, so the stars stay
  usable; a choice of the menu while another is on its way does nothing. A failure is said beside the queue, so the next
  change does not wait for the snackbar to go. The pick and "Log it now" are the page's own and run in its scope: a tap is
  ignored while the same one is on its way.
- **Changes outlive the screen** (issue 433). The app keeps a `ChangeQueue` per screen (`ChangeQueues`, made with the
  client and given through `LocalChangeQueues`; `rememberChangeQueue("recipe:12")`), so a change still waiting its turn
  when the person leaves is sent all the same; its answer goes to `ScreenMemory`, what it would do on the screen (open the
  copy, leave for "My recipes") is left, and the screen opened again takes the same queue and asks for what it shows after
  those changes (`afterThoseMade`). The client goes when Android makes the activity again (the phone turns). The app's queues
  live in a scope of their own (`ChangeQueue.release`), so then the change on its way ends on the client that is going:
  Ktor finishes a request in flight though its client is closed. A change that starts after that fails on the closed
  client (issue 457). The queue made again in the activity made again waits for what the one before had on its way
  (`earlier`) before its own changes and its first load, so the screen shows what the server has once all is answered.
- **No answer in time** (issue 437). A change whose answer did not come within `ApiClient.ANSWER_LIMIT`
  (`Load.Failed.timedOut`) may still be made, so it is not said to have failed: `changeFailure` (in `ui/Loading.kt`)
  first asks for everything the change can alter on the screen, twice (the server may read the first asking before it
  writes the change it is still making), and then says whether the screen shows what is saved now; the asking stops at
  the first request that fails. It asks straight, from the change's own turn: through the screen's `refresh` or
  `afterThoseMade` it would wait for that very turn (the page's `loadPage`). `noAnswerMsg` does the same for a screen
  that keeps its sentences as `Msg`s (the shopping list's notices). A form keeps what was typed and says it may have been
  saved (`changeFailureSentence`).
- **"Undo" that outlives the page** (issue 535). "Duplicate" opens the copy's page and "Delete" opens "My recipes", so their
  bar with "Undo" belongs to where they lead. The app keeps one `RecipeUndo` (`recipes/RecipeUndo.kt`, made with
  `rememberRecipeUndo`, saved through a re-created activity with the time it has left) that the page offers to
  (`RecipeUndoOffer.Copied`, `Deleted`, and `Added` for "Add to my recipes") and the screen it belongs to shows for five
  seconds, as the diary's bar; the screen that takes the offer back (`take`, once) sends it: the copy's page deletes the
  copy, "My recipes" asks the server to bring the deleted recipe back (`RecipeListState.restore`).
- **What it is told.** The composable calls a function for what the person did (`rate`, `add`, `duplicate`, `setMeal`,
  `delete`, `undoCopy`) and runs the loads in `LaunchedEffect`s (`refresh`): when to load stays with the composable, how
  stays with the class. Sentences go through a small `PicksVoice`; where the page must go when a change went through
  (`onCopied`, `onDeleted`) is handed in as a callback and runs only while the page is there.
- **The check.** `ScreensCallNoServerTest` reads every file of the app, so there is no list a new screen could be left out of:
  a call on the `ApiClient` stands only in a `*Calls.kt`, in a `*Server.kt`, or in a class that is no composable and has a test
  without drawing (`Name.kt`, `NameTest.kt` in `commonTest`). A file with a composable may make its state's server
  (`api.recipePageServer()`) and hand the client on to another composable, nothing else. It follows the client by how a file
  declares it (a parameter or `val` of type `ApiClient`), whatever it is called; its KDoc says what it cannot see.

A screen's state class is added to a feature the same way: the calls it needs in a `<Screen>Server` interface
next to the state, the state in `<Screen>State.kt`, its test in `commonTest` with a fake server.

The Recipes tab (issue 472: `recipes/RecipesTabState.kt`, with `RecipesTabServer`) follows it too, with the calls in
`PicksCalls.kt`. It queues no changes: a tap on a pick is ignored while the same one is on its way, and a failure is said
through a `PicksVoice`. The tab keeps the order and the stores switched off in the `ScreenMemory`, as what the person was
doing; the page's number of servings stays with the state and starts again from what the recipe makes. Neither uses
`shopping` or `tracking` code: the exclusion and the diary are asked in `PicksCalls.kt`, and the stores the account shops at
are handed in by the app.

The diary (`tracking/DiaryState.kt`, `DiaryServer`, issue 466) is made the same way: it keeps the day shown and today's date in
its `Place`, sends an entry's change at once and shows the day the server answers; its changes run beside each other in the app's
`ChangeQueue` of the diary (`alongside`), so each is in flight from the tap on and they outlive the screen. The ring's and the
bars' numbers (`DayNumbers`) are the state class's, so a test reads them without drawing.

The recipe editor (`recipes/RecipeEditorState.kt`, `RecipeEditorServer.kt`) follows it with its `RecipeDraft` inside the
state: the state holds the draft, what it was loaded as (to tell what is unsaved) and the id a new recipe got once saved
(`RecipeEditorState.Place`, saved as JSON), and the composable edits the draft through it. Looking typed or pasted lines up
and linking a row's word to the food chosen for it take one turn at a time (`busy`, a second is ignored), a save once; what is
typed, the dialogs, the food sheet and the focus stay in the composable. The ingredient search (`IngredientSearch.kt`) has
`FoodSearchState` and `FoodSearchServer`, because the editor's food sheet and row dialog and the log-food screen search the
same way; `rememberFound` makes them from the `api` it is given, so
its callers did not change.

The bank and the list of my recipes (`recipes/RecipeBankState.kt`, `RecipeListState.kt`), the parts "Bank" and "My recipes" of
the Recipes tab, follow it with a server interface each (`RecipeBankServer`, `RecipeListServer`); the bank's shares the cooking
site's calls (`CookingSiteServer`: sync, status, repository), which `syncCookingSite` and `saveCookingRepo`
(`CookingSiteSync.kt`) make into the sentence a snackbar says. Snackbars go through a small voice (`BankVoice`,
`RecipeListVoice`), as the recipe's page does (`PicksVoice`). The filters, the search and the reasons a recipe is not ranked are plain
functions (`RecipeLists.kt`). The part shown, the selection, what is typed and the open dialogs stay in the composable
(`RecipesTab.kt`). Their changes are not queued: a tap while one runs is ignored (`acting`), a change of the selected recipes
answers my recipes.
`RecipePictures.kt` makes no calls. A recipe's photo is taken or chosen through `RecipePhotoPicker` (an `expect`, null in the
browser), which hands the page's state a JPEG; the state sends it (`setPhoto`, `removePhoto`).

The product's form (`ingredients/ProductScreen.kt`, `ProductState.kt`, `ProductServer`) keeps the product being typed
(`ProductDraft`) in the composable; its state looks a product up by name or barcode (the server asks AH and Open Food Facts),
hands the answer to the form, keeps what the lookup said over a re-created activity (`ProductState.saver`) and saves once
(`saving`).

The progress screen (`tracking/ProgressState.kt`) follows it with a server interface (`ProgressServer`), made from the `api` the
screen is given, so `ProgressScreen` keeps its signature for the tabs. It keeps its weight log in the `ScreenMemory`, sends a weigh-in or its
removal at once and shows the log the server answers; a failure is said with `say`, and the offer to put a removed weigh-in back
goes through `offerUndo`. What is typed and the suggestion put aside stay in the composable.

The log-food screen (`tracking/LogFoodState.kt`, `LogFoodServer`, issue 468) keeps in its `Place` what a re-created activity must not
lose: the time, the list, the search, what is picked and the new-food form that is open. It loads the lists (the ingredients, the recent
foods, the combos and my recipes) side by side, so one that fails leaves the others usable; its rows, the sum of kcal picked, the
logging of the picks one request after another (what went through is no longer picked) and the saving of the picked foods as a combo
are the state class's, so a test reads them without drawing.

The new-food form (`ingredients/NewFoodState.kt`, `NewFoodServer`, issue 469) keeps in its `Place` the source, the barcode and what its
lookup answered, and the product being written (the `ProductDraft` of the product form). The portion's numbers as the values are typed,
what keeps saving off, the barcode lookup (one at a time, an answer nobody knows offering the label) and the values marked to be checked
are the state class's. It takes the log-food screen only through `onSaved(food, log)`: "Save and log" opens the amount sheet in `LogFoodState.adopt` (issue 525). Started on a saved
food (`NewFoodState.start(food, locale)`, issue 501) it is the form that changes it: the same `ProductDraft` with `original` set, saved with
`updateIngredient`, from the log-food screen (`LogFoodState.edit`, `changed`) and from a diary entry (`DiaryState.editableFood`, `foodChanged`).

The comparison of the stores' products (`ingredients/CompareState.kt`, `CompareServer`, issue 680) keeps in its `Place` the word,
the stores, the order, per piece, the ticks, the open sheet and the products saved. It asks each store on its own and keeps
each answer apart (`StoreAnswer`), so one store's products show while the other is asked. The order, the ranks, the bests
and the side-by-side table are plain functions of the listed products (`CompareList.kt`). A verdict (issue 681) is set on
the product in its store's answer at once and put back when the server refuses it, so it is kept with the answers, not in
the `Place`: a re-created screen asks again and gets the verdicts with the products. The Shopping tab only says it was
asked (`onCompare`); the root `App` opens the screen, as `shopping` may not use `ingredients`.
Opened from the recipe editor's search (issue 682), the comparison is drawn by `RecipeEditorScreen` in place of the
editor, as the product form is, while `RecipeEditorState.comparing` holds the word; it learns where it was opened from only
by its `CompareUse`: the main button's label, in the texts of the feature that opened it, and the callback that hands the
chosen product (and the food it was saved as there, if it was) back. From a recipe that is "Use in the recipe", for a
product that can be counted, to `RecipeEditorState.useCompared`, which opens the amount sheet as a scanned store's product
does (`comparedFood`). From a row of the shopping list (issue 683) the Shopping tab says which row (`onCompareRow`, a
`RowComparison` of the food and the server's `compareWord`); the root `App` keeps it (`OpenScreens.comparingRow`, saved over
a re-created activity), opens the comparison at that word under a key of its own (`compare:i<id>`), and its
`CompareUse` "To the shopping list" calls `ShoppingSession.chooseProduct` and closes the comparison; the list shows the
server's answer. `ShoppingSession.clearProduct` is the row's "Clear the product". Opened by itself, the comparison's
`CompareUse` "To the shopping list" (issue 709) adds the product's name as an own item (`ShoppingSession.add`, as an item
typed on the list) and closes it.

The scan in the shop (`ingredients/ScanAlternativesState.kt`, `ScanServer`, issue 709) holds a `CompareState` for the products
like the scanned one rather than a copy of it: the word, each store asked on its own, the sort, the verdicts, saving and a
product's sheet (`ProductSheet`, shared with the comparison's screen) are the comparison's. It adds the camera (the diary's,
`ShopScanCamera` over `BarcodeCameraState`), the barcode's answer (`GET /api/products/scan`), whose word it asks the
comparison for, and leaves the scanned product out of the list. What beats it on the sort is `ranksAbove` of `CompareList.kt`,
the comparison's own order with its rounding and tie rule, so the two screens cannot rank differently; how much more or less
is `differences`. Its `Place` is the barcode, the camera's, whether the word is being changed, and the comparison's `Place`.
The Shopping tab says it was asked (`onScan`); the root `App` opens it (`OpenScreens.scanning`, `#/shopping/scan`) with the
same "To the shopping list" as the comparison opened by itself.

The account screens and the shell (`accounts/ProfileScreenState.kt`, `ConnectionCheck.kt`, `AppState.kt`) follow it with a server
interface each (`ProfileServer`, `ConnectionServer`, and `AppServer` in the root), made from the `api` the screen is given, so the
screens keep their signatures. The profile hands the loaded profile to the composable before it shows it, so that the form is
filled first. "Test connection" opens a client of its own for the address typed and closes it. `AppState` holds what the shell
asks for its own sake (who is logged in, the data's reference, the stores); `App` keeps navigation, the session and the login.

## Why

The server's code was 50 files in one package, with a feature's rules, SQL and answers in one class.
Ordering by feature comes first because it changes no behaviour and every later step needs somewhere
to put its files.
