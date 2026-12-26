# Meal planner

Ranks the recipes by what the weekly offers of AH, Jumbo and Lidl save on them, keeps a diary of what was eaten
against calorie, protein and fibre targets, and makes the shopping list of the week's picks; the recipes come from the
cooking site or are written in the app.

| Module | Contents |
|---|---|
| `shared` | Domain model, API types, units, Hugo recipe parser. Kotlin Multiplatform (JVM + Android). |
| `server` | Ktor API with a SQLite database (SQLDelight). |
| `composeApp` | Compose Multiplatform UI for Android and the web (WebAssembly). |
| `androidApp` | Thin Android application that hosts `composeApp`. |

The server is ordered by feature (`shopping`, `recipes`, `ingredients`, `prices`, `tracking`, `accounts`); [docs/architecture.md](docs/architecture.md) says how, where a new file goes, and where the app is headed.

## Requirements

- JDK 17 to run Gradle (`JAVA_HOME=/usr/lib/jvm/java-17-openjdk` on this machine).
- Android SDK with platform 37 (the build downloads it if licences are accepted).

## Commands

```bash
./gradlew build                      # compile everything, run all tests, assemble the debug APK
./gradlew :shared:jvmTest            # parser and domain tests only
./gradlew :server:test               # API tests (in-memory SQLite)
./gradlew :server:shadowJar          # fat jar at server/build/libs/server-all.jar
./gradlew :androidApp:testDebugUnitTest  # the real MainActivity starts (Robolectric, AppStartTest)
./gradlew :androidApp:installDebug   # install on a connected device or emulator
docker build -t mealplanner:dev .    # needs the fat jar built first
```

Run the server locally:

```bash
python3 scripts/dev-oidc-provider.py &   # a stand-in for Authelia on localhost:8090, username only
MEALPLANNER_OIDC_ISSUER=http://localhost:8090 COOKING_REPO_PATH=../cooking \
  NEVO_CSV_PATH=data/nevo/NEVO2025_v9.0.csv \
  java -jar server/build/libs/server-all.jar
```

For the app on an emulator, `adb reverse tcp:8080 tcp:8080` and `adb reverse tcp:8090 tcp:8090`
make both reachable as `localhost`, so the app and the server agree on the issuer; set the server
address to `http://localhost:8080` in the app's settings.

A product's lookup at AH works so, without more settings (it asks AH, so it needs the internet). A barcode AH cannot
answer goes on to Open Food Facts only with `MEALPLANNER_OPENFOODFACTS_CONTACT` set; without it the form says Open Food
Facts is not set up, and the barcode goes on to Jumbo all the same.

To play a member and a non-member of the server's group, start the stand-in with users and their groups
(`--user anna=mealplanner --user eve=family`, or `--users users.json` with `{"anna": ["mealplanner"]}`,
read again for every token so a change shows at the next renewal) and the server with
`MEALPLANNER_OIDC_GROUP=mealplanner`. Without users anyone can log in, in the group `mealplanner`
(`--default-groups`). `python3 scripts/test_dev_oidc_provider.py` is the stand-in's own test.

## Accounts and login

Users log in with an OpenID Connect provider (Authelia in the homelab); every account it knows may
use the app, or with `MEALPLANNER_OIDC_GROUP` only the members of that group (see below), and each gets
its own recipes, ingredient catalogue, profile, picks, shopping lists, diary and weights. Store
offers, regular prices, their history and the NEVO data are shared.

- Clients use the authorization code flow with PKCE as the public client `mealplanner`; the server
  tells them where to log in (`GET /api/auth/config`). The web client returns to `/`, the Android app
  to `/app/login`: an App Link (`/.well-known/assetlinks.json`, from `MEALPLANNER_ANDROID_CERTS`), and
  when Android does not open the app for it, that page sends the browser on to the app's own scheme.
  Both stay: a Custom Tab hands nothing back to the app by itself, and installed apps up to v0.1.4 use them.
- Logged out, the apps show a login screen of their own: the app's name, Log in, the server it logs in
  to (with "Change server", which opens the settings; while the screen asks for the address instead, a
  "Settings" link, so language and theme can be set first) and why the last session ended (logged out, the
  login ran out or was ended, or it could not be renewed for a while). Saving another server ends the
  session, as it has its own accounts; the screen then says "You are logged out." only when there was a
  session to end, and nothing on an install that never logged in. They open the login page by
  themselves once per logged-out state: on a fresh install (or the first start logged out after an
  update) with a known server. Once that page was opened, closed, or answered, after logging out or
  choosing another server, and after a session that ended by itself, only the Log in
  button opens it (kept in storage, so neither Back, a rotation, the app returning to the front, a
  re-created screen nor a restart opens it again). Android opens the page in a Custom Tab over the app
  (`androidx.browser`), or in the browser when no browser offers Custom Tabs; never in a WebView, and the
  app never sees the password. The tab closes when the answer reaches the app.
- The answer goes to `LoginExchange` (`Login.kt`), which lives as long as the process (Android) or the
  page (web), not the screen: the token exchange finishes when Android re-creates the screen during it,
  and the screen that is there then takes the result. One answer is exchanged at most once.
- Logging out or saving another server calls off a login under way, which may belong to the old server
  (issue 198): a running token exchange is cancelled and saves nothing, a login page still open answers in
  vain (its answer is let pass), and a login still asking the server how to log in opens no page. A renewal
  answered after the log-out, or after another login, is dropped as well. Log in waits while a login is being
  started or exchanged, in the settings as on the login screen; of two logins started at once all the same,
  only the last one started may log in, whichever server answers first.
- **The server's own login** (issue 578). The provider's refresh token lasts only as long as the provider says
  (Authelia: 90 minutes by default), so the app no longer depends on it: right after a login it trades the provider's
  access token for a login of the server for that one device (`POST /api/auth/login`, answered
  `{"token": "mpl.…", "days": 90}`) and sends that token from then on; the provider's tokens are not kept. A login
  lasts 90 days since it was last used (`MEALPLANNER_LOGIN_DAYS`), and every use renews it (written at most once an
  hour, so it may last up to an hour longer); a device not used for that long logs in again. "Log out" ends that
  device's login on the server (`DELETE /api/auth/login`, sent in the background; the device forgets it at once, and
  without an answer it is left to run out), and the account's other devices stay logged in. Once the server answers
  the login 401 it has ended (run out, ended by the owner, or a database put back from before it): the session ends at
  once on the login screen, saying the login ran out or was ended, without asking the provider. Only an access token
  issued in the last 10 minutes makes a login, and a login of the server makes no other, so that a token found
  somewhere gives no more than it did before. The server keeps only the token's selector, which finds its row, and
  the SHA-256 of its 256-bit secret (`serverLogin`), compared in constant time: nothing read from the database or a
  backup logs in. A session stored by an app from before this, or made at a server without the route (404, or no
  answer), goes on with the provider's tokens as below, and is traded at its next renewal that works. The web client
  logs in the same way, keeping the login in `localStorage`. Installed apps up to v0.1.18 never ask for it and keep
  using the provider's tokens, which the server accepts as before.
- With the provider's tokens, an access token the server refuses is renewed with the refresh token. When the provider refuses that
  (400 or 401, or there is no refresh token) the session ends at once on the login screen, saying the login
  ran out or was ended. Another error from the token endpoint ends it only when it goes on (issue 198): on
  the third failed renewal in a row, when the first failure of the run was at least 24 hours earlier if any
  failure of the run came from a provider in trouble (5xx, 408, 429), or at least 15 minutes earlier if all
  were other client errors (403, 404, …; a proxy's 404 while the provider restarts lasts a minute or two).
  So a run that mixes both kinds, in whichever order, waits as long as a provider in trouble: a day of 503s
  followed by a 404 still waits the day. "In a row" means without a renewal that worked in between; the
  time is counted from the first failure, not from when the access token expired, since a token unused for a
  week expired a week ago and one hiccup then must not end the session. The login screen then says the login
  could not be renewed for a while. A renewal without an answer (a network error) or without the server's
  login settings ends nothing, and neither counts nor starts the count afresh; until the session ends, the
  next request tries again. Ending a session forgets the shopping lists stored for it, with their unsent ticks.
- Renewals go one at a time through `LoginExchange.renew`, whoever asks: the screens, the client of a screen
  Android made again, and the Android app's background check of the notifications (issues 225 and 504). A provider that rotates refresh tokens takes each one
  once, so two renewals at the same moment would end the session; a caller whose refused token was replaced
  meanwhile gets the stored session without asking the provider again, but only while that session's token
  runs out more than 5 minutes from now by the device's clock (the client retries a request once, so a token
  that has run out too would fail it; the margin covers the retry and a server clock ahead of the device's).
  Otherwise, and whenever the refused token is the stored one, the stored session is renewed. The app's background
  check (see "Android app", "Notifications") asks the server for a weigh-in due, only while that switch is on, and renews
  through the same exchange, quietly: a refusal or an error there ends nothing and is not counted towards the rule above,
  since nobody is there to log in again and a provider down overnight must not log the user out behind their back; the
  screens find out at their next request and decide as above. A renewal there that works is kept, and ends a run of
  failures as any renewal that works does.
- The server accepts JWT access tokens (RS256) from that issuer issued to that client, checked against
  the provider's keys. The token's subject is the account; new accounts start with the default
  ingredient catalogue. `GET /api/me` names the caller.
- With `MEALPLANNER_OIDC_GROUP` set (issue 314), a token must list that group in its `groups` claim, an array of
  strings: Authelia's `groups` scope, put in the access token by the client's claims policy (`docs/deploy.md`,
  "Who may use it"). Any other token is refused on every route that needs a login with 403 and
  `{"error": "<a sentence>", "reason": "not_in_group"}`, or `"no_groups"` for a token without the claim at all (a
  login from before the setting, or a provider that does not put the claim in its access tokens). The refusal comes
  before the account is looked up, so a refused login gets no account; one that had an account keeps its data, and
  finds it again once it is in the group. `GET /api/auth/config` names the `groups` scope only while the setting is
  on (a provider refuses a login asking for a scope its client may not have), and the apps ask for exactly the
  scopes it names, installed ones up to v0.1.9 included. Authelia reads the account's groups again for every token
  it issues, a renewal too, so taking someone out of the group stops the provider's tokens at their next renewal (an
  access token lives an hour by default). A login of the server was checked when it was made, and remembers the group
  it was let in under: one made while the server let in another group, or everyone, ends at its next use, so switching
  the setting on asks every device to log in again once. Taking someone out of the group does not end the logins
  they have; the owner ends them (`docs/deploy.md`, "How long a login lasts, and ending one").
- On that 403 the app ends the session at once, as when the provider refuses a renewal, and the login screen says
  "This account may not use the meal planner yet. Ask the person who runs this server." (`not_in_group`), or asks
  to log in again (`no_groups`); it opens no login page by itself after it. Only when the refused token is still
  the stored one, so an answer for an old session ends none that replaced it. Installed apps up to v0.1.9 do not end the session: they show
  the server's sentence where a screen fails to load, until the user logs out and in again.
- Data from before accounts existed belongs to account 1, which `MEALPLANNER_OWNER` (a username)
  claims on first login, or else the first account to log in.
- **Registration** (issue 314), where a person asked for an account and the owner approved it, is gone: the apps no
  longer offer it since issue 478, and the server no longer has it since issue 479 (`/api/registration` and
  `/api/registrations` answer 404; `docs/deploy.md`, "Registration (removed)"). The owner adds a person to the group in
  LLDAP.
- The server's cooking site (`COOKING_REPO_URL`, or the checkout at `COOKING_REPO_PATH`) is the bank of every
  account that has not chosen otherwise (issue 208); with `COOKING_REPO_SHARED=0` it is the owner's alone, as
  before. On the recipe bank screen an account chooses where its bank comes from (`PUT /api/sync/cooking/repo`):
  the server's site (`{"url": null}`), a git repository of its own (`{"url": "https://…"}`, cloned under
  `<data dir>/users/<id>/cooking`), or none (`{"url": null, "noSite": true}`). An account that had set a
  repository of its own before keeps it. `GET /api/sync/cooking` says which is in use: `shared` (the server's
  site), `serverSite` (the server offers its site to this account) and `serverRepoUrl` (its address, to name it).
  The server's address is shown to accounts other than the owner without a user name or password in it, and so
  are the errors of its fetch.
- The server's site is one clone, fetched once every six hours and then imported into each account that reads
  it, as rows of the account's own: adding, rating, the rotation and the ingredient links stay per account, and
  an edit on the site reaches every account's bank (not the recipes an account took from it: see the next section).
  A repository of an account's own is fetched as often. A new account
  finds the server's site in its bank on its first visit there (`GET /api/recipes/bank` imports it when the account
  was never synced), without waiting for the schedule. `POST /api/sync/cooking` fetches the account's site at once;
  the server's site at most once every five minutes (`COOKING_REPO_FETCH_INTERVAL_MINUTES`; issue 215), as every
  account's imports wait while it is fetched. A sync within five minutes of the last fetch (by any account, the
  schedule, or one that failed) imports the clone as it is, without an error, and `fetchedAt` in
  `GET /api/sync/cooking` says when the server's site was last fetched. Without a clone yet (the first fetch
  failed) such a sync fails at once rather than trying again. The accounts that waited for a fetch then import
  at once; their imports write one after another, each in a transaction of its own, so one account's failure
  takes back nothing of another's (issue 246).
- Choosing another site leaves the old one at once: its bank-only recipes leave the bank with their pictures, and
  those the account took stay its own as they are, pictures and all (a file of the new site at the path of one of
  them is not offered, as that path is taken); the new site
  is imported by the sync the app asks for next (or, for the server's site, the next visit to the bank). A
  sync also keeps a web-sized copy of each recipe's picture (see `docs/data-sources.md`, "Recipe pictures") per
  account, served only to that account. The site's recipes go to the account's bank, not straight into its
  recipes: see the next section.

## Recipes: the bank, my recipes and the rotation

The cooking site is a bank of recipes to choose from, not the list of what an account cooks (issue 205).

- **The bank** is every recipe on the account's cooking site that it has not added (`GET /api/recipes/bank`).
  A sync puts a new file's recipe there. Bank recipes can be read, rated and have their pictures, but
  nothing else uses them: they are not in the recipe list, they cannot be picked for a week (409 "Add … to your
  recipes first"), and their ingredient texts are not linked automatically nor listed as texts to link (`/api/mappings/unmapped`). Their nutrition comes from what
  the account has linked already, so it is often incomplete (and says so).
- **My recipes** are the bank recipes the account added, plus those it made in the app (`GET /api/recipes`). Adding one (`PUT /api/recipes/{id}/added` with `{"added": true}`) links its
  ingredients that are exactly the name of a NEVO food, as a sync does. Putting one back
  (`{"added": false}`) returns it to the bank with its rating, kind and slots kept for when it is added
  again. A recipe made in the app has no bank to go back to: it is deleted (`DELETE /api/recipes/{id}`), and putting
  it back is refused. Deleting it from its page in the app (issue 535) goes through `POST /api/recipes/{id}/delete`
  instead, which answers `{"recipeId", "title", "toBank"}`: refused as a deletion is, it deletes the recipe but keeps what
  it took (its lines, rating and settings, its picks with the servings the diary ate of them) in the server's memory for
  five minutes, and a recipe taken from the cooking site and not changed in the app goes back to the bank at once
  (`"toBank": true`), as putting it back does. `POST /api/recipes/{id}/restore` then brings it back as it was, with its
  own id, once; after five minutes, a second time, for another account or after the server restarted it answers 404, and
  when the recipe was added from the bank again meanwhile 409. A deleted recipe's copy of the site's picture goes with
  the next sync; its own photo (see "A recipe's time and photo") leaves the database with it, is kept in memory with the
  rest for the five minutes, and comes back with "Undo".
  `POST /api/recipes/{id}/copy` makes a copy of one of my recipes (201): "<name> (copy)", made in the app and in the
  rotation, with the same section, tags, servings, time, steps, lines with their links, kind and slots; not its rating,
  picture or picks. A recipe of the bank or of another account cannot be copied (409, 404). Ingredient amounts may be written with a decimal
  comma (`0,5 | kg | banaan`); a line that cannot be read is refused (400) with `Unreadable ingredient line: ...`,
  one per line of the error, and the app shows those lines. A bank recipe whose file leaves the site is hidden
  until the file is back.
- **A recipe taken from the cooking site** (added from the bank) is the account's own copy from then on (issue
  340): it is changed (`PUT /api/recipes/{id}`) and deleted (`DELETE /api/recipes/{id}`) as one made in the app,
  and a sync leaves it as it is, whatever happens to its file on the site, with the picture it had. It stays
  `"source": "COOKING_SITE"` in the section of the site it came from, so an installed app shows it as before (it
  offers no editing for it, and "Remove from my recipes" puts it back; the app from issue 342 on edits it, see "Writing a recipe in the app"); `removedFromSite` is never set for it.
  Its row keeps the file's path, so the bank does not offer that file as new. Put back unchanged, it is a bank
  recipe again, and the next sync makes it the site's file as it is then (or hides it, when the file is gone).
  Once changed in the app it cannot be put back (409 "… delete it instead"), as the next sync would undo the
  change unseen; deleted, the site's file is in the bank again after the next sync, as a file never taken. A bank
  recipe is the site's: changing or deleting it is refused (409 "Add … to your recipes first"). The recipes taken
  before this (database version 26, `25.sqm`) became such copies; those whose file had left the site lost that
  mark.
- **The rotation** was the part of my recipes the planner picked from on its own. The planner is gone (issues 478 and
  479) and nothing reads the rotation any more: the app shows nothing of it (issue 503: no switch, no choice in the
  list, and the editor saves the meal types a recipe has as they were), and the ranking of "Cook this week" does not
  read it. The server still keeps it: adding a recipe puts it in the rotation unless the request says
  `"inRotation": false`, recipes made in the app start in it, and putting one back in the bank takes it out. The two
  routes that put a recipe of mine in it or took it out (`PUT /api/recipes/{id}/rotation`, `PUT
  /api/recipes/rotation`), which no app from v0.1.16 on calls, went in issue 772 (404).

`PUT /api/recipes/added` does the same as `PUT /api/recipes/{id}/added` for many recipes at once
(`{"ids": [1, 2, 3], "added": false}`) and answers my recipes; if one of them cannot be changed (another
account's: 404; a recipe made in the app back to the bank: 409), none is. Whether a recipe is added and in the rotation is the
account's: a sync never changes it, nor does saving a recipe's settings. `RecipeSummary` says it in `added`,
`inRotation` and `removedFromSite`, which default to what servers before the bank meant (`true`, `true`,
`false`). Recipes there before the bank (database version 17, `16.sqm`) stayed added and in the rotation,
except those whose file had already left the site, which went to the bank, hidden: an installed app lists
what it listed before. Apps from before the bank show my recipes only, so a recipe new on the site appears
in them once it is added from a newer app.

### A recipe's time and photo

One of my recipes has an optional time and an optional photo of its own (issue 538); a recipe of the bank has neither.

- **Time**: `RecipeSummary.minutes`, how long it takes in whole minutes, absent when not set. `POST /api/recipes` and
  `PUT /api/recipes/{id}` take it as `RecipeInput.minutes`: 1 to 9999 sets it, `0` takes it away, and leaving it out
  keeps what the recipe had, so that a released app, which does not know it, keeps the time on a save (400 for one out of
  range). A save that changes only the time is a change in the app (`edited`).
- **Photo**: `PUT /api/recipes/{id}/photo` with the picture as the body (any content type; it is read by what it is)
  makes it the recipe's picture, in place of its own photo or its copy of the cooking site's picture, and answers the
  recipe. Only a JPEG or PNG is taken: anything else, or a picture that cannot be read whole, is refused (415
  `{"reason": "not_a_picture"}`); a body over 10 MB is refused (413 `too_large`) before it is read, by its
  `Content-Length` or as it arrives. The server decodes the picture itself and keeps only its own copy, at most 800
  pixels on its longest side, as a JPEG of about 100 KB (`WebPicture`); nothing of the file sent (its name, its EXIF
  data) is kept. An account's photos together may take 50 MB (some 500 photos); one more is refused (409
  `photos_full`). `DELETE /api/recipes/{id}/photo` takes the recipe's picture away, its own photo or the site's, and
  answers the recipe. Either counts as a change in the app, so a recipe taken from the cooking site cannot go back to the
  bank afterwards and a sync never puts the site's picture back. A recipe of the bank takes no photo (409); another
  account's recipe is 404 for both routes and for its picture.
- The photo is served as the site's picture is, at `imageUrl` (`/api/recipes/{id}/image?v=…`, the version a hash of the
  photo, so a replaced photo has a new address), to the account alone. It is kept in the database (table `recipePhoto`),
  not in the picture folder: a backup of the database holds it, it goes with its recipe and its account (a foreign key that
  cascades), and a photo and the recipe's address of it change in one transaction. See `docs/deploy.md`, "Backups".
- A copy of a recipe ("Duplicate") has its time, not its photo; "Copy one of mine" opens a draft with the time and no
  photo, as a photo is given to a saved recipe. A deleted recipe's photo comes back with "Undo" (see "My recipes" above).

The app shows the time on a recipe's page after the cost of a serving ("€2.10 per serving · 45 min") and in its row of "My
recipes" after the cost, as minutes or from an hour on as "1 h 30 min" ("1 u 30 min"), and the editor has it in a card
after the steps (see "Writing a recipe in the app"). On a phone, the page of one of my recipes has the place of its picture: "Add a
photo" without one, the picture with one, and pressing it offers "Take a photo" (the camera, where the phone has one; the
permission is asked the first time), "Choose a photo" (the system's photo picker, no permission) and, with a picture,
"Remove the photo" (asked first). The phone sends the photo upright as a JPEG of at most 1600 pixels; a spinner stands on
the picture's place while it is sent, and a failure is said in a snackbar, in the app's words for a full account or a
picture that cannot be used. The web app shows photos and offers none of this (`RecipePhotoPicker.kt` and its `actual`s).
The editor offers the same choices from the photo's place in its card "Photo and tags" (issue 645), without the question
before "Remove the photo": there nothing is stored until Save. A new recipe is made first and its photo sent after it; a
saved recipe's photo is changed or removed after the recipe is. When the photo fails the recipe is saved, the editor stays
with the photo still to send, and the next Save sends it. The JPEG chosen is held in memory (`ChosenPhotos`), not in what
Android keeps of a re-created activity, which holds about 1 MB for everything: it lives through a turned phone, not through
the end of the app's process.

### A recipe's lines and their ingredients

A recipe's ingredient line is an amount, a unit, a text and the `# Group` heading it sits under, and it can carry
the catalogue ingredient it is (issue 340). A line with one is that ingredient whatever its text says and whatever
the account's links of texts (`/api/mappings`) say; a line without one is looked up by its text as before: the
account's link for the text, then an ingredient of that name. Nutrition, cost, the shopping list and the texts to
link all read a line's ingredient through that one lookup (`Catalogue.resolver`), so a linked line counts everywhere and is never listed to
link. A line's ingredient is one of the account's own: another account's is refused (404). Lines read from the
cooking site carry none.

`POST /api/recipes` and `PUT /api/recipes/{id}` take a recipe's ingredients in either of two ways (`RecipeInput`):

- `"lines": [{"amount": 400, "unit": "g", "text": "stewing beef", "ingredientId": 12, "group": "Stew"}, ...]`, each
  line read as the same line of the import format would be (the unit `g` is a weight, an unknown unit counts pieces);
  `amount`, `unit`, `ingredientId` and `group` may be left out. An amount must be above 0; a line with no amount, unit
  or text, and a recipe with no line, are refused (400). So that the installed app, which edits a recipe as the text
  of the import format, one line per ingredient, can save it again (issue 342): a line break in a text, unit or group
  is saved as a space; a `|` in a text is kept as it is (the import format reads everything after a line's second `|`
  as its text, so the installed app reads it back unchanged); a unit with a `|` is refused (400 `Line 1: a unit cannot
  hold |`), as the import format would read part of it as the text.
- `"ingredients"`, the import format as one text (`200 | g | low-fat quark`, `# Group` lines for headings), as
  released apps send it; read only when `lines` is not sent. Its lines carry no ingredient of their own, except that a
  replaced recipe's line keeps the ingredient of the first line it had with the same text (ignoring case and spaces),
  whatever its amount and unit. So an installed app that saves a recipe as text keeps the ingredients of the lines it
  left alone; a line whose text it changed is looked up by its new text.

`GET /api/recipes/{id}` gives each line as stored in `MappedLine.line` (`amount`, `unit`, `item`, `group` and its own
`ingredientId`, which is `null`, not absent, when it has none) and the ingredient it means now in
`MappedLine.ingredientId`. A recipe read this way and sent back with those fields as `lines`, with its `title`,
`servings`, `instructions`, `tags` and `mealSlots`, is saved unchanged, and such a save writes nothing: it does not
count as a change in the app (issue 342), so a recipe taken from the cooking site can still go back to the bank. A recipe
with no `servings` is read as 1 there, as the editor shows and sends 1 for it: saved untouched it stays without.
`RecipeSummary.edited` says whether a recipe was saved with a change in the app (false from servers before it).

`POST /api/recipes/lines` with a list of such lines answers them as a recipe saved with them would have them, each a
`MappedLine` with the ingredient it means for the account and its weight, and saves nothing; lines are refused as a save
refuses them (400, also for one with no amount, unit and text; the answer is one per line sent, so the route does not skip
any). The app's editor looks pasted lines up with it and leaves such a line out first.

**Reading a pasted recipe** (issue 536, `RecipeReader.read` in `shared`, package `recipes.pasted`). A text becomes a name,
the servings and the time in minutes where it gives them, ingredient lines (plain lines for `PlainLines`, a group's heading
as `# Heading`), the steps as one text, and whether it was in the fixed form. A text with the line `MEAL PLANNER RECIPE`
is read by that form of `docs/design/recipes-ux/README.md` alone, however much text or code fence of a chat assistant is
around it. Any other text is read by rules, in English and Dutch, with no language model: headings such as
`Ingredients`/`Ingrediënten` and `Method`/`Bereidingswijze` divide it, and without them a line that starts with an amount
is an ingredient and the rest are steps; `Serves 2`, `4 porties` and `50 min` give the servings and the time; kcal and
macros are never read. A text with no ingredient gives the whole text as the steps and no name; a text that starts with its ingredients
(an amount or an "Ingredients" heading first) has no name.

**Pasting a recipe** (issue 536). "Paste a recipe" in the New recipe sheet opens the paste screen (`PasteRecipeScreen.kt`,
`#/recipes/paste`): a field for the text, "Type it instead" (the empty editor) and "Read it", which reads the text in the app
and opens the editor on a new recipe filled with it and not saved: the name, the servings where given, the steps, and each
ingredient line as a row looked up as a typed line is (`POST /api/recipes/lines`), so an unknown food is flagged the same way.
Leaving it asks as for any unsaved change. A text in which no ingredient is found opens the editor with no name and the text as the steps,
and a snackbar says so. The time a text gives fills the editor's time (issue 538). The text in the
field survives a re-created activity, not a reload of the web page. The way in, for anything else that reads a recipe, is
`RecipeEditorScreen(…, pasted = recipe)` (in `App.kt`: `openPasted(recipe)`).

**Reading a link** (issue 537). A text in the paste screen that is, trimmed, one web address and nothing else (`linkIn` in
`PasteRecipeState.kt`) is not read as a text: "Read it" sends it to `POST /api/recipes/link` with `{"url": "https://…"}`,
and the server fetches the page and reads the recipe the page publishes as data, schema.org's `Recipe` in JSON-LD (as
most recipe sites have it for search engines): the name, `recipeYield` as the servings (the first whole number, `4` or
"4 servings"), `totalTime` (else `prepTime` and `cookTime` added up) as the time, `recipeIngredient` as the ingredient
lines and `recipeInstructions` as the steps (a text, texts, or `HowToStep`s, with a `HowToSection`'s name on a line of its
own). The recipe may be anywhere in the data: in an `@graph`, a list, a page's `mainEntity`, typed as one of several
types. Nothing else of the page is read, no language model is asked, and kcal and the other numbers a page gives are
not used. HTML in the data is taken out and a Markdown link broken up, so the editor gets plain text
(`recipes/links/RecipeData.kt`). The answer, a `LinkedRecipe`, opens the editor as a read text does, not saved. A page
without such data and one that cannot be fetched leave the field as it was and say so under it, offering to paste the
text instead; so does a server with links switched off (`MEALPLANNER_READ_LINKS`) or from before them. An `http://` link
is not sent: the app says that only links starting with `https://` are read, and offers the text. When the field is
changed while a link is being read, that reading is given up: its answer opens nothing and says nothing. A refused link is answered with a `reason` (`RecipeLinkReason`): 422 `no_recipe` or `not_read`,
503 `links_off`, 429 `busy`, which the app says in its own words.

