package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the list says its rows cost and add up to (issue 787). */
class ShoppingPricesTest {
    private fun priced(key: String, euros: Double?, store: Store? = Store.AH, about: Boolean = false) =
        row(key).copy(price = euros, priceStore = store.takeIf { euros != null }, priceAbout = about)

    private fun list(vararg groups: ShoppingGroup, seasonings: List<ShoppingSeasoning> = emptyList()) =
        WeekShopping("2026-11-16", groups.toList(), seasonings = seasonings)

    private fun String.plain() = replace('\u00A0', ' ')

    private fun PriceSum?.says(strings: Strings = Strings.English) = this?.text(strings)?.plain()

    @Test
    fun aCardAndTheListSayTheSumOfTheirRowsToTheCentAndHowManyHaveNoPrice() {
        val list = list(
            ShoppingGroup(Store.AH, listOf(priced("i1", 0.1), priced("i2", 0.2), priced("i3", null)), price = 9.0, unpriced = 9),
            ShoppingGroup(Store.JUMBO, listOf(priced("i4", 15.0, Store.JUMBO))),
            ShoppingGroup(null, listOf(ShoppingRow("x:1", "Coffee", "Other"))),
        )
        assertEquals(listOf("€0.30 + 1 without a price", "€15.00", "1 without a price"), list.groupsToBuy.map { it.priceToBuy.says() })
        assertEquals("€15.30 + 2 without a price", list.priceToBuy.says())
        assertEquals("€15,30 + 2 zonder prijs", list.priceToBuy.says(Strings.Dutch))
        assertEquals("Costs €15.30, not counting 2 without a price", list.priceToBuy?.spoken(Strings.English)?.plain())
        assertEquals("Kost €15,00", list.groups[1].priceToBuy.spoken(Strings.Dutch).plain())
    }

    @Test
    fun oneApproximatePriceMakesItsSumsApproximate() {
        val list = list(ShoppingGroup(Store.AH, listOf(priced("i1", 1.0))), ShoppingGroup(null, listOf(priced("i2", 2.5, about = true))))
        assertEquals(listOf("€1.00", "about €2.50"), list.groups.map { it.priceToBuy.says() })
        assertEquals("ca. €3,50", list.priceToBuy.says(Strings.Dutch))
    }

    @Test
    fun aTickChangesNoSumAndABoughtRowNoPickNeedsIsInNone() {
        val list = list(ShoppingGroup(null, listOf(priced("i1", 4.0), priced("i2", null), row("i3", checked = true).copy(noLongerNeeded = true))))
        assertEquals("€4.00 + 1 without a price", list.priceToBuy.says())
        assertEquals("€4.00 + 1 without a price", list.withTicks(mapOf("i1" to true, "i2" to true, "i3" to false)).priceToBuy.says())
    }

    private val sugar = row("i12").copy(name = "Sugar", atHome = true)

    /** The app moves these rows itself before the server answers: the sums are of the rows it shows. */
    @Test
    fun theSumsStayThoseOfTheRowsShownWhenAFoodGoesToOrFromProbablyAtHome() {
        val list = list(ShoppingGroup(Store.AH, listOf(priced("i1", 4.0), sugar)), seasonings = listOf(ShoppingSeasoning(44, "Garam masala")))
        assertEquals("€4.00", list.priceToBuy.says())

        val added = list.withMoves(mapOf(12L to true, 44L to true))
        assertEquals("€4.00 + 2 without a price", added.priceToBuy.says())
        assertEquals(listOf("€4.00 + 1 without a price", "1 without a price"), added.groupsToBuy.map { it.priceToBuy.says() })

        // The server answered with a price, and the food goes back, or is set for every week.
        val answered = list(ShoppingGroup(Store.AH, listOf(priced("i1", 4.0), priced("i12", 1.19).copy(addedToBuy = true))))
        assertEquals("€5.19", answered.priceToBuy.says())
        assertEquals("€4.00", answered.withMoves(mapOf(12L to false)).priceToBuy.says())
        assertEquals("€4.00", answered.withAlways(mapOf(12L to ShoppingAlways.AT_HOME)).priceToBuy.says())
        assertEquals("€4.00 + 1 without a price", list.withAlways(mapOf(12L to ShoppingAlways.BUY)).priceToBuy.says())
        assertNull(answered.withAlways(mapOf(1L to ShoppingAlways.AT_HOME, 12L to ShoppingAlways.AT_HOME)).priceToBuy)
    }

