package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.ingredients.ShoppingKey
import dev.tobins.mealplanner.server.prices.RegularPack
import dev.tobins.mealplanner.shopping.ShopSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The price of a row (issue 787) where the list's own tests do not reach: deals by weight, loose produce, unknown amounts. */
class RowPriceTest {
    private val regular = RegularPack(Store.AH, "500 g", 500.0, 4.0)

    @Test
    fun aDealByWeightCostsTheWeightAtItAndSaysAbout() {
        val offer = offer("1,50 per 500 gram", paid = 0.75)

        assertEquals(RowPrice(2.1, Store.AH, about = true), priceOf(need(700.0), null, offer, null, regular, 8.0))
    }

    @Test
    fun aPercentageWithoutAPackComesOffTheWeightAndADealOfTwoPacksDoesNot() {
        assertEquals(RowPrice(3.0, Store.AH, about = true), priceOf(need(500.0), null, offer("25% korting", paid = 0.75), null, regular, 8.0))
        assertEquals(RowPrice(4.0, Store.AH, about = true), priceOf(need(500.0), null, offer("1+1 gratis", paid = 0.5), null, regular, 8.0))
    }

    @Test
    fun loosePiecesGoByTheirWeightUnlessThePackIsOnePiece() {
        val onions = need(300.0, ShopSection.FRUIT_VEG, pieces = 2.0)
        val bag = RegularPack(Store.AH, "1 kg", 1000.0, 2.0)
        val single = RegularPack(Store.AH, "per stuk", null, 0.9)

        assertEquals(RowPrice(0.6, Store.AH, about = true), priceOf(onions, null, null, ShoppingPacks(1, "1 kg"), bag, 2.0))
        assertEquals(RowPrice(1.8, Store.AH), priceOf(onions, null, null, ShoppingPacks(2, "per stuk"), single, 2.0))
    }

    @Test
    fun nothingIsSaidOfAnAmountThatIsNotKnownWhole() {
        val need = need(500.0).apply { gramsKnown = false }

        assertNull(priceOf(need, null, null, null, regular, 8.0))
        assertNull(priceOf(need(500.0), null, null, null, null, null))
    }

    private fun need(grams: Double, section: ShopSection = ShopSection.OTHER, pieces: Double = 0.0) =
        ShoppingNeed(ShoppingKey.Ingredient(1), null, "Food", section).also {
            it.grams = grams
            it.pieces = pieces
        }

    private fun offer(deal: String, paid: Double) =
        Offer(Store.AH, "Food", deal, validFrom = "2026-11-16", validUntil = "2026-11-22", paidShare = paid)

    private fun sum(vararg euros: Double) = sumOfPrices(euros.toList())

    @Test
    fun pricesAreAddedToTheCent() {
        assertEquals(0.3, sum(0.1, 0.2))
        assertNull(sum())
    }
}
