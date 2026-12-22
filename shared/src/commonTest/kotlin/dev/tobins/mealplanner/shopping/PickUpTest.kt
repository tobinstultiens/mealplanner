package dev.tobins.mealplanner.shopping

import dev.tobins.mealplanner.api.ShoppingRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PickUpTest {
    @Test
    fun aWeightIsRoundedUpToAStepThatGrowsWithIt() {
        val rounded = mapOf(
            2.0 to 10.0, 15.0 to 20.0, 99.0 to 100.0, 100.0 to 100.0, 101.0 to 150.0, 124.0 to 150.0,
            999.0 to 1000.0, 1000.0 to 1000.0, 1001.0 to 1100.0,
        )
        assertEquals(rounded, rounded.mapValues { roundedUpGrams(it.key) })
    }

    @Test
    fun aHairOverAStepFromTheSumsStaysOnIt() {
        assertEquals(30.0, roundedUpGrams(0.1 * 3 * 100))
        assertEquals(150.0, roundedUpGrams(150.00000000001))
        assertEquals(3, wholePieces(3.0000000000001))
    }

    @Test
    fun partOfAPieceIsAWholeOne() {
        assertEquals(listOf(1, 1, 2, 3), listOf(0.25, 1.0, 1.5, 2.01).map(::wholePieces))
    }

    @Test
    fun onlyFruitAndVegetablesCountedWholeSayTheirPiecesAlone() {
        val onion = ShoppingRow("i1", "Onion", ShopSection.FRUIT_VEG.title, grams = 124.0, pieces = 2.0, allPieces = true)
        assertTrue(onion.saysPiecesAlone())
        assertTrue(onion.copy(grams = null).saysPiecesAlone(), "without a weight per piece")
        assertFalse(onion.copy(category = ShopSection.DAIRY.title).saysPiecesAlone(), "eggs come in boxes")
        assertFalse(onion.copy(allPieces = false).saysPiecesAlone(), "partly by weight, or in cloves")
        assertFalse(onion.copy(pieces = null).saysPiecesAlone())
        assertTrue(onion.copy(grams = null, otherAmounts = listOf("2 piece")).saysPiecesAlone(), "counted in stuks")
    }
}
