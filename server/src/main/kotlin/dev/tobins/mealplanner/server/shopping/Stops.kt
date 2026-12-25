package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.Pricing
import dev.tobins.mealplanner.shopping.bestOffer
import kotlin.math.roundToLong

/*
 * Which stores of the week's offers are worth a stop on the shopping list (issue 786): one always is, a second or third for a
 * few cents is not.
 */

/**
 * A row to buy as [stops] weighs it: its [offers] at the account's stores that can be valued, what each saves on it
 * ([saving]), and the store of the product taken for its food ([heldBy]), whose row goes by no offer.
 */
internal class RowToBuy(val offers: List<Offer>, val heldBy: Store?, val saving: (Offer) -> Double?)

/**
 * The stores of [shops] that are a stop. The one whose offers save most on the [rows] is, however little that is: one has to
 * shop somewhere. So is one that holds the product taken for a row. Every other store is one only when going there too saves
 * [leastSaving] euros or more on top of the stops there are ([addedBy]); the store that adds most is taken first, until none
 * adds enough. Of stores that save or add the same the first in the order of [Store] is taken, so that the same list always
 * gives the same stops.
 *
 * An offer that saves an unknown amount (an own item's) counts for nothing, but where no store saves a known amount the first
 * store with an offer is the best one. With a [leastSaving] of 0 every store is a stop. Someone who shops at one store goes there anyway, so that one is a stop whatever it
 * saves.
 *
 * [rows] must be the same whether or not a row is ticked, as a tick must not move the others while someone is in the shop.
 */
internal fun stops(rows: List<RowToBuy>, shops: Set<Store>, leastSaving: Double): Set<Store> {
    if (shops.size == 1) return shops
    val stops = rows.mapNotNullTo(HashSet()) { it.heldBy }.apply { retainAll(shops) }
    val inOrder = shops.sorted()
    // maxByOrNull gives the first of those that save the same.
    inOrder.filter { shop -> rows.any { row -> row.offers.any { it.store == shop } } }.maxByOrNull { rows.addedBy(it, emptySet()) }?.let(stops::add)
    while (true) {
        val next = inOrder.filter { it !in stops }.maxByOrNull { rows.addedBy(it, stops) } ?: break
        if (rows.addedBy(next, stops) < inParts(leastSaving)) break
        stops += next
    }
    return stops
}

/**
 * What going to [store] too saves on these rows, in [inParts]: for each row what its best offer there saves more than its
 * best one at the [stops] does, and nothing where it saves less, as the row is then bought at the stop.
 */
private fun List<RowToBuy>.addedBy(store: Store, stops: Set<Store>): Long =
    inParts(sumOf { row -> (row.savedAt(setOf(store)) - row.savedAt(stops)).coerceAtLeast(0.0) })

/** What this row saves at the best of its offers at [stores]; 0 without one, or when that is not known. */
private fun RowToBuy.savedAt(stores: Set<Store>): Double = bestOffer(offers.filter { it.store in stores })?.let(saving) ?: 0.0

/** [euros] in thousandths of a cent, so that a rounding in a sum decides neither between two stores nor about the amount. */
private fun inParts(euros: Double): Long = (euros * PARTS).roundToLong()

private const val PARTS = 100_000

/**
 * Euros [offer] saves on all of [need] that has a weight; null when that or the price is not known, when it counts a part
 * without a weight ([ShoppingNeed.partUnweighed]), or when it is less than a cent. It goes by the list's own amounts, so it counts what the picks' savings leave out: a line that says the food in
 * other words (issue 785), and salt that is to buy.
 */
internal fun Pricing.savingOn(need: ShoppingNeed, offer: Offer): Double? {
    if (need.partUnweighed) return null
    val paid = offer.paidShare ?: return null
    val perKg = need.ingredient?.let(::eurosPerKg) ?: return null
    return (need.grams / 1000 * perKg * (1 - paid)).takeIf { it >= LEAST_ROW_SAVING }
}

/** Under a cent a row says no saving. */
private const val LEAST_ROW_SAVING = 0.01