The server fetches only what cannot reach its own network (`PageFetcher`, `PageAddress`, `PublicAddresses`, `OkHttpPages`
in `server/…/recipes/links/`): `https` on port 443, a host that is a name of two labels or more (no IP address in any
notation, no `localhost`), no user name or password. It looks the name up itself, refuses it when any address it gives
is not global unicast (loopback, private, link-local with the cloud metadata address, unique-local, CGNAT, multicast,
unspecified, documentation, reserved, NAT64, 6to4, Teredo, and IPv4-mapped IPv6 of those), and connects to those very
addresses, not to the name again; OkHttp is given a resolver that answers only them, no proxy, no cookies and no
retries. It follows at most 3 redirects itself, each checked the same way; one to `http` or to a refused address ends
it. A fetch takes at most 15 seconds in all, a page is read up to 3 MB (given up beyond, whatever `Content-Length`
says), and only `text/html` or `application/xhtml+xml` with status 200 is read. The request names the app and its
version and nothing else (`MealPlanner/<version> (recipe reader)`). Every way a fetch fails gets the same answer,
`not_read` with one sentence, so the answer tells nothing of the server's network, and nothing of the page is in it. An
account may ask for 10 links in any 10 minutes (counted in memory; 429 with `Retry-After` beyond), so the server is not
a tool for hammering a site; only a logged-in account can ask.

