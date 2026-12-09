package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.server.ingredients.Catalogue
import java.time.LocalDate

/**
 * What the account eats often, to stock up on while it is on offer (issue 475, asked for by the owner as "things I eat
 * frequently in the last month"): a food of the catalogue logged in the diary on at least [LEAST_DAYS] of the last [DAYS]
 * days. The list of the week's picks ([WeekShoppingView]) suggests those with an offer that week, as its rows go by them.
 */
class EatenOften(
    private val ingredients: Catalogue,
    /** On how many days from the first date to the second each food was logged, by ingredient id (the diary's log). */
    private val daysLogged: (LocalDate, LocalDate) -> Map<Long, Int>,
    /** Today as the household sees it: the last of the days counted. */
    private val today: () -> LocalDate,
) {
    /**
     * The suggestions to stock up: each food eaten often that has one of [offers] (the offer a row of it would show, by
     * ingredient id), unless it is [onList] or [dismissed] (ingredient ids) or an own item has its name ([ownItems], by
     * [ownItemKey]): an own item put on the list for it may be read as another ingredient, by an alias. The days counted
     * are the last [DAYS] up to today, whatever week the list is of: they are what "often" means now. The most days first,
     * then by name.
     */
    internal fun suggestions(offers: Map<Long, Offer>, onList: Set<Long>, ownItems: Set<String>, dismissed: Set<Long>): List<StockUpSuggestion> {
        val until = today()
        return daysLogged(until.minusDays(DAYS - 1L), until).mapNotNull { (id, days) ->
            if (days < LEAST_DAYS || id in onList || id in dismissed) return@mapNotNull null
            val offer = offers[id] ?: return@mapNotNull null
            val name = ingredients.find(id)?.name?.takeIf { ownItemKey(it) !in ownItems } ?: return@mapNotNull null
            StockUpSuggestion(id, name, days, DAYS, offer)
        }.sortedWith(compareByDescending<StockUpSuggestion> { it.days }.thenBy { it.name.lowercase() }.thenBy { it.ingredientId })
    }

    companion object {
        /**
         * The name of the own item a suggestion to stock up on the food named [name] is put on the list as: the food's name,
         * cut to the longest an own item may have ([ShoppingExtraInput.MAX_NAME_LENGTH]), as a product's name may be longer.
         */
        fun ownItemName(name: String): String {
            val trimmed = name.trim()
            val most = ShoppingExtraInput.MAX_NAME_LENGTH
            if (trimmed.codePointCount(0, trimmed.length) <= most) return trimmed
            return trimmed.substring(0, trimmed.offsetByCodePoints(0, most)).trimEnd()
        }

        /** What an own item named [name], or one put on the list for a food named so, is matched by. */
        internal fun ownItemKey(name: String): String = Catalogue.normalise(ownItemName(name))

        /** The days counted back from today, today among them: "the last month". */
        const val DAYS = 30

        /**
         * On how many of those days a food must be logged to be eaten often. Proposed with issue 475, not chosen by the
         * owner: about twice a week.
         */
        const val LEAST_DAYS = 8
    }
}
