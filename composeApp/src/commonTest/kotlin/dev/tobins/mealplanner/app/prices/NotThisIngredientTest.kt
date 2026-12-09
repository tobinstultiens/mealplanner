package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusion
import dev.tobins.mealplanner.api.OfferSourceStatus
import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.api.PriceVerdict
import dev.tobins.mealplanner.api.Store
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** "Not this ingredient" (issue 316) as the screens see it: which exclusions count, and what they take off the lists. */
class NotThisIngredientTest {
    private fun offer(store: Store, title: String, deal: String = "25% korting", paidShare: Double? = 0.75) =
        Offer(store, title, deal, validFrom = "2026-11-16", validUntil = "2026-11-22", paidShare = paidShare)

    private fun exclusion(store: Store, title: String, ingredientId: Long, name: String = "Curry powder", at: String = "2026-11-17T10:00:00Z") =
        OfferExclusion(store, title, OfferExclusion.titleKey(title), ingredientId, name, at)

    private fun change(store: Store, title: String, ingredientId: Long, excluded: Boolean, at: String = "2026-11-18T09:00:00Z") =
        ExclusionChange(store, title, ingredientId, "Curry powder", excluded, at)

    @Test
    fun aWaitingExclusionCountsAtOnceAndAWaitingTakeBackTakesOneOutAtOnce() {
        val curry = exclusion(Store.JUMBO, "Hela curry", 3)
        val venison = exclusion(Store.AH, "Excellent hertenbiefstuk", 4, at = "2026-11-16T10:00:00Z")
        val known = listOf(curry, venison)

        assertSame(known, exclusionsInEffect(known, emptyList()))
        val buns = change(Store.JUMBO, "Kaneelbroodjes", 5, excluded = true)
        val pepsels = change(Store.JUMBO, "Bolletje Pepsels", 5, excluded = true, at = "2026-11-18T09:01:00Z")
        // The newest first, before the server's, as the server lists them.
        assertEquals(
            listOf("Bolletje Pepsels", "Kaneelbroodjes", "Hela curry", "Excellent hertenbiefstuk"),
            exclusionsInEffect(known, listOf(buns, pepsels)).map { it.title },
        )
        // Taken back by another title of the same product (another pack): the same exclusion.
        assertEquals(listOf(venison), exclusionsInEffect(known, listOf(change(Store.JUMBO, "Hela curry 500 g", 3, excluded = false))))
        // Made again while the server still has it: once.
        assertEquals(known, exclusionsInEffect(known, listOf(change(Store.JUMBO, "Hela curry", 3, excluded = true))))
    }

    @Test
    fun anExcludedOfferIsNoLongerTheIngredientsOnTheOffersScreen() {
        val curry = offer(Store.JUMBO, "Hela curry").copy(ingredientId = 3, ingredientName = "Curry powder", verdict = PriceVerdict(daysRead = 2, daysNeeded = 56))
        val paprika = offer(Store.AH, "Rode paprika 500 g").copy(ingredientId = 8, ingredientName = "Red bell pepper")
        val state = OffersState(listOf(curry, paprika), listOf(OfferSourceStatus(Store.JUMBO, null, 1, null)))

        val shown = state.withoutExcluded(listOf(exclusion(Store.JUMBO, "Hela curry", 3)))

        // Unmatched, and without the verdict, which the server gives the account's own offers only.
        assertEquals(curry.copy(ingredientId = null, ingredientName = null, verdict = null), shown.offers[0])
        assertEquals(paprika, shown.offers[1])
        assertEquals(state.sources, shown.sources)
    }
}
