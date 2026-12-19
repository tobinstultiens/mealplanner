package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The new-food form (issue 469) on the fake server: a barcode scanned or typed fills it, one nobody knows leads on to the
 * label, what is typed counts one portion as it is typed, and the two buttons save, one of them asking for the portion to be logged.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class NewFoodScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true)
    private val api = ApiClient(backend.settings)
    private var left = 0
    private val saved = mutableListOf<Pair<Ingredient, Boolean>>()
    private val opened = mutableListOf<Ingredient>()

    /** Answers each scan with the next of [answers]; none when it has no more. */
    private class FakeScanner(vararg answers: ScanResult) : BarcodeScanner {
        private val left = answers.toMutableList()
        override var onResult: ((ScanResult) -> Unit)? = null
        override var cameraAllowed by mutableStateOf(false)

        override fun scan() {
            onResult?.invoke(left.removeAt(0))
        }

        override fun openSettings() = Unit

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) = Unit
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
    }

    private fun show(source: FoodSource, scanner: BarcodeScanner? = null, name: String = "", catalogue: List<Ingredient> = emptyList(), scanned: ScanResult? = null) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English) {
            NewFoodScreen(api, source, { made, log -> saved += made to log }, { left++ }, name = name, catalogue = catalogue, scanner = scanner, scanned = scanned, onOpenFood = { opened += it })
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun field(description: String) = compose.onNode(hasContentDescription(description) and hasSetTextAction())

    private fun shown(description: String): String = field(description).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun type(description: String, text: String) = field(description).performScrollTo().performTextReplacement(text)

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    /** The footer's buttons stay in place while the form scrolls. */
    private fun press(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun aBarcodeTypedAndNothingElseIsAskedAboutBeforeBackLeaves() {
        show(FoodSource.BARCODE)
        waitFor("Barcode")
        type("Barcode, 8 to 14 digits", "8712")
        // Back first hides the keyboard of a field in focus; the test has none up.
        compose.onNodeWithText("New food").performClick()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Discard your changes?")
        assertEquals(0, left)
    }

    private fun systemBack() {
        // Back first hides the keyboard of a field in focus; the test has none up.
        compose.onNodeWithText("New food").performClick()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun backOnTheUntouchedFormLeavesAtOnceAndAfterTypingAsks() {
        show(FoodSource.TYPED)
        waitFor("Name")
        systemBack()
        compose.waitForIdle()
        assertEquals(1, left)
        assertTrue(compose.onAllNodesWithText("Discard your changes?").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun backAfterTypingANameAsksBeforeLeaving() {
        show(FoodSource.TYPED)
        waitFor("Name")
        type("Name", "Bar")
        systemBack()
        waitFor("Discard your changes?")
        assertEquals(0, left)
    }

    @Test
    fun backOnAFormFilledByAFoundBarcodeAndNotTouchedLeavesAtOnce() {
        show(FoodSource.BARCODE, FakeScanner(ScanResult.Read(FakeBackend.FIBRE_UNREAD)))
        tap("Scan barcode")
        waitFor("FOUND AT AH")
        compose.waitForIdle()

        systemBack()
        compose.waitForIdle()
        assertEquals(1, left)
        assertTrue(compose.onAllNodesWithText("Discard your changes?").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aFormOpenedFromTheScannersNotFoundAsksNothingUntilAnotherBarcodeIsTyped() {
        show(FoodSource.BARCODE, scanned = ScanResult.Read("8712345000009"))
        waitFor("AH, Jumbo and Open Food Facts have no values")
        compose.waitForIdle()

        systemBack()
        compose.waitForIdle()
        assertEquals(1, left)
        assertTrue(compose.onAllNodesWithText("Discard your changes?").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aFormOpenedFromTheScannersNotFoundAsksOnceAnotherBarcodeIsTyped() {
        show(FoodSource.BARCODE, scanned = ScanResult.Read("8712345000009"))
        waitFor("AH, Jumbo and Open Food Facts have no values")
        tap("Another barcode")
        type("Barcode, 8 to 14 digits", "8712")

        systemBack()
        waitFor("Discard your changes?")
        assertEquals(0, left)
    }

    @Test
    fun aScannedBarcodeIsLookedUpAndFillsTheFormWithTheFibreMarkedToCheck() {
        show(FoodSource.BARCODE, FakeScanner(ScanResult.Read(FakeBackend.FIBRE_UNREAD)))

        tap("Scan barcode")
        waitFor("FOUND AT AH")

        assertEquals("Protein bar, caramel", shown("Name"))
        assertEquals("360", shown("kcal"))
        assertEquals("", shown("Fibre g"))
        assertEquals("pack", shown("Portion name"))
        assertEquals("55", shown("Portion size in g"))
        waitFor("Hard to read: fibre")
        waitFor("8 712345 678906")
        waitFor("198 kcal")
        assertTrue(backend.requests.contains("GET /api/products/barcode/${FakeBackend.FIBRE_UNREAD}"))
    }

    @Test
    fun aPackOfPiecesOffersOnePieceUnderThePackAndSavesItsWeight() {
        show(FoodSource.BARCODE)

        type("Barcode, 8 to 14 digits", FakeBackend.PACK_OF_PIECES)
        tap("Look up")
        waitFor("FOUND AT JUMBO")

        assertEquals("232", shown("Portion size in g"))
        assertEquals("29", shown("Weight of one piece in g"))
        type("Weight of one piece in g", "30")
        press("Save only")
        compose.waitUntil(timeoutMillis = 10_000) { saved.isNotEmpty() }

        assertEquals(30.0, saved.single().first.gramsPerPiece)
        assertEquals(232.0, saved.single().first.portions.single().grams)
    }

    @Test
    fun theOfferedPieceHasAControlToRemoveItAndUsingItTakesTheRowAway() {
        show(FoodSource.BARCODE)
        type("Barcode, 8 to 14 digits", FakeBackend.PACK_OF_PIECES)
        tap("Look up")
        waitFor("FOUND AT JUMBO")
        assertEquals("29", shown("Weight of one piece in g"))

        compose.onNode(hasContentDescription("Remove the piece")).performScrollTo().performClick()

        compose.onAllNodes(hasContentDescription("Remove the piece")).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Weight of one piece in g")).assertCountEquals(0)
    }

    @Test
    fun aTypedBarcodeIsLookedUpAsAScannedOneIs() {
        show(FoodSource.BARCODE)

        type("Barcode, 8 to 14 digits", FakeBackend.FIBRE_UNREAD)
        tap("Look up")

        waitFor("FOUND AT AH")
        assertEquals("Protein bar, caramel", shown("Name"))
    }

    @Test
    fun withoutAScannerThereIsNoScanButton() {
        show(FoodSource.BARCODE)

        waitFor("Look up")
        assertTrue(compose.onAllNodesWithText("Scan barcode").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aBarcodeNobodyKnowsLeadsOnToTheLabel() {
        show(FoodSource.BARCODE)

        type("Barcode, 8 to 14 digits", "8712345000009")
        tap("Look up")
        waitFor("AH, Jumbo and Open Food Facts have no values")
        tap("Type the label")

        waitFor("Copy the table on the pack, per 100 g")
    }

    @Test
    fun aTextThatIsNoBarcodeIsSaidAndNothingIsAsked() {
        show(FoodSource.BARCODE)

        type("Barcode, 8 to 14 digits", "123")
        tap("Look up")

        waitFor("A barcode has 8 to 14 digits.")
        assertTrue(backend.requests.none { it.startsWith("GET /api/products/barcode") })
    }

    @Test
    fun theSourceIsChosenInTheSegmentedControl() {
        show(FoodSource.TYPED)
        waitFor("Copy the table on the pack")

        tap("Barcode")

        waitFor("Look up")
    }

    @Test
    fun bothButtonsWaitForTheNameAndTheKcalOnly() {
        show(FoodSource.TYPED)
        waitFor("Copy the table on the pack")
        compose.onNodeWithText("Save only").assertIsNotEnabled()
        compose.onNodeWithText("Save and log").assertIsNotEnabled()

        type("Name", "Oat bar")
        compose.onNodeWithText("Save and log").assertIsNotEnabled()
        type("kcal", "400")
        compose.onNodeWithText("Save only").assertIsEnabled()
        compose.onNodeWithText("Save and log").assertIsEnabled()
    }

    @Test
    fun whatIsTypedCountsOnePortionAsItIsTyped() {
        show(FoodSource.TYPED)

        type("kcal", "360")
        type("Protein g", "36")
        type("Fibre g", "5,5")
        type("Portion size in g", "55")

        waitFor("198 kcal")
        waitFor("20 g protein · – g carbs · – g fat · 3 g fibre")
    }

    @Test
    fun saveOnlySendsTheFoodWithItsPortionAndLogsNothing() {
        show(FoodSource.TYPED)
        type("Name", "Oat bar")
        type("kcal", "400")
        type("Portion name", "bar")
        type("Portion size in g", "50")

        press("Save only")

        compose.waitUntil(timeoutMillis = 10_000) { saved.isNotEmpty() }
        assertEquals(listOf("Oat bar" to false), saved.map { it.first.name to it.second })
        assertEquals(listOf("bar"), saved.single().first.portions.map { it.name })
    }

    @Test
    fun aNameTheAccountHasIsSaidAtTheName() {
        val taken = backend.catalogue.first().name
        show(FoodSource.TYPED, name = taken, catalogue = backend.catalogue)

        waitFor("There is already a food with this name")
    }

    /** A food typed with the barcode of the diary's protein bar, which the account has (issue 621), and Save pressed. */
    private fun saveWithTheProteinBarsBarcode(button: String) {
        show(FoodSource.BARCODE)
        type("Barcode, 8 to 14 digits", FakeBackend.SCANNED_BAR)
        type("Name", "Protein bar, new recipe")
        type("kcal", "370")
        press(button)
        waitFor("Barcode already in use")
        waitFor("This barcode already belongs to your food “Protein bar chocolate”.")
        assertTrue(backend.requests.contains("GET /api/diary/barcode/${FakeBackend.SCANNED_BAR}"))
        assertEquals(emptyList(), saved)
    }

    @Test
    fun aBarcodeTheAccountsProteinBarHasIsAskedAboutAndMovedOnlyWhenTheAnswerSaysSo() {
        saveWithTheProteinBarsBarcode("Save and log")

        press("Move it to the new food")

        compose.waitUntil(timeoutMillis = 10_000) { saved.isNotEmpty() }
        assertEquals(listOf("Protein bar, new recipe" to true), saved.map { it.first.name to it.second })
        assertTrue(compose.onAllNodesWithText("Barcode already in use").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun openingTheProteinBarSavesNothingAndHandsItOn() {
        saveWithTheProteinBarsBarcode("Save only")

        press("Open that food")

        compose.waitUntil(timeoutMillis = 10_000) { opened.isNotEmpty() }
        assertEquals(40L, opened.single().id)
        assertEquals(emptyList(), saved)
    }

    @Test
    fun keepEditingClosesTheQuestionWithTheFormAsItWas() {
        saveWithTheProteinBarsBarcode("Save only")

        press("Keep editing")

        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Barcode already in use").fetchSemanticsNodes().isEmpty())
        assertEquals("Protein bar, new recipe", shown("Name"))
        assertEquals(emptyList(), saved)
        assertEquals(emptyList(), opened)
    }
}
