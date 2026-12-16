package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.api.LinkedRecipe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading the recipe a page publishes as schema.org data (issue 537), on pages in the shapes recipe sites give it. */
class RecipeDataTest {
    /** A page with [json] in a JSON-LD script, among the things a real page has around it. */
    private fun page(json: String, type: String = "application/ld+json") = """
        <!doctype html><html><head><title>Not the name</title>
        <script>var recipe = {"@type": "Recipe", "name": "Script that is no data"};</script>
        <script type="$type">$json</script>
        </head><body><h1>Visible title</h1><p>Ingredients: 1 kg of visible text</p></body></html>
    """.trimIndent()

    @Test
    fun aRecipeObjectWithListsAndTextsIsRead() {
        val recipe = RecipeData.read(page("""
            {"@context": "https://schema.org", "@type": "Recipe", "name": "Pasta with spinach",
             "recipeYield": "4 servings", "totalTime": "PT45M", "prepTime": "PT10M", "cookTime": "PT20M",
             "recipeIngredient": ["300 g pasta", "200 g spinach", "2 cloves garlic"],
             "recipeInstructions": "Boil the pasta.\nFry the garlic.\nStir in the spinach.",
             "nutrition": {"@type": "NutritionInformation", "calories": "650 kcal", "proteinContent": "20 g"}}
        """))
        assertEquals(
            LinkedRecipe(
                name = "Pasta with spinach", servings = 4, minutes = 45,
                ingredientLines = listOf("300 g pasta", "200 g spinach", "2 cloves garlic"),
                steps = "Boil the pasta.\nFry the garlic.\nStir in the spinach.",
            ),
            recipe,
        )
    }

    @Test
    fun aRecipeInAGraphAsOneOfSeveralTypesWithHowToStepsAndSectionsIsRead() {
        val recipe = RecipeData.read(page("""
            {"@context": "https://schema.org", "@graph": [
              {"@type": "WebSite", "name": "A food blog"},
              {"@type": "Organization", "name": "Blog Inc."},
              {"@type": ["Recipe", "NewsArticle"], "name": "Lentil soup", "recipeYield": ["6", "6 bowls"],
               "prepTime": "PT15M", "cookTime": "PT1H",
               "recipeIngredient": ["250 g red lentils", "1 onion"],
               "recipeInstructions": [
                 {"@type": "HowToSection", "name": "The soup", "itemListElement": [
                   {"@type": "HowToStep", "text": "Chop the onion."},
                   {"@type": "HowToStep", "name": "Simmer", "text": "Simmer with the lentils for 20 minutes."}]},
                 {"@type": "HowToSection", "name": "To serve:", "itemListElement": [
                   {"@type": "HowToStep", "text": "Blend until smooth."}]}
               ]}
            ]}
        """))!!
        assertEquals("Lentil soup", recipe.name)
        assertEquals(6, recipe.servings)
        assertEquals(75, recipe.minutes, "prep and cook added up without a total")
        assertEquals(listOf("250 g red lentils", "1 onion"), recipe.ingredientLines)
        assertEquals("The soup:\nChop the onion.\nSimmer with the lentils for 20 minutes.\nTo serve:\nBlend until smooth.", recipe.steps)
    }

    @Test
    fun instructionsAsAListOfTextsAndOfStepsWithOnlyANameAreRead() {
        val texts = RecipeData.read(page("""{"@type": "Recipe", "name": "Rice", "recipeIngredient": "200 g rice", "recipeInstructions": ["Rinse.", "Boil."]}"""))!!
        assertEquals("Rinse.\nBoil.", texts.steps)
        assertEquals(listOf("200 g rice"), texts.ingredientLines, "one text is one line")
        val named = RecipeData.read(page("""{"@type": "Recipe", "name": "Rice", "recipeInstructions": [{"@type": "HowToStep", "name": "Rinse the rice."}]}"""))!!
        assertEquals("Rinse the rice.", named.steps)
        assertEquals(emptyList(), named.ingredientLines, "steps alone are a recipe, which the editor says has no ingredients")
    }

