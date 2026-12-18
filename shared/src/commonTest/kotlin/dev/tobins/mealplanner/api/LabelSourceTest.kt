package dev.tobins.mealplanner.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LabelSourceTest {
    @Test
    fun aSourceIsWrittenAndReadBackWithItsMarkForAChangeByHand() {
        val ah = LabelSource(LabelSource.Origin.AH, "61758")
        assertEquals("ah:61758", ah.toString())
        assertEquals("ah:61758;changed", ah.changed().toString())
        assertEquals(ah, LabelSource.parse("ah:61758"))
        assertEquals(LabelSource(LabelSource.Origin.OPEN_FOOD_FACTS, "8712800035626", changedByHand = true), LabelSource.parse("off:8712800035626;changed"))
    }

    /** Issue 715: each of the three origins, as it is written and with its mark for a change by hand, reads back as itself. */
    @Test
    fun everyOriginReadsBackAsWrittenWithAndWithoutItsChangeByHand() {
        val sources = listOf(
            LabelSource(LabelSource.Origin.AH, "441215"),
            LabelSource(LabelSource.Origin.OPEN_FOOD_FACTS, "8712800035626"),
            LabelSource(LabelSource.Origin.JUMBO, "778049ZK"),
        )
        assertEquals(listOf("ah:441215", "off:8712800035626", "jumbo:778049ZK"), sources.map { it.toString() })
        assertEquals(listOf("ah:441215;changed", "off:8712800035626;changed", "jumbo:778049ZK;changed"), sources.map { it.changed().toString() })
        for (source in sources) {
            assertEquals(source, LabelSource.parse(source.toString()))
            assertEquals(source.changed(), LabelSource.parse(source.changed().toString()))
        }
    }

    @Test
    fun textOfAnotherFormIsNoSource() {
        listOf(null, "", "AH", "ah:", "nevo:12", "ah:12x", "ah:12;other", "off:12ZK", "jumbo:", "jumbo:12-ZK", "jumbo:12 ZK", "JUMBO:12ZK")
            .forEach { assertNull(LabelSource.parse(it), "$it") }
    }

    /** What the app writes for a store's product, and the server finds the food by: AH's id and Jumbo's sku, no other store's. */
    @Test
    fun aProductOfAhOrJumboNamesItsSourceAndAnotherStoresNone() {
        assertEquals("ah:441215", LabelSource.ofProduct(Store.AH, "441215").toString())
        assertEquals("jumbo:778049ZK", LabelSource.ofProduct(Store.JUMBO, "778049ZK").toString())
        assertNull(LabelSource.ofProduct(Store.AH, "778049ZK"), "AH's ids are digits")
        assertNull(LabelSource.ofProduct(Store.JUMBO, "778-049"), "a sku is letters and digits")
        assertNull(LabelSource.ofProduct(Store.LIDL, "123"))
        assertNull(LabelSource.ofProduct(null, "123"), "Open Food Facts' product of a scan has no store")
    }
}
