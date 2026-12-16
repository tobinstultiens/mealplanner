package dev.tobins.mealplanner.server.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.DealTerms
import dev.tobins.mealplanner.server.prices.offers.FoodOffers
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * A week's offers on food and drink at the account's own stores ([FoodOffers]), the biggest saving first (issue 573): what "All offers" of the app's request
 * to a chat assistant lists. The offers are everyone's; only the choice of [stores] is the account's, read with every call.
 *
 * `total` counts the same offers the list is cut from. The saving is the part of the regular price the deal takes off ([DealTerms.paidShare], read from the offer alone): an offer
 * on something the account never cooks has no ingredient whose price it could be compared with. Of two that take the same
 * part off (compared to a hundredth of a percent), the stores take turns, and within a store the one that takes more euros off a pack comes first; one whose saving cannot be read comes last. A product a
 * store offers twice in the week (one offer ending, the next starting) is listed once, with the bigger saving.
 */
class OffersBySaving(private val offers: WeeklyOffers, private val stores: () -> Set<Store>, private val today: () -> LocalDate) {
    /** The offers of the week of [day] (today when null), Monday to Sunday, as "Foods I use" counts the week too. */
    fun week(day: LocalDate?): RankedOffers {
        val start = (day ?: today()).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val shops = stores()
        val ranked = offers.overlapping(start, start.plusDays(DAYS - 1))
            .filter { it.store in shops && FoodOffers.isFood(it) }
            .map { Ranked(it) }
            .sortedWith(BIGGEST_FIRST)
            .distinctBy { it.offer.store to it.offer.title }
            .let(::storesTakeTurns)
        return RankedOffers(start.toString(), ranked.take(RankedOffers.MAX).map { it.offer }, total = ranked.size)
    }

    /**
     * Of offers that take the same part off, the stores take turns (issue 620), so one store's "1+1 gratis" lines do not fill the list: each store's
     * best comes before any store's second. A store's own offers keep their order (most euros off a pack first) and the stores come in the order
     * of [Store]; the same offers always give the same order. [ranked] is already sorted, so equal savings are next to each other.
     */
    private fun storesTakeTurns(ranked: List<Ranked>): List<Ranked> =
        ranked.groupBy { it.saving }.values.flatMap { sameSaving ->
            val queues = sameSaving.groupBy { it.offer.store }.toSortedMap().values
            (0 until queues.maxOf { it.size }).flatMap { round -> queues.mapNotNull { it.getOrNull(round) } }
        }

    /** An offer with what it takes off: the part of the regular price, and the euros off one pack; null where unknown. */
    private class Ranked(val offer: Offer) {
        private val terms = DealTerms.of(offer)
        val partOff: Double? = terms.paidShare?.let { 1 - it }

        /** [partOff] rounded to four decimals (a hundredth of a percent): the offers that take the same part off compare equal, whatever the float arithmetic left behind. */
        val saving: Double? = partOff?.let { Math.round(it * SAVING_SCALE) / SAVING_SCALE }
        val eurosOffPack: Double? = terms.eurosPerPack?.let { paid -> offer.originalPrice?.minus(paid) }?.takeIf { it > 0 }
    }

    private companion object {
        const val DAYS = 7L
        const val SAVING_SCALE = 10_000.0

        /** The biggest part off first, then the most euros off a pack; the unknown last, the rest as stored (by store and title); the stores' turns are taken after. */
        val BIGGEST_FIRST: Comparator<Ranked> = compareBy<Ranked, Double?>(nullsLast(reverseOrder())) { it.saving }
            .thenBy(nullsLast(reverseOrder())) { it.eurosOffPack }
    }
}