    @Test
    fun theYieldIsANumberATextOrAListAndTimesAreIsoDurations() {
        fun of(fields: String) = RecipeData.read(page("""{"@type": "Recipe", "name": "X", "recipeIngredient": ["1 egg"], $fields}"""))!!
        assertEquals(4, of(""""recipeYield": 4""").servings)
        assertEquals(2, of(""""recipeYield": "Serves 2-3"""").servings)
        assertEquals(8, of(""""recipeYield": ["8 pieces", "8"]""").servings)
        assertNull(of(""""recipeYield": "a crowd"""").servings)
        assertEquals(90, of(""""totalTime": "PT1H30M"""").minutes)
        assertEquals(90, of(""""totalTime": "PT90M"""").minutes)
        assertEquals(1500, of(""""totalTime": "P1DT1H"""").minutes)
        assertEquals(30, of(""""totalTime": "P0DT0H30M0S"""").minutes)
        assertNull(of(""""totalTime": "PT0S"""").minutes)
        assertNull(of(""""totalTime": "45 minutes"""").minutes, "no ISO 8601 duration")
        assertEquals(20, of(""""cookTime": "PT20M"""").minutes)
    }

    @Test
    fun aRecipeInsideAnotherObjectOrAListAndBehindACommentIsFound() {
        val inPage = page("""{"@type": "WebPage", "mainEntity": {"@type": "schema:Recipe", "name": "Toast", "recipeIngredient": ["1 slice bread"]}}""")
        assertEquals("Toast", RecipeData.read(inPage)?.name)
        val inList = page("""[{"@type": "BreadcrumbList"}, {"@type": "http://schema.org/Recipe", "name": "Tea", "recipeIngredient": ["1 tea bag"]}]""")
        assertEquals("Tea", RecipeData.read(inList)?.name)
        val commented = page("""<!-- {"@type": "Recipe", "name": "Soup", "recipeIngredient": ["1 l stock"]} -->""")
        assertEquals("Soup", RecipeData.read(commented)?.name)
        val broken = page("""{"@type": "Recipe", "name": """) + """<script type='application/ld+json'>{"@type": "Recipe", "name": "Second", "recipeIngredient": ["1 egg"]}</script>"""
        assertEquals("Second", RecipeData.read(broken)?.name, "a script that is no JSON is skipped")
    }

    @Test
    fun aPageWithoutRecipeDataGivesNothingAndItsVisibleTextIsNeverRead() {
        assertNull(RecipeData.read(page("""{"@type": "Article", "name": "Ten tips for pasta"}""")))
        assertNull(RecipeData.read("<html><h1>Pasta</h1><ul><li>300 g pasta</li></ul><ol><li>Boil it.</li></ol></html>"))
        assertNull(RecipeData.read(page("""{"@type": "Recipe", "name": "Empty"}""")), "a recipe with neither ingredients nor steps")
        assertNull(RecipeData.read(page("""{"@type": "Recipe", "name": "X", "recipeIngredient": ["1 egg"]}""", type = "application/json")), "not JSON-LD")
    }

    @Test
    fun htmlInTheDataBecomesTextAndNothingOfItIsMarkupOrALink() {
        val recipe = RecipeData.read(page("""
            {"@type": "Recipe", "name": "Mac &amp; cheese <b>deluxe</b>",
             "recipeIngredient": ["200&nbsp;g macaroni", "<a href=\"https://shop.example\">cheddar</a>, 100 g", "# 1 not a heading", "  "],
             "recipeInstructions": "<p>Cook the pasta&#8230;</p><p>Mix it with the [cheese](javascript:alert(1)) and <script>alert(1)<\/script> bake.</p><br/>Serve &#x1F600;"}
        """))!!
        assertEquals("Mac & cheese deluxe", recipe.name)
        assertEquals(listOf("200 g macaroni", "cheddar , 100 g", "1 not a heading"), recipe.ingredientLines)
        assertEquals("Cook the pasta…\nMix it with the [cheese] (javascript:alert(1)) and alert(1) bake.\nServe 😀", recipe.steps)
        assertTrue("](" !in recipe.steps)
    }

    @Test
    fun whatComesBackIsCutToTheSizeOfARecipe() {
        val many = (1..500).joinToString(",") { "\"$it g of something ${"long ".repeat(100)}\"" }
        val steps = "\"${"Stir. ".repeat(10_000)}\""
        val recipe = RecipeData.read(page("""{"@type": "Recipe", "name": "${"N".repeat(1000)}", "recipeIngredient": [$many], "recipeInstructions": $steps}"""))!!
        assertEquals(200, recipe.name.length)
        assertEquals(200, recipe.ingredientLines.size)
        assertTrue(recipe.ingredientLines.all { it.length <= 300 })
        assertTrue(recipe.steps.length <= 20_000)
    }
}
