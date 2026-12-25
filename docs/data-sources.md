# External data sources

Findings from the Phase 0 spikes, checked on 2026-11-12. None of the store sources is an
official API, so each can change without notice.

## Store offers

| Store | Source | What it gives | Notes |
|---|---|---|---|
| AH | App API on `api.ah.nl` | Product, bonus mechanism ("2 voor 2.49"), price, price before bonus, bonus dates, category | Works anonymously |
| Jumbo | Offers page `www.jumbo.com/aanbiedingen/nu` | Promotion title, subtitle, tag text ("voor 9,99", "2e gratis"), start and end date | Promotion level, no original price |
| Lidl | Offers page `www.lidl.nl/c/aanbiedingen/…` | Product, price, pack size, in-store dates, category | Lidl Plus price with the shelf price as old price, on about half of the food tiles |

How the server uses them (`server/src/main/kotlin/.../prices/offers/`): every six hours it fetches each
store whose last successful fetch is over a day old; `POST /api/offers/refresh` fetches all at once.
A store that fails keeps its previous offers and reports the error under `/api/offers`. When that error cannot be recorded either (the database stayed
busy), it is only logged and the next store is fetched all the same; `/health/data` shows the store as
stale once its last success is old enough. A round that fails altogether is logged and the loop runs again at its next time (every six hours); so do the price lookup and the cooking sync, each on its own schedule. Each successful
fetch is also kept in the price history (see "Price history" below). Parsers are
tested against trimmed real responses in `server/src/test/resources/offers/`; the live check is
`LIVE_OFFERS=1 ./gradlew :server:test --tests '*OfferSourcesTest.liveStores'`.
On 2026-11-13 it returned 111 AH, 137 Jumbo and 39 Lidl offers.

### A changed page cannot wipe the stored offers
Before a store's offers are replaced, the result is compared with what is stored. It is refused, and
the stored offers kept, when it holds no offers, or fewer than a third of the stored offers that are
still valid today (both numbers are in the message). A store whose stored offers have all ended takes
any result. A refusal records the message as the store's error under `/api/offers`, writes an error to
the server log (so the nightly refresh does not fail silently) and nothing to the price history; the
other stores are fetched and stored as usual. A third is judgement: a quiet week is rarely that small, a
changed page usually yields none or a handful. A truly small week after a big one is refused once and
accepted the next time, once the big week's offers have ended: that is the price of the guard.

### AH
1. `POST /mobile-auth/v1/auth/token/anonymous` with body `{"clientId":"appie"}` returns an
   access token valid for about a week.
2. `GET /mobile-services/product/search/v2?query=&filters=bonus%3Dtrue&size=…&page=…` with
   `Authorization: Bearer <token>`, `x-application: AHWEBSHOP` and an `Appie/…` user agent.
3. The week's sections come from `GET /mobile-services/bonuspage/v3/metadata`: under
   `periods[0].tabs[].urlMetadataList[]`, the entries with `bonusType` `NATIONAL` (food categories
   only; drugstore, household and partner shops are skipped). Each `url` is fetched under
   `/mobile-services/` and holds `bonusGroupOrProducts`: a `product`, or a `bonusGroup` covering
   several products (no single price).
4. Relevant product fields: `title`, `salesUnitSize`, `isBonus`, `bonusMechanism`,
   `currentPrice`, `priceBeforeBonus`, `bonusStartDate`, `bonusEndDate`, `mainCategory`, `subCategory`,
   `images` (see "Product pictures" below).

The product search with `filters=bonus%3Dtrue` also works but is capped at 10,000 results.
"Volume voordeel" entries (3–5% off multi-packs) are flagged as bonus and should be filtered out.

### Jumbo
The old `mobileapi.jumbo.com` endpoints return 404. The offers page embeds its data in
`<script id="__NUXT_DATA__">`: a flat JSON array in which objects refer to other entries by
index. Promotion objects have `title`, `subtitle`, `tags[].text`, `start.iso`, `end.iso`, `url`,
`image`.
The page also lists the promotions by aisle ("Per gangpad": objects with `title` and `promotions`, 19 aisles on
2026-12-16, from "Aardappelen, groente en fruit" to "Huishouden en dieren"); the aisle is kept as the offer's `category`.
A promotion listed in no aisle has none. "Overig" is the liquor shop.
The site's GraphQL endpoint (`www.jumbo.com/api/graphql`) searches products and gives their nutrition: see "Jumbo:
search and product data" below.

### Lidl
Each product tile on the offers page carries a `data-grid-data` attribute holding HTML-escaped
JSON: `fullTitle`, `price.price` (the shelf price), `price.packaging.text`, `storeStartDate`,
`storeEndDate` (Unix seconds), `category`, `keyfacts.wonCategoryPrimary`, `image`. The page holds only
the week's tiles (47 on 2026-11-13, 46 on 2026-11-15) and makes no paging request. Only the
tile categories `Food` and `F+V` are used. Tiles without `storeStartDate` are regular-priced items
with a Lidl Plus app discount, and are skipped.

A tile's top-level `price` never has a saving (no `oldPrice`, no `discountText` but "Actie" on 2026-12-16); the
saving is in `regionsPrices`, per region. The six regions share one price id and the tile holds region `"1"` only,
so the parser reads that one, else the first region listed. It holds `currentPrice` (the shelf price) and, for
29 of the 59 food tiles of the week of 2026-12-14, `currentLidlPlusPrice`: `price.price` (the price with the Lidl
Plus app), `price.oldPrice` (the shelf price, or Lidl's own earlier price), `price.discount.percentageDiscount`
or a `discountText` such as "-38%", and `lidlPlusText` ("met Lidl Plus"). The owner chose (issue 632) to offer
such a tile at the Lidl Plus price, so that it ranks by its saving like any other offer:
- `price` is the Lidl Plus price, `originalPrice` the shelf price (the tile's own `oldPrice` when it has no shelf
  price), and the deal text is "38% korting · met Lidl Plus", or "voor 6,49 · met Lidl Plus" when Lidl gives no
  percentage. The shared deal reading stops at the "·", so the saving is worked out as for any "38% korting"
  and the app and the request for Claude or ChatGPT, which print the deal text as it is, say it is with Lidl Plus.
- A tile whose Lidl Plus price is not below the shelf price (3 of 29: the shelf price is already the lowered
  one) and a tile without Lidl Plus price are offered as before, at the shelf price without a deal.
- A shopper without the Lidl Plus app does not get this price at the till; that is why the words say so.

The offers page address
(`/c/aanbiedingen/a10008785`) may change; the fetch reports an error when it finds no tiles.

The page can also silently stop showing new offers while its tiles still parse. After each
fetch the server logs a warning (`LidlGuard`) when every Lidl offer has already ended, or when
it is Friday or later and no Lidl offer runs into next week. The store keeps its offers. The
same text is sent as `OfferSourceStatus.warning` and the Offers screen shows it under the
store's source line, in the warning colour, with the text behind "Details". Apps up to v0.1.1
reject that field; the first app release after v0.1.1 reads it. The app shows it no more since the Offers screen
went (issue 478).

Looking for offers beyond this page (2026-11-13 and 2026-11-15, plain page fetches only) found
none, so the page is the whole list as far as can be found:
- `/q/api/search` and `/q/api/category` return no items for the offers category.
- The page already holds both of the week's batches: on 2026-11-15, 45 food tiles (39 `Food`,
  6 `F+V`), all dated, 32 from Monday 16 and 13 from Thursday 19, all until Sunday 22 November.
  Offers starting later in the week are therefore not missed.
- `/c/store/aanbiedingen/a10008785` is the same page (46 tiles, same products). Since 2026-11-15 the
  old address redirects there (301); the fetch follows the redirect.
- Next week's offers are not published yet: the folder `hah-wk48-2026` does not exist, and the
  current folder `hah-wk47-2026` (`/l/folders/…/view/flyer/page/1`) is a script-rendered viewer
  without tiles.
- Other pages linked from the offers page: `/c/pre-black-week/s10080606` has 48 tiles, none with a
  food category or store dates (webshop non-food); the supermarket assortment pages
  (`assortiment-supermarkt-in-groente-en-fruit`, `-in-vlees`) hold no offer tiles (0 and 2
  non-food). The navigation links only to non-food campaign pages.
Next week's offers should appear on the same page once they start, so the fetch picks them up
without changes.

### How a deal text is read

One reader serves the shopping list, the recipes' costs and the price history: `Discounts.kind` in
`shared/.../pricing/`. `Discounts.factor` (the list) and `DealTerms` (the history) both start from its result, so
the same text gives the same share in both. Only text after a "·" ("· Alleen online") is left out; the rest must
be one of these forms as a whole, or the kind is `UNKNOWN`, kept with its text and no share ("2 stapelen tot
35%", "voor 1,00 per hamburger", "Gratis beanie bij 2 stuks"): rather no saving than one that may be wrong.

Around a form, wordings that change nothing for the customer are read: a trailing "!" and a leading "Nu"
("Nu 25% korting!"), "op alles" after a percentage ("25% korting op alles"), the spelled "Tweede halve prijs" and
"Derde halve prijs", and "bij N stuks": after a percentage it is the packs the deal wants ("25% korting bij 2
stuks" wants 2); after a deal that already wants N packs ("1+1 gratis bij 2 stuks") it is read as that deal. After
a price or an amount off ("voor 1,99 bij 2 stuks") it may mean each pack or all of them, so the text stays
`UNKNOWN`, as does every "Tot 25% korting" (not a firm percentage). The packs a deal wants (`packsNeeded`) come
from the same reading; only an unknown deal that says "N stapelen" still wants N.
A number the reader cannot use makes the text `UNKNOWN` rather than an error: a count of 0 (in every position) or
above 1000 packs, or a price or weight too long to be a number. A pack size below a milligram or above a million
tonnes, or with a count that is no Int, gives no size, and a price per kg, piece or litre that is not finite or not
above 0 is left out of the history.

Each refresh logs a warning per store when some of its deal texts are not read: how many of its offers, and the
most common texts, so that a new wording of a store is noticed.

| `dealKind` | Store text | Numbers | Share |
|---|---|---|---|
| `LOWER_PRICE` | "voor 1,99", "14,99 · OP=OP", no text with a price (Lidl) | `dealEuros`: the price | against the regular price of a pack |
| `PERCENT_OFF` | "25% korting" | `dealPercent` | 1 - percent (25% korting 0.75) |
| `AMOUNT_OFF` | "1,00 korting", "2 euro korting" | `dealEuros`: off one pack | against the regular price of a pack |
| `N_FOR_PRICE` | "2 voor 3,00" | `dealPacks`, `dealEuros`: for all of them | against the regular price of a pack |
| `X_PLUS_Y_FREE` | "1+1 gratis", "2 + 1 gratis" | `dealPacks` (3 for 2+1), `dealFree` (1) | paid / (paid + free) (1+1 0.50, 2+1 0.67) |
| `NTH_HALF_PRICE` | "2e halve prijs" | `dealPacks` (2) | (n - 0.5) / n (2e 0.75, 3e 0.83) |
| `PRICE_PER_KG` | "1,00 per kilo", "1,09 per 500 gram", "100 gram voor 1.59" | `dealEuros`: per kg | none (a price per kg) |

### Which ingredient an offer is for

Each account's offers are matched to its own ingredients by the words of their titles (`OfferMatcher`), with the
ingredient's name and aliases as terms; the longest term that occurs wins.

- A term matches a whole word or its Dutch plural (-s, -en, -n, "banaan" to "bananen", "kip" to "kippen", and -zen
  after two vowels: "saus" to "sauzen", "kaas" to "kazen"). A Dutch three-letter word that doubles its last letter
  ("kip", "vis", "bes", "rog", "pit") takes no plain -s, so "Kips" (a liver sausage brand) is not chicken; other
  short terms do, so an English alias "fig", "rib" or "nut" matches "figs", "ribs" and "nuts". "Kips" was the only
  such word in the offers of 16 to 20 November 2026, and it is the first word of its titles like any brand, so a
  rule by capital letters could not tell it apart.
- A term of five letters or more also matches the end of a compound ("makreelfilet" ends with "filet"), unless the
  front names a food of its own: a term of another of the account's ingredients that shares no name word with this
  one ("kaneelbroodjes" is no white bread roll when cinnamon is "kaneel"; but "tomatenketchup" is "Tomato ketchup"),
  or an animal of game or a less common meat ("hertenbiefstuk" is no beef steak).
- A known name of another food that ends in an ingredient's word ("zoete aardappel") is not that ingredient, unless
  the account knows an ingredient by that name.
- Words after "met", "with" or "in" are a side ingredient; prepared products (a word ending in "saus" or "sauzen",
  "mix", "sap", "smaak", "oven", "worst", "paté", "schnitzel" and so on) don't count unless the ingredient is itself
  one ("sojasaus"); and some store categories (ready meals, cold cuts, snacks, drinks) are never an ingredient.

**"Not this ingredient" (issue 316).** Rules will never be complete ("Hela curry" is a sauce, "Bolletje" a brand), so
an account can say an offer is not one of its ingredients: `PUT /api/offers/exclusions` with the store, the offer's
title and the ingredient. It is kept per account (`offerExclusion`) by the store, the title's key and the
ingredient. The key is the title's words in lower case (runs of letters and digits), without its pack sizes (a
number, or numbers in a row such as "125-150", followed by a unit: g, gr, gram, kg, kilo, ml, cl, l, liter,
literflessen, stuk, stuks, pack, packs) and without a first "Alle" (`OfferExclusion.titleKey`). AH writes the pack
into the title and Jumbo and Lidl beside it, so the same product at the same store has the same key in a later
week and another pack: "AH Blauwe bessen 150 gram" and "AH Blauwe bessen 300 gram" are both "ah blauwe bessen", and
Jumbo's "Conference peren", "Croky" and "Lipton" kept their titles from the week of 11 November to that of 18
November under other packs ("Los per kilo" then "Bak 1 kilo"; bags of 150 or 200 gram then of 75 to 160; bottles of
1.5 litre then of 500 ml). A number without a unit stays ("Heineken 0.0" is not "Heineken").

Wherever the account's offers are matched, the pair is left out, and the offer is matched as if the ingredient
were not in the catalogue (it may still be another ingredient whose term it has): `/api/offers`, the shopping list's
offers (the deal chips and the savings counted from them), the week's picks and my recipes ranked by the week's offers
(their cost, saving and offers), and the verdicts
("Is it a good deal?", whose history rows are matched with the same exclusions). A row ticked before keeps the
saving it stored, as one whose offer ended does: it says what the shopping saved then; a tick made after it saves
nothing from that offer. The shared offers, regular prices and price history are not touched: the history's
`ingredient` and the regular-price lookup match with every account's names and no account's exclusions.
`GET /api/offers/exclusions` lists the account's exclusions, the latest first, with the title as first excluded,
the key, the store, the ingredient's name and when; `DELETE /api/offers/exclusions?store=…&title=…&ingredientId=…`
takes one back by any title of the same key. Both writes are idempotent (an exclusion sent again keeps the first
title and time; taking back one that is gone changes nothing), so a phone may send them twice or late. An
ingredient that is not the account's is a 404; a title without words or over 300 characters a 400.

In the app, "Not this ingredient" is under each offer a recipe's page counts (issue 472; the Offers screen and the
old shopping list, which had it too, went in issues 476 and 478). It asks nothing; a snackbar
says what it did ("“Hela curry” at Jumbo no longer counts as Curry powder") with Undo. Settings lists the
exclusions in the Shopping card, the newest first, each with "Take back" (and Undo in the snackbar). The app works
on them as on ticks (`OfferExclusionQueue`): a change is written to the device first and sent in the shopping list's
turn, before the list is fetched, so one made without a connection waits, survives closing the app and goes out
when the server answers again; a refused one (an ingredient gone since) is dropped and said in the shopping list's
snackbar. The account's list as the server last answered it and the changes still waiting are laid over every
shopping list and the offers the app shows, so the deal leaves the row, its saving, the advice and the Offers
screen's "My ingredients" at once, also offline, and a list fetched before the server had it does not bring it
back. The recipes' costs and savings come from the server, so they follow once it has the change
(those screens fetch when they show). Logging out forgets both, as it does the ticks.

