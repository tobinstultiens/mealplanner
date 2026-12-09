package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceHistory
import dev.tobins.mealplanner.server.prices.PriceScope
import dev.tobins.mealplanner.server.prices.PriceStore
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.Instant
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A ticked row of the list of the week's picks keeps what its offer saved when it was ticked (issue 116), so a store's
 * saving on the list says what the shop saved: a pick changed or an offer ended since takes nothing back. And a tick sent
 * late keeps what the phone showed, within the row's bounds.
 */
class TickSavingTest {
    private class Offers(override val store: Store, var offers: List<Offer>) : OfferSource {
        override suspend fun fetch() = offers
    }

    private val week = "2026-11-16"
    private val monday = "2026-11-16"

    /** The day after Jumbo's offer ended: it ran on Monday and Tuesday. */
    private val wednesday = "2026-11-18"

    /** A kilo pack of chicken at a quarter off, on Monday and Tuesday only. */
    private val chickenOffer = Offer(Store.JUMBO, "Jumbo Kipfilet 1 kg", "25% korting", packSize = "1 kg", validFrom = week, validUntil = "2026-11-17")
    private val jumbo = Offers(Store.JUMBO, listOf(chickenOffer))

    private lateinit var db: Database

    /** The recipe of the chicken, picked by [ready]: 500 g a serving. */
    private var dinner = 0L

    private fun ApplicationTestBuilder.start(): HttpClient {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        db = openDatabase(config.databaseUrl).second
        application { module(config, db, listOf(jumbo), priceSource = null, verifier = TestTokens, today = { LocalDate.parse(monday) }) }
        return client("t")
    }

    private fun ApplicationTestBuilder.client(token: String) = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    /**
     * The offer stored, chicken at €10 a kg, and a dinner of 500 g of it picked for two servings: the week needs a kilo,
     * €10 at the regular price, so the offer saves €2.50 on it.
     */
    private suspend fun HttpClient.ready(): Ingredient = run {
        post("/api/offers/refresh")
        val chicken = post("/api/ingredients") { setBody(IngredientInput("Kipfilet", pricePerKg = 10.0)) }.body<Ingredient>()
        // What a late tick's store is checked by: the offer as recorded on Monday, when it ran (a refresh records at the real day).
        PriceHistory(PriceStore(db)).recordOffers(Store.JUMBO, listOf(chickenOffer), { "Kipfilet" }, Instant.parse("2026-11-16T10:00:00Z"))
        dinner = pickNew("Chicken", "500 | g | kipfilet", servings = 2)
        chicken
    }

    /**
     * The chicken's offer ran on Monday and Tuesday and is gone from Jumbo's page by Wednesday: the week's list goes by the
     * offers the stores have for the week, so from then on its row has none and a tick saves nothing of the server's own.
     * The price history still has Monday's offer, which a late tick's store is checked by.
     */
    private suspend fun HttpClient.offerEnds() {
        jumbo.offers = listOf(Offer(Store.JUMBO, "Jumbo Sla", "50% korting", validFrom = week, validUntil = "2026-11-22"))
        post("/api/offers/refresh")
    }

    /** Makes a recipe of one serving of [lines] and picks it for the week with [servings]; gives its id. */
    private suspend fun HttpClient.pickNew(title: String, lines: String, servings: Int): Long {
        val recipe = post("/api/recipes") { setBody(RecipeInput(title, 1, lines)) }.body<RecipeDetail>().summary
        servings(recipe.id, servings)
        return recipe.id
    }

    /** Picks recipe [id] for the week with [servings]. */
    private suspend fun HttpClient.servings(id: Long, servings: Int) =
        assertEquals(HttpStatusCode.OK, put("/api/picks/$week/$id") { setBody(PickInput(servings)) }.status)

    private fun WeekShopping.row(key: String): ShoppingRow = groups.flatMap { it.rows }.single { it.key == key }

    private suspend fun HttpClient.chicken(): ShoppingRow = get("/api/shopping/$week").body<WeekShopping>().groups.flatMap { it.rows }.single { it.name == "Kipfilet" }

