package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.shopping.MILLILITRES
import dev.tobins.mealplanner.shopping.ShopSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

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

    private val melk = Offer(Store.JUMBO, "Halfvolle melk 1 l", "25% KORTING", 2.24, null, null, null, "2026-11-16", "2026-11-22", paidShare = 0.75)

    /** Issue 786: a card says what its store saves on the rows to buy, ticked or not, and the header the sum of the cards to the cent. */
    @Test
    fun aStopSavesWhatItsRowsToBuySaveAndTheListTheSumOfItsStops() {
        val list = WeekShopping(
            "2026-11-16",
            listOf(
                ShoppingGroup(Store.AH, listOf(row("i1", checked = true).copy(saving = 1.004), row("i2").copy(saving = 1.0), pinch), saving = 2.404),
                ShoppingGroup(Store.JUMBO, listOf(row("i3").copy(saving = 0.504), row("i4")), saving = 0.504),
                ShoppingGroup(Store.LIDL, listOf(row("i5", checked = true).copy(noLongerNeeded = true, boughtSaving = 3.0))),
                ShoppingGroup(null, listOf(row("i6", checked = true).copy(offerElsewhere = melk, boughtSaving = 0.0))),
            ),
            saving = 2.908,
        )
        assertEquals(listOf(2.0, 0.5, 0.0, 0.0), list.groupsToBuy.map { it.savingToBuy })
        assertEquals(2.5, list.savingToBuy)
        assertEquals(2.5, list.withTicks(mapOf("i1" to false, "i2" to true, "i6" to false)).savingToBuy, "ticking changes nothing")
    }

    @Test
    fun anOfferAtAStoreThatIsNoStopIsNamedWithItsStoreAndSavesNothingWhenTicked() {
        val milk = row("i1").copy(offerElsewhere = melk)
        assertEquals("At Jumbo: 25% korting, €2.24", milk.elsewhereText(Strings.English))
        assertEquals("Bij Jumbo: 25% korting, €2,24", milk.elsewhereText(Strings.Dutch))
        assertNull(row("i1").copy(offer = melk).elsewhereText(Strings.English), "at a stop, whose card names the store")
        assertEquals(0.0 to null, milk.shownAtTick("2026-11-18").let { it.saving to it.savingStore })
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
        assertEquals(listOf("Black pepper, 2\u00A0g", "olive oil, 2\u00A0g", "Garam masala", "Sugar, 2\u00A0g"), list.probablyAtHome.map { it.nameWithLittle(Strings.English) })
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

    /** Issue 784: a seasoning set to always buy is a row, a ticked row stays one, and what is set is said on the row. */
    @Test
    fun whatIsBeingSetForEveryWeekIsLaidOverTheListAndSaidOnTheRow() {
        val list = WeekShopping("2026-11-16", listOf(ShoppingGroup(Store.AH, listOf(pinch, row("i2", checked = true)))), seasonings = listOf(masala))
        val bought = list.withAlways(mapOf(12L to ShoppingAlways.BUY, 44L to ShoppingAlways.BUY, 2L to ShoppingAlways.AT_HOME))
        assertEquals(listOf("Sugar", "i2", "Garam masala"), bought.rowsToBuy.map { it.name })
        assertEquals(listOf(Store.AH, null), bought.groups.map { it.store })
        assertEquals(listOf("Always buy", "Always at home", "Always buy"), bought.rowsToBuy.map { it.alwaysText(Strings.English) })

        val home = list.withAlways(mapOf(44L to ShoppingAlways.AT_HOME))
        assertEquals("Altijd in huis", home.probablyAtHome.single { it.foodId == 44L }.alwaysText(Strings.Dutch))
        assertEquals("Always at home, to buy this week", pinch.copy(atHome = false, addedToBuy = true, always = ShoppingAlways.AT_HOME).alwaysText(Strings.English))
        assertNull(home.withAlways(mapOf(44L to null)).probablyAtHome.single { it.foodId == 44L }.alwaysText(Strings.English))
    }

    @Test
    fun onlyAFoodThePicksNeedCanBeSetForEveryWeek() {
        val gone = row("i5", checked = true).copy(noLongerNeeded = true, always = ShoppingAlways.BUY)
        val list = WeekShopping("2026-11-16", listOf(ShoppingGroup(null, listOf(row("i1"), pinch, gone, row("t:a leaf"), row("x:3")))), seasonings = listOf(masala))
        assertEquals(listOf(1L, 12L, 44L), listOf(1L, 12L, 44L, 5L, 3L).filter { list.settable(it) != null })
        assertEquals(listOf("i1", "i12"), list.rows.filter { it.canSetAlways }.map { it.key })
        assertNull(gone.alwaysText(Strings.English))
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

    /** The words with plain spaces, to read the expectations; that they do not break is a test of its own. */
    private fun String.plain() = replace('\u00A0', ' ')

    private fun ShoppingRow.says(strings: Strings = Strings.English) = amountText(strings).plain()

    private fun ShoppingRow.under(strings: Strings = Strings.English) = forWhat(strings).plain()

    private fun packed(count: Int, size: String, grams: Double? = null, pieces: Double? = null, allPieces: Boolean = false) =
        ShoppingRow("i1", "Butter", "Dairy and eggs", grams = grams, pieces = pieces, recipes = listOf("Soup"), pickUp = ShoppingPacks(count, size), allPieces = allPieces)

    @Test
    fun aRowWithoutPacksSaysItsWeightRoundedUp() {
        assertEquals("500 g", amount(grams = 450.2).says())
        assertEquals("40 g", amount(grams = 31.0).says())
        assertEquals("1.3 kg", amount(grams = 1250.0).says())
        assertEquals("1,3 kg", amount(grams = 1250.0).says(Strings.Dutch))
        assertEquals("", amount().says())
        assertEquals("3", amount(pieces = 3.0).says(), "an older server: no weight to say")
        assertEquals("150 g", amount(grams = 120.0, pieces = 1.0).says(), "a count of part of the row says nothing beside the weight")
    }

    @Test
    fun aRowCountedInWholeOnesSaysItsCountAloneButForMeatAndFish() {
        val beans = amount(grams = 120.0, pieces = 1.0).copy(allPieces = true)
        assertEquals("1", beans.says())
        assertEquals("2 · 350 g", beans.copy(category = "Meat", grams = 330.0, pieces = 1.5).says())
        assertEquals("2 · 350 g", beans.copy(category = "Fish", grams = 330.0, pieces = 2.0).says())
        assertEquals("8", amount(pieces = 8.0, other = arrayOf("8 piece")).copy(allPieces = true).says(), "counted in stuks")
        assertEquals("Sweetcorn (canned), 1", beans.copy(name = "Sweetcorn (canned)").nameWithAmount(Strings.Dutch))
    }

    @Test
    fun looseFruitAndVegetablesCountedInPiecesSayThemAlone() {
        val onion = packed(1, "1 kg", grams = 124.0, pieces = 1.5, allPieces = true).copy(name = "Onion", category = "Fruit and vegetables")
        assertEquals("Onion, 2", onion.nameWithAmount(Strings.English))
        assertEquals("Soup", onion.under(), "no need under it")
    }

    @Test
    fun amountsKeepWhatCannotBeWeighed() {
        assertEquals("200 g + 1 bag", amount(known = 200.0, pieces = 1.0, other = arrayOf("1 bag")).says())
        assertEquals("250 ml", amount(other = arrayOf("250 ml")).says())
        assertEquals("2 + 1 bag", amount(pieces = 3.0, own = 2.0, other = arrayOf("1 bag")).says())
        assertEquals("250 g + 2 + 1 bag", amount(known = 210.0, pieces = 2.5, own = 1.5, other = arrayOf("1 bag")).says(), "rounded up")
    }

    @Test
    fun aRowWithPacksSaysThemWithTheExactNeedUnderItsName() {
        val butter = packed(1, "250 g", grams = 15.0)
        assertEquals("Butter, 1 × 250 g", butter.nameWithAmount(Strings.English).plain())
        assertEquals("15 g needed · Soup", butter.under())
        assertEquals("15 g nodig · Soup", butter.under(Strings.Dutch))
        assertEquals("1,25 kg nodig · Soup", packed(2, "1 kg", grams = 1250.0).under(Strings.Dutch))
        assertEquals("15 g needed", butter.copy(recipes = emptyList()).under())
    }

    @Test
    fun theNeedIsLeftOutWhenThePacksAreJustIt() {
        assertEquals("Soup", packed(1, "300 g", grams = 300.0).under())
        assertEquals("Soup", packed(2, "200 gram", grams = 400.0).under())
        assertEquals("Soup", packed(1, "6 stuks", grams = 330.0, pieces = 6.0, allPieces = true).under())
        assertEquals("Soup", packed(3, "per stuk", pieces = 3.0, allPieces = true).under())
        assertEquals("250 g needed · Soup", packed(1, "250 ml", grams = 250.0).under(), "a volume says nothing of the weight without a density")
    }

    @Test
    fun aPackOfOnePieceIsNoSizeAndAPackOfSeveralStandsApart() {
        listOf("per stuk", "Per piece", "los per stuk", "1 stuk").forEach { assertEquals("3", packed(3, it, grams = 600.0).says(), it) }
        assertEquals("2 × (3 x 7 g)", packed(2, "3 x 7 g", grams = 30.0).says())
        assertEquals("2 × (4-pack à 1 liter)", packed(2, "4-pack à 1 liter", grams = 5000.0).says())
        assertEquals("2 × 6 stuks", packed(2, "6 stuks", pieces = 10.0, allPieces = true).says())
        val cucumbers = ShoppingProduct(Store.AH, "1", "AH Komkommer", "per stuk", 0.99, packs = 3, price = 2.97)
        assertEquals("AH · 3 · €2.97", cucumbers.line(en).plain())
        assertEquals("AH · 1 · €0.99", cucumbers.copy(packs = 1, price = 0.99).line(en).plain(), "how many, also when that is one")
    }

    @Test
    fun anAmountNeverBreaksBetweenItsNumberAndUnit() {
        val row = packed(2, "350 g", grams = 440.0)
        assertEquals("2\u00A0×\u00A0350\u00A0g", row.amountText(Strings.English))
        assertEquals("440\u00A0g needed\u00A0· Soup", row.forWhat(Strings.English))
        val chicken = amount(grams = 300.0, pieces = 1.0).copy(category = "Meat", allPieces = true)
        assertEquals("1\u00A0· 300\u00A0g", chicken.amountText(Strings.English), "it may break after the dot")
    }

    private fun measured(amount: Double, unit: String, drink: Boolean = false) =
        amount(grams = 120.0).copy(measure = ShoppingMeasure(amount, unit, drink))

    /** Issue 793: a row without packs says its containers or parts, in the app's language, one or several, rounded up. */
    @Test
    fun aCountOfContainersOrPartsIsSaidWithItsUnit() {
        val tin = measured(1.0, BuyingUnit.CAN.key)
        assertEquals("1 can", tin.says())
        assertEquals("1 blik", tin.says(Strings.Dutch))
        assertEquals("2 cans", measured(1.5, BuyingUnit.CAN.key).says())
        assertEquals("2 blikken", measured(1.5, BuyingUnit.CAN.key).says(Strings.Dutch))
        assertEquals("1 clove", measured(0.5, BuyingUnit.CLOVE.key).says())
        assertEquals("5 tenen", measured(5.0, BuyingUnit.CLOVE.key).says(Strings.Dutch))
        BuyingUnit.entries.forEach {
            assertTrue(measured(1.0, it.key).says().startsWith("1 "), it.key)
            assertTrue(measured(3.0, it.key).says(Strings.Dutch).startsWith("3 "), it.key)
        }
    }

    @Test
    fun aDrinkWithoutAPackSaysItsVolumeRoundedUpByTheStepsOfAWeight() {
        fun wine(ml: Double) = measured(ml, MILLILITRES, drink = true)
        assertEquals("100 ml", wine(99.0).says())
        assertEquals("100 ml", wine(100.0).says())
        assertEquals("150 ml", wine(101.0).says())
        assertEquals("1 l", wine(999.0).says())
        assertEquals("1 l", wine(1000.0).says())
        assertEquals("1.1 l", wine(1001.0).says())
        assertEquals("1,1 l", wine(1001.0).says(Strings.Dutch))
    }

    @Test
    fun aVolumeThatIsNoDrinkAndAUnitThisAppDoesNotKnowKeepTheWeight() {
        assertEquals("150 g", measured(80.0, MILLILITRES).says())
        assertEquals("150 g", measured(2.0, "crate").says())
    }

    /** A list saved on the phone before issue 793, or one of an older server: no `measure`. */
    @Test
    fun aSavedRowWithoutTheMeasureStillSaysAnAmount() {
        val saved = Json.decodeFromString<ShoppingRow>("""{"key":"i1","name":"Sweetcorn (canned)","category":"Tins and jars","grams":150.0}""")
        assertEquals("150 g", saved.says())
    }

    /** As the server sends a count in a part that has no weight, in Fruit and vegetables: `pieces`, yet not `allPieces`. */
    @Test
    fun aPartOfALooseVegetableIsSaidAsItselfWithAndWithoutAPack() {
        fun part(unit: BuyingUnit) = ShoppingRow(
            "i1", "Garlic", "Fruit and vegetables", pieces = 2.0, ownPieces = 2.0, recipes = listOf("Soup"),
            measure = ShoppingMeasure(2.0, unit.key),
        )
        val words = listOf(
            BuyingUnit.CLOVE to ("2 cloves" to "2 tenen"),
            BuyingUnit.SPRIG to ("2 sprigs" to "2 takjes"),
            BuyingUnit.BUNCH to ("2 bunches" to "2 bossen"),
            BuyingUnit.RIB to ("2 ribs" to "2 ribben"),
            BuyingUnit.FLORET to ("2 florets" to "2 roosjes"),
        )
        for ((unit, said) in words) {
            val (english, dutch) = said
            val row = part(unit)
            assertEquals(english, row.says())
            assertEquals(dutch, row.says(Strings.Dutch))
            assertEquals("Soup", row.under())
            val taken = row.taken("3 stuks", packs = null)
            assertEquals("$english needed · Soup", taken.under())
            assertEquals("$dutch nodig · Soup", taken.under(Strings.Dutch))
            val packs = row.copy(pickUp = ShoppingPacks(1, "100 g"), grams = 10.0)
            assertEquals("$english needed · Soup", packs.under())
            assertEquals("$dutch nodig · Soup", packs.under(Strings.Dutch))
        }
    }

    /** A word the server does not know is said as the recipe writes it, in both languages; under a pack the weight stays. */
    @Test
    fun aWordNobodyKnowsIsSaidAsWritten() {
        val row = ShoppingRow(
            "i1", "Spinach", "Fruit and vegetables", pieces = 2.0, otherAmounts = listOf("2 handvol"), recipes = listOf("Soup"),
            measure = ShoppingMeasure(1.5, "florps", asWritten = true),
        )
        assertEquals("2 florps", row.says())
        assertEquals("2 florps", row.says(Strings.Dutch))
        val packed = row.copy(pickUp = ShoppingPacks(1, "450 g"), grams = 60.0, otherAmounts = emptyList())
        assertEquals("60 g needed · Soup", packed.under())
        // Two different words are a mixed row: what could not be weighed keeps its words.
        assertEquals("2 florps + 1 flinks", row.copy(measure = null, otherAmounts = listOf("2 florps", "1 flinks")).says())
        assertEquals("2 ml", row.copy(measure = ShoppingMeasure(2.0, "ml", drink = true, asWritten = true)).says())
    }

    @Test
    fun containersAreHeldAgainstAPackInPiecesAsBefore() {
        val tins = packed(2, "3 stuks", pieces = 6.0).copy(measure = ShoppingMeasure(6.0, BuyingUnit.CAN.key), otherAmounts = listOf("6 cans"))
        assertEquals("Soup", tins.under())
        assertEquals("Soup", tins.taken("3 stuks", packs = 2).under())
    }

    @Test
    fun filletsAreCountedNextToTheirWeight() {
        for (section in listOf("Meat", "Fish")) {
            for ((count, weight) in listOf(1.0 to 150.0, 2.0 to 300.0)) {
                val row = ShoppingRow("i1", "Salmon", section, grams = weight, pieces = count, allPieces = true, recipes = listOf("Soup"))
                val fillets = count.toInt()

                assertEquals("$fillets · ${weight.toInt()} g", row.says())
                // Under a pack that holds more than is needed the need is the weight, as it was before the parts were said.
                val packed = row.copy(pickUp = ShoppingPacks(1, "500 g"))
                assertEquals("1 × 500 g", packed.says())
                assertEquals("${weight.toInt()} g needed · Soup", packed.under())
            }
        }
    }

    @Test
    fun partsWithoutAWeightSayTheirCountAlsoBesideAWeighedLine() {
        val own = ShoppingRow("t:celery sticks", "Celery sticks", "Other", pieces = 3.0, allPieces = true, recipes = listOf("Soup"))
        assertEquals("3", own.says())

        val sticks = ShoppingRow("i1", "Celery", "Fruit and vegetables", otherAmounts = listOf("3 sticks"), measure = ShoppingMeasure(3.0, "stick"), recipes = listOf("Soup"))
        assertEquals("3 sticks", sticks.says())
        assertEquals("3 stengels", sticks.says(Strings.Dutch))

        val beside = sticks.copy(knownGrams = 500.0, pieces = 1.0, measure = null)
        assertEquals("500 g + 3 sticks", beside.says())
    }

    /** Issue 818: what is probably at home says its amount in what the row says it in. */
    @Test
    fun milkAndMirinSayTheSameMeasureAsARowAndAtHome() {
        fun poured(name: String, millilitres: Double, grams: Double) =
            ShoppingRow("i1", name, "Drinks", grams = grams, recipes = listOf("Soup"), measure = ShoppingMeasure(millilitres, "ml", drink = true))
        fun atHome(row: ShoppingRow, strings: Strings = Strings.English) = row.nameWithLittle(strings).plain()

        val milk = poured("Milk", 450.0, 463.5)
        assertEquals("450 ml", milk.says())
        assertEquals("Milk, 450 ml", atHome(milk))

        val mirin = poured("Mirin", 15.0, 16.5)
        assertEquals("20 ml", mirin.says(), "rounded up to ask for")
        assertEquals("Mirin, 15 ml", atHome(mirin), "exact at home")
        val packed = mirin.copy(pickUp = ShoppingPacks(1, "150 ml"), neededMillilitres = 15.0)
        assertEquals("15 ml needed · Soup", packed.under())
        assertEquals("Mirin, 15 ml", atHome(packed))

        val sticks = ShoppingRow("i2", "Cinnamon", "Sauces", grams = 2.0, measure = ShoppingMeasure(1.0, BuyingUnit.STICK.key))
        assertEquals("Cinnamon, 1 stokje", atHome(sticks, Strings.Dutch))
        val jar = sticks.copy(measure = ShoppingMeasure(1.0, BuyingUnit.JAR.key))
        assertEquals("Cinnamon, 1 jar", atHome(jar))
        assertEquals("Cinnamon, 2 g", atHome(jar.copy(pickUp = ShoppingPacks(1, "35 g"))), "the pack is not the recipe's jar")
    }

    /** Celery's sticks are stalks in Dutch, cinnamon's are little sticks (issue 818). */
    @Test
    fun celeryIsSaidInStengelsAndCinnamonInStokjes() {
        fun sticks(name: String, count: Double = 3.0) =
            ShoppingRow("i1", name, "Fruit and vegetables", measure = ShoppingMeasure(count, BuyingUnit.STICK.key), recipes = listOf("Soup"))
        for (name in listOf("Celery", "Celery, raw", "Bleekselderij", "Rhubarb", "Citroengras")) {
            assertEquals("3 stengels", sticks(name).says(Strings.Dutch), name)
            assertEquals("3 sticks", sticks(name).says(), name)
        }
        for (name in listOf("Cinnamon", "Celeriac", "Knolselderij", "Carrot")) {
            assertEquals("3 stokjes", sticks(name).says(Strings.Dutch), name)
        }
        val celery = sticks("Celery")
        assertEquals("1 stengel", sticks("Celery", 1.0).says(Strings.Dutch))
        assertEquals("3 stengels nodig · Soup", celery.copy(pickUp = ShoppingPacks(1, "400 g"), grams = 120.0).under(Strings.Dutch))
        val more = celery.copy(checked = true, stillToBuy = ShoppingRest(measure = ShoppingMeasure(2.0, BuyingUnit.STICK.key)))
        assertEquals("nog 2 stengels", more.restText(Strings.Dutch)?.plain())
    }

    @Test
    fun theNeedUnderAPackSaysCloves() {
        val garlic = packed(1, "100 g", grams = 20.0).copy(measure = ShoppingMeasure(5.0, BuyingUnit.CLOVE.key))
        assertEquals("1 × 100 g", garlic.says())
        assertEquals("5 cloves needed · Soup", garlic.under())
        assertEquals("5 tenen nodig · Soup", garlic.under(Strings.Dutch))
        assertEquals("5 cloves needed · Soup", garlic.taken("100 g", packs = 1).under())
        assertEquals("5 cloves", garlic.taken("per stuk", packs = null).need(Strings.English)?.plain())
    }

    @Test
    fun aContainerIsNotWhatIsNeededOfAPack() {
        val salsa = packed(2, "300 g", grams = 340.0).copy(measure = ShoppingMeasure(1.0, BuyingUnit.JAR.key))
        assertEquals("340 g needed · Soup", salsa.under(), "the recipe's jar is not the store's pack")
        assertEquals("340 g needed · Soup", salsa.taken("300 g", packs = 2).under())
        assertEquals("1 jar", salsa.taken("a jar", packs = null).need(Strings.English)?.plain())
    }

    @Test
    fun theNeedOfAPackSoldByVolumeIsSaidInVolume() {
        val milk = packed(1, "1 l", grams = 80.0).copy(neededMillilitres = 80.0)
        assertEquals("80 ml needed · Soup", milk.under())
        assertEquals("80 ml nodig · Soup", milk.under(Strings.Dutch))
        assertEquals("1,25 l nodig · Soup", packed(2, "1 liter", grams = 1290.0).copy(neededMillilitres = 1250.0).under(Strings.Dutch))
        assertEquals("80 ml needed · Soup", milk.taken("1 l", packs = 1).under())
        assertEquals("243 ml needed · Soup", packed(1, "340 ml", grams = 250.0).copy(neededMillilitres = 242.7).under())
        assertEquals("80 g needed · Soup", packed(1, "250 g", grams = 80.0).under(), "sold by weight")
    }

    @Test
    fun theNeedIsLeftOutWhenThePacksHoldJustTheVolume() {
        val cream = packed(2, "200 ml", grams = 412.0).copy(neededMillilitres = 400.0)
        assertEquals("Soup", cream.under())
        assertEquals("Soup", cream.taken("200 ml", packs = 2).under())
    }

    /** A taken product names its packs on its own line, so the row adds only the need. */
    @Test
    fun aRowWithATakenProductSaysItsNeedBesideTheRecipes() {
        val spinach = packed(2, "300 g", grams = 440.0).taken("300 g", packs = 2)
        assertEquals("440 g needed · Soup", spinach.under())
        assertEquals("Soup", spinach.copy(grams = 600.0).under())
    }

    private fun ShoppingRow.taken(size: String, packs: Int?) =
        copy(product = ShoppingProduct(Store.AH, "1", "AH product", size, 0.99, packs = packs, price = 0.99))

    @Test
    fun looseFruitAndVegetablesWithATakenProductSayHowManyToTake() {
        val onion = packed(1, "1 kg", grams = 124.0, pieces = 1.5, allPieces = true).copy(category = "Fruit and vegetables")
        listOf("1 kg" to 1, "per stuk" to 1, "2 stuks" to 1).forEach { (size, packs) ->
            val row = onion.taken(size, packs)
            assertEquals("2 needed · Soup", row.under(), size)
            assertEquals("2 nodig · Soup", row.under(Strings.Dutch), size)
        }
        assertEquals("3 needed · Soup", onion.copy(pieces = 3.0).taken("per stuk", 3).under(), "also when the packs are just that")
    }

    @Test
    fun aPackCountedInPiecesHasItsNeedInPieces() {
        val eggs = packed(1, "6 stuks", grams = 240.0, pieces = 4.0, allPieces = true).copy(name = "Egg")
        assertEquals("Egg, 1 × 6 stuks", eggs.nameWithAmount(Strings.English).plain())
        listOf(eggs, eggs.taken("6 stuks", 1)).forEach { row ->
            assertEquals("4 needed · Soup", row.under())
            assertEquals("4 nodig · Soup", row.under(Strings.Dutch))
        }
        val dozen = packed(2, "6 stuks", grams = 720.0, pieces = 12.0, allPieces = true)
        assertEquals("Soup", dozen.under(), "the packs hold just the pieces")
        assertEquals("Soup", dozen.taken("6 stuks", 2).under())
        assertEquals("240 g needed · Soup", eggs.copy(allPieces = false).under(), "partly by weight")
    }

    @Test
    fun aTakenProductWhosePacksAreNotKnownSaysTheNeedAsWithoutAPack() {
        val spinach = packed(1, "300 g", grams = 440.0).copy(pickUp = null).taken("zak", packs = null)
        assertEquals("450 g needed · Soup", spinach.under())
        assertEquals("450 g nodig · Soup", spinach.under(Strings.Dutch))
        assertEquals("250 g + 1 bag needed · Soup", spinach.copy(grams = null, knownGrams = 210.0, otherAmounts = listOf("1 bag")).under())
        val corn = spinach.copy(grams = 120.0, pieces = 1.0, allPieces = true)
        assertEquals("1 needed · Soup", corn.under())
        assertEquals("1 nodig · Soup", corn.under(Strings.Dutch))
    }

    @Test
    fun aBoughtRowNoPickNeedsSaysWhatWasBoughtAndWhy() {
        val bought = ShoppingRow("k", "Onion", "c", checked = true, noLongerNeeded = true, boughtGrams = 524.0, boughtPieces = 2.0)
        assertEquals("2 · 524 g", bought.says())
        assertEquals("Onion, 2 · 524 g", bought.nameWithAmount(Strings.English).plain())
        assertEquals(Strings.English(ShoppingMsg.NO_LONGER_NEEDED), bought.forWhat(Strings.English))
        assertEquals("Soup", row("a").forWhat(Strings.English))
        assertEquals("a, 100 g", row("a").nameWithAmount(Strings.English).plain())
    }

    /** Issue 816: the row says what is still to buy, in the words of a row of just that, and its whole need under it. */
    @Test
    fun aTickedRowThatNeedsMoreSaysWhatIsStillToBuy() {
        fun ShoppingRow.short(rest: ShoppingRest) = copy(checked = true, stillToBuy = rest)
        fun title(row: ShoppingRow, strings: Strings = Strings.English) = row.nameWithAmount(strings).plain().removePrefix("${row.name}, ")

        val tomato = amount(grams = 2000.0).short(ShoppingRest(grams = 800.0))
        assertEquals("800 g more" to "nog 800 g", title(tomato) to title(tomato, Strings.Dutch))
        assertEquals("Partly bought · 2 kg needed", tomato.under())
        assertEquals("Deels gekocht · 2 kg nodig", tomato.under(Strings.Dutch))

        val lime = ShoppingRow("k", "Lime", ShopSection.FRUIT_VEG.title, pieces = 3.0, allPieces = true).short(ShoppingRest(pieces = 1.0))
        assertEquals("1 more" to "Partly bought · 3 needed", title(lime) to lime.under())
        val garlic = measured(4.0, BuyingUnit.CLOVE.key).short(ShoppingRest(measure = ShoppingMeasure(2.0, BuyingUnit.CLOVE.key)))
        assertEquals("nog 2 tenen" to "Deels gekocht · 4 tenen nodig", title(garlic, Strings.Dutch) to garlic.under(Strings.Dutch))
        val wine = measured(400.0, MILLILITRES, drink = true).short(ShoppingRest(measure = ShoppingMeasure(250.0, MILLILITRES, drink = true)))
        assertEquals("250 ml more" to "Partly bought · 400 ml needed", title(wine) to wine.under())

        // The whole need is said also when the packs hold just that, as the title no longer says it.
        val feta = packed(2, "200 g", grams = 400.0).short(ShoppingRest(pickUp = ShoppingPacks(1, "200 g")))
        assertEquals("1 × 200 g more" to "Partly bought · 400 g needed · Soup", title(feta) to feta.under())
        val chicken = ShoppingRow("k", "Chicken", ShopSection.MEAT.title, pieces = 3.0, allPieces = true, grams = 450.0).short(ShoppingRest(pieces = 1.0, grams = 150.0))
        assertEquals("1 · 150 g more", title(chicken))

        // How much more can't be told: the whole amount, and that some of it was bought.
        val kale = amount(known = 200.0, pieces = 2.0, other = arrayOf("2 bag")).short(ShoppingRest())
        assertEquals("200 g + 2 bag" to "Partly bought", title(kale) to kale.under())
    }

    @Test
    fun aTickedRowThatNeedsMoreCountsAsStillToGetUntilItsRestIsTicked() {
        val list = weekList("2026-11-16", row("a", checked = true).copy(stillToBuy = ShoppingRest(grams = 50.0)), row("b", checked = true), row("c"))
        assertEquals(1 to 2, list.tickedCount to list.groups.single().toGet)
        val bought = list.withTicks(mapOf("a" to true))
        assertEquals(2 to 1, bought.tickedCount to bought.groups.single().toGet)
        val off = list.withTicks(mapOf("a" to false)).rows.first()
        assertEquals(false to null, off.checked to off.stillToBuy)
    }

    @Test
    fun aRowWithATakenProductSaysWhatIsStillToBuyOfItOnTheProductsLine() {
        val wraps = ShoppingProduct(Store.AH, "441215", "AH Protein wraps", "6 stuks", 2.49, packs = 3, price = 7.47)
        val row = ShoppingRow("i1", "Wraps", "Bread", pieces = 14.0, allPieces = true, checked = true, product = wraps)
        fun line(rest: ShoppingRest?, strings: Strings = Strings.English) = row.copy(stillToBuy = rest).productLine(strings)?.plain()
        assertEquals("AH · 3 × 6 stuks · €7.47", line(null))
        assertEquals("AH · 1 × 6 stuks more · €2.49", line(ShoppingRest(pickUp = ShoppingPacks(1, "6 stuks"))))
        assertEquals("AH · nog 2", line(ShoppingRest(pieces = 2.0), Strings.Dutch), "packs that can't be counted have no price")
    }

    @Test
    fun aTickRemembersWhatTheRowShowedAndTheStoreOfItsSaving() {
        val offer = Offer(Store.JUMBO, "Kipdijfilet", "2 voor 9,00", 4.5, validFrom = "2026-11-16", validUntil = "2026-11-22")
        val saving = row("a").copy(grams = 1000.0, saving = 2.5, offer = offer).shownAtTick("2026-11-17")
        assertEquals(1000.0, saving.grams)
        assertEquals(2.5, saving.saving)
        assertEquals(Store.JUMBO, saving.savingStore)
        assertEquals("2026-11-17", saving.tickedOn)

        // What the row says is rounded or in packs; what the tick keeps is what the picks need (issue 783).
        val inPacks = packed(1, "250 g", grams = 15.0, pieces = 1.5).shownAtTick("2026-11-17")
        assertEquals(15.0, inPacks.grams)
        assertEquals(1.5, inPacks.pieces)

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
        assertEquals("AH · 1 × 6 stuks · €2.49", line(wraps.copy(packs = 1, price = 2.49)))
        assertEquals("AH · 6 stuks · €2.49", line(wraps.copy(packs = null, price = 2.49)), "one pack when the two do not compare")
        assertEquals("Jumbo", line(wraps.copy(store = Store.JUMBO, packSize = null, packs = null, price = null)))
        assertEquals(listOf("AH\u00A0·", "2\u00A0×\u00A06\u00A0stuks\u00A0·", "€4.98"), wraps.line(en).split(' '), "a line breaks only after a dot")

        assertNull(wraps.lastPriceDay(en), "still sold")
        assertEquals("4 Nov", wraps.copy(stored = false, priceKnownAt = "2026-11-04T09:00:00Z").lastPriceDay(en))
        assertNull(wraps.copy(stored = false, priceKnownAt = null).lastPriceDay(en))
    }
}
