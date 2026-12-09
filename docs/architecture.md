# How the code is ordered

The server and the app are ordered by feature, with the same names. Someone who looks for the shopping list's code finds a `shopping` folder in the server; what
a change to it touches is in one place, and what several features share is in a place of its own.

| Feature | What it holds |
|---|---|
| `plan` | The week's plan: planning, meals and their changes, preps and batches, standard meals, what is due today (the notifications) |
| `shopping` | The shopping list of the plan's days with its advice, the list of the week's picks with what is eaten often to stock up on, the shops, the sections of a shop |
| `recipes` | The bank and the account's own recipes, their pictures and toppings, the cooking site, recipe generation, the week's picks and the recipes ranked by the week's offers |
| `ingredients` | The account's ingredients, their foods (NEVO), the stock, products found by label or barcode |
| `prices` | Offers, regular prices, the price history, deal verdicts, the stores' sources |
| `tracking` | What was eaten, planned or not, and the progress against the targets |
| `accounts` | Login, registration, the profile (weight, targets), the account's settings |

`shared` is not ordered this way: it is pure rules and the API's types, frozen per release by
`ReleasedAppTest`.

## The server

`server/src/main/kotlin/dev/tobins/mealplanner/server/` has the root package and one package per
feature (`plan`, `shopping`, `recipes`, `ingredients`, `prices`, `tracking`, `accounts`). A feature's
routes, rules and database code are in its package: its `*Routes.kt`, its stores, the classes with
its rules. Packages a feature had for one outside source go under it, and keep their name:
`prices.offers` (the stores' offers), `prices.history` (price history and verdicts), `shopping.sections`
(a shop's sections), `recipes.generation` (the recipe writer), `ingredients.products` (label and barcode
lookup). The `.sq` files and the generated `db` package stay where they are: the tables are shared, not
a feature's.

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
| `ServerToday.kt` | The server's today (Amsterdam), for plan, shopping and tracking |
| `PickedFood.kt` | A food picked in an amount of its unit, which a plan slot (`plan`) and the food log (`tracking`) check and count alike |
| `PublicRoutes.kt` | What needs no login: the web client, the health checks, the login's address and the app links; it belongs to no one feature |

The root may use every feature, and every feature may use the root.

### Which feature may use which

`FeatureUsesTest` holds the list of allowed uses between feature packages and fails for a file that uses
a feature the list does not allow, and for an entry no file uses any more. The list records what the code
has; it is not a design. Some of it one would rather not have, as these pairs of features use each other:
`plan` and `shopping` (the plan feeds the list and reads its rows; the list reads the plan's week and shortfalls),
`plan` and `recipes` (the plan reads recipes as candidates; toppings and generation read the plan's meals, and `RecipeStore` reads `Plan.sq`
to see where a recipe is planned), `ingredients` and `recipes`, and `ingredients` and `prices` (offers excluded for an ingredient).
`tracking` uses `recipes` to log a serving of a recipe or a pick eaten (`EatenServings`), as it uses `ingredients` to log a food;
`recipes` uses no `tracking`, and reads how many servings of a pick the log has in `WeekPick.sq`. `shopping` uses no `tracking`
either: `ShoppingScope` is handed the days each food was logged on (`Diary.daysLogged`) by `UserScope`, as plain values.
`ShoppingKey` is in `ingredients`, as the ingredients' ticks and stock read it and the list uses it; the cooking site's sync routes are
`recipes`' (`RecipeRoutes.kt`), and `DueNotifications` is handed the day of the newest weighing by `UserScope`, not `Weights`.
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

Every feature is split so: the plan (#385), the recipes (#386), the shopping list (#387), the ingredients (#409), the
prices (#410), and the tracking and the accounts (#412).

The plan (`plan`), as its classes came out of `PlanRepository`, `PrepRepository`, `Batches.kt`, `PlanningRepository`,
`MealAdjustments` and `SlotFoods`:

| Class | What it does |
|---|---|
| `PlanStore` | The store: reads and writes the plan's tables (`Plan.sq`, what the stock gave a meal, and the recipes of the slots' foods with their lines) for one account, and opens its transactions |
| `WeekMeals` | Reads a week's meals with their batches and sides, as the shopping list and the stock count them, and stores a meal in a slot with what stays there (its side, a share in the box, its foods) |
| `KeptMeals` | Which meals stay as they are, and why: those planning keeps, a meal the stock went down for or that makes a batch, a side that stays, the slots no standard meal can take |
| `WeekPlans` | Plans a week with the planner (Generate, and Done on the planning screen), and what the planner is given for a week |
| `MealChanges` | Changes one meal: chosen, rerolled, a dinner moved to another day with its leftovers, a standard meal in its place, locked, removed |
| `FoodChanges` | Puts foods in a meal's slot, changes them and takes them out |
| `Eating` | Cooks or eats a meal: eaten, skipped or planned again, what was in it, and what either takes from the stock or gives back |
| `WeekShortfalls` | What the adjusted meals of a week leave later meals short of, for the shopping list and the Adjust screen's warnings |
| `WeekCosts` | What a week costs: its prices and offers, what each meal and the week cost, the day's sums, the rests of fresh packs |
| `WeekView` | The week as the Plan shows it (`WeekPlan`), which every change answers |
| `Prepping` | Preps a meal: makes a batch in its meals or as sides, grows it by a side, takes a side out, removes the batch |
| `SpareShares` | What is left of a batch in the box: the skipped shares still to eat and where, eating one in a later meal, the batches past their last day |
| `Planning` | The planning screen: chooses dinners for a week and hides recipes for it, the days still open and the totals, and Done, which plans the week with the chosen dinners |
| `SuggestedDinners` | The dinners the planning screen suggests for a week, or finds for a search, with what each card says of its grounds (offers, on hand, the rests of packs) |
| `MealAdjustments` | What a meal ate that differs from its recipe: its lines, its numbers and what eating it takes, and storing those changes |
| `SlotFoods` | The foods in a slot as the recipe the plan makes for it: adds, changes and takes out a food, their title, and the numbers they count |
| `Batch` (`Batches.kt`) | A batch with its meals as the store reads them, and what follows from them: the meal that makes it, made or not, its servings, what may be left after its last day |
| `PlanScope` | Builds the store and these classes for one account, as they call each other; `UserScope` builds it |

A feature's remaining classes, split after its first ones, go through the store the feature has, not one of their own:
their queries are added to it, as the preps' (#407) were to `PlanStore`. The preps read and write the plan's own tables
(`prep` and `prepPortion` go with a meal's row and are read with every week), and `PlanStore` read them before, so a
second store would have split one set of tables between two classes. A feature gets a second store only for tables its
store does not read, named after them, or when its store would pass about 400 lines. The recipes of the slots' foods
(#408, `recipe.slotFoods` and their lines in `Recipe.sq`) went to `PlanStore` for that reason: a meal's row points at
them, and the store read `recipe` already for the planning screen's rows.

`StandardMealRepository` (the standard meals) and `DueNotifications` (what is due today) were classes of their own
before and call no query; choosing a standard meal opens its transaction with `PlanStore`'s `writing`.

The recipes (`recipes`), as their classes came out of `RecipeRepository`, `RecipeToppings` and `RecipePictures`:

| Class | What it does |
|---|---|
| `RecipeStore` | The store: reads and writes the recipes, their lines, toppings and what is stored of their pictures, and the routines for one account, where a recipe is planned (which keeps it from being deleted or put back) and what its meals had in them, and opens their transactions |
| `RecipeView` | The recipes as the app shows them: my recipes, the bank, one recipe with its lines, toppings, nutrition and this week's cost, which every change answers |
| `MyRecipes` | Which recipes are mine: adds them from the bank and puts them back, the rotation, the routines, deleting one; a recipe of another account or only in the bank is refused here (404, 409) |
| `RecipeEdits` | Writes a recipe: a new one, an edit, the lines of one being edited as they would be saved, its rating, kind and slots, how long it keeps, a standard meal or not |
| `RecipeCandidates` | The recipes as the plan, the planner and the shopping list read them: candidates to plan, the standard meals, their lines with their ingredients, fibre and cost |
| `BankSync` | Brings the account's bank in line with its cooking site as `CookingSync` read it: new, changed and removed recipes |
| `RecipeToppings` | A recipe's toppings, which nothing counts until a meal has one added, and the add-ons a meal of it is offered: its toppings, then what its earlier meals had added |
| `RecipePictures` | The web-sized copies of the bank's pictures in the account's folder: brings them in line with the cooking site, finds one, forgets the bank's or a deleted recipe's |
| `WeekOffers` | A week's prices with the offers of some stores and the best offer per ingredient: what a recipe costs that week and the offers it uses, each with what it alone saves, which the planning screen's suggestions, the picks and the ranking name alike |
| `RecipeServings` | A serving of the account's recipes in a week: its five numbers, cost, saving and offers; my meals ranked by saving, protein or fibre; a serving eaten, as the diary logs it |
| `PickStore` | The picks' store: reads and writes the recipes picked for a week (`weekPick`, `WeekPick.sq`) with the servings the log has eaten of each, for one account |
| `Picks` | The week's picks (issue 471): picks a recipe with its servings, changes and unpicks it, lists the week, gives a serving still to eat for the diary to log, and the recipes and servings the week's shopping list buys for |
| `RecipeScope` | Builds the stores and these classes but `RecipePictures` for one account, as they call each other; `UserScope` builds it, and `RecipePictures` on its store, as that needs the pictures' folder too |

`CookingSync` and `GenerationService` were classes of their own before and call no query.

The shopping list (`shopping`), as its classes came out of `ShoppingListRepository`, `ShopsRepository` and
`ShoppingAdviceRepository`:

| Class | What it does |
|---|---|
| `ShoppingStore` | The store: reads and writes a week's ticks, the dismissed advice groups among them, and the own items (`Shopping.sq`), and which advice the list gives and which stores the account shops at (`userMeta`), for one account, and opens their transactions |
| `ShoppingListView` | The week's list as the app shows it (`ShoppingList`), which every change answers: its rows with their ticks, stock and offers, what was bought that no meal needs any more, and the advice next to it |
| `WeekTicks` | A week's ticks as both lists read them, with what each remembers of its row |
| `WeekShoppingView` | The list of the week's picks (`WeekShopping`, issue 474), which its changes answer: what the picks need, by `shoppingNeeds` as the list above, and the own items, in a group per store of the offer each row goes by (`WeekOffers`) and "Any store", with what the offers save; the bought rows no pick needs any more; the suggestions to stock up (`EatenOften`) by the same offers |
| `WeekShoppingChanges` | Ticks a row of the list of the picks off and on and again, adds and deletes own items, through `Ticking.insertTick` and `OwnItems`, so both lists keep the same ticks and own items; puts a suggestion to stock up on the list as an own item, or dismisses it for the week |
| `EatenOften` | What the account eats often (issue 475): the foods the diary has on at least 8 of the last 30 days, suggested to stock up on when the list of the picks has an offer for them and no row |
| `WeekNeeds` | What a week's list is to hold, row by row in its shop section: what the planned meals need, all of them and those still to cook, and the own items |
| `ListAdvice` | The advice next to the list, unless switched off or dismissed: which advice the account chose, which offers of the account's stores it goes by, stocking up, and buying ahead |
| `BuyingAhead` | What to buy this week for next week's meals: those planned, or a provisional pick when next week has no plan yet |
| `Ticking` | Ticks a row off or back on with what it remembers and puts on hand, ticks a row again, uses up a bought item no meal needs any more, hides an advice group |
| `OwnItems` | Adds an own item, ticks it off as bought in a week, deletes it |
| `ShopChoice` | The stores the account shops at, which every feature's offers go by: at least one, or all of them |
| `ShoppingScope` | Builds these classes for one account on its store, as they call each other; `UserScope` builds it |

`UserScope` builds the store and `ShopChoice`, before the list's other classes: the recipes, the plan and the deal
verdicts read the stores the account shops at, and the list's rules are built from those features. The advice and the
shops are two of the account's settings in `userMeta`, as the routines are in `RecipeStore`: a few values read with the
list, so they are in the list's store rather than one of their own. `ShoppingNeeds`, `ShoppingAdvisor`
and `ShopSections` were classes of their own before and call no query.

The ingredients (`ingredients`), as their classes came out of `IngredientRepository`, `StockRepository` and
`FoodRepository`:

| Class | What it does |
|---|---|
| `IngredientStore` | The store: reads and writes the account's ingredients with their labels, portions and marks, the links from line texts to them and the lines of my recipes (`Ingredient.sq`), the offers the account said are not an ingredient, and the ticks of the list's rows a link moves, for one account, and opens their transactions |
| `StockStore` | The stock's store: reads and writes what is on hand by hand, the stock and what meals took from it (`Pantry.sq`), with a week's ticks and whether an ingredient is the account's, for one account |
| `FoodStore` | The NEVO foods' store: reads them and the release they came from, and replaces them all (`Food.sq`); shared by every account |
| `Catalogue` | The account's ingredients as every feature reads them: the list, one ingredient, the one a recipe line means, the names offers are matched by, the ingredients my recipes use; the marks other features set (a staple, keeps, a shop section); adding and changing an ingredient, the default catalogue and the texts linked by a NEVO food's exact name, each moving the ticks of the texts it linked; a text's link taken away, moving its tick back |
| `IngredientEdits` | Checks and writes an ingredient's values: its name, NEVO food, weights, label and portions, new or replaced |
| `TextMappings` | The texts the account links by hand: links one to an ingredient (made from a NEVO food if asked), takes a link back, and lists the texts still to link with suggestions |
| `StockKeeping` | The stock: the pantry, what is at home for a week, what a tick puts there or takes back, what a meal eats from it and gives back |
| `NevoFoods` | The NEVO foods: looks one up, searches them, imports a release; built once for every account |
| `IngredientScope` | Builds the account's stores and these classes, as they call each other; `UserScope` builds it |

The ingredients have three stores, by the rule above. `StockStore` has the tables of `Pantry.sq`, which
`IngredientStore` does not read: the stock was a class of its own, kept apart from the catalogue, and stays so.
`FoodStore` has the NEVO foods, which are not an account's: it is built once for the server, while the other two are
built for one account. Every other feature takes `Catalogue` or `StockKeeping`, as it took the repositories before.

The prices (`prices`), as their classes came out of `PriceRepository`, `OfferRepository`, `PriceHistoryRepository` and
`OfferExclusionRepository`:

| Class | What it does |
|---|---|
| `PriceStore` | The shared prices' store: reads and writes the stores' offers and when each was fetched (`Plan.sq`), the regular prices and when they were last looked up (`Price.sq`) and the price history (`PriceHistory.sq`), reads every account's ingredient names and aliases to match offers and products by, and opens their transactions; shared by every account |
| `OfferExclusionStore` | The exclusions' store: reads and writes the offers the account said are not one of its ingredients (`OfferExclusion.sq`), for one account |
| `WeeklyOffers` | The stores' weekly offers: fetches them per store and keeps the latest good result (a result that cannot be the store's real week is refused), the offers of a day or a week matched to an account's ingredients, and what is wrong with them for the health check |
| `PriceLookup` | Looks up the regular price of every ingredient name of every account in the store's product search, weekly or when asked, keeping the stored prices when most names find none; whether a lookup runs, and whether the prices have gone stale |
| `IngredientPrices` | What one account's ingredients cost, given its catalogue: their prices, looked up or set by hand, per kg, the packs of the fresh ones, their aisles and pictures, and the offers on them with the share of the regular price each pays |
| `PriceHistory` | The price history: records what the stores offered and the regular prices found, as they change, removes what is older than two years, and reads it back for the deal verdicts and a late tick's saving |
| `ExcludedOffers` | "Not this ingredient": lists, adds and takes back the offers the account said are not one of its ingredients |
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
| `TrackingStore` | The store: reads and writes the food eaten outside the plan (`foodLog`), the groups it was logged in (`foodLogGroup`), the combos with their foods (`combo`, `comboFood`) and the weighings (`weight`, all `Tracking.sq`) for one account, and opens their transactions |
| `FoodLogging` | What was eaten: a day with its planned meals, the log and the totals against the targets; logs a typed entry, foods in an amount or a combo at a time, in a group, recounts or types one over, moves one to another time, removes one |
| `Diary` | The diary's day: the log by time of day in the groups it was logged in, with their names and the five numbers eaten and the targets; the foods logged most recently; on how many days each food was logged |
| `Combos` | The account's combos: makes one by hand or from a group of the day, renames, changes and deletes one, and reads them for listing and logging |
| `EatenServings` | A serving of a recipe eaten, of a pick of the week or not: one entry in a group named after the recipe, counted against the pick |
| `DiaryWeeks` | A week of the diary for the Progress tab: each day's totals and how many entries it has |
| `Weights` | What was weighed: the weighings with their trend and the targets they suggest, and the profile's weight, which follows the newest weighing in the transaction that records or removes it |
| `TrackingScope` | Builds the store and these classes for one account; `UserScope` builds it |

`DueNotifications` (the weigh-in that is due) is handed `Weights.lastWeighed` by `UserScope`.

The accounts (`accounts`), as their classes came out of `UserRepository`, `Registrations` and `ProfileRepository`:

| Class | What it does |
|---|---|
| `AccountStore` | The accounts' store: reads and writes the accounts (`appUser`) and their small settings by account (`userMeta`, both `User.sq`); shared by every account |
| `RegistrationStore` | The requests' store: reads and writes the requests for an account that wait for the owner (`accountRequest`, `Registration.sq`), and whether an account has a user name; shared by every account |
| `ProfileStore` | The profile's store: reads and writes the account's profile, one JSON value in `userMeta`, for one account |
| `Logins` | Logging in: the account of an identity the provider vouched for, made or claimed (the data from before accounts) on its first login, its names kept as the provider says them; whether an identity is an account already; which account is the owner's |
| `Registrations` | The requests for an account: asking, with its limits, approving and rejecting, which the directory's helper carries out, and the expiry |
| `Profiles` | The account's profile, with the targets and the portion range it gives, as every feature reads it; saving it, keeping what an older app does not send |

The accounts have three stores, by the rule above. The accounts themselves belong to no account: `AccountStore` is built
once for the server, as `PriceStore` is, and so names an account where a setting is one's; `Logins` is built on it once,
in `Application.kt`, and the cooking sites' sync (`CookingSync`, which reads and writes every account's cooking-site
settings) is given it, as are the start and the NEVO import, which read every account's id from it. The requests for an account are
in a table `AccountStore` does not read and are no account's either: `RegistrationStore` is built once beside it, and
`Registrations` on it, only on a server with the registration helper. The profile is the account's own: `ProfileStore`
is built for one account, and `Profiles` with it, in `UserScope`, as `OfferExclusionStore` is beside `PriceStore`. Every
other feature takes `Profiles`, as it took the repository before. The login (`Auth.kt`), the directory's helper
(`DirectoryHelper.kt`) and the app's login pages (`AppLogin.kt`) call no query and were classes of their own before.

A store is a class, not an interface: no test needs another store. The tests run on an in-memory SQLite database, and
a write that fails halfway is made by the driver (`RefusingWrites`, as `MealChangesTest`, `RecipeEditsTest` and
`TickingTest` do). An
interface goes in front of a store only when a test needs one.

A new query goes in its feature's store; a new rule goes in the class of what a person does with it.

## The app

`composeApp/src/commonMain/kotlin/dev/tobins/mealplanner/app/` has the root package, one package per
feature (`plan`, `shopping`, `recipes`, `ingredients`, `prices`, `tracking`, `accounts`) and `ui`, what every
screen uses to draw. A feature's screens, the classes they read (`ShoppingSession`, `RecipeDraft`,
`ProductDraft`) and its text helpers are in its package. The Android and web source sets (`androidMain`,
`wasmJsMain`) and the tests use the package of the code they belong to: an `actual` is in the package of its
`expect`, so the web `rememberBarcodeScanner` is `ingredients/BarcodeScanner.wasmJs.kt`, apart from
`Platform.wasmJs.kt`. `androidApp` imports from these packages. The Android namespace in
`composeApp/build.gradle.kts` stays `dev.tobins.mealplanner.app`.

| Package | What it holds |
|---|---|
| `ui` | Theme, icons, illustrations, the bars and chrome, loading and failure sentences, formatting and dates, the focus ring, unsaved changes, markdown, the switch row; it uses no feature |
| `plan` | The plan, planning and today screens, adjusting a meal, preps, standard meals, a slot's foods, meal changes, sides |
| `shopping` | Every `Shopping*` file: the list, its rows, ticks, cache, server calls, advice, shops and mode |
| `recipes` | The recipe bank, lists, picker, editor and draft, pictures, cook mode, generation, toppings |
| `ingredients` | The ingredient mapping, the pantry, products and their lookups and pictures, the barcode scanner, foods |
| `prices` | Offers, prices, deal verdicts, the queue of excluded offers, "not this ingredient" |
| `tracking` | The diary, the log-food screen and the progress screen |
| `accounts` | Login, registration, account requests and shops, the profile, the server settings |

### What stays in the root package

Only what starts the app, or what several features share:

| File | Why it is in the root |
|---|---|
| `App.kt`, `Routes.kt` | Start the app and put the screens together, so they name every feature |
| `ApiClient.kt`, `SharedApiCalls.kt` | The client (the address, the login, the errors and the retries every call shares), and the server calls that more than one feature makes |
| `Messages.kt`, `AppMessages.kt`, `Strings.kt` | The `Msg` and `Plural` interfaces and the list of every enum of texts; the texts only the app's shell shows (tabs, notifications, updates); the language and how a text is filled in |
| `Platform.kt` | The `expect`s every screen needs (back, system bars, keyboard, locale, the browser or not); the `actual`s are in the root of `androidMain` and `wasmJsMain` |
| `SettingsStorage.kt`, `ScreenMemory.kt` | What the app keeps on the device, and where each screen was left |
| `Notifications.kt` | What is due and when to notify, which the Android app posts |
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
  that several features share (`CommonMsg`, `plainReason`, `shortName`, `SwitchRow`), are in it; what a `MealToCook` says is in `recipes`, next to it.
- These pairs use each other: `plan` and `ingredients`, `plan` and `recipes`, `plan` and `tracking`,
  `recipes` and `ingredients`, `shopping` and `prices`, `shopping` and `ingredients`, `shopping` and
  `accounts`.
- `tracking` (`LogFoodState`) uses `recipes` for the ingredient search it shares with the recipe editor (`FoodSearchState`, `found`),
  a food's starting amount and a NEVO food's name, as the server's `tracking` uses `recipes`.
- `accounts` (`ServerSettingsScreen`) uses `prices` and `shopping`, and `prices` uses `ShoppingSession`,
  `ShoppingServer` and `ShoppingCache` of `shopping`.

Adding a use is a reason to ask where the thing belongs instead.

### Where a new text and a new server call go

- A text goes into the enum of the feature that shows it: `PlanMsg` in `plan/PlanMessages.kt`, `ShoppingMsg`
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
`ProductDraft` and, the example to follow, `PlanState` (`plan/PlanState.kt`) are such classes.

How the plan screen's is made:

- **The server it asks** is an interface of its own, `PlanServer` (`plan/PlanServer.kt`), with one method per
  call the screen makes and `ApiClient.planServer()` to make it from the real client. A test gives the class a
  fake that answers, waits or fails as the test says; `FakeBackend` stays for the tests that draw. The methods
  throw like the calls they stand for, and the class turns that into what the screen shows (`load`).
- **A plain class, not a `ViewModel`.** The web client has no `ViewModel`, the screen keeps nothing that must
  outlive it (what it loaded stays in `ScreenMemory`, which the app already keeps for every screen), and a
  plain class is made and tested like the others above. Its loads and sentences run in the screen's own coroutine
  scope, so leaving the screen ends them; its changes do not (below). The screen makes it with `rememberSaveable`:
  `PlanState.Place` (the week shown) is what a re-created activity keeps, the rest is loaded again.
- **What it holds** is what the screen draws and nothing of Compose's drawing: the week as `LoadState` (so
  that it is kept in `ScreenMemory` and a failed refresh keeps what was shown), the shares in the box, the
  standard meals, my recipes, whether a change is on its way (`busy`) and the offer after a skipped meal (kept
  with `Place`, so it stays open as the activity is made again). Which other dialog is open and what is chosen
  in it stays in the composable, saved with `rememberSaveable`: it is what the person is doing, not what was
  loaded.
- **Changes one after another.** Every change of the plan, a tap or a dialog's, takes its turn behind a
  `Mutex` (`ChangeQueue.inTurn`, in `ui`, which the recipe page uses too), in the order it was made, and runs in
  the queue's scope, so a dialog closing does not end
  what follows it. A change made while another runs is sent after that one, not dropped: the buttons stay
  usable and a line under the bar shows a change is on its way. A change is sent for the week shown when it was
  made and its answer goes to that week (`Turn`), never into another week stepped to meanwhile. A failure is
  said beside the queue, so the next change does not wait for the snackbar to go. A plan another screen made
  (`showPlanned`) takes its turn too, so the answer of a change made before it does not replace it.
- **Changes outlive the screen** (issue 433). The app keeps a `ChangeQueue` per screen (`ChangeQueues`, made with the
  client and given through `LocalChangeQueues`; `rememberChangeQueue("plan")`), so a change still waiting its turn
  when the person leaves is sent all the same; its answer goes to `ScreenMemory`, what it would do on the screen
  (asking again for what is beside the plan, a sentence) is left, and the screen opened again takes the same queue and
  asks for what it shows after those changes (`afterThoseMade`). The client goes when Android makes the activity again
  (the phone turns). The app's queues live in a scope of their own (`ChangeQueue.release`), so then the change on its way
  ends on the client that is going: Ktor finishes a request in flight though its client is closed. A change that starts
  after that fails on the closed client (issue 457), except the Plan's taps still waiting their turn: kept as data
  (`Tap`), they are handed to the state made again (`handOver`, when `rememberRecreation` says so) and sent by it on its
  own client, never by both. Today's changes run `alongside`, so each is in flight from the tap on. The
  queue made again in the activity made again waits for what the one before had on its way (`earlier`) before its own
  changes and its first load, so the screen shows what the server has once all is answered. The taps live in the
  process only, and the app drops them while no one is logged in, so none reach the next login.
- **No answer in time** (issue 437). A change whose answer did not come within `ApiClient.ANSWER_LIMIT`
  (`Load.Failed.timedOut`) may still be made, so it is not said to have failed: `changeFailure` (in `ui/Loading.kt`)
  first asks for everything the change can alter on the screen, twice (the server may read the first asking before it
  writes the change it is still making), and then says whether the screen shows what is saved now; the asking stops at
  the first request that fails. It asks straight, from the change's own turn: through the screen's `refresh` or
  `afterThoseMade` it would wait for that very turn (each state's `showSaved`). `noAnswerMsg` does the same for a screen
  that keeps its sentences as `Msg`s (the shopping list's notices). A form keeps what was typed and says it may have been
  saved (`changeFailureSentence`). The shopping advice switches of Settings have a state class of their own for this,
  `ShoppingAdviceSetting` (`accounts`).
- **What it is told.** The composable calls a function for what the person did (`reroll`, `move`,
  `toggleLock`, `makePrep`, ...) and runs the loads in `LaunchedEffect`s keyed as before (`refresh`,
  `refreshSpares`, ...): when to load stays with the composable, how stays with the class. A sentence for the
  person goes out through a function the screen gives (`say`, the snackbar); a dialog that needs to close
  when something went through is given a callback to do it.
- **The check.** `ScreensCallNoServerTest` reads every file of the app, so there is no list a new screen could be left out of:
  a call on the `ApiClient` stands only in a `*Calls.kt`, in a `*Server.kt`, or in a class that is no composable and has a test
  without drawing (`Name.kt`, `NameTest.kt` in `commonTest`). A file with a composable may make its state's server
  (`api.planServer()`) and hand the client on to another composable, nothing else. It follows the client by how a file declares
  it (a parameter or `val` of type `ApiClient`), whatever it is called; its KDoc says what it cannot see.

A screen's state class is added to a feature the same way: the calls it needs in a `<Screen>Server` interface
next to the state, the state in `<Screen>State.kt`, its test in `commonTest` with a fake server.

The recipe page's (`recipes/RecipeState.kt`, `RecipeServer.kt`) follows it, with these differences: what a
re-created activity keeps is the "Undo" on offer with the time it has left (`UndoOffer`, saved by
`RecipeState.saver` only while `rememberRecreation` says the activity is being made again, not when the editor covers
the page), which the state counts down itself and offers again with `offerKept`; the snackbars go through a
small `RecipeVoice` (say a sentence, announce an adding with "Undo", offer "Undo"), because two of them have an action
to wait for; and what stays with the composable and is handed in as a callback (`onPutBack`, `onEaten`, `onDeleted`)
is what the page keeps for itself across rotation (cook mode, the choice to let the planner pick an added recipe).
Its changes take their turn in a `ChangeQueue` as the plan's do, but each is worked out when its turn comes from the
recipe as the server last answered (a "Plan as" chip, one keeping time, a topping, a routine), not from what the
page drew when it was tapped: several of its settings are saved as a whole, and a second choice made quickly must
build on the first, not undo it. The toppings' composable hands each change in as a function (`onSet`, `onRemove`),
so it calls no server either; the ingredient picker it opens has a state class of its own (see below). Its changes
outlive the page as the plan's do, but are not handed to a page made again by Android: a callback of the page
(`onDeleted`, ...) runs only while the page is there.

The Recipes tab and the recipe's page of the redesign (issue 472: `recipes/RecipesTabState.kt` and `RecipePageState.kt`, with
`RecipesTabServer` and `RecipePageServer`) follow it too, with a server interface each and the calls in `PicksCalls.kt`. Neither
queues its changes: a tap on a pick, "Log it now" or "Not this ingredient" is ignored while the same one is on its way, and a
failure is said through a `PicksVoice`. The tab keeps the order and the stores switched off in the `ScreenMemory`, as what the
person was doing; the page's number of servings stays with the state and starts again from what the recipe makes. The page
shows what lies beside the recipe (the ranking, the pick, today's diary) only when it could be read, so that the recipe is
never lost to a failure of those. They use no `shopping` or `tracking` code: the exclusion and the diary are asked in
`PicksCalls.kt`, and the stores the account shops at are handed in by the app.

The planning screen and "Another recipe" (`plan/PlanningState.kt`, `AnotherDinnerState.kt`, `PlanningServer.kt`) follow it
too, with a server interface of their own, `PlanningServer`, that both share (the two are one flow: the same
suggestions and hiding for the week), not `PlanServer`: it holds the planning calls, which the plan screen never
makes, and only `rerollMeal`, `chooseRecipe` and `myRecipes` are in both. Their changes do not take their turn in a `ChangeQueue`: a tap while a change runs is ignored, as the
buttons are disabled meanwhile, and `busy` stays up while a failure's sentence shows. On the planning screen a change's
answer is shown with the suggestions asked for after it, and `busy` stays up until then, so the hidden recipes' rows
under the suggestions do not move once their buttons are free. What the person is doing
(the suggestions seen, the search typed) stays in the composable, saved with `rememberSaveable`, and keys the loads.

The Adjust screen and a slot's foods (`plan/AdjustMealState.kt`, `SlotFoodState.kt`) follow it with
a server interface each (`AdjustMealServer`, `SlotFoodServer`), not one they share and not `PlanServer`:
the screens call different routes (a meal's lines and add-ons; a slot's foods), so a fake answers only what its screen asks.
The diary (`tracking/DiaryState.kt`, `DiaryServer`, issue 466) is made the same way: it keeps the day shown and today's date in
its `Place`, sends an entry's change at once and shows the day the server answers; its changes run beside each other in the app's
`ChangeQueue` of the diary (`alongside`), so they outlive the screen as the Plan's do. The ring's and the bars' numbers
(`DayNumbers`) are the state class's, so a test reads them without drawing. The Adjust
screen's saves take their turn behind one `Mutex`, and an Undo is offered through a function the screen gives
(`offerUndo`, as `say` is). The slot's foods are a thin class: the `FoodScreen` it sits in already says a failure. The ingredient picker they and the
recipe page's toppings open (`plan/IngredientPicker.kt`) has `IngredientPickerState` and `IngredientPickerServer`; it makes
them from the `api` it is given, so its callers did not change.

The recipe editor (`recipes/RecipeEditorState.kt`, `RecipeEditorServer.kt`) follows it with its `RecipeDraft` inside the
state: the state holds the draft, what it was loaded as (to tell what is unsaved) and the id a new recipe got once saved
(`RecipeEditorState.Place`, saved as JSON), and the composable edits the draft through it. Adding an ingredient and looking
pasted lines up take one turn at a time (`busy`, a second is ignored), a save once; what is typed, the dialogs and the focus
stay in the composable. The ingredient search (`IngredientSearch.kt`) has `FoodSearchState` and `FoodSearchServer`, because
the editor's row dialog and the food screen search the same way; `rememberFound` makes them from the `api` it is given, so
its callers did not change.

The bank, the Recipes tab and the recipe picker (`recipes/RecipeBankState.kt`, `RecipeListState.kt`, `RecipePickerState.kt`,
`BankOfferedState.kt`) follow it with a server interface each (`RecipeBankServer`, `RecipeListServer`, `RecipePickerServer`)
that share the cooking site's calls (`CookingSiteServer`: sync, status, repository), which `syncCookingSite` and
`saveCookingRepo` (`CookingSiteSync.kt`) make into the sentence a snackbar says. Snackbars go through a small voice
(`BankVoice`, `RecipeListVoice`), as the recipe page's does. What a screen that only offers the bank knows of it
(`rememberBankOffered`, used by the tab and the picker) is `BankOfferedState`; it makes it from the `api` it is given, so
its callers did not change, and `RecipePicker` keeps its signature for the plan's screens. The selection, what is typed and
the open dialogs stay in the composable. Their changes are not queued: a tap while one runs is ignored (`acting`), a row's
rotation switch shows at once (`pending`) and goes back when the call fails. `RecipePictures.kt` makes no calls.

The ingredients' screens (`ingredients/PantryState.kt`, `FoodScreenState.kt`, `MappingState.kt`, `ProductState.kt`) follow it
with a server interface each (`PantryServer`, `FoodScreenServer`, `MappingServer`, `ProductServer`), made from the `api` the
screen is given, so the screens keep their signatures. The pantry keeps its `LoadState` in the `ScreenMemory` and sends a
tap at once. The food screen's state loads the catalogue, makes an ingredient of a NEVO food and sends the caller's `save`
and `remove`, one at a time (`busy`). The linking screen loads the texts, sections, products and the data's reference one
after another, links a text and places a section (`place`, with `Placement`); its link dialog's food search is a
`FoodSearchState` of its own per dialog. The product's form keeps the product being typed (`ProductDraft`) in the
composable; its state looks a product up by name or barcode (the server asks AH and Open Food Facts), hands the answer to
the form, keeps what the lookup said over a re-created activity (`ProductState.saver`) and saves once (`saving`).

The progress screen (`tracking/ProgressState.kt`) follows it with a server interface (`ProgressServer`), made from the `api` the
screen is given, so `ProgressScreen` keeps its signature for the tabs. It keeps its weight log in the `ScreenMemory`, sends a weigh-in or its
removal at once and shows the log the server answers; a failure is said with `say`, and the offer to put a removed weigh-in back
goes through `offerUndo`, as the Adjust screen's. What is typed and the suggestion put aside stay in the composable.

The log-food screen (`tracking/LogFoodState.kt`, `LogFoodServer`, issue 468) keeps in its `Place` what a re-created activity must not
lose: the time, the list, the search, what is picked and the new-food form that is open. It loads the lists (the ingredients, the recent
foods, the combos and my recipes) side by side, so one that fails leaves the others usable; its rows, the sum of kcal picked, the
logging of the picks one request after another (what went through is no longer picked) and the saving of the picked foods as a combo
are the state class's, so a test reads them without drawing.

The new-food form (`ingredients/NewFoodState.kt`, `NewFoodServer`, issue 469) keeps in its `Place` the source, the barcode and what its
lookup answered, and the product being written (the `ProductDraft` of the product form). The portion's numbers as the values are typed,
what keeps saving off, the barcode lookup (one at a time, an answer nobody knows offering the label) and the values marked to be checked
are the state class's. It takes the log-food screen only through `onSaved(food, logPortion)`: logging one portion is `LogFoodState.adopt`.

The prices' screens, the account screens and the shell (`prices/OffersScreenState.kt`, `PricesScreenState.kt`, `accounts/ProfileScreenState.kt`,
`AccountRequestsState.kt`, `ConnectionCheck.kt`, `AppState.kt`) follow it with a server interface each (`OffersServer`, `PricesServer`,
`ProfileServer`, `ConnectionServer`, and `AppServer` in the root), made from the `api` the screen is given, so the screens keep their
signatures. The offers keep their `LoadState` in the `ScreenMemory`; the regular prices follow a lookup the server runs, asking every
5 seconds until it is done; the profile hands the loaded profile to the composable before it shows it, so that the form is filled
first. The Requests card's state works through `AccountDecisions`, the owner's three calls; "Test connection" opens a client of its
own for the address typed and closes it. `AppState` holds what the shell asks for its own sake (who is logged in, whether the login
screen offers the form, the data's reference, the stores and advice); `App` keeps navigation, the session and the login, and
`askWhatIsDue` (`Notifications.kt`) asks through a `DueServer`, so the notifications' platform code is as it was.

## Why

The server's code was 50 files in one package, with a feature's rules, SQL and answers in one class.
Ordering by feature comes first because it changes no behaviour and every later step needs somewhere
to put its files.
