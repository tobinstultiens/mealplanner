package dev.tobins.mealplanner.shopping

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BuyingUnitTest {
    @Test
    fun englishAndDutchWordsOfOneContainerOrPartAreOneUnit() {
        fun units(vararg words: String) = words.map { BuyingUnit.of(it) }.toSet()

        assertEquals(setOf<BuyingUnit?>(BuyingUnit.CAN), units("can", "Cans", "tin", "blik", "blikje"))
        assertEquals(setOf<BuyingUnit?>(BuyingUnit.JAR), units("jar", "pot", "potje"))
        assertEquals(setOf<BuyingUnit?>(BuyingUnit.BOTTLE), units("bottle", "fles"))
        assertEquals(setOf<BuyingUnit?>(BuyingUnit.CLOVE), units("clove", "teen", "teentje", "teentjes"))
        assertEquals(setOf<BuyingUnit?>(BuyingUnit.SLICE), units("slice", "plak", "sneetje"))
    }

    @Test
    fun aWeightAWholeOneAndAFoodAreNoBuyingUnit() {
        listOf("g", "ml", "piece", "stuks", "onion", "").forEach { assertNull(BuyingUnit.of(it), it) }
    }

    @Test
    fun aUnitIsFoundByItsKey() {
        BuyingUnit.entries.forEach { assertEquals(it, BuyingUnit.fromKey(it.key)) }
        assertNull(BuyingUnit.fromKey("crate"))
    }
}