    /** At home its row says no price, but the product's line does once it is shown, so the sum has it. */
    @Test
    fun aFoodFromProbablyAtHomeWithATakenProductCountsAtTheProductsPrice() {
        val product = ShoppingProduct(Store.AH, "1", "AH Suiker", "1 kg", 1.19, packs = 1, price = 1.19)
        val list = list(ShoppingGroup(Store.AH, listOf(priced("i1", 4.0), sugar.copy(product = product))))
        val added = list.withMoves(mapOf(12L to true))
        assertEquals("€5.19", added.priceToBuy.says())
        assertEquals("AH · 1 × 1 kg · €1.19", added.rowsToBuy.last().productLine(Strings.English)?.plain())
    }

    @Test
    fun aListOfAnOlderServerSaysNoPriceAndNoSum() {
        val product = ShoppingProduct(Store.AH, "1", "AH Wraps", "6 stuks", 2.49, packs = 2, price = 4.98)
        val list = list(ShoppingGroup(Store.AH, listOf(row("i1"), row("i2").copy(product = product))), ShoppingGroup(null, listOf(row("i3"))))
        assertNull(list.priceToBuy)
        assertEquals(listOf(null, null, null), list.rows.map { it.priceText(Strings.English) })
        assertEquals("AH · 2 × 6 stuks · €4.98", list.rows[1].productLine(Strings.English)?.plain(), "as before")
    }

    @Test
    fun aRowSaysItsPriceWhetherItIsAboutAndWhoseItIsWhenNotTheCards() {
        fun ShoppingRow.says(group: Store?, strings: Strings = Strings.English) =
            listOfNotNull(priceText(strings), priceStoreText(group, strings)).joinToString(" ").plain()
        assertEquals("€6.57", priced("i1", 6.57).says(Store.AH))
        assertEquals("€6.57 at AH", priced("i1", 6.57).says(Store.JUMBO))
        assertEquals("ca. €3,20 bij AH", priced("i1", 3.2, about = true).says(null, Strings.Dutch))
        assertEquals("about €2.00", priced("i1", 2.0, store = null, about = true).says(null), "set by hand: no store's")
        assertEquals("", priced("i1", null).says(null))
    }

    /** The title says the rest and the price is of all of it, so it says so. */
    @Test
    fun aTickedRowThatNeedsMoreSaysThatItsPriceIsOfTheWholeNeed() {
        val milk = priced("i1", 1.98).copy(checked = true, stillToBuy = ShoppingRest(pickUp = ShoppingPacks(1, "1 l")))
        assertEquals("€1.98 in all" to "€1,98 in totaal", milk.priceText(Strings.English)?.plain() to milk.priceText(Strings.Dutch)?.plain())

        val wraps = ShoppingProduct(Store.AH, "1", "AH Wraps", "6 stuks", 2.49, packs = 3, price = 7.47)
        val taken = priced("i2", 7.47).copy(product = wraps)
        assertEquals("AH · 3 × 6 stuks" to "€7.47", taken.productLine(Strings.English)?.plain() to taken.priceText(Strings.English), "one of the two")
        val rest = taken.copy(checked = true, stillToBuy = ShoppingRest(pickUp = ShoppingPacks(1, "6 stuks")))
        assertEquals("AH · 1 × 6 stuks more · €2.49" to "€7.47 in all", rest.productLine(Strings.English)?.plain() to rest.priceText(Strings.English)?.plain())
    }

    /** The server's saving goes by the weight, its price by the packs: with too few for the deal, only the price is true. */
    @Test
    fun anOfferThePriceDoesNotHaveSavesNothing() {
        fun row(deal: String, packs: Int?, price: Double? = 5.0) = priced("i1", price).copy(
            offer = Offer(Store.JUMBO, "Boter 250 g", deal, 2.0, validFrom = "2026-11-16", validUntil = "2026-11-22"),
            pickUp = packs?.let { ShoppingPacks(it, "250 g") }, saving = 0.4,
        )
        fun saving(row: ShoppingRow) = ShoppingGroup(Store.JUMBO, listOf(row)).savingToBuy
        assertEquals(0.0, saving(row("2 voor 4,00", 1)))
        assertEquals(0.4, saving(row("2 voor 4,00", 2)))
        assertEquals(0.4, saving(row("2 voor 4,00", 3)), "two at the deal")
        assertEquals(0.4, saving(row("25% korting", 1)))
        assertEquals(0.4, saving(row("25% korting", null)))
        assertEquals(0.0, saving(row("1+1 gratis", null)), "the packs are not known, and the price is the regular one")
        assertEquals(0.4, saving(row("2 voor 4,00", 1, price = null)), "no price to contradict")
    }
}
