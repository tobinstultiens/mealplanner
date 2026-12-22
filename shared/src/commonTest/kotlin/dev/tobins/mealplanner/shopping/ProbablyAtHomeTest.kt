package dev.tobins.mealplanner.shopping

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProbablyAtHomeTest {
    private fun baking(grams: Double, packGrams: Double?) = ProbablyAtHome.isLittle(ShopSection.BAKING, grams, packGrams)

    @Test
    fun aLittleIsAtMostAQuarterOfThePackAndUnder100Grams() {
        assertTrue(baking(50.0, 200.0), "a quarter")
        assertFalse(baking(50.1, 200.0), "over a quarter")
        assertTrue(baking(99.9, 5000.0), "just under 100 g of a large pack")
        assertFalse(baking(100.0, 5000.0), "100 g of a large pack")
    }

    @Test
    fun withoutAKnownPackALittleIsAtMost50Grams() {
        assertTrue(baking(50.0, null))
        assertFalse(baking(50.1, null))
    }

    @Test
    fun tenGramsAreALittleOfAnyPack() {
        assertTrue(baking(10.0, 15.0))
        assertFalse(baking(10.1, 15.0))
    }

    @Test
    fun onlyTheSectionsWhoseFoodsKeepCount() {
        val keeping = ShopSection.entries.filter { ProbablyAtHome.isLittle(it, 5.0, 1000.0) }
        assertEquals(listOf(ShopSection.SAUCES, ShopSection.WORLD, ShopSection.BREAKFAST, ShopSection.BAKING, ShopSection.SNACKS), keeping)
        assertEquals(keeping, ShopSection.entries.filter(ProbablyAtHome::keeps))
    }

    @Test
    fun saltAndWaterAreKnownByTheirNameInAnyCase() {
        assertTrue(ProbablyAtHome.isSalt("Salt") && ProbablyAtHome.isSalt(" salt"))
        assertTrue(ProbablyAtHome.isWater("Water") && ProbablyAtHome.isWater("water "))
        assertFalse(ProbablyAtHome.isSalt("Salted butter") || ProbablyAtHome.isWater("Coconut water"))
    }
}
