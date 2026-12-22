package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the short list says of its rows: the counts of the header, the amounts, and what a tick shows. */
class WeekShoppingRowsTest {
    private val en = FormatLocale.English
    private val nl = FormatLocale.Dutch

    private fun amount(grams: Double? = null, pieces: Double? = null, known: Double? = null, own: Double? = null, vararg other: String) =
        ShoppingRow("k", "x", "c", grams = grams, knownGrams = known, pieces = pieces, ownPieces = own, otherAmounts = other.toList())

    @Test
    fun theHeaderCountsTickedRowsAndPicksOverAllGroups() {
        val list = WeekShopping(
            "2026-11-16",
            listOf(
                ShoppingGroup(Store.AH, listOf(row("a", checked = true), row("b"))),
                ShoppingGroup(null, listOf(row("c", checked = true), ShoppingRow("x:1", "Coffee", "Other"))),
            ),
        )
        assertEquals(4, list.rows.size)
        assertEquals(2, list.tickedCount)
        assertEquals(1, list.pickCount, "the Soup, once")
        assertEquals(1, list.groups[0].toGet)
        assertEquals(1L, list.rows.last().extraId)
        assertNull(list.rows.first().extraId)
    }

    private val pinch = row("i12").copy(name = "Sugar", category = "Baking", grams = 2.0, atHome = true, saving = 0.4, recipes = listOf("Cake"))
    private val masala = ShoppingSeasoning(44, "Garam masala", listOf("Curry"))

    /** Issue 782: the counts and the saving are of the rows shown to buy; the picks are all of them. */
    @Test
    fun whatIsProbablyAtHomeIsNotCountedSavedOrShownUnderAStore() {
        val list = WeekShopping(
            "2026-11-16",
            listOf(
                ShoppingGroup(Store.AH, listOf(pinch), saving = 0.4),
                ShoppingGroup(null, listOf(row("i1").copy(saving = 1.5), row("i2", checked = true), pinch.copy(key = "i13")), saving = 1.9),
            ),
            saving = 2.3,
            seasonings = listOf(masala),
        )
        assertEquals(listOf("i1", "i2"), list.rowsToBuy.map { it.key })
        assertEquals(1, list.tickedCount)
        assertEquals(1.5, list.savingToBuy)
        assertEquals(listOf(null), list.groupsToBuy.map { it.store }, "AH's card has only what is at home")
        assertEquals(1, list.groupsToBuy.single().toGet)
        assertEquals(3, list.pickCount, "the Soup, and the Cake and the Curry of which everything is at home")
        // A tick that waits on the phone, made by an app from before this: bought, so a row.
        assertEquals(listOf("i12", "i1", "i2"), list.withTicks(mapOf("i12" to true)).rowsToBuy.map { it.key })
    }

    @Test
    fun whatIsProbablyAtHomeIsInWalkingOrderWithTheSeasoningsAmongTheSpices() {
        val pepper = pinch.copy(key = "i14", name = "Black pepper", category = "Sauces, spices and oil")
        val oil = pepper.copy(key = "i15", name = "olive oil")
        val list = WeekShopping("2026-11-16", listOf(ShoppingGroup(Store.JUMBO, listOf(oil, pinch)), ShoppingGroup(null, listOf(pepper, row("i1")))), seasonings = listOf(masala))
        assertEquals(listOf("Black pepper, 2\u00A0g", "olive oil, 2\u00A0g", "Garam masala", "Sugar, 2\u00A0g"), list.probablyAtHome.map { it.nameWithLittle(en) })
        assertEquals(emptyList(), WeekShopping("2026-11-16", listOf(ShoppingGroup(null, listOf(row("i1"))))).probablyAtHome, "an older server says nothing of it")
    }

    @Test
    fun aFoodOnItsWayToTheListOrBackIsShownWhereItGoes() {
        val list = WeekShopping("2026-11-16", listOf(ShoppingGroup(Store.AH, listOf(pinch))), seasonings = listOf(masala))
        val added = list.withMoves(mapOf(12L to true, 44L to true))
        assertEquals(listOf(Store.AH, null), added.groupsToBuy.map { it.store })
        assertEquals(listOf("Sugar", "Garam masala"), added.rowsToBuy.map { it.name })
        assertTrue(added.rowsToBuy.all { it.addedToBuy })
        assertEquals(emptyList(), added.probablyAtHome)
        assertEquals(listOf("Sugar", "Garam masala").toSet(), added.withMoves(mapOf(12L to false, 44L to false)).probablyAtHome.map { it.name }.toSet())
        assertEquals(list, list.withMoves(emptyMap()))
    }

