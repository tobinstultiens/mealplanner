package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which stores are worth a stop ([stops], issue 786), without a list around it. */
class StopsTest {
    private val all = Store.entries.toSet()

    /** A row with an offer per store that saves so many euros of the 100 it costs. */
    private fun row(vararg saves: Pair<Store, Double>, heldBy: Store? = null) = RowToBuy(
        saves.map { (store, euros) -> Offer(store, "Offer", "Deal", validFrom = "2026-11-16", validUntil = "2026-11-22", paidShare = 1 - euros / 100) }, heldBy,
    ) { offer -> saves.first { it.first == offer.store }.second }

    @Test
    fun theStoreThatSavesMostIsAStopHoweverLittle() {
        val rows = listOf(row(Store.LIDL to 0.02), row(Store.AH to 0.01))
        assertEquals(setOf(Store.LIDL), stops(rows, all, 5.0))
    }

    @Test
    fun ofStoresThatSaveTheSameTheFirstIsTakenWhateverTheOrderOfTheRowsOrTheRoundingOfASum() {
        // 0.1 + 0.7 is 0.7999999999999999 in doubles.
        val rows = listOf(row(Store.JUMBO to 0.1), row(Store.JUMBO to 0.7), row(Store.LIDL to 0.8))
        assertEquals(setOf(Store.JUMBO), stops(rows, all, 5.0))
        assertEquals(setOf(Store.JUMBO), stops(rows.reversed(), Store.entries.reversed().toSet(), 5.0))
        assertEquals(setOf(Store.LIDL, Store.JUMBO), stops(rows, all, 0.8), "the amount itself is enough")
    }

    @Test
    fun anExtraStoreCountsOnlyWhatItAddsToTheStops() {
        // Jumbo alone would save 7, but AH, where one goes for its 10, has nearly as good an offer on the same row.
        val nearlyAsGood = listOf(row(Store.AH to 10.0), row(Store.JUMBO to 7.0, Store.AH to 6.0))
        assertEquals(setOf(Store.AH), stops(nearlyAsGood, all, 5.0))
        // What Jumbo saves less on another row takes nothing off what it adds: that row is bought at AH.
        val better = listOf(row(Store.AH to 10.0, Store.JUMBO to 1.0), row(Store.JUMBO to 7.0, Store.AH to 2.0))
        assertEquals(setOf(Store.AH, Store.JUMBO), stops(better, all, 5.0))
        assertEquals(setOf(Store.AH), stops(better, all, 5.01))
    }

    @Test
    fun theStoreThatAddsMostIsTakenFirstAndCanMakeAnotherOneAddTooLittle() {
        // To AH's 20, Jumbo adds 6 and Lidl 7; once one goes to Lidl, Jumbo adds 6 - 4.
        val rows = listOf(row(Store.AH to 20.0), row(Store.JUMBO to 6.0, Store.LIDL to 4.0), row(Store.LIDL to 3.0))
        assertEquals(setOf(Store.AH, Store.LIDL), stops(rows, all, 5.0))
    }

    @Test
    fun whereNoSavingIsKnownTheFirstStoreWithAnOfferIsAStopAndWithoutOffersNoneIs() {
        val unknown = RowToBuy(listOf(Offer(Store.LIDL, "Offer", "Deal", validFrom = "2026-11-16", validUntil = "2026-11-22", paidShare = 0.5)), null) { null }
        assertEquals(setOf(Store.LIDL), stops(listOf(unknown), all, 5.0))
        assertEquals(setOf(Store.AH), stops(listOf(unknown, row(Store.AH to 0.01)), all, 5.0))
        assertEquals(emptySet(), stops(listOf(row()), all, 5.0))
        assertEquals(all, stops(listOf(unknown), all, 0.0))
    }

    @Test
    fun aHeldStoreIsAStopNextToTheOneThatSavesMostAndOneStoreAloneAlwaysIs() {
        val rows = listOf(row(heldBy = Store.LIDL), row(Store.JUMBO to 3.0, Store.LIDL to 1.0), row(Store.AH to 0.5))
        assertEquals(setOf(Store.JUMBO, Store.LIDL), stops(rows, all, 5.0))
        assertEquals(setOf(Store.LIDL), stops(listOf(row(heldBy = Store.LIDL)), all, 5.0))
        assertEquals(setOf(Store.JUMBO), stops(rows, setOf(Store.JUMBO), 5.0))
        assertEquals(setOf(Store.JUMBO), stops(rows, setOf(Store.JUMBO, Store.AH), 5.0), "a product at a store the account does not shop at holds none")
    }
}
