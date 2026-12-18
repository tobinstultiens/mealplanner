package dev.tobins.mealplanner.app.recipes

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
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
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.ScanResult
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
 * Writing a recipe (issues 342, 534 and 639) on the fake server, which saves recipes, looks lines up and links words to
 * foods as the server does: the search and amount sheets of "Add ingredient", the sheet "Which food is …?", a row's dialog,
 * the footer's numbers, pasting lines, groups and tags, and editing a recipe taken from the cooking site.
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

    private fun rows() = compose.onAllNodes(hasTestTag(INGREDIENT_ROW))

    private fun waitForRows(count: Int) = compose.waitUntil(timeoutMillis = 10_000) { rows().fetchSemanticsNodes().size == count }

    /** What a sheet of adding an ingredient holds: it is a pane of its own. */
    private val inSheet = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))

    private val searchField get() = compose.onNode(hasContentDescription("Search a food, or type an amount and a food") and hasSetTextAction())

    /** The search that "Another food" opens: it takes a food's name only. */
    private val anotherFoodField get() = compose.onNode(hasContentDescription("Search for the food") and hasSetTextAction())

    /** Opens the search sheet with "Add ingredient". */
    private fun openSearch() {
        compose.onNode(hasText("Add ingredient") and hasClickAction()).performScrollTo().performClick()
        waitFor("Add an ingredient")
    }

    /** Waits for [matcher] in the open sheet. */
    private fun waitInSheet(matcher: SemanticsMatcher) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(matcher and inSheet).fetchSemanticsNodes().isNotEmpty() }

    /** Types [line], an amount and a food, into the search and adds it with the one-press row's "Add", and waits for its row. */
    private fun addLine(line: String) {
        val before = rows().fetchSemanticsNodes().size
        openSearch()
        searchField.performTextReplacement(line)
        val add = hasText("Add") and hasClickAction()
        waitInSheet(add)
        compose.onNode(add and inSheet).performClick()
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
        // The ingredients' heading and the steps'.
        compose.onAllNodesWithText("None yet", useUnmergedTree = true).assertCountEquals(2)
        note("0 steps · no time set").assertExists()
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
        // A word the account never linked, pasted as text: searched, it would be a food of the food table at once.
        paste("200 g kipdijfilet\n150 g rijst")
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
        paste("200 g kipdijfilet\n1 tl ras el hanout")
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
        paste("150 g rijst")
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

    /** Types [amount] into the open amount sheet's box. */
    private fun typeAmount(amount: String) =
        compose.onNode(hasContentDescription("Amount in", substring = true) and hasSetTextAction() and inSheet).performTextReplacement(amount)

    /** Issue 639: a counted row opens its amount sheet, which changes its amount and removes it; it has no cross of its own. */
    @Test
    fun aCountedRowIsChangedAndRemovedInItsAmountSheet() {
        showEditor(null)
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")
        addLine("2 el olijfolie")
        val before = perServing()
        compose.onNodeWithContentDescription("Remove 2 tbsp olijfolie").assertDoesNotExist()

        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        compose.onNode(hasText("Remove from the recipe") and inSheet).assertExists()
        typeAmount("300")
        // What it adds and what one serving becomes follow the amount before it is changed.
        waitInSheet(hasText("540 kcal · 54 g protein"))
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        waitForRow("Chicken thigh fillet", "300 g", 540)
        assertTrue(perServing() != before, "the footer follows the change")

        // The oil opens in its own unit, and is removed from there.
        openCounted("Olive oil")
        waitInSheet(hasText("tbsp", substring = true))
        compose.onNode(hasText("Remove from the recipe") and inSheet).performScrollTo().performClick()
        waitForRows(1)
        assertEquals("540 kcal a serving", perServing())
    }

    /**
     * Issue 640: a camera that reads [barcode] as soon as it reads, and allows itself; null reads nothing. Its question is
     * counted, so that a turn of the phone can be seen not to ask it again.
     */
    private class PackScanner(private val barcode: String?) : BarcodeScanner {
        var asked = 0
        override var onResult: ((ScanResult) -> Unit)? = null
        override val cameraAllowed = true

        override fun scan() = Unit

        override fun openSettings() = Unit

        override fun askCamera(onAnswer: (Boolean) -> Unit) {
            asked++
            onAnswer(true)
        }

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
            LaunchedEffect(reading) { if (reading && barcode != null) onRead(barcode) }
        }
    }

    private fun showScanning(scanner: BarcodeScanner?) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}, scanner = scanner) }
    }

    /** The search sheet's square button, beside its field. */
    private val scanButton = hasContentDescription("Scan a barcode") and hasClickAction()

    @Test
    fun aPackOfAnOwnFoodScannedFromTheSearchOpensItsAmountSheetAndIsAddedWithTheAmountSet() {
        showScanning(PackScanner(FakeBackend.SCANNED_BAR))
        waitFor("Name")
        name("Bowl")
        openSearch()
        compose.onNode(scanButton and inSheet).assertExists()
        compose.onNode(scanButton).performClick()

        waitInSheet(hasText("Add to the recipe"))
        compose.onNode(hasText("Protein bar chocolate") and inSheet).assertExists()
        assertEquals(0, rows().fetchSemanticsNodes().size, "nothing is added before Add to the recipe")
        typeAmount("90")
        compose.onNode(hasText("Add to the recipe") and inSheet).performScrollTo().performClick()
        waitForRow("Protein bar chocolate", "90 g", 342)
    }

    @Test
    fun withoutACameraTheBarcodeIsTypedAndAStoresProductBecomesAFoodOfTheAccountOnlyWhenItIsAdded() {
        showScanning(scanner = null)
        waitFor("Name")
        name("Bowl")
        openSearch()
        compose.onNode(scanButton).performClick()
        waitFor("The camera could not be opened", substring = true)
        compose.onNode(hasText("Type the number instead") and hasClickAction()).performClick()
        compose.onNode(hasSetTextAction() and inDialog).performTextInput("8712800035626")
        compose.onNode(hasText("Look up") and hasClickAction()).performClick()

        waitInSheet(hasText("Add to the recipe"))
        compose.onNode(hasText("Optimel Drinkyoghurt framboos") and inSheet).assertExists()
        compose.onNode(hasText("AH", substring = true) and inSheet).assertExists()
        assertFalse(backend.changes.any { it.startsWith("POST /api/ingredients") }, "the scan alone saves nothing")
        compose.onNode(hasText("Add to the recipe") and inSheet).performScrollTo().performClick()
        waitForRows(1)
        val made = backend.changes.single { it.startsWith("POST /api/ingredients") }
        assertTrue("\"barcode\":\"8712800035626\"" in made, made)
    }

    @Test
    fun aBarcodeNobodyKnowsIsSaidInTheSearchWithNewProductAndAddsNothing() {
        showScanning(PackScanner("8712345678913"))
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("beans")
        compose.onNode(scanButton).performClick()

        waitFor("is not one of your foods", substring = true)
        searchField.assert(hasText("beans"))
        compose.onNode(hasText("New product “beans”") and hasClickAction() and inSheet).assertExists()
        assertEquals(0, rows().fetchSemanticsNodes().size)
    }

    /**
     * Issue 682: a word typed in the search, "Compare" in its band, a product of the comparison and "Use in the recipe": the
     * amount sheet of that product opens in the amount typed, and only "Add to the recipe" saves it as one of the account's
     * foods. Back from the comparison is the search with its word.
     */
    @Test
    fun aProductChosenInTheComparisonOpensItsAmountSheetAndIsSavedOnlyWhenItIsAdded() {
        showEditor(null)
        waitFor("Name")
        name("Wraps")
        openSearch()
        searchField.performTextReplacement("120 g tortilla wraps")
        waitInSheet(hasText("Compare at AH and Jumbo"))
        compose.onNode(hasText("What the stores sell under “tortilla wraps”", substring = true) and inSheet).assertExists()
        compose.onNode(hasText("Compare") and hasClickAction() and inSheet).performScrollTo().performClick()

        waitFor("AH Protein wraps")
        compose.onNode(hasSetTextAction()).assert(hasText("tortilla wraps"))
        compose.onNodeWithContentDescription("Back").performClick()
        waitInSheet(hasText("Compare at AH and Jumbo"))
        searchField.assert(hasText("120 g tortilla wraps"))

        compose.onNode(hasText("Compare") and hasClickAction() and inSheet).performScrollTo().performClick()
        waitFor("AH Protein wraps")
        // Jumbo's answer, still to come, would order the list again under the tap (issue 728).
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNodeWithText("AH Protein wraps").performScrollTo().performClick()
        waitFor("Use in the recipe")
        compose.onNode(hasText("Use in the recipe") and hasClickAction()).performScrollTo().performClick()

        waitInSheet(hasText("Add to the recipe"))
        compose.onNode(hasText("AH Protein wraps") and inSheet).assertExists()
        assertFalse(backend.changes.any { it.startsWith("POST /api/ingredients") }, "nothing is saved before Add to the recipe")
        compose.onNode(hasText("Add to the recipe") and inSheet).performScrollTo().performClick()
        // 120 g of 262 kcal per 100 g.
        waitForRow("AH Protein wraps", "120 g", 314)
        val made = backend.changes.single { it.startsWith("POST /api/ingredients") }
        assertTrue("\"source\":\"ah:441215\"" in made, made)
    }

    /** Saves the product form open in the editor, with the energy its label needs. */
    private fun saveProduct() {
        compose.onNodeWithText("Energy").performScrollTo().performTextInput("400")
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
    }

    @Test
    fun aProductMadeAfterABarcodeNobodyKnowsIsSavedWithItAndTheSameBarcodeThenOpensItsAmountSheet() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}, scanner = PackScanner("8712345678913"))
            }
        }
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("Fancy beans")
        compose.onNode(scanButton).performClick()
        waitFor("is not one of your foods", substring = true)
        compose.onNode(hasText("New product “Fancy beans”") and hasClickAction() and inSheet).performClick()
        waitFor("Values per")

        // The form is turned over before it is saved: the barcode is not lost.
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Values per")
        saveProduct()
        waitInSheet(hasText("Add to the recipe"))
        val made = backend.changes.single { it.startsWith("POST /api/ingredients") }
        assertTrue("\"barcode\":\"8712345678913\"" in made, made)

        compose.onNode(hasText("Cancel") and hasClickAction() and inSheet).performScrollTo().performClick()
        compose.onAllNodes(inSheet).assertCountEquals(0)
        openSearch()
        compose.onNode(scanButton).performClick()
        waitInSheet(hasText("Add to the recipe"))
        compose.onNode(hasText("Fancy beans") and inSheet).assertExists()
    }

    @Test
    fun aProductMadeAfterAWordThatFoundNothingIsSavedWithoutABarcode() {
        showScanning(PackScanner("8712345678913"))
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("zzyzx")
        waitInSheet(hasText("No food under that word. Scan its pack, or add it as a new food."))
        compose.onNode(hasText("New product “zzyzx”") and inSheet).performClick()
        waitFor("Values per")
        saveProduct()
        waitInSheet(hasText("Add to the recipe"))
        assertFalse("barcode" in backend.changes.single { it.startsWith("POST /api/ingredients") })
    }

    @Test
    fun theCameraOpenFromTheSearchAndTheWordTypedSurviveATurnedPhoneAndCloseGoesBackToTheSearch() {
        val scanner = PackScanner(null)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}, scanner = scanner) }
        }
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("beans")
        compose.onNode(scanButton).performClick()
        waitFor("Hold the barcode inside the frame")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Hold the barcode inside the frame")
        compose.onNodeWithContentDescription("Close the scanner").performClick()
        waitFor("Add an ingredient")
        searchField.assert(hasText("beans"))
    }

    /** An amount typed in an open amount sheet is kept over a re-created activity, as an open sheet is. */
    @Test
    fun anAmountTypedInARowsSheetSurvivesARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")

        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        typeAmount("300")
        restoration.emulateSavedInstanceStateRestore()

        waitInSheet(hasText("Change the amount"))
        compose.onNode(hasContentDescription("Amount in", substring = true) and hasSetTextAction() and inSheet).assert(hasText("300"))
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        waitForRow("Chicken thigh fillet", "300 g", 540)
    }

    /** The field of the recipe's own words in a row's sheet (issue 657). */
    private val wordsField get() = compose.onNode(hasContentDescription("Written in the recipe as") and hasSetTextAction() and inSheet)

    /**
     * Issue 657: the recipe's own words typed in a row's sheet, kept half typed over a re-created activity, show under the
     * food's name once "Change the amount" is pressed and are what the recipe saves. A row named after its food has an empty
     * field, with the name as its hint; a row whose sheet is opened to add it has no such field.
     */
    @Test
    fun aRowsOwnWordsTypedInItsSheetShowUnderTheFoodsNameAndAreSaved() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        name("Bowl")
        addLine("200 g kipdijfilet")

        // Not while a food is added.
        openSearch()
        searchField.performTextReplacement("olijfolie")
        val oil = hasText("Olive oil") and hasClickAction()
        waitInSheet(oil)
        compose.onNode(oil and inSheet).performClick()
        waitInSheet(hasText("Add to the recipe"))
        compose.onAllNodes(hasContentDescription("Written in the recipe as")).assertCountEquals(0)
        compose.onNode(hasText("Cancel") and hasClickAction() and inSheet).performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inSheet).fetchSemanticsNodes().isEmpty() }

        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        wordsField.assert(hasText("kipdijfilet"))
        wordsField.performTextReplacement("thighs, diced")
        restoration.emulateSavedInstanceStateRestore()

        waitInSheet(hasText("Change the amount"))
        wordsField.assert(hasText("thighs, diced"))
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inSheet).fetchSemanticsNodes().isEmpty() }
        compose.onNode(counted("Chicken thigh fillet", "200 g", 360) and hasText("thighs, diced")).assertExists()

        // Emptied, it is named after its food again, and its field is empty with the name as its hint.
        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        wordsField.performTextReplacement("")
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inSheet).fetchSemanticsNodes().isEmpty() }
        compose.onAllNodes(hasText("thighs, diced")).assertCountEquals(0)
        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        wordsField.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        wordsField.performTextReplacement("thighs, diced")
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inSheet).fetchSemanticsNodes().isEmpty() }
        save()
        assertEquals(listOf("thighs, diced"), sent("POST", "/api/recipes").lines!!.map { it.text })
    }

    /**
     * "Another food" in a counted row's sheet: the search opens over it and is kept over a re-created activity; a food
     * chosen comes back to the same row's sheet with its amount, and "Change the amount" gives the row that food.
     */
    @Test
    fun aCountedRowIsGivenAnotherFoodFromItsSheetWithItsAmountKept() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        name("Bowl")
        addLine("300 g spinazie")
        openCounted("Spinach")
        waitInSheet(hasText("Change the amount"))
        compose.onNode(hasText("Another food") and hasClickAction() and inSheet).performScrollTo().performClick()
        anotherFoodField.performTextReplacement("kip")
        val chicken = hasText("Chicken thigh fillet") and hasClickAction()
        waitInSheet(chicken)
        restoration.emulateSavedInstanceStateRestore()

        waitInSheet(chicken)
        anotherFoodField.assert(hasText("kip"))
        compose.onNode(chicken and inSheet).performClick()
        // 300 g of chicken thigh: 540 kcal; the recipe changes only now.
        waitInSheet(hasText("540 kcal · 54 g protein"))
        waitForRow("Spinach", "300 g", 69)
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        waitForRow("Chicken thigh fillet", "300 g", 540)
        compose.onAllNodes(hasText("Spinach")).assertCountEquals(0)
    }

    /** Issue 650: "Add ingredient" hints at typing an amount and a food. */
    @Test
    fun theSearchOfAddIngredientHintsAtAnAmount() {
        showEditor(null)
        waitFor("Name")
        openSearch()
        compose.onNode(hasText("chicken, or 400 ml coconut milk") and inSheet).assertExists()
        searchField.assertExists()
    }

    /** Issue 650: "Another food" keeps the row's amount, so its search hints at a food's name only. */
    @Test
    fun theSearchOfAnotherFoodHintsAtANameOnly() {
        showEditor(null)
        waitFor("Name")
        addLine("300 g spinazie")
        openCounted("Spinach")
        waitInSheet(hasText("Change the amount"))
        compose.onNode(hasText("Another food") and hasClickAction() and inSheet).performScrollTo().performClick()
        anotherFoodField.assertExists()
        compose.onNode(hasText("chicken") and inSheet).assertExists()
        compose.onNode(hasText("chicken, or 400 ml coconut milk") and inSheet).assertDoesNotExist()
        searchField.assertDoesNotExist()
    }

    /** Issue 652: the buttons under the ingredients share a row, and at twice the font size go one under the other. */
    @Test
    fun theButtonsUnderTheIngredientsShareARowAndAtTwiceTheFontSizeStandOneUnderTheOther() {
        val scale = mutableStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalDensity provides Density(density.density, scale.value)) {
                RecipeEditorScreen(api, null, onDone = {}, onCancel = {})
            }
        }
        waitFor("Name")
        val add = hasText("Add ingredient") and hasClickAction()
        val paste = hasText("Paste a list") and hasClickAction()
        // Both are measured at one scroll position, with the lower one in view.
        fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).getUnclippedBoundsInRoot()

        compose.onNode(paste).performScrollTo()
        assertEquals(bounds(add).top, bounds(paste).top, "side by side")
        scale.value = 2f
        compose.waitForIdle()
        compose.onNode(paste).performScrollTo()
        val (addBox, pasteBox) = bounds(add) to bounds(paste)
        assertEquals(addBox.left, pasteBox.left, "one under the other")
        assertEquals(addBox.right, pasteBox.right, "as wide")
        assertTrue(pasteBox.top >= addBox.bottom)
    }

    /** A word typed in the search and the sheet open are kept over a re-created activity too. */
    @Test
    fun aWordTypedInTheSearchSurvivesARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, null, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("400 ml kokosmelk")
        waitInSheet(hasText("Coconut milk · 400 ml"))
        restoration.emulateSavedInstanceStateRestore()

        waitInSheet(hasText("Coconut milk · 400 ml"))
        searchField.assert(hasText("400 ml kokosmelk"))
    }

    /** A row that does not count as it is (a count of a food without a piece's weight) still opens its dialog, which has a cross. */
    @Test
    fun aFoodPickedInARowsDialogAndThenCancelledIsNoIngredientOfTheAccount() {
        showEditor(null)
        waitFor("Name")
        paste("2 spinazie")
        note("weight unknown").assertExists()
        compose.onNodeWithContentDescription("Remove 2 spinazie").assertExists()
        val before = runBlocking { api.ingredients() }

        open("2 spinazie")
        compose.onNode(hasText("Add an ingredient") and hasSetTextAction() and inDialog).performTextReplacement("rijst")
        val food = hasText("Rice white raw", substring = true) and inDialog and hasClickAction()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(food).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(food).performScrollTo().performClick()
        waitFor("Food: Rice white raw")
        compose.onNode(hasText("Cancel") and inDialog).performClick()

        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inDialog).fetchSemanticsNodes().isEmpty() }
        assertEquals(before, runBlocking { api.ingredients() })
        assertFalse(backend.changes.any { it.startsWith("POST /api/ingredients") })
    }

    private fun paste(lines: String) {
        compose.onNodeWithText("Paste a list").performScrollTo().performClick()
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

    /** Issue 649: a row moved to another group in its sheet stands under that group's heading, and each heading shows once. */
    @Test
    fun aRowMovedToAnotherGroupShowsUnderItsHeadingAndEachHeadingOnce() {
        editThenOpen(4)
        waitForRows(6)
        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        compose.onNode(hasContentDescription("Group: Stew. Move to another group") and inSheet).performScrollTo().performClick()
        compose.onNode(hasText("To serve") and hasClickAction()).performClick()
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(inSheet).fetchSemanticsNodes().isEmpty() }
        waitForRow("Chicken thigh fillet", "700 g", 1260)

        assertEquals(1, compose.onAllNodesWithText("Stew").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("To serve").fetchSemanticsNodes().size)
        save()
        val lines = sent("PUT", "/api/recipes/4").lines!!
        assertEquals(listOf("Stew", "To serve"), lines.mapNotNull { it.group }.distinct(), "saved in the order shown")
        assertEquals(listOf("Stew", "Stew", "Stew", "Stew", "To serve", "To serve"), lines.map { it.group })
    }

    @Test
    fun aTakenRecipeWithOneAmountChangedKeepsAllElseAndCountsAsChangedInTheApp() {
        val before = runBlocking { api.recipe(4) }
        editThenOpen(4)
        waitForRows(6)
        openCounted("Chicken thigh fillet")
        waitInSheet(hasText("Change the amount"))
        typeAmount("800")
        compose.onNode(hasText("Change the amount") and inSheet).performScrollTo().performClick()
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

    /** The time typed into the heading of the time's card (issue 645). */
    private val typedTime get() = compose.onNode(hasContentDescription("Time in minutes") and hasSetTextAction())

    /** The time's choice that reads [label]. */
    private fun timeChoice(label: String) = compose.onNode(hasTestTag(TIME_CHOICE) and hasText(label))

    @Test
    fun aPressOnATimeShowsItInTheHeadingAndTheFooterAndAnotherPressClearsIt() {
        showEditor(null)
        waitFor("Name")
        note("Not set").assertExists()

        timeChoice("45\u00A0min").performScrollTo().performClick()
        typedTime.assertTextEquals("45")
        timeChoice("45\u00A0min").assertIsSelected()
        note("0 steps · 45\u00A0min").assertExists()

        timeChoice("45\u00A0min").performClick()
        typedTime.assertTextEquals("")
        timeChoice("45\u00A0min").assertIsNotSelected()
        note("Not set").assertExists()
        note("0 steps · no time set").assertExists()
    }

    @Test
    fun aTypedTimeThatIsNoneOfTheChoicesShowsWithNoneMarkedAndIsSaved() {
        showEditor(null)
        waitFor("Name")
        name("Slow stew")
        addLine("1 egg")
        typedTime.performScrollTo().performTextReplacement("50")
        note("0 steps · 50\u00A0min").assertExists()
        compose.onAllNodes(hasTestTag(TIME_CHOICE) and isSelected()).assertCountEquals(0)
        save()
        assertEquals(50, sent("POST", "/api/recipes").minutes)
    }

    /**
     * A saved recipe's photo is in the card "Photo and tags" (issue 645): its place opens the page's choices of a photo, and
     * "Remove the photo" takes it off in the editor only, as an unsaved change that a re-created activity keeps and that
     * sends nothing before Save. Its time, one of the five, is the choice marked.
     */
    @Test
    fun aSavedRecipesPhotoIsTakenOffInTheEditorOnlyUntilSave() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, 4, onDone = { saved = it }, onCancel = {}) }
        }
        waitFor("Photo and tags")
        timeChoice("45\u00A0min").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("Change the photo").performScrollTo().performClick()
        waitFor("Remove the photo")
        compose.onNodeWithText("Choose a photo").assertExists()
        compose.onNodeWithText("Remove the photo").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Remove the photo").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Add a photo").assertExists()

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Photo and tags")
        compose.onNodeWithContentDescription("Add a photo").assertExists()
        assertTrue(backend.changes.none { "photo" in it }, backend.changes.toString())

        compose.onNodeWithContentDescription("Cancel").performClick()
        waitFor("Discard your changes?")
    }

    @Test
    fun tagsAndGroupsAreSetInTheEditor() {
        showEditor(null)
        waitFor("Name")
        name("Eggs on spinach")
        // "Add a tag" opens the field the tag is typed in (issue 645).
        compose.onNode(hasText("Add a tag") and hasClickAction() and !hasSetTextAction()).performScrollTo().performClick()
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

    /**
     * Issue 639, the flow of the design: "Add ingredient" lists the foods used lately; a word finds a food, which opens its
     * amount sheet with what it adds; "+" and a portion's chip change the amount; "Add to the recipe" puts the row in the
     * list with the numbers card counting it.
     */
    @Test
    fun aFoodSearchedGivenAnAmountAndAddedIsARowOfTheRecipe() {
        showEditor(null)
        waitFor("Name")
        note("Nothing in it yet.").assertExists()
        openSearch()
        waitInSheet(hasText("Used lately"))
        waitInSheet(hasText("Coconut milk") and hasClickAction())

        searchField.performTextReplacement("kip")
        waitInSheet(hasText("Foods"))
        val chicken = hasText("Chicken thigh fillet") and hasClickAction()
        waitInSheet(chicken)
        compose.onNode(chicken and inSheet).performClick()

        // A fillet of 110 g to start; 100 g chosen, and one step more is 150 g: 270 kcal and 27 g protein.
        waitInSheet(hasText("Add to the recipe"))
        compose.onNode(hasText("Remove from the recipe") and inSheet).assertDoesNotExist()
        waitInSheet(hasText("198 kcal · 20 g protein"))
        compose.onNode(hasText("100 g") and hasClickAction() and inSheet).performClick()
        waitInSheet(hasText("180 kcal · 18 g protein"))
        compose.onNodeWithContentDescription("More").performClick()
        waitInSheet(hasText("270 kcal · 27 g protein"))
        waitInSheet(hasText("One serving becomes 270 kcal"))
        compose.onNode(hasText("Add to the recipe") and inSheet).performScrollTo().performClick()

        waitForRow("Chicken thigh fillet", "150 g", 270)
        cardShows("270")
        note("Nothing in it yet.").assertDoesNotExist()
        compose.onAllNodes(inSheet).assertCountEquals(0)
    }

    /** A word that finds nothing says so, and a new product can still be made from there, named as typed. */
    @Test
    fun aWordThatFindsNothingSaysSoAndOffersANewProduct() {
        showEditor(null)
        waitFor("Name")
        openSearch()
        searchField.performTextReplacement("zzyzx")
        waitInSheet(hasText("No food under that word. Scan its pack, or add it as a new food."))
        compose.onNode(hasText("New product “zzyzx”") and inSheet).performClick()
        waitFor("zzyzx")
        compose.onAllNodes(inSheet).assertCountEquals(0)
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

    /** The field "Write the next step". */
    private val nextStep get() = compose.onNode(hasContentDescription("Write the next step") and hasSetTextAction())

    /** The open step's field, by its number. */
    private fun stepField(number: Int) = compose.onNode(hasContentDescription("Step $number") and hasSetTextAction())

    /** The row of the step whose words are [words], with its [number] in it. */
    private fun step(number: Int, words: String) = hasText(number.toString()) and hasText(words) and hasClickAction()

    /** "Add" under the steps; the tags' card below has an "Add" of its own. */
    private fun addStep() = compose.onAllNodes(hasText("Add") and hasClickAction()).onFirst().performScrollTo().performClick()

    /**
     * Issue 641: the taken stew's text (a paragraph, three numbered lines, a paragraph) opens as five numbered steps; one typed
     * and added is the sixth, "Move up" puts it before the last, and the save writes it as the fourth numbered line.
     */
    @Test
    fun aStepTypedAndAddedShowsAsTheNextNumberAndMoveUpChangesTheOrder() {
        editThenOpen(4)
        waitForRows(6)
        compose.onAllNodes(hasTestTag(STEP_ROW)).assertCountEquals(5)
        compose.onNode(step(1, "Season the chicken and brown it in a heavy pan.")).assertExists()
        compose.onNode(step(5, "Serve with rice or flatbread.")).assertExists()
        note("5 steps · 45\u00A0min").assertExists()

        nextStep.performScrollTo().performTextReplacement("Garnish with coriander.")
        addStep()
        compose.onNode(step(6, "Garnish with coriander.")).assertExists()
        assertFalse(hasText("Garnish", substring = true).matches(nextStep.fetchSemanticsNode()), "the field is empty again")
        note("6 steps · 45\u00A0min").assertExists()

        compose.onNode(step(6, "Garnish with coriander.")).performScrollTo().performClick()
        compose.onNode(hasText("Move up") and hasClickAction()).performScrollTo().performClick()
        stepField(5).assert(hasText("Garnish with coriander."))
        compose.onNode(step(6, "Serve with rice or flatbread.")).assertExists()

        save()
        assertEquals(
            "Season the chicken and brown it in a heavy pan.\n\n1. Add the coconut milk and the lemon juice.\n2. Cover and cook gently for 40 minutes.\n" +
                "3. Stir in the spinach until it wilts.\n\n4. Garnish with coriander.\n\nServe with rice or flatbread.",
            sent("PUT", "/api/recipes/4").instructions,
        )
    }

    /** A step pressed is typed into in place, and "Remove" under it takes it out. */
    @Test
    fun aPressedStepIsChangedInPlaceAndRemoved() {
        showEditor(null)
        waitFor("Name")
        nextStep.performScrollTo().performTextReplacement("Boil the water.")
        nextStep.performImeAction()
        nextStep.performTextReplacement("Cook the pasta.")
        addStep()
        compose.onNode(step(1, "Boil the water.")).performScrollTo().performClick()
        stepField(1).performTextReplacement("Boil salted water.")
        compose.onNode(step(1, "Boil the water.")).assertDoesNotExist()
        compose.onNode(hasText("Remove") and hasClickAction()).performScrollTo().performClick()
        compose.onAllNodes(hasTestTag(STEP_ROW)).assertCountEquals(1)
        compose.onNode(step(1, "Cook the pasta.")).assertExists()
        note("1 step · no time set").assertExists()
    }

    /** An open step with words half typed and the next step's words being typed are kept over a re-created activity. */
    @Test
    fun anOpenStepAndTheNextStepsWordsSurviveARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { RecipeEditorScreen(api, 4, onDone = { saved = it }, onCancel = {}) }
        }
        waitForRows(6)
        nextStep.performScrollTo().performTextReplacement("Garnish with cor")
        compose.onNode(step(3, "Cover and cook gently for 40 minutes.")).performScrollTo().performClick()
        stepField(3).performTextReplacement("Cover and cook gen")
        restoration.emulateSavedInstanceStateRestore()

        waitForRows(6)
        stepField(3).assert(hasText("Cover and cook gen"))
        nextStep.assert(hasText("Garnish with cor"))
        compose.onNode(hasText("Move down") and hasClickAction()).assertExists()
    }
}