    @Test
    fun aTickIsLaidOverTheRowAndAnUntickedRowNoPickNeedsGoesWithItsEmptyGroup() {
        val gone = row("a").copy(noLongerNeeded = true, checked = true)
        val list = WeekShopping("2026-11-16", listOf(ShoppingGroup(Store.AH, listOf(gone)), ShoppingGroup(null, listOf(row("b")))))

        assertEquals(listOf(true), list.withTicks(mapOf("b" to true)).groups.last().rows.map { it.checked })
        val after = list.withTicks(mapOf("a" to false))
        assertEquals(listOf(null), after.groups.map { it.store }, "the group left without rows goes")
        assertEquals(list, list.withTicks(emptyMap()))
    }

    @Test
    fun amountsRoundPiecesUpAndSwitchToKilograms() {
        assertEquals("450 g", amount(grams = 450.2).amountText(en))
        assertEquals("1.25 kg", amount(grams = 1250.0).amountText(en))
        assertEquals("2 · 165 g", amount(grams = 165.0, pieces = 1.5).amountText(en))
        assertEquals("3", amount(pieces = 3.0).amountText(en))
        assertEquals("", amount().amountText(en))
        assertEquals("1,25 kg", amount(grams = 1250.0).amountText(nl))
    }

    @Test
    fun amountsKeepWhatCannotBeWeighed() {
        assertEquals("200 g + 1 bag", amount(known = 200.0, pieces = 1.0, other = arrayOf("1 bag")).amountText(en))
        assertEquals("250 ml", amount(other = arrayOf("250 ml")).amountText(en))
        assertEquals("2 + 1 bag", amount(pieces = 3.0, own = 2.0, other = arrayOf("1 bag")).amountText(en))
        assertEquals("200 g + 2 + 1 bag", amount(known = 200.0, pieces = 2.5, own = 1.5, other = arrayOf("1 bag")).amountText(en), "rounded up")
    }

    @Test
    fun aBoughtRowNoPickNeedsSaysWhatWasBoughtAndWhy() {
        val bought = ShoppingRow("k", "Onion", "c", checked = true, noLongerNeeded = true, boughtGrams = 500.0, boughtPieces = 2.0)
        assertEquals("2 · 500 g", bought.amountText(en))
        assertEquals("Onion, 2 · 500 g", bought.nameWithAmount(en))
        assertEquals(Strings.English(ShoppingMsg.NO_LONGER_NEEDED), bought.forWhat(Strings.English))
        assertEquals("Soup", row("a").forWhat(Strings.English))
        assertEquals("a, 100 g", row("a").nameWithAmount(en))
    }

    @Test
    fun aTickRemembersWhatTheRowShowedAndTheStoreOfItsSaving() {
        val offer = Offer(Store.JUMBO, "Kipdijfilet", "2 voor 9,00", 4.5, validFrom = "2026-11-16", validUntil = "2026-11-22")
        val saving = row("a").copy(grams = 1000.0, saving = 2.5, offer = offer).shownAtTick("2026-11-17")
        assertEquals(1000.0, saving.grams)
        assertEquals(2.5, saving.saving)
        assertEquals(Store.JUMBO, saving.savingStore)
        assertEquals("2026-11-17", saving.tickedOn)

        val plain = row("b").shownAtTick("2026-11-17")
        assertEquals(0.0, plain.saving)
        assertNull(plain.savingStore)
    }

    /** Issue 683: what a row with a product says of it: the store, the packs it takes, its price; and when it is no longer sold. */
    @Test
    fun aProductsLineNamesItsStorePacksAndPriceAndOneNoLongerSoldTheDayOfItsLastPrice() {
        fun line(product: ShoppingProduct, locale: FormatLocale = en) = product.line(locale).replace('\u00A0', ' ')
        val wraps = ShoppingProduct(Store.AH, "441215", "AH Protein wraps", "6 stuks", 2.49, "2026-11-18T09:00:00Z", packs = 2, price = 4.98)
        assertEquals("AH · 2 × 6 stuks · €4.98", line(wraps))
        assertEquals("AH · 2 × 6 stuks · €4,98", line(wraps, nl))
        assertEquals("AH · 6 stuks · €2.49", line(wraps.copy(packs = 1, price = 2.49)))
        assertEquals("AH · 6 stuks · €2.49", line(wraps.copy(packs = null, price = 2.49)), "one pack when the two do not compare")
        assertEquals("Jumbo", line(wraps.copy(store = Store.JUMBO, packSize = null, packs = null, price = null)))
        assertEquals(listOf("AH\u00A0·", "2\u00A0×\u00A06\u00A0stuks\u00A0·", "€4.98"), wraps.line(en).split(' '), "a line breaks only after a dot")

        assertNull(wraps.lastPriceDay(en), "still sold")
        assertEquals("4 Nov", wraps.copy(stored = false, priceKnownAt = "2026-11-04T09:00:00Z").lastPriceDay(en))
        assertNull(wraps.copy(stored = false, priceKnownAt = null).lastPriceDay(en))
    }
}
