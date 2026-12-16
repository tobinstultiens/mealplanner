package dev.tobins.mealplanner.app.recipes

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Writing a recipe as typed lines (issues 342 and 534) on the fake server, which saves recipes, looks lines up and links
 * words to foods as the server does: the line field, the sheet "Which food is …?", a row's dialog, the footer's numbers,
 * pasting lines, groups and tags, and editing a recipe taken from the cooking site.
 *
 * The screen is Robolectric's own, and what is tapped is scrolled to first: on a window much taller than a phone a
 * dialog with a text field never lets Compose get idle under Robolectric (seen at 2600 dp), whatever the screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RecipeEditorScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true)
    private val api = ApiClient(backend.settings)
    private var saved: Long? = null

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun showEditor(recipeId: Long?) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, recipeId, onDone = { saved = it }, onCancel = {}) }
    }

    private fun waitFor(text: String, substring: Boolean = false) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** The button that removes a row, which each row has: "Remove …", not the tags' "Remove the tag …". */
    private val removeRow = SemanticsMatcher("removes a row") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Remove ") && !it.startsWith("Remove the tag") }
    }

    private fun rows() = compose.onAllNodes(removeRow)

    private fun waitForRows(count: Int) = compose.waitUntil(timeoutMillis = 10_000) { rows().fetchSemanticsNodes().size == count }

    private val lineField get() = compose.onNode(hasContentDescription("Add an ingredient") and hasSetTextAction())

    /** Types [line] in the field under the rows and adds it, and waits for its row. */
    private fun addLine(line: String) {
        val before = rows().fetchSemanticsNodes().size
        lineField.performScrollTo().performTextReplacement(line)
        // The first "Add" is the line's; the second the tags'.
        compose.onAllNodes(hasText("Add") and hasClickAction())[0].performScrollTo().performClick()
        waitForRows(before + 1)
    }

    private fun name(title: String) = compose.onNodeWithText("Name").performTextInput(title)

    /** Opens the row that reads [typed]. */
    private fun open(typed: String) = compose.onNode(hasText(typed) and hasClickAction()).performScrollTo().performClick()

    private val inDialog = hasAnyAncestor(isDialog())

    /** Types [text] in the field of the open dialog labelled [label]. */
    private fun typeInDialog(label: String, text: String) = compose.onNode(hasText(label) and hasSetTextAction() and inDialog).performTextReplacement(text)

    private fun save() {
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { saved != null }
    }

    /** The body of the last [method] of [path], as the app sent it. */
    private fun sent(method: String, path: String): RecipeInput =
        Json.decodeFromString(backend.changes.last { it.startsWith("$method $path ") }.removePrefix("$method $path "))

    /** What the footer says a serving has: `540 kcal a serving`. */
    private fun perServing(): String =
        compose.onNode(hasText("kcal a serving", substring = true), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { it.text }

    /** A counted row (issue 638): the food it counts as, its amount as typed and, when given, the kcal it adds. */
    private fun counted(food: String, amount: String, kcal: Int? = null) =
        hasText(food) and hasText(amount) and hasClickAction() and (kcal?.let { hasText("$it kcal") } ?: SemanticsMatcher("any kcal") { true })

    private fun waitForRow(food: String, amount: String, kcal: Int? = null) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(counted(food, amount, kcal)).fetchSemanticsNodes().isNotEmpty() }

    /** Opens the counted row of [food]. */
    private fun openCounted(food: String) = compose.onNode(hasText(food) and hasClickAction()).performScrollTo().performClick()

    private fun note(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true)

    /** Waits for the sheet that chooses the food of [word]. */
    private fun waitForSheet(word: String) = waitFor("Which food is “$word”?")

    @Test
    fun aRecipeOfThreeTypedLinesIsSavedWithTheNumbersItsFooterShowed() {
        showEditor(null)
        waitFor("Name")
        name("Coconut chicken")
        note("None yet").assertExists()
        note("No ingredients yet").assertExists()
        compose.onNodeWithContentDescription("One serving more").performClick()
        compose.onNodeWithContentDescription("One serving more").performClick()
        addLine("700 g kipdijfilet")
        addLine("400 ml kokosmelk")
        addLine("300 g spinazie")
        compose.onNode(counted("Chicken thigh fillet", "700 g", 1260)).assertExists()
        note("3 foods · ").assertExists()
        val shown = perServing()
        save()

        val input = sent("POST", "/api/recipes")
        assertEquals(3, input.servings)
        assertEquals(listOf(Triple(700.0, "g", "kipdijfilet"), Triple(400.0, "ml", "kokosmelk"), Triple(300.0, "g", "spinazie")), input.lines!!.map { Triple(it.amount, it.unit, it.text) })
        val nutrition = runBlocking { api.recipe(saved!!) }.summary.nutrition!!
        assertEquals("${nutrition.perServing.kcal!!.roundToLong()} kcal a serving", shown, "the footer showed what the saved recipe has")
    }

    @Test
    fun aRowWhoseFoodIsUnknownIsChosenInTheSheetAndTheNextLineWithThatWordKnowsIt() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")
        addLine("150 g rijst")
        note("Not counted yet: choose the food").assertExists()
        note("1 of 2 counted").assertExists()
        note("1 line is not counted yet").assertExists()

        open("150 g rijst")
        waitForSheet("rijst")
        val rice = hasText("Rice white raw") and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(rice).fetchSemanticsNodes().isNotEmpty() }
        // What it would count in the row.
        note("150 g · 525 kcal").assertExists()
        compose.onNode(rice).performScrollTo().performClick()
        waitForRow("Rice white raw", "150 g", 525)
        note("2 foods · ").assertExists()
        val linked = Json.decodeFromString<MappingRequest>(backend.changes.last { it.startsWith("PUT /api/mappings ") }.removePrefix("PUT /api/mappings "))
        assertEquals(MappingRequest("rijst", nevoCode = 500, name = "Rice white raw"), linked)

        addLine("100 g rijst")
        waitForRow("Rice white raw", "100 g", 350)
        save()
        assertTrue(sent("POST", "/api/recipes").lines!!.all { it.ingredientId != null }, "no unlinked line")
    }

    @Test
    fun aRowLeftOutOfTheNumbersStaysInTheRecipeAndCountsAsWritten() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")
        addLine("1 tl ras el hanout")
        note("1 line is not counted yet").assertExists()

        open("1 tsp ras el hanout")
        waitForSheet("ras el hanout")
        compose.onNodeWithText("Leave it out of the numbers").performScrollTo().performClick()
        waitFor("Ras el hanout · not counted (negligible)", substring = true)
        note("2 foods · ").assertExists()
        note("1 line is not counted yet").assertDoesNotExist()
        assertTrue(backend.changes.any { it.startsWith("POST /api/ingredients ") && "\"negligible\":true" in it })
        save()

        assertEquals(RecipeLineInput(1.0, "tsp", "ras el hanout", backend.catalogue.single { it.name == "Ras el hanout" }.id), sent("POST", "/api/recipes").lines!![1])
    }

    @Test
    fun aPastedRowLeftAsTextIsSavedAndSaidToBeNotCounted() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        paste("200 g kipdijfilet\n2 el olijfolie\n1 tl ras el hanout")
        compose.onNode(counted("Olive oil", "2 tbsp")).assertExists()
        note("Not counted yet: choose the food").assertExists()
        save()

        assertEquals(RecipeLineInput(1.0, "tsp", "ras el hanout"), sent("POST", "/api/recipes").lines!![2])
        assertEquals(listOf("ras el hanout"), runBlocking { api.recipe(saved!!) }.summary.nutrition!!.uncounted)
    }

    @Test
    fun aSheetCancelledLinksNothingAndMakesNothing() {
        showEditor(null)
        waitFor("Name")
        addLine("150 g rijst")
        open("150 g rijst")
        waitForSheet("rijst")
        // The sheet sits at the bottom of the window: what the search finds makes it taller and moves "Cancel" up, so a tap
        // before the answer lands where "Cancel" was.
        waitFor("Rice white raw")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Which food is “rijst”?").fetchSemanticsNodes().isEmpty() }

        note("Not counted yet: choose the food").assertExists()
        assertFalse(backend.changes.any { it.startsWith("PUT /api/mappings") || it.startsWith("POST /api/ingredients") })
    }

    @Test
    fun aCountedRowIsChangedInItsDialogAndRemovedWithItsCross() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")
        addLine("2 el olijfolie")
        val before = perServing()

        openCounted("Chicken thigh fillet")
        typeInDialog("Amount", "300")
        compose.onNode(hasText("Save") and inDialog).performClick()
        waitForRow("Chicken thigh fillet", "300 g", 540)
        assertTrue(perServing() != before, "the footer follows the change")

        compose.onNodeWithContentDescription("Remove 2 tbsp olijfolie").performClick()
        waitForRows(1)
        assertEquals("540 kcal a serving", perServing())
    }

    /** Review of #544: the amount and the unit of an open dialog are kept over a re-created activity, as its text is. */
    @Test
    fun anAmountTypedInARowsDialogSurvivesARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")

        openCounted("Chicken thigh fillet")
        typeInDialog("Amount", "300")
        restoration.emulateSavedInstanceStateRestore()

        compose.onNode(hasText("Amount") and hasSetTextAction() and inDialog).assert(hasText("300"))
        compose.onNode(hasText("Save") and inDialog).performClick()
        waitForRow("Chicken thigh fillet", "300 g", 540)
    }

    @Test
    fun aFoodPickedInARowsDialogAndThenCancelledIsNoIngredientOfTheAccount() {
        showEditor(null)
        waitFor("Name")
        addLine("150 g kipdijfilet")
        val before = runBlocking { api.ingredients() }

        openCounted("Chicken thigh fillet")
        compose.onNode(hasText("Add an ingredient") and hasSetTextAction() and inDialog).performTextReplacement("rijst")
        val food = hasText("Rice white raw", substring = true) and inDialog and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(food).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(food).performScrollTo().performClick()
        waitFor("Food: Rice white raw")
        compose.onNode(hasText("Cancel") and inDialog).performClick()

        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inDialog).fetchSemanticsNodes().isEmpty() }
        compose.onNode(counted("Chicken thigh fillet", "150 g")).assertExists()
        assertEquals(before, runBlocking { api.ingredients() })
        assertFalse(backend.changes.any { it.startsWith("POST /api/ingredients") })
    }

    private fun paste(lines: String) {
        compose.onNodeWithText("Paste lines").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and inDialog).performTextReplacement(lines)
        val before = rows().fetchSemanticsNodes().size
        compose.onNodeWithText("Add as rows").performClick()
        waitForRows(before + lines.lines().count { it.trim('|', ' ').isNotEmpty() })
    }

    /** The taken stew as the editor saves it unchanged: each line, tag, the steps and slots as they were read. */
    private fun asRead(recipe: RecipeDetail) = RecipeInput(
        recipe.summary.title, recipe.summary.servings!!, instructions = recipe.instructions, tags = recipe.summary.tags,
        mealSlots = recipe.summary.mealSlots,
        lines = recipe.ingredients.map { RecipeLineInput(it.line.amount, it.line.unit, it.line.item, it.line.ingredientId, it.line.group) },
        minutes = recipe.summary.minutes ?: 0,
    )

    /** The editor of recipe [id], and once it is saved the recipe's page, as the app opens one after the other. */
    private fun editThenOpen(id: Long) = compose.setContent {
        var editing by remember { mutableStateOf(true) }
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            if (editing) RecipeEditorScreen(api, id, onDone = { saved = it; editing = false }, onCancel = {})
            else RecipePageScreen(api, id, null, onBack = {}, onEdit = {}, onOpen = {}, onDeleted = {})
        }
    }

    @Test
    fun aTakenRecipeOpensInTheEditorWithItsGroupsTagsAndTheRowThatIsNotCounted() {
        editThenOpen(4)
        waitForRows(6)
        compose.onNodeWithText("Edit recipe").assertExists()
        compose.onNodeWithText("Stew").assertExists()
        compose.onNodeWithText("To serve").assertExists()
        compose.onNodeWithText("meal prep").assertExists()
        compose.onNode(counted("Chicken thigh fillet", "700 g", 1260)).assertExists()
        compose.onNode(counted("Lemon", "1")).assertExists()
        note("1 bunch coriander").assertExists()
        note("5 of 6 counted · ").assertExists()
        note("1 line is not counted yet").assertExists()
    }

    @Test
    fun aTakenRecipeWithOneAmountChangedKeepsAllElseAndCountsAsChangedInTheApp() {
        val before = runBlocking { api.recipe(4) }
        editThenOpen(4)
        waitForRows(6)
        openCounted("Chicken thigh fillet")
        typeInDialog("Amount", "800")
        compose.onNode(hasText("Save") and inDialog).performClick()
        waitForRow("Chicken thigh fillet", "800 g", 1440)
        save()

        val expected = asRead(before).let { it.copy(lines = listOf(it.lines!![0].copy(amount = 800.0, ingredientId = 1)) + it.lines!!.drop(1)) }
        assertEquals(expected, sent("PUT", "/api/recipes/4").copy(ingredients = ""))

        // Changed in the app, it has no bank to go back to: "Delete" on its page deletes it (issue 535).
        waitFor("Ingredients for", substring = true)
        assertTrue(runBlocking { api.recipe(4) }.summary.edited)
    }

    @Test
    fun aTakenRecipeOpenedAndSavedAsItWasKeepsItsGroupsAndTagsAndCanStillGoBackToTheBank() {
        val before = runBlocking { api.recipe(4) }
        editThenOpen(4)
        waitForRows(6)
        save()
        val sent = sent("PUT", "/api/recipes/4")
        assertEquals(asRead(before), sent.copy(ingredients = ""))
        assertEquals(listOf("Stew", "To serve"), sent.lines!!.mapNotNull { it.group }.distinct())
        assertTrue(sent.tags.isNotEmpty())

        // Not changed, "Delete" on its page puts it back in the bank (issue 535).
        waitFor("Ingredients for", substring = true)
        assertFalse(runBlocking { api.recipe(4) }.summary.edited)
    }

    /** Issue 344: the editor shows 1 for a recipe with no servings, and saving that unchanged is no change, as on the server. */
    @Test
    fun aTakenRecipeWithoutServingsOpenedAndSavedAsItWasCanStillGoBackToTheBank() {
        backend.withoutServings(4)
        editThenOpen(4)
        waitForRows(6)
        save()
        assertEquals(1, sent("PUT", "/api/recipes/4").servings)
        assertNull(runBlocking { api.recipe(4) }.summary.servings)

        waitFor("Ingredients for", substring = true)
        assertFalse(runBlocking { api.recipe(4) }.summary.edited)
    }

    @Test
    fun anEmptyPastedLineIsLeftOutAndTheOthersAreLookedUp() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        paste("200 g kipdijfilet\n| |\n2 el olijfolie")
        compose.onNode(counted("Chicken thigh fillet", "200 g", 360)).assertExists()
        compose.onNode(counted("Olive oil", "2 tbsp")).assertExists()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun tagsAndGroupsAreSetInTheEditor() {
        showEditor(null)
        waitFor("Name")
        name("Eggs on spinach")
        compose.onNode(hasText("Add a tag") and hasSetTextAction()).performScrollTo().performTextInput("quick")
        compose.onNode(hasText("Add a tag") and hasSetTextAction()).performImeAction()
        compose.onNodeWithText("New group").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and inDialog).performTextReplacement("Eggs")
        compose.onNode(hasText("Save") and inDialog).performClick()
        addLine("1 egg")
        save()

        val input = sent("POST", "/api/recipes")
        assertEquals(listOf("quick"), input.tags)
        assertEquals(RecipeLineInput(1.0, PIECE, "egg", 12, "Eggs"), input.lines!!.single())
        assertEquals("POST /api/recipes", backend.changes.last().substringBefore(" {"), "the recipe only")
    }

    @Test
    fun aGroupRemovedInItsDialogKeepsItsIngredientsWithoutAGroupAndNewGroupHasNothingToRemove() {
        val before = runBlocking { api.recipe(4) }
        editThenOpen(4)
        waitForRows(6)
        compose.onNodeWithContentDescription("Edit the group To serve").performScrollTo().performClick()
        compose.onNode(hasText("Group To serve") and inDialog).assertExists()
        compose.onNode(hasText("Remove group") and inDialog).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inDialog).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Edit the group To serve").assertDoesNotExist()
        waitForRows(6)

        compose.onNodeWithText("New group").performScrollTo().performClick()
        compose.onNode(hasText("Save") and inDialog).assertExists()
        compose.onNode(hasText("Remove group") and inDialog).assertDoesNotExist()
        compose.onNode(hasText("Cancel") and inDialog).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inDialog).fetchSemanticsNodes().isEmpty() }
        save()

        val lines = sent("PUT", "/api/recipes/4").lines!!
        assertEquals(listOf("Stew"), lines.mapNotNull { it.group }.distinct())
        assertEquals(before.ingredients.size, lines.size)
        assertEquals(before.ingredients.map { it.line.item }.toSet(), lines.map { it.text }.toSet())
    }

    /** Whether [node] lies wholly within the part of the editor's scrolling column that shows. */
    private fun whollyShown(node: SemanticsNodeInteraction): Boolean {
        val shown = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val bounds = node.fetchSemanticsNode().boundsInRoot
        return bounds.top >= shown.top && bounds.bottom <= shown.bottom
    }

    /**
     * On a phone's screen, lines typed one after the other with the keyboard's Done: the field keeps the focus for the next
     * and stays wholly in view as the rows above it grow, without scrolling by hand. The keyboard is not drawn here; on a
     * phone the scrolling column ends above it ([KeyboardMakesRoom], `imePadding`), so the same holds above the keyboard.
     */
    @Test
    fun theLineFieldKeepsTheFocusAndStaysInViewAsLinesAreAdded() {
        showEditor(null)
        waitFor("Name")
        lineField.performClick()
        for ((index, line) in listOf("700 g kipdijfilet", "400 ml kokosmelk", "300 g spinazie", "2 el olijfolie", "1 egg").withIndex()) {
            lineField.performTextReplacement(line)
            lineField.performImeAction()
            waitForRows(index + 1)
            compose.waitForIdle()
            lineField.assertIsFocused()
            assertTrue(whollyShown(lineField), "the field after $line")
        }
    }

    @Test
    fun theServingsGoNoLowerThanOne() {
        showEditor(null)
        waitFor("Name")
        compose.onNodeWithContentDescription("One serving fewer").assertIsNotEnabled()
        note("Serves").assertExists()
        compose.onNodeWithContentDescription("One serving more").performClick()
        compose.onNodeWithContentDescription("One serving fewer").performClick()
        compose.onNodeWithContentDescription("One serving fewer").assertIsNotEnabled()
        addLine("200 g kipdijfilet")
        note("360 kcal a serving").assertExists()
    }

    /** The calories the numbers card shows large: exactly [kcal], as no other text of the editor is a bare number. */
    private fun cardShows(kcal: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(kcal, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** Issue 638: the card shows one serving, the whole recipe after one press, and follows the servings at once. */
    @Test
    fun wholeRecipeShowsTheWholeRecipesNumbersAndOneMoreServingChangesTheCard() {
        showEditor(null)
        waitFor("Name")
        compose.onNodeWithContentDescription("One serving more").performScrollTo().performClick()
        addLine("200 g kipdijfilet")
        // 200 g of chicken thigh is 360 kcal and 36 g protein: 180 kcal and 18 g a serving of two.
        cardShows("180")
        note("18 g").assertExists()
        compose.onNode(hasText("One serving") and hasClickAction()).assertIsSelected()

        compose.onNode(hasText("Whole recipe") and hasClickAction()).performScrollTo().performClick()
        cardShows("360")
        note("36 g").assertExists()
        compose.onNode(hasText("Whole recipe") and hasClickAction()).assertIsSelected()
        note("180 kcal a serving").assertExists()

        // One more serving: the pan is the same, a serving is a third of it.
        compose.onNodeWithContentDescription("One serving more").performScrollTo().performClick()
        cardShows("360")
        note("120 kcal a serving").assertExists()
        compose.onNode(hasText("One serving") and hasClickAction()).performScrollTo().performClick()
        cardShows("120")
        note("12 g").assertExists()
        note("100% of it").assertExists()
    }

    /** What the card shows, one serving or the whole recipe, is kept when the phone is turned. */
    @Test
    fun wholeRecipeChosenSurvivesARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        compose.onNodeWithContentDescription("One serving more").performScrollTo().performClick()
        addLine("200 g kipdijfilet")
        compose.onNode(hasText("Whole recipe") and hasClickAction()).performScrollTo().performClick()
        cardShows("360")

        restoration.emulateSavedInstanceStateRestore()

        waitFor("Whole recipe")
        compose.onNode(hasText("Whole recipe") and hasClickAction()).assertIsSelected()
        cardShows("360")
    }
}
