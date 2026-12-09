package dev.tobins.mealplanner.nutrition

import dev.tobins.mealplanner.nutrition.LabelNutrient.CARBS
import dev.tobins.mealplanner.nutrition.LabelNutrient.ENERGY
import dev.tobins.mealplanner.nutrition.LabelNutrient.FAT
import dev.tobins.mealplanner.nutrition.LabelNutrient.FIBRE
import dev.tobins.mealplanner.nutrition.LabelNutrient.PROTEIN
import dev.tobins.mealplanner.nutrition.LabelNutrient.SALT
import dev.tobins.mealplanner.nutrition.LabelNutrient.SATURATED_FAT
import dev.tobins.mealplanner.nutrition.LabelNutrient.SUGARS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LabelReaderTest {
    private fun amounts(text: String): Map<LabelNutrient, Double> = LabelReader.read(text).values.mapValues { it.value.amount }

    // --- Real tables

    @Test
    fun `the real tables are read, each value right or marked for doubt`() {
        val problems = mutableListOf<String>()
        var shown = 0
        var right = 0
        for (fixture in labelFixtures) {
            val reading = LabelReader.read(fixture.texts)
            shown += fixture.shows.size
            val readRight = fixture.shows.count { (n, v) -> reading.values[n]?.amount == v }
            right += readRight
            if (readRight < fixture.readRight) problems += "${fixture.barcode}: $readRight values right, were ${fixture.readRight}"
            for ((nutrient, read) in reading.values) {
                if (read.amount != fixture.shows[nutrient] && !read.doubt) {
                    problems += "${fixture.barcode}: $nutrient read as ${read.amount} without doubt, the table shows ${fixture.shows[nutrient]}"
                }
            }
            if (reading.perMl != null && reading.perMl != fixture.perMl) problems += "${fixture.barcode}: per 100 ml is ${reading.perMl}"
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
        // The recogniser reads about half the digits of a photo of a pack right: the rest is marked or left empty.
        assertTrue(right * 2 >= shown, "$right of $shown values right")
    }

    @Test
    fun `at least ten real tables, Dutch and English, with a portion column, a drink and a less-than`() {
        assertTrue(labelFixtures.size >= 10)
        assertTrue(labelFixtures.any { it.language == "Dutch" } && labelFixtures.any { it.language == "English" })
        assertTrue(labelFixtures.any { f -> f.texts.any { Regex("""(?i)portie|portion|serving|35 ?g|40 ?g|30 ?g""").containsMatchIn(it) } })
        assertTrue(labelFixtures.any { it.perMl })
        assertTrue(labelFixtures.any { f -> f.texts.any { "<" in it } })
    }

    @Test
    fun `the analysis of a mineral water is no table`() {
        val water = """
            ANALYSE (MG/L
            Calcium Ca 68) Bicarbonates ara
            Magnésium Mg’: 11 | Sulfates mt
            Sodium Na*: 21] Chlorures Chr: m
            Potassium = Kt *Nitrates mor: <1
            Silice S102: 12} Fluor Fs)
            extrait sec a 180°C*: 300 mg/l - pena | €
        """.trimIndent()
        assertEquals(LabelReading(), LabelReader.read(water))
    }

    // --- Nothing read stays empty

    @Test
    fun `text without a table leaves every value unread, none at zero`() {
        for (text in listOf(
            "",
            "   \n\n  ",
            "Lorem ipsum dolor sit amet, 12 oktober 2026 om 17:30 uur",
            "Bewaren op een koele, droge plaats. Minstens houdbaar tot einde: 06/2027 L4876 39",
            "Tel. 0800 123 456 - 100% recyclebaar - 3 046920 029780",
            "Vitamins: D2 0.75 µg*, E 1.8 mg*, B12 0.38 µg*, Calcium 120 mg*",
        )) {
            val reading = LabelReader.read(text)
            assertTrue(reading.values.isEmpty(), "read ${reading.values} from: $text")
            assertNull(reading.perMl)
        }
    }

    @Test
    fun `a nutrient the table does not list is not in the reading`() {
        val reading = LabelReader.read("Energie 1507 kJ / 360 kcal\nVetten 12 g\nEiwitten 36 g")
        assertEquals(setOf(ENERGY, FAT, PROTEIN), reading.values.keys)
    }

    @Test
    fun `a zero the table prints is read as zero`() {
        assertEquals(0.0, amounts("Energie 169 kJ / 40 kcal\nwaarvan suikers 0 g")[SUGARS])
    }

    // --- Names, units and numbers

    @Test
    fun `a Dutch table is read, kJ and kcal on one line, with a decimal comma`() {
        val table = """
            Voedingswaarde per 100 g
            Energie 1569 kJ / 375 kcal
            Vetten 12 g
            waarvan verzadigd 3,5 g
            Koolhydraten 31 g
            waarvan suikers 4,2 g
            Vezels 5,5 g
            Eiwitten 33 g
            Zout 0,75 g
        """.trimIndent()
        val reading = LabelReader.read(table)
        assertEquals(
            mapOf(ENERGY to 375.0, FAT to 12.0, SATURATED_FAT to 3.5, CARBS to 31.0, SUGARS to 4.2, FIBRE to 5.5, PROTEIN to 33.0, SALT to 0.75),
            reading.values.mapValues { it.value.amount },
        )
        assertTrue(reading.doubtful.isEmpty())
        assertEquals(false, reading.perMl)
        assertEquals(1569.0, reading.kilojoules)
    }

    @Test
    fun `an English table is read`() {
        val table = """
            Typical values per 100g
            Energy 1507kJ/360kcal
            Fat 12g
            of which saturates 3.5g
            Carbohydrate 31g
            of which sugars 4.2g
            Fibre 5.5g
            Protein 36g
            Salt 0.75g
        """.trimIndent()
        assertEquals(
            mapOf(ENERGY to 360.0, FAT to 12.0, SATURATED_FAT to 3.5, CARBS to 31.0, SUGARS to 4.2, FIBRE to 5.5, PROTEIN to 36.0, SALT to 0.75),
            amounts(table),
        )
    }

    @Test
    fun `less than is read as the amount with doubt`() {
        val reading = LabelReader.read("Energy 260kcal\nFat < 0,5 g\nof which saturates <0.1g")
        assertEquals(ReadAmount(0.5, doubt = true), reading.values[FAT])
        assertEquals(ReadAmount(0.1, doubt = true), reading.values[SATURATED_FAT])
        assertFalse(reading.values.getValue(ENERGY).doubt)
    }

    @Test
    fun `letters taken for digits are fixed and the value is marked`() {
        val reading = LabelReader.read("Energie 3O4 kJ / 72 kcal\nVetten Og\nEiwitten lO,5 g")
        assertEquals(ReadAmount(0.0, doubt = true), reading.values[FAT])
        assertEquals(ReadAmount(10.5, doubt = true), reading.values[PROTEIN])
    }

    @Test
    fun `a g taken for a 9 is dropped when the other amounts show their g, and the value is marked`() {
        val reading = LabelReader.read("Energie 251 kJ / 60 kcal\nVetten 1,5 g\nwaarvan verzadigdg 0,29\nKoolhydraten 9,89\nVezels 129\nEiwitten 0.29")
        assertEquals(0.2, reading.values.getValue(SATURATED_FAT).amount)
        assertEquals(9.8, reading.values.getValue(CARBS).amount)
        assertEquals(1.2, reading.values.getValue(FIBRE).amount)
        assertEquals(setOf(SATURATED_FAT, CARBS, FIBRE, PROTEIN), reading.doubtful)
    }

    @Test
    fun `a number ending in 9 is kept when no amount shows a g`() {
        assertEquals(29.0, amounts("Energie 610 kcal\nVetten g 29")[FAT])
    }

    @Test
    fun `a point lost after a leading zero is put back`() {
        val read = LabelReader.read("Energy 20 kcal\nFibre 01g").values.getValue(FIBRE)
        assertEquals(ReadAmount(0.1, doubt = true), read)
    }

    @Test
    fun `a unit before the number is read, as is one with a space`() {
        val table = "Energie - Energie - kJ 1360\nEnergi - Energie kcal 329\nMatières grasses - Fett - Vetten g 29\nKoolhydraten g 12,5"
        assertEquals(mapOf(ENERGY to 329.0, FAT to 29.0, CARBS to 12.5), amounts(table))
    }

    @Test
    fun `energy from the kilojoules alone is worked out and marked`() {
        val reading = LabelReader.read("Energy 2420kJ\nFat 46.0g")
        assertEquals(ReadAmount(578.0, doubt = true), reading.values[ENERGY])
    }

    @Test
    fun `kcal that is far from the kilojoules is marked`() {
        assertTrue(LabelReader.read("Energie 1507 kJ / 160 kcal").values.getValue(ENERGY).doubt)
    }

    @Test
    fun `salt is worked out from sodium when the table gives only sodium`() {
        val salt = LabelReader.read("Energy 100 kcal\nSodium 400mg").values.getValue(SALT)
        assertEquals(ReadAmount(1.0, doubt = true), salt)
    }

    @Test
    fun `an amount no nutrient can be is not read`() {
        assertEquals(mapOf(ENERGY to 40.0), amounts("Energie 169 kJ / 40 kcal\nVetten 150 g\nEiwitten 230"))
    }

    @Test
    fun `fats that are no row of the form are not taken for fat`() {
        val table = "Vetten 71,4 g\nwaarvan enkelvoudig onverzadigd 39,0 g\nwaarvan meervoudig onverzadigd 25,4 g\nwaarvan verzadigd 6,8 g"
        assertEquals(mapOf(FAT to 71.4, SATURATED_FAT to 6.8), amounts(table))
    }

    @Test
    fun `the recommended intake in a footnote is no energy`() {
        assertEquals(mapOf(ENERGY to 60.0), amounts("Energie 252 kJ / 60 kcal\nReferentie-inname van een gemiddelde volwassene (8400 kJ / 2000 kcal)"))
        assertTrue(amounts("Referentie-inname van een gemiddelde volwassene (8400 kJ / 2000 kcal)").isEmpty())
    }

    // --- Columns

    @Test
    fun `of a column per 100 g and one per portion the one per 100 g is read`() {
        val table = """
            Voedingswaarde Per 100 g Per portie (35 g)
            Energie 1547 kJ 550 kJ
            Energie 368 kcal 131 kcal
            Vetten 11 g 3,9 g
            Koolhydraten 56 g 20 g
            Eiwitten 6,6 g 2,3 g
        """.trimIndent()
        assertEquals(mapOf(ENERGY to 368.0, FAT to 11.0, CARBS to 56.0, PROTEIN to 6.6), amounts(table))
    }

    @Test
    fun `the column per 100 g is read when it is the second`() {
        val table = "Average quantity: per serving per 100g\nEnergy 484kJ 2420kJ\nProtein 2.5g 12.5g\nFat 9.2g 46.0g"
        assertEquals(mapOf(ENERGY to 578.0, PROTEIN to 12.5, FAT to 46.0), amounts(table))
        assertFalse(LabelReader.read(table).values.getValue(PROTEIN).doubt)
    }

    @Test
    fun `percentages of the recommended intake are no column`() {
        assertEquals(mapOf(FAT to 3.5), amounts("per 100 g per 40 g\nFat 3.5g 1.4g 2%"))
    }

    @Test
    fun `a row that lost its column per 100 g is not read as the other column`() {
        assertEquals(mapOf(CARBS to 56.0), amounts("per 100 g per 35 g\nwaarvan verzadigd 0,6 g\nKoolhydraten 56 g 20 g"))
    }

    @Test
    fun `without a header the larger of two columns is read, with doubt`() {
        val read = LabelReader.read("Protein 2.5g 12.5g").values.getValue(PROTEIN)
        assertEquals(ReadAmount(12.5, doubt = true), read)
    }

    @Test
    fun `per 100 ml is told from per 100 g`() {
        assertEquals(true, LabelReader.read("Typical values per 100 ml\nEnergy 58 kJ / 14 kcal").perMl)
        assertEquals(false, LabelReader.read("Typical values per 100 g\nEnergy 58 kJ / 14 kcal").perMl)
        assertNull(LabelReader.read("Energy 58 kJ / 14 kcal").perMl)
    }

    // --- Text out of order

    @Test
    fun `a line per cell is read`() {
        val table = "Energie\n2528 kJ / 610 kcal\nFett / fat / vetten\n48 g\n- davon gesättigte Fettsäuren / waarvan verzadigde vetzuren\n29 g\nEiweiß / eiwitten\n6,9 g"
        assertEquals(mapOf(ENERGY to 610.0, FAT to 48.0, SATURATED_FAT to 29.0, PROTEIN to 6.9), amounts(table))
    }

    @Test
    fun `the names first and the amounts after them in the same order are paired`() {
        val table = "Energie\nVetten\nKoolhydraten\nEiwitten\n1507 kJ / 360 kcal\n12 g\n31 g\n36 g"
        assertEquals(mapOf(ENERGY to 360.0, FAT to 12.0, CARBS to 31.0, PROTEIN to 36.0), amounts(table))
    }

    @Test
    fun `names without as many amounts after them are left unread`() {
        assertEquals(emptyMap(), amounts("Vetten\nKoolhydraten\nEiwitten\n12 g\n31 g"))
    }

    @Test
    fun `a name over several languages is one row`() {
        val table = "Koolhydraten/Glucides/Kohlenhydrate/\nSacharidy 56g\nwaarvan suikers*/dont sucres*/\ndavon Zucker*/z toho cukry* 49g"
        assertEquals(mapOf(CARBS to 56.0, SUGARS to 49.0), amounts(table))
    }

    @Test
    fun `a table in a sentence is read`() {
        val table = "Voedingswaarde per 100 g: energie 1395 kJ / 333 kcal, vetten 0,9 g, waarvan verzadigd 0,2 g, koolhydraten 44,9 g, waarvan suikers 2,1 g, voedingsvezels 15,2 g, eiwitten 23,4 g, zout 0,04 g."
        assertEquals(
            mapOf(ENERGY to 333.0, FAT to 0.9, SATURATED_FAT to 0.2, CARBS to 44.9, SUGARS to 2.1, FIBRE to 15.2, PROTEIN to 23.4, SALT to 0.04),
            amounts(table),
        )
    }

    // --- What does not fit

    @Test
    fun `a sugar above its carbohydrates is marked in both`() {
        val reading = LabelReader.read("Energie 160 kcal\nKoolhydraten 5 g\nwaarvan suikers 29 g")
        assertEquals(setOf(CARBS, SUGARS), reading.doubtful)
    }

    @Test
    fun `values that give more energy than the energy are marked, and the likelier reading is taken`() {
        // "279" is 2,7 g with its g read as a 9, and 27 g would give far more than 20 kcal
        val reading = LabelReader.read("Energy 20 kcal\nFat 0.9g\nCarbohydrate 279\nProtein 0.1g")
        assertEquals(2.7, reading.values.getValue(CARBS).amount)
        assertTrue(reading.values.getValue(CARBS).doubt)
        val unfit = LabelReader.read("Energy 20 kcal\nFat 30g\nCarbohydrate 50g").values
        assertTrue(unfit.getValue(ENERGY).doubt && unfit.getValue(FAT).doubt && unfit.getValue(CARBS).doubt)
    }

    // --- What the table's own sums say

    @Test
    fun `kilojoules and kilocalories that disagree give the one the macros fit, marked`() {
        // 2135 kJ is 510 kcal and the 544 is misread: fat, carbohydrates and protein give 502
        val reading = LabelReader.read("Energie 2135 kJ / 544 kcal\nVetten 26 g\nKoolhydraten 56 g\nEiwitten 11 g")
        assertEquals(ReadAmount(510.0, doubt = true), reading.values[ENERGY])
        // here the kilocalories fit and the kilojoules are misread: the kilocalories stay, marked
        val other = LabelReader.read("Energie 2900 kJ / 510 kcal\nVetten 26 g\nKoolhydraten 56 g\nEiwitten 11 g")
        assertEquals(ReadAmount(510.0, doubt = true), other.values[ENERGY])
    }

    @Test
    fun `kilojoules and kilocalories that agree to the rounding are not in doubt`() {
        val reading = LabelReader.read("Energie 59 kJ / 14 kcal\nVetten 1,1 g\nKoolhydraten 0,5 g\nEiwitten 0,5 g")
        assertEquals(ReadAmount(14.0), reading.values[ENERGY])
    }

    @Test
    fun `energy that the macros do not give marks every value in the sum`() {
        val tooLittle = LabelReader.read("Energie 260 kcal\nVetten 0,5 g\nKoolhydraten 30 g\nEiwitten 3 g").values
        assertTrue(listOf(ENERGY, FAT, CARBS, PROTEIN).all { tooLittle.getValue(it).doubt })
        val tooMuch = LabelReader.read("Energie 100 kcal\nVetten 12 g\nKoolhydraten 30 g\nEiwitten 3 g").values
        assertTrue(listOf(ENERGY, FAT, CARBS, PROTEIN).all { tooMuch.getValue(it).doubt })
    }

    @Test
    fun `energy within the margin of the macros is not in doubt`() {
        // polyols give less than the 4 kcal a gram: 0,88 of the energy is what a real table was seen to give
        val reading = LabelReader.read("Energie 352 kcal\nVetten 1,2 g\nKoolhydraten 38,2 g\nEiwitten 30 g\nVezels 12 g")
        assertTrue(reading.doubtful.isEmpty(), "${reading.doubtful}")
    }

    @Test
    fun `a sum of more than 100 g in 100 g marks the values in it`() {
        val reading = LabelReader.read("Vetten 60 g\nKoolhydraten 30 g\nEiwitten 20 g")
        assertEquals(setOf(FAT, CARBS, PROTEIN), reading.doubtful)
    }

    @Test
    fun `a value no table can have is not read, not even as zero`() {
        val reading = LabelReader.read("Energie 1200 kcal\nVetten 140 g\nKoolhydraten 30 g")
        assertNull(reading.values[ENERGY])
        assertNull(reading.values[FAT])
        assertEquals(30.0, reading.values.getValue(CARBS).amount)
    }

    @Test
    fun `a number without its g is marked, since the line was misread`() {
        val reading = LabelReader.read("Vetten 12\nKoolhydraten 31 g")
        assertTrue(reading.values.getValue(FAT).doubt)
        assertFalse(reading.values.getValue(CARBS).doubt)
    }

    // --- Several recognitions

    @Test
    fun `a value two recognitions agree on is not in doubt, one they differ on is`() {
        val a = "Energie 251 kJ / 60 kcal\nVetten 1,5 g\nEiwitten 0,2 g"
        val b = "Energie 251 kJ / 60 kcal\nVetten 1,5 g\nEiwitten 0,3 g"
        val reading = LabelReader.read(listOf(a, b))
        assertEquals(ReadAmount(60.0), reading.values[ENERGY])
        assertEquals(ReadAmount(1.5), reading.values[FAT])
        assertTrue(reading.values.getValue(PROTEIN).doubt)
    }

    @Test
    fun `a value only one recognition read stays as it was read`() {
        val reading = LabelReader.read(listOf("Energie 169 kJ / 40 kcal", "Energie 251 kJ / 60 kcal\nVetten 1,5 g"))
        assertEquals(ReadAmount(1.5), reading.values[FAT])
    }

    @Test
    fun `an empty reading comes of recognitions that read nothing`() {
        assertTrue(LabelReader.read(listOf("", "ABC")).values.isEmpty())
    }
}