    private fun userId(account: String = "t") = db.userQueries.selectBySubject("sub-$account").executeAsOne().id

    /** Ticking the account's shopping list as the server is on [day]: the day a tick's saving is worked out for. */
    private fun shopping(day: String, user: Long = userId()): WeekShoppingChanges {
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        val prices = priceScope.prices
        return UserScope(user, db, foods, offers, prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(day) }).shopping.weekChanges
    }

    private fun tick(day: String, key: String, checked: Boolean = true, shown: ShoppingCheck.Shown? = null): ShoppingRow =
        shopping(day).setChecked(week, ShoppingCheck(key, checked, shown = shown)).row(key)

    /** What a phone that ticked the chicken row on Monday, while the offer ran, says when it sends the tick later. */
    private val mondaysTick = ShoppingCheck.Shown(grams = 1000.0, saving = 2.5, savingStore = Store.JUMBO, tickedOn = monday)

    /** What the tick of [key] keeps, as stored: the euros it saved and the store of that offer; nulls when not ticked. */
    private fun saved(key: String, user: Long = userId()): Pair<Double?, Store?> =
        db.shoppingQueries.selectChecks(user, week).executeAsList().singleOrNull { it.itemKey == key }
            ?.let { row -> row.saving to row.savingStore?.let(Store::valueOf) } ?: (null to null)

    @Test
    fun aTickedRowKeepsWhatItSavedWhileItsPicksChange() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        val row = http.chicken()
        assertEquals(2.5, rounded(row.saving))
        assertEquals(null to null, saved(key), "not ticked")

        assertEquals(2.5, rounded(tick(monday, key).boughtSaving))
        assertEquals(2.5 to Store.JUMBO, saved(key))
        assertEquals(2.5, rounded(http.chicken().boughtSaving))

        // One serving fewer: the picks need half of it, and what was bought saved as much as it did.
        http.servings(dinner, 1)
        val fewer = http.chicken()
        assertEquals(500.0 to 1000.0, fewer.grams to fewer.boughtGrams)
        assertEquals(2.5, rounded(fewer.boughtSaving))
        assertEquals(2.5 to Store.JUMBO, saved(key))
    }

    @Test
    fun unTickingGivesTheSavingUpAndTickingAgainTakesThatOfTheMoment() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        tick(monday, key)
        http.servings(dinner, 1)

        tick(monday, key, checked = false)
        assertEquals(null to null, saved(key))
        // Ticked again with one serving left: the half still to buy saves half as much.
        tick(monday, key)
        assertEquals(1.25 to Store.JUMBO, saved(key))
        // Ticking a ticked row again (an app sending it twice) keeps what its tick saved.
        tick(wednesday, key)
        assertEquals(1.25 to Store.JUMBO, saved(key))

        // The picks come to need more: ticked again, it saves what the row saves now, on the 2 kg (€20) of the week.
        http.servings(dinner, 4)
        val again = shopping(monday).tickAgain(week, ShoppingRowKey(key)).row(key)
        assertEquals(2000.0, again.boughtGrams)
        assertEquals(5.0 to Store.JUMBO, saved(key))
    }

    @Test
    fun anOfferThatEndsAfterTheTickTakesNothingBack() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        tick(monday, key)
        assertEquals(2.5 to Store.JUMBO, saved(key))
        // Gone from the store's page: the row has no offer left, and what it saved stays.
        http.offerEnds()
        val row = http.chicken()
        assertNull(row.offer)
        assertEquals(2.5, rounded(row.boughtSaving))

        // Ticked once the offer had ended, the row saved nothing, and says so rather than nothing known.
        tick(wednesday, key, checked = false)
        tick(wednesday, key)
        assertEquals(0.0 to null, saved(key))
    }

    /**
     * "Not this ingredient" (issue 316): the row's deal and saving go at once, and a tick stored with the deal's saving
     * keeps it, as a tick whose offer ended does: it says what the shopping saved then. A tick made after it saves nothing.
     */
    @Test
    fun aTickKeepsItsSavingWhenTheAccountSaysItsOfferIsNotTheIngredient() = testApplication {
        val http = start()
        val chicken = http.ready()
        val key = "i${chicken.id}"
        assertEquals("Jumbo Kipfilet 1 kg", http.chicken().offer?.title)
        tick(monday, key)
        assertEquals(2.5 to Store.JUMBO, saved(key))

        val excluded = OfferExclusionRequest(Store.JUMBO, "Jumbo Kipfilet 1 kg", chicken.id)
        assertEquals(HttpStatusCode.OK, http.put("/api/offers/exclusions") { setBody(excluded) }.status)

        val row = http.chicken()
        assertNull(row.offer, "no deal")
        assertNull(row.saving, "and no saving to count")
        assertEquals(2.5, rounded(row.boughtSaving), "the stored tick keeps what it saved")
        tick(monday, key, checked = false)
        tick(monday, key)
        assertEquals(0.0 to null, saved(key), "ticked now, the deal is no longer offered")
    }

    @Test
    fun anOfferOfAStoreTheAccountDoesNotShopAtSavesNothingAtTheTick() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        tick(monday, key)
        assertEquals(0.0 to null, saved(key))
    }

    @Test
    fun aTickOfARowNotOnTheListKeepsNoSaving() = testApplication {
        val http = start()
        http.ready()
        // A row an app's list had before a pick changed: ticked all the same, it remembers nothing.
        shopping(monday).setChecked(week, ShoppingCheck("t:leek", true))
        val stored = db.shoppingQueries.selectChecks(userId(), week).executeAsList().single()
        assertEquals(listOf("t:leek", null, null, null), listOf(stored.itemKey, stored.saving, stored.savingStore, stored.grams))
    }

    @Test
    fun aTickSentAfterItsOfferEndedKeepsTheSavingThePhoneShowed() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.offerEnds()
        // Without it the tick saves what the row saves when it arrives, on the day after the offer: nothing.
        tick(wednesday, key)
        assertEquals(0.0 to null, saved(key))
        tick(wednesday, key, checked = false)

        assertEquals(2.5, rounded(tick(wednesday, key, shown = mondaysTick).boughtSaving))
        assertEquals(2.5 to Store.JUMBO, saved(key))
        assertEquals(2.5, rounded(http.chicken().boughtSaving))
    }

    @Test
    fun aTickOfTodayIsWorkedOutByTheServerWhateverThePhoneSays() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        // Sent on the day it was made: the offer is on the server's list still, so the phone's figure counts for nothing.
        assertEquals(2.5 to Store.JUMBO, lateTick(key, mondaysTick.copy(saving = 9.0), day = monday))
        http.offerEnds()
        assertEquals(0.0 to null, lateTick(key, mondaysTick.copy(tickedOn = wednesday)))
    }

    @Test
    fun aSavingOutOfBoundsIsLeftOutAndTheTickStoredWithTheServersOwn() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.offerEnds()
        val outOfBounds = listOf(
            mondaysTick.copy(saving = 10.01),
            mondaysTick.copy(saving = -1.0),
            mondaysTick.copy(saving = Double.NaN),
            // A phone whose clock runs ahead, a tick older than the phone keeps, and no day or a bad one.
            mondaysTick.copy(tickedOn = "2026-11-19"),
            mondaysTick.copy(tickedOn = "2026-09-01"),
            mondaysTick.copy(tickedOn = null),
            mondaysTick.copy(tickedOn = "last Monday"),
        )
        for (shown in outOfBounds) assertEquals(0.0 to null, lateTick(key, shown), shown.toString())
        // The edge of what is allowed: the row's whole price, and the oldest day (when no offer ran, so no store).
        assertEquals(10.0 to null, lateTick(key, mondaysTick.copy(saving = 10.0, tickedOn = "2026-09-23")))
    }

    /** What the tick of [shown] on [day] (Wednesday unless said) keeps; the row is left un-ticked after. */
    private fun lateTick(key: String, shown: ShoppingCheck.Shown, day: String = wednesday): Pair<Double?, Store?> {
        tick(day, key, shown = shown)
        return saved(key).also { tick(day, key, checked = false) }
    }

    @Test
    fun theStoreOfALateSavingCountsOnlyForAStoreWithAnOfferForTheRowAroundTheTick() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO, Store.AH))) }

        assertEquals(2.5 to Store.JUMBO, lateTick(key, mondaysTick))
        // The day before and the day after the offer's days count as around (a phone's clock is off by one) ...
        assertEquals(2.5 to Store.JUMBO, lateTick(key, mondaysTick.copy(tickedOn = "2026-11-15")))
        // ... a day further off does not: the saving stays, the store does not.
        assertEquals(2.5 to null, lateTick(key, mondaysTick.copy(tickedOn = "2026-11-14")))
        // A store of the account without an offer for the row, and one the account does not shop at.
        assertEquals(2.5 to null, lateTick(key, mondaysTick.copy(savingStore = Store.AH)))
        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        assertEquals(2.5 to null, lateTick(key, mondaysTick))
    }

    @Test
    fun theStoresOfAnotherAccountNeverMakeAStoreAcceptable() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        // Bob shops at Jumbo, which has the offer; that does not make Jumbo one of this account's stores.
        client("bob").put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }
        assertEquals(2.5 to null, lateTick(key, mondaysTick))
        http.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }
        assertEquals(2.5 to Store.JUMBO, lateTick(key, mondaysTick))
    }

    @Test
    fun aLateSavingIsCappedAtThePriceOfTheAmountThePhoneShowedNotOfWhatTheRowNeedsNow() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        http.offerEnds()
        // The phone showed the kilo (€10) with a better offer than the server has, €6 off; one serving was dropped since.
        http.servings(dinner, 1)
        assertEquals(500.0, http.chicken().grams)
        val shown = mondaysTick.copy(saving = 6.0)
        assertEquals(6.0 to Store.JUMBO, lateTick(key, shown))
        // More than the kilo cost, or than the amount the phone showed is worth: the server's figure.
        assertEquals(0.0 to null, lateTick(key, shown.copy(saving = 10.01)))
        assertEquals(0.0 to null, lateTick(key, shown.copy(grams = 500.0)))
        // An amount out of bounds (more than twice the row's) is left out, so the cap is the row's price as it is.
        assertEquals(0.0 to null, lateTick(key, shown.copy(grams = 1500.0)))
        assertEquals(5.0 to Store.JUMBO, lateTick(key, shown.copy(grams = 1500.0, saving = 5.0)))
    }

    @Test
    fun aPhoneWhoseClockRunsAheadByADayIsTakenForTheServersDayAndNotFurther() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        // Dated the day after the server's: the server's day, whose offer is on its list, so the server works it out.
        assertEquals(2.5 to Store.JUMBO, lateTick(key, mondaysTick.copy(tickedOn = "2026-11-17", saving = 9.0), day = monday))
        http.offerEnds()
        assertEquals(0.0 to null, lateTick(key, mondaysTick.copy(tickedOn = "2026-11-19")))
        // Two days ahead is no clock but a made-up day: not believed.
        assertEquals(0.0 to null, lateTick(key, mondaysTick.copy(tickedOn = "2026-11-20")))
        val today = LocalDate.parse(wednesday)
        assertNull(mondaysTick.copy(tickedOn = "2026-11-20").tickDay(today))
        assertEquals(today, mondaysTick.copy(tickedOn = "2026-11-19").tickDay(today))
        assertEquals(LocalDate.parse(monday), mondaysTick.tickDay(today))
    }

    @Test
    fun theRouteTakesWhatThePhoneShowedAsJson() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        val answer = http.put("/api/shopping/$week") { setBody("""{"key":"$key","checked":true,"shown":{"grams":800.0,"saving":0.5,"tickedOn":"2020-01-01"}}""") }
        assertEquals(HttpStatusCode.OK, answer.status, answer.bodyAsText())
        // The tick is too old to be believed for its saving, but its amount counts.
        assertEquals(800.0, answer.body<WeekShopping>().row(key).boughtGrams)
    }

    @Test
    fun aSavingOfNothingKeepsNoStore() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        assertEquals(0.0 to null, lateTick(key, mondaysTick.copy(saving = 0.0)))
    }

    @Test
    fun aRowWithoutARegularPriceHasNoSavingToBelieve() = testApplication {
        val http = start()
        http.ready()
        val id = http.post("/api/ingredients") { setBody(IngredientInput("Spelt")) }.body<Ingredient>().id
        http.pickNew("Spelt", "300 | g | spelt", servings = 1)
        tick(wednesday, "i$id", shown = mondaysTick)
        assertEquals(0.0 to null, saved("i$id"))
    }

    @Test
    fun aTickSentLateKeepsTheAmountThePhoneShowed() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        // The row says a kilo; the phone showed 800 g, before a serving was added on another phone.
        assertEquals(800.0, tick(monday, key, shown = ShoppingCheck.Shown(grams = 800.0)).boughtGrams)
        tick(monday, key, checked = false)
        // Without it, the amount of the moment, as before.
        assertEquals(1000.0, tick(monday, key).boughtGrams)
    }

    @Test
    fun anAmountThatTheRowCouldNotHaveHadIsLeftOut() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        for (grams in listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY, 2001.0, 20_000.0)) {
            assertEquals(1000.0, tick(monday, key, shown = ShoppingCheck.Shown(grams = grams)).boughtGrams, "$grams")
            tick(monday, key, checked = false)
        }
        // Pieces of a row that counts none.
        assertEquals(null, tick(monday, key, shown = ShoppingCheck.Shown(pieces = 3.0)).boughtPieces)
        tick(monday, key, checked = false)
        // The most a row may have said: twice what it says now.
        assertEquals(2000.0, tick(monday, key, shown = ShoppingCheck.Shown(grams = 2000.0)).boughtGrams)
    }

    @Test
    fun aRowCountedInPiecesKeepsThePiecesThePhoneShowed() = testApplication {
        val http = start()
        http.ready()
        val egg = http.post("/api/ingredients") { setBody(IngredientInput("Ei", pricePerKg = 4.0)) }.body<Ingredient>().id
        http.pickNew("Eggs", "4 | ei | large", servings = 1)
        val key = "i$egg"
        assertEquals(4.0, http.get("/api/shopping/$week").body<WeekShopping>().row(key).pieces)
        assertEquals(3.0, tick(monday, key, shown = ShoppingCheck.Shown(pieces = 3.0)).boughtPieces)
        tick(monday, key, checked = false)
        assertEquals(4.0, tick(monday, key, shown = ShoppingCheck.Shown(pieces = 9.0)).boughtPieces)
    }

    @Test
    fun aLateTickOfAnotherPhoneDoesNotReplaceATickThatIsThereAlready() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        // The other phone ticked at once, on Monday; this one made its tick offline on Tuesday, and it arrives after.
        assertEquals(1000.0, tick(monday, key).boughtGrams)
        val late = tick(wednesday, key, shown = mondaysTick.copy(grams = 800.0, saving = 1.0, tickedOn = "2026-11-17"))
        assertEquals(1000.0, late.boughtGrams)
        assertEquals(2.5 to Store.JUMBO, saved(key))
    }

    @Test
    fun aLateTickOfOneAccountStoresNothingForAnother() = testApplication {
        val http = start()
        val key = "i${http.ready().id}"
        client("other").get("/api/shopping/$week")
        val otherId = userId("other")
        // The other account has no such ingredient or picks: its tick remembers nothing, and nothing of this account's changes.
        shopping(wednesday, otherId).setChecked(week, ShoppingCheck(key, true, shown = mondaysTick))
        assertEquals(listOf(null to null), db.shoppingQueries.selectChecks(otherId, week).executeAsList().map { it.saving to it.grams })
        assertEquals(emptyList(), db.shoppingQueries.selectChecks(userId(), week).executeAsList())

        tick(wednesday, key, shown = mondaysTick)
        assertEquals(2.5 to Store.JUMBO, saved(key))
        assertEquals(1, db.shoppingQueries.selectChecks(otherId, week).executeAsList().size)
    }
}

/** [value] to the cent, to compare euros worked out with doubles. */
private fun rounded(value: Double?): Double? = value?.let { Math.round(it * 100) / 100.0 }
