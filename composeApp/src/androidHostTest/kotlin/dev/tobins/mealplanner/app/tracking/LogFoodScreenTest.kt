package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertCountEquals
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ui.OverlayHost
import dev.tobins.mealplanner.app.ui.appClock
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The log-food screen (issue 468) on the fake server: foods picked from the lists and logged together at a time moved an
 * hour at a time, a combo and a recipe logged with their own tap, the search over foods and my recipes, a combo made of what
 * is picked, and the two buttons that open the new-food form, where a typed food is saved and logged as one portion.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class LogFoodScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend(writing = true, logFood = true)
    private val api = ApiClient(backend.settings)
    private val json = Json
    private var left = 0
    private var done = 0

    @Before
    fun fixNow() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
        appClock = Clock.System
    }

    private fun waitFor(text: String, substring: Boolean = false) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun waitForButton(description: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }

    /** Presses the button with [description]; the plus and the check of a row are scrolled to first, the window is small. */
    private fun press(description: String) {
        waitForButton(description)
        val button = compose.onNodeWithContentDescription(description)
        if (description.startsWith("Add ") || description.startsWith("Remove ") || description.startsWith("Edit food ")) button.performScrollTo()
        button.performClick()
    }

    private fun show() {
        compose.setContent { CompositionLocalProvider(LocalStrings provides Strings.English) { LogFoodScreen(api, FakeBackend.TODAY, { left++ }, { done++ }) } }
        waitFor("Protein bar, caramel")
    }

    /** What the server was sent with [call] (`POST /api/diary/foods`), as the body of each such request. */
    private fun sent(call: String): List<String> = backend.changes.filter { it.startsWith("$call ") }.map { it.removePrefix("$call ") }

    @Test
    fun theRecentFoodsAreListedWithTheirAmountAndKcal() {
        show()

        waitFor("1 bar · 55 g · 20 g protein")
        waitFor("198 kcal")
        waitFor("1 piece · 150 g · 3.6 g fibre")
        waitFor("78 kcal")
        waitFor("300 g · 33 g protein")
        waitFor("Tap + on a food, a combo or a recipe")
        waitFor("0 kcal picked")
    }

    @Test
    fun theUsualFoodsOfTheHourStandFirstUnderTheirHeadingAndLogWithTheirAmount() {
        backend.usual = logFoodUsual
        show()

        waitFor("Usual around 10:00")
        waitFor("200 g · 22 g protein")
        press("Add Skyr, plain")
        waitFor("126 kcal picked")
    }

    @Test
    fun twoRecentFoodsAreLoggedTogetherAtTheTimeMovedToAnHourBefore() {
        show()
        waitFor("10:30")

        press("An hour earlier")
        press("An hour earlier")
        waitFor("09:00")
        press("Add Apple")
        press("Add Protein bar, caramel")
        waitFor("276 kcal picked")
        waitFor("Apple, Protein bar, caramel")
        waitFor("Log at 09:00")
        compose.onNodeWithText("Log at 09:00").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogFoodsInput(FakeBackend.TODAY, "09:00", listOf(MealFoodInput(302, 1.0, "piece"), MealFoodInput(301, 1.0, "bar")))),
            sent("POST /api/diary/foods").map { json.decodeFromString<LogFoodsInput>(it) },
        )
    }

    @Test
    fun aPickedFoodIsTakenOutAgainByItsCheck() {
        show()

        press("Add Apple")
        waitFor("78 kcal picked")
        press("Remove Apple")

        waitFor("0 kcal picked")
        assertEquals(emptyList(), sent("POST /api/diary/foods"))
    }

    @Test
    fun theSearchHasTheFocusWhenTheScreenOpensAndTheHeaderSaysTheDay() {
        show()

        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        // The test's window is narrow: the day goes without its weekday there, so that the title keeps its line.
        waitFor("18 Nov", substring = true)
    }

    @Test
    fun aNameOpensTheAmountSheetAndAddToTheMealPicksTheAmountTypedOnItsKeys() {
        show()
        compose.onNode(hasSetTextAction()).performTextReplacement("app")
        waitFor("Apple")

        compose.onNodeWithText("Apple").performScrollTo().performClick()
        waitFor("Add to the meal")
        waitFor("52 kcal per 100 g · 1 piece last time")
        compose.onNodeWithText("2").performClick()
        waitFor("pieces · 300 g")
        waitFor("156 kcal")
        compose.onNodeWithText("Add to the meal").performClick()

        waitFor("156 kcal picked")
        compose.onNode(hasSetTextAction() and hasText("skyr, protein bar, traybake")).assertExists()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Log at 10:30").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogFoodsInput(FakeBackend.TODAY, "10:30", listOf(MealFoodInput(302, 2.0, "piece")))),
            sent("POST /api/diary/foods").map { json.decodeFromString<LogFoodsInput>(it) },
        )
    }

    @Test
    fun logAtOnTheSheetLogsWhatWasPickedWithThisFoodInGrams() {
        show()
        press("Add Apple")
        waitFor("78 kcal picked")

        compose.onNodeWithText("Protein bar, caramel").performScrollTo().performClick()
        waitFor("198 kcal")
        compose.onNodeWithText("gram").performClick()
        waitFor("55")
        compose.onNodeWithText("1").performClick()
        compose.onNodeWithText("5").performClick()
        compose.onNodeWithText("0").performClick()
        waitFor("540 kcal")
        compose.onNodeWithText("Log at 10:30").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogFoodsInput(FakeBackend.TODAY, "10:30", listOf(MealFoodInput(302, 1.0, "piece"), MealFoodInput(301, 150.0, "g")))),
            sent("POST /api/diary/foods").map { json.decodeFromString<LogFoodsInput>(it) },
        )
    }

    @Test
    fun cancelClosesTheSheetAndPicksNothing() {
        show()

        compose.onNodeWithText("Skyr, plain").performScrollTo().performClick()
        waitFor("Add to the meal")
        compose.onNodeWithText("Cancel").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Add to the meal").fetchSemanticsNodes().isEmpty() }
        waitFor("0 kcal picked")
    }

    @Test
    fun aComboIsLoggedWithOneTapAndLog() {
        show()

        compose.onNodeWithText("Combos").performClick()
        waitFor("A combo is a set of foods you eat together", substring = true)
        waitFor("Afternoon snack")
        press("Add Afternoon snack")
        waitFor("276 kcal picked")
        compose.onNodeWithText("Log at 10:30").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogComboInput(FakeBackend.TODAY, "10:30", 1)),
            sent("POST /api/diary/combos").map { json.decodeFromString<LogComboInput>(it) },
        )
    }

    @Test
    fun aServingOfARecipeIsLoggedWithOneTapAndLog() {
        show()

        compose.onNodeWithText("Recipes").performClick()
        waitFor("One serving of a recipe", substring = true)
        waitFor("1 serving · 24 g protein · 14 g fibre")
        press("Add Lentil soup with spinach")
        waitFor("420 kcal picked")
        compose.onNodeWithText("Log at 10:30").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogRecipeInput(FakeBackend.TODAY, "10:30", 22)),
            sent("POST /api/diary/recipes").map { json.decodeFromString<LogRecipeInput>(it) },
        )
    }

    @Test
    fun theSearchFindsFoodsAndMyRecipes() {
        show()

        compose.onNode(hasSetTextAction()).performTextReplacement("sal")
        waitFor("Salmon, potatoes and green beans")
        waitFor("1 serving · 38 g protein · 8 g fibre")

        compose.onNode(hasSetTextAction()).performTextReplacement("cott")
        waitFor("Cottage cheese")
        waitFor("200 g · 24 g protein")
        compose.onNode(hasSetTextAction()).performTextReplacement("zzzz")
        waitFor("Nothing found for this search.")
    }

    @Test
    fun thePickedFoodsAreSavedAsANewComboFromTheCombosList() {
        show()
        press("Add Apple")
        waitFor("78 kcal picked")

        compose.onNodeWithText("Combos").performClick()
        waitFor("Save what is picked below as a new combo")
        compose.onNodeWithText("Save what is picked below as a new combo").performScrollTo().performClick()
        compose.onNode(hasText("Name") and hasSetTextAction()).performTextReplacement("Fruit")
        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()

        compose.waitUntil(timeoutMillis = 10_000) { sent("POST /api/combos").isNotEmpty() }
        assertEquals(ComboInput("Fruit", listOf(MealFoodInput(302, 1.0, "piece"))), json.decodeFromString<ComboInput>(sent("POST /api/combos").single()))
        waitFor("Fruit")
        waitForButton("Remove Fruit")
    }

    @Test
    fun withoutACameraScanOpensTheNewFoodFormInPlaceOfTheList() {
        show()

        compose.onNodeWithText("Scan").performClick()
        waitFor("New food")
        waitFor("Look up")
        assertTrue(compose.onAllNodesWithText("Search foods, products and recipes").fetchSemanticsNodes().isEmpty())
    }

    /**
     * A camera that is allowed and reads what the test says ([see]) while the scanner reads; [asked] counts how often the
     * scanner asked for it.
     */
    private class FakeScanner(private val allowed: Boolean = true) : BarcodeScanner {
        override var onResult: ((ScanResult) -> Unit)? = null
        override val cameraAllowed = allowed
        var asked = 0
        private var read: ((String) -> Unit)? = null
        private var reading = false

        /** Whether the scanner reads now, with the camera shown. */
        val readsNow: Boolean get() = reading

        override fun scan() = Unit

        override fun openSettings() = Unit

        override fun askCamera(onAnswer: (Boolean) -> Unit) {
            asked++
            onAnswer(allowed)
        }

        @Composable
        override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
            read = onRead
            this.reading = reading
        }

        /** The camera sees [barcode]; false when the scanner does not read now. */
        fun see(barcode: String): Boolean = reading.also { if (it) read?.invoke(barcode) }
    }

    /** Log food with [scanner], under the app's overlays as the app draws it: the scanner hides what lies under it. */
    private fun showWith(scanner: BarcodeScanner) {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) { OverlayHost { LogFoodScreen(api, FakeBackend.TODAY, { left++ }, { done++ }, scanner) } }
        }
        waitFor("Protein bar, caramel")
    }

    /** The account has the log-food fixture's protein bar under [BAR_CODE], logged 4 times, last as 2 bars. */
    private fun barHasABarcode() {
        val bar = backend.catalogue.first { it.id == 301L }
        backend.barcodes[BAR_CODE] = ScannedFood(bar, timesLogged = 4, lastAmount = 2.0, lastUnit = "bar")
    }

    /** Presses "Scan" and waits for the scanner, reading. */
    private fun openScanner(scanner: FakeScanner) {
        compose.onNodeWithText("Scan").performScrollTo().performClick()
        waitFor("Type the number instead")
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { scanner.readsNow } }
    }

    private fun scan(scanner: FakeScanner, barcode: String) {
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { scanner.see(barcode) } }
    }

    @Test
    fun scanOpensTheCameraAtOnceAndClosingItLeavesLogFood() {
        val scanner = FakeScanner()
        showWith(scanner)
        press("Add Apple")
        waitFor("78 kcal picked")

        compose.onNodeWithText("Scan").performClick()
        waitFor("Type the number instead")
        assertEquals(1, scanner.asked, "one press asks for the camera")
        // The apple picked on Log food waits in the scanner.
        waitFor("1 food · 78 kcal")
        compose.onNodeWithContentDescription("Close the scanner").performClick()

        // Closed without a barcode: Log food is as it was, the apple still picked.
        waitFor("Search foods, products and recipes")
        waitFor("78 kcal picked")
        assertTrue(compose.onAllNodesWithText("New food").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Type the number instead").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun cancelLeavesTheListWhereItWasSoThatTheNextPressIsNotTakenByAScroll() {
        val scanner = FakeScanner()
        showWith(scanner)
        // A row low in the list: the column is scrolled to reach it.
        compose.onNodeWithText("Cottage cheese").performScrollTo()
        compose.waitForIdle()
        val row = compose.onNodeWithText("Cottage cheese").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Cottage cheese").performClick()
        waitFor("Add to the meal")

        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Add to the meal").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        // Giving the search the focus back scrolled the list up to it, and a press during that scroll only stopped it.
        assertEquals(row, compose.onNodeWithText("Cottage cheese").fetchSemanticsNode().boundsInRoot, "the list did not move")
        compose.onAllNodes(hasSetTextAction() and isFocused()).assertCountEquals(0)
        compose.onNodeWithText("Scan").performScrollTo().performClick()
        waitFor("Type the number instead")
        assertEquals(1, scanner.asked)
    }

    @Test
    fun aBarcodeTheAccountHasNoFoodOfIsLookedUpInTheNewFoodFormWithWhatWasPickedKept() {
        val scanner = FakeScanner()
        showWith(scanner)
        press("Add Apple")
        waitFor("78 kcal picked")
        openScanner(scanner)

        scan(scanner, "8712800035626")

        waitFor("New food")
        compose.waitUntil(timeoutMillis = 10_000) { "GET /api/products/barcode/8712800035626" in backend.requests }
        waitFor("Optimel Drinkyoghurt framboos", substring = true)
        assertTrue("GET /api/diary/barcode/8712800035626" in backend.requests, "the account's foods were asked first")
        // Leaving the form without saving: the apple picked before the scan is still picked.
        press("Back")
        compose.waitForIdle()
        if (compose.onAllNodesWithText("Discard").fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithText("Discard").performClick()
        waitFor("78 kcal picked")
    }

    @Test
    fun aRefusedCameraIsSaidInTheScannerAndTheNumberCanBeTyped() {
        val scanner = FakeScanner(allowed = false)
        showWith(scanner)

        compose.onNodeWithText("Scan").performClick()

        waitFor("The camera is not allowed", substring = true)
        waitFor("Type the number instead")
    }

    @Test
    fun aProductOfTheAccountsOpensItsSheetAndLogAtLogsItWithWhatWasPickedOnLogFood() {
        barHasABarcode()
        val scanner = FakeScanner()
        showWith(scanner)
        press("Add Apple")
        compose.onNodeWithText("Combos").performClick()
        press("Add Afternoon snack")
        waitFor("354 kcal picked")
        openScanner(scanner)
        // The apple waits in the scanner, the combo stays on Log food: both are counted.
        waitFor("2 foods · 354 kcal")

        scan(scanner, BAR_CODE)

        waitFor("Add, scan next")
        waitFor("Logged 4 times, last as", substring = true)
        compose.onNodeWithText("Log at 10:30").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogFoodsInput(FakeBackend.TODAY, "10:30", listOf(MealFoodInput(302, 1.0, "piece"), MealFoodInput(301, 2.0, "bar")))),
            sent("POST /api/diary/foods").map { json.decodeFromString<LogFoodsInput>(it) },
        )
        assertEquals(listOf(LogComboInput(FakeBackend.TODAY, "10:30", 1)), sent("POST /api/diary/combos").map { json.decodeFromString<LogComboInput>(it) })
        assertEquals(emptyList(), sent("POST /api/diary/usual"), "the scanner logged nothing itself")
    }

    @Test
    fun addScanNextKeepsTheScannerOpenAndClosingItPicksTheFoodsOnLogFood() {
        barHasABarcode()
        val scanner = FakeScanner()
        showWith(scanner)
        press("Add Protein bar, caramel")
        waitFor("198 kcal picked")
        openScanner(scanner)

        scan(scanner, BAR_CODE)
        waitFor("Add, scan next")
        compose.onNodeWithText("Add, scan next").performClick()

        // The bar picked on Log food and the two scanned are one food: three bars.
        waitFor("1 food · 594 kcal")
        waitFor("Scan the next one, or log these")
        compose.onNodeWithContentDescription("Close the scanner").performClick()

        waitFor("594 kcal picked")
        assertEquals(emptyList(), sent("POST /api/diary/foods"))
        compose.onNodeWithText("Log at 10:30").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        assertEquals(
            listOf(LogFoodsInput(FakeBackend.TODAY, "10:30", listOf(MealFoodInput(301, 3.0, "bar")))),
            sent("POST /api/diary/foods").map { json.decodeFromString<LogFoodsInput>(it) },
        )
    }

    /** A keyboard that is not drawn: it says whether it was asked up or away last. */
    private class FakeKeyboard : SoftwareKeyboardController {
        var up = false

        override fun show() {
            up = true
        }

        override fun hide() {
            up = false
        }
    }

    private fun searchFocused() = compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theScannerTakesTheFocusAndTheKeyboardFromTheSearchAndClosingItGivesThemBack() {
        barHasABarcode()
        val scanner = FakeScanner()
        val keyboard = FakeKeyboard()
        // Without the app's overlays, so that the search under the scanner can still be asked whether it has the focus.
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English, LocalSoftwareKeyboardController provides keyboard) {
                LogFoodScreen(api, FakeBackend.TODAY, { left++ }, { done++ }, scanner)
            }
        }
        waitFor("Protein bar, caramel")
        compose.waitUntil(timeoutMillis = 10_000) { searchFocused() && keyboard.up }

        compose.onNodeWithText("Scan").performClick()
        waitFor("Type the number instead")
        compose.waitUntil(timeoutMillis = 10_000) { !searchFocused() && !keyboard.up }

        // The number typed and looked up: the keyboard of its field is gone, and the sheet is there.
        compose.onNodeWithText("Type the number instead").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(BAR_CODE)
        keyboard.show()
        compose.onNode(hasText("Look up") and hasAnyAncestor(isDialog())).performClick()
        waitFor("Add, scan next")
        compose.waitUntil(timeoutMillis = 10_000) { !keyboard.up }

        compose.onNodeWithText("Add, scan next").performClick()
        compose.onNodeWithContentDescription("Close the scanner").performClick()
        waitGone("Type the number instead")
        compose.waitUntil(timeoutMillis = 10_000) { searchFocused() && keyboard.up }
        waitFor("396 kcal picked")
    }

    private companion object {
        const val BAR_CODE = "8710000654321"
    }

    // --- Edit food (issue 501)

    @Test
    fun editFoodOnARowOpensTheFormFilledInAndSavingShowsTheNewValueInTheRow() {
        show()
        waitFor("189 kcal")

        press("Edit food Skyr, plain")
        waitFor("Edit food")
        assertEquals("Skyr, plain", compose.onNode(hasContentDescription("Name") and hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertTrue(compose.onAllNodesWithText("Save and log").fetchSemanticsNodes().isEmpty(), "a saved food has one button")
        typeInto("kcal", "80")
        compose.onNodeWithText("Save changes").performClick()

        waitFor("240 kcal")
        waitFor("Skyr, plain")
        val changed = json.decodeFromString<IngredientInput>(sent("PUT /api/ingredients/303").single())
        assertEquals(80.0, changed.label?.per100?.kcal)
        assertEquals(emptyList(), sent("POST /api/ingredients"), "a new food is not made")
        assertEquals(0, done)
    }

    @Test
    fun aFoodFoundInTheSharedCatalogueHasNoEditFood() {
        show()
        waitFor("Skyr, plain")
        compose.onNode(hasSetTextAction()).performTextReplacement("Lentils")

        waitFor("Lentils red raw")
        assertTrue(compose.onAllNodesWithContentDescription("Edit food", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun photoIsNotOfferedYet() {
        show()

        assertTrue(compose.onAllNodesWithText("Photo").fetchSemanticsNodes().isEmpty())
    }

    private fun typeInto(description: String, text: String) {
        compose.onNode(hasContentDescription(description) and hasSetTextAction()).performScrollTo().performTextReplacement(text)
    }

    private fun typeABar() {
        compose.onNodeWithText("Type").performClick()
        waitFor("Copy the table on the pack", substring = true)
        typeInto("Name", "Oat bar")
        typeInto("kcal", "400")
        typeInto("Protein g", "10")
        typeInto("Portion name", "bar")
        typeInto("Portion size in g", "50")
        waitFor("200 kcal", substring = true)
    }

    @Test
    fun aNewFoodWithTheBarcodeOfMyProteinBarAsksAndOpenThatFoodOpensTheBarsEditFormWithNothingSaved() {
        show()
        compose.onNodeWithText("Type").performClick()
        waitFor("Copy the table on the pack", substring = true)
        typeInto("Name", "Protein bar, new recipe")
        typeInto("kcal", "370")
        compose.onNodeWithText("Barcode").performScrollTo().performClick()
        waitFor("Look up")
        typeInto("Barcode, 8 to 14 digits", FakeBackend.SCANNED_BAR)

        compose.onNodeWithText("Save only").performClick()
        waitFor("This barcode already belongs to your food “Protein bar chocolate”.")
        compose.onNodeWithText("Open that food").performClick()

        waitFor("Edit food")
        assertEquals("Protein bar chocolate", compose.onNode(hasContentDescription("Name") and hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals(emptyList(), sent("POST /api/ingredients"), "nothing of the new food is saved")
        assertTrue(compose.onAllNodesWithText("Discard your changes?").fetchSemanticsNodes().isEmpty(), "the person chose to leave: nothing asks")
        assertEquals(0, left, "Log food is still open")
    }

    @Test
    fun aTypedFoodWithANameAndKcalIsLoggedBySaveAndLogAnAmountOnTheSheetAndLogAt() {
        show()
        press("An hour earlier")
        compose.onNodeWithText("Type").performClick()
        waitFor("Copy the table on the pack", substring = true)
        typeInto("Name", "Oat bar")
        typeInto("kcal", "400")

        compose.onNodeWithText("Save and log").performClick()

        waitFor("Log at 10:00")
        waitFor("400 kcal")
        compose.onNodeWithText("6").performClick()
        compose.onNodeWithText("0").performClick()
        waitFor("240 kcal")
        compose.onNodeWithText("Log at 10:00").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        val made = json.decodeFromString<IngredientInput>(sent("POST /api/ingredients").single())
        assertEquals("Oat bar", made.name)
        assertEquals(400.0, made.label?.per100?.kcal)
        assertEquals(emptyList(), made.portions.orEmpty())
        val logged = json.decodeFromString<LogFoodsInput>(sent("POST /api/diary/foods").single())
        assertEquals(FakeBackend.TODAY to "10:00", logged.date to logged.time)
        assertEquals(listOf(MealFoodInput(logged.foods.single().ingredientId, 60.0, "g")), logged.foods)
    }

    @Test
    fun aTypedFoodWithAPortionOpensItsSheetAtOnePortion() {
        show()
        typeABar()

        compose.onNodeWithText("Save and log").performClick()

        waitFor("Log at 10:30")
        waitFor("200 kcal")
        compose.onNodeWithText("Log at 10:30").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { done == 1 }
        val logged = json.decodeFromString<LogFoodsInput>(sent("POST /api/diary/foods").single())
        assertEquals(listOf(MealFoodInput(logged.foods.single().ingredientId, 1.0, "bar")), logged.foods)
    }

    @Test
    fun cancelOnTheSheetOfASavedFoodComesBackToLogFoodWithNothingLogged() {
        show()
        typeABar()

        compose.onNodeWithText("Save and log").performClick()
        waitFor("Log at 10:30")
        compose.onNodeWithText("Cancel").performClick()

        waitGone("Add to the meal")
        waitFor("0 kcal picked")
        assertEquals(1, sent("POST /api/ingredients").size)
        assertEquals(emptyList(), sent("POST /api/diary/foods"))
        assertEquals(0, done)
    }

    @Test
    fun aTypedFoodSavedOnlyComesBackPickedAndNothingIsLogged() {
        show()
        typeABar()

        compose.onNodeWithText("Save only").performClick()

        waitFor("Oat bar")
        waitFor("200 kcal picked")
        assertEquals(1, sent("POST /api/ingredients").size)
        assertEquals(emptyList(), sent("POST /api/diary/foods"))
        assertEquals(0, done)
    }

    @Test
    fun closeLeavesWithoutLoggingAnything() {
        show()
        press("Add Apple")

        press("Close")

        compose.waitUntil(timeoutMillis = 10_000) { left == 1 }
        assertEquals(emptyList(), sent("POST /api/diary/foods"))
        assertEquals(0, done)
    }
}
