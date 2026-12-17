package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.PackSize
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A label's values and a pack's content as AH and Open Food Facts write them (issue 354). */
class LabelTextTest {
    @Test
    fun aValueIsReadWithAPointOrACommaAndLessThanIsTheNumberItself() {
        assertEquals(12.0, labelGrams("12 g"))
        assertEquals(0.68, labelGrams("0.68 g"))
        assertEquals(0.5, labelGrams("<0,5 g"))
        assertEquals(0.5, labelGrams("< 0.5 g"))
        assertEquals(0.45, labelGrams("450 mg"))
        listOf("", "spoor", "0,5", "12 kcal", "1.5 µg", "-1 g").forEach { assertNull(labelGrams(it), it) }
    }

    @Test
    fun anEnergyIsReadInKcalAndKilojoulesAloneAreNotConverted() {
        assertEquals(388.0, labelKcal("1618.0 kJ (388.0 kcal)"))
        assertEquals(388.0, labelKcal("388 kcal"))
        assertEquals(31.0, labelKcal("130 kJ / 31 kcal"))
        assertNull(labelKcal("1618 kJ"))
    }

    @Test
    fun aTablesBasisIsReadOnlyWhenItIs100GramsOr100Millilitres() {
        assertEquals(FoodBasis.PER_100_G, basisOf("100.0 Gram"))
        assertEquals(FoodBasis.PER_100_ML, basisOf("100.0 Milliliter"))
        assertEquals(FoodBasis.PER_100_ML, basisOf("100 ml"))
        assertNull(basisOf("60.0 Gram"))
        assertNull(basisOf("200.0 Milliliter"))
    }

    @Test
    fun aPacksContentIsOfferedAndOfAMultiPackItsSingleItem() {
        assertEquals(PackSize(grams = 50.0), packOf(listOf("50.0 Gram", "50 g")))
        assertEquals(PackSize(ml = 1000.0), packOf(listOf("1.0 Liter")))
        assertEquals(PackSize(ml = 500.0), packOf(listOf("500ml")))
        assertEquals(PackSize(ml = 1500.0), packOf(listOf("1,5 l")))
        assertEquals(PackSize(ml = 250.0, single = true), packOf(listOf("1500.0 Milliliter", "6 x 250 ml")))
        assertEquals(PackSize(grams = 45.0), packOf(listOf("4 stuks", "45 g")))
        assertNull(packOf(listOf("4 stuks")))
        assertNull(packOf(emptyList()))
    }

    @Test
    fun theLimitHoldsBackWhatIsBeyondItsCountInItsTime() {
        var now = Instant.parse("2026-11-26T12:00:00Z")
        val limit = RequestLimit(2, Duration.ofMinutes(1)) { now }
        assertTrue(limit.take())
        assertTrue(limit.take())
        assertFalse(limit.take())
        now = now.plusSeconds(59)
        assertFalse(limit.take())
        now = now.plusSeconds(1)
        assertTrue(limit.take())
    }

    /**
     * Issue 678: the weight of one piece where the pack gives both its pieces and its weight. AH's recorded answers count
     * pieces only in a multi-pack (`6 x 250 ml`, or one sold as one: `4 stuks` of a 330 ml item); a weight counted in
     * pieces is written as `docs/data-sources.md` saw it at Jumbo (`Tortilla Naturel 12 Stuks`, `740 g`), and AH's own
     * texts for wraps were not recorded.
     */
    @Test
    fun aPieceIsThePacksWeightSharedByItsPiecesWhereItSaysBoth() {
        assertEquals(Pieces(PackSize(ml = 1500.0), 6, PackSize(ml = 250.0)), piecesOf(listOf("6 x 250 ml"), "Melk"))
        assertEquals(Pieces(PackSize(ml = 1320.0), 4, PackSize(ml = 330.0)), piecesOf(listOf("330.0 Milliliter", "330 ml"), "Proteine 4-pack", packOf = 4))
        assertEquals(Pieces(PackSize(grams = 320.0), 8, PackSize(grams = 40.0)), piecesOf(listOf("320.0 Gram", "8 stuks"), "Tortilla wraps"))
        val large = piecesOf(listOf("740 g"), "Jumbo Large Tortilla Naturel 12 Stuks")
        assertEquals(12, large.count)
        assertEquals(740.0 / 12, large.piece?.grams)
        assertEquals(PackSize(grams = 740.0), large.pack)
        assertEquals(Pieces(PackSize(grams = 50.0), 1, PackSize(grams = 50.0)), piecesOf(listOf("50 g"), "Proteïne reep 1 stuk"))
    }

    @Test
    fun aPackWithoutPiecesOrWithoutAWeightGivesNoPiece() {
        assertEquals(Pieces(PackSize(ml = 1000.0)), piecesOf(listOf("1000.0 Milliliter", "1 l"), "Optimel Drinkyoghurt framboos"))
        assertEquals(Pieces(pack = null), piecesOf(listOf("4 stuks"), "Optimel Proteine extra framboos aardbei 4-pack"))
        assertEquals(Pieces(pack = null), piecesOf(emptyList(), "Wraps 6 stuks"))
        assertEquals(Pieces(PackSize(grams = 500.0)), piecesOf(listOf("500 g"), "Kwark 0 stuks"), "no pieces is no count")
        assertEquals(Pieces(PackSize(grams = 400.0)), piecesOf(listOf("400 g"), "Stukjes ananas"), "a word with stuk in it is no count")
    }
}
