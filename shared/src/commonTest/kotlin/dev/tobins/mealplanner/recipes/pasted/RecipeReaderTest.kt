package dev.tobins.mealplanner.recipes.pasted

import dev.tobins.mealplanner.recipes.PlainLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecipeReaderTest {
    /** The sample text of the design's first screen (`docs/design/recipes-ux/New.dc.html`). */
    private val designSample = """
        Coconut chicken with spinach
        Serves 2 · 50 min

        700 g chicken thigh fillet
        400 ml coconut milk
        300 g spinach
        1 lemon, juiced
        1 bunch coriander

        Brown the chicken in a heavy pan.
        Add the coconut milk and the lemon juice, cover and cook gently for 40 minutes.
        Stir in the spinach until it wilts.
    """.trimIndent()

    private val form = """
        MEAL PLANNER RECIPE
        Name: Coconut chicken with spinach
        Serves: 2
        Time: 50 min

        Ingredients:
        700 g chicken thigh fillet
        400 ml coconut milk
        1 bunch coriander

        Steps:
        1. Brown the chicken in a heavy pan.
        2. Add the coconut milk, cover and cook gently for 40 minutes.
    """.trimIndent()

    private val formIngredients = listOf("700 g chicken thigh fillet", "400 ml coconut milk", "1 bunch coriander")
    private val formSteps = "1. Brown the chicken in a heavy pan.\n2. Add the coconut milk, cover and cook gently for 40 minutes."

    @Test
    fun theDesignSampleGivesNameServingsTimeFiveIngredientsAndTheSteps() {
        val recipe = RecipeReader.read(designSample)
        assertEquals("Coconut chicken with spinach", recipe.name)
        assertEquals(2, recipe.servings)
        assertEquals(50, recipe.minutes)
        assertEquals(
            listOf("700 g chicken thigh fillet", "400 ml coconut milk", "300 g spinach", "1 lemon, juiced", "1 bunch coriander"),
            recipe.ingredientLines,
        )
        assertEquals(
            "Brown the chicken in a heavy pan.\nAdd the coconut milk and the lemon juice, cover and cook gently for 40 minutes.\nStir in the spinach until it wilts.",
            recipe.steps,
        )
        assertFalse(recipe.fixedForm)
    }

    @Test
    fun theLinesAreInAShapeTheEditorsLineReaderTakes() {
        val rows = PlainLines.read(RecipeReader.read(designSample).ingredientLines.joinToString("\n"))
        assertEquals(5, rows.size)
        assertEquals(700.0, rows[0].amount)
        assertEquals("chicken thigh fillet", rows[0].text)
    }

    @Test
    fun aHeadingPerPartDividesTheText() {
        val recipe = RecipeReader.read(
            """
            Pancakes
            Makes 4 servings
            Prep time: 1 hour 10

            Ingredients
            - flour
            - 2 eggs
            Pinch of salt

            Method
            1. Whisk everything.
            2 minutes later, fry it.
            """.trimIndent(),
        )
        assertEquals("Pancakes", recipe.name)
        assertEquals(4, recipe.servings)
        assertEquals(70, recipe.minutes)
        assertEquals(listOf("flour", "2 eggs", "Pinch of salt"), recipe.ingredientLines)
        assertEquals("1. Whisk everything.\n2 minutes later, fry it.", recipe.steps)
    }

    @Test
    fun aTextThatStartsWithTheHeadingIngredientsHasNoNameAndAllItsIngredients() {
        val recipe = RecipeReader.read("Ingredients\nflour\n2 eggs\nPinch of salt\n\nMethod\nWhisk everything.")
        assertEquals("", recipe.name)
        assertEquals(listOf("flour", "2 eggs", "Pinch of salt"), recipe.ingredientLines)
        assertEquals("Whisk everything.", recipe.steps)
    }

    @Test
    fun aTextThatStartsWithItsIngredientsHasNoName() {
        val recipe = RecipeReader.read("200 g rice\n1 onion\nCook the rice.")
        assertEquals("", recipe.name)
        assertEquals(listOf("200 g rice", "1 onion"), recipe.ingredientLines)
        assertEquals("Cook the rice.", recipe.steps)
    }

    @Test
    fun groupsUnderIngredientsGetTheirHeadingAsALineTheEditorReadsAsGroup() {
        val recipe = RecipeReader.read("Stew\nIngredients\nFor the sauce:\n2 tbsp oil\n### Meat\n500 g beef\nSteps\nCook.")
        assertEquals(listOf("# For the sauce", "2 tbsp oil", "# Meat", "500 g beef"), recipe.ingredientLines)
        assertEquals(listOf("For the sauce", "Meat"), PlainLines.read(recipe.ingredientLines.joinToString("\n")).map { it.group })
        assertEquals("Cook.", recipe.steps)
    }

    @Test
    fun aDutchText() {
        val recipe = RecipeReader.read(
            """
            Stamppot boerenkool
            Voor 4 personen
            Bereidingstijd: 30 minuten

            Ingrediënten
            1 kg aardappelen
            500 g boerenkool
            ½ el mosterd

            Bereidingswijze
            Kook de aardappelen gaar.
            Stamp alles door elkaar.
            """.trimIndent(),
        )
        assertEquals("Stamppot boerenkool", recipe.name)
        assertEquals(4, recipe.servings)
        assertEquals(30, recipe.minutes)
        assertEquals(listOf("1 kg aardappelen", "500 g boerenkool", "½ el mosterd"), recipe.ingredientLines)
        assertEquals("Kook de aardappelen gaar.\nStamp alles door elkaar.", recipe.steps)
    }

    @Test
    fun otherWaysToSayServingsAndTime() {
        assertEquals(6, RecipeReader.read("Soup\n6 porties\n200 g peas").servings)
        assertEquals(3, RecipeReader.read("Soup\n3 servings\n200 g peas").servings)
        assertEquals(2, RecipeReader.read("Soup\nServes 2\n200 g peas").servings)
        assertEquals(50, RecipeReader.read("Soup\n50 min\n200 g peas").minutes)
        assertEquals(70, RecipeReader.read("Soup\n1 hour 10\n200 g peas").minutes)
        assertEquals(90, RecipeReader.read("Soup\n1 h 30 min\n200 g peas").minutes)
        assertNull(RecipeReader.read("Soup\n200 g peas").servings)
        assertNull(RecipeReader.read("Soup\n200 g peas").minutes)
    }

    @Test
    fun aTextWithoutIngredientsIsTheStepsAsAWholeWithNoName() {
        val text = "Toast with butter\nToast the bread.\nPut butter on it."
        val recipe = RecipeReader.read(text)
        assertEquals("", recipe.name, "no name is guessed: the whole text is the steps")
        assertEquals(text, recipe.steps)
        val sentences = RecipeReader.read("Mix the dough well and let it rest for an hour.\nBake it for twenty minutes.")
        assertEquals("", sentences.name)
        assertEquals("Mix the dough well and let it rest for an hour.\nBake it for twenty minutes.", sentences.steps)
        assertEquals(emptyList(), recipe.ingredientLines)
        assertEquals(text, recipe.steps)
    }

    @Test
    fun fractionsAndRangesAreAmounts() {
        val recipe = RecipeReader.read("Mix\n1/2 tsp salt\n½ lemon\n1½ cups rice\n2-3 tbsp oil\n2 to 3 cloves garlic\n* 1 1/2 dl milk\nStir.")
        assertEquals(
            listOf("1/2 tsp salt", "½ lemon", "1½ cups rice", "2-3 tbsp oil", "2 to 3 cloves garlic", "1 1/2 dl milk"),
            recipe.ingredientLines,
        )
        assertEquals("Stir.", recipe.steps)
    }

    @Test
    fun aNumberedStepIsNotAnIngredient() {
        val recipe = RecipeReader.read("Roast\n500 g potatoes\n1. Heat the oven to 200 °C\n2) Roast them.\n- Serve.")
        assertEquals(listOf("500 g potatoes"), recipe.ingredientLines)
        assertEquals("1. Heat the oven to 200 °C\n2) Roast them.\n- Serve.", recipe.steps)
    }

    @Test
    fun kcalAndMacrosAreNotReadAsAnything() {
        val recipe = RecipeReader.read(
            "Rice bowl\nServes 2 · 450 kcal\n450 kcal per serving\nProtein: 30 g\n200 g rice\nCook the rice.",
        )
        assertEquals(2, recipe.servings)
        assertNull(recipe.minutes)
        assertEquals(listOf("200 g rice"), recipe.ingredientLines)
        assertEquals("Cook the rice.", recipe.steps)
    }

    @Test
    fun anIngredientThatStartsLikeAMacroIsKept() {
        val recipe = RecipeReader.read("Bowl\nIngredients\nFat free yoghurt 500 g\nVetvrije kwark 250 g\nFat: 12 g\nVet 12 g\nProtein 30g\nEnergy 450 kcal\nSteps\nMix.")
        assertEquals(listOf("Fat free yoghurt 500 g", "Vetvrije kwark 250 g"), recipe.ingredientLines)
        assertEquals("Mix.", recipe.steps)
    }

    @Test
    fun theFixedFormAlone() {
        val recipe = RecipeReader.read(form)
        assertTrue(recipe.fixedForm)
        assertEquals("Coconut chicken with spinach", recipe.name)
        assertEquals(2, recipe.servings)
        assertEquals(50, recipe.minutes)
        assertEquals(formIngredients, recipe.ingredientLines)
        assertEquals(formSteps, recipe.steps)
    }

    @Test
    fun theFixedFormInsideAChatAnswerWithAFence() {
        val answer = "Sure, here is a recipe for two:\n\n```\n$form\n```\n\nEnjoy! 450 kcal per serving, I think.\n2 tbsp of love."
        val recipe = RecipeReader.read(answer)
        assertTrue(recipe.fixedForm)
        assertEquals("Coconut chicken with spinach", recipe.name)
        assertEquals(formIngredients, recipe.ingredientLines)
        assertEquals(formSteps, recipe.steps)
    }

    @Test
    fun theFixedFormWithBoldLabels() {
        val bold = "**MEAL PLANNER RECIPE**\n**Name:** Soup\n**Serves**: 4\n**Time:** 1 hour\n\n**Ingredients:**\n- **200 g** peas\n* 1 onion\n\n**Steps:**\n1. Boil."
        val recipe = RecipeReader.read(bold)
        assertTrue(recipe.fixedForm)
        assertEquals("Soup", recipe.name)
        assertEquals(4, recipe.servings)
        assertEquals(60, recipe.minutes)
        assertEquals(listOf("200 g peas", "1 onion"), recipe.ingredientLines)
        assertEquals("1. Boil.", recipe.steps)
    }

    @Test
    fun theFixedFormIsReadWithNoGuessing() {
        val recipe = RecipeReader.read("MEAL PLANNER RECIPE\nName: Odd\nIngredients:\nsalt\nFor the sauce:\n1 egg\nSteps:\n10 minutes of waiting\n")
        assertEquals(listOf("salt", "# For the sauce", "1 egg"), recipe.ingredientLines)
        assertEquals("10 minutes of waiting", recipe.steps)
        assertNull(recipe.servings)
        assertNull(recipe.minutes)
    }
}
