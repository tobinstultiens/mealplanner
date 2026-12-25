package dev.tobins.mealplanner.nutrition

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.pricing.Pricing
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.recipes.toIngredientLine
import dev.tobins.mealplanner.shopping.BuyingUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What a count of a part of a food weighs (issue 804), in nutrition and in cost. */
class PartsTest {
    private val per100 = Nutrition(100.0, 10.0, 0.0, 0.0, 0.0, 0.0, 2.0, null)

    /** A food of a NEVO group with [piece] grams a piece; without a [group] one with only a label. */
    private fun food(name: String, piece: Double?, group: String? = "Vegetables", vararg portions: Portion) = Ingredient(
        1, name, group?.let { Food(1, name, name, null, it, FoodBasis.PER_100_G, per100) }, piece, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, per100).takeIf { group == null }, portions = portions.toList(),
    )

    private val celery = food("Celery", 500.0)
    private val cucumber = food("Cucumber", 350.0)
    private val garlic = food("Garlic", 4.0)
    private val bread = food("Bread", 35.0, "Bread")

    /** [written] as pasted in the editor or, with bars, as the import format has it. */
    private fun line(written: String): IngredientLine = PlainLines.read(written).single().toIngredientLine()!!

    private fun grams(written: String, food: Ingredient): Double? = NutritionCalculator.quantityOf(line(written), food)?.grams

    private fun assertGrams(expected: Double?, food: Ingredient, vararg written: String) =
        written.forEach { assertEquals(expected, grams(it, food), "$it of ${food.name}") }

    private val sticks = arrayOf("3 sticks celery", "3 celery sticks", "3 | stick | celery", "3 | sticks | celery", "3 stengels bleekselderij", "3 | piece | sticks of celery")
    private val slices = arrayOf("10 slices cucumber", "10 cucumber slices", "10 | slice | cucumber", "10 | Slices | cucumber", "10 plakjes komkommer", "10 | schijfjes | komkommer")

    @Test
    fun aPartIsNeverWeighedAsWholeOnes() {
        assertGrams(null, celery, *sticks)
        assertGrams(null, cucumber, *slices)
        assertGrams(null, food("Lemon", 100.0, "Fruits"), "4 lemon wedges", "4 | wedges | lemon", "4 partjes citroen", "2 slices lemon")
        assertGrams(null, food("Lettuce", 300.0), "2 lettuce leaves", "2 | bladeren | sla", "1 leaf lettuce")
        assertGrams(null, food("Mozzarella", 125.0, "Cheese"), "1 slice mozzarella")
        assertGrams(null, food("Bread", 800.0, "Bread"), "2 slices bread")
        assertGrams(null, food("Knoflook", 40.0), "2 teentjes knoflook")
        assertGrams(null, food("Butter", 250.0, "Fats and oils"), "1 stick butter", "1 klontje boter")
        // A gherkin weighs less than a slice of bread, but is a whole one.
        assertGrams(null, food("Gherkin", 30.0), "4 slices gherkin")
        assertGrams(null, food("Celery", 500.0, group = null), "3 sticks celery")
    }

    private val ribs = arrayOf("2 ribs celery", "2 celery ribs", "2 ribs of celery", "2 | ribs | celery", "2 ribben bleekselderij", "2 | ribbe | bleekselderij")
    private val florets = arrayOf(
        "5 florets of broccoli", "5 broccoli florets", "5 | florets | broccoli", "5 roosjes broccoli", "5 broccoliroosjes", "5 | roosjes | broccoli",
        "5 bloemkoolroosjes", "1 broccoliroosje",
    )

    @Test
    fun aRibOrFloretIsNeverWeighedAsAWholeOne() {
        assertGrams(null, celery, *ribs)
        assertGrams(null, food("Broccoli", 300.0), *florets)
        assertGrams(null, food("Cauliflower", 700.0, group = null), "5 cauliflower florets", "5 bloemkoolroosjes")
    }

    @Test
    fun aRibOrFloretWeighsByItsPortionOrAPieceThatLight() {
        val portioned = food("Celery", 500.0, "Vegetables", Portion("rib", grams = 50.0))
        assertGrams(100.0, portioned, *ribs)
        assertGrams(100.0, food("Celery", 50.0), *ribs)
        assertGrams(75.0, food("Broccoli", 300.0, "Vegetables", Portion("roosje", grams = 15.0)), "5 florets of broccoli", "5 roosjes broccoli", "5 broccoliroosjes")
        assertGrams(100.0, food("Broccoli", 20.0), "5 florets of broccoli", "5 bloemkoolroosjes")
    }

    @Test
    fun meatSoldAsRibsStaysWhatItIs() {
        val spareRibs = arrayOf("4 spare ribs", "4 spareribs", "4 krabbetjes", "4 runderribben", "4 rib-eye", "4 ribeye steak")
        assertGrams(1200.0, food("Spare ribs", 300.0, "Meat and poultry"), *spareRibs)
        assertGrams(1200.0, food("Pork", 300.0, "Meat and poultry"), *spareRibs, "4 ribs", "4 | ribs | pork", "4 varkens ribben")
        // Also where nothing says that the food is meat.
        assertGrams(1200.0, food("Krabbetjes", 300.0, group = null), *spareRibs, "4 short ribs", "4 rib eye steaks", "4 ribs of beef", "4 prime rib")
        assertGrams(300.0, food("Beef", 300.0, "Meat and poultry"), "1 rib of beef", "1 | rib | beef")
    }

    @Test
    fun floretsThatAreAWeightOrTheFoodOrCutFromAWholeOneStayThat() {
        val broccoli = food("Broccoli", 300.0)
        assertGrams(200.0, broccoli, "200 | g | broccoli florets", "200 g broccoli florets", "200 g broccoliroosjes")
        assertGrams(
            300.0, broccoli, "1 broccoli in roosjes", "1 broccoli, in roosjes", "1 broccoli in kleine roosjes", "1 broccoli, cut into florets",
            "1 broccoli cut into small florets", "1 broccoli (florets)", "1 head broccoli florets", "1 crown of broccoli florets",
        )
        assertGrams(100.0, food("Broccoli florets", 20.0), "5 broccoli florets", "5 roosjes broccoli")
        assertGrams(400.0, food("Broccoliroosjes", 400.0), "1 broccoliroosjes", "1 | bag | broccoli florets")
    }

    @Test
    fun aPortionOfThatNameInAnyWordForItGivesTheWeight() {
        assertGrams(120.0, food("Celery", 500.0, "Vegetables", Portion("stick", grams = 40.0), Portion("stengel", grams = 40.0)), *sticks)
        assertGrams(50.0, food("Cucumber", 350.0, "Vegetables", Portion("Plakje", grams = 5.0)), *slices)
        // Before the weight of a piece, also of one that is the part.
        assertGrams(80.0, food("Bread", 35.0, "Bread", Portion("slice", grams = 40.0)), "2 slices bread", "2 sneetjes brood")
        assertGrams(null, bread.copy(removedPortions = listOf("slice")), "2 slices bread", "2 | slice | bread")
    }

    @Test
    fun aPieceThatIsThePartGivesTheWeight() {
        assertGrams(12.0, garlic, "3 cloves garlic", "3 garlic cloves", "3 | clove | garlic", "3 tenen knoflook", "3 | piece | garlic")
        assertGrams(70.0, bread, "2 slices bread", "2 | slice | bread", "2 | slices | bread", "2 sneetjes brood")
        assertGrams(70.0, food("My bread", 35.0, group = null), "2 slices bread")
        assertGrams(30.0, food("Bacon", 15.0, "Meat and poultry"), "2 slices bacon", "2 plakjes bacon")
        assertGrams(120.0, food("Celery", 40.0), *sticks)
        assertGrams(4.0, food("Fresh basil", 2.0, "Herbs and spices"), "2 sprigs fresh basil", "2 leaves basil")
        assertGrams(113.0, food("Butter", 113.0, "Fats and oils"), "1 stick butter")
        assertGrams(3.0, food("Nori", 3.0), "1 sheet nori")
        assertGrams(245.0, food("Puff pastry", 245.0, "Pastry and biscuits"), "1 sheet puff pastry")
        assertGrams(150.0, food("Leek", 150.0), "1 stalk leek")
        assertGrams(15.0, food("Ginger", 15.0, "Herbs and spices"), "1 knob ginger")
        assertGrams(null, food("Bread", null, "Bread"), "2 slices bread")
    }

    /** What is no part of one keeps the weight per piece: whole ones, containers, several of them, and a food named by the part. */
    @Test
    fun everyOtherCountIsWeighedAsBefore() {
        assertGrams(1000.0, celery, "2 celery", "2 | piece | celery", "2 | celery |", "2 | whole | celery", "2 | bunch | celery")
        assertGrams(400.0, food("Canned tomatoes", 400.0), "1 can tomatoes", "1 | blik | tomaten")
        assertGrams(20.0, food("Bay leaf", 10.0), "2 bay leaves", "2 | bay leaf |", "2 | leaves | bay")
        assertGrams(500.0, food("Leaf lettuce", 500.0), "1 leaf lettuce")
    }

    /** Real wordings of a number of parts: what describes them stands anywhere, and notes follow. */
    @Test
    fun theNumberCountsThePartWhereverItsWordStands() {
        val cucumberSlices = arrayOf(
            "2 thin slices cucumber", "2 thin slices of cucumber", "2 dunne plakjes komkommer", "2 dikke plakken van een komkommer",
            "2 very thin cucumber slices", "2 long, thin slices cucumber", "2 lange, dunne plakjes komkommer", "2 slices, thin, of cucumber",
            "2 cucumber slices, thin", "2 cucumber slices to serve", "2 plakjes komkommer voor erbij", "2 slices of peeled cucumber for garnish",
            "2 thick cut cucumber slices", "2 extra thin slices cucumber", "2 slices or wedges of cucumber", "2 slices/sticks cucumber",
            "2 (thin) slices cucumber", "2 komkommerplakjes", "2 dunne komkommerplakjes, gezouten", "2 | thin slices | cucumber", "2 | thin | slices cucumber",
            "2 | large | thin slices cucumber", "2 slices cucumber in vinegar", "2 slices of 1 cucumber", "2 | dunne plakjes | komkommer",
        )
        assertGrams(null, cucumber, *cucumberSlices, "10 1 in thick slices cucumber", "10 1 cm slices cucumber", "3 2 to 3 cm sticks cucumber")
        assertGrams(10.0, cucumber.copy(portions = listOf(Portion("slice", grams = 5.0))), *cucumberSlices)
        assertGrams(null, celery, "3 long sticks of celery", "3 lange stengels bleekselderij", "3 bleekselderijstengels", "3 crisp inner celery stalks with leaves", "3 celery sticks and leaves")
        assertGrams(null, food("Lemon", 100.0, "Fruits"), "4 lemon wedges to serve", "4 citroenpartjes", "4 partjes citroen om te serveren", "4 small lemon wedges, for serving", "4 lemon and lime wedges")
        assertGrams(null, food("Mozzarella", 125.0, "Cheese"), "2 thick slices of mozzarella", "2 thick cut mozzarella slices", "2 dikke plakken mozzarella")
        assertGrams(null, food("Lettuce", 300.0), "3 large leaves of lettuce", "3 mooie slablaadjes", "3 crisp lettuce leaves")
        // Described or not, a piece that is the part still weighs.
        assertGrams(70.0, bread, "2 thick slices of bread", "2 dikke sneetjes brood", "2 slices of toasted bread, to serve", "2 broodsneetjes")
        assertGrams(12.0, garlic, "3 large cloves of garlic, crushed", "3 fijngehakte teentjes knoflook", "3 knoflookteentjes", "3 garlic cloves in slices")
    }

    @Test
    fun theNumberCountsTheWholeFoodThatPartsAreMadeOfOrGoWith() {
        assertGrams(
            350.0, cucumber, "1 cucumber in slices", "1 cucumber, in slices", "1 komkommer in dunne plakjes", "1 komkommer, in dunne plakjes", "1 cucumber cut into sticks",
            "1 cucumber, cut into thin slices", "1 large cucumber thinly sliced into sticks", "1 in plakjes gesneden komkommer", "1 komkommer gesneden in plakjes",
            "1 cucumber (10 slices)", "1 cucumber about 10 slices", "1 cucumber or 10 slices", "1 komkommer of 10 plakjes", "1 cucumber/10 slices", "1 cucumber - in slices",
            "1 cucumber; slices", "1 cucumber plus extra slices", "1 | cucumber | in slices", "1 | cucumber | large, cut into slices", "1 | large | cucumber in slices", "1 cucumber, sliced",
        )
        assertGrams(500.0, celery, "1 celery with leaves", "1 bleekselderij met blad", "1 celery without the leaves", "1 celery and leaves", "1 bleekselderij zonder blad")
        assertGrams(100.0, food("Lemon", 100.0, "Fruits"), "1 lemon for wedges", "1 citroen voor partjes", "1 lemon cut in 8 wedges", "1 bottle of lemon slices")
        assertGrams(300.0, food("Lettuce", 300.0), "1 green leaf lettuce", "1 loose leaf lettuce", "1 oak leaf lettuce, washed")
        assertGrams(20.0, food("Bay leaf", 10.0), "2 dried bay leaves", "2 gedroogde laurierblaadjes", "2 large bay leaves, to serve")
        assertGrams(40.0, food("Kaasplakken", 20.0, "Cheese"), "2 kaasplakken")
    }

    @Test
    fun aRecipeSaysWhichPartItDoesNotCount() {
        val lines = listOf(line("100 | g | celery") to celery, line("3 sticks celery") to celery)

        val result = NutritionCalculator.perServing(lines, servings = 1)

        assertEquals(listOf<Any?>(100.0, 2.0, false, listOf("sticks celery")), result.run { listOf(perServing.kcal, perServing.fibreG, complete, uncounted) })
        val known = celery.copy(portions = listOf(Portion("stick", grams = 40.0)))
        assertEquals(220.0, NutritionCalculator.perServing(lines.map { it.first to known }, 1).perServing.kcal!!, 1e-9)
    }

    @Test
    fun aPartCostsWhatItWeighsAndNothingWithoutAWeight() {
        val pricing = Pricing(mapOf(1L to 2.0))
        fun cost(written: String, food: Ingredient) = pricing.cost(listOf(line(written) to food), servings = 1)?.perServing

        assertNull(cost("3 sticks celery", celery))
        assertNull(cost("10 slices cucumber", cucumber))
        assertEquals(0.24, cost("3 sticks celery", celery.copy(portions = listOf(Portion("stick", grams = 40.0))))!!, 1e-9)
        assertEquals(0.1, cost("10 slices cucumber", cucumber.copy(portions = listOf(Portion("slice", grams = 5.0))))!!, 1e-9)
        assertEquals(0.024, cost("3 cloves garlic", garlic)!!, 1e-9)
    }

    @Test
    fun everyPartTheListKnowsHasARule() {
        val words = mapOf("wedges" to PartOfFood.WEDGE) + BuyingUnit.entries.filter { it.part }.associate { unit -> unit.key to PartOfFood.entries.single { it.unit == unit } }
        for ((word, part) in words) assertEquals(part, assertNotNull(PartOfFood.of(word), word))
        for (word in listOf("can", "piece", "celery", "", "g")) assertNull(PartOfFood.of(word), word)
    }

    /** What a food is picked in (the diary, a combo) names the food itself, also one with a part's word in its name. */
    @Test
    fun aPieceOfAFoodNamedByAPartIsAPiece() {
        for (name in listOf("Celery sticks", "Kaas plakken", "Pizza slice")) {
            val food = food(name, 150.0, group = null)
            assertEquals(150.0, NutritionCalculator.quantityOf(RecipeLineInput(1.0, PIECE_UNIT, name).toIngredientLine()!!, food)?.grams, name)
        }
    }
}