## Regular prices (AH)

Offers only say how much is taken off; to know what a meal costs, and so which offers make it
cheap, the server keeps a regular price per kg for each ingredient (`PriceLookup`, `prices/`).

- Once a week it searches AH's product search (`/mobile-services/product/search/v2?query=…`, an
  anonymous token as the offers get, kept for half an hour and shared with the product lookup, `AhApp`)
  for up to four of the ingredient's names, Dutch ones first.
  `POST /api/prices/refresh` starts a lookup now; it takes a few minutes and `GET /api/prices`
  shows the result with the product each price came from. With no price source set up it answers 409 with
  `{"error": "No price source is set up, so no price lookup runs"}` and runs nothing; the app shows that sentence.
  Water and Salt are never looked up, and no offer is recorded against them in the price history either (what was
  recorded before stays).
- A product counts for an ingredient when the offer matcher would give it that ingredient (see "Which ingredient an
  offer is for"), with every account's names for it and no account's exclusions: the prices are shared.
- `priceBeforeBonus` is the regular price, also while the product is on offer. Per kg comes from
  the pack size (pieces need the ingredient's weight per piece), or else from the unit price text.
- The product must sit in an AH aisle where the ingredient's kind of food is sold: its NEVO food
  group maps to AH main categories (`AhAisles`; vegetables to "Groente, aardappelen", canned goods
  to "Pasta, rijst, wereldkeuken", sugar to "Koffie, thee"). This keeps out flavoured products
  from other aisles such as "croissants cinnamon" or cumin cheese.
- A name for which nothing is found loses its stored price (with its shop section and picture) only
  when the lookup still found a price for at least half of the names that had one. Otherwise nothing is
  deleted, a warning with the numbers goes to the log and the lookup is not recorded as done, so the next
  round tries again: AH answering in a changed shape finds nothing for every name. With fewer than five
  stored prices the rule is not applied.
- Of the matching products, only those in the category holding most of them count (stray matches
  such as "croissants cinnamon" sit elsewhere); of those, the middle of the three cheapest per kg is used.
- A price set by hand on the ingredient (`pricePerKg`) wins. Ingredients without a price are
  costed at the median price per kg and named in the recipe's cost.

### All calls to AH share one turn (issue 687)

Every call the server makes to AH for products waits its turn in one place (`StoreTurn`, held by `AhApp`): the price
lookup's searches, the label lookup's calls (by name, by barcode, a product's table) and the comparison's, also those
the comparison makes for the night's fetch ahead (issue 690, "Fetched ahead at night" below). AH gets one
call at a time, and the next starts half a second after the end of the one before, whoever made either (the price lookup
used to wait 300 ms after each search of its own, beside the comparison's calls).

- **Who goes next** is chosen when that half second is over: a call a person waits for (a label lookup, a comparison)
  before one of a background run, which runs with nobody waiting for it (the price lookup, the night's fetch ahead);
  each kind in the order it came. So a person
  waits for at most the lookup's call in flight and its pause, not for the whole lookup, and the products of one
  comparison follow each other.
- **The lookup still ends.** A call of it that waits lets at most 16 people's calls go first (one word of a comparison at
  AH is at most 16), so while people keep asking it still gets one call in 17. Its results and its rule of stopping after
  five failures are as before; it only takes a little longer.
- **A call that fails**, or whose person left while it ran, ends its turn as an answer does, and the half second follows
  it all the same. A call still waiting whose person left (or that ran out of time) gives up its place at once.
- The token, renewed every half hour, is fetched within the turn of the call that needs it.
- **The weekly offers are not in the turn.** They are not product calls: they ask other routes (the bonus metadata and
  its sections) with a token of their own, a few calls about once a day, in the same round as the scheduled price lookup
  and just before it. Only a lookup or a comparison someone asks in those few seconds, or an offers refresh asked by hand
  during a price lookup, meets them.

Jumbo has a turn of its own, held by `JumboProducts`, by the same rules with a second between calls (see "Comparing a
food's products").

### Packs

The pack size and pack price of the product a regular price comes from (`IngredientPrice.packSize`, `packPrice`) are
what an offer's stated price is compared with (below). The planner also used them to steer away from the rest of an
opened pack, and the Plan told what the week left over (issues 222 and 244); both went with the planner (issues 478 and
479).

With each price the lookup keeps the product's `mainCategory` and `subCategory`; they also give the
ingredient's shop section (below).

An offer becomes a share of the regular price (`Discounts.factor`), from the deal text read as in "How a deal
text is read" (above): "25% korting" pays 0.75, "1+1 gratis" 0.5, "2e halve prijs" 0.75; stated prices ("2 voor
3,99", "voor 4,49", Lidl's plain prices) are compared with the regular price of a pack of the offer's size. A text
without a share of its own (a price per weight, an unknown form) is shown without a saving unless the offer's own
price can be compared. Online-only deals are ignored; the store's price against its price before wins when both
are given; a result outside 0.2 to 0.97 is dropped. The
best offer per ingredient in the week applies: the one with the lowest share (it saves most on
the amount needed, whatever the pack size); offers without a share come after those, one that states a
price before one with only a deal text, then the server's order (`shopping/BestOffer.kt`, one rule
for the server and the app).

Only offers at the stores the account shops at count ("Stores I shop at", an account setting:
`GET`/`PUT /api/shops`; an account that never chose shops at every store). The recipes' costs, the
picks' savings and the list of the picks all leave the other stores out. The list also leaves out an extra
store that saves too little to go there (README, "Which stores are a stop"). The shopping list still carries every store's offers, and the app
leaves out those of stores not in use, with their pictures, in every view of the list. The stores can be
chosen under Settings, Shopping, with from what saving an extra store is worth the trip; logging out forgets the
stores and the amount shown until the next account's answer arrives.

The shopping list gives each item's regular price for the amount needed (`ShoppingItem.regularPrice`)
and each offer's share (`Offer.paidShare`, as above), so the app can show what a store's offers save:
the sum of regular price times the share taken off, for the items whose best offer is there. An item whose offers have no share (the deal can't be valued)
keeps its badge but is listed under "Any store".
The server sends every offer that overlaps the week, so the app judges each against today
(the stores' weeks differ): an offer that has ended is ignored everywhere on the list; one that
starts later keeps its badge with the day (`Lidl €1.79 / from Thu`) and stays under its store,
but is left out of the saving, and an offer valid today always wins over one that starts later. Its
full deal text (a tap on the badge) names both days: `Lidl: €1.79 from Thu until Sun`.
A row with an offer also says what to pick up (`PackSize.toBuy`, in the app only): the packs to take
(`2 × 700 g`), from the offer's pack size and the weight (or, for packs in pieces, the pieces) the
recipes need. When the deal wants more packs than that (`1+1 gratis` for one pack: `1 × 500 g · deal
needs 2`) its saving is left out of the sums. Nothing is said when the pack cannot be read, or the item
has no weighed amount. Such a deal gives way to another offer valid today, at a store in use, that saves something and
fits (issue 105, the owner's "Switch it on" on #118; `PREFER_FITTING_OFFER` in `shared/.../shopping/RowSaving.kt`, a
constant shared by the app and the server): 450 g of chicken goes by AH's 300 g at 25 % off (`2 × 300 g`), not by
Jumbo's "1+1 gratis" on 500 g, for its badge, its store group, its saving and the saving its tick keeps. When none fits,
the deal that saves most stays, with `deal needs 2` and no saving. The app up to v0.1.9 still counts by the rule from
before, which kept the deep deal; a row it ticks gets the saving the server works out by this rule.
Regular prices are AH's, so for Jumbo and Lidl that saving is an estimate against AH's price, and the
app says so.

## Price history

So that a later step can tell a good deal from an ordinary one ("this 2+1 pays 67 %, and it is 1+1 about
every four weeks"), the server keeps what the stores offered and what the regular prices were, over time
(`PriceHistory.sq`, `PriceHistory`, `prices/history/PriceChanges.kt`). It is shared by every account like
the offers and prices, written only by the server's own refreshes, and read only for the verdicts on offers (below,
"Is it a good deal?").
History starts on the first refresh after version 13 of the database; nothing from before is kept.

**Offers** (`offerHistory`). A product is its store, its title and its pack size, each normalised (lower
case, runs of spaces as one, a decimal comma as a point), so "VOOR 2.99" and "Voor 2.99" are the same; another
pack size is another product. A row is one period in which the product was offered the same way:
- A refresh that sees a product again with the same price, price before and deal text (normalised) moves
  the row's `lastSeen` to its own time (and widens `validFrom`/`validUntil`); nothing new is written. A run of
  identical nights is one row with `firstSeen` and `lastSeen`.
- A changed price, price before or deal starts a new row; the old one keeps its `lastSeen`.
- A product missing from a refresh gets nothing: its row keeps its `lastSeen`. When it comes back, even
  unchanged, it starts a new row, so the gap is the time between one row's `lastSeen` and the next one's
  `firstSeen`. A row continues only if the last recording of its store saw it.
- The last recording is the store's latest `lastSeen`. A store that fails records nothing, and so does a
  fetch that succeeds with no offers (or only ended ones): neither ends any offer, and the next good refresh
  continues the rows as if the night in between had not happened. A refresh no later than the last one
  recorded (two at once) records nothing.
- Offers that have already ended are not recorded, so a page that still shows them does not stretch a
  period. The same offer listed twice in one refresh (Jumbo lists this week's and next week's) is one
  sighting valid over both weeks; the same product offered two ways at once (Jumbo's mandarins for 1,29 this
  week and 1,89 next week) is two rows, each with its own dates.
- The catalogue ingredient the product matches is kept by name (`ingredient`), from every account's
  ingredients and aliases, as the regular prices are kept by name. It is matched when a row starts; a row
  that matched nothing is matched again on each refresh, so it gets an ingredient an account adds later.
- The store's own category (`category`, as the store gave it: all three give one; Jumbo's is the aisle of its page since 2026-12-16, and rows before have none), the
  product's address at the store (`url`, kept only when it is an `https` address) and a price per litre
  (`eurosPerLitre`, below) are kept with each row since version 15 of the database; rows recorded before
  have them empty until a refresh continues them. Neither the category nor the address is part of what a
  row is: a refresh that sees the same offer with another category or address continues the row, which
  keeps the ones it began with and only fills in what it lacked. So a change in only these never writes a
  row, and an unchanged offer is still one row however many nights it is seen.
- Each refresh of a store that records anything also leaves a row in `offerRecording`: the store, its
  time (`seenAt`, the `lastSeen` it gave the rows it saw) and the number of offers it saw. A refresh that
  failed, saw no running offers or came after a later one leaves none, so "not on offer for three weeks"
  can be told from "the store could not be read for three weeks". Recordings are kept as long as the rows.
- Recording happens once the store's offers are stored, in a transaction of its own: the history never
  costs a store its offers. If recording fails, the error is logged and nothing of that refresh is
  written, so the next good refresh continues the rows as if the night had not happened (as for a store
  that fails). An offer whose dates are no ISO dates (`2026-11-16`) is left out of the history and logged,
  and the store's other offers are recorded; the offer itself is stored with the others as always.

With each row the deal is kept as the store wrote it and as a kind that can be compared (`dealKind` and its numbers,
read as in "How a deal text is read" above; `Discounts.kind`, `DealTerms` in `shared/.../pricing/`).

`dealPacks` is always the packs to buy together for the deal (`Discounts.packsNeeded`). `paidShare` is the
share of the regular price paid when the deal is used in full, from the offer alone: the price paid per pack
against the store's price before where it gives one, otherwise the deal's own share (the "Share" column above). Deals stated as a price have no share without a price before; a later
step can compare them with the regular price history. `DealTerms` also gives what one pack costs (`eurosPerPack`), which
is not stored: the verdicts read each row again (below). `eurosPerKg` and `eurosPerPiece` are the price at that
share, where the pack size (or else the title) gives a weight or a count; volumes are no weight without a
density, so a pack written as a volume ("1,5 l", "6 x 330 ml", "75 cl") gets `eurosPerLitre` instead, from
the first of the pack size and the title that gives a size at all. A "2 voor 7,00" of 6 x 330 ml is 7,00 for
both packs' 3,96 litres. Deals by weight (`PRICE_PER_KG`) get no price per litre. Online-only deals keep
their share; their text says where they apply.

**Packs of several.** `PackSize` reads a pack of several as the count times the size of each: "4-pack à 1 liter"
is 4 l, "2 verpakkingen à 200 gram" 400 g, "Tray met 24 blikken à 33cl" 7,92 l (as "6 x 330 ml" always was), "3x 16
stuks" 48 pieces and "Verpakking met 8 pakjes à 5 stuks" 40. Not a multiple: a text with "alle" ("Alle flessen à
1,5 liter": any bottle of that size), a range ("2 verpakkingen à 100-175 gram", no size to multiply) and a
weight after the count ("500 gram à 2 stuks"). The history's pack key is the normalised text, so a changed reading
moves no row to another product; the verdict reads rows again from their text, and the `eurosPerKg`,
`eurosPerPiece` and `eurosPerLitre` stored with a row before 20 November 2026 are no input to anything.

A pack text longer than 200 characters, or with more than 9 digits in a row, gives no size. This is checked before
any regex runs, so no platform's regex engine can throw or stall on a store's text.

**Whose ingredient.** The `ingredient` of a row is the match at the time the row began, by every account's
names together, and it is not changed afterwards: a match that was wrong stays, and an ingredient renamed
since does not find its rows by name. An account's live offers are matched differently, by its own names
and aliases, with the store's category to keep out cold cuts, ready meals and drinks (`OfferMatcher`).
Reading the history for an account should therefore match the rows again, by `title` and `category`, with
that account's own matcher, and not trust `ingredient`; rows from before version 15 have no category to
check against.

Reading the history (the queries `selectOfferPeriods` and `selectOfferRecordings`,
`PriceHistory.offerPeriods` and `recordings`): the rows of some products (by normalised title) of a
store seen between two instants (begun by the end, last seen from the start on), and the recordings of a store
between two instants, both on an index. The verdicts below read them.

In the offers of 2026-11-15 (426: 111 AH, 270 Jumbo, 45 Lidl) all but 7 were recognised. Unknown were
"2 stapelen tot 35%", "2 stapelen voor 3.99" and "3 stapelen voor 7.99" (AH), "2 gratis blikjes bij 1
multipack", "Gratis beanie bij 2 stuks" and "voor 1,00 per hamburger" (Jumbo), and one Lidl offer with
neither a deal nor a price. Since then "N stapelen voor X" is read as "N voor X" (stack N packs for X, a
multi-price), and any "N stapelen ..." makes the deal want N packs (`packsNeeded`); "N stapelen tot 35%"
stays of unknown kind with no share, as "up to" 35 % is not a firm percentage.

**Regular prices** (`regularPriceHistory`). Per ingredient name and store, like `ingredientPrice`: a new row
only when the product (title, pack size) or its price (per pack, per kg) changed. A lookup that finds the same
again moves `lastSeen`. A name the lookup found nothing for keeps its row as it was, and when it is found again
a new row starts (the gap shows); a name whose search failed, or that a stopped lookup did not reach, keeps its
row open, as it keeps its price.

**Kept for two years.** Rows whose `lastSeen` is more than two years old are removed during the refreshes
(offers and their recordings on each store's refresh, regular prices at the end of a lookup).

A copy of a real database can be checked with
`PRICE_HISTORY_DB=/path/to/copy.db ./gradlew :server:test --tests '*PriceHistoryRealDataTest*' --rerun -i`:
it copies the file again and migrates it, comparing row counts, the history's rows and
`integrity_check`/`foreign_key_check` around each migration of the history the copy is from before (to
versions 13 and 15), then replays its stored offers through six refreshes and prints the history's rows, how
many have a category, an address and a price per litre, the recordings and timings.

### Is it a good deal?

For each of an account's offers, the server says whether it is a good deal compared with the same product's own
history at the same store (`prices/history/DealVerdict.kt`, `prices/history/OfferPeriods.kt`, `prices/history/RegularPrices.kt`,
`DealVerdictRepository`). The app gets them with the offers (issue 118, step c): each judged offer of `GET /api/offers`
for today and of every answer that carries the week's shopping list has its verdict as `Offer.verdict` (`PriceVerdict`,
an optional field of the shared API, below "In the app"), so the list the app keeps for the store, where it may have no
network, keeps its verdicts too. `GET /api/offers/verdicts` gives them with everything they rest on and an English
summary, for reading; its response type is the server's own (`DealVerdicts`), not one of the shared API types, so it may
still change. Both answer for the calling account only, read and write nothing else, and need a login like every
`/api/` route. A failure while judging leaves the offers and the list without verdicts rather than failing them.

**Which offers, and whose.** The offers valid today at the stores the account shops at that match one of its own
ingredients, as `/api/offers` matches them. The history is shared, but its rows are matched again with the account's
own names and aliases, its exclusions ("Not this ingredient") and the row's store category (`OfferMatcher`), never by the `ingredient` stored with them,
which was matched against every account's names: a row the account's matcher does not give the same ingredient (a
week the store filed the product under cold cuts) is left out. Regular prices are read by the account's own
ingredient names.

**This product.** The rows of the same store and the same normalised title, over the last year (52 weeks: a seasonal
product's offers of last season count, older prices say little about today's), every pack size and every deal.

**Each pack against itself** (the owner's choice, issue 197). The verdict compares today's offer only with offers of
its own pack (the pack size as the store writes it, normalised; `''` when it gives none): a 500 g offer with earlier
500 g offers, never with the kilo pack's. Comparing per kg across packs called a 1 kg pack's ordinary deal "a real
deal" against dearer-per-kg 500 g offers, and the 500 g pack's usual deal "worse than usual", which overstates it for
"buy now or wait": the kilo comes back at that price. That another pack is cheaper per kg or per litre is said apart
from the verdict ("Cheaper per kg in another pack now (1 kg): …", or "Cheapest per kg in another pack (1 kg): …",
below).

**Two products under one title** (issue 197). Jumbo writes some offers under a brand title ("Lipton", "Spa Touch",
"Croky", "Duyvis", "Coca-Cola"), several at once, each a different product or group of products: its subtitle, kept as
the pack size, says which ("Tray 24x250ml", "Alle flesjes à 500 ml, per flesje", "Alle flessen à 1,5 liter"). Judged
pack against pack, they are never compared with one another, so none is "cheaper another way" than another. In the
offers of 16 to 20 November 2026 every title Jumbo used twice at once had two different packs. The product's address
(`url`) cannot tell them apart: Jumbo's is the promotion's page (`/aanbiedingen/lipton/3022372`), whose number is new
with each promotion, also for the same product the next week ("Mandarijnen, Net 1 kilo": 3023718 one week, 3024032
the next). Telling products apart by it would make every week of a Jumbo product a product of its own. So they are told
apart by the pack (the owner's decision, issue 197); two products under one title and one pack would still share a
history.

**Markup in store texts** (`prices/offers/StoreText.kt`, issue 320). The parsers take the markup out of an offer's title and pack
text where they read it from the store: a `<br>` line break becomes " · ", other tags go, character references such as
`&amp;` are decoded. Every screen and the shopping list get the clean text. Rows of the price history recorded before
keep the store's text; their keys are read through the same cleaning (`ProductKey.recorded`), so their periods continue.
A recorded title is found the same way: `selectOfferPeriods` looks rows up by the cleaned title, and
`selectMarkedOfferPeriods` adds the store's rows whose recorded title holds a `&` or `<` and is the cleaned title once
cleaned, so a title recorded with a tag, a `<br>` or a character reference still gives its product's earlier periods to
the verdict. No row is changed.

**Which texts are one pack** (`prices/history/Packs.kt`, issue 118). A pack written another way one week would start a history
of its own and stay "not enough history" for longer, so when the history is read (never when it is written: the rows
keep the store's text) the pack texts of one product are compared without:
- markup and Jumbo's footnotes, the lines of a subtitle after a line break that start with "M.u.v." (what the deal leaves
  out), "De korting is al verwerkt …" or "Maximaal N … per bestelling": "Alle flesjes à 500 ml, per flesje<br />M.u.v.
  Gekoeld", with or without empty lines after it, is "Alle flesjes à 500 ml, per flesje". Other lines stay: "Land van
  herkomst: Frankrijk" and "…: Italië" tell two wines apart;
- the weight of an approximate pack ("ca. 450 g", "Schaal circa 700 gram"): those alike but for a weight within 5 % of the
  lightest of them (`SAME_PACK_SHARE`) are one pack, known by the lightest's text. A pack a tenth heavier is another one,
  and so is a weight the store states exactly.

Measured on the offers stored on 15, 16, 18 and 20 November 2026 (420 products of a store and title seen on more than one
night): 5 had another set of pack texts from one night to the next, and none was one pack written another way. Four were
Jumbo brand titles of which one product ended (Conference peren "Los per kilo", Croky, Duyvis and Lipton's 1,5 litre),
and one was Lidl's smoothie, whose "500 ml" was gone from the second night on; a pack without a size is not taken for
one with it. AH gives no pack size: its sizes are in the title ("AH Mager rundergehakt 300 gram"), and no AH title of
those nights differed from another only in its size. Should an AH weight drift ("ca. 450 g" one week, "ca. 460 g" the
next), that title is another product, which these rules do not join. Left alone too, as they can mean another product:
", per fles" or not, and "Los, per kilo" against "Los, per stuk".

**Which rows are one offer, and which offers are earlier** (`joinOffers`, `judge`). Rows of one product (store and
title) are one offer when they have the same pack and the same deal as the customer sees it (the deal text, or for an
offer without one, as at Lidl, its price) on store dates that share a day or run on (the later one starts by the day
after the earlier one ends). Nothing else decides it. In particular, the nights the product was missing from the page
never do: the store parsers skip an item with a missing field without a word. Nights the store was not read do not
decide it either. The same deal again the next week is the offer going on, not a second one: an offer that continues
says nothing about how often the product is on offer, and a product that is always on offer has its own rule (rule 4).

"Now" is what the store shows today (`TodaysPage`, issue 197): an offer is *shown today* when the store's latest
recording saw it, or when it is among the store's stored offers (`/api/offers`), with the same pack and deal on dates
that share a day with it. A store's dates alone do not say an offer is still there: Lidl changes a price mid-week on
the same dates, and a deal dated over months can be withdrawn long before its end. An offer is *alongside* when its
store dates include today, it is not today's offer, and it is shown today: it has not ended, so it is no earlier offer,
and it is named in the summary; of today's pack, it counts against today's (rules 2 and 6). An offer is *earlier* when
it is not today's offer and it ended: its store dates ended before today, or it ended early, dated over today but no
longer shown. Only earlier offers of today's pack are compared with. Each row of this table is a test in
`prices/history/OfferPeriodsTest.kt` or `prices/history/VerdictPropertiesTest.kt`. The latter checks the properties behind the
rules on 600 made-up histories (fixed seeds, under two seconds; packs by weight, by pieces and without a size), which
include offers dated over months and from before the first read, other deals running alongside for weeks, looked-up
regular prices, two prices without deal text on the same dates (Lidl's change mid-week), offers the store stopped
showing before their dates ended, and another deal of today's pack shown alongside that pays what today's does:
- the verdict and every number in it stay the same when nights are dropped from the sightings (today's page stays the
  store's);
- today's value is what `DealTerms.of` gives for today's offer as shown today (but for the share against a reported
  raise);
- the earlier offers are exactly the other offers of today's pack that ended, by their dates or early, none counted
  twice; the offers alongside are exactly the other offers, of any pack, dated over today and shown today, valued as
  shown today;
- a comparison rests on at least 2 earlier offers;
- a raise is reported exactly when a price before of the same pack in the 30 days before was lower;
- a real deal is never clearly dearer, in its measure, than any other offer of its pack dated up to today, ended or
  shown today, and "less than ever" is clearly less than every one;
- no verdict but "not a deal" passes over an offer of today's pack shown now that is clearly cheaper in what is paid
  (worked out in the test from the two offers' prices, not from the measure the verdict chose);
- "always on offer" only when offers of today's pack and deal were dated over 90 % of the days read;
- the summary names every offer shown alongside and no other as on offer now, names an offer without deal text by its
  price, says "no earlier offer … ended" only when none did, and speaks of a share against a raise only when it
  compares by the share;
- another pack is said to be cheaper exactly when an offer of another pack, shown today or ended, is clearly cheaper per
  kg or per litre, never per piece (the generator has two packs of pieces); one shown today when any is.

The test also counts the shapes it reaches, and fails if one of these is never reached.

| | Pack | Deal | Price | Store dates | Nights missed between | Answer |
|---|---|---|---|---|---|---|
| 1 | same | same | same | share a day | none | one offer |
| 2 | same | same | same | share a day | any number | one offer |
| 3 | same | same text | moved with the price before ("25% korting" for 2,24, then 2,39) | share a day | any | one offer; as an earlier offer, at its lowest price |
| 4 | same | same | same | run on | none | one offer |
| 5 | same | same | same | run on | any number | one offer |
| 6 | same | same | same | apart (a day or more between) | none or any | two offers |
| 7 | same | another text | any | share a day | any | two offers |
| 8 | another | same | any | share a day | any | two offers |
| 9 | same | no text (Lidl) | another | share a day | any | two offers: the price is the deal |
| 10 | same | no text | same | run on | any | one offer |
| 11 | today's | today's | any | share a day with today's offer or run on into it | any; or today's own rows missing | today's offer, never an earlier one; today's offer is measured as the store shows it today |
| 12 | today's | today's | any | ended a day or more before today's began | any | an earlier offer |
| 13 | any | another | any | ended before today | any | an earlier offer |
| 14 | any | another | any | dated to begin after today (Jumbo lists next week's) | any, also the last night | neither earlier nor alongside |
| 15 | any | another | any | dated over today, from before or since today's began; shown today | any | alongside: not earlier; named; of today's pack, counts against today's (rules 2 and 6) |
| 16 | another | today's | any | dated over today; shown today | any | alongside, as row 15, never compared with; its days are not today's for rule 4 |
| 17 | any | another | any | dated over today, but not shown today (last seen yesterday, or fifty nights ago) | any | ended early: an earlier offer, never alongside |
| 18 | same | no text (Lidl) | another, replacing the first on the same dates | the same | any | the price no longer shown ended early (row 17); both shown: alongside |

**At which price.** An offer whose price moved while its deal stayed (row 3: AH showing another price before mid-week,
and a stated "25% korting" price with it) is measured at its lowest price. That is the row with the lowest price before,
since for one deal text the price follows the price before: a share of it, or the price the text names. It is the
price a customer could have had while the offer ran, against the lowest price before it, as a reduction is measured
(rule 1). That is for earlier offers only. Today's offer, and every offer alongside it, is measured as the store shows
it today, its own price and price before, never at a price of a row it was joined with: an older, lower price before
would make today's "1+1 gratis" look cheaper than what is paid, and an offer alongside "cheaper right now" at a price
the store no longer asks. The one exception is rule 1, which measures the share against the price before a raise, and
says so.

**Long-dated offers.** Jumbo dates some offers over many weeks (38 of the 428 stored offers of 2026-11-16 span more
than 14 days, up to 356, such as "Jumbo Oosterse maaltijden, 2 voor 5,50" dated 2026-01-07 to 2026-12-08). By rows 2
and 11, every row of such an offer with the same pack and deal is one offer, and today's. So it errs towards "not
enough history yet": the product's earlier offers of that deal are not counted as separate ones. Rule 4 counts the
days the store dated an offer of today's pack and deal over, not the days it was seen, so such an offer seen on only
two nights is "always on offer" over the days its dates cover, and the summary says "dated it on offer". When a
long-dated offer is another one than today's, it runs alongside while the store shows it (row 15): a shorter deal of the
same pack on top of it is compared with it (rule 2), and the summary names it rather than saying the product was not on
offer before. Once the store no longer shows it, it ended early (row 17) and is an earlier offer.

**What is compared.** What is paid, never the deal's wording, so a "2+1 gratis" is compared with the "1+1 gratis" the
product had before. Each offer, today's and every earlier one, is read by today's deal reader (`DealTerms.of` on the
title, pack size, deal and prices kept with the row, not the readings stored with it), so a change to how deals are read
never compares an old reading with a new one. The measure is one of: the price per kg, per litre or per piece, the price
of one pack (for products whose size can't be read, such as AH's "2 voor 5.50" of "AH Goudse plakken" or a Lidl price
without a pack size), or the share of the regular price paid; all of them between offers of today's pack only. Of those
today's offer has, the one most earlier offers have too is used; on a tie the prices come before the share, as a price
does not depend on what the store says the price was before. An offer alongside is compared for rule 2 by what is paid,
below.

**Another pack, said apart.** When an offer of another pack is clearly cheaper (by more than 3 %) per kg or per litre
(the first of these both have), the
verdict says so after its own sentence: one the store shows today first ("Cheaper per kg in another pack now (1 kg):
€1.87 per kg with "1+1 gratis", dated until 23 Nov 2026"), as it can be bought instead; else the cheapest that ended
("Cheapest per kg in another pack (1 kg): €1.87 per kg with "1+1 gratis" from 19 Oct 2026 to 25 Oct 2026"). It never
changes the verdict. Only the price of an amount of the same stuff says which pack costs less: never the price of a pack
or a share, which say nothing across packs, and never the price of a piece (the owner, issue 197): two products under
one title, such as Jumbo's "Braadpan gietijzer" of 14 and of 24 cm, are pieces of different worth.

**The rules,** in this order (the constants are named in `prices/history/DealVerdict.kt` and `prices/history/RegularPrices.kt`):
1. *Not a deal* (`NOT_A_DEAL`): the regular price of the same pack went up in the 30 days before the offer began, and
   with the deal a pack costs at least 97 % of what it cost before. "Before" is the lowest regular price seen in those 30
   days (`REFERENCE_DAYS`), as the EU asks of a shop announcing a reduction (Directive 98/6/EC, article 6a); 97 % is the
   shopping list's own bound for a deal that saves something (`Discounts.factor`). The price now is today's own price
   before as the store shows it. Regular prices before are the store's price before in every row of the same pack
   dated to begin before today's offer, whether or not it was joined into today's offer (last week's "1+1 gratis" at
   1,59 running on into this week's at 3,19 is one offer, and still a raise), each over the row's store dates; prices
   before within today's own dates are not "before". Then there are the looked-up prices (`regularPriceHistory`, AH) of the account's
   ingredient where the looked-up product is the offer's own: the same name, the offer's title adding at most a size,
   and the same size ("AH Snoepgroente tomaat", 500 g, is "AH Snoepgroente tomaat 500 gram"). A price raised less than
   3 % is no raise. A raise that leaves a saving is reported with the verdict, and the deal's share is then measured
   against the price before the raise ("25 % off" a price raised from 2,49 to 2,99 pays 90 %). This rule needs no
   offer history: two regular prices seen are enough to tell. It is not applied to group offers, a title beginning
   with "Alle" ("Alle AH Gerookte zalm"): AH gives such an offer the price before of whichever product of the group it
   shows, so two of them can differ without any price raised. A title without a size is no group: AH writes most single
   products so ("AH Ananas zonder kroon"), and the rule holds for them. The day the price before was "seen" is at the
   latest the day before today's offer began.
2. *Cheaper another way* (`CHEAPER_ANOTHER_WAY`): an offer of today's pack alongside (dated over today and shown today,
   row 15) is clearly cheaper, by more than 3 %, than today's in what is paid: by the first price both have (per kg,
   litre, piece or pack), else by the share of the regular price. Another pack's offer never is (each pack against
   itself; a cheaper pack is said apart, above), nor is an offer the store no longer shows (row 17). Jumbo's "2 voor
   6,00" hamburgers (€1,50 a piece) dated all year and still shown make today's "voor 3,19" (€1,60 a piece) no real
   deal, though it is less than the earlier "voor 3,49" weeks. Like rule 1, a fact that needs no history; the summary
   names the cheaper offer, by its deal text, or by its price when it has none (Lidl).
3. *Not enough history yet* (`NOT_ENOUGH_HISTORY`) when the store was read on fewer than 56 days (`MIN_DAYS_READ`, 8
   weeks of nightly refreshes). Stores run offers by the week and bring a product back every few weeks, so 8 weeks see
   a usual deal come back at least once. Days read, not calendar time: a store that could not be read was not watched.
4. *Always on offer* (`ALWAYS_ON_OFFER`): dated on offer in today's pack and deal (the deal as the customer sees it:
   the same text, or for an offer without one the same price) on at least 90 % of the days read (`ALWAYS_SHARE`, room
   for a pause between two weeks): that is its usual price, not a deal. A day counts when the store's dates of such an
   offer include it, whether or not the product was seen that night, as for which rows are one offer. Another pack's
   days do not count: the 500 g pack on "1+1 gratis" all year says nothing about a week of it on the kilo.
5. *Can't be compared* (`NOT_COMPARABLE`) when today's offer has none of the measures (a deal of unknown kind, a Lidl
   offer with neither deal nor price). *Not enough history yet* when fewer than 2 earlier offers of today's pack have
   the measure (`MIN_EARLIER_OFFERS`): one could be the odd one out.
6. Against those earlier offers, prices within 3 % being the same (`TOLERANCE`: "2 voor 3,99" and "2 voor 4,00", packs
   of "ca. 450 g"): a *real deal* (`REAL_DEAL`) at or below the lowest of its pack seen, of the earlier offers and of
   those shown now in the same measure, and clearly below at least half of the earlier offers;
   *worse than usual* (`WORSE_THAN_USUAL`) when more than half of them were clearly cheaper; else *the usual deal*
   (`USUAL_DEAL`). An offer clearly below the usual but not at the lowest is a usual deal too, and its summary says so
   ("Better than usual, but it has been cheaper"). The usual value said with it is the median.

With each verdict come the facts it rests on: the measure and today's value in it, the usual (median) and the lowest
earlier value with its deal and dates, the latest offer at least as cheap as today's, earlier or alongside (said as
"last this cheap" when it was about the same, within 3 %, and "last cheaper" when it was clearly less), the earlier
offers themselves with their store dates, deal and values (one that ended early is marked so, and said to be "no
longer shown"), the offers alongside (each named in the summary: "Also on offer now: …", by its deal text, or by its
price when it has none), the cheaper pack if any, the raise if any (the summary says the share is measured against the
price before it only when the share is the measure), and on how many of the days read the product was dated on offer,
and a summary in English, such as: "Worse than usual: 67% of the regular price, where it usually goes for 50% of the
regular price; last cheaper 50% of the regular price with "1+1 gratis" from 2 Nov 2026 to 8 Nov 2026, …". With no
earlier offer it says "no earlier offer of it ended since …", never that the product was not on offer: an offer
alongside may have run all along. When the product came in other packs too, it says "in this pack" ("on offer 3 times
before in this pack", "less than ever in this pack", "no earlier offer of this pack ended"). The response gives, with
each earlier offer and offer alongside, its pack, its price and whether it ended early, and the cheaper pack
(`cheaperPack`: the offer, the measure, today's value in it, and whether it is shown now); all of these were added
in issue 197 and are optional. Each offer named also has its pack in short (`packName`, below).

**In the app** (issue 118, step c). `Offer.verdict` (`api/Verdicts.kt`) holds the facts the app words, in English and
Dutch: the verdict, the measure, today's and the usual value, whether a usual deal is better than usual, the latest offer
at least as cheap, the days read and needed, whether the product came in other packs ("for this pack"), a raise, the
offer cheaper now, the cheaper pack, the offers alongside (without those already named) and the five latest earlier
offers of the pack, newest first. Each offer named gives its store dates, its deal text or else its price, its value in
the verdict's measure, whether it ended early, and, where it is another pack than today's, a short name of that pack.
The short name (`packName`) is made on the server so that the app need not read the stores' texts: the size alone, in
units' symbols and with the stores' decimal comma, so it reads the same in both languages ("Alle flessen à 1,5 liter" is
"1,5 l", "Tray 24x250ml" "24 × 250 ml", "Schaal circa 700 gram, per 100 gram" "ca. 700 g", "1 stuk, doorsnede van 14 cm"
"14 cm"); none for a text with several sizes ("Zak 500 gram of 1 kilo"), a count of pieces or no size, and the app then
names the offer by its deal. Every field has a default and the enums read as their default when unknown, so a later
server can add a verdict without breaking this app.

The app no longer shows the verdicts: the Offers screen and the old shopping list went (issues 476 and 478). It showed
a few words under the deal, on the Offers screen and on a line of its own under the shopping row (by
section and per store; the row's whole width, aligned under the deal chip, so the words wrap between words only at any
font size), only for the verdicts that call for action (the owner's choice on #118): "Real deal" (in the theme's
primary colour and bold, the only one that stands out), "Can be cheaper", "No real discount" and "Usually cheaper".
Nothing for a usual deal, one better than usual or always on offer, while there is not enough history (every offer for
the first eight weeks of recording), or with nothing to compare by, so that the screens do not fill with it; the detail
says each of them. A tap on an offer opens the verdict at length under it: one line ("Real deal: lowest so far,
€13.30/kg", "Usually cheaper: €2.34, now €2.75 (last on 1 Nov)", "Too new to judge (2 of 56 days)"), the other pack, a raise and the
offers alongside, and the latest earlier offers ("19–25 Oct · "1+1 gratis" · €1.87/kg · Ended early"). An earlier offer
is named by the days it ran ("as low as before (19–25 Oct)"), and "last on" names the last of them. A line that holds
today's offer against an earlier price gives today's in the same terms ("now €2.75"), as the deal chip beside it shows a
pack's price, which a price per kg cannot be compared with by eye. A tap on a
shopping row's deal chip opens its deals in a dialog: per offer at the account's stores its deal, the product and
the same detail as the Offers screen, with "Not this ingredient" under each (see "Which ingredient an offer is
for"). Until issue 316 it was a snackbar, which has room for one action only, where a row can have a right offer at
one store and a wrong one at another.

Every answer that carries the shopping list, ticks included, judges the account's offers again. On a made-up year of
history (26,281 rows, 1,113 recordings, a file database, `DealVerdictRealDataTest`) that took 41 to 60 ms for an account
with 39 offers for its ingredients, on a desktop processor; nothing is kept in memory between answers.

A copy of a real database can be read with
`PRICE_HISTORY_DB=/path/to/copy.db ./gradlew :server:test --tests '*DealVerdictRealDataTest*' --rerun -i`: it copies the
file twice, replays the stored offers on one (as above) and prints the verdicts on the offers of the account with the
most ingredients, and gives the other twelve weeks of made-up history to show each verdict's wording on real offers.
With `PRICE_HISTORY_NEXT_DB=/path/to/later-copy.db` as well, a later database's stored offers are replayed on a further
copy as one more night, at the time they were fetched, so that two real nights can be read.

## Ticks on the shopping list

The list of the week's picks (README, "The shopping list of the picks") is ticked off row by row. The list of the plan's
days had advice next to it (buying ahead for next week, stocking up), a pantry and the stock that ticks and eaten meals
put there and took from; issue 479 removed those with their routes and tables (database version 34). Ticks of their rows
(keys `ahead:i<id>`, `stock:i<id>`, `dismissed:…`) may still be stored; they are no row of the list and nothing reads them.

**What a tick remembers.** Ticking a row of what the week's picks need (`PUT /api/shopping/{weekStart}` with
`{"key": "i12", "checked": true}`, keys `i<id>` and `t:<text>`) keeps what the row said then with the tick
(`shoppingCheck.name`, `grams`, `pieces`; the known weight when not all of it could be weighed), so the list can tell when
the picks changed since. The row stays ticked (`checked`) and says what was bought (`ShoppingRow.boughtGrams`,
`boughtPieces`), so when a pick comes to need more than that, it says what is still to buy (`stillToBuy`; README, "A ticked row
that needs more"). Ticking a ticked row again
keeps what it said first; un-ticking forgets it. A ticked row no pick needs any more stays on the list with
`noLongerNeeded`, saying what was bought; un-ticking it takes it off. Own items are ticked on the item itself (below). A
tick of a key that is no row of the week's list at that moment is kept, and remembers nothing. When the text of a ticked
text row is linked to an ingredient later (a link, an alias, a new or renamed ingredient of its name, or the links made
on a sync), the row's key becomes the ingredient's (`i<id>`) and its tick moves with it, in every week, with what it
remembers, so the row stays ticked. Where that ingredient's row is ticked already in the week, both ticks stay as they
were. Taking a text's link away again (`DELETE /api/mappings`) moves the tick back to the text's row, in every week, with
what it remembers, when it was made on the text's row, which the name it remembers says (issue 795), or can only have been
that text's: no line of my recipes makes the ingredient's row any more, no line anywhere is saved with the ingredient
itself, and the text's lines make one row. Otherwise it stays with the ingredient (issue 424). Ticks from before version 12 of the database remember nothing either: they stay plain ticks and
never show as needing more. What a tick remembers is what the phone showed, within bounds (below, "A tick keeps what the
phone showed"), else what the list says when the tick arrives.

**Ticking again.** A ticked row whose need grew since it was bought is ticked again with `PUT
/api/shopping/{weekStart}/again` and `{"key": "i12"}`, so the server remembers the new amount, or the one the phone showed
(`shown`, below). That is one step in one
transaction, so a failed request never leaves the row un-ticked with what was bought forgotten; only a ticked row of what
the picks need can be ticked again (another key is a 400, one without a tick of the account in that week a 404, one no
pick needs any more a 409).

**What a tick saves.** Once ticked, a row keeps the saving it had at the tick (`ShoppingRow.boughtSaving`, kept with the
tick since version 16 of the database), with the store of that offer, so a store's group says what the shop saved and
does not shrink as the offer ends: the server works it out on the week's offers at the stores that are a stop when it
stores the tick, on the part of the need the tick keeps. A tick that saved nothing (no offer at a stop: the row is under "Any store") keeps 0. Un-ticking
gives the saving up, and ticking it then keeps what it saves at that moment. Ticking a row that needs more again keeps what
the first tick saved, also when that offer has ended, and adds what the rest saves at that moment, under the store of the
rest's offer when it saves anything. An offer the account says is not the
ingredient (above) leaves a stored tick's saving as it was.

**A tick keeps what the phone showed** (issues 116 and 816). A tick is sent with `ShoppingCheck.shown`, at once or later when
the phone had no connection (or got no answer), as the list may have come to need more since the phone fetched it: the weight and pieces the row said, the saving of its offer as the
phone counted it at the account's stores, the store of that offer, and the day it was ticked (`tickedOn`). A tick without it
(an app before issue 816 sent none at once) is worked out by the server. The server keeps these for the row's tick
instead of what the row says on arrival, for a row its list still has (the row's name is always the server's), and only
within bounds; a figure out of bounds is left out, not refused, so the tick is stored all the same with the server's own
figure for that part:

- the weight is above 0, at most 10 kg (`ShoppingCheck.MAX_GRAMS`) and at most twice what the row says now (a pick
  changes, a row does not double between two phones), pieces above 0 and at most twice the row's now, for a row that
  counts pieces;
- the saving is believed only when the tick is dated on an earlier day than the server's (a tick of today is worked out
  by the server) and no more than 56 days back. A phone's clock may run ahead: a date one day after the server's counts
  as the server's day (so the server works that tick out); a date further ahead is not believed, and neither is its
  store. The saving is from 0 to the row's regular price (what its whole need costs) in proportion to the amount the
  phone showed against what the row says now, and a row without a regular price saves nothing known;
- the store of that saving counts only for one of the account's stores that was recorded in the price history with an
  offer for the row's ingredient valid from a day before to a day after the tick's day; otherwise the saving is kept
  without a store. It counts only with a saving above 0, and another account's stores never count;
- a row ticked again never remembers less than it did;
- a tick that is there already stays as it is, but for one ticked again, so of two phones ticking the same row the first one to arrive decides,
  and each account's ticks are its own.

**Ticks in the app.** A waiting tick of a row that the stored list has ticked with more still to buy says that the rest is
bought, and goes to `.../again`; when the server refuses that (un-ticked elsewhere, or no pick needs it now) it goes as a
plain tick. A tick shows at once and is stored on the device before it is sent (`ShoppingCache`); it is taken
off when the server has it. The app keeps the list's state for as long as it is logged in (`ShoppingSession`), so leaving
the Shopping screen cancels nothing. Requests go out one at a time, each with 10 seconds to answer. Without an answer or
with a server error (5xx) the tick stays stored and the list says it is offline. Stored ticks of every week go out, oldest
week first, before any list is fetched, also after the app was closed. A stored tick the server fails on (a 5xx) stays
stored for the next time while the rest and the list still go out; only a stored tick without any answer holds the list
back. A tick the server refuses (another 4xx than 401, 408 or 429) goes back, and the snackbar says why. Logging out (or a
login the identity provider no longer renews) forgets the stored lists and their unsent ticks, and an answer that arrives
after that stores nothing, so they never reach another account's list.

**The list keeps itself current**, since a second phone or the web client on the same login may
tick too. Each list from the server is laid under the ticks not yet sent, as a tick's answer is, so
a refresh never flips back a row just tapped, and none is sent while another request is under way.
How often the app asks:

| State | Requests |
|---|---|
| Shopping screen shown, app in front | the list every 2 minutes |
| Offline (or the list failed to load), screen shown, in front | a check every 30 s: the stored ticks, oldest first, then the list. Without a connection that is one attempt, as the first tick without an answer holds back the rest and the list; when the server answers with errors (5xx) or with an answer the app cannot read, every stored tick goes out and then the list, and a quiet line above the progress says how many ticks have not reached the server yet. On success the offline line goes, without Retry. A list the server refused (a 4xx) is not tried again by itself, only on Retry or when the screen or the app comes back |
| App comes to the front (start, back from another app or browser tab) | stored ticks, then the list shown, or else the current week's list, so it is on the phone in a shop without reception even if it was not opened |
| Another screen, or the app behind | nothing |

A list is a few kilobytes gzipped.
Stored lists of weeks more than four weeks back are dropped on start, unless ticks of theirs still
wait for the server.

## Own items on the shopping list

Things no recipe needs, such as coffee or toilet paper, can be put on the list by hand, so the
household needs no second list: `POST /api/shopping/{weekStart}/extras` with
`{"name": "Coffee"}` (trimmed, 1 to 80 characters), and `DELETE
/api/shopping/{weekStart}/extras/{id}` to take one off for good. Both answer with the week's
shopping list. They are per account (table `shoppingExtra`); another account's id is a 404.

**Which weeks.** An own item is on the list of every week from the one it was added in, until it
is ticked off. Ticked off in a week (the usual `PUT /api/shopping/{weekStart}` with its key),
it belongs to that week: ticked there, and on no list before or after it. Un-ticking it there puts
it back on every list from the week it was added in. Ticking it on a list it is not on (a week
before it was added, or after it was bought) is refused (409); un-ticking it there changes nothing.
Own items show also when the week has no picks.

**On the list** an own item is a row with key `x:<id>`, no amounts and no recipes. When its name is an
ingredient of the account's catalogue, found the way a recipe line's text is (a link or alias, the name,
a plural s), it takes that ingredient's shop section, offer and picture; it stays a row of its own right
after the picks' row for the same ingredient (it sorts by the ingredient's name, also when it was given
an alias such as "Olijfolie"), so the picks' amounts stay readable, and the suggestions to stock up
leave that ingredient out, as it is on the list already. Any other name is in
section Other, at the end of the walk.

**Limits.** An account has at most 100 own items that are not ticked off; the 101st is refused (409)
until one is ticked off or deleted. The limit holds when adds arrive at once: each is counted after
it is stored, under the database's write lock, and taken back if it is one too many. Amounts, a
section chosen by hand and items that come back every week are left out until the plain version has
been used.

**In the app** the Shopping screen has an "Add an item of your own" field under the view switch (also
for a week without meals): Enter or the plus button adds it, the field clears and keeps the focus. An
own row has a remove button at its end (hidden in shopping mode, where the row is one tap target).
Adding and removing need a connection: while the list shown is the stored copy of a lost
connection the field is off and says so. A refusal (such as the 101st open item) shows the server's
message and keeps the typed text. Ticking an own item works offline like any row.


## Shop sections

The shopping list is sorted in the order you walk a Dutch supermarket, modelled on Albert Heijn:
fruit and vegetables, bread, cold meats and cheese, sauces, the chilled wall (meat, fish,
vegetarian, dairy and eggs, ready meals), the aisles (pasta, rice and world foods; tins and jars;
breakfast and spreads; baking; snacks and sweets; drinks), frozen, household and non-food, and
"Other" last. The list of sections is `ShopSection` in `shared`; within a section items are sorted
by name, and ticking an item off does not move it. One route serves every store: Jumbo is laid
out much the same, Lidl a little differently (bakery at the entrance, a non-food middle aisle).

In the app each section's header carries an icon (`sectionIcon` in `composeApp`, chosen so that
neighbouring sections differ); the app finds it by the section's title, and shows the "Other" one
for a title it does not know.

An ingredient's section comes from, best first:
1. **A section set by hand** (`PUT /api/ingredients/{id}/section`; the app had it under Recipes → Link ingredients →
   Shop sections until issue 478). Per account, like the rest of the catalogue; it stays until
   cleared, whatever later lookups find.
2. **AH's category for the product its regular price comes from** (`StoreSections`). Shared, like
   the price, because both are kept per ingredient name. Main categories map to sections one to one
   ("Kaas" to cold meats and cheese, "Diepvries" to frozen). AH files a few things where its shops
   don't put them, so these sub-categories override the main one: "Tarwebloem" and "Bindmiddel"
   (under "Bakkerij") and "Suiker, poedersuiker" (under "Koffie, thee") go to baking,
   "Tomatenblokjes" and "Kidney bonen" (canned, under "Groente, aardappelen") to tins and jars,
   "Kokosmelk" (under "Zuivel, eieren") to world foods. A category not in the list falls through.
   Prices looked up before categories were kept have none; the database migration that added them
   makes the next scheduled check look all prices up again.
3. **The NEVO food group** of the linked food (`FoodSections`). Groups are a nutrition grouping,
   so words of the food's English name refine them: "tinned", "canned" or "pickled" vegetables,
   fruit, legumes and fish go to tins and jars, "frozen" anything to frozen, "fresh" herbs and
   ginger "root" to produce, "flour" and "starch" to baking, "muesli" to breakfast, "oil" to
   sauces and oil (butter stays with dairy).
4. **Other**, at the end of the list.

Negligible ingredients (spices and the like) are never on the list, so they have no section to set.

What AH's app API offers here, checked on 2026-11-15 with the anonymous token and eleven requests:
- The product search (`/mobile-services/product/search/v2`) gives every product a `mainCategory`
  and a `subCategory` (e.g. "Koffie, thee" › "Suiker, poedersuiker"); nothing finer, and no field
  saying where in a store a product is (no aisle, shelf or route position).
- The product detail (`/mobile-services/product/detail/v4/fir/{webshopId}`) and the category list
  (`/mobile-services/v1/product-shelves/categories`) that older third-party clients used both
  answer 404 now.
- The AH app sorts "Mijn lijst" in a chosen store's walking order, but that lives in the logged-in
  shopping list; no anonymous endpoint for a store's route was found, so the route is fixed here.

## Product pictures

Offers and shopping-list items carry the URL of the store's own picture (`Offer.imageUrl`,
`ShoppingItem.imageUrl`); the server stores only the URL, never the picture, and the apps load it.
Referencing the stores' pictures in this private, non-commercial app is the same kind of use as
reading their offers; they are never copied or redistributed.

Where the URLs come from:

| Store | Field | Renditions | Used |
|---|---|---|---|
| AH | `images[]` of a product (offers and product search) and of a bonus group | each with `width`, `height`, `url`. A product's picture (also a group that is one product): five squares, 800, 400, 200 px WebP, 48 px GIF, 80 px JPEG, under `/dam/product/` (`rendition=200x200_WEBP`). A group made up for the week ("Alle …", about half the groups): its own picture of several products, 200 and 708 px WebP, under `/mam/bonus/` (`rendition=200px`) | the narrowest at least 200 px wide (a 200 px WebP, 10 to 25 KB), else the widest |
| Jumbo | `image` of a promotion in the offers page payload | one, 300 × 300 PNG (about 130 KB) | that one |
| Lidl | `image` of a tile's `data-grid-data` | `imageList_V2[].variants[]` per ratio (4:3, 3:4), each `smallUrl` 380 × 285 (about 160 KB PNG) and `mediumUrl` 772 × 579 (about 630 KB); `image` is the 4:3 `smallUrl` | `image` |

A shopping-list item shows the picture of its best offer in the week (the one that saves
most, the rule the app uses for the row's badge), or else the picture
of the AH product its regular price comes from (stored with the price, shared like it), or none.
An account that set the ingredient's price by hand gets no product picture: that price is not the
product's, and a hand price often means the product found was the wrong one. Offers stored before
pictures existed get theirs at their store's next fetch (within a day), prices at the next weekly
lookup (`POST /api/prices/refresh` does it now).

The apps load these URLs, so the server keeps only https URLs on the stores' image hosts and paths
(`StoreImages`): `static.ah.nl/dam/product/` and `/mam/bonus/`, `www.jumbo.com/INTERSHOP/static/`,
`www.lidl.nl/assets/`. Anything else a page might hold (another host, plain http, `..` in the path)
is dropped, so a changed or hostile page cannot make the apps fetch an arbitrary address.

What the image hosts allow, checked on 2026-11-15 with a handful of plain GETs (no referrer, no
cookies; an `Origin` header to see CORS):

| Host | Without referrer | CORS (`Access-Control-Allow-Origin`) | Stable for a week |
|---|---|---|---|
| `static.ah.nl/dam/product/` | yes (tried with OkHttp's `okhttp/…`) | `*` | yes: an asset id and a `revLabel` in the URL, nothing signed or expiring, `max-age` about nine days |
| `static.ah.nl/mam/bonus/` | yes (tried with OkHttp's `okhttp/…`) | `*` | for the week: the week in the name (`…_WK46_ALLE_AH_GREENFIELDS_STOOFVLEES`) and a `version` hash, nothing expiring; but sent with `max-age=0`, so an app must cache it regardless of the headers to have it offline |
| `www.jumbo.com/INTERSHOP/static/` (Akamai Image Manager) | yes for a browser, Android's own (`Dalvik/…`), `ktor-client` or an app's own user agent; **the connection is reset for OkHttp's default `okhttp/…`** | none | yes: a fixed path per week and promotion (`…/Week%2046/Weekaanbiedingen-Week-46_56.png`), no query string, `max-age` about 22 days |
| `www.lidl.nl/assets/` (myracloud) | yes (tried with OkHttp's `okhttp/…`) | `*` | yes: content-addressed names (`gcp` + 32 hex), `Cache-Control: max-age` one year, `Last-Modified` two months back |

Every AH product and bonus group, Jumbo promotion and dated Lidl food tile in the responses
checked had a picture: all 111 AH offers (15 products, 96 groups), 15 AH search results, 270 Jumbo
and 45 Lidl offers (`LIVE_OFFERS=1` test, which now also counts the pictures kept).
Jumbo's is the promotion's picture, so for "Alle … of …" promotions it shows several products. AH
serves its WebP renditions with `Content-Type: image/jpeg`, so a loader must recognise the format
from the bytes (Android's decoder and Skia do). AH's anonymous token endpoint refused every request,
the server's own included, from 02:41 to about 03:00 UTC on 2026-11-15 (500, or 400 "Client not
supported"), then worked again; during such an outage offers and prices keep their previous values.

The apps show no product pictures since the Offers screen and the old shopping list went (issue 478): the
server still sends `images` with the offers, for an installed app. They loaded from the stores directly (the web client
AH's and Lidl's only, as Jumbo sends no CORS headers), with the product's first letter until the picture had loaded; the
README of v0.1.15 describes it.

## Recipe pictures

A recipe from an account's cooking site carries the picture its page shows (`RecipeSummary.imageUrl`,
for example `/api/recipes/12/image?v=3f2a9c0d1e2b4a5f`); recipes made or generated in the app have
none. The cooking site is a Hugo site, and the sync takes the first of:

1. the front matter's featured picture: `featured_image`, `image`, `cover` (or `cover.image`), or the
   first of `images`;
2. the first picture in the page's text: the geekdoc theme's `{{< img name="…" >}}`, Hugo's
   `{{< figure src="…" >}}`, or Markdown's `![…](…)`;
3. the first picture file, by name, in the page's bundle (the folder of an `index.md` page).

A reference is the name of one of the front matter's `resources` (what `img` refers to), a path
relative to the page's folder, or a path from the site's root, looked up in `static/` and then
`assets/`. The owner's site uses the second form in one page bundle (`recipes/ala_mario`: two
`resources`, shown with `img`); the others have no pictures yet. Pictures on other websites are not
fetched, and nothing outside the checkout of the account's site is read, also not through `..` or a symbolic link.

The server keeps a copy at most 800 pixels on its longest side (smaller ones keep their size), turned
upright as its EXIF orientation says, as a JPEG (quality 0.82, typically 50 to 150 KB), in
`<MEALPLANNER_IMAGE_DIR>/<account>/<recipe>.jpg`. The picture is not cropped: its aspect ratio is the
photo's. It uses only the JDK's `javax.imageio`, which reads JPEG, PNG, GIF and BMP; WebP, HEIC and CMYK
JPEGs, files over 20 MB and pictures over 60 megapixels are skipped, with one warning in the log per
version of the file, and the recipe imports without a picture. A sync never fails because of a
picture.

Each sync compares the SHA-256 of every picture file with the one it last read: a changed picture is
copied again (and gets a new `v`), an unchanged one is left alone, and the copy of a recipe that is
gone, or whose page no longer shows a picture, is deleted. That is so for the bank's recipes: a recipe the account
took from the bank keeps the copy it had, whatever happens to the page (issue 340), until the recipe is deleted.
Setting another cooking site deletes the copies of the bank's recipes until the new site is synced. Accounts that read the server's cooking site (issue 208)
read its one clone, but each keeps copies of its own, under its own recipe ids: a copy is about 130 KB (the
one photo on the site in November 2026: 3.2 MB as taken, 134 KB as copied, 0.12 s to scale), so a copy per
account costs little, and a picture is served by the same check as any other: the account's own recipe. `GET /api/recipes/{id}/image` serves the copy to the
account that owns the recipe (404 to any other), with
`Cache-Control: private, max-age=31536000, immutable`: the URL changes when the picture does. It needs
the login like every other call, so the apps fetch it with their access token rather than handing the
URL to an `<img>` or an image loader that does not send it.

## Nutrition: NEVO

NEVO-online 2025/9.0 (RIVM) can be downloaded free of charge from
<https://www.rivm.nl/nederlands-voedingsstoffenbestand/gebruik-nevo-online/download-bestand>
after accepting the conditions of use, so the download is a manual step.

- The data may only be used unchanged and with the reference
  "NEVO-online version 2025/9.0, RIVM, Bilthoven". Show that reference in the app.
- Do not commit the dataset to this repository; the server imports it from a local file.

The main file `NEVO2025_v9.0.csv` is UTF-8, `|`-separated, with decimal commas and one row per
food (2,328 foods). Values are per 100 g, except for foods marked `per 100ml` (mostly drinks).
An empty cell means "no value", not zero.

## Nutrition: a product's label

A product NEVO does not have (a protein bar of a brand) gets the values of its own label (issue 351), typed in the app
from the packaging today: energy in kcal, fat, saturated fat, carbohydrates, sugars, fibre, protein and salt, per 100 g
or per 100 ml. They are the account's own and are not shared. Salt is typed as the label gives it and kept as sodium,
as NEVO has it: a label's salt is its sodium times 2.5 (EU regulation 1169/2011), so 1 g of salt is 400 mg of sodium
(`Salt` in `shared/.../nutrition/Portions.kt`). A value the label does not give stays empty, which is unknown, as in
NEVO. `LabelNutrition.source` says where the values came from; it is empty for values typed from the label.

### Looked up at AH, Open Food Facts and Jumbo (issue 354)

The product's form can fill itself from a lookup; the person checks the values against the pack and saves. A lookup
saves nothing: the values found for one product differed between the two sources for six of seven products tried
(issue 339, step 0, 26 November 2026), so they are a suggestion, not a fact. The server asks the sources; the app asks
only the server (`server/.../ingredients/products/`). Routes, all as of 26 November 2026, confirmed by hand that day:

- **AH, by name:** the app's product search, `GET /mobile-services/product/search/v2?query=…&sortOn=RELEVANCE&size=15`
  with the anonymous token and headers of the offers (`AhApp`). Of each product: `webshopId`, `title`, `brand`,
  `salesUnitSize`. A multi-pack sold as one (`isVirtualBundle`, "4-pack", `4 stuks`) has no table of its own: its first
  item (`virtualBundleItems[0].productId`, with its `quantity`) is the one read, and the form says the values are of one
  item.
- **AH, by barcode:** `GET /mobile-services/product/search/v1/gtin/{13 digits}` gives the product, in the search's
  shape, or 404 with no body when AH does not have it. A 12-digit UPC-A is asked with a leading 0, a 14-digit code
  without its leading 0.
- **AH, the table:** `POST /graphql`, the app's GraphQL endpoint (no REST route gives a table any more: the product
  detail routes answer 404), with `query FetchProduct($productId: Int!) { product(id: $productId) { id title brand
  salesUnitSize tradeItem { contents { netContents } nutritions { basisQuantity nutrients { type value } } } } }`. An
  id AH does not have is answered 200 with `"data": null`. The table read is the first of `nutritions` whose
  `basisQuantity` is 100 g or 100 ml (`100.0 Gram`, `100.0 Milliliter`): a drink's is per 100 ml. A table on another
  basis (per portion only) is not converted: the lookup says AH gives no values per 100 g or 100 ml. The values are
  the nutrients with the GS1 codes `ENER-` (energy), `FAT`, `FASAT`, `CHOAVL`, `SUGAR-`, `FIBTG`, `PRO-` and `SALTEQ`
  (salt, kept as sodium through `Salt`), all text: `"18.0 g"`, `"1618.0 kJ (388.0 kcal)"`. A decimal comma is read as a
  point and `mg` as a thousandth of a gram. **"Less than" (`<0,5 g`) is read as the number itself (0.5)**: the most the
  product can have, as the label says no more. Energy is read in kcal only: a value in kJ alone is not converted. A
  nutrient the table does not list stays empty; one it lists in a form that does not read stays empty too and is named
  in the answer (`unread`), so the form says "Could not be read: …". Nothing is guessed.
- **The pack:** `tradeItem.contents.netContents` (`"50.0 Gram"`, `"1.0 Liter"`), else `salesUnitSize` (`"50 g"`); of a
  multi-pack (`"6 x 250 ml"`) its single item. The form offers it as a portion named "pack" ("item" for one of a
  multi-pack; "verpakking" and "los stuk" in Dutch), which the person can rename or remove. A count (`"4 stuks"`) offers
  none.
- **The piece** (issue 755): the lookup's answer has the pack's `pieces` and the weight of one (`piece`), read as the
  comparison reads them (`piecesOf`; see "Comparing a food's products"): a count in the pack's texts or the title
  (`8 stuks`) with a weight, shared by them, or the items of a multi-pack; Jumbo's by its own reading, which takes a portion
  of the table that is close to the share (`per portie (29 g)`). Both are null unless both are known: a count without the
  pack's weight gives no piece, nothing is guessed. Open Food Facts gives none. The form offers one piece in grams next to
  the pack ("piece = 29 g", "stuk" in Dutch; whole grams from 10 g, a tenth below) for a pack of two or more pieces whose
  values are not per 100 ml, not for one item of a multi-pack (the item is the portion already); it is saved unrounded as the
  food's weight per piece (`gramsPerPiece`), as "Save to my foods" saves a compared product's, and can be changed or
  emptied first.
- **Open Food Facts, by barcode only:** `GET https://world.openfoodfacts.org/api/v3/product/{barcode}?fields=product_name,brands,quantity,nutrition_data_per,nutriments`,
  asked only when AH does not have the barcode, has no table that reads (with its energy), or does not answer. Found:
  200 with `result.id` `product_found`; unknown: 404 with `product_not_found`. Its values are numbers: `energy-kcal_100g`,
  `fat_100g`, `saturated-fat_100g`, `carbohydrates_100g`, `sugars_100g`, `fiber_100g`, `proteins_100g`, `salt_100g`;
  an absent key is not given (a 0 is often a field nobody filled in, which the person sees and corrects). Its `_100g`
  values are per 100 ml for a product whose `quantity` is in ml or l and per 100 g for one in g or kg; without a
  quantity that reads the basis is not guessed: the answer leaves it open and the person chooses it in the form before
  saving. Values given per portion only (`nutrition_data_per` other than `100g`) are not read. Its `product_name` often leaves the brand out, so the first of
  `brands` is put before it when it does not have it.
- **Jumbo, by barcode only** (issue 747): asked when neither AH nor Open Food Facts has values for the barcode, so that a
  barcode either has values for is answered as before. It is the scan in the shop's own lookup (see "What a scan costs"):
  the product stored by a scan or a word's list while its values are kept, else Jumbo's public search with the barcode as
  its word, without a login, a product counting only when its own `ean` is the barcode; what Jumbo answered is stored for
  the scan and the comparison too, a barcode it has not got is remembered for a day, and asking it counts as one of the
  account's 10 scans a minute, beyond which the form says to try again in a moment (`jumbo_busy`). So the diary's scan, the
  new-food form and the recipe editor's barcode button find what the scan in the shop finds, and ask Jumbo no more often.
  The form is filled with Jumbo's title, its values, its basis, its pack (the net content the price buys) and its piece
  (see "The piece") and says "Values from Jumbo"; the source kept is `jumbo:<sku>`. Jumbo's barcode route is asked for 8, 12, 13 or 14 digits only,
  as the scan is.

**Open Food Facts' terms.** The database is under the Open Database License (ODbL), its contents under the Database
Contents License. Reuse needs the credit "Open Food Facts" with a link: the product's form shows "Values from Open Food
Facts" and a line with the licence and a link to openfoodfacts.org wherever such values are open, and the list of
products and the recipe editor's search name Open Food Facts after the values of a product that has them. The
values are kept only in the account's own product, not shared and not distributed. Each request names the app, its
version and a contact in its `User-Agent` (`MealPlanner/<version> (<contact>)`), the contact from the server setting
`MEALPLANNER_OPENFOODFACTS_CONTACT` (an e-mail address or a web page of whoever runs the server); without it the server
never asks Open Food Facts and the form says so. Reads are limited to 15 a minute per address, beyond which an address
is banned: the server holds its own requests to at most 15 in any minute for all accounts together (`RequestLimit`), and
one beyond that is not sent: the form says to try again in a moment. No text search is used: its search is limited
further and asked not to be used as one types.

**What can break.** Both are undocumented or volunteer-run. AH's GraphQL endpoint answers errors with 200, so `data`
is read and a missing one is a failure; AH has removed routes before (the REST product detail, 404 since at least 15
November 2026). Open Food Facts answered 502 for a while on 26 November. A source that does not answer, or answers in a
form that is not understood, is said in the form ("AH did not answer."), which is then typed by hand; it is logged on
the server as a warning.

**Where the source is kept.** `LabelNutrition.source` holds the source and its reference in one text: `ah:<AH's product
id>` or `off:<barcode>` (or `jumbo:<sku>`, letters and digits, for a Jumbo product saved from the comparison or the
scan in the shop, issue 720; an app from v0.1.20 or before shows that text as it is and saves it back unchanged), only
when at least one value came from it (a product found without a table that reads gives its name and pack, and the
values typed are the label's, with no source); once a value or a basis the source gave is changed in the form after the
lookup, `;changed` follows (`ah:61758;changed`), and the form shows "Values from AH, changed by hand". A value is saved
as it was given or typed: the form shows at most three decimals, and a value whose text is left as shown is saved as
the number it stood for, so a product opened and saved without a change is the same product.

### Comparing a food's products (issue 678)

`GET /api/products/compare` lists the products of a word at the stores with their values (README, "Comparing a food's
products (server)"), at AH and at Jumbo, which are fetched side by side. It asks AH with the calls above, on the same anonymous token (`AhApp`):

- **The list:** one product search, `GET /mobile-services/product/search/v2?query=<the word>&sortOn=RELEVANCE&size=15`,
  of which each product's `webshopId` (a multi-pack's own number), `title`, `brand`, `salesUnitSize`, `priceBeforeBonus`
  (the regular price, also while on offer; a product without one is still listed, without a price) and the picture of
  `images` (as the regular prices take it, and only from AH's picture host, see "Product pictures") are kept, and its
  shelf, `mainCategory` and `subCategory` (issue 744; none unless both are given). The first page only: the 15 products
  AH ranks first and the sponsored ones it puts in the page, so 15 to 18 (4 of the 9 lists of 18 December 2026 had 17 or
  18, with 2 or 3 sponsored; every one is kept).
- **The values:** one GraphQL `FetchProduct` per product, of a multi-pack sold as one its first item, read as the lookup
  reads it (per 100 g or 100 ml only, `<` as the number, kcal only, salt as sodium). An id AH answers with `data: null`,
  and a product without such a table, are listed without values.
- **Pieces:** from the same answer's `netContents` and `salesUnitSize` and the search's title. A multi-pack's item is a
  piece (`6 x 250 ml`: 6 of 250 ml; a 4-pack sold as one of a 330 ml item: 4 of 330 ml). A pack whose texts or title
  count pieces (`8 stuks`, `12 Stuks`) and that has a weight gives that weight over the count. A count without a weight,
  or a weight without a count, gives no piece. AH's own texts for a pack of wraps were not recorded (only Jumbo's, below,
  which count pieces in the title), so whether AH writes the count in `salesUnitSize`, the title or neither is not known.

**Politeness.** AH is asked only when an account asks for a word, or at night for the foods the accounts use (below),
with the word alone (in lower case, nothing of the account), never for a category or the assortment. The words people
ask one at a time, and each call in AH's one turn ("All calls to
AH share one turn" above): half a second after the end of the call before, whichever word, account or lookup it was
for, and ahead of the weekly price lookup's calls; a word two accounts ask at once is fetched once. A new word costs one search and one call for each product whose values are not stored from the last 90 days
(`MEALPLANNER_PRODUCT_VALUES_DAYS`), so at most 19 calls. A word asked again within 7 days (`MEALPLANNER_PRODUCT_DAYS`)
costs none; after them it costs the one search, and a call only for a product new on the list or whose values are older
than the 90 days. One account starts at most 5 new words a minute: a word counts once, also when AH and Jumbo are asked
for it in two requests. A search that fails, or a fetch that takes over 2 minutes, makes the whole word fail: the stored
list, if any, is given and said to be old, and nothing new is stored. A values call that fails for a product with older
values stored does not: the kept values are given, the new list is stored, no further values are asked for in that
fetch, and the store is not said to have failed (the products' `fetchedAt` shows the age). The next word that lists the
product tries again. A product with no values stored whose call fails fails the word.

**Jumbo (issue 679).** One call a word (also after the 7 days: nothing else is asked, and the tables it gives replace the kept values and their time), to the endpoint and with the headers of "Jumbo: search and product data" below:
`POST https://www.jumbo.com/api/graphql`, the operation `SearchMobileProducts` with `{"input": {"searchType": "keyword",
"searchTerms": <the word>, "offSet": 0}}`, the headers `content-type: application/json`, `apollographql-client-name:
JUMBO_WEB`, `apollographql-client-version: master-v41.1.0-web` and the browser `User-Agent` the offers reader sends
(`JumboProducts`). Nothing else is sent: no cookie, no account, no contact, nothing that names this server. The search
asks for `id`, `title`, `subtitle`, `brand`, `ean`, `image`, `categories { name }`, `price { price }`, `promotions { tags
{ text } }` and `nutritionsTable { columns rows }` (written from the recorded answers, as the site's own query text was
not kept), and the answer gives everything the tables hold, so **no call per product follows**. `categories` (since issue
744) is the product's path of shelves from the root, 2 to 5 levels: the field its product page shows as the breadcrumb.
The site's own search asks for the root only, so this is a field Jumbo's search page does not ask for,
on the same public route; an answer without it, or with it empty or null, is read as before, with no shelf.

- **Read** (`JumboProductReader`, tested on the recorded answers): `id` is the product's number; `subtitle` its pack;
  `price.price` in cents is the regular price; the texts of a product's `promotions[].tags[]` are its promotion, as Jumbo
  shows them, joined by " · "; `image` only from `https://www.jumbo.com/dam-images/`; `ean` when it is digits; the shelf
  is the names of `categories` in their order, none when a level has no name. The table
  is read by its words, not its places: the column whose header names 100 g or 100 ml (an empty column or a portion's
  before it is fine), rows by their label in Dutch or English in any case, the energy in kcal in the row `Energie` or the
  one after it that has no label, before or after its number (`1240 kJ/297 kcal`, `kJ 1188 / kcal 282`). A value the
  table does not give is not known, not 0: fibre in 6 of the 13 recorded tables; a table in kilojoules only has no kcal; a
  product without a table, or without a column per 100, is listed with its price and pack and no values.
- **A piece** weighs the pack over the count in the title (`12 Stuks` on `740 g`, or `4 x 150 g`). When the table has a
  portion column with a weight in grams in its header (`Per 61.7 g`, `per portie (29 g)`, `80 g = 1 Wrap`) within 5 % of
  that share, the portion's figure is the piece's weight, as it is the label's own. A portion further off is a serving of
  several pieces, so the share wins: the pack over its count is one piece by definition. A portion alone, with no count
  in the title or a multi-pack's `n x`, makes no piece.

**Politeness kept for Jumbo.** Jumbo is asked only when an account searches a word that is not stored from the last 7
days, or at night for the foods the accounts use (below), never for a category or the assortment, and only the first page of the word (`offSet` 0, 24 to 27 products; no
paging). One call at a time for the whole server and at least one second after the end of the one before
(Jumbo's `StoreTurn`, whoever asks, a person's call before a background run's), and the two stores do not wait for each
other. A word asked again within the time
is answered from the stored list without a call. Any answer that is not a 200 with `data` and the page of products
(a status, an `errors` answer, a form not understood) is "did not answer": the stored list is given and said to be
failed, and the other store's products come all the same. A request may leave one store out (`?stores=`), so that an
app can ask each on its own.

#### Products of another kind (issue 744)

The rule is in README, "Comparing a food's products (server)" (`sameKind`). It was chosen on the stores' answers of 18
December 2026 for nine words, one search per word and store as the server asks them (the tables of the issue's
comments); trimmed to the products and their shelves they are `ah-search-shelves-*.json` and
`jumbo-search-shelves-*.json` under `server/src/test/resources/products/`, and `SameKindTest` holds the rule to them.

- **What each store gives.** AH: a main and a sub category per product, nothing finer, in the search and the barcode
  route alike. Jumbo: the whole path from the root, 2 to 5 levels, for all 220 products. Jumbo's finest levels split a
  kind by flavour or pack (yoghurt by kind, cola by can and bottle), so its path is counted to the third level; its second
  level ("Mexicaanse keuken") holds the salsa with the wraps.
- **What it leaves out.** Of the 368 products (AH 148, Jumbo 220), three, all at Jumbo: under "tortilla wraps" the salsa
  and the meal kit (22 of 24 stay), under "havermout" a muesli (24 of 25). Every other list keeps every product, AH's all
  of them: "skyr" keeps 24 of 24 at Jumbo (two skyrs it files under quark stay by their name), "yoghurt" every yoghurt
  (AH spreads them over seven shelves, the largest 7 of 18), "kipfilet" its chicken (Jumbo's largest shelf holds 12 of 25).
- **Strays it keeps.** AH's oat bars under "havermout" (more bars than oats, so no shelf holds half), Jumbo's ready-made
  wrap under "wraps" (its shelf names wraps), Jumbo's dessert quarks under "magere kwark" (a shelf of three), a
  vegetarian slice under "kipfilet", and a baby food pouch with "Havermout" in its name. Under a one-word search a stray
  whose name holds the word stays: a "Chunky Wrap Salsa" under "wraps" would.
- **Rules tried and not taken.** Keeping only the most common shelf, at either level, or leaving out the shelves of
  under a fifth of the list or of one or two products, each lose real yoghurts, oats, fillets or wraps, as the stores
  file one kind on several shelves.

#### Products whose title lacks the word (issue 750)

The shelf rule cannot leave out a product on the right shelf: under "yoghurt" AH's kwark is a yoghurt-shelf product. For a
search of one word the server (`titleHoldsWord`) therefore leaves out the products whose title does not hold the word,
the owner's rule "title must hold it", but per store and only where at least 4 of every 5 titles of the store's list hold
it. Titles are read as the shelf rule reads them (case and accents ignored, a final "s" optional, a word under three
letters not counted, so "kip a" is the one word "kip"); a search of two or more words is not touched. Both rules are
decided on the store's whole list and a product goes when either leaves it out. The limit exists because without it the
rule also left out 17 of Jumbo's 24 products under "wraps" (all real tortillas), 13 of its 25 under "havermout" and 6 of
its 25 under "kipfilet" (4 real fillets). With it, on the answers of 18 December 2026: AH "yoghurt" holds the word in 16
of 18 titles, so "Arla Lactofree magere kwark 4-pack" and "Melkunie Breaker zero perzik 4-pack" go; AH "skyr" (13 of 18),
Jumbo "kipfilet" (19 of 25), "wraps" (7 of 24) and "havermout" (12 of 25) stay whole; every other list holds the word in
all titles. The limit's weakness: a store whose list is a third strays, or whose products' titles lack the word, keeps
them. AH's oat bars under "havermout" stay, their titles hold the word.

**What is stored** (`ProductSearch.sq`): per store and word the time of the list and its products in order, and per
product what the list says (its shelf among it) and its values and pack as of when they were fetched. A list not fetched for 30 days after
it went stale goes when the next word is fetched, with the products no list has any more; see `docs/deploy.md`.

#### Fetched ahead at night (issue 690)

Every night at 04:00 in Amsterdam (`MEALPLANNER_FETCH_AHEAD_HOUR`; off with `MEALPLANNER_FETCH_AHEAD=off`) the server
asks both stores for the words of the foods the accounts use, with exactly the calls above, so that a person's first
comparison of such a food is answered from what is stored. What the stores are asked and how:

- **The words.** One per food: of the ingredients of the accounts' own recipes and the rows of their shopping lists of
  this week and the next, without what only seasons, Water and Salt; an ingredient by the word that names the
  food itself (issue 724, `ProductsAhead.wordsFor`, also the word "Compare" on a row of the list searches), chosen from its
  names, its own and then its aliases (kept in the order of their text), that are a word a comparison takes: (1) a name
  that another of the account's ingredients also has (any of them, the negligible too) is passed over, unless every
  name is such; (2) of the rest, the name whose words are all words of the NEVO food's Dutch name, the one with most
  words ("Kwark magere" gives "magere kwark", not "kwark" and not the alias "skyr", which sorts last); (3) else the last
  name, as the weekly price lookup takes them last first. A word the old rule gave
  is simply no longer asked and, unless a person searches it, is removed once stale for 30 days; no migration; a row without
  an ingredient by its name on the list. In lower case with one space between words, as a search stores it; a food two
  accounts use is one word. The stores get the word alone, as for a search: nothing says which account uses the food.
- **Which and how many.** Per store, only words whose list is missing or would go stale within a day, never fetched
  ones first and then the oldest, at most 50 a night (`MEALPLANNER_FETCH_AHEAD_WORDS`). A word is the comparison's
  fetch: at AH one search and a call per product whose values are not kept from the last 90 days (up to 19 calls), at
  Jumbo one call.
- **Pace.** The two stores side by side, each one word after the other, every call in the store's turn as a background
  run's: half a second after the call before at AH, a second at Jumbo, and after any call a person is waiting for. A
  person's word is not held by the run's: it waits for the call in flight at most. A word a person asks while the run
  fetches it is fetched once, with its calls a person's from then on.
- **Stopping.** A store that fails 3 words in a row (a word fails as a search does: the search fails, or the whole fetch
  takes over 2 minutes) is asked nothing more that night; the other store goes on. A word not fetched is due again the
  next night. With 50 new words the first nights cost AH about 800 calls (some 13 minutes) and Jumbo 50; after that
  each food in use costs AH about one search and Jumbo one call every 6 days.

### Read from a photo of the label (issue 470)

In the Android app a photo of the nutrition table fills the new-food form. The table is read on the phone: no request is
made, no language model is used, and the photo is neither saved nor shown outside the camera screen (it is held in memory,
read and discarded).

- **Engine:** Tesseract 5.5 (Apache License 2.0) through Tesseract4Android 4.9.0 (Apache License 2.0, from JitPack, the
  `cz.adaptech.tesseract4android` group only). It needs no Google Play services (`verify<Variant>NoPlayServices` stays true).
- **Language data:** `eng.traineddata` and `nld.traineddata` of tessdata_fast (Apache License 2.0), in
  `composeApp/src/androidMain/assets/tessdata`. They are copied to the app's private storage on first use.
- **Reading:** two recognitions per photo (page segmentation as a single column and as a single block) are merged by
  `LabelReader` (`shared/.../nutrition/LabelReader.kt`), which holds the rules and is tested on the uncorrected text of real
  tables (`LabelFixtures.kt`, each with the barcode of its product at Open Food Facts; no pictures are kept). A number read
  with doubt is marked "check this"; one not read stays empty, never zero.
- **Doubt:** a value is marked when the table's own sums do not fit: kJ and kcal that differ by more than 3 % (the one the
  macros fit is taken), energy more than 3 % over (or, with fat, carbohydrates and protein all read, less than 85 % of) what
  9, 4, 4 and 2 kcal a gram of fat, carbohydrates, protein and fibre give (the true tables of the tests gave 0.88 to 1.00),
  sugar over carbohydrates, saturated fat over fat, protein, carbohydrates, fat, fibre and salt over 100 g together; and a
  number read without its g. What no table can have (over 100 g, over 900 kcal) is not read.
- **Limit:** on photos of curved or coloured packs Tesseract misreads digits (a lost decimal point, a "g" read as 9); the
  rules repair what the table's own sums show, and mark what they cannot be sure of.

## Jumbo: search and product data (issue 675)

Whether Jumbo's products can be searched with their nutrition, found out on 17 December 2026 from requests really made
to jumbo.com (22 requests in all, about 15 of them GraphQL calls, two to three seconds apart, one at a time, a plain browser user
agent, no login, no cookie, nothing sent that names this project). The answers are recorded under
`server/src/test/resources/products/jumbo-*.json`; since issue 679 the server reads them in the comparison
(`JumboProducts`, see "Comparing a food's products" above) and `JumboProductsTest` tests the reader on them.

**Verdict.** A text search exists and works without login or token. The nutrition table is in the search answer itself, so
one call lists up to 24 products with it. It is not an official API: it is the call Jumbo's own site makes.

### The calls

1. **The search page** `GET https://www.jumbo.com/producten/?searchTerms=tortilla+wraps` answers 200 with HTML, but its
   `__NUXT_DATA__` holds no products ("Helaas! We hebben niets gevonden voor tortilla wraps"): the list is loaded by the
   browser after the page. The page is of no use for a search. (One request; certain.)
2. **The search** `POST https://www.jumbo.com/api/graphql`, a Cosmo router (federated GraphQL). The site's own JavaScript
   (the search page's chunk under `/_nuxt/`) sends the operation `SearchMobileProducts($input: ProductSearchInput!)`
   with `{"input": {"searchType": "keyword", "searchTerms": "tortilla wraps", "offSet": 0}}` (the site adds `id`,
   `friendlyUrl`, `sort`, `currentUrl` and a `bloomreachCookieId`; none was needed). It answers `searchProducts { start
   count products { … } }`: `count` is all matches (89 for "tortilla wraps", 33 for "griekse yoghurt", 59 for "magere
   kwark" and "coca cola", 35 "havermout", 48 "pindakaas", 62 "volkoren brood"), a page holds 24 to 27 products, the next
   page is `offSet` 24, 48, … (tried for tortillas: 0, 24, 48, all 200). Tried with seven words (wraps, Greek yoghurt, kwark, oats, peanut butter, cola, bread), 10 of the GraphQL calls were searches.
3. **A product** the same endpoint with `query { product(sku: "81319ZK") { … } }` gives one product with the same fields
   (tried for one product; its table equals the search's, the test checks it). A product's address is
   `/producten/<slug>-<sku>` (the sku is digits and letters: `81319ZK`, `428922BKR`).
4. **The product page** `GET https://www.jumbo.com/producten/santa-maria-tortilla-wraps-medium-8-stuks-320-g-81319ZK`
   answers 200 and embeds the product in its `__NUXT_DATA__` (the same flat array as the offers page, 830 KB of HTML):
   an object with `nutritionsTable`, `ean`, `ingredients`, `productAllergens`, `origin`, `manufacturer` and more. One
   product tried; its values equal the GraphQL answer's. Not recorded as a fixture (830 KB; the GraphQL answer holds the same values). Reading it costs a whole page and gives nothing the search does
   not, so it is not recommended.

Schema introspection is switched off ("GraphQL introspection is disabled by Cosmo Router"), so which fields exist was
read from the site's JavaScript and a page's data and tried: those named below exist and answered.

### What one product holds (search and `product(sku:)`)

| Field | Content (examples) |
|---|---|
| `id` | the sku, `778049ZK` |
| `title` | `Jumbo Large Tortilla Naturel 12 Stuks`: often with the number of pieces ("12 Stuks") and sometimes the weight |
| `brand` | `Jumbo`, `Santa Maria` |
| `subtitle` | the pack size as text: `740 g`, `4 x 150 g`, `6 x 1.5 L`, `1000 g`; `null` for some (an Optimel kwark) |
| `ean` | the barcode, `8726900010537`: the same one AH and Open Food Facts use, so the products could be matched |
| `image` | `https://www.jumbo.com/dam-images/fit-in/360x360/Products/….png`, a 360 px picture (the page has 720 px too) |
| `link` | `/producten/<slug>-<sku>` |
| `price.price` | the regular price in cents (179 is 1,79 euro) |
| `price.pricePerUnit` | `{price, unit}` in cents: `kg`, `l`, or `pieces` (`33` per piece for a 8-pack at 2,65: only some products, so not a reliable count) |
| `price.promoPrice` | `null` for every product tried, also those in a promotion: **the price in a promotion is not here** |
| `promotions[]` | `{id, title, tags[].text}` with the deal as text: `2 voor 3,49`, `2+1 gratis`, `5+1 gratis`, `Gratis bezorging`, `Bij 3 stuks`; an empty list when there is none. The price is not a number, so a saving would have to be worked out from the text |
| `availability.isAvailable` | whether the product can be ordered |
| `nutritionsTable` | `{columns[], rows[][]}`, below; `null` for some products |

### The nutrition table

A table is text for people, in the label's own words, and it **varies from product to product**; what the 13 recorded products
with a table and the other results seen showed:

- The first column is the label, one column is per 100 g or 100 ml: its header is `Per 100 g`, `per 100 g`, `per: 100 g`,
  `per 100 g:`, `100 g`, `Per: 100ml`, `Per 100 ml`, `per 100g`. It is at the same index in every row, but sometimes
  not the second: an empty column (`null` header) can come before it, and in one product seen (`Old El Paso Mini`, not recorded) the column of one portion stands before it.
- Further columns are a portion: `Per 61.7 g`, `per portie (40 g)`, `80 g = 1 Wrap`, `Per 1 PTN`, `Portie*`, `30 g Gemiddelde portie`,
  and `%ADH` or `RI*` columns. **A portion with its weight in the header is what one wrap weighs** (Jumbo's own large
  wrap 61.7 g, a medium 40 g, a mini 21.7 or 29 g; Schär 80 g "= 1 Wrap"; 740 g over 12 wraps is 61.7 g, so the portion
  is a piece). Tables with only the per 100 g column, or a portion that says "PTN", have no weight.
- Energy is one row `Energie` in kJ with the next row (label empty) in kcal (`294.0 kCal`; one value per column), or both in
  one cell: `1240 kJ/297 kcal`, `414 kJ / 99 kcal`, `kJ 1188 / kcal 282`, `kJ 507` over `kcal 122`, `180kJ/` over `42kcal`, and
  `51.00 kcal / 217.00 kj` in a row `Calories/Energy (energy; method of determination unknown or variable)`.
- The nutrients are `Vetten`, `waarvan verzadigde vetzuren`, `Koolhydraten`, `waarvan suikers`, `Vezels`, `Eiwitten`, `Zout`; sometimes
  also `Zetmeel`, `Toegevoegde suikers`, `Sodium`, vitamins and minerals. Labels have a trailing space or colon
  (`Eiwitten `, `Energie:`), another case (`eiwitten`) or are English (`Fat, Total (fat, total)`, `Carbohydrate, Available`,
  `Protein, Total; Method Of Determination Unknown Or Variable`). Footnotes are rows with one cell.
- Values are text with a unit and a point or a comma: `9.1 g`, `0g`, `0.30 g`, `1243.0 kJ`.
- **Fibre (`Vezels`) is missing from some tables**: 7 of the 13 recorded products with a table have a `Vezels` row and 6 have none: Santa Maria's wraps, Optimel's kwark, Campina's Griekse Stijl and High Protein yoghurts and both Coca-Colas. A comparison on fibre has to say "not given", not 0.
- **Some products have no table at all** (`nutritionsTable: null`): of the first 24 tortilla results 2 (Jumbo's own "High Proteïne" and "Wortel"), of the next 24 five more (Jumbo's plain and Sweet Chili tortillas and chips); of the 24 first results for "havermout" 2, "pindakaas" 1, "coca cola" 1. The page of such
  a product has none either (not tried for each).
- The table has no energy per 100 g in kcal as a number: it has to be read from the text above (the same job as AH's
  `1618.0 kJ (388.0 kcal)`).

### Pieces and portions

The number of pieces is in the title ("12 Stuks", "8 Stuks", "5 Stuks 200 g") for most wraps, not as a field. Two
products (`Santa Maria Medium` 8 wraps, `Old El Paso Volkoren`) have `pricePerUnit` in `pieces`. A portion's weight is in
the table's header (above). A pack's weight is in `subtitle` (`740 g`; `4 x 150 g` for a multi-pack; `1000 g` or `1 kg`
for the same pack, as Jumbo writes both). Weight per piece would be the pack's weight over the pieces, or the portion
column where it says so.

### What each call needs, and how it answered

- **Headers.** `content-type: application/json` and the two headers the site sends itself, `apollographql-client-name`
  and `apollographql-client-version` (`JUMBO_WEB`, `master-v41.1.0-web`). Without them: 200 with
  `{"errors":[{"message":"No client headers provided"}]}`. Any value did (`x` and `1` were accepted), so the version
  is not checked, as far as one try shows. A plain browser `User-Agent`, as the offers reader sends.
- **No cookie, token, login or CSRF value.** None was sent and none was set by an answer that was used.
- **A refusal:** one request with neither headers nor a user agent (curl's own) was answered with an HTTP/2 stream reset
  (`INTERNAL_ERROR`), not a status: the edge (Akamai, in front of Jumbo) turns a bare client away. This was not pursued
  or got round. It was seen once, so how the edge decides is not known.
- **Asked in a row** (the GraphQL calls, about 15 of the 22 requests, one every 2.5 seconds, one at a time): every one answered 200 in 0.18 to 0.29
  seconds, with no rate-limit header, `429` or block. Whether a faster pace is refused was not tried, on purpose.
- **Not found out:** how long a table or a price is valid; whether the answer depends on the store or a delivery address
  (none was set, so the prices are the default ones); whether Jumbo's sort order (`sort` in the input) could rank by
  something useful; whether the site's terms allow a program to ask (they were not read).

### What a comparison with Jumbo would cost

- One search of a word is **one call**, giving 24 to 27 products with name, pack, price, promotion text, picture and
  table. Each further 24 products is one more call (`offSet`). A comparison of the first page needs no call per
  product; opening each product's page is not needed.
- A comparison with AH is dearer: AH's search gives no table, so AH costs one call for the search and one GraphQL
  call per product (see "Looked up at AH, Open Food Facts and Jumbo").
- **Rate and politeness for a comparison:** ask only when a person searches, once per word and page, store the answer on
  the server and ask again only when it is older than the set time (the owner asked for this), never a category or
  the whole assortment, at most one call at a time and a pause of a second or two between calls, the same browser user
  agent as the offers, and give up quietly (say "Jumbo did not answer") on any answer that is not a 200 with `data`. The
  endpoint is the site's own and may change without notice; the tables are free text, so every value read has to be
  checked (a missing fibre is not 0) and nothing may be guessed.

## Scanning a product and finding ones like it (issue 702)

For the scan in the shop (issue 674, the third board of the mock-up): the scanned product on top, "Products like it:
<word>" with "Change", and the stores' products under it with the difference against it. Found out on 17 December 2026
from **32 requests** to the stores' public routes (AH 21, Jumbo 11), one at a time, at least 2.5 seconds apart, with the
headers the server sends itself (AH: the anonymous token, `User-Agent: Appie/8.60.0`, `x-application: AHWEBSHOP`;
Jumbo: the browser `User-Agent` and the two `apollographql-client-*` headers of "Jumbo: search and product data"), no
login, no cookie, nothing that names the owner, this project or this machine. **None was refused or slowed**: all 200,
in 0.09 to 0.59 seconds. One AH answer was lost to a full disk on this machine and asked again, so AH's count has it
twice. The answers are under `server/src/test/resources/products/` (`ah-gtin-*`, `ah-like-*`, `ah-shelf-*`,
`jumbo-ean-*`, `jumbo-like-*`, `jumbo-shelf-*`): AH's cut to the fields read here, Jumbo's as answered (cut to 15
products and the fields of a title where the earlier look recorded them: `jumbo-like-griekse-yoghurt`, `-pindakaas`,
`-havermout`, `-coca-cola`); each request body is the `SEARCH_QUERY` of `JumboProducts` with the fields named below.
`LikeProductsLookTest` checks this section against them.

### The findings

1. **Jumbo answers a barcode.** `SearchMobileProducts` with the barcode as `searchTerms` (`searchType: "keyword"`, as for
   a word) returns that product alone (`count` 1, the same `ean`) for both barcodes tried (`8726900010537`, a Jumbo
   tortilla; `8712800100775`, a Campina yoghurt that Jumbo and AH both sell). It is the call `JumboProducts` already
   makes, so no other operation is needed; the answer holds the table too when the query asks for it (the recorded ones
   did not, to stay small). Not tried: a barcode Jumbo does not have (`count` 0 is expected), 12 or 14 digits.
2. **AH's barcode route names the shelf.** `GET /mobile-services/product/search/v1/gtin/<barcode>` gives, besides what
   `AhProducts.barcode` reads, `mainCategory` and `subCategory` as Dutch text: the wraps (`7311310331276`) are
   "Pasta, rijst, wereldkeuken" / "Taco, tortilla, wrap, burrito"; the Campina yoghurt "Zuivel, eieren" / "Griekse
   yoghurt"; Coca-Cola Zero, the 1,5 L bottle (`5000112646719`; `5000112646856` is the 6 x 1,5 L pack of the table below, which was not asked at AH) "Frisdrank, sappen, water" / "Cola zero, suikervrij, light". Every product
   of a search answer has the same two fields. No id comes with the names.
3. **AH's search can be narrowed to a shelf.** Its answer has `filters`; the one with `id` `taxonomy` ("Soort") lists
   the shelves of the matches as `{id, label, count}` (for "tortilla wraps": `1618` "Taco, tortilla, wrap, burrito" 24,
   `4182` "Mexicaanse keuken" 32, `44383` "Groentewraps" 7, ...: a product is in more than one, at different levels).
   `&taxonomyId=<id>` on the same search route narrows it (24 of the 32 for the wraps, the count of the filter), and
   **without `query`** it lists the whole shelf (`taxonomyId=1618`: 40 products, among them taco shells the word does not
   find). One call either way, 15 a page (`size`; the answer gave 15 to 18 products to `size=15`: 4 of the 15 lists
   had more, so the first 15 are read). So from a scan: the barcode (1 call), a search of a word for the id of the shelf
   whose label is the `subCategory` (1 call, and it is the word's own list), the shelf (1 call).
4. **Jumbo's search answer names a product's group; shelves can be walked.** The query of this look asked for no
   category on a product (the site's own product fields were not kept by the earlier look and no field was guessed;
   issue 744 later found `categories`, the product's whole path, which the comparison now asks for, see "Comparing a
   food's products"), but the answer carries
   `facets` (the one with `key` `category` lists the groups the matches are in: the barcode of the tortilla gives
   "Wereldkeukens, kruiden, pasta en rijst", the yoghurt "Zuivel, boter en eieren", the word "tortilla wraps" ten groups
   with the number in each), `breadcrumbs { text }`, `categoryId` and `categoryTiles { count catId name friendlyUrl }`.
   A shelf is `searchType: "category"`, `searchTerms: "producten"` and `friendlyUrl: "<group>/<shelf>/"` as the facet or
   tile gives it: it answers the shelf's products (24 to 26, `offSet` pages) and the tiles one level down. Picking the
   group from the barcode's search again (`friendlyUrl` with the keyword search) shows no deeper tile. The wraps are
   found at "Wereldkeukens, kruiden, pasta en rijst" (1807 products) > "Mexicaanse keuken" (107) > "Wraps en taco's"
   (47) > "Wraps" (42): **one call per level, and a choice among 12 tiles at each**, which nothing but a person or a
   word match can make. The tree's root (the site's `MobileCategoryAisles`) and the leaf "Wraps" were not asked.
5. **The word is the same for both stores and tables come with it.** One call lists 24 to 27 products at Jumbo with
   their tables; at AH one search and then a call per product for the values, as the comparison does.

### The comparison

The word is made by `likeWord` (`LikeWord.kt`, tested by `LikeProductsLookTest`) from a product's title and brand, below.
"Same kind" was judged by hand on the first 15 products of each list (AH's list is cut at 15): the kind is named in the
first column; a flavour, size, pack or fat percentage of the same kind counts, a different food does not. "Shelf" is
the store's category (AH: `taxonomyId`; Jumbo: its shelf listing, tried for the wraps only, as it takes 3 or 4 calls and a
choice at each level). The ones left out are in the test.

| Scanned product (barcode) | Word by the rule | Jumbo, word | AH, word | AH, shelf | Jumbo, shelf |
|---|---|---|---|---|---|
| wraps: Santa Maria Tortilla Wraps Medium 8 Stuks 320 g (7311310331276) | `tortilla wraps` | 13 of 15 (a salsa, a meal kit) | 15 of 15 | 13 of 15 (2 taco-shell packs) | 15 of 15 (`wraps-en-tacos`) |
| Greek yoghurt: Campina Griekse Stijl Yoghurt 2% Vet 1 kg (8712800100775) | `griekse yoghurt` | 15 of 15 | 15 of 15 | 15 of 15 | not tried |
| cola zero: Coca-Cola Zero Sugar 6 x 1,5 L (5000112646856) | `zero sugar` | 4 of 15 (Fanta, Cruesli, Monster, Jumbo's drinks) | 2 of 15 (sauces, syrups, ice tea) | 15 of 15 (9 Coca-Cola, 3 Pepsi, 3 AH) | not tried |
| bread: Waldkorn - Volkoren Brood (8726900077509) | `waldkorn volkoren brood` | 13 of 15 (2 multigrain) | 15 of 15 | 13 of 13 (the shelf has 13, all AH's own) | not tried |
| peanut butter: Calvé Pindakaas Regular 350 g (8711200428953) | `pindakaas` | 15 of 15 | 15 of 15 (4 multi-packs) | 15 of 15 (9 multi-packs of Calvé's pot) | not tried |
| cheese: Beemster Jong Belegen Kaas 6 Plakken 0,150 kg (8712243044452) | `jong belegen kaas` | 15 of 15 (6 are blocks) | 15 of 15 | 15 of 15 (slices only) | not tried |
| oats: Quaker Havermout 600 gr (8710398507631) | `havermout` | 13 of 15 (a muesli, a wheat porridge) | 6 of 15 (8 protein bars, a porridge drink) | 15 of 15 | not tried |
| **Together** (without the cola) | | **88 of 105** (84 of 90) | **83 of 105** (81 of 90) | **101 of 103** | |

What the table says:

- **The rule works where the name says what the product is** (six of seven words are what a person would type, and 15
  of 15 at both stores for the yoghurt, peanut butter and cheese). It fails where the brand is the kind: "Coca-Cola Zero
  Sugar" becomes `zero sugar`, which finds sauces and syrups. The recorded `coca cola` finds 15 colas at Jumbo, all
  Coca-Cola's own (no other brand to compare with). Jumbo names with no brand in front (`Waldkorn - Volkoren Brood`, brand
  field "Merkloos", or "Neutraal (merkloos)") keep the brand word in front: still found (15 of 15 at AH, 13 at Jumbo).
- **The word finds what AH calls something else in too**: for oats AH's word lists protein bars that say
  "havermout" in the name, 6 of 15.
- **AH's shelf is the better list** (101 of 103) and the only one that saves the two failures, but it is **AH only**, takes
  the barcode being known at AH, and its leaf can be narrow (13 products, all AH's own, for the Waldkorn loaf) or hold
  other things (taco shells). Multi-packs of one product fill it (9 of 15 for peanut butter, 4 in the word's).
- **Jumbo's shelf cannot be found from a scan** without a choice among tiles at each level; for the wraps, where it was
  walked, it is as good as AH's.
- **AH's titles name the same things in other words** (`Santa Maria Tortilla wraps original 8x medium`, `Campina Yoghurt
  Griekse stijl 2%`): the rule makes `tortilla wraps` and `yoghurt griekse` of them (checked in the test), a different
  order but a word AH finds.

### The rule for the word

From the title of the product as the store that knows it writes it, and its brand:

1. Lower case; ` - ` (Jumbo's bakery names) is a space.
2. Remove what is a pack or a count: a number with `g`, `gr`, `gram`, `kg`, `ml`, `cl`, `l`, `liter`, `stuks`, `stuk`,
   `st`, `plakken`, `x` or `-pack` (`320 g`, `0,150 kg`, `8 Stuks`, `6 Plakken`, `8x`, `2-pack`), also as `6 x 1,5 L`,
   and a number with `%` or `+` (`2%`, `48+`).
3. Remove the brand when the title starts with it (the store's `brand` field), unless nothing is left.
4. Remove the words that only size or dress a pack: `mini`, `medium`, `large`, `xl`, `original`, `regular`, `stijl`, `vet`,
   `heel`, `half`, `voordeelverpakking`, `ca`.
5. Keep the first three words that are left.

`likeWord` may get more words, but only from products like these: every word is a guess
about what a person means.

### Recommendation

**Use the word, at both stores, for the first version.** One rule, one text the person can see and change, the same
call that "Compare" already makes for a typed word (its stored lists, its seven days, its nightly run and the limit of
5 new words a minute all apply), and it needs no category in the answer of either store. Of the two ways it is the one
that works at Jumbo; AH's shelf is better but would be a second path that only AH has.

- **What the person sees:** the scanned product with its values on top (from the store that knows the barcode); under
  it "Products like it: tortilla wraps" with "Change"; below, both stores' products with the difference against the
  scanned one, the better ones first. "Change" is a text field: the word typed is searched as any word of "Compare" is,
  at both stores, and the line says the word that was used. When the list is poor the person sees it in the names and
  changes the word; this is the answer to the failures above (`zero sugar` → `cola`).
- **A barcode known at one store only:** the name and brand come from that store (Jumbo's `title` and `brand`; AH's
  `title` and `brand` from the gtin route) and the word is made as above; the other store is asked for the word.
  Known at neither: Open Food Facts is asked (its `product_name` and `brands`, the call of the label lookup) only when
  the server has a contact set, and its name goes through the same rule; with no contact, or an unknown barcode, the
  screen shows the barcode with the word field empty ("Type what it is") and nothing is searched until the person types.
- **What the first scan costs:** at **Jumbo** 2 calls, the barcode and then the word, about 0.2 to 0.3 s each plus the
  one second of its turn (the table of the scanned product comes with the barcode call): about 2 seconds. At **AH** the barcode
  (1), the word's search (1) and the values of the products whose values are not stored (up to 15, one of them the
  scanned product's if it is not in the list), each after the 0.5 s of AH's turn: up to 17 calls, about 10 to 12 seconds
  when nothing is stored, and the barcode call alone when the word was fetched within 7 days and the values are kept. The two stores
  are asked side by side, so the app can show Jumbo's part (`?stores=`) first.
- **Not in the first version, and why:** AH's shelf. When the word's list at AH is mostly another shelf than the scanned
  product's (the gtin route says it; for the cola 2 of 15, for oats 6 of 15) the shelf by `taxonomyId` would give a
  better AH list for 2 calls more. A follow-up issue can add that if changing the word turns out to be needed too often.
  Jumbo's shelf is not worth trying: it cannot be found from a scan.

### What a scan costs (issue 708)

The server answers `GET /api/products/scan?barcode=` (README, "Comparing a food's products (server)") with the calls
above and no others; each is a person's call in the store's turn, so a scan waits for the call in flight at the store, not
for the night's fetch. AH and Jumbo are asked side by side, and only for what is not stored:

| Store | First scan of a barcode | Scan again within the time |
|---|---|---|
| Jumbo | 1 call: the barcode as the search word; the table comes with it. A product counts only when its own `ean` is the barcode. | none while the product's values are kept (90 days); a barcode Jumbo has not got is remembered for a day |
| AH | 1 call: the barcode route (`gtin`), and 1 more, the product's values, when they are not stored | none while the values are kept (90 days); a barcode AH has not got is remembered for a day |
| Open Food Facts | 1 call, only when neither store has the barcode and `MEALPLANNER_OPENFOODFACTS_CONTACT` is set; its own limit of 15 a minute for the whole server applies | asked again: its product is not stored (it has no store) |

So a barcode both stores know costs at most 3 calls (about 2 seconds at Jumbo and 1 to 2 at AH, side by side), and a
word asked afterwards by `GET /api/products/compare` lists the scanned product without a call for its values. A scan that
asks a store counts one of the account's 10 a minute. Not asked live when this was written: a barcode Jumbo has not got
(the server takes an answer with no product, or with another `ean`, as "not known"), and a 12-digit barcode at Jumbo
(the server asks it as its 13-digit EAN, with a leading 0).

The label lookup of a barcode (`GET /api/products/barcode/…`, issue 747) asks Jumbo through the same steps, Jumbo alone (AH
being its own to ask), and only when AH and Open Food Facts have no values for the barcode: it reads what is stored, makes
Jumbo's one call otherwise, stores the answer and counts one of the account's scans.

### Not found out

- A barcode Jumbo has not got, a barcode of 12 or 14 digits at Jumbo, and whether Jumbo's barcode search finds a product
  by an `ean` it lists only as a multi-pack's.
- Whether AH's shelf list pages by `page` (the answer's `links.next` says so; not asked), and whether `taxonomyId` has
  a parent to climb to (the filter lists levels together, with no parent field).
- Jumbo's product field for its shelf: found by issue 744, `categories { name }` (not in the site's own search query,
  which asks for the root only).
- Whether the sites' terms allow this: the owner chose to go on (issue 702).
