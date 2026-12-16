package dev.tobins.mealplanner.app.ingredients

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.input.ImeAction
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.recipes.createRecipe
import dev.tobins.mealplanner.nutrition.Salt
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A product with the values of its label and a named portion (issue 351), made and changed in its form on the fake server,
 * then picked in the recipe editor in its portion.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ProductScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true)
    private val api = ApiClient(backend.settings)
    private var editing by mutableStateOf(false)
    private var saved: Long? = null

    /** The product the form answered with on Save. */
    private var done: Ingredient? = null

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    /** The form of [product] (null: a new one), or the recipe editor once [editing]. */
    private fun show(product: Ingredient? = null) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            if (editing) RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) else ProductScreen(api, product, onDone = { done = it }, onCancel = {})
        }
    }

    private fun waitUntilSaved() = compose.waitUntil(timeoutMillis = 10_000) { done != null }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun field(label: String, index: Int = 0): SemanticsNodeInteraction = compose.onAllNodes(hasText(label) and hasSetTextAction())[index]

    private fun type(label: String, text: String, index: Int = 0) = field(label, index).performScrollTo().performTextReplacement(text)

    private val barLabel = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, null, null))

    /** The body of the last [method] of [path], as the app sent it. */
    private fun sent(method: String, path: String): IngredientInput =
        Json.decodeFromString(backend.changes.last { it.startsWith("$method $path ") }.removePrefix("$method $path "))

    @Test
    fun aProductIsMadeWithItsLabelAndAPortionAndPickedInThatPortionInTheEditor() {
        show()
        waitFor("Values per")
        type("Name", "Protein bar")
        type("Energy", "400")
        type("Protein", "30")
        // As a Dutch label writes it.
        type("Salt", "0,5")
        type("Fat", "15")
        compose.onNodeWithText("Add a portion").performScrollTo().performClick()
        type("Name", "bar", index = 1)
        type("Size", "45")
        compose.onNodeWithText("Save").performClick()
        waitUntilSaved()

        val made = sent("POST", "/api/ingredients")
        assertEquals(FoodBasis.PER_100_G, made.label!!.basis)
        assertEquals(listOf(400.0, 30.0, 15.0, Salt.sodiumMg(0.5)), with(made.label!!.per100) { listOf(kcal, proteinG, fatG, sodiumMg) })
        assertNull(made.label!!.per100.fibreG, "a value left empty is unknown")
        assertEquals(listOf(Portion("bar", grams = 45.0)), made.portions)

        editing = true
        waitFor("Name")
        compose.onNodeWithText("Name").performTextInput("Snack")
        // A line of the product's name, without an amount: its row has the product; its dialog gives it two bars.
        compose.onNode(hasContentDescription("Add an ingredient") and hasSetTextAction()).performTextReplacement("protein bar")
        compose.onAllNodes(hasText("Add") and hasClickAction())[0].performClick()
        val row = hasText("protein bar") and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).performScrollTo().performClick()
        compose.onNode(hasText("Unit") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText("bar") and hasAnyAncestor(isPopup())).performClick()
        compose.onNode(hasText("Amount") and hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("2")
        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()

        // The counted row (issue 638): the product, the amount as typed in its portion, and the kcal of two bars of 45 g.
        val counted = hasText("Protein bar") and hasText("2 bar") and hasText("360 kcal") and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(counted).fetchSemanticsNodes().isNotEmpty() }
        val totals = compose.onNode(hasText("kcal a serving", substring = true), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { it.text }
        assertEquals("360 kcal a serving", totals)
        compose.onNodeWithText("27 g", useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { saved != null }
        val recipe = Json.decodeFromString<RecipeInput>(backend.changes.last { it.startsWith("POST /api/recipes ") }.removePrefix("POST /api/recipes "))
        val bar = runBlocking { api.ingredients() }.single { it.name == "Protein bar" }
        assertEquals(listOf(RecipeLineInput(2.0, "bar", "protein bar", bar.id)), recipe.lines)
    }

    /** The form on a new product. */
    private fun newProduct() {
        show()
        waitFor("Values per")
    }

    private fun saveButton() = compose.onNode(hasText("Save") and hasClickAction())

    private fun says(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertExists()

    @Test
    fun whatKeepsSaveOffIsSaidAtTheFieldThatCausesIt() {
        newProduct()
        saveButton().assertIsNotEnabled()
        says("Needed: the product's name")
        says("Needed: the energy in kcal from the label")
        type("Name", "Protein bar")
        type("Energy", "400")
        saveButton().assertIsEnabled()

        type("Fat", "-5")
        says("May not be negative")
        saveButton().assertIsNotEnabled()
        type("Fat", "lots")
        says("Not a number")
        type("Fat", "15")
        saveButton().assertIsEnabled()

        compose.onNodeWithText("Add a portion").performScrollTo().performClick()
        says("Needed: a name for the portion")
        says("Needed: its size in g")
        saveButton().assertIsNotEnabled()
        type("Name", "g", index = 1)
        says("“g” is a unit already: give the portion another name")
        type("Name", "bar", index = 1)
        type("Size", "0")
        says("Must be more than 0")
        type("Size", "45")
        saveButton().assertIsEnabled()
        assertEquals(0, compose.onAllNodes(hasText("Needed", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun theKeyboardsNextGoesFromTheSaltIntoThePortionsAndThroughThem() {
        newProduct()
        // Without a portion the salt is the last field: Done.
        assertEquals(ImeAction.Done, field("Salt").fetchSemanticsNode().config[SemanticsProperties.ImeAction])
        compose.onNodeWithText("Add a portion").performScrollTo().performClick()
        compose.onNodeWithText("Add a portion").performScrollTo().performClick()
        assertEquals(ImeAction.Next, field("Salt").fetchSemanticsNode().config[SemanticsProperties.ImeAction])

        field("Salt").performScrollTo().performTextReplacement("0,5")
        field("Salt").performImeAction()
        field("Name", index = 1).assertIsFocused()
        field("Name", index = 1).performImeAction()
        field("Size", index = 0).assertIsFocused()
        field("Size", index = 0).performImeAction()
        field("Name", index = 2).assertIsFocused()
        field("Name", index = 2).performImeAction()
        field("Size", index = 1).assertIsFocused()
        assertEquals(ImeAction.Done, field("Size", index = 1).fetchSemanticsNode().config[SemanticsProperties.ImeAction])
    }

    @Test
    fun removingAPortionAsksFirstAndKeepingItPutsItBack() {
        val bar = runBlocking {
            api.createIngredient(IngredientInput("Protein bar", label = barLabel, portions = listOf(Portion("bar", grams = 45.0), Portion("half", grams = 22.5))))
        }
        show(bar)
        waitFor("Edit product")
        compose.onNodeWithContentDescription("Remove the portion bar").performScrollTo().performClick()
        saveButton().performClick()
        waitFor("Remove “bar”?")
        compose.onNodeWithText("Recipes with a line in “bar” will no longer count that line, until a portion of that name is added again.").assertExists()
        compose.onNodeWithText("Keep it").performClick()
        waitFor("Edit product")
        assertEquals(listOf("half", "bar"), compose.onAllNodes(hasText("Name") and hasSetTextAction()).fetchSemanticsNodes().drop(1).map { it.config[SemanticsProperties.EditableText].text })
        assertTrue(backend.changes.none { it.startsWith("PUT /api/ingredients/${bar.id} ") }, "nothing saved")

        compose.onNodeWithContentDescription("Remove the portion bar").performScrollTo().performClick()
        saveButton().performClick()
        waitFor("Remove and save")
        compose.onNodeWithText("Remove and save").performClick()
        waitUntilSaved()
        assertEquals(listOf(Portion("half", grams = 22.5)), sent("PUT", "/api/ingredients/${bar.id}").portions)
    }

    @Test
    fun aRowInAPortionThatIsGoneSaysSoAndItsMenuDoesNotOfferIt() {
        val recipe = runBlocking {
            val bar = api.createIngredient(IngredientInput("Protein bar", label = barLabel, portions = listOf(Portion("bar", grams = 45.0), Portion("half", grams = 22.5))))
            val made = api.createRecipe(RecipeInput("Snack", 1, lines = listOf(RecipeLineInput(2.0, "bar", "Protein bar", bar.id))))
            api.updateIngredient(bar.id, IngredientInput("Protein bar", label = barLabel, portions = listOf(Portion("half", grams = 22.5))))
            made.summary.id
        }
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, recipe, onDone = {}, onCancel = {}) }
        }
        waitFor("Snack")
        compose.onNodeWithText("Protein bar · the portion bar is gone, not counted", substring = true, useUnmergedTree = true).assertExists()
        // The row's dialog offers the portions the product has now.
        compose.onNode(hasText("2 bar Protein bar") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("bar") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasText("half") and hasAnyAncestor(isPopup())).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("bar") and hasAnyAncestor(isPopup())).assertCountEquals(0)
    }

    @Test
    fun aProductIsChangedInItsFormAndKeepsWhatTheFormDoesNotShow() {
        val bar = runBlocking {
            api.createIngredient(IngredientInput("Protein bar", gramsPerPiece = 45.0, isStaple = true, label = null, portions = listOf(Portion("bar", grams = 45.0))))
        }
        show(bar)
        waitFor("Edit product")
        type("Size", "50")
        compose.onNodeWithContentDescription("In g; tap for the other").performScrollTo().performClick()
        compose.onNodeWithText("100 ml").performScrollTo().performClick()
        type("Energy", "60,5")
        compose.onNodeWithText("Save").performClick()
        waitUntilSaved()

        val changed = sent("PUT", "/api/ingredients/${bar.id}")
        assertEquals(listOf(Portion("bar", ml = 50.0)), changed.portions)
        assertEquals(FoodBasis.PER_100_ML to 60.5, changed.label!!.basis to changed.label!!.per100.kcal)
        assertEquals(45.0 to true, changed.gramsPerPiece to changed.isStaple, "kept as it was")
    }
}