**Asking Claude or ChatGPT for a recipe** (issue 539). "Ask Claude or ChatGPT", last in the New recipe sheet, opens the
screen of the request (`AskAssistantScreen.kt`, `#/recipes/ask`): the servings (those most of my recipes make, with "−" and
"+"), which of this week's offers the request lists, and the request as it will leave the app, which can be selected, with
"Copy the request" and "Share" (Android's share sheet; in the browser its share where it has one, else only the copy). The
request is one text the app writes in its language (`AssistantRequest` in `AskAssistantState.kt`): what is asked, the
servings, the targets per day of the profile, the offers chosen, and the fixed form above with placeholders, asked for in a
code block, one ingredient a line and no kcal; it ends with "What I feel like eating:", for the person to go on in the chat.
Nothing else of the account is in it (no name, e-mail address, weight, diary or server address), the server sends nothing,
and the app talks to no language model.

The offers (issue 573, `docs/design/recipes-ux/Ask.dc.html`) are a choice of three in the card "This week's offers in the
request", with a line under it that says what the chosen one gives and how many: "Foods I use", at most 15 of this week's
offers at the account's stores on foods my recipes use, those that save a serving the most first (from `GET
/api/recipes/ranked`); "All offers", every offer at the account's stores, the biggest saving first, at most 30 (from `GET
/api/offers/ranked`, see "Picks and recipes on offer"); and "None", no line of offers. The request changes at
once with the choice, as both lists are loaded with the screen. The choice is kept on the device, as the theme is (it is
no data of the account): "Foods I use" until another is chosen.

When the app reads the clipboard by itself: only on Android, only while this screen is open after "Copy the
request" or after "Share" with an app chosen (a share sheet closed without a choice starts nothing: Android tells the app of a
choice, not of a closing), for at most an hour after the last of them, and then once each time the app comes back to the front (Android shows
its notice that the app read the clipboard). A text there with a recipe in the fixed form, with or without other text around
it, opens the editor as a new recipe, filled in and not saved, as "Read it" does; that ends the watch, and so does closing the
screen. The request itself is no answer (its form has `<placeholders>`), a text not in the form does nothing, a clipboard
that cannot be read says nothing, and a text opened once is not opened again (the app keeps a hash of it in memory and with
the activity's saved state, never the text and never on the server). Without a request before it the app never reads the
clipboard by itself. The browser never does: a page cannot read it without a press, so its screen says to paste the answer
with "Paste a recipe". Platform code: `TextSharing.kt` and its `actual`s.

**Writing a recipe in the app** (issues 342 and 534). "New recipe" on the Recipes tab, and Edit on any of my recipes,
also one taken from the cooking site, open the editor (`RecipeEditorScreen.kt`, the same on Android and the web), as
`docs/design/recipes-ux/New.dc.html` drew it, with the numbers of `docs/design/recipe-editor-ux/` (issue 638): the name, the
numbers card, the ingredients as one row each, "Add ingredient" and "Paste a list" under them, the steps, a card with the
time and "Photo and tags" (issue 645), and a footer with one serving's calories ("584 kcal a serving") and "Save". The time
is one press on 15, 30, 45, 60 or 90 min (a press on the chosen one clears it), or typed in minutes into the time at the
end of the card's heading (digits only, at most 4; "Not set" while empty, and saved as none); a typed time that is none of
the five is marked by no choice. Beside the photo's place (see "A recipe's time and photo") the tags are chips, a press on
one takes it off, and "Add a tag" opens the field that adds one. Save closes the editor and opens the recipe's page. The numbers card, on the forest panel under the name, shows one serving or, after a press on "Whole
recipe", the whole recipe (kept when the phone is turned): the calories large, the servings with "−" and "+" (1 to 100)
beside them, protein, carbs, fat and fibre in four tiles (two by two where their words do not fit side by side), and, for
an account with a calorie target (`GET /api/profile`), a bar and a line saying how much of the day one serving is ("One
serving is 28% of your 2100 kcal a day"); an account without one has no such line. It follows every change of a row, an
amount or the servings at once. Scrolled past the card, a slim bar under the title keeps one serving's calories, protein,
carbs and fat, the servings and the number of foods in view. A row that counts shows the food it counts as, its amount as
typed and the kcal it adds, and under them a bar and its share of the recipe's calories ("45% of it"); any other reads as
it was typed (`1 bunch coriander`) and says under it why it does not count: in the colour of what is to check
(`checkText`, as the Recipes tab's rows) when that makes the numbers too low (no food, no amount, no weight known), muted
for a food left out on purpose or seasoning without an amount. The ingredients' heading says how many foods and the
recipe's calories ("4 foods · 1752 kcal"), or while some rows do not count how many do ("5 of 6 counted · 1650 kcal"), and
the footer how many do not; "~" before the calories says a volume was counted with an assumed density. The numbers are
worked out in the app from the catalogue and each row's ingredient with the server's own code
(`NutritionCalculator.ofLines`, reading each line as the server stores it; `RecipeNumbers.kt`), so the saved recipe has
the same numbers.

An ingredient is added as `docs/design/recipe-editor-ux/` drew it (issue 639). "Add ingredient" opens a sheet with a search
field (focused, kept with what is typed when the phone is turned). Empty, it lists the foods used lately
(`GET /api/foods/used-lately`: the foods of the recipes saved last, then those logged lately, at most 10; against a server
without the route the list is left out). A word lists the account's foods and the food table's ("My foods", "Food table"),
each with what 100 g or 100 ml has; nothing found says so and offers "New product “…”". The square button beside the field
scans a pack (issue 640): the diary's camera (see "The scanner", `ingredients/ScanCamera.kt`) opens in one press, titled as
the sheet, and where there is no camera (the browser) the number is typed in it; Close and Back go back to the sheet with
its word. The barcode is asked of the server as the diary's scanner asks it (`GET /api/diary/barcode/{code}`), and when the
account has no food of it, of the stores (`GET /api/products/barcode/{code}`, AH, Open Food Facts and Jumbo). The account's food, or a store's product
with its values per 100 g or 100 ml and its kcal, opens the amount sheet below, and nothing is added before "Add to the
recipe"; a store's product becomes a food of the account only then (`POST /api/ingredients`, as the new-food form fills it:
its name, values, pack as a portion, its weight per piece where the store counts its pieces, so that the sheet offers a
piece, and the barcode, so the next scan finds it). A barcode that neither finds, or a
product without such values, goes back to the sheet, which says so and offers "New product". The same button is in the
search of "Another food", whose food found comes back to the row's sheet. A typed amount and food
(`400 ml kokosmelk`) is read as a pasted line, and once the server has read it (`POST /api/recipes/lines`, so a word linked
before means its food) a row on top adds it in one press: the food, the amount and what it adds; a food chosen below takes
the typed amount. Any other food chosen opens the amount sheet: "−" and "+" (by 10 g below 100 g, else 50; by one in a unit
of its own, a half from one down), the amount typed, a chip each for 100 g (or ml), the row's own unit, the food's portions
and a piece, which set the amount in grams by what they weigh; what the amount adds and what one serving becomes; and "Add
to the recipe". A food of the food table becomes an ingredient of the account when it is added. A counted row opens the same
sheet with "Change the amount" and "Remove from the recipe" instead of a dialog and a cross, with a field "Written in the
recipe as" for the recipe's own words of the row (issue 657: empty, with the food's name as its hint, while the row is named
after its food; once typed in, what it shows is the row's text whatever amount, unit or food is chosen after; emptied, the
row reads as the food's name again, and one whose unit names the food, `1 lemon`, is saved without words), and with "Another food" (the
search, over the sheet: a food chosen comes back to the row's sheet with its amount and unit kept where they count for the
new food, else what it weighed in grams; the recipe's own words stay, also those just typed, and the word is not linked to the food) and, in a
recipe with groups, "Group: …", whose menu moves the row to another group or none; nothing changes before "Change the amount"; a row with a unit of its own
(`2 el`, `1 blik`) opens and counts in it, and grams or a portion can be chosen instead. When the recipe's own words for a
row say more than the food's name (`juiced`), they show small under it. "Paste a list" reads plain lines, one per
ingredient, in Dutch or English (`200 g kipfilet`, `2 el olijfolie`, `1 ui` for one piece, `zout`; `PlainLines.kt`: an amount, a unit of the unit
table or a word that portions such as `blik`, then the text; a line that does not start with an amount is all text; a line
of only `|` and blanks is left out, as an empty one), and lines of the import format with their `# Group` headings; each
row is looked up as a save would look it up (`POST /api/recipes/lines`). The sheets stay above the keyboard (Android: the
window's soft input mode is "adjust resize", and a sheet ends above the keyboard).

A row whose food is not known ("Not counted yet: choose the food") opens the sheet "Which food is …?": a search that starts
with the row's word (the account's ingredients by their name and their NEVO food's English or Dutch name and, after a
pause in typing, the NEVO foods it has no ingredient for yet, each with what it would count in the row; names are read without
regard to accents, and a food found by a name its row does not show says that name too, as in Log food's search), "New product"
named as typed (the product's form, issue 354), and "Leave it out of the numbers". A choice is linked to the word for the
account (`PUT /api/mappings`: a NEVO food becomes an ingredient of the account, named after the food with " (NEVO)" added
when the name is taken; leaving it out links the word to an ingredient of its name that is left out of the nutrition,
made for it unless one is there), so every row of the recipe with that word, and every later line with it, means that
food. Cancelled, the sheet links and makes nothing; a row left as it is is saved as text, without an ingredient. Any
other row that does not count opens a dialog that changes its amount, unit, food, text and group, and has a cross that
removes it. In the dialog the
unit is chosen from those the ingredient has
(grams, millilitres when a millilitre's weight is known or its values are per 100 ml, pieces when a piece's weight is, its portions,
and the unit a line of the site had), and another unit keeps the quantity where it can be worked out: a weight as a weight
and a volume as a volume (a portion as what it holds, in g or ml, a piece by its weight), and the one into the other only
through a known density; else the number stays. The quantity is not rounded: the field shows a converted amount to a
thousandth (grams and millilitres from 10 on to a tenth) and the row keeps the exact one, so 100 g changed to a pack of
650 g shows 0.154 and back is 100 g again. A row of a volume whose weight is not known says its millilitres. A portion's
name is a size, not the ingredient: "1 pack" of a drink is called by the drink's name, and its saved text has no unit. A
NEVO food picked in the dialog is made an ingredient only when the row is saved, so a cancelled dialog leaves nothing
behind; a row is saved with the ingredient the editor shows for it (`lines`). Opening a dialog or the sheet lets go of the
field being typed in, so the keyboard goes; in the browser the paste field has the focus at once. Lines of a site recipe
that the site could not read are offered as rows. The steps are numbered rows, as `docs/design/recipe-editor-ux/Steps.dc.html`
drew them (issue 641): the card's heading says how many ("3 steps", "None yet"), a step is written in the field "Write the
next step" and added with "Add" (or the keyboard's Done), and a press on a step opens it: its words are changed in place,
typed into at once, with "Move up", "Move down" and "Remove" under them (one under the other where the three do not fit
side by side); a press on it again or on another step closes it, and a step whose words were all taken out goes then. The
footer's second line says the steps and the time ("3 steps · 45 min", "0 steps · no time set"), with how many lines do not
count under it while some do not. The steps are still saved as one text (`instructions`, Markdown), which the recipe's page
and cook mode read as before: a numbered line (`1. …`) and the lines right under it are a step, and every other line is a
step of its own, a paragraph when an empty line comes before it (`RecipeSteps.kt`). A text whose steps are not changed,
moved, added or removed is saved as it was, to the letter; once one is, the steps are written back in their forms (a numbered
step as `N. …`, numbered through the text; a plain one as its line, with the empty lines where they were). A step added to
an empty recipe, or to one that has numbered steps, is a numbered line; to a text without numbers, a line or a paragraph as
its last step is. A pasted recipe's steps arrive as rows. Groups are named ("New group", below "Add ingredient"), and renamed and removed in the dialog "Group <name>" that the pencil
on a heading opens ("Remove group", issue 623; renaming to nothing does the same): the group's ingredients stay, without a group, in their
order, moved up to just before the first heading, as a row without a group below another group would show under that
group's heading. Tags are added and taken off in their card below the steps. `GET /api/ingredients` answers each ingredient's `lastUnit` (issue 346): its unit
in the recipe the account saved most recently that has a line saved with the ingredient itself (a line that means it only
through its text, as the cooking site's do, does not count); a food picked to log starts in it. A row, tag, title or step left
alone is saved exactly as it was read, so opening a recipe and saving it changes nothing. A recipe's page opens the editor
with "Edit", and "Delete" in its menu deletes the recipe without a question, with "Undo" (see "The Recipes tab and a
recipe's page"): one taken from the cooking site and not changed in the app goes back to the bank, any other is deleted.
"Remove from my recipes" on a selection in "My recipes" leaves out those made or changed in the app and says how many.

### An ingredient's nutrition and its portions

**What an ingredient counts by** (issue 351). An ingredient with values of its own (`Ingredient.label`: a product's
label, per 100 g or per 100 ml) counts by those; one without counts by its NEVO food, as before; one with neither is
not counted (the recipe says so). An ingredient may have both: its own values win, and its NEVO food still gives it a
shop section. A value the label does not give is `null`, unknown, never 0; in a recipe's sum it adds nothing, as a NEVO
value that is missing does. Salt is typed and shown as grams of salt, as on a Dutch label, and kept as sodium in mg,
as NEVO has it: sodium mg = salt g × 400 (`Salt`, the one place that converts; see `docs/data-sources.md`). A label
without energy (kcal) is refused (400), since it would add nothing to a day and still count as counted. A label's
values per 100 ml count a line in ml by its volume, without a density, as a drink of NEVO does.

**Portions.** An ingredient has any number of named portions (`Ingredient.portions`: "bar" of 45 g, or for a drink
"glass" of 250 ml; each is a weight or a volume, not both). A portion is a unit of that ingredient: a recipe line of it
with the portion's name as its unit (`2 | bar | Protein bar`, saved with its `ingredientId`) is weighed by the portion
each time it is counted, in nutrition, cost and the shopping list (as grams, not pieces); so correcting a portion's weight corrects every recipe that uses it. Names are compared without regard to case. A
name must not be empty, hold `|` or a line break, or be a unit of the unit table (`g`, `el`, `tbsp`, `piece`, `stuks`
and so on, which a line would be read in instead), and two portions of one ingredient may not share one: each is
refused with a 400 that says why. A word such as `blik` or `plak`, which the table does not know, may be a portion; a
line in it is then weighed by the portion rather than by the weight per piece. A portion that is removed is kept as
removed (`Ingredient.removedPortions`): a line in it is said not to be counted, never counted as grams or pieces, and
the texts to link do not ask a weight per piece for it; given again (in any case) it counts again. `gramsPerPiece`
and the unit "piece" are as before.

**A part of a food.** "3 sticks celery" is not three celeries (issue 804). A line counts a part of its food when its unit is
a word for one (`3 | sticks | celery`), or when that is what the number in its text counts, in English or Dutch: a clove,
slice, stick, stalk, rib, floret, sprig, leaf, knob, wedge or sheet. The word may stand anywhere among the food and what describes it ("3
celery sticks", "2 thin slices of cucumber", "4 lemon wedges to serve", "2 dunne komkommerplakjes"). A whole one is counted
when the part comes after a word or a comma that says what is made of it or goes with it ("1 cucumber in thin slices",
"1 lemon, cut into wedges", "1 celery with leaves", "1 cucumber or 10 slices"), and when the food's own name has the word
(two bay leaves are two of Bay leaf). Such a line weighs:

1. what the food's portion of that name does, in any word for the part (a portion `plakje` serves "10 slices");
2. else the food's weight per piece, when that can be the part's: at most 10 g for a clove, 5 g for a sprig, 30 g for a leaf,
   40 g for a knob, 60 g for a rib, 30 g for a floret and 200 g for a stalk (a leek's; a celery is 500 g); for a slice 10 g of vegetables, fruit, potatoes and
   herbs (NEVO's groups) and 80 g of any other food, for a stick 60 and 120 g, for a wedge 25 and 60 g. A sheet is always the
   piece. So garlic (4 g), bacon (15 g), nori and the account's own "Bread" of 35 g count by their piece, and a slice of
   mozzarella (125 g a piece), of cucumber (350 g) or of a gherkin (30 g) does not;
3. else nothing: the line is not counted, and the recipe, the editor and the texts to link (`UnmappedText.part`, "sticks") say so.

Its weight is given by writing the line in grams in the recipe editor, or for every recipe by a portion of that name
(`PUT /api/ingredients/{id}`). Nutrition, cost, the editor's totals and the shopping list share the rule (`shared`,
`nutrition/Parts.kt`). A bunch, a handful and a pinch are no part of one, and count by the weight per piece, as before. A rib of meat is no part
either: of a food in NEVO's meat groups, and in words such as "spare ribs", "rib eye" or "rib of beef", it counts as before.
What was logged of a recipe keeps the numbers it was logged with.

`POST /api/ingredients` and `PUT /api/ingredients/{id}` take `label` (null: none, counted by the NEVO food) and
`portions` (the whole list, in its order; left out, a `PUT` keeps the portions there are). Another account's ingredient
is 404, as for a line's `ingredientId`. The app sends neither field when it has none, so its body for a NEVO food is the
one servers before them take. The installed app (v0.1.12) reads a recipe with a line in a portion as any other: its row
editor offers the line's unit as the unit the row already has and sends it back through `lines`, and an older app's
text keeps the line's ingredient as any unchanged text does, so the line counts by the portion either way
(`ReleasedAppTest`). Its own totals while editing do not know portions and show such a row as not counted; the saved
recipe counts it.

**In the app.** A product is made from the recipe editor's search ("New product", below). The product's form
(`ProductScreen.kt`, the same on the web) has a
name, the values per 100 g or per 100 ml (energy in kcal, fat, saturated fat, carbohydrates, sugars, fibre, protein,
salt; a decimal comma or point), and its portions as rows of a name and a size, in g or ml (a tap on the unit changes
it; a new row starts in the unit of the values). Whatever keeps Save off is said in red at the field that causes it: a
name or the energy that is needed, a value that is no number or below 0, a portion without a name or a size, one named
like a unit (`“g” is a unit already: give the portion another name`) or like another. The keyboard's Next goes through
the values in the label's order and from the salt on into the portions (a portion's name, its size, the next portion);
the last field's key is Done. Saving without a portion the product had (removed or renamed) asks first, saying that
recipes with a line in it will no longer count that line; "Keep it" puts it back. The form does not know how many
recipes use it: that would need a route of its own. What the form does not show of an ingredient (its NEVO food,
weights, price, being a staple) is saved as it was. A product made is not opened again in the app since "Link
ingredients" went (issue 478): its values and portions are changed with `PUT /api/ingredients/{id}`. A product is found by the recipe editor's search by its name, with
its own values, and its portions are units of its row after grams, millilitres and pieces; a portion removed is not
offered, and a row in one keeps it on its button and says it is gone. A picked product whose last saved unit is one of
its portions starts at one of it. Under what the editor's search finds, "New product “…”" opens the product's form with
the text typed as its name and in its lookup (issue 354); saved, the product is a row of the recipe, and the recipe
being written waits as it was (cancelled, nothing changes).

**Looking a product up** (issue 354). At the top of the product's form, "Look up at AH" takes a name or a barcode. A
name is searched at AH, which lists what it finds with brand and pack (a multi-pack with how many it holds); the one
picked fills the form. A barcode (8 to 14 digits) fills it at once: from AH, or from Open Food Facts when AH does not
have it or has no table that reads, and only when the server has a contact for it (`MEALPLANNER_OPENFOODFACTS_CONTACT`),
or from Jumbo when neither has values for it (issue 747), found as the scan in the shop finds it (see "Comparing a food's
products (server)": what that scan or a word's list stored answers without a call, and asking Jumbo counts as one of the
account's scans). Jumbo's product fills the form as AH's does, "Values from Jumbo".
Filled are the name, per 100 g or per 100 ml, the eight values (each the source does not give, or gives in a form that
cannot be read, left empty, and the form says which), and the pack's net content as a portion "pack" (of a multi-pack
its single item, "item") to rename or remove; where the store counts the pack's pieces and gives its weight (8 wraps in
232 g), the weight of one piece under the portions ("piece", 29 g, issue 755), saved as the product's weight per piece and
removed with its ×. Under the name the form says "Values from AH" or "Values from Open Food
Facts" (with the credit and link Open Food Facts' licence asks); a value or the basis changed afterwards makes it
"Values from AH, changed by hand", which is saved with the product. A product a source has without any value that reads
(a table per portion only, or AH's without a table) gives its name and pack only: the form says its values are to be
typed, shows no source, and saves none. Values whose basis the source does not say (Open Food Facts without a quantity)
fill the form with neither "per 100 g" nor "per 100 ml" chosen, and Save waits until one is. A source that does not answer is said in the form,
which is typed by hand as before. Nothing is saved until Save. The source is kept in `LabelNutrition.source` as
`ah:<AH's product id>` or `off:<barcode>` (and `jumbo:<sku>` for a Jumbo product saved from the comparison, the scan in the
shop or a barcode's lookup, which the form calls "Jumbo"), followed by `;changed` after a change by hand. A value is saved as it was
given or typed: the form shows at most three decimals (a salt of `0,005` g as such), and a value left as shown is saved
as the number it stood for, so a product opened and saved without a change is the same.

**Scanning a barcode** (issue 356). In the Android app, on a phone with a camera, "Scan barcode" sits next to "Look up":
the camera opens full screen with a frame to aim at, reads the first EAN-13, EAN-8 or UPC-A in view (the check digit must be
right; the code may be held either way up) and closes itself; the digits go into the lookup's field and are looked up as
if typed, by the same route (`GET /api/products/barcode/…`). Only the digits leave the scanner: no picture is saved, shown
afterwards or sent, and a frame is dropped once read. The decoder is ZXing's (`com.google.zxing:core`, Apache-2.0), which
ships inside the app, with CameraX for the preview: no Google Play services (`:androidApp:assemble…` and `lint…` fail when
the app's runtime dependencies hold `com.google.android.gms`), so it works on a phone without them. The camera's permission is
asked when "Scan barcode" is first used, not at start; refused, the form says so under the lookup, with what to do (type
the digits, or allow the camera in the phone's settings) and a button to the app's page there; the next tap on "Scan barcode"
asks again, or opens the scanner when the camera was allowed in the meantime. The scanner stays open when the phone is turned.
Its close and torch buttons sit on dark discs, so that they show on a white pack. The
manifest marks the camera `required="false"`: a phone without one installs the app and has no scan button. The web client
has no scanner and types the barcode. The decoding (`BarcodeReader`) is kept apart from the camera and tested on pictures
made with ZXing's writer.

The routes, behind the login like every other, read and save nothing of the account; what the app sends is checked
before anything is asked (400 otherwise): `GET /api/products/search?q=<2 to 80 characters>` answers `ProductSearch`
(`products`: AH's `id`, `name`, `brand`, `netContent` and of a multi-pack `packOf`, its `id` being that of one item);
`GET /api/products/ah/{id}` (digits; `?packOf=` as the search gave it) and `GET /api/products/barcode/{8 to 14 digits}`
answer `ProductLookup`: `product` (`source`, `name`, `brand`, `basis`, `per100` with salt as sodium, `unread`, `pack`,
`packOf`, and since issue 755 `pieces` and `piece`, the pack's pieces and what one weighs, both null unless the store gives
both, which v0.1.22 ignores), null when not found, and `problems`, codes of what went wrong at a source (`ah_failed`, `ah_no_table`,
`off_failed`, `off_busy`, `off_not_configured`, and since issue 747 `jumbo_failed` and `jumbo_busy`, the account's scans of
the minute used up; an app takes one it does not know as a problem, as v0.1.21 does these two). A source failing is in
`problems`, never a failed request. Open Food Facts is asked at most 15 times a minute for the whole server; beyond that
the answer is `off_busy`. Where the values are read and under which terms: `docs/data-sources.md`, "Nutrition: a
product's label".

### Comparing a food's products (server)

`GET /api/products/compare?q=<2 to 80 characters>` (issues 678 and 679) answers
`ProductComparison`: the word as the server keeps it (`query`: trimmed, lower case, one space between words, so "Tortilla
wrap" and "tortilla  wrap" are one), the products AH and Jumbo list for it, each in its store's order, the first page
only (15 to 18 of AH's, as up to three sponsored products come with its page of 15; 24 to 27 of Jumbo's), AH's first,
without the products of another kind (below), and per store
(`stores`) when its list was fetched (`fetchedAt`) and, when it could not be fetched now, why (`problem`: `failed` or
`too_many_searches`; an app takes a code it does not know as a problem). Each product (`ComparedProduct`) has its
`store`, the store's own number (`id`), `name`, `brand`, `packSize` as the store writes it, the regular price
(`priceEur`), the store's offer text (`promotion`, Jumbo's tags such as "2 voor 3,49"; none from AH yet), a picture
(`imageUrl`), the barcode (`ean`, Jumbo's; AH's search gives none, but a product scanned at AH has the scanned one), the values per 100 g or
100 ml as the label gives them (`basis`, `per100`, salt as sodium; a value the label does not give is null, not 0, and a
product without a table has none), the net content the price buys (`pack`), and where the pack says both how many
pieces it holds and what it weighs, `pieces` and the weight of one (`piece`), when its values were fetched
(`fetchedAt`), the asking account's own verdict on it (`verdict`: `GOOD`, `FINE` or `NOT_AGAIN`; left out when it gave
none, issue 681), and the asking account's own food the product already is (`ingredientId`, issue 715; left out when it
has none). A food is the product when its label's values came from it (`label.source` `ah:<id>` for AH's, `jumbo:<sku>`
for Jumbo's since issue 720, changed by hand or not) or when it has the product's barcode (one it was saved with, or
`off:<barcode>`, read as a scan reads a barcode: a 12-digit UPC-A is its 13-digit EAN); a food of the same name alone is
not. A food an app before issue 720 (v0.1.20 and older) saved from a Jumbo product has its barcode and no source, and is
matched by the barcode. Of several foods, the one made first. The account's foods are read once per answer, never
stored with the products, so another account never sees them.

**Products of another kind** (issue 744). A store's search also finds what only names the word: a salsa "for wraps" under
"tortilla wraps", a muesli under "havermout". The server leaves such a product out of a store's list by that store's own
shelves, each store by its own and without mapping one's shelves to the other's: AH's main and sub category of the
product, Jumbo's category path cut to its third level (root, aisle, shelf; its finer levels split one kind by flavour or
pack). A product is left out only when all of these hold: its shelf holds one or two products of the store's list for the
word; one other shelf holds at least half of the list, and more than its own; no level of its whole shelf path names a
word of the search ("Groentewraps" names "wraps"); and its name does not hold every word of the search (Jumbo files two
skyrs under quark). Words are compared without case and accents, also inside a longer word, a final "s" may be missing,
and words under three letters are not counted; a search with no word of three letters loses nothing. It is decided on the
store's whole stored list for the word, so the products left out are neither in the answer nor counted in it, and they
stay stored. Where a store gives no shelf the product stays: it counts in the list but on no shelf, and as it could be on
any, another product is only left out when it would be wherever those are (its shelf, with all of them on it, still holds
at most two). So a list stored before the shelves were kept loses nothing until it is fetched again (after the week, or
at night), and an answer without them (Jumbo's search is asked for `categories`, which its own site does not ask for)
leaves the list whole and keeps the shelves stored before. The scan's own products are what the barcode is and are never
left out; the products like it are the comparison's. What the rule leaves out of the stores' real answers, and the
strays it keeps: `docs/data-sources.md`, "Products of another kind".

A search of one word (issue 750; of three letters or more, so "kip a" counts as "kip") also leaves out a store's products
whose title does not hold the word (a kwark under "yoghurt", on the yoghurts' own shelf), but only where at least 4 of
every 5 of that store's listed titles hold it; where fewer do ("wraps" at Jumbo) the list stays whole. Titles are read as
by the shelf rule, and both rules are decided on the store's whole list. A search of two or more words is not touched by
it.

Neither rule puts a product second: each product carries `namesSearch` (issue 776), whether its name holds every word of
the search (read as above, true for a search without a word of three letters), which the app uses to list the products
named what was searched first. Older servers leave it out; the installed app ignores it.

`PUT /api/products/{store}/{id}/verdict` with `{"verdict": "GOOD"}` (or `FINE`, `NOT_AGAIN`) keeps the account's verdict
on the store's product `id` (`store` in any case), in place of one given before; `DELETE` there takes it back (taken back
twice, or never given, changes nothing). Both answer 204. A store that is no `Store`, an empty or blank number, one over 64
characters, or a verdict the server does not know is a 400. The verdict is the account's own, kept in its own table
(`productVerdict`, removed with the account) and never with the stored products: the server adds it to each comparison
for the account that asks, so another account neither sees nor changes it. A verdict may name a product no list has (any
more): it is kept and shows again when a word lists the product.

**Scanning a barcode** (issue 708): `GET /api/products/scan?barcode=<digits>` answers `ProductScan`: `barcode` (the 13-digit
EAN a 12-digit UPC-A or a 14-digit code with a leading 0 stands for), `products` (`ComparedProduct`, with the asking
account's `verdict` and `ingredientId` and the barcode as `ean`: the store's products that have it, the one with values first; AH's and
Jumbo's, both when both know it), `word` (what finds products like the first one, made of its name by the rule of
`docs/data-sources.md`, "The rule for the word"; left out when nothing is known) and `stores` (per store when its answer
was fetched and, when it could not be asked, `problem` as for a comparison: `failed` or `too_many_searches`). A barcode
nobody knows is a 200 with no products and no word; one that is not 8, 12, 13 or 14 digits, or missing, is a 400 before any
store is asked. What is stored is looked at first (a product whose barcode is known and whose values are younger than
`MEALPLANNER_PRODUCT_VALUES_DAYS`), then AH (its barcode route, then the product's values unless they are kept) and
Jumbo (the barcode as its search word; only a product whose own barcode is the scanned one counts) are asked side by side;
Open Food Facts only when neither has it and `MEALPLANNER_OPENFOODFACTS_CONTACT` is set, its product with no `store` and
not stored. What the stores answered is stored in the comparison's own table for every account, so a second scan, by
anyone, costs no call, and a word's list later shows the same product with its barcode and without a second call for its
values. That a store does not have a barcode is kept for a day. A scan that has to ask a store counts against the account:
10 a minute, then the stores say `too_many_searches` and only what is stored answers; the app asks the word's products
afterwards with `GET /api/products/compare?q=<word>`. The lookup of a barcode for a food's form (`GET /api/products/barcode/…`)
finds Jumbo's product the same way, stored, asked and counted as a scan, when AH and Open Food Facts have no values for it
(issue 747).

`stores=AH`, `stores=JUMBO` or `stores=AH,JUMBO` (any case) asks only those stores, so an app can ask each on its own and
show the faster one first; without it every store is asked, side by side, and one that fails does not hold back the
other's products (its `problem` says so). A name that is no store, or an empty one, is a 400.

What a store answered is stored on the server for every account and holds nothing of one. A word asked again within
`MEALPLANNER_PRODUCT_DAYS` (7 unless set) is answered from what is stored without asking the store; older, it is fetched
again while the person waits: the list, the prices and the promotions. A product's nutrition values are kept longer,
`MEALPLANNER_PRODUCT_VALUES_DAYS` (90 unless set), for whichever word lists the product: a word asked again after the
week costs AH one search and a call only for the products new on the list or whose values are older than that, and
Jumbo one call, whose tables replace the kept ones. When a store fails, the answer gives its stored list with its
`fetchedAt`, however old, and `problem` `failed`; with nothing stored only the problem. When the list came but a call
for a product's values failed, the products with older values stored keep them, the new list is stored, and the store
is not said to have failed (each product's `fetchedAt` shows the age of its values); a product with none stored fails
the word. One account starts at most 5 new words a minute, a word counting once however many requests ask it (the app may
ask each store on its own); a word beyond that is answered as stored, with `too_many_searches`, and a word another
account is fetching at that moment is waited for, fetched once, and costs nothing. A new word costs AH one search and
one call per product not stored within the values' time (up to 19 calls, half a second apart: about 10 to 15 seconds;
every call to AH, also the weekly price lookup's and the label lookup's, waits in one turn, where a person's go first)
and Jumbo one call, at least a second after the one before; a store's fetch of one word is given up after 2 minutes,
and the words people ask at one store are fetched one at a time, so a request can wait for the words asked just before
it too. The calls and the politeness kept: `docs/data-sources.md`, "Comparing a food's products"; what is stored and how
to empty it: `docs/deploy.md`, "Products stored for the comparison".

**Fetched ahead at night** (issue 690). So that the first comparison of a food the household cooks with is answered at
once too, the server fetches the products of the foods the accounts use every night at 04:00 in the server's time zone
(Amsterdam; `MEALPLANNER_FETCH_AHEAD_HOUR`), at both stores, through the comparison's own fetch: what it fetches is
stored and answered exactly as a search's. The foods are the ingredients of every account's own recipes (not the bank's)
and the rows of its shopping lists of this week and the next (the picks' foods and its own items), without what only
seasons (the negligible ingredients), Water and Salt (`FoodsInUse`). Each food is asked by one word, as a new word costs
AH up to 19 calls: of its names (its own name, then its aliases) the one that names the food itself (issue 724): not
a name another of the account's foods has, and then its Dutch name (NEVO's: "Low-fat quark" is asked as "magere
kwark", not "skyr"), else the last name that is a word a comparison takes ("Chicken fillet" is "kipfilet"; the aliases
are kept in the order of their text). "Compare" on a row searches the same word. A row of the list no ingredient is linked to,
and an own item, is asked by the list's name. The word is kept as a search
keeps it (lower case, one space between words). Two accounts' same food is one word. At each store, side by side, the
words whose list is missing or goes stale within a day (before the next night) are fetched one after the other, never
fetched ones first and then the oldest list, at most 50 a night (`MEALPLANNER_FETCH_AHEAD_WORDS`); a store that fails 3
words in a row is left for the night while the other goes on, and a word not fetched is tried another night. Its calls
wait in the store's turn as a background run's, so a person's calls go first: a comparison asked meanwhile waits for the
run's call in flight, not for its word, and a person who asks the word the run is fetching waits for that fetch, whose
calls are a person's from then on. A list that is still fresh is answered as stored also while the run fetches it again.
The run counts against no account's 5 new words a minute and tells no person anything; it stores nothing that says
which account's food a word was, and logs counts only. `MEALPLANNER_FETCH_AHEAD=off` switches it off. `GET
/health/fetch-ahead` (public, for whoever runs the server; no app reads it) answers whether it is on, its hour, its
words a night, whether it runs now, and what its last run did: when it started and ended, how many words the foods came
to, and per store how many were due, fetched and failed and whether it stopped; never a word. What it costs and how to
watch it: `docs/deploy.md`, "Fetched ahead at night".

### Comparing a food's products (app)

"Compare products at the stores", at the top of the Shopping tab, opens "Compare products" (`#/shopping/compare`, issue
680). A word typed and searched (two letters or more) asks AH and Jumbo each on its own, and the products of the store
that answers first show while the other is still asked; a store that does not answer is named with "Try again", and one
answered from an older stored list says so with its age. The products are listed per 100 g (or 100 ml); "Per piece" is
offered when two or more listed products give the weight of a piece, and then one without it comes after them with its
values per 100 g, and says so. "Best mix" (issue 734, in place of issue 696's protein plus fibre per 100 g of 17 December
2026) sorts by what a product gives for its calories, highest first: per 100 kcal, 10 points at 20 g of protein plus 10
points at 15 g of fibre (score = 10 × protein per 100 kcal / 20 + 10 × fibre per 100 kcal / 15), without an upper limit, so a
yoghurt of 47 kcal and 9 g protein (9.6) comes before one of 70 kcal and 10 g (7.1). A ratio, it is the same per 100 g, per
100 ml and per piece. Fibre not on the label counts as none (and is shown as "–"); of two scores the same to one decimal the
one with fewer calories comes first; one whose calories are not known or 0 comes after those that can be scored. Each row
shows its score ("Score 9.6") under Best mix, and the line above the list says what 10 is. A product's sheet shows the same
score in every order, as its last line, and the side-by-side table has a "Score" row, last, whose highest (two the same to one decimal
are both) is green and heavier like the lowest price per kg or litre; a product without a score has no line on its sheet and "–" in
the table, and is never the best. The scan's alternatives open the same sheet and table. Every price shown to compare
products (a row, a product's sheet, the side-by-side table, the scan) has the price per kg beside it, or per litre for a pack
in millilitres, worked out from the pack (or so many pieces of a known weight); a pack of unknown size shows its price
alone. "Price" sorts by that price per kg or litre, one without a pack size last, and says per what; a product without
values is last in every order. The best number of each column among the products with values is green and heavier. Until two
are ticked, the bar at the bottom says what the plus and the green are for in two short sentences with the plus drawn in them,
two lines at most at twice the font on a phone of 411 dp (a screen reader hears it in full); two or three
ticked open "Side by side" (a fourth tick takes the place of the oldest); a product opened shows its values per 100 g and
per piece, and "Save to my foods" saves it as one of the account's foods with its values, pack, piece, barcode and the
product as its source (`ah:<id>`, `jumbo:<sku>`). A product that is one of the account's foods already, saved in an earlier
visit, from another word, by a scan or from a recipe (the server's `ingredientId`, issue 715), says "In your foods" from the
start, in the list and in its sheet, and is not offered to be saved again. A product's sheet also has "Open at AH" or
"Open at Jumbo" (issue 777), which opens the product's page at the store (in the browser or the store's app on Android, a new tab
in the web app); the address is made in the app from the store and the store's number (`https://www.ah.nl/producten/product/wi<id>`,
`https://www.jumbo.com/producten/product-<sku>`, which Jumbo sends on to the product's own page), and a product of a store the app
does not know has no link. The sheet is the scan in the shop's too. The
word, the stores, the order, per piece, the ticks and the open sheet stay over a re-created activity (back closes the sheet
first, also before the stores have answered again). A product on offer
shows the store's promotion text on its own line under its pack and price, in the list and in its sheet; the price stays the
regular one.

A product's sheet asks "Tried it?" with "Good", "Fine" and "Not again" (issue 681): a press gives that verdict, a press on
the one given takes it back, and it shows at once; when the server refuses, the verdict it has comes back and the failure
is said. The verdict is kept with the account, so it shows in every later comparison and on every device. A product
liked says "You liked it" on its row. One said "Not again" of is listed last, under "You did not like these", dimmed and
without a rank, in every order and per piece, and loses its tick; the ranks and the green best numbers count only the
products above that heading. "Fine" changes nothing in the list.

The list has two parts (issue 776). The products whose name holds every word of the search come first, in the order of the
chosen sort, ranked, and the green best numbers count among them alone; the products whose name lacks a word follow under
"Names without all your words", in the order of the chosen sort, without a rank, so that a near product with better values
does not stand above a product named what was searched. The server tells each product (`namesSearch`, decided for each
answer and never stored) with the reading of names the rules above use. Where no listed product holds the words, or the
server does not tell (an older one), there is one list as before, without the heading; the products said "Not again" of are
last either way, and only the others count for whether any name holds the words. The scan's alternatives keep their order.

From a recipe (issue 682), the search sheet of "Add ingredient" (and of "Another food") shows "Compare at AH and Jumbo"
under its results once a word of two letters or more is typed; "Compare" opens the comparison with that word, without
an amount typed before it ("200 g tortilla" asks "tortilla"), in place of the editor, whose draft waits. There a
product's sheet has "Use in the recipe", for a product with its calories per 100 g or 100 ml or one that is a food
already: the editor's amount sheet opens for it, in the amount typed in the search, and "Add to the recipe" adds the row.
Only then does the product become one of the account's foods, as a scanned store's product does; one that is a food
already ("In your foods") is that food, and no second one is made. Back from the comparison is the search sheet with its word; the comparison and the editor stay over a re-created activity.

From the shopping list (issue 683), every row of a food has "Compare" at its end (not an own item, a line linked to no
food, or a bought row no pick needs any more: the server keeps a product only for a food). It opens the comparison with the
word the night's fetch asks the stores for that food (the row's `compareWord`, usually its Dutch name), so that it is
answered from what is stored; the word can be changed in the search field. There a product's sheet has "To the shopping
list", for any product: it takes the product for the food (`PUT .../product/{ingredientId}`) and goes back to the list,
where the row then names the product in place of the food, with its store, its pack (`2 × 300 g` when the row takes more
than one) and what the row costs by it, under the product's store and without the week's offer. A product the stores no
longer list says "No longer sold, price as of" the day of its last price. The sheet a long press opens on such a
row (`shopping/AlwaysSheet.kt`) has "Clear the product" too, which makes it the plain food again. Taking and clearing need a connection. The comparison opened from a row has
the comparison's address; it and the row it came from stay over a re-created activity, and a reload in the browser opens
the comparison by itself. A row's deal of the week is now a line under the name, where the row's end has "Compare".
Opened by itself from "Compare products at the stores", a product's sheet has "To the shopping list" too (issue 709): with
no row of a food to put it on, it adds the product's name to this week's list as an own item, as one typed there, and goes
back to the list.

**Scanning in the shop** (issue 709, `docs/design/compare-products/Scan.dc.html`). "Scan", beside "Compare products at
the stores" on the Shopping tab, opens the camera the diary scans with (`#/shopping/scan`), with "Type the number instead";
closing it is the list again. A barcode read or typed opens "Alternatives": the scanned product on a dark green card with
its calories, protein and fibre per 100 g (or 100 ml), "To the shopping list" (an own item by its name, as above) and "Save
to my foods" (saved as the comparison saves a product, with the product as its source; "In your foods" when it is one of
the account's foods already); then "Products like it:" with the word the
server made from its name (`GET /api/products/scan`) and "Change", which lets another word be typed; the comparison's five
sorts; and the products of that word, asked of each store on its own as the comparison asks them, in two cards. "N better
for the calories than yours" (Best mix's score; or more protein, fewer calories, more fibre, a lower price per kg or litre,
by the sort) lists those that come before the scanned product in the comparison's order, best first, each with its
calories, protein and fibre and how much more or less it has ("98 less", "6.1 g more", "the same", "not known"), green where
that is better, and under Best mix its score and how much higher it is than the scanned one's, whose own score is on its card; "No better
than yours" lists the rest in one line each. A value the label does not give is never better, nor is a product without
values or one said "Not again" of (listed last as in the comparison). The scanned product itself is not listed again, by
its store's number or its barcode. A product opens its sheet as in the comparison, with "To the shopping list". A barcode
nobody knows says so and opens the word's field empty: nothing is searched until a word is typed, and the products are
then listed in the comparison's order without groups; a store that did not answer the scan is named with "Try again". The
barcode, the sort, the word and the open sheet stay over a re-created activity; back closes the sheet, then the word's
field, then the screen.

## Portion per meal

The profile keeps a portion range for the planner, which sized every meal within it: `Profile.minPortions` to
`maxPortions`, 0.75 to 1.5 servings unless set otherwise (the profile screen had "Portion per meal" from issue 227 until
issue 478). The planner is gone (issues 478 and 479), and nothing reads the range, the priority below, likes or "Never
use" any more; the server still checks and keeps them, for installed apps. A range runs from 0.25 to 3 servings in
quarter steps, the smallest no larger than the largest; anything else is a 400 (`PortionRange`). An app from before the
range saves a profile without its two fields; the server keeps the stored range then, rather than going back to the
defaults. Saving the profile from the app's screen sends them back as the server last answered them, so they stay as
they were stored (`ProfileScreenState.save`).

## What the app no longer has

The owner refocused the app on the diary, recipes on offer, the shopping list of the picks and progress (issue 480).
Since issue 478 the Android app and the web client no longer have:

| Gone | What took its place |
|---|---|
| The week plan, its planning screen, "Another recipe" and the automatic planner | The week's dinner picks on the Recipes tab ("Picks and recipes on offer") and under the diary's timeline |
| Meal prep: batches, leftovers, sides, toppings, standard meals, adjusting a cooked meal | Logging what was eaten in the diary, by the serving of a recipe or food by food |
| Foods in a slot of the plan, and the old log of food eaten outside the plan | The diary and its log-food screen ("The diary") |
| The pantry | Nothing yet: the shopping list of the picks has no stock |
| "Link ingredients" | A line is linked in the recipe editor; a product is made from its search |
| The Offers and Prices screens | The offers on the Recipes tab, a recipe's page and the shopping list; "Not this ingredient" on a recipe's page and its list in Settings |
| The dialog that generates a recipe | Writing one in the editor |
| Asking for an account, and the owner's requests in Settings | The owner adds people to the server's group (`docs/deploy.md`) |
| The notifications of what is due today (offers ending, plan next week, dinner, prepped food, account requests) | The update notice and the weigh-in reminder ("Android app", "Notifications") |

An address of a removed screen (`#/plan`, `#/pantry`, `#/offers`, `#/prices`, `#/mapping`, `#/register` and the like)
and a tab an older app saved open the diary. Since issue 479 the server no longer has the routes and tables of the plan,
its meal prep, the foods of a slot, the pantry and the stock, the old shopping list with its advice, toppings, standard
meals, the routines, recipe generation and registration (404); the README of release v0.1.15 (`git show
v0.1.15:README.md`) describes them. The routes the installed app v0.1.16 calls stay: the offers and prices, the
mappings and `/api/notifications`, which tells of the weigh-in alone (see "API compatibility"). The old log of food eaten
outside the plan (`/api/days`, `/api/log`) and the routes that set the rotation stayed for it too, until issue 772 found
that no app from v0.1.16 on calls them and removed them (404). Issue 518 removed
what they left behind: their types in `shared` (issue 733 the last three enums, which no app reads), and what the
database kept of them, a recipe's keeping days and standard-meal mark, an ingredient's keeping and the routines and
shopping advice of an account (database version 37). A recipe still knows whether it holds the old foods of a slot,
which keeps those out of the recipes.

## Fibre

Fibre counts next to protein (issue 223). The daily targets (`DailyTargets.fibreG`) suggest 14 g of fibre
per 1000 kcal of what keeps the weight (`TargetCalculator`), not of the lower target when losing it: the
Gezondheidsraad advises 3.0 to 3.5 g per MJ of the energy requirement (Voedingsnormen 2026, as the
Voedingscentrum gives it), and 14 g per 1000 kcal is 3.35 g per MJ. The profile can set its own target
(`Profile.fibreOverrideG`, 10 to 100 g). A recipe's fibre is its ingredients' per serving (their own values or their NEVO
food's); one without a fibre value counts as none. An entry typed in the diary has the fibre typed, if any (issue 465),
and one typed in an app from before the diary none; a food logged from the catalogue has its own, stored with its entry (issue 362). The
day's fibre (`DiaryDay.eaten.fibreG`) is its entries'.

`Profile.priority` (Balanced, Protein, Fibre or Price) told the planner which part of a meal's score to raise; it is
stored and read by nothing since the planner went (issue 479). An app from before the priority and the fibre target
saves a profile without them; the server keeps the stored ones, as it does the portion range. A newer app sends
`"fibreOverrideG": null` to take its own target away.

## Food eaten outside the plan

What was eaten is logged from the diary, the app's first tab (see "The diary"): "Log food" opens the log-food
screen (see "Logging food" below) for the day shown. A food of the catalogue, an ingredient or a product, is logged in an amount
of one of its units, starting in the unit it was last picked or saved in. An entry's amount, time and removal are changed in the
diary (see "The diary").

How a logged food counts:

- The server counts it from the food's values when it is logged (its label's values, or else its NEVO food's), and keeps the kcal, protein, carbs, fat and fibre it found with the entry. A value the food does
  not have is kept as unknown, not as 0 (issue 465). The day counts those in what was eaten (a typed entry has the fibre
  typed in the diary); an unknown value counts as nothing. A food that counts as nothing
  (no values, or an amount it cannot weigh) has no numbers and says "not counted".
- The numbers stay what they were: a product's values changed later do not reach a day logged before, so a day that is
  over keeps its totals. Changing the amount (or unit, or food) counts it again from the values of that moment. Saved in
  the amount and unit it has, it is not counted again: the app sends nothing, and the server leaves an unchanged amount
  and unit as they were, whoever sends it. Opened after its food's values changed, the screen shows what the entry
  counted and says that the values have changed since and that another amount counts by the values of now; the numbers
  it shows for another amount are those.
- A food gone from the catalogue leaves its entries as they were, with its name, amount and numbers: they can no longer
  be counted again (409), and a tap opens the typed dialog, which says so, to type its numbers over or remove it. Typed
  over, an entry is a typed one.
- A logged food is not on the shopping list.
- Its unit counts as the one last picked for that food, as in a recipe.

The log is `foodLog`; a food's columns (version 29 of the database, `28.sqm`) hold the ingredient (`ON DELETE SET NULL`),
its name, amount and unit as picked, its fibre, whether it counted, and when it was picked. The server writes a food's
description in English from the food and amount ("2 bar Protein bar", "1 piece Banana", "150 g Rice"); the app words it
itself from `DiaryEntry.food` (`LoggedFood`: its ingredient, null once gone, name, amount, unit and whether it counted),
which is null for a typed entry.

A food is logged, counted again and typed over through the diary's routes ("The diary"): 404 for an entry or an
ingredient not in the account; 400 for an amount of 0 or less, one above 5000 g or a unit the food does not have; 409 for
counting again an entry whose food is gone, or a typed one. The log's routes of before the diary (`GET /api/days/{date}`,
`POST /api/log`, `POST /api/log/foods`, `PUT /api/log/{id}`, `PUT /api/log/{id}/food`, `DELETE /api/log/{id}`), which
no app from v0.1.16 on calls, went in issue 772 (404).

## The diary

The log is read and written as a diary too (issue 465), the home of the redesigned app: every entry has a time of day,
what is logged in one request is one group, and a day counts kcal, protein, carbs, fat and fibre against the targets.

- An entry is logged at the time asked (`HH:mm`, the household's time), or else at the time it is logged, in Amsterdam
  as `serverTime()` gives it. Entries from before the diary have no time and no group.
- A group is what one request logged: the foods of `POST /api/diary/foods`, or one typed entry, or a combo (below), or a
  serving of a recipe ("Picks and recipes on offer"). It is a row of its own (`foodLogGroup`), which has the combo's or
  the recipe's name when it was logged from one (`DiaryGroup.name`, null otherwise). An entry whose time is changed
  leaves its group for one of its own, without a name, so a group is always at one time; alone in its group, the group
  moves with it. A group goes with its last entry.
- A number not known stays null in the entry (a food without that value, a typed entry without it) and adds nothing to the
  day's totals. The diary's day counts the log alone; a serving of a recipe eaten is an entry
  of the log ("Picks and recipes on offer").
- The profile's `carbsOverrideG` and `fatOverrideG` (20 to 800 g and 10 to 300 g) are the targets' `carbsG` and `fatG`.
  Nothing suggests them yet, so they are empty until set by hand; an app that does not send them keeps them, as the fibre
  target, and a `null` sent takes one away. `Profile` leaves them out when null, so an app whose profile screen does not
  show them yet saves the body it saved before and keeps them.

The app's first tab, "Diary" (`tracking/DiaryScreen.kt`, issue 466), is drawn from `docs/design/redesign/Main.dc.html`: the day's
name ("Today", or the day's date) and a strip of the week's days, each with a bar of its kcal against the target (the other six days are
asked for behind the shown one; one that cannot be had has an empty bar), a ring with the kcal left (the target minus the kcal eaten;
how much over, in the error colour, once over), bars for protein, fibre, carbs and fat against their targets (empty while a target
is not set), and the day's entries on a timeline by time of day, a card for each group with its kcal and protein. An unnamed
group says how many foods it holds. Entries from before the diary have no time: they are in one card above the timeline. "Log
food" floats above the bottom bar. A day without a profile shows what was eaten and no targets.

An entry and a meal are changed from where they are (issue 524, drawn from `docs/design/log-ux/Entry.dc.html`;
`tracking/DiaryEntryMeal.kt`):

- A tap on an entry of a food opens the amount sheet of Log food over it, its amount selected, "Logged on" its day:
  a number typed and "Save" change it, three actions. "Remove" removes it at once; "Move, copy" asks the day (the platform's
  date picker) and then the time, and moves it there or copies it as a food of its own. A food of the account's own also has
  "Edit food" under its name (issue 501). The account's foods are asked for when the first entry is pressed, not with the
  day; an entry whose food the list does not have (made since on Log food) asks for them once more. A typed entry, or one
  whose food is gone, opens "Change entry" as before: its time, Save and Remove.
- The three dots of a meal's card open its menu: "Log again now" (today, at the time it is), "Copy to tomorrow" (the day after
  the one shown, at the meal's time), "Copy to another day" (the day and time asked as above), "Save as a combo" and "Remove the
  meal". A copy has the same foods in the same amounts and numbers; a serving of a pick is copied without counting against it.
- Each of these, apart from a changed amount, shows the bar with "Undo" for five seconds, which puts the diary back as it was:
  a removal comes back with the same entries, ids and meal, a copy is removed again, a moved entry returns to its meal and a
  saved combo is deleted. The bar stays its five seconds whatever day is shown meanwhile (the day a move or a copy went to is
  the natural next press), and "Undo" works from there, leaving the day shown as it is. An answer that comes after another
  day was opened still shows its bar.

Under the timeline the diary lists the week's dinner picks that still have a serving to eat (`GET /api/picks/{weekStart}`, issue 473;
`tracking/DiaryPicks.kt`): each with its kcal, protein and fibre per serving, the kcal the shown day would have left after one serving
(or how much over, in the same green) and what the week's offers save on it. "Log" puts one serving on the shown day, now
(`POST /api/diary/picks`): it appears on the timeline as a group named after the recipe, the ring moves, and a pick with no serving
left leaves the list. The pick's text opens its recipe and "Pick more" the Recipes tab. A week without picks, or with every pick eaten,
says so instead of listing; picks that cannot be loaded leave the block out.

The bottom bar has four tabs: Diary, Recipes, Shopping and Progress, each with its title at the same height. The Plan is
gone (see "What the app no longer has"): a `#/plan` address and a tab saved by an older app open the diary.

Routes, each answering the `DiaryDay` (the date, the targets, `untimed` entries, the `groups` by time with their entries,
and the totals `eaten`):

- `GET /api/diary/{date}`.
- `POST /api/diary/foods` with `{"date": "2026-11-18", "time": "12:30", "foods": [{"ingredientId": 7, "amount": 2,
  "unit": "bar"}]}` (201): every food counted from its values now ("Food eaten outside the plan"), or none of them
  logged; 1 to 50 foods.
- `POST /api/diary/typed` with `{"date": "2026-11-18", "time": "10:00", "entry": {"description": "Yoghurt", "kcal": 150,
  "proteinG": 10, "carbsG": 12}}` (201): kcal is needed; protein, carbs, fat and fibre are left out when not known.
- `PUT /api/diary/entries/{id}/time` with `{"time": "07:30"}`; `PUT /api/diary/entries/{id}/food` with a food in an
  amount, counted again (the food, amount and unit it has already change nothing); `PUT /api/diary/entries/{id}/typed`
  with an `entry` as above, which types any entry over; `DELETE /api/diary/entries/{id}`.
- `PUT /api/diary/entries/{id}/place` with `{"date", "time", "groupId"}` moves an entry: into the group named when it is the
  account's at that day and time, else with its group when it was alone in it, else into a new group; without a `time` it has
  none and is in no group, as an entry from before the diary. It answers the day moved to.
- `POST /api/diary/groups/{id}/copy` and `POST /api/diary/entries/{id}/copy` with `{"date", "time"}` (201) copy a meal or an
  entry as a new group, answering `DiaryCopied`: the day copied to and the ids of the new entries.
- `POST /api/diary/remove` with `{"date", "entryIds"}` removes up to 200 entries (ids that are not the account's are left
  alone) and answers `DiaryRemoved`: the day asked for, the ids removed and an `undoKey`. The server keeps what it removed in
  memory for five minutes under that key (`tracking/RemovedEntries.kt`): random, made by the server, no id of a row.
  `POST /api/diary/restore` with `{"key"}` puts exactly that back, with the same ids, group and numbers, for the account that
  removed it and once, and answers the day it is on. A key that is unknown, another account's, used or too old answers 404 and
  writes nothing; an entry whose id was taken meanwhile, 409, and the key stays for another try (it is used up only by a
  restore that wrote, and two at the same moment write once). The client never says what is written. A restart of the server
  forgets the keys, as an Undo too late. These are what Undo calls (`tracking/DiaryChanges.kt`).

- `GET /api/diary/week/{date}` (issue 477) answers a `DiaryWeek`: the seven days, Monday to Sunday, of the week that holds
  the date, each with its `eaten` totals and how many `entries` it has, and the targets. The Progress tab reads its week
  of kcal bars and the averages from it in one request; a day without entries is told from one that adds up to zero.

404 for an entry or ingredient not in the account, 400 for a date, time or number that cannot be, 409 as for the log.

The log was rebuilt for this (version 30 of the database, `29.sqm`): `time`, `groupId`, `carbsG` and `fatG` were added,
and `kcal` and `proteinG` may be NULL. Every entry kept its id and everything it had; the log's AUTOINCREMENT counter is
carried over, so an id once removed is not given again. `DiaryRealDataTest` checks this on a copy of a real database:
`DIARY_DB=/path/to/mealplanner.db ./gradlew :server:test --tests '*DiaryRealDataTest*' -i` (the file is copied, not opened).

### The suggested calorie target

The Progress tab suggests another calorie target from what was measured (issue 800, `TargetAdvice` in `shared`). It never
assumes that the target was eaten.

- It looks at the last two weeks up to yesterday, and at three or four when the ones before were tracked as well as the last two
  must be (below), without a pause of more than three days. The card names the weeks it is about.
- Only full days count: those with at least half of the calories the profile's formula says keep the weight. An entry without
  known calories adds nothing to its day, as in the diary's totals. A day logged by half counts as the average of the full
  days up to a week from it, and today does not count.
- What the body uses a day follows from what was eaten and the weighings of those same days, this morning's among them (it shows
  what yesterday did), at 7700 kcal for a kg. What was eaten up to a weighing is taken out of it, as the weight it would have
  added; what is left goes down in a straight line, by what the body uses. So eating less than before is not taken for using
  less, and older weeks steady the answer against the water in the body. The use is what was eaten a day plus 1100 kcal for
  each kg lost a week. That minus the goal is the target that fits, in whole fifties.
- How far off the use may be is worked out too: two standard errors, by how much the weighings jump around that line (at least
  0.2 kg, as a few can lie on it by chance) and by the days not logged. Another target is suggested only when it differs by more
  than that. With a weight that jumps by 0.3 to 1 kg from day to day, fewer than one in ten people whose target is right see a
  suggestion on a given day, also when they ate more until two weeks before, and most of those whose target is 350 kcal off see
  the right one within four weeks (`TargetAdviceSimulationTest` simulates it). When the use itself changes the answer runs up to two weeks
  behind. When a change worth making may be hidden in the margin, the card says how far off the use can be and to keep the
  target for now, but never for a target under the minimum (below).
- A suggestion changes the target in use by 100 to 250 kcal (but for the way up to the minimum, below), never goes past the
  target that fits and never below the minimum (1500 kcal for a man, 1200 for a woman). A lower one is also no more than 250 kcal below what was eaten in the last
  two weeks, as who ate well over the target is not helped by a lower one.
- The minimum comes first: the card never says to keep a target of one's own under it. Once enough is logged and weighed
  (below) it suggests the minimum at once, however small the change (1450 to 1500) or large (more than 250 kcal), however
  unsure the measurement, and also when the target is new. It says that the minimum is the lowest the app advises. It adds
  that this fits the goal better only when a higher target is suggested with the usual certainty and what fits the goal is
  nearer to the minimum than to the target in use. A sure measurement may put a higher target than the minimum within a
  step of 250 kcal; then that step is suggested.
- After the target in use has moved, up or down, no other one is suggested until 7 full days were logged after that day
  (today never counts), so that accepting a step does not bring the next one from the same weeks. It never takes more than
  two weeks, as the advice itself needs 10 full days of the last 14. Only the way up to the minimum does not wait. A target
  of which it is not known when it moved does not wait either. The target is new after any save of the profile that moves it
  (goal, activity, height, weight, age or sex, a target of one's own set, changed or removed, and the first profile); a
  weighing that nudges the formula's target does not make it new.
- A suggestion that is only a step says the target that fits and why the step is no bigger: the 250 kcal a change can be,
  or what was eaten. What was eaten in the last two weeks is one figure, in the step and on the card: a day not logged in
  full counts as the days around it. A target that waits says why: it is new and the diary does not show it yet, or, for a
  lower one, more was eaten than it (for a new target: the days since were eaten more than 150 kcal over it). When the goal asks for
  less than the minimum the card says that the minimum is the lowest there is, and without a profile that one is needed. It
  is never more than three sentences.
- It takes 10 full days and 7 weighings that reach from the first to the last days of the two weeks. The last full day and the last
  weighing are at most three days old, so a suggestion goes away when either stops. Otherwise the card says what is missing.

`GET /api/weights` answers it: `suggestion`, `lossKgPerWeek` (the last two weeks of weighings alone) and `basis`
(`TargetBasis`: the full days and how many it takes, from how many kcal a day is full, over how many weeks it measured, what was
eaten, lost and used in them, how far off that may be and whether it is too unsure, whether food or weighings are missing,
why another target waits (`wait`) and the minimum when that stops it (`minimumKcal`)). A `suggestion` that is a step has the
target that fits (`fittingKcal`) and, when what was eaten holds it back, that (`eatenLatelyKcal`). A target under the
minimum gets `toMinimum` (the same shape, its `suggestedKcal` the minimum, without `fittingKcal`) whenever it cannot be said
to fit the goal better; it goes before `suggestion`. It is a field of its own because apps up to v0.1.25 say "fits your goal
better" to any such `suggestion`: they get one only as before, a change of at least 100 kcal that is sure enough, and
otherwise still say to keep their target. `profileMissing` says that there is no profile. `?today=` is the
app's own day, also on `PUT` and `DELETE /api/weights/{date}`; without it the server's counts. `actualKgPerWeek` is for apps up to
v0.1.24, which say "the trend matches your goal, keep the target" to a rate without a suggestion: they get the rate only with a
suggestion or when the weight is on the goal and that is sure enough, and otherwise say that the advice comes later.

### The scanner

Beside "Log food" on the diary, a round button with a barcode and no word (its spoken name is "Scan a barcode") opens the
scanner in one press (`tracking/ScannerScreen.kt`, `ScannerState.kt`, issue 523), drawn from `docs/design/log-ux/Scan.dc.html`.
It is there where the phone has a camera; the browser has none and logs a product through "Log food". "Scan" on Log food
opens the same scanner (see "Logging food"). The camera's part (the controls at the top, the frame, the line under it and "Type the number
instead") is `ingredients/ScanCamera.kt`, which the recipe editor's scan of a pack draws too (issue 640).

- The scanner is drawn over the whole app, dark whatever the theme: close, "Logs on Wed 9 Dec at 16:00" (the day the diary
  shows, at the time it was opened) and the torch where the camera has one; the camera's picture in the aiming frame, a line
  under it, and "Type the number instead", which asks for the digits under the barcode and looks them up as a reading is.
  The camera is asked for on the first press, here; refused or not there, the line says so and the number can still be typed.
- A barcode is asked of the server (`GET /api/diary/barcode/{code}`). A product the account has opens a sheet over the camera:
  "Found in your foods", its name, how often it was logged and the amount of last time (for a food never logged: one piece where its weight is known, else one of its first portion); less and more (one of a portion, 5 g of
  grams), the kcal, what it weighs and its protein; its units (its first portion, grams, its other portions). Back closes the sheet.
- "Log at 16:00" logs it with the foods waiting as one group (`POST /api/diary/usual`) and returns to the diary, whose bar
  names what was logged with "Undo" for five seconds. "Add, scan next" puts it with the foods waiting, shown at the bottom
  with "Log at 16:00", and reads the next barcode (the same one only after three seconds, while the pack is taken away); a
  food scanned again is one food, its amounts added up.
- A barcode the account has no food of opens Log food with the foods waiting picked, in the new-food form for that barcode,
  which looks it up at the stores as before. Closing the scanner with foods waiting opens Log food with them picked;
  without, it returns to the diary.
- A food saved in the new-food form keeps the barcode in its field (`IngredientInput.barcode`), so that the next scan finds
  it without asking a store. When a scan of that barcode finds another of the account's foods, saving asks first (see "The
  new-food form").

### Logging food

"Log food" on the diary opens a screen of its own (`tracking/LogFoodScreen.kt`, `LogFoodState.kt`, issue 468), drawn from
`docs/design/redesign/Add.dc.html` with the changes of `docs/design/log-ux/Search.dc.html` (issue 521), for the day the diary shows:

- It opens with the search focused and the keyboard up; after a food is added, by its plus or from the amount sheet, the search
  is empty and focused again, for the next one. Cancel on the sheet leaves the focus alone: giving it back would scroll the
  list up to the search under the next press.
- The header says the day logged on above the time (`Wed 18 Nov`; without the weekday where the title would not keep its line).
  The time starts at the time of day now and moves an hour at a time: the whole hour before or after (from 16:20 to
  16:00, then 15:00), round midnight.
- A search over the account's foods and products, the NEVO foods and my recipes, from two letters. A NEVO food that is picked
  becomes an ingredient of the account first, as in a recipe. The searches read a food's Dutch name, its English name and
  NEVO's synonym (and the account's own name for it), without regard to case or accents ("entrecôte" finds "Runderentrecote
  rauw", "creme fraiche" finds "Crème fraîche"), and so do the titles of my recipes. A row is named in the app's language;
  when that name does not hold what was typed, the name the food was found by (its other language's name or its synonym) is
  the first thing on the row's second line, also in the recipe editor's ingredient search (issue 775).
- The lists Recent (the foods logged lately, in the amount last used), Combos and Recipes (one serving of each of my recipes,
  ranked as on the Recipes tab). Each row has its kcal, and a plus that picks it; a pick can come from any list.
- The first list starts with "Usual around 16:00" (issue 527), in a card of its own: the foods and combos that are usual around
  the hour logged at, by the rule of the diary (`GET /api/diary/usual` asked for the day and the hour of the header, so the
  list changes with the hour). A usual food is in the amount of last time and shows only there, not again below; a combo is
  the account's combo of that name, and one that is gone is left out. The foods logged lately follow by when they were last
  logged. With nothing usual around the hour there is no section, and the other lists and the search have none.
- A picked food starts in the amount it was logged in last (one never logged in the amount it starts in in a recipe). The
  amount sheet opens at the unit and amount the account last logged of that food, however long ago (issue 764), and only
  the first time at one piece where a piece's weight is known, else as before; when that unit is gone from the food (a portion
  removed) it opens as for the first time. The recipe editor's sheet is unchanged. A tap on a
  food's name opens the amount sheet (`tracking/AmountSheet.kt`, `AmountSheetState.kt`): the amount it shows, selected so that
  the first key replaces it, typed on the sheet's own number keys; grams (millilitres for a drink), the food's portion and a
  piece where its weight is known (issue 755: a pack of wraps saved with its piece is logged as "2 pieces"), where choosing one puts in its usual amount (what the amount weighs, or one portion); the kcal of the amount.
  "Add to the meal" picks it in that amount; "Log at 16:00" logs it with what was picked before and goes back to the diary.
  Both stay off at 0 and above what a food may weigh (`MealFoodInput.MAX_GRAMS`, 5000 g, which the server refuses). The sheet
  and its dimming are drawn over the whole app, the bottom bar too (`ui/Overlay.kt`).
  A food counted in a portion can so be logged in grams: the log keeps the amount and unit it was logged in.
- "Log at 16:00" logs what is picked: the foods together as one group, and each combo and each recipe as the group of its own
  that the server makes of it, all at the time shown. What went through is no longer picked, so that a failure and a second try
  do not log it twice. It returns to the diary with the bar "Logged <name> · <kcal> kcal" and "Undo" for five seconds, the name
  being the food's, combo's or recipe's when it was one and "N foods" otherwise. "Undo" removes exactly the entries this log
  added, also when it was several foods, and nothing logged before, also when the day has a meal at that time already: the
  routes that log (`POST /api/diary/foods`, `/combos`, `/recipes`, `/picks`) answer the day with `addedEntryIds`, the ids of
  the entries that one call inserted (a new optional field of `DiaryDay`, empty in every other answer). Against a server
  from before it, which answers none, the log shows no bar.
  The same holds for "Log at" on an amount sheet and for "Save and log".
- "Save what is picked below as a new combo" on the Combos list asks for a name and saves the picked foods as a combo, which is
  picked in their place.
- "Scan" opens the scanner (see "The scanner") in one press where the phone has a camera, with the foods picked on Log food
  waiting in it and the combos and recipes picked counted with them. A product the account has opens its sheet; "Log at" there
  logs it with everything picked here, as "Log at" below does; closing the scanner comes back with the foods waiting picked; a
  barcode the account has no food of goes on to the new-food form, which looks it up. Without a camera, and in the browser,
  "Scan" opens the form, where the barcode is typed. "Type" opens the new-food form (see "The new-food form" below); a
  food saved there comes back picked, as one portion of it when it has one, or in its amount sheet by "Save and log". "Photo" is offered where the phone has a camera.

### The new-food form

A food the app does not know is added in one short form (`ingredients/NewFoodScreen.kt`, `NewFoodState.kt`, issue 469), drawn from
`docs/design/redesign/Label.dc.html`: a name, six values per 100 g (kcal, protein, fibre, carbs, sugar, fat) and one portion with
its name and weight. Under the portion it says what one portion counts, as the values are typed (kcal, protein and carbs to a
whole number, fat and fibre to a tenth; a dash for what is unknown). It makes the same product as the product form does (the
saturated fat and salt a barcode gives are kept, though the form does not show them), so it is a unit in recipes and the log by its
portion.

- The source is chosen above the form: "Barcode", "Photo" or "Typed". The browser has no photo, so it offers two.
- Photo (issue 470, Android on a phone with a camera): "Take a photo" opens the camera on the nutrition table; the table is read
  on the phone (Tesseract with Dutch and English language data, see `docs/data-sources.md`): nothing is sent, and the photo is not
  kept. The values read (energy, fat, saturated fat, carbs, sugar, fibre, protein, salt; per 100 g or per 100 ml) fill the form
  and show as a table with "N of 8 values"; one read with doubt has the outline of "check this"; one not read stays empty, never
  zero. A table with no stated basis asks for the choice. A reading that finds nothing says so and leaves the form as it was.
  "Another photo" takes away what the last photo filled in and keeps what was typed. Saturated fat and salt are saved though not
  shown (when read with doubt they are left unknown). Tesseract, Tesseract4Android and the tessdata files are Apache 2.0.
- The barcode field's text goes with a new food from every tab, looked up or not: a valid one (8 to 14 digits) is saved with it, one that is not says "A barcode has 8 to 14 digits." on the tab in view and keeps Save off until it is fixed or cleared.
- Barcode: the digits are typed and "Look up" asks the server, which asks AH, then Open Food Facts, then Jumbo (see "Looking a product up");
  in the Android app on a phone with a camera "Scan barcode" reads them with the camera (see "Scanning a barcode"). What is found
  fills the form, with the pack as the portion unless one was typed, and under it one piece ("piece = 29 g") where the store
  counts the pack's pieces and gives its weight (issue 755; see "Looking a product up"), saved as the food's weight per piece
  and left out when its field is emptied; a barcode no source knows says so ("AH, Jumbo and Open Food
  Facts have no values for this barcode") and offers "Type the label". The values a source gave in a form that cannot be read stay empty and have the outline of "check this" with a line
  naming them, until each is typed over. Values without a stated basis wait for a choice of per 100 g or per 100 ml; for a drink
  typed by hand, "Per 100 ml instead" next to the heading changes the basis, and the portion's weight to millilitres.
- Only the energy is needed, besides the name; a value left empty is unknown, not zero. A portion left empty is no portion: both
  buttons save the food without one. A name another ingredient has is refused, as the server would.
- "Save only" saves the food and goes back to the list with it picked. "Save and log" (issue 525) saves it and opens its amount
  sheet over Log food (the one a food of the search opens, above), at one piece where the food has a weight per piece, else with one portion selected where it has one, else 100 g
  (100 ml for a drink). "Log at" there logs it, with anything picked before, at the time chosen on Log food and goes back to the
  diary; "Add to the meal" picks it; Cancel leaves the food saved and nothing picked. The same holds whether the food was typed,
  read from a barcode or from a photo of the label, and when the form was opened from the scanner. A failure to save is said on
  the form and saving can be tried again; one to log leaves the food saved and picked.
- A barcode is the account's barcode of one food at a time. Before a new food with a barcode is made, both buttons ask the
  server which of the account's foods has it (`GET /api/diary/barcode/…?ownOnly=true`, the scanner's question without the
  stores: one request answered from the account's foods alone, so a save waits for no store). When one does (issue 621), nothing is
  saved yet and a dialog asks "Barcode already in use": "This barcode already belongs to your food “…”.", with three answers
  stacked: "Move it to the new food" saves the new food with it, which the other food then loses, and goes on as the button
  pressed would have; "Open that food" closes the form without saving (what was typed is gone) and opens that food's edit
  form ("Edit food", below), from which saving or leaving comes back to Log food with what was picked still picked; "Keep
  editing" (or back) returns to the form unchanged.
  When the question cannot be asked (no connection, the server fails), nothing is saved and the failure is said as a failed
  save: a barcode is never moved unasked.

#### Edit food

A food of the account that has values of its own (one made in the new-food form or the product form) can be corrected (issue 501),
from two places: the small pencil on its row in the log-food screen ("Edit food <name>"), in the lists and in the search, and the
"Edit food" line in the sheet that opens on a diary entry of that food. Both open the new-food form on that food: titled "Edit
food", filled in with its name, values per 100 g or 100 ml and portion, without the source control (the values are there), with one
button, "Save changes", which saves to the same food (`PUT /api/ingredients/{id}`) and goes back. A food of the shared catalogue
(NEVO), or an ingredient that is counted by one, has no "Edit food". The form shows the first portion; the others a food has are
saved as they were, and the first one cannot be emptied away. The rows of the log-food screen and the diary's sheet show the new
name and values at once. What the diary counted when the food was logged does not change: an entry keeps its numbers, and only
the next log counts by the new values.

### Combos and recent foods

A combo (issue 467) is the account's own named set of foods, each in an amount of one of its units, such as a snack of
two or three foods saved once and logged in one go.

- A combo is made by hand, or from a group of the day: its foods in their amounts and units, in the order logged. A typed
  entry, or a food gone from the catalogue, is no food a combo can hold and is left out; a group with nothing else is a
  409. Each food is checked as a food logged is (the account's, a positive amount of one of its units), and a combo has 1
  to 50 foods.
- Logged at a time, its foods are one group of the day that carries the combo's name, each counted from the food's values
  at that moment, as `POST /api/diary/foods` counts them. The entries are copies: the group keeps its name and numbers when
  the combo is changed, renamed or deleted later.
- A food deleted from the catalogue stays in the combo with the name it had when it was put in, and no `ingredientId`,
  which is how the combo says it is gone. Logging the combo logs the rest; with none left it is a 409. Renaming keeps the
  gone food; changing the combo's foods replaces them with those sent, so a gone food, which cannot be sent, leaves it.
  While the food is there, the combo shows its name now.
- Recent foods are the 20 foods logged most recently (logged, or their amount changed in the log), newest first, each
  once, in the amount and unit used last, by the food's name now; a food gone from the catalogue is not among them. The
  app takes them from all the foods logged (`logged-foods`), so that a food logged before those 20 still starts at its
  amount of last time; from a server without that route, from `recent-foods`.

Routes:

- `GET /api/combos`: the account's `Combo`s by name, each with its `foods` (`ComboFood`: `ingredientId`, null once gone,
  `name`, `amount` and `unit`).
- `POST /api/combos` with `{"name": "Snack", "foods": [{"ingredientId": 7, "amount": 1, "unit": "bar"}]}` (201) and `PUT
  /api/combos/{id}` with the same body to change its name and foods; `PUT /api/combos/{id}/name` with `{"name": "Evening
  snack"}`; `POST /api/combos/from-group` with `{"groupId": 12, "name": "Breakfast"}` (201); each answers the `Combo`.
  `DELETE /api/combos/{id}` (204).
- `POST /api/diary/combos` with `{"date": "2026-11-18", "time": "15:30", "comboId": 3}` (201) logs it and answers the
  `DiaryDay`; without a time it is logged at the time it is logged, as above.
- `GET /api/diary/logged-foods` (issue 764): a list of `RecentFood` (`ingredientId`, `name`, `amount`, `unit`), every food
  the account logged and still has, each once, newest first, in the amount and unit used last however long ago. Log food
  loads it once: its amount sheets start there, and its first 20 are the Recent list. A server from before it reads
  `logged-foods` as a day and answers 400 (or 404): the app then asks `recent-foods` as before, and only that for the rest
  of the session.
- `GET /api/diary/recent-foods`: the first 20 of `logged-foods`, which apps before issue 764 ask.
- `GET /api/foods/used-lately` (issue 639): a list of `UsedFood` (`ingredientId`, `name`), at most ten, for the recipe
  editor's search before a word is typed: the foods of the lines of my recipes saved with a food of their own, the recipe saved
  last first and in the order of its lines, then the foods logged lately (as `recent-foods`); each once.
- `GET /api/diary/usual?date=2026-11-18&time=16:20` (issue 522) answers `UsualAround`: the `hour` asked for, rounded down
  (`16:00`), and at most three foods or combos the account usually logs around it, for the diary's "Usual around 16:00". A
  food is usual around an hour when it was logged within two hours of it (round the clock) on at least three different days of
  the 30 ending on `date`; a combo is the foods of one group that carries its name and counts as one, known by that name, not
  as its foods. The one logged on most days comes first, the latest logged decides a tie. Each carries its `items` as last time
  (the food and amount of its last entry; for a combo the foods of its last group) and their `kcal` as counted then. Typed
  entries, servings of recipes and foods gone from the catalogue are none of it. 400 without `date` or `time`.
- `POST /api/diary/usual` with `{"date": "2026-11-18", "time": "16:20", "name": "Afternoon snack", "foods": [{"ingredientId":
  7, "amount": 2, "unit": "bar"}]}` (201) logs the `foods` as `POST /api/diary/foods` does, as one group that carries `name`
  when there is one (a combo's), and answers a `UsualLogged`: the `day` as it is then and the `entryIds` this request created.

- `GET /api/diary/barcode/{8 to 14 digits}` (issue 523) answers a `ScannedFood`: the account's own `food` of the barcode
  with how many entries it has (`timesLogged`) and the `lastAmount` and `lastUnit` it was logged in last, or `{}` (no food)
  when the account has none. The account's foods are asked first, and never another account's: a food saved with the
  barcode (the table `ingredientBarcode`, version 33 of the database, `32.sqm`), else one whose label Open Food Facts gave
  for it (`off:<barcode>`). Only then AH, for a food saved from AH before its barcode was kept: AH tells the product's id,
  which that food's label names (`ah:<id>`). Jumbo is not asked, so a food saved from a Jumbo product without a barcode
  (`jumbo:<sku>` alone, issue 720) is not found by a scan. A barcode is read as the lookup reads it (a 12-digit UPC-A is its EAN-13).
  With `?ownOnly=true` (issue 621, the new-food form's question before saving a barcode) only the account's foods are asked,
  never a store, so a food known only by AH's id is not found; without it, as above.
  `POST /api/ingredients` and `PUT /api/ingredients/{id}` take an optional `barcode`, which becomes that food's barcode in
  the account, whichever food had it before; 400 for one that is not 8 to 14 digits.

404 for a combo, group or ingredient not in the account, 400 for a name that is blank or a food that cannot be logged.

The combos are `combo` and `comboFood`, and a group's name `foodLogGroup.name` (version 31 of the database, `30.sqm`). The
migration adds the column and the two tables and changes no row: every group there was has no name.

## Picks and recipes on offer

The week's dinners are picked without a day, which is decided when they are eaten (issue 471, decided by the owner on 9
December 2026); my recipes are ranked by what this week's offers save on them.

- A week is named by its Monday (ISO date); any other date is a 400. Any week can be picked for, past ones too.
- A pick is one of my recipes with a number of servings (1 to 50) for a week. A recipe is picked once a week: picking it
  again changes its servings. Another account's recipe is a 404, one only in the bank or without a number of servings a
  409. A pick goes with its recipe when the recipe is deleted; putting the recipe back in the bank leaves the pick.
- A serving of a recipe, of a pick or of one of my recipes without one, is logged as eaten at a date and time (or the time
  it is logged): one typed entry, "1 serving Stew", in a group of its own named after the recipe, with the five numbers a
  serving of the recipe has then, which it keeps whatever the recipe does later. A line that cannot be counted (an
  ingredient without nutrition, one not linked) counts for nothing, as on the recipe's own page; a recipe with no amounts
  at all logs its numbers as unknown.
- The entry of a pick's serving points at the pick (`foodLog.pickId`): the pick has a serving fewer still to eat
  (`servingsLeft`) until the entry is removed from the diary. Every serving eaten, logging another is a 409; a pick with
  fewer servings than were eaten has none left. Unpicked, or gone with its recipe, what was logged stays in the diary.
- A serving's cost is that of the recipe's page, with the offers of the week at the account's stores, and its saving what
  those offers take off it; the offers it uses are the best one per ingredient, each with what it alone saves (`WeekOffers` in `recipes`). Offers the account said are not its ingredient
  count for nothing.
- The ranking holds my recipes that are meals with a number of servings, ordered by saving, protein or fibre per serving,
  the most first, then by title; one whose number is not known comes last.

Routes:

- `GET /api/picks/{weekStart}`: the `WeekPicks`, each `RecipePick` with `servings`, `servingsEaten`, `servingsLeft` and its
  `recipe` (`RecipeServing`: the five numbers per serving, `nutritionComplete`, `costPerServing`, `savingPerServing` and
  its `offers`, each `RecipeOffer` with the ingredient, store, product, deal and saving), in the order picked.
- `PUT /api/picks/{weekStart}/{recipeId}` with `{"servings": 2}` picks the recipe or changes its servings; `DELETE
  /api/picks/{weekStart}/{recipeId}` unpicks it (404 when it is not picked). Both answer the `WeekPicks`.
- `POST /api/diary/picks` with `{"date": "2026-11-18", "time": "19:00", "pickId": 3}` and `POST /api/diary/recipes` with
  `{"date": "2026-11-18", "time": "19:00", "recipeId": 12}` (201) log a serving and answer the `DiaryDay`.
- `GET /api/recipes/ranked?week=2026-11-16&order=PROTEIN&stores=AH,LIDL`: the `RankedRecipes`, a `RecipeServing` per
  recipe. Without `week` this week, without `order` by saving (`SAVING`, `PROTEIN` or `FIBRE`, in any case), without
  `stores` every store the account shops at; a store asked for that it does not shop at is left out, and none left is a 400.
- `GET /api/offers/ranked?week=2026-12-14` (issue 573): the `RankedOffers`, the offers of the week of that day (Monday to
  Sunday; this week without `week`, a text that is no date is a 400) at the stores the account shops at, the biggest saving
  first and at most 30 (`RankedOffers.MAX`), with the `total` there are. The saving is the part of the regular price the deal
  takes off, read from the offer alone (`DealTerms.paidShare`: "1+1 gratis" before "35% korting"); of offers that take the same
  part off (compared to a hundredth of a percent, issue 620) the account's stores take turns, so one store's "1+1 gratis" does not fill the list,
  and within a store the one that takes more euros off a pack comes first; one whose deal cannot be read comes last. A product a
  store offers twice in the week is listed once, with its bigger saving. Only offers on food and drink are listed and counted
  (issue 593): the store's own category decides (`FoodOffers`: cleaning, personal care, baby, pet and household categories are
  out), and an offer stored without a category counts as food until the next fetch gives it one. Only reads; the offers are everyone's, the choice
  of stores is the account's. A Lidl offer that has a Lidl Plus price (about half of Lidl's food offers) is offered at that price,
  with the shelf price as the price it is compared with and the words "met Lidl Plus" in its deal ("38% korting · met Lidl Plus"),
  so it ranks by its saving here and wherever else an offer's saving counts (issue 632); one without is offered at the shelf price, without a saving.

The picks are `weekPick`, and the log's `pickId` (version 32 of the database, `31.sqm`). The migration adds the table and
the column, NULL for every entry there is, and changes no row.

### The shopping list of the picks

The week's shopping list holds what the picks need (issue 474). It took the place of the list of the plan's days
(`/api/plans/{weekStart}/shopping`), which issue 479 removed with the plan.

- What the picks need for all their servings, those already eaten too (they were bought with the rest, so eating does not
  change the list), added up per ingredient: one row per ingredient, seasoning "to taste" named apart, a line without an amount a row without one. Plus the account's own items.
  Water has no row. Nothing is taken off for what is at home, which the server does not know: a row of a little of a food
  that keeps says that it is probably at home (below, "What is probably at home"). What the account eats often is
  suggested to stock up on (below).
- A line of no ingredient that says one of the account's foods in other words counts for that food, with the amount it
  names (issue 785, `OtherWords.kt`): a part of a number of foods ("juice of 1 lime", "zest of 1 orange", "egg white
  of 1 egg", "sap van 1 limoen", "eiwit van 1 ei"; also "juice of 1½ lemons"), a piece or bunch
  ("1-inch knob of ginger", "1 bunch scallion whites") and whites ("egg whites"). A length is no count: "4 cm piece
  ginger" is one piece. The parts of a food in one recipe come from the same ones (the juice and the zest of 1 lime are
  one lime); across recipes and next to "1 lime"
  the amounts add up. A food with the word in its own name ("lime juice") and a link for the line's text go
  first. A line of two foods, of a weight or volume, or of a food the account does not have stays a row of its own.
  Only the list reads a line so, with what an offer saves on the row: nutrition, cost, what a pick's offers save and the
  texts to link do not.
- A row whose ingredient has an offer this week, with a deal that can be valued, at a store that is worth a stop (below,
  "Which stores are a stop") shows the best one there (of two stores the one whose deal takes off the largest share) and
  is under that store; every other row is under "Any store", last. A row's saving is what that offer takes off the
  regular price of the row's amount. What a pick's offers save (`savingPerServing`) can differ: that goes by the best offer of
  every store, so a row at its second best offer saves less here; and it counts no lines in other words, nor salt and the
  foods marked negligible, which cost a recipe nothing but do save on the list when they have a price of their own. A group's saving
  is the sum of its rows', and the list's the sum of the groups'. An own item has no amount, so its offer saves nothing
  known. A row of a food the account took a product for goes by that product instead (below, "The product taken for a food").
- Ticks and own items are the rows of `shoppingCheck` and `shoppingExtra` the list of the plan's days had, under the same
  keys, so what was ticked there stays ticked. A tick remembers what the row said and
  what its offer saved, and a tick keeps what the phone showed within the same bounds
  (`docs/data-sources.md`, "What a tick remembers" and "A tick keeps what the phone showed"). A ticked row that has come to
  need more than was bought is one to buy again (below, "A ticked row that needs more").
- The Shopping tab shows this list (issue 476): the header with how many rows are ticked, a card to stock up on (the
  suggestions, each with "Add"), a card per store with what going there saves, what its rows cost and the rows under it (each saying what to pick up, below) and "Any
  store" last, what is probably at home
  (below), and a field to add an own item (Enter adds it). A tap on a row ticks it; a tick the server does not get is kept, shown ticked and sent later, as
  before (`docs/data-sources.md`, "Ticks in the app"). Adding and removing an item and putting a suggestion on the list
  need a connection. A suggestion put on the list becomes an own item of the food's name. The tab always shows the
  current week, and there is no way to dismiss a suggestion yet. The pantry and the Offers and Prices screens are gone
  from the app (see "What the app no longer has").
- Unpicking a recipe takes away the rows no other pick needs. A row ticked before stays, as bought:
  `checked`, `noLongerNeeded`, with what was bought, under the store its tick saved at; un-ticking it takes it off.

Routes, each answering the `WeekShopping` (`groups` of `ShoppingGroup`, each a `store` or null for "Any store", its
`rows` of `ShoppingRow`, its `saving` and its `productsPrice`; `toTaste`, `seasonings`, the list's `saving` and its
`productsPrice`; `price` and `unpriced` of the list and of a group, and a row's `price`, `priceAbout` and `priceStore`, see "What the shopping will cost"; a row's `pickUp`, `measure` and `neededMillilitres`, see "What to pick up", `atHome` and `always`, see "What is probably at home", `product`, see "The product taken for a food", `offerElsewhere`, see "Which stores are a stop", and `stillToBuy`, see "A ticked row that needs more" below):

- `GET /api/shopping/{weekStart}`; a week is named by its Monday, any other date is a 400.
- `PUT /api/shopping/{weekStart}` with a `ShoppingCheck` (`{"key": "i12", "checked": true}`, with `shown`, what the
  phone showed of the row) ticks a row off or on; the keys of the old list's advice (`ahead:`, `stock:`, `dismissed:`) and of a dismissed
  suggestion (`stock-up-dismissed:`) or a food to buy (`to-buy:`) are a 400.
- `PUT /api/shopping/{weekStart}/again` with `{"key": "i12"}` (and `shown`, as above) ticks a ticked row again for what it needs
  now: the rest is bought too (404 without a tick, 409 when no pick needs it).
- `POST /api/shopping/{weekStart}/extras` with `{"name": "Coffee"}` (201) and `DELETE /api/shopping/{weekStart}/extras/{id}`
  add and delete an own item (`docs/data-sources.md`, "Own items on the shopping list").

#### Which stores are a stop

One shops somewhere, but a second or third store is worth going to only for enough (issue 786, `Stops.kt`). How much is €5
until the account sets it (`leastSaving` of `PUT /api/shops`, €0 to €100; 0 makes every offer count).

- The store whose offers save most on the rows to buy is a stop, however little that is. An offer that saves an unknown
  amount (on an own item, or an amount without a weight) counts for nothing; where no store saves a known amount, the
  first one with an offer is a stop.
- A store where the product taken for a row to buy is sold is a stop whatever it saves; one taken for a food that is
  probably at home does not make it one. An account that shops at one store keeps its offers there.
- Every other store is a stop only when it adds the amount or more to the stops there are. What it adds is, for each row,
  what its offer saves more than the best offer at a stop does, and nothing where it saves less. The store that adds most
  is taken first, until none adds enough.
- Of stores that save or add the same, the first of Albert Heijn, Jumbo and Lidl is taken, so the same list always has the
  same stops.
- All this counts the rows to buy, ticked or not. What is probably at home does not count, also once it is ticked: ticking
  a row never moves another.
- The app shows what each stop saves on its card: its rows to buy, ticked or not, in whole cents. The list's total, in the
  header, is the sum of the cards. A deal of more packs than the row takes is left out where the row says its price, which is
  the regular one then (below, "What the shopping will cost"); the server's `saving` counts it. A group without a known saving (only bought rows, only taken products, "Any store") says none.
- The app has the amount in Settings, Shopping, under the stores: every offer, €2, €5 or €10, and the account's own amount
  beside them when it is another. It is not shown for an account that shops at one store, nor when the server does not send
  `leastSaving`. The last one known shows without a connection; a change then, or one the server refuses, goes back with a
  line that says so. A change is sent with the stores the account has at that moment, asked for just before.
  A choice of the amount or of the stores is saved also when Settings is left at once; one that fails after that is back at
  what the server has, and Settings says so when it is opened again. Settings asks for both each time it opens.
- A row goes to its best offer at a stop. One whose offers are all at other stores is under "Any store" as a row without an
  offer: no `offer`, no `saving`, and the regular price's pack in `pickUp`; a tick of it remembers no saving. Its best offer
  is in `offerElsewhere`, with its `store`: the app names it in the colour of the row's other lines ("At Jumbo: 25%
  korting, €2.24"), and the card says once that what is on offer elsewhere saves too little for an extra store. It is not in `offer`, as an app from before that field shows
  the deal under "Any store" without saying where.
- A bought row no pick needs any more stays under the store its tick saved at, so a store can have a group and be no stop.
  A row ticked again for more keeps what its first tick saved, and that store while the rest saves nothing.
- The recipes, the picks and the suggestions to stock up go by the offers of every store the account shops at.

#### What the shopping will cost

The list says what each row to buy costs and the sum (issue 787, `RowPrice.kt`), by the stored prices only: no store is
asked. A price is never made up: a row without one to go by has none.

- A row's `price` is in whole cents: the packs to pick up (below) times the regular price of the pack, which is that of
  the product the food's price is looked up from (Albert Heijn's). A pack of another size than that product's (an offer's)
  is counted by its weight at the food's price per kilo.
- A row under an offer's store costs the offer's price when the packs meet what the offer asks, read as the price history
  reads deals (`DealTerms`). The packs the deal covers cost the deal's price and the rest the regular one: three packs at
  "2 voor 5,00" are €5.00 and one regular pack. With fewer packs than it asks, the row costs the regular price. The regular
  price at that store is the offer's own price before when it gives one, else Albert Heijn's.
- A row with a taken product costs what the product says it does (`product.price`); it is one amount, not two to add up.
- Without packs (none known, the size unreadable, or loose fruit and vegetables counted bare, unless the pack is one
  piece) a row costs its weight at the price per kilo, or at the offer's price by weight. A percentage or a price for one
  pack comes off as the share the row's saving goes by; a deal of several packs does not.
- `priceAbout` marks a price that is not of the packs one takes home: by weight, or of one pack when the number of the
  product's packs is not known. `priceStore` is the store whose price it is, also when only the packs an offer does not
  cover are at it, so that a row under another store or "Any store" can say that the price is Albert Heijn's. It is null
  for a price set by hand.
- A ticked row costs what its whole need does, also when more is to buy, so ticking changes no sum.
- A group's `price` is the sum of its rows' and the list's of its groups', added in cents; null without any price.
  `unpriced` counts the rows to buy, own items too, that have none. What is probably at home, also once ticked, and a
  bought row no pick needs any more say no price and are not counted.
- The price need not add up with `saving`, which is what the offer takes off the need's weight, not off whole packs.

The app (`composeApp`, `shopping/ShoppingPrices.kt`) says a row's price at its end, above "Compare" ("€6.57", "about €3.20"),
and under the texts beside "Compare" at a large font:

- The price's store is named where it is not the card's, "Any store" included ("€1.29 at AH"). A row without a price says
  nothing. A row with a taken product says its price there and not on the product's line.
- The header says the sum of the list ("Total about €25.99 + 2 without a price") and each card that of its rows, "about" as
  soon as one of the prices is. The app adds them up from the rows it shows, not from the server's `price` and `unpriced`, so
  they hold while a food moves to or from "Probably at home" and without a connection. A row that comes from there has no
  price until the server answers, and counts as one without. A ticked row that is at home by the rule counts too, as the app
  shows it, where the server's `unpriced` does not.
- A ticked row that needs more says the price of its whole need ("€7.98 in all"), as its title says only the rest.
- An offer that asks more packs than the row takes, or several where the packs are not known, is in the colour of the row's
  other lines, not in that of a saving, and is not in what the card and the header say is saved.
- A list without any price (a server or a saved list from before them) says no price, sum or count.

#### What to pick up

A row says what to take in the shop rather than what the recipes use (issue 783); the amounts themselves stay exact, and
so do what a tick keeps and what an offer saves.

- `pickUp` (`ShoppingPacks`: `count`, and `size` as the store writes it) is the number of packs that hold the row's amount.
  The pack is that of the product taken for the food; else the one the offer on the row names; else that of the product the
  regular price comes from (not for a food with a price set by hand). A taken product is never replaced by another pack.
  An offer at a store that is no stop (`offerElsewhere`) names no pack to pick up, as the row is not bought there.
- An offer names no one size when it gives none, a range or a choice ("125-150 gram", "150 of 200 gram") or "per 100 gram":
  then the regular price's pack is said only when that product is from the offer's store. A deal by weight ("1,69 per
  kilo") has no packs.
- None when the pack can't be compared with the amount (weight with weight, a volume at the food's density, 1 g/ml without
  one; pieces with pieces for an amount counted in whole ones without a weight), and none for a row whose whole amount is not known in grams or
  pieces, such as one with an amount in bags.
- `allPieces` says that every amount of the row is a bare count of the food: no unit but the food's own name or alias
  (`2 | onion`), or a word that means whole ones (`stuks`, `piece`, `whole`, a size such as `large` or `middelgroot`, the
  "item" or "los stuk" portion of a product sold one by one, and in the meat and fish sections a fillet). Any
  other word is said with the count, known or not (issue 793: a list of words for parts is never complete). A line with no
  unit at all (`2 | | pepper`) counts nothing. Packs counted in pieces are also counted from containers written in the
  plural ("2 cans", as before), never from parts or from a word nobody knows.
- Which part of a food a line counts, and what it weighs, is the recipe's own rule ("A part of a food", above). The list
  also says the clove (issue 799, `PartWords.kt`) for a count in pieces (as the editor saves one) of a food named garlic or
  knoflook whose piece weighs
  10 g at most, as the start catalogue's ("whole garlic", "1 bulb garlic" and "1 | garlic |" stay a count of bulbs). A part
  without a weight counts no packs, is said beside the known weight of other lines ("500 g + 3 sticks"), and the row says
  no saving. A line of no ingredient stays a row of its own ("Celery sticks, 3").
- `measure` (`ShoppingMeasure`: `amount`, not rounded, `unit`, `drink` and `asWritten`; issue 793) says what all of the row's amounts
  have in common besides their weight: a count of one kind of container or part (`can`, `jar`, `bottle`, `pack`, `bag`,
  `clove`, `slice`, `sprig`, `sheet`, `bunch`, `stalk`, `handful`, `pinch`, `stick`, `knob`, `leaf`, `rib`, `floret`, `tub`, `box`,
  `carton`, `tube`; English and Dutch ways of writing one are the same, `shared`, `shopping/BuyingUnit.kt`), a count in a
  word that is none of these, as the recipe writes it (`asWritten`: "2 florps"), or `ml` when every line measures by volume (spoons and cups too). None as soon
  as one line differs or has no amount, and none in the meat and fish sections. `drink` is true for a volume in the drinks
  section, and in the dairy section for a food that pours (`Pouring.kt`): one with values per 100 ml; else one with a
  density of 1 g/ml or more (milk, cream, yoghurt; butter, flour and cheese weigh less); and without a density one of
  NEVO's milk and milk products. It changes nothing in how a line is read, weighed or priced.
  A count that could not be weighed in a word that is not the food itself is in `otherAmounts` ("2 handvol") and not in
  `ownPieces`.

- `neededMillilitres` (issue 793) is what the row's amount takes of its pack when the pack's size is a volume (the taken
  product's, else the offer's or the regular price's), however the recipes write it, as the app has no density. Exact where
  every line measures by volume; else the whole weight at the density the packs were counted with (the product's own pack
  weight where the store gives one, else the food's density, 1 g/ml without one). None in the meat and fish sections.

The app words a row by the first of these that holds (the rounding and the rule for pieces are in `shared`,
`shopping/PickUp.kt`; the words in `composeApp`, `shopping/RowWords.kt`):

1. Loose fruit and vegetables counted bare say their pieces alone, rounded up: "Onion, 2".
2. A row with a pack says the packs: "Butter, 1 × 250 g". A pack of one piece ("per stuk") is the count alone, and a size
   that counts several itself stands apart: "2 × (3 x 7 g)".
3. Else a count of a container or part in the app's language (a word nobody knows as written), rounded up: "Sweetcorn
   (canned), 1 can". In Dutch the sticks of celery, rhubarb and lemongrass are "stengels", other sticks (cinnamon)
   "stokjes". Else a drink's volume, rounded up by the steps of a weight below, from 1000 ml in l: "Red wine, 150 ml".
4. Else the weight rounded up, to 10 g under 100 g, to 50 g under 1 kg and to 100 g above: "Tomato puree, 40 g". A row
   counted in whole ones says its count instead, with the weight beside it in the meat and fish sections. What could not be
   weighed keeps its words ("200 g + 1 bag").

A row that says packs starts the line under it with what is needed: in parts where the row counts them ("5 cloves
needed" under "1 × 100 g"; a tin or jar is not said there, as the recipe's is not the store's pack), else in ml or l where
the pack is sold by volume ("80 ml needed" under "1 × 1 l", `neededMillilitres`), else in pieces where the pack counts them and the row is
counted in whole ones ("4 needed" under "1 × 6 stuks"), else the exact weight ("15 g needed"), or the pieces when there is
no weight. It is left out when the packs hold just that (a pack by volume is compared by `neededMillilitres`, never by the weight).

A row with a taken product is named by the product, with how many of its packs to take, also when that is one, and says
its need the same way. Loose fruit and vegetables counted in whole ones always say their pieces there ("2 needed"). Where
the packs could not be counted, the need is what a row without a pack says: the rounded weight or the count.

A bought row no pick needs says what was bought. A food under "Probably at home" says its small exact amount, in the
measure its row would have on the list, where it is rounded up as every row is: its parts ("2 cloves"), its containers
when no pack stands for them, the volume of a drink or of a pack sold by it ("15 ml"), else as the recipes have it ("2 g").

#### A ticked row that needs more

Another recipe picked or more servings can make a ticked row need more than was bought (issue 816). It then has
`stillToBuy` (`ShoppingRest`, `StillToBuy.kt`), what is left to buy in what the row says its own amount in: `pickUp`,
`measure`, `pieces` or `grams`. It stays `checked`, so an app from before this shows it as it did.

- What was bought is what the row said for the amount the tick remembers: its packs, whole pieces, or weight rounded up. A
  pack with enough left covers the new need: one litre of milk bought for 200 ml holds 650 ml, and asks nothing.
- A tick keeps the need and not the pack. The packs are counted in the pack the row has now, so when that has changed since
  (another offer, another product taken) the one bought is taken to have been like it.
- A weight or volume that grew by less than 5% of the need asks nothing, nor does a need that shrank. A count is exact: 21
  after 20 is one more.
- Of a row of which a part has no weight ("200 g + 1 bag") the weight that grew is said. When its counts grew, all fields are
  null: more is needed, and the tick can't tell how much.
- Nothing is asked when the tick remembers no amount: one from before ticks did, or of a row that had neither a weight nor a
  count (a volume of a line linked to no food, a part of a food without a weight).

The app shows such a row un-ticked, among the rows to buy, with what is left to buy in its title ("Tomato, 800 g more") and
"Partly bought" before the whole need under it ("Partly bought · 2 kg needed"). With a taken product the store's line says it
("AH · 1 × 6 stuks more · €2.49"). Where the amount can't be told the title has the whole amount. "x of y ticked" and "n to
get" count it as still to get. A tap ticks the rest off (`PUT .../again`), offline as any tick; a second tap takes the tick
off, and then all of it is to buy.

#### What is probably at home

Nobody shops for 2 g of sugar (issue 782). The server does not know what is at home; it guesses from the amount
(`ProbablyAtHome` in `shared`, whose limits and sections were proposed with the issue and are not the owner's choice),
unless the account set that it always has a food at home or always buys it (issue 784, below).

- A row is probably at home (`atHome`) when its food keeps for months and the picks need only a little of it, all picks
  added up. A food keeps when its shop section is sauces, spices and oil; pasta, rice and world foods; breakfast and
  spreads; baking; or snacks and sweets. A little is under 100 g, and at most a quarter of its pack, or at most 50 g when
  no pack is known; 10 g or less is always a little. The pack is that of the product taken for the food, else of the
  product its looked-up price comes from (not for a food with a price set by hand).
- Salt is at home whatever its amount, and water is nowhere on the list. Never at home are a ticked row, an own item, a
  line linked to no food, a row no pick needs any more, and (but for salt) a row whose whole weight is not known, such as
  one with an amount in bags.
- The row stays in its group, so an app from before this shows it as it did. The groups' and the list's `saving` and
  `productsPrice` count it too, for the same reason; an app that sets these rows apart adds up the rows it shows.
- What only seasons is no row: the foods marked negligible, such as garam masala, and salt and other foods that keep where
  they are used as seasoning without an amount (a pinch of black pepper). The list names it in `seasonings`, each a
  `ShoppingSeasoning` (`ingredientId`, `name`, `recipes`), unless the food has a row from another line. A fresh food used
  "to taste" (parsley to garnish) and a line linked to no food are in `toTaste` alone, as before.
- Either can be put on the list as to buy: then it is a row like any other, with its amount and recipes, that week only.
  It is kept with the week's ticks (`to-buy:i<id>` in `shoppingCheck`), so no table changes. While that alone makes it a row
  to buy, the row says so (`addedToBuy`), so that an app can offer to undo it: not when it is ticked, nor when the picks
  have come to need too much of it to be at home. Undone, it is at home again; one that was ticked off stays a row.

A food can be set to "always at home" or "always buy", for every week and whatever its amount (issue 784). What is set
goes before the rule above:

- Always at home (`AT_HOME`): its row is `atHome`, also of a lot, of an amount in bags or without one, and where it only
  seasons it is in `seasonings`, a fresh food "to taste" too. Putting it on the list as to buy still makes it a row that week.
- Always buy (`BUY`): it is a row to buy, also where it only seasons or is used "to taste", then with the amount the picks
  give, if any. Nothing puts it on the list of a week whose picks do not use it.
- A row and a seasoning say what is set in `always`, null when the rule decides. A ticked row stays a row and stays ticked,
  and is where it is set once un-ticked.
- Setting a food that was put on this week's list as to buy to always at home takes that back, so it goes home at once; it
  can be put on the list again. Setting it to always buy leaves that as it is, so clearing the setting later the same week
  brings back the row that was added.
- It is the account's own, in its own table (`shoppingAlways`, version 43 of the database, `42.sqm`), removed with the
  account and with the food, and not a field of the ingredient: an app that saves the ingredient without knowing of it
  leaves it as it was.
- An ingredient with `isStaple`, which no screen sets, is always at home while nothing is set for it. It used to be left off
  the list and named in `staples`, which is now always empty. Clearing the setting takes `isStaple` off too.
- Water is on no list whatever is set, so setting it is a 409. Salt can be set as any food.

The Shopping tab shows these foods in a card "Probably at home" after the stores' cards, closed at first: how many there are
and their names, so that the cupboard can be checked without opening it. Open, it has a line per food, in walking order (the
seasonings after the spices, as the list does not say their section), with its amount and "Add", which moves it to its store's
card at once; "I have it at home" on that row takes it back, until it is ticked. Both need a connection. The counts, what the
offers save and the stores' cards leave out what is probably at home; the number of picks counts a pick that needs nothing else.

"Add" and "I have it at home" are for this week. What counts every week is set in a sheet with "Let the app judge", "Always at
home" and "Always buy", one of them marked as set. A long press on a row to buy opens it (a line above the cards says so), and
so does a tap on a food's name under "Probably at home". An own item, a line linked to no food and a bought row no pick needs any
more have no such sheet. What is set is a line on the food in either place; one always at home that was added says that it is to buy this
week. The food moves at once, and for five seconds a bar offers "Undo", which also puts a food back that was on this week's list
by "Add". It needs a connection: without one the sheet says so, and a change the server refuses goes back with a message.

#### Which food a row is

A row of a line linked to no food ("Light mayo", key `t:<text>`) is under "Other" without an offer or a pack. The Shopping tab
asks "Which food is this?" under its texts (issue 795), also when it is ticked; an own item and a bought row no pick needs any
more do not ask. A tap opens a sheet with the account's own foods: the likely ones first (`likelyFoods` in the app: foods that
share words with the text, a later word counting more), and a search by name. A food the account does not have is not made
here; an empty search says to add it on "Log food" first. The food tapped is confirmed in the same sheet, which says that
every recipe with the text then counts the food too, in its calories, macros and cost.

The choice is a link of the text (`PUT /api/mappings` with the key's text, which every line of the row resolves by), so it
holds for every recipe and week, and the row becomes the food's or joins the one the food has. The app fetches the list after
it; until then the row says what is being chosen and cannot be ticked. A tick that still waits on the phone is sent first, as
the server moves the row's tick to the food's row. For five seconds a bar offers "Undo" (`DELETE /api/mappings`), which brings
the row back as it was, its tick too; the bar says so when the food is probably at home, where it is no row to buy. It needs
a connection: without one the sheet says so. A refusal is said and the list is fetched again.

#### The routes of what is at home

Each answers the `WeekShopping`:

- `PUT /api/shopping/{weekStart}/to-buy/{ingredientId}` puts the food on the list as to buy; once more changes nothing. A
  food that is neither a row of what the picks need nor in `seasonings` is a 409.
- `DELETE /api/shopping/{weekStart}/to-buy/{ingredientId}` undoes it; one not put there changes nothing.
- `PUT /api/shopping/{weekStart}/always/{ingredientId}` with a `ShoppingAlwaysInput` (`{"always": "AT_HOME"}` or
  `{"always": "BUY"}`) sets the food for every week, in place of what was set before; also a food no pick uses now. Another
  value is a 400, water a 409.
- `DELETE /api/shopping/{weekStart}/always/{ingredientId}` leaves it to the rule again; one with nothing set changes nothing.

404 for an ingredient not in the account, 400 for an id that is no number or a week that is no Monday.

#### Stocking up on what is eaten often

The list suggests stocking up on what the account eats often while it is on offer (issue 475, asked for by the owner on
9 December 2026: "things I eat frequently in the last month"), in its `stockUp`.

- A food is eaten often when the diary has it on at least 8 of the last 30 days: today and the 29 days before, whatever
  week the list is of. A day counts once however often the food was logged on it. Only an entry of a food counts: one
  logged on its own or through a combo (whose foods are entries of their own). A typed entry, a serving of a recipe (one
  entry without its ingredients) and an entry whose food is gone name no food. Each food of the catalogue, a product
  added by label or barcode too, is counted on its own. The 8 days are `EatenOften.LEAST_DAYS` in the server, proposed with
  the issue and not the owner's choice.
- It is suggested when it has an offer this week at the account's stores, the one a row of it would show (the best,
  with a deal that can be valued), and is not on the list: not a row of what the picks need, not bought, not an own item
  of its name. The most days first, then by name; there is no cap.
- A suggestion put on the list is an own item of the food's name (cut to 80 characters), so it is on the lists from that
  week on until ticked off, under the store of its offer, without a saving (it has no amount). Putting it on twice adds
  it once.
- A dismissed suggestion is kept with the week's ticks (`stock-up-dismissed:i<id>` in `shoppingCheck`): it stays away that
  week and is back the next, when the food is still eaten often and on offer.

Routes, each answering the `WeekShopping`, whose `stockUp` is a list of `StockUpSuggestion` (`ingredientId`, `name`, `days`
it was logged on of the last `ofDays`, and the `offer` with its `deal` and `store`):

- `PUT /api/shopping/{weekStart}/stock-up/{ingredientId}` puts a suggestion on the list; one on the list already changes
  nothing, one not suggested (dismissed, not eaten often, no offer at the account's stores) is a 409.
- `DELETE /api/shopping/{weekStart}/stock-up/{ingredientId}` dismisses it for the week.

404 for an ingredient not in the account, 400 for an id that is no number or a week that is no Monday. No table changes.

#### The product taken for a food

An account can keep which product it takes for one of its foods (issue 711; the app's part is issue 683): a store's
product as the comparison of products stored it ("Comparing a food's products (server)"). The owner chose on 17 December
2026 that the choice is kept every week the food is on the list, until it is changed or cleared, and that the row's price
follows the product, also when another product would be cheaper.

- One product per food, for the account's own foods (a row with the key `i<id>`): not for an own item, though it may be
  named like a food, nor for a line linked to no food, nor on a bought row no pick needs any more. The choice is the
  account's own, in its own table (`shoppingProduct`, version 41 of the database, `40.sqm`), removed with the account and
  with the food; the stored products stay shared and hold no choice, and a choice keeps no stored product from being
  removed.
- A row of a food with a chosen product has `product` (`ShoppingProduct`): the `store`, the store's own number (`id`),
  `name`, `packSize`, the regular price of one pack (`packPrice`) and when that price was known (`priceKnownAt`, ISO), the
  store's offer text on it (`promotion`), its picture (`imageUrl`, which is the row's picture then), whether the stored
  products still hold it (`stored`), the packs the row needs (`packs`) and what the row costs at it (`price`).
- The row's price is counted from the product's pack as the price lookup reads a product's pack and as an offer's packs
  to buy are counted: the row's weight by the pack's weight (as the store gave it; else its volume at the food's density,
  1 g/ml without one; else read from the pack's text, pieces by the food's weight of one), else, for a row whose every
  amount is a bare count or one of containers (see `allPieces` above; not a line with no
  unit at all), its pieces by the pack's pieces; rounded up to whole packs, times the pack's price. Where neither
  compares (a row with an amount in bags, or partly by weight and partly counted without a weight per piece; cloves or
  slices and a pack without a weight; a pack without a size) the row costs one pack and `packs` is null. A product
  without a price prices nothing.
- The row is in the group of the product's store, also of a store the account does not shop at, and has no `offer` and
  no `saving`: the week's offers are matched to a food by its names, not to a product, so whether an offer is on the
  chosen product is not known. Its price is the product's regular price; the store's `promotion` is named, not counted.
  So the groups' and the list's `saving` leave out the offers of foods with a chosen product, and `productsPrice` of a
  group and of the list adds up the `price` of their rows with a chosen product, ticked ones too, as the savings do. It
  is not what the whole list costs, which is `price`. The saving a phone sends with a tick is bounded by the
  chosen product's price.
- The price is the stored product's while the stored products hold it: each fetch of a word that lists it (a person's or
  the night's) writes its price, and `priceKnownAt` is the latest such fetch, or the fetch of its values when that came
  later. The choice keeps a copy of what the row shows (name, pack, price with its time, picture), brought up to date
  whenever a list shows the product; once the stored products no longer hold it, the row shows the copy, with `stored`
  false and no `promotion`. The list never asks a store.
- Every field is new and has a default, so an installed app reads the list as before; the released app (v0.1.19) shows
  such a row under the product's store without a saving, and the totals it shows follow.
- A row of a food has `compareWord` (issue 683): the word the night's fetch asks the stores for that food
  (`FoodsInUse.words`, by `ProductsAhead.wordFor`), which the row's "Compare" searches so that it is answered from what is
  stored. None for an own item, a line linked to no food, a bought row no pick needs any more, Salt, and what only seasons.

Routes, each answering the `WeekShopping` of the week named:

- `PUT /api/shopping/{weekStart}/product/{ingredientId}` with a `ShoppingProductInput` (`{"store": "AH", "id": "61758"}`)
  takes that product for the food from now on, in place of one taken before. A product the stored products do not hold
  (never listed by a comparison, or removed since) is a 404, as is a food that is not the account's; an empty or blank
  number, or one over 64 characters, is a 400.
- `DELETE /api/shopping/{weekStart}/product/{ingredientId}` clears it; clearing one not taken changes nothing.

404 for an ingredient not in the account, 400 for an id that is no number or a week that is no Monday.

### The Recipes tab and a recipe's page

The app shows these in the Recipes tab (issue 472, `docs/design/redesign/Recipes.dc.html` and `Recipe.dc.html`; state in
`recipes/RecipesTabState.kt` and `recipes/RecipePageState.kt`, the calls in `recipes/PicksCalls.kt`):

- The tab ranks my recipes for this week with the chips of the stores the account shops at (a chip switches that store's
  offers off for the ranking only; the account's own stores stay) and the order "Biggest saving", "Most protein" or "Most
  fibre", one word at the end of the chips' row that opens the three (issue 581; under the chips where it does not fit beside
  them). Each card has the recipe's photo (issue 622: its own or the cooking site's, a small rounded square at the start of the
  title, only when the recipe has one, so a card without has no empty place), the saving and its store, the cost per serving, kcal, protein, fibre, the offers on its ingredients
  and "Pick for this week", which picks the recipe for the servings it makes (so that the shopping list holds a whole recipe)
  and, as "Picked for this week", takes the pick back. The bar at the top counts the picks and leads to the Shopping tab.
  With every store switched off the ranking is not asked for; with no recipe that is a meal with servings it says so.
- The tab is titled "Recipes" and has three parts (issue 533, `docs/design/recipes-ux/`): "This week" (the ranking above, where
  it opens), "My recipes" and "Bank", each with its count; each part has its address (`#/recipes`, `#/recipes/mine`,
  `#/recipes/bank`) and the tab keeps the part it was left on. "New recipe" in the header opens a sheet with the ways to start
  one; "Paste a recipe" opens the paste screen (see "Pasting a recipe"), "Type it" the empty editor and "Ask Claude or
  ChatGPT" the request to a chat assistant (see "Asking Claude or ChatGPT for a recipe"). A recipe opened from "This week" or "My recipes" shows as the recipe's page.
- The page shows a serving's kcal, protein, fibre, carbs and fat, what this week's offers save, what eating it today leaves
  of the day's kcal and what protein and fibre the day would reach (from today's diary and the targets; nothing without
  targets), and "Ingredients for N" with a stepper that starts at what the recipe makes and scales the amounts. Each
  ingredient shows the offer on it with "Not this ingredient" (the server then leaves that offer out of every saving); a line
  no ingredient is linked to says it was not counted, and so does one whose food has no weight for what it counts ("3
  sticks celery"), with the way out: written in grams it counts. "Pick for this week"
  picks with the servings shown; "Log it now" logs a serving of the pick when the recipe is picked and has one left (so that
  the pick counts it), else of the recipe, and the page asks the diary again. A recipe with no number of servings shows no
  serving and no buttons, only a line that asks for one.
- Every recipe opens on that page (issue 535, `docs/design/recipes-ux/Recipe.dc.html`). One of mine has "Edit" and a menu in
  its header, its rating below the numbers (tapping the current star clears it), and its steps below the ingredients with
  "Cook: one step a screen" into cook mode. The menu holds "Duplicate" (a copy, "<name> (copy)", opens with a bar offering
  "Undo" for five seconds, which deletes the copy and opens the original again), "Cook", "Not a meal" (kind `COMPONENT`:
  kept out of "This week"; the menu then offers "A meal after all") and "Delete", which asks nothing: the recipe is deleted
  and "My recipes" opens with a bar offering "Undo" for five seconds, which brings it back as it was and opens it. A recipe
  of the bank has "Add to my recipes" under its title in place of "Edit" and the menu, no rating and no buttons below until it is added, and
  a bar offering "Undo" after adding. "Copy one of mine" in the New recipe sheet asks which of my recipes and opens a copy of
  it, named "<name> (copy)", in the editor as a new recipe that is not saved: it exists after "Save", and cancelling leaves
  nothing in My recipes. NEVO is credited at the foot of a page that shows its values.

## Web client

`composeApp` also builds for the browser (`./gradlew :composeApp:wasmJsBrowserDistribution`), and the
server jar includes that build: the server serves it at `/`. On the first visit it goes to the login
page by itself, in the same tab (a normal page navigation); coming back from a cancelled or failed login
shows the login screen instead of going round again. The tokens are kept in the browser's `localStorage`. `kotlin-js-store/` pins the JavaScript toolchain's
dependencies; commit changes to it. The web tests run in a headless Chrome.

Checked by hand (login, all five tabs, light and dark, 360 px and 1280 px wide, Dutch locale, back
button, mouse wheel, keyboard focus) in Chromium 157, and in Firefox 160 (login and two tabs only).
The open screen is part of the address (`/#/recipes/12`, `#/recipes/mine`, `#/recipes/bank`, `#/settings`; see `Routes.kt`), so a
reload or a shared link comes back to it; an unknown address (one of a removed screen too) is the diary, and without a login the login
shows first and the address is restored when it returns. Showing another screen rewrites the address of the
history entry the page is on and adds none; the entries come from the back handlers (below), and Android does
not use routes. Keyboard focus is shown by a ring in the theme's
primary colour (`FocusRing.kt`), on Android with a keyboard too; a text field in the browser keeps Material's own
focus line and gets no ring, which would run through its label. Before the app has started the page takes its
background from the Light/Dark choice in Settings, which `index.html` reads from `localStorage` (key `theme`).
The ingredients and steps of a recipe can be selected and copied, on Android too. A new fragment typed or pasted
into the address of an open page is followed (`hashchange`, `Address.wasmJs.kt`) as a tapped notification is on
Android: the screen opens, and what holds unsaved typing (the profile, the recipe editor) stays in front of it.
Every history entry the app makes carries its place in `history.state`, and its address is the screen that was
open on it. Back goes to the innermost back handler first (selecting, then the screen, "Discard your changes?"
asking again); when none answers, the screen of the entry stepped to opens, so Back after a typed address closes
what it opened (a recipe: to its tab) and then returns to the screen before it, and Forward opens the screens
again (a Forward never calls a back handler). Closing a screen from inside the app leaves its entry behind; it
then carries the address of the screen that replaced it. An entry without a place is an address the user made.
After a login round trip the entry before the app's is the login page: a guard entry is pushed on top, and a
Back onto the entry the login returned to stays on the screen (the page steps forward to the guard entry again, so
the Forward list is kept), and Back never reaches the login page. The screen a Back or Forward opened does not push an entry for
its back handlers, until the user's next click or key or another screen: no time limit decides it.
Without a login a typed address is not followed.
A second browser tab left on the login screen takes a login made in another tab (the `storage` event).
Home, End, Page Up and Page Down scroll the open list (`ScrollKeys.wasmJs.kt`; not in a text field). With the
crash page up the focus stays on its Reload button. The texts that say "tap" on a phone say "click" in the browser
(the `_BROWSER` messages, chosen with `Strings.onWeb`).
On a wide window a wheel turned over the empty margins scrolls the column (`MarginWheel.wasmJs.kt`: the event is
sent on from the middle of the column). The focus ring shows only while the keyboard was the last thing used (on Android the keys an on-screen keyboard sends, such as its delete, do not count: issue 342)
and stays inside the window. The recipe editor's paste dialog has the focus in its field when it opens, in the browser only. Tab out of a text field leaves
the page's focus on `body`, where Enter and Space reach nothing; it is given back to the app (`PageBehaviour.wasmJs.kt`).
`<html lang>` follows the app's language.
What no screen catches (an `error` or `unhandledrejection` on the page, which stops Compose's recomposer and
leaves a page that ignores every click) shows a plain message over the page with Reload and the technical text
behind "Details", in the app's language (`CrashPage.wasmJs.kt`); nothing is sent anywhere.
A server that cannot be reached is a lost connection as on Android (the plain error with Try again, the refresh
line, the shopping list's offline line): Ktor's browser engine reports a rejected fetch as a `kotlin.Error`, no
`Exception`, so `ApiClient` turns it into an `IOException` (`connectionFailure` in `Platform.wasmJs.kt`). "In front"
is the tab being visible, taken from the browser's `visibilitychange` event as it comes and not through the
composition, since a hidden tab draws no frames: hiding the tab stops the shopping list's checks and the clock,
and showing it again fetches the screen in front once.

## Android app

Logged out, the app shows its login screen (see "Accounts and login"). A release built with the server's
address opens that server's login page at once; a debug build asks for the address on the login screen
first, suggesting `http://10.0.2.2:8080` (the host machine, seen from an emulator), which `-PserverUrl=…`
changes at build time. The address can be changed under Progress → Settings, or with "Change server" on
the login screen (its "Settings" link while it asks for the address). The tokens are kept in the app's private storage.

The app is in English and Dutch. Progress → Settings → Appearance → Language picks System (Dutch when the
device, or the browser for the web app, is set to a `nl` language, English otherwise), English or Nederlands;
it applies at once and is kept. Numbers, prices and dates follow the same choice (a decimal comma, `vr 13 nov`
in Dutch); with System they follow the device. The texts are in the `*Messages.kt` files of `composeApp`, one per feature, each text with its
English and Dutch side by side, the notifications' texts among them, so these follow the same choice.
Texts that come from the server (error messages, store deals, recipes) are shown as they are.

**Shortcuts on the icon** (issue 526, Android). A long press on the app's icon offers "Scan a barcode" and "Log food"; each opens that
screen for today over the diary (`tracking/ShortcutScreen.kt`: the scanner and Log food as the diary opens them), and leaving it shows the
diary. They are static shortcuts (`androidApp/src/main/res/xml/shortcuts.xml`), each sending `ShortcutActivity` one of two fixed actions
(`Shortcuts.kt`), which hands it on to `MainActivity`: the launcher's flags include clear task, which would make `MainActivity` anew without its saved state and lose what was typed and not saved, so the shortcut lands in a task of its own, and the running screen only gets a new intent; the activity reads nothing else from the intent, so another app can open no other screen and put no data into the app.
Their labels are Android string resources (`res/values/strings.xml` and `res/values-nl/strings.xml`: the launcher reads them, not the
message tables), their icons the app's barcode and plus in the light theme's primary green (`res/drawable/ic_shortcut_*.xml`, copied by value). A scan logged from the scanner shortcut shows the diary with the bar and "Undo", as the diary's own scanner does (`DiaryScreen`'s `scanned`). Pressed while the app is open
they open at once (one pressed twice opens one screen); without a login the login comes first and the screen after it, and a login given
up opens nothing later. A static shortcut cannot be hidden, so "Scan a barcode" is also offered on a phone without a camera, where the
scanner says the camera could not be opened and the number can be typed; a shortcut is a fresh start: whatever was open before is closed (another tab, a recipe, the paste screen, the settings, the diary's own scanner or Log food, whose picked foods are not carried over), and leaving it shows the diary. Only a recipe being written and a profile with changes not saved stay, and show again with their typing (`OpenScreens.backToTheDiary`).

**My recipes and the bank** (issues 205, 206 and 533; the parts "My recipes" and "Bank" of the Recipes tab). "My recipes" lists my recipes (`GET /api/recipes`) with a search over the name, the tags and the ingredients (each line's own text and the name of the food it is linked to, sent as `ingredientNames` of every recipe summary) and the filters "All", "On offer", "Meals" and "To check" with their counts (all kept as chosen). A row has the photo, the name, kcal, protein and cost of a serving, the time where the recipe has one, and this week's saving; a recipe that is not ranked says why in their place in the check colour (an ingredient not counted, no amounts, or no number of servings), and a sauce or other building block says "not a meal" after its numbers. Pressing a row opens the recipe's page. Holding a row selects several (the title becomes "Select recipes" with a Close): the bar at the bottom has "Select all" and "Remove from my recipes". The last leaves out the recipes made in the app or taken from the site and changed in the app since, which have no bank to go back to (the server answers 409 for one), and the message says how many stayed; they are deleted from their page (menu → Delete). What changes my recipes in one part (Remove, Add, the Undo of either, a sync, an import) loads the other parts again, without a sync: what is removed is in "Bank" at once and gone from "This week", what is added is in "My recipes" and ranked. A recipe that left the cooking site says "No longer on the cooking site" under its numbers, muted, as it still counts. A refusal (a recipe planned this week or later, or the breakfast or snack routine) shows the server's sentence. With no recipes the part offers "Browse the bank (N)" and "New recipe".

"Bank" (`Route.Bank`, `#/recipes/bank`; `GET /api/recipes/bank`) lists every recipe of the cooking site that I have not added. Its first line says where they come from and when they were synced ("From this server's cooking site, synced …" or from my own), with the Sync button beside it (under it on a narrow screen); pressing the line opens the cooking-site dialog, which offers where the bank comes from: this server's cooking site (named by its address; only when the server offers it), a repository of my own (with the field for its address), or none; saving imports from the chosen site at once (issue 208). Against a server from before that, the dialog offers a repository of my own or none, which clears it. Below it, the tab's search, the same as that of "My recipes" and with the same text (issue 581: the name, the tags and the ingredients, which the bank's list carries as well), a chip per section of the cooking site, which slides sideways to the screen's edges, and a row per recipe of the section chosen that matches the search; with none, the line under the rows says that nothing matches, and with a section chosen, how many match in the other sections. A row has its numbers and "Add", which becomes "Added" (the row stays until the tab is opened again); a snackbar names it with "Undo" (which puts it back as it was) and, when ingredients of it are not linked to a food yet, says how many: they are linked in the recipe editor. Holding a row selects several for "Add to my recipes" (taking off the last tick leaves selecting, and Back leaves selecting before it leaves the screen, on Android and in the browser, where only the innermost back handler answers a back). A row opens the recipe's page with "Add to my recipes" under its title, which adds it in the rotation, and no rating until it is added; one of mine has "Edit" and a menu there instead (see "The Recipes tab and a recipe's page"). Against a server from before the bank (no `GET /api/recipes/bank`: it answers 400 or 404, and the recipes carry no flags) every recipe is mine and in the rotation, the bank is empty with a count of 0, and a change the server cannot make fails like any other change.

**Changes on a recipe, one after another** (issue 401). A recipe's page sends its changes of the recipe one at a time,
in the order they were made, a rating tapped while one is on its way sent after it, not dropped, with the stars usable; a
choice of the menu while another is on its way does nothing. A rating sends the value tapped. Every change
that fails says why in a snackbar. A change whose answer never came (the app gives up after 30 seconds, see "Waiting
for the server") may still be made by a server that was only slow or stopped for a while, so the app then asks for
the recipe again before the next change is sent. A second "Add to my recipes" before the first is answered sends
nothing more; what was tapped while the recipe was being deleted is not sent once it is gone. The bar with "Undo" after
adding a recipe of the bank, duplicating or deleting one stays when the phone turns, for the time it had left of its five
seconds (issue 535). An "Undo" tapped is never dropped: the copy's is sent while its page is still loading or failed to
load, and either is sent after a change already on its way. A change still waiting when the person leaves the recipe (Back right after a tap) is sent
all the same, without leading anywhere, and the recipe opened again asks for itself after it, so a change made
there builds on it. When the phone turns, the change on its way is still made, and the recipe made again asks for
itself after it; one still waiting its turn then is lost, as before: the app's connection goes with the turn (issue 457).

**Waiting for the server** (issue 437). The app, on Android and on the web alike, waits 30 seconds for the answer to a
change or to a read (`ApiClient.ANSWER_LIMIT`); writing a recipe, fetching the stores' offers and syncing the cooking
site, which do their job before they answer, wait 4 minutes. The shopping list keeps its own 10 seconds. A change that
got no answer in that time may still be made by a server that was only slow, so it is not said to have failed. A screen
that shows what the server has asks for everything the change can alter, twice: a server that was stopped for a while
takes the change and the first asking up at once when it goes on and may read before it writes, so the second asking
goes once the first is answered. Then it says "No answer from the server. This page shows what is saved now.", with the
page already showing it. When an asking fails, it says at once, without waiting for the rest, that the change may have
been saved and the page could not be refreshed, and keeps what it showed. These are a recipe, Progress, the Recipes
tab and the bank (a sync of the cooking site too), the stores in Settings, and the shopping list's own changes (an own
item, a suggestion put on the list); its ticks and "Not this ingredient" are kept and sent again as before. A form that
shows what was typed rather than what the server has (the recipe editor, a product, the profile, the cooking-site
dialog) keeps it and says "No answer from the server. It may have been saved all the same.". A server that could not be reached at all, or that refused, is said as
before: on Android connecting has its own limit of 10 seconds (`ApiClient.CONNECT_LIMIT`), so a server that cannot be
connected to is said as not reached. The web's fetch has no limit for connecting, so in the browser a connection that
hangs (the server's machine off, packets dropped) ends at the 30 seconds as a change without an answer, as the app
cannot tell the two apart there.
The line "Could not refresh. Showing what was loaded before." goes once a refresh has succeeded, also when what that
refresh answered is older than a change's answer shown meanwhile, and of two loads of a screen that shows nothing yet,
the first one's answer is shown when the second fails or is left.

Recipe photos (from the cooking site, or the account's own, see "A recipe's time and photo") show on the list of my recipes and a recipe's page, for the recipes that have one; a recipe without one keeps the plain layout, with no placeholder, except on the page of one of my recipes on a phone, where the place says "Add a photo". They come from our own server, so the loader fetches them with the login token. The screenshot tests use a fake loader and never touch the network.

Screens keep their place. Opening a recipe (or the bank, the profile and so on) from a tab and going back leaves the tab as it was: the diary's day, the Recipes tab's and the recipe list's scroll, search and choice, the bank's scroll and search; so does Android re-creating the activity (rotation, dark mode, language, font size). This is kept in memory and the saved instance state, not on disk: a cold start begins on the diary, today, at the top. A screen that comes back shows what it showed at once and fetches again behind it; a failed fetch keeps what is shown and says so in a line at the bottom with a Retry (a recipe the server says is gone shows the error instead). A fetch that answers after a change's answer was shown, or after a fetch asked for later, is not shown, as the server may have read it before that change: "Undo" tapped right after the phone turned stays undone (issue 439). A new client (login, logout, another server) makes every open screen fetch again; logging out (or a login that ran out) also makes every screen forget its place, so whoever logs in next starts afresh on today, at the top. When the app returns to the front (Android: started again; browser: the tab visible again) every screen in front fetches once, and the diary reads the date again: it follows the new day when it was showing today, and stays where the user stepped to otherwise. While the app is in front the clock is read every 30 seconds to notice midnight.

Cook mode: "Cook" in a recipe's menu, or "Cook: one step a screen" beside its steps (on a recipe of the bank too), opens big rows to tick the ingredients, with the amounts for the servings the page shows, and the steps one per card: the steps the recipe editor shows as rows, in the same order (`RecipeSteps`: a numbered line and the lines right under it, every other non-empty line, a paragraph or a single line, one step; a step over several lines is one card). Tapping a row ticks it (dimmed, not moved); tapping a step marks it done and makes the next one the current, highlighted one. The screen stays on while it is open (Android: the window flag; browser: the Screen Wake Lock API where the browser has it, taken again when the tab shows). Ticks live in the saved instance state and go with the recipe's page; nothing is sent to the server. With the last step done it says "All steps done"; Back leaves cook mode for the recipe.

**Notifications** (Android only, issue 225). The app has two notifications. A newer release of the app (release
builds only), once per version, from 08:00 and not after 22:00 by the device's clock; a tap opens the app, which offers
the update. And the reminder to weigh in (issues 504 and 513), from 08:00 and not after 22:00, on every day of the phone
that has no weighing yet, when the account has a profile: the app asks `GET /api/notifications?today=<its own day>` and
the server answers `weighInDay` (its older `weighIn`, the newest weighing being a week old, is what an app before issue
513 reads). It is told once a day, and a tap opens Progress. A weighing brought in from Health Connect counts once the
app has imported it: when the app is opened, or, where Health Connect gave the permission to read in the background, by
the check itself, which runs the import before it asks the server. Progress → Settings → Notifications has a switch for each, kept on the device: the update's is on until turned off, the weigh-in's is off
until turned on, and neither is told while off. Each has its Android notification channel (`updates`, the one the daily
update check had, so what the user set for it stays, and `weighIn`).
The other notifications of what was due today (offers ending, plan next week, dinner today, mark what you ate,
prepped food to throw away, account requests) went with the screens they opened (issue 478): the app no longer reads
their parts of `GET /api/notifications`, and its start deletes their channels, and with them what they left in the tray,
so the system's settings list only the two.

One WorkManager job (`NotificationWorker`) checks every four hours on any network, as Android allows, and once just
after 08:00 each day (`NotificationWindows`), since the periodic run's times are Android's and may never fall inside the
window; a debug build checks for the weigh-in too, only the update check is left out there. The check asks GitHub for
the release when the update's switch is on, and the server only while the weigh-in's switch is on and its window is open.
What decides (the switch, what was told already and the hours) is common code (`NotificationPlanner`); Android only
schedules, asks and posts. The check never shows an error: with no login, or no answer, nothing is told and the next run
asks again; a renewal of the login goes through the same exchange as the screens' (`LoginExchange`), one at a time and
quietly (see "Accounts and login").
Turning a switch on asks for the permission where Android needs it; while one is on and Android does not let the app
post, the card says so with "Open Android settings", read again each time the app resumes.

**Weight from Health Connect** (Android only, issue 506). Progress → Settings → Health Connect has a switch to read the
weighings a smart scale's app put into Health Connect; it is off until turned on and kept on the device. Turning it on
opens Health Connect's own screen for the permission to read weight and, on phones where Health Connect offers it
(`FEATURE_READ_HEALTH_DATA_IN_BACKGROUND`), to read in the background, so that the reminder's check can bring in today's
weighing (issue 513): the only permissions the app asks of Health Connect. It never writes there and does not ask for the
history, so Health Connect gives what was taken in the 30 days before the permission was first given, and what came after. Health Connect refuses to
ask for a permission of an app that does not say where it explains why it reads the data, which is
`HealthPermissionRationaleActivity`: one short text, in the app's language and theme. Where there is no Health Connect
(Android before 9, a work profile, or before Android 14 its app not installed) the card says so and the switch stays off;
when the permission is refused, or taken back in Health Connect, the card says so with "Open Health Connect"; with the switch
on and reading in the background not given or not offered it says that weighings are read only while the app is open (with the
same button where it can still be given), and the import works while the app is open as before; typing a weight
on Progress works in every case, and the web client has none of this.

While the switch is on and the permission given, the app brings the weighings in when it is opened and each time it comes
back to the front, through `PUT /api/weights/{date}` as a typed weight: for each day of the last 30 days (the device's own
days) that has no weighing in the app, the first weighing of that day (the earliest), in kg to one decimal; a day that has
one is never changed ("typed wins"), and Progress asks for its log again when a day was added. Every run reads those 30 days
again, so a weighing the scale's app hands over late still comes in. A day is on a list kept on the device once its weighing
was brought in or left alone, and is never looked at again: so a weighing removed in the app does not come back, and neither
does a typed one removed after Health Connect's was left alone for it. The list goes when the user logs out and its days
leave it when they are more than 30 days old. The rules are `HealthWeightImport` (common code, tested with a faked reader);
Android only reads (`AndroidHealthWeightSource`; `BackgroundHealthWeightSource` for the check, which reads nothing unless
reading in the background is given).

Emulator on this machine (`avdmanager` stores devices under `~/.config/.android/avd`, where the
emulator does not look by default; the emulator window needs X11, so on Wayland it runs through XWayland):

```bash
QT_QPA_PLATFORM=xcb ANDROID_AVD_HOME=$HOME/.config/.android/avd \
  ~/Android/Sdk/emulator/emulator -avd mealplanner_test
./gradlew :androidApp:installDebug
```

## API compatibility

Installed apps outlive server deployments: the server deploys itself the night after a merge, an app
only when the owner runs the Release workflow. The app skips JSON fields it does not know, but fails
on a field it needs that is missing, and on an enum value it does not know (the whole response then
fails to read). So, for a response or request that an installed app uses:

- Safe: a new optional field (with a default or `= null`), a new route, a new type.
- Not safe: removing or renaming a field, changing what a field means, a new required field, and a new
  value of an enum that the installed app knows (`Store`, `MealStatus`, `MealSlot`, ...). Put new data
  in new routes or types, and keep the old field for a release.

`ReleasedAppTest` (server) enforces this. It reads every response of the API with the shared API types as
they were at the latest release (read the tag in the header of the files under
`server/src/test/kotlin/dev/tobins/mealplanner/server/released/`, where they are frozen), and
checks that no enum the installed app reads is gone or has a value the frozen one lacks. An enum is read when it is
`@Serializable` or a field of a `@Serializable` frozen type holds it, directly, in a list or map, or through another type
(`Store` is a plain enum in `Offer`). One that no such type holds may gain a value, as `LabelSource.Origin`, whose value
travels as text in `LabelNutrition.source` (issue 720), and may be gone unless the app reads it as text (issue 733). A
pull request that breaks the rule fails `:server:test`.

A field of a response may go once the server no longer fills it and every supported release reads it with a default,
which then stands in for it; issue 518 did so for the fields of the features issue 479 removed. An enum the installed app
reads stays as long as a frozen release has it, whether or not the server still sends it. One it does not read may go
from `shared` while its frozen copy stays in `released/`, as three enums of the features issue 479 removed did in
issue 733. The check cannot see where an enum's value travels as text, in a string field or a route's path or query, so
the test names such enums (`readAsText`, today `LabelSource.Origin`) and refuses one of them that is gone. An enum whose
values travel as text belongs in that list; one not named there is not protected, so before removing an enum that is not
read, check the installed app's calls for its names and values.

When the owner drops support for installs from before a named release, the pull request that removes their routes also
removes the `ReleasedAppTest` checks that call them, and `released/` stays as frozen. Issue 479 did so for the routes of
the features the app lost in issue 478, which only installs before v0.1.16 called; every route v0.1.16 calls stays, and
`GET /api/notifications` answers the weigh-in alone (`weighIn`, and `weighInDay` when the app sends `?today=`), with the
other facts empty. Issue 772 did so for the old log (`/api/days`, `/api/log`) and the two routes that set the rotation,
which no app from v0.1.16 on calls (`git grep` over `composeApp` and `androidApp` at each tag from v0.1.16 to v0.1.23
finds none): `ReleasedAppTest` lost its reads of them and kept its checks of the routes it reads next to them, and the
types only they answered went from `shared` (`DayView`, `LogEntry` and the meals of the plan it held), while `MealStatus`
stays, as v0.1.23 has it.

The app's `ApiClient` turns an unknown enum value into the field's default, so a new value is safe for an
app from the first release after v0.1.3 on, for a field that has a default; a list of enums is not covered.
Give enum fields added from now on a default, or make them nullable. The rule above holds until then.

After an app release: `scripts/freeze-api.sh vX.Y.Z`, commit the result. The script copies `api/*.kt`,
`Health.kt` and what they import from elsewhere (`recipes/ParsedRecipe.kt`, `units/UnitTable.kt`,
`planner/PortionRange.kt`), and fails when a frozen file imports something it did not copy; add that file to
the list in the script. The history of single fields is in
the test and in `git log`, not here.

## The app's look

The look is the redesign approved on 9 December 2026 (`docs/design/redesign/`, issue 480): deep forest green buttons, cards and
fields without a drawn border (a hairline shadow), a slightly green ground, and a dark mode of its own. `ui/Theme.kt` holds the
colour roles of that README for light and dark (Material's slots, and `MaterialTheme.appColors` for the roles Material has none
for: soft green, offer, the four nutrient colours), the type scale and the corners; `ui/Controls.kt` holds the card, the buttons,
the text field and the bottom bar, which screens use instead of Material's `Card`, `Button`, `OutlinedButton` and
`OutlinedTextField`. A screen writes no colour or border of its own (`ScreensWriteNoColourTest`), and every text and background pair
keeps a contrast of 4.5:1 in both modes (`ThemeTest`). Every text field says what it asks of the keyboard, `Typing.Sentence` (a name or a sentence starts with a capital) or `Typing.Plain` (a search, an ingredient line, a tag, an address, a barcode, a number), and a new field without one fails `TextFieldsSayTheirKeyboardTest`. Text is set in Inter, bundled with the app (`composeApp/src/commonMain/composeResources/font`,
a Latin subset of Inter 4.1 under the SIL Open Font License, whose text lies next to the files): nothing is downloaded when
the app runs, on Android or in the browser. Where the device offers them, Android may still replace the colour palette by the
wallpaper's (not yet decided, issue 464); the other roles, the type and the corners stay the app's.

## Screenshot tests

Layout is checked without an emulator: `ScreenshotTest` (`composeApp/src/androidHostTest`) renders the
the diary (a day of three groups, also in Dutch, an empty day, the sheet of an entry with "Edit food", the sheet of an entry
also in Dutch and at font scale 2, a meal's menu also in Dutch, and the bar after a copy), the log-food screen on each of its three lists with something picked (Recent also in Dutch and at font scale 2, and a search with the pencil of "Edit food") and its amount sheet (also in Dutch and at font scale 2), Shopping (the short list with suggestions and a card per store, also in Dutch and at font scale 2, with nothing picked, with "Probably at home" closed and open, with one stop and with two (offers of other stores named under "Any store"; also in Dutch, one also at font scale 2), with foods set for every week, the sheet that sets them and the bar after, also in Dutch, with a row that asks which food it is, its sheet and the bar after, also in Dutch, with ticked rows that need more, also in Dutch and at font scale 2, and with prices: with and without rows that have none, and with ticked rows that need more, each also in Dutch, the first also at font scale 2), Recipes (on each choice, selecting several, and in Dutch), the recipe bank, a recipe's page from it (also in Dutch) and the cooking-site dialog's choices, a recipe's page (also in Dutch, and picked; and one of mine without a photo, with "Add a photo", also in Dutch), its menu (also in Dutch, and of a recipe that is not a meal), the choices of its photo (also in Dutch), the bar with "Undo" after "Duplicate" and after "Delete" (each also in Dutch), "Copy one of mine" (also in Dutch), cook mode (also in Dutch, and with rows ticked), the request to Claude or ChatGPT (as a phone shows it, whole in English and Dutch, and at font scale 2, with the offers of the foods I use; and with "All offers" and with "None", each in English and Dutch), the recipe editor (a recipe taken from the cooking site with a row that is not counted, also in Dutch and at font scale 2; empty, for a new recipe, also in Dutch; on "Whole recipe" and scrolled down to the slim bar, each also in Dutch; the sheet "Which food is …?" of that row, also in Dutch, and the dialog of a group's heading with "Remove group", also in Dutch, and of "New group"; adding an ingredient: the search with the foods used lately, with an amount and a food typed and with nothing found, and the amount sheet of a food picked, of a counted row and of a row with a unit of its own (both with the field of the recipe's own words, and that field emptied), and "Another food" over it, each also in Dutch), the new-food form (a barcode found at AH with the fibre to check, one nobody knows, the label typed also in Dutch, a photo of the label before, read (also in Dutch) and with nothing read, what keeps saving off, its two buttons with only a name and the kcal typed (also in Dutch, and at font scale 2 in English and Dutch), the question about a barcode another of my foods has (also in Dutch), the amount sheet "Save and log" opens on Log food (also in Dutch), and a saved food being edited, also in Dutch), the product form (also in Dutch and at font scale 2, and new with what keeps Save off; and its lookup at AH, what it found and the form filled with the one picked, each also in Dutch and at font scale 2), the comparison of products (the list under Best mix with each score, a product's sheet and the side-by-side table, both with the "Score", in English and Dutch), Progress, the profile (in English and Dutch),
the Recipes tab (also in Dutch, without a store chosen, and with no recipes) and a recipe's page (also picked, and in Dutch),
Settings (also what an extra store must save: each kind of amount, one that could not be saved, in Dutch and at font scale 2) and login screens (the login with a known server, refused as outside the group (also in Dutch), and with the address asked for), the "Not this ingredient" list of Settings (also in Dutch and at font scale 2), the Notifications card (in English and Dutch, with notifications refused by Android, at font scale 2 in both languages), the empty state of Recipes, and the whole app shell (with the bottom bar, logged in
with a fake session) on the JVM with Robolectric and Roborazzi, and compares each with its picture in
`composeApp/src/androidHostTest/screenshots`. The screens talk to `FakeBackend`, a local server with fixed
sample data, with the date, time zone and locale (English, UK) fixed, so a picture only changes when the
UI does. A `Shot` with `dutch = true` is taken in Dutch (the screens whose Dutch texts are the longest). Every screen is taken twice: 360 dp wide, font scale 1.3, light (where text is cut off first) and
411 dp, font scale 1.0, dark. A screen that scrolls is rendered as tall as its content (the `heightDp` of its
`Shot`), so what is below the first screenful is checked too. The pictures are saved at half size to keep the
repository small.

```bash
./gradlew :composeApp:verifyScreenshots   # fails when a picture differs; ~15 s once built
./gradlew :composeApp:recordScreenshots   # when the change is intended: rewrite the pictures, then commit them
```

Name the task on the command line as above: running the test from the IDE's gutter icon does not record or
verify anything, because the switch is read from the requested Gradle tasks.

After a failure `composeApp/build/outputs/roborazzi` holds `*_actual.png` (the new picture) and `*_compare.png`
(reference, difference, new, side by side); in CI they are the artifact `screenshot-differences`. A pull
request that changes how a screen looks shows the changed pictures in its diff; that diff is the record of a
design change, so pull requests and tickets do not need screenshots attached. A new screen or a new
variant goes into the `Shot` enum or the `Look`s in `ScreenshotTest`. The emulator remains for flows such
as the login and updates. `allTests` leaves these tests out.

The other host tests drive the screens against `FakeBackend` too. A screen fills in from several answers that
come in any order, so a test waits for the node it asserts on (or for a call the fake has answered), never for
time and never for a call it merely received (issue 306). Every such test makes its rule with
`androidx.compose.ui.test.junit4.v2` (`ComposeTestRulesTest` checks it): the older rules of `junit4` let the
screen's coroutines and the Recomposer go on in Ktor's thread, so an answer that came while a list was composed
for the first time could be missed for good (issue 732). With `v2` they run on the main thread, as in the app.

Robolectric runs offline. It would fetch the `android-all-instrumented` jar of the SDK the tests run at
(`15-robolectric-14663667-2-i7` for SDK 35) from Maven Central when the first test starts, and a failed
fetch failed every Robolectric test of the run (issue 239). `gradle/robolectric.gradle.kts`, applied by the
root build to every module with Robolectric among its dependencies, resolves that jar as a normal Gradle
dependency (`robolectric-android-all` in `gradle/libs.versions.toml`, so Gradle's retries and the CI cache
apply and a failure says so at dependency resolution) and sets `robolectric.offline`. A new Robolectric
version, or a test at another SDK (`@Config(sdk = ...)`), needs the matching `android-all-instrumented`
version in the catalog; without it the test fails at once, naming the missing jar. See also [CI](#ci).

## Database changes

The schema lives in `server/src/main/sqldelight/.../db/*.sq` and always describes the current
version. Every change also needs a migration file `N.sqm` (version N to N+1) next to it; the server
applies pending migrations on start. `MigrationTest` builds a version 1 database from
`server/src/test/resources/schema/v1.sql` and checks it ends up identical to a fresh one.

The files are read with SQLite 3.35's grammar (the SQLDelight dialect in `server/build.gradle.kts`; the server runs the
newer SQLite its driver brings), so a migration drops a column in place with `ALTER TABLE ... DROP COLUMN` (`36.sqm`,
issue 518) when the column is in no key, index, constraint, view or trigger. A table that changes otherwise is rebuilt,
and only one that no other table refers to: dropping a table another refers to would cascade.

## Working on issues with Claude Code

`main` takes pull requests with green checks only, also from the owner's terminal.

Changes go through a pull request: an issue is implemented on a branch `issue-<n>-…` in its own git
worktree, CI runs on the pull request, and a reviewer that knows nothing about how the code was
written checks it against the issue and squash-merges it. In Claude Code, `/work-issues 27 21`
runs that for the given issues; the session you type it in directs the work and the sub-agents in
`.claude/agents/` do it:

| Agent | Model, effort | Does |
|---|---|---|
| `coder` | Sonnet, medium | One well-scoped issue, opens the pull request |
| `coder-deep` | Opus, high | The same for schema migrations, login, account separation, concurrency, cross-module refactors |
| `reviewer` | Sonnet, high (Opus for `coder-deep`'s work) | Checks a pull request against its issue; merges when all is met and CI is green |
| `merger` | Sonnet, medium | Works out the order for pull requests that wait for you, and on your approval merges them, rebases the rest in between and, when you ask for it, starts the app release afterwards |
| `emulator-tester` | Sonnet, medium | Looks at a UI change on the Android emulator |
| `qa` | Sonnet, high | Tests the whole app on the emulator and files what it finds as issues labelled `qa`, with a report |
| `ci-triage` | Haiku, low | Finds the first real error of a failed build |
| `price-auditor` | Sonnet, medium | Flags wrongly matched AH prices |

Issues whose files don't overlap run side by side (three at most); others one after the other.
The reviewer never merges changes to the workflows, signing or `.claude/`, and nothing releases:
that stays manual, below. A merged server change is live the next night (see `docs/deploy.md`), the
app only after a release, so every pull request states whether the app must be released: the
reviewer labels those `needs-app-release`, reports it first, and leaves a pull request whose server
change would break the installed app for you to merge together with a release. When several wait, the `merger` agent says in
which order they must go (a pull request built on another one merges after it), and once you say
which ones to merge it merges them and fixes the conflicts in between; ask for a release in the
same breath and it starts the Release workflow once CI on `main` is green. Only the reviewer and the
merger can run `gh pr merge`, and only the merger can start the release, which it does without a further prompt when you asked for
one beforehand
(`.claude/hooks/gate-pr-merge.sh`).

### What the agents cost

`scripts/agent-cost` (Python 3, nothing to install) reads the transcripts Claude Code keeps of the
sub-agent runs of a session and prints, per agent type: runs, tokens (fresh input, cache write,
cache read, output), the context at the first request, requests per run, the peak context, where
the tool results came from (Read, Grep/Glob, shell reads, `gh`, git, Gradle) and repeat reads of a
file. The cost is what the agents' tool lists and briefs are judged by: most of it is the context
size times the number of requests, not the text read.

```
scripts/agent-cost                      # newest session of the project you run it in
scripts/agent-cost --agent coder --since 2026-11-17T00:00:00Z --tools
scripts/agent-cost --json               # for comparing runs by machine
scripts/agent-cost --self-test          # on made-up lines, no transcripts needed
```

It prints counts only, writes nothing and skips lines it does not understand. The cost column is
in relative units from the list-price ratios at the top of the script, not weighted by model: use
it to compare runs of the same agent, not to read a bill.

Baseline of 2026-11-16 (189 sub-agent runs of one long session, issue #172):

| Agent | Runs | Context at first request | Requests per run (median / max) | Peak context (median / max) |
|---|---|---|---|---|
| `coder` | 46 | 32 k | 36 / 133 | 101 k / 345 k |
| `coder-deep` | 25 | 33 k | 76 / 209 | 232 k / 481 k |
| `reviewer` | 96 | 6 k | 14 / 42 | 40 k / 124 k |
| `emulator-tester` | 14 | 7 k | 46 / 103 | 90 k / 240 k |
| `architect` | 2 | 8 k | 46 / 56 | 338 k / 426 k |

Of the text the tools returned, 40% was files read or searched through the shell, 24% the Read
tool, 12% `gh`.

### A map of the code for the agents

`scripts/code-map` (Python 3, nothing to install) prints a map of the checked-out tree, so it is
never stale and never committed: per module and source set the Kotlin files with their line
counts and, under each, its top-level declarations (and the public and internal functions of a
class) with line number and the first sentence of the KDoc; for `.sq` files the tables and the
queries; of the migrations only the newest number. The agents' briefs tell them to start from it
instead of `find` and `grep -r`. Declarations are found with regular expressions, not a parser:
those inside strings and comments, private and nested ones, and `override` members are left out.

```
scripts/code-map                        # every file with its line count (under 200 lines)
scripts/code-map server                 # declarations of a module, or of a path inside one
scripts/code-map --files shared         # files and line counts only
scripts/code-map --grep recipeBank      # declarations whose name contains this, with file and line
scripts/code-map --tests composeApp     # include the test sources, left out by default
scripts/code-map --self-test            # on made-up sources
```

### Helpers for testing on the emulator

`scripts/emulator/` holds what the `emulator-tester` and `qa` agents use instead of writing their
own each run: `tap.sh` (taps the clickable node whose whole text matches, then prints the screen),
`texts.sh`, `shot.sh`, `seed-recipes.py` (recipes with amounts for a test account) and
`with-clock.sh` (server and dev login provider on another day). Each has a self-test that needs no
emulator; `scripts/emulator/README.md` says how to run them.

## CI

`.github/workflows/ci.yml` runs on every push to `main` and every pull request: the jobs `test`, `android`,
`screenshots`, `server-jar` and `scripts` side by side, then `image`. A run's result must depend on the commit
and on nothing else (issue 306). A failure that is not the commit's fault is recorded in that issue with its
run id and its cause is removed; a job is not re-run to get a green check.

What a run takes from outside the repository, and what holds each still:

- **Maven artifacts** (Google, Maven Central; Robolectric's jar also from Google's mirror of Central): resolved
  by Gradle and cached by `gradle/actions/setup-gradle`. Robolectric runs offline (see
  [Screenshot tests](#screenshot-tests)).
- **Node.js and yarn**: downloaded by the Kotlin plugin through Gradle, at versions the Kotlin version fixes.
- **npm packages for Wasm**, from the npm registry by yarn, each checked against the integrity hash of its lock
  entry. Two installs: the Kotlin plugin's tooling (webpack, Karma, Mocha; locked by the plugin's own
  `yarn.lock`) into `~/.kotlin/kotlin-npm-tooling`, and the project's packages (`kotlin-js-store/wasm/yarn.lock`)
  into `build/wasm`. A lock that would change fails `kotlinWasmStoreYarnLock`. They run one at a time (the
  build service `OneYarnAtATime` in the root build file): the plugin makes concurrent yarns wait for each
  other with `--mutex network`, and a yarn that waits over a minute quits, reporting success, without
  installing anything, which left `@js-joda/core` and `ws` out of CI builds whose tooling install was slow
  (issue 306). `verifyWasmNpmInstall` checks before webpack and before every Wasm browser test that each
  package of `kotlin-js-store/wasm/yarn.lock` is in `build/wasm/node_modules`, and fails with a message
  saying so. Another build on the same machine can still hold yarn's mutex that long; locally, delete
  `build/wasm` and build again. In CI the tooling and yarn's cache come from a cache entry keyed on
  `gradle/libs.versions.toml` and that lock, so the registry is needed only when one of them changes. Only
  the `test` job saves it, at its end, when everything before passed, its browser tests included, and
  `scripts/verify-npm-tree` finds every package the tooling's own `yarn.lock` requires at its locked version;
  `server-jar` only restores it. Both check a restored tree the same way, and one that is not whole is removed
  with a warning and installed afresh, so a bad entry cannot decide a run. After a key change neither job has
  a cache: each installs from the registry, as before, and the `test` job saves the new entry.
- **The browser** for the Wasm tests: Chrome for Testing at the version `CHROME_VERSION` in the `test` job.
  Its zip is downloaded only when the cache has no copy (a retry says "retrying the download", with the
  attempt), and checked against `CHROME_SHA256` on every run, cached or not, before it is unpacked and handed
  to Karma as `CHROME_BIN`, with its setuid sandbox helper (`CHROME_DEVEL_SANDBOX`: Ubuntu forbids the user
  namespaces of Chrome's other sandbox). A new version needs both values (the hash of `chrome-linux64.zip`).
  Locally Karma uses the Chrome it finds, or `CHROME_BIN`. The second test step runs in that same Chrome:
  `scripts/without-network` hands its command the caller's environment, which the runner's `sudo` would reset
  (`scripts/without-network --self-test` checks it).
- **The JDK** is the latest Temurin 17 that `actions/setup-java` offers, and Gradle the wrapper's; each Gradle
  job prints them first (`./gradlew --version`), the `test` job also the browser's version.
- **No test reaches the network.** Tests that need a server start one on the loopback; the one that checks
  a failing fetch of the cooking site points at `127.0.0.1:1`, where nothing listens, and logs JGit's
  "connection failed" on purpose. CI checks every test it runs: after the tests pass, the `test`, `android` and
  `screenshots` jobs run them again offline (`./gradlew --stop`, then `scripts/without-network`, a network
  namespace with only the loopback), with nothing they need left to fetch: the tasks of `allTests`, `server`'s
  tests, `:androidApp:testDebugUnitTest` and `:composeApp:verifyScreenshots`.

A failed test prints its message and stack in the log (`exceptionFormat = FULL` for every test task in the
root build file): a browser test's failure used to show only its class, `Error` for a Mocha timeout.
A Wasm browser test of `composeApp` has 20 seconds, not Mocha's default 2 (`composeApp/karma.config.d/mocha-timeout.js`):
it waits for a real browser to draw, and the limit ends a hung test, it does not measure speed. It never waits a fixed
time: it waits for the condition it needs (`TestDeadline`, 10 seconds for all its steps) and fails naming that condition.

## Releases

Releases are made by hand, not on every commit: Actions → **Release** → Run workflow, on `main`.
The workflow checks that CI passed for that commit, builds a signed APK, tags the commit `vX.Y.Z`
and publishes a GitHub release with `mealplanner-vX.Y.Z.apk` attached. Leave the version empty to
raise the patch number of the latest tag (the first release is `0.1.0`), or enter one such as
`0.2.0`. The version code is derived from it (`1.2.3` → 10203), so later releases install as
updates. The release's notes are written by `scripts/release-notes.sh`: one line per squash commit
title since the previous `v*` tag (newest first), without the references at its end (` (#n)`,
` (Closes #n)`, ` (Refs #n)`, also with several numbers). The title alone decides: every merged change gets a
line, also one that only changes the server, except a title that starts with `Internal: ` (a change nobody
using the app can notice: tests, refactors, tooling) or with `Freeze the API of`. The commit's files and
body are not read. The app shows them under "What's new"
where it offers the update; a release without notes is offered without that heading. Only an app that
already has this feature shows them, so the first release that displays notes is the one after it.
The script is tested by `scripts/test-release-notes.sh`, which CI runs in the `scripts` job.

The release APK carries native code (the label reader's Tesseract, the camera's image libraries) for 64-bit ARM
(`arm64-v8a`) only, which keeps it at about 29 MB instead of 51 MB. It runs on every phone with a 64-bit ARM
processor, which is every current Android phone; a phone with a 32-bit processor (`armeabi-v7a`) or an x86 one
cannot install it. A debug build keeps all four types, so it installs on the emulator (x86_64) and reads a label there.
`verifyReleaseNativeLibsConfig` and `verifyDebugNativeLibsConfig` check the `abiFilters` of the build type, and
`verifyReleaseNativeLibs` and `verifyDebugNativeLibs` the built APK (a release with a folder under `lib/` other than
`arm64-v8a`, a debug build without `x86_64`); every `assemble` of the variant runs them, so CI, which builds the debug
APK only, runs the configuration check of both variants and the APK check of the debug build (a release APK is
checked when one is built, as the Release workflow does).

One-time setup: `scripts/create-release-key.sh` creates the signing key in
`~/.android/mealplanner-release.jks`, adds the `mealplanner.*` signing properties to
`~/.gradle/gradle.properties` and stores the key in the repo's GitHub secrets
(`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`). Back up the keystore
and its password: Android only installs an update signed with the same key. The server's address, which
a release has built in, is the secret `MEALPLANNER_DEFAULT_SERVER` (e.g. `https://mealplanner.example.nl`):
add it under Settings → Secrets and variables → Actions. The workflow passes it as `-PreleaseServerUrl`
and stops when it is missing or not an `https://` address; it is kept out of this public repository.
`scripts/backup-release-key.sh` (run in a terminal) stores both in Bitwarden as the secure note
`mealplanner-android-signing` and checks the copy; the note says how to restore it.

Installed release builds update themselves: on start, from Settings → Check for updates, and
every few hours in the background (a notification, which Settings → Notifications can turn off), the app looks at the latest GitHub release. If it
is newer, **Update** downloads the APK and Android installs it over the current app; Android asks
once to allow installs from the app. Debug builds don't check, since a release can't replace them.

With those properties set, `./gradlew :androidApp:assembleRelease` also builds a signed
`androidApp/build/outputs/apk/release/androidApp-release.apk` locally. `-PreleaseServerUrl=https://mealplanner.example.nl`
builds a server's address into it: a fresh install opens that server's login page at once, and the App
Link (`/app/login`) is for that host. The address is not kept in this public repository. Without it a
release asks for the address on its login screen, as a debug build does, and the login comes back
through `/app/login`'s forward to the app's own scheme. It only talks HTTPS. A release and a debug build cannot be
installed side by side: they share the application id but not the signing key.

## Server configuration

| Variable | Default | Meaning |
|---|---|---|
| `MEALPLANNER_OIDC_ISSUER` | unset | OpenID Connect issuer whose access tokens are accepted, e.g. `https://authelia.example.nl`; without it nobody can log in |
| `MEALPLANNER_OIDC_CLIENT_ID` | `mealplanner` | The app's client id at the issuer |
| `MEALPLANNER_OIDC_GROUP` | unset | Only accounts whose access token lists this group (`groups` claim) may use the server; unset: every account of the issuer. Switch it on only as `docs/deploy.md`, "Who may use it", says, or people are locked out |
| `MEALPLANNER_PRODUCT_DAYS` | `7` | How long the stores' products fetched for a word in the comparison are answered without asking the store again, in whole days (1 or more; anything else stops the server at start). Older, they are fetched again when the word is asked. See "Comparing a food's products (server)" |
| `MEALPLANNER_PRODUCT_VALUES_DAYS` | `90` | How long a product's nutrition values in the comparison are kept and not fetched again, in whole days (1 or more; anything else stops the server at start). Older, they are fetched again at the next word that lists the product. See "Comparing a food's products (server)" |
| `MEALPLANNER_FETCH_AHEAD` | on | Set to `off` (or `false`, `0`) to stop fetching the products of the foods the accounts use at night. See "Comparing a food's products (server)", "Fetched ahead at night" |
| `MEALPLANNER_FETCH_AHEAD_HOUR` | `4` | The hour (0 to 23, in the server's time zone, Amsterdam) at which the night's fetch ahead starts; anything else stops the server at start |
| `MEALPLANNER_FETCH_AHEAD_WORDS` | `50` | The most words the night's fetch ahead fetches at each store in a night (1 or more; anything else stops the server at start). A new word costs AH up to 19 calls, half a second apart |
| `MEALPLANNER_LOGIN_DAYS` | `90` | How long the server's own login of a device lasts since it was last used, in whole days (1 or more; anything else stops the server at start). Every use renews it. See "The server's own login" and `docs/deploy.md`, "How long a login lasts, and ending one", for how the owner ends an account's logins |
| `MEALPLANNER_OWNER` | unset | Username that claims the data from before accounts; unset: the first login |
| `MEALPLANNER_ANDROID_CERTS` | unset | SHA-256 fingerprints of the app's signing certificates, for `assetlinks.json` |
| `MEALPLANNER_DATA_DIR` | the database's directory | Where per-account cooking repo clones go (and the server's, without `COOKING_REPO_PATH`) |
| `MEALPLANNER_IMAGE_DIR` | `recipe-images` in the database's directory | Where web-sized copies of the cooking sites' recipe pictures go, one folder per account (the photos an account gives its recipes are in the database). Keep it on the same persistent volume as the database: the database says which copies exist |
| `PORT` | `8080` | Listen port |
| `MEALPLANNER_DB_URL` | `jdbc:sqlite:.runtime/mealplanner.db` | SQLite database |
| `COOKING_REPO_URL` | unset | The server's cooking site: the recipe bank of every account that has not chosen another site or none in the app; cloned once and re-synced every six hours. Shown to accounts other than the owner without its user name or password |
| `COOKING_REPO_PATH` | `.runtime/cooking` with a URL | The server's checkout of that site; without `COOKING_REPO_URL` it is used as is (and synced only when asked) |
| `COOKING_REPO_SHARED` | on | Set to `0` (or `off`, `false`) to keep the server's cooking site to the owner, as before issue 208; other accounts then set a site of their own or have none |
| `COOKING_REPO_FETCH_INTERVAL_MINUTES` | `5` | The least time between two fetches of the server's cooking site, which any account's Sync asks for while the others' imports wait; a Sync within it imports the clone as it is. `0` fetches on every Sync. A value that is not a whole number of minutes stops the server at start |
| `MEALPLANNER_FETCH_OFFERS` | on | Set to `off` to stop fetching store offers and regular prices in the background |
| `MEALPLANNER_OPENFOODFACTS_CONTACT` | unset | How Open Food Facts can reach whoever runs the server (an e-mail address or a web page), sent in the `User-Agent` its terms ask for (`MealPlanner/<version> (<contact>)`). Unset: a barcode AH cannot answer is not looked up at Open Food Facts, and the product form says so. See "An ingredient's nutrition and its portions" and `docs/data-sources.md` |
| `MEALPLANNER_READ_LINKS` | on | Set to `off` (or `false`, `0`) and the server does not fetch the pages of links pasted in "Paste a recipe": `POST /api/recipes/link` answers 503 `links_off` and the app says that links are not read on this server and the text can be pasted. See "Reading a link" and `docs/deploy.md` |
| `NEVO_CSV_PATH` | unset | NEVO main csv (`NEVO2025_v9.0.csv`). Imported on first start; `POST /api/foods/import` re-imports |

The NEVO dataset is not in this repository (see `docs/data-sources.md`). Keep it under `data/`,
which is ignored by git.

`shared`'s `CookingRepoParseTest` parses every page of the cooking repo. It looks in
`../cooking`, or wherever `-PcookingRepo=<path>` points, and is skipped when that is missing.

API overview: `/api/recipes` (my recipes; `POST` and `PUT /api/recipes/{id}` with the ingredients as `lines`,
each with the catalogue ingredient it is, or as the text of the import format, see "A recipe's lines and their
ingredients"; `PUT` and `DELETE` also for a recipe taken from the cooking site, the account's own copy; `POST /api/recipes/lines` looks lines up without saving; `POST /api/recipes/link` reads the recipe of a linked page without saving, see "Reading a link";
`POST /api/recipes/{id}/copy`, `/delete` and `/restore` for "Duplicate" and "Delete" with "Undo";
`GET /api/recipes/bank` the bank, `PUT /api/recipes/{id}/added` with
`{"added": true, "inRotation": true}` answering the recipe, `PUT /api/recipes/added` with `{"ids": [1, 2, 3], ...}` for
many at once answering my recipes; see "Recipes: the bank, my recipes and the rotation"; `GET /api/recipes/ranked`, see "Picks and
recipes on offer"), `/api/picks/{weekStart}` (the week's picks, same section), `/api/sync/cooking`, `/api/foods` (NEVO
search), `/api/ingredients` (catalogue), `/api/products` (a product's label looked up at AH and Open Food Facts, saving
nothing; see "An ingredient's nutrition and its portions"; `GET /api/products/compare` a word's products at the stores
with their values, stored for every account, and `PUT`/`DELETE /api/products/{store}/{id}/verdict` the account's own
verdict on one, see "Comparing a food's products (server)"), `/api/ingredients/sections` (each ingredient's shop section,
which orders the shopping list; `PUT /api/ingredients/{id}/section` corrects one for the account), `/api/mappings`
(links from recipe ingredient texts to catalogue ingredients), `/api/profile` (body data, daily targets and the portion
range; see "Portion per meal"), `/api/shops` (the stores the account shops at, `stores`, where only their offers count for costs, picks
and the list, and what an extra store must save to be a stop on the list, `leastSaving`; a `PUT` without `leastSaving`, as an
app from before it sends, leaves that as it is, and one without `stores` goes back to every store), `/api/shopping/{weekStart}` (the shopping list of the picks with its ticks, own items, suggestions to
stock up, foods to buy though probably at home, foods always at home or always to buy and the products taken for its foods, see "The shopping list of the picks"), `/api/diary` and `/api/combos` (what was eaten, see "The diary"),
`/api/diary/week/{date}` (a week for Progress),
`/api/notifications` (the weigh-in that is due, see "Android app", "Notifications"),
`/api/weights` (weight log, trend and target suggestion, see "The suggested calorie target"; the newest weighing is the profile's weight, so the targets follow it:
a weighing for an earlier day leaves the profile alone, and removing the newest one gives the profile the weight of the newest
one left. Removing the only one keeps the profile's weight, as what it was before is not stored), `/api/offers` (weekly store offers;
`POST /api/offers/refresh` fetches them now; today's offers carry whether each of the
account's offers is a good deal by its own pack's price history (`Offer.verdict`), and `GET /api/offers/verdicts` gives
the verdicts with what they rest on, for reading; see `docs/data-sources.md`, "Is it a good deal?"; `GET`, `PUT` and
`DELETE /api/offers/exclusions` keep the offers the account said are not one of its ingredients, see "Which ingredient an
offer is for" there) and `/api/prices` (regular AH prices per ingredient, the
baseline for costing recipes; `POST /api/prices/refresh` starts a lookup).

Ingredient texts are linked without manual work where the match is clear: through the default
catalogue in `server/src/main/resources/catalogue-seed.csv` (common ingredients, their NEVO food,
typical weights, and negligible items such as spices), and when a text is exactly the name of one
NEVO food. Only the rest is listed to link (`/api/mappings/unmapped`), and the linked texts whose piece or part has no weight; the app
links a line in the recipe editor and on the shopping list (see "Which food a row is").

External data sources (store offers, nutrition data) are described in `docs/data-sources.md`.
