package dev.tobins.mealplanner.app.ingredients

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isDialog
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
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import dev.tobins.mealplanner.app.shopping.ShoppingScreen
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.shopping.shoppingServer
import dev.tobins.mealplanner.app.ui.appClock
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
 * The scan in the shop (issue 709) on the fake server: "Scan" on the Shopping tab, a barcode typed in place of the camera's
 * reading, the scanned product on top and the products like it that beat it, each with how much more or less it has.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScanAlternativesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val api = ApiClient(backend.settings)

    /** The addresses "Open at ..." was asked to open. */
    private val opened = mutableListOf<String>()

    /** What "To the shopping list" was given, by the product's name. */
    private val listed = mutableListOf<String>()

    /** The fake's week, as the Shopping tab's own tests have it. */
    @Before
    fun fixToday() {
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

    /** The Shopping tab, with the scan over it while it is open, as the app shows them; the phone has no camera, so the number is typed. */
    private fun showShoppingTab() = compose.setContent {
        CompositionLocalProvider(LocalStrings provides Strings.English, LocalUriHandler provides RecordingUris(opened)) {
            var scanning by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val session = remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(MemorySettingsStorage())) }
            if (scanning) {
                ScanAlternativesScreen(
                    api, onBack = { scanning = false }, scanner = null,
                    use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { product, _ -> listed += product.name },
                )
            } else {
                ShoppingScreen(session, onCompare = {}, onScan = { scanning = true })
            }
        }
    }

    private fun waitFor(text: String, timeoutMillis: Long = 10_000) =
        compose.waitUntil(timeoutMillis = timeoutMillis) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** "Scan" on the Shopping tab, then [barcode] typed in place of the camera's reading. */
    private fun scan(barcode: String) {
        showShoppingTab()
        // The first screen of the class on a cold CI runner took longer than 10 s once.
        waitFor("Compare products at the stores", timeoutMillis = 30_000)
        compose.onNodeWithText("Scan").performClick()
        waitFor("Type the number instead")
        compose.onNodeWithText("Type the number instead").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(barcode)
        compose.onNode(hasText("Look up") and hasAnyAncestor(isDialog())).performClick()
    }

    @Test
    fun aBarcodeTypedShowsTheScannedProductAndTheOnesThatBeatItWithTheirDifferences() {
        scan(SCANNED_WRAPS)
        waitFor("You scanned")
        waitFor("Jumbo Tortilla wraps naturel 6 stuks")
        waitFor("tortilla wraps")
        waitFor("5 better for the calories than yours")
        waitFor("Jumbo Low carb wraps 4 stuks")
        // 214 kcal against 312, 14 g of protein against 7.9.
        compose.onNodeWithContentDescription("214 kcal, 98 less").assertExists()
        compose.onNodeWithContentDescription("14 g protein, 6.1 g more").assertExists()
        // Its score against the scanned one's (issue 734): 9.8 against 1.8.
        waitFor("Score\u00A09.8\u00A0· 8.0\u00A0more")
        waitFor("g\u00A0· score\u00A01.8")
        waitFor("No better than yours")
        assertEquals(2, backend.requests.count { it == "GET /api/products/compare" }, "each store asked on its own")
        assertEquals(1, backend.requests.count { it == "GET /api/products/scan" })
        assertEquals(1, compose.onAllNodesWithText("Jumbo Tortilla wraps naturel 6 stuks").fetchSemanticsNodes().size, "the scanned product is not listed again")

        // Fibre: the Santa Maria wraps' fibre is not on its label, so they are no better on it.
        compose.onNodeWithText("Fibre").performScrollTo().performClick()
        waitFor("with more fibre than yours")
        compose.onNodeWithText("Santa Maria Tortillawraps Volkorenmeel Original Medium 8 Stuks", substring = true).performScrollTo()
        assertTrue(compose.onAllNodesWithText("fibre\u00A0not\u00A0known", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun toTheShoppingListOnTheScannedProductAndOnAProductsSheetGivesTheProduct() {
        scan(SCANNED_WRAPS)
        waitFor("Jumbo Low carb wraps 4 stuks")
        // Five products beat the scanned one, from both stores: the list is ordered again with each store's answer (issue 728).
        waitFor("5 better for the calories than yours")
        compose.onNodeWithText("To the shopping list").performClick()
        assertEquals(listOf("Jumbo Tortilla wraps naturel 6 stuks"), listed)

        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Tried it? Your verdict is kept for next time")
        compose.onAllNodesWithText("To the shopping list").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onNodeWithText("Close").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Tried it?", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aProductsSheetFromTheScanHasTheLinkToItsPageAtItsStore() {
        scan(SCANNED_WRAPS)
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Tried it? Your verdict is kept for next time")
        compose.onNodeWithText("Open at Jumbo").performScrollTo().performClick()
        assertEquals(listOf("https://www.jumbo.com/producten/product-778049ZK"), opened)
    }

    @Test
    fun saveToMyFoodsOnTheScannedProductSavesItAndSaysItIsInYourFoods() {
        scan(SCANNED_WRAPS)
        waitFor("Save to my foods")
        compose.onNodeWithText("Save to my foods").performClick()
        waitFor("Saved to your foods: Jumbo Tortilla wraps naturel 6 stuks")
        waitFor("In your foods")
        assertTrue(compose.onAllNodesWithText("Save to my foods").fetchSemanticsNodes().isEmpty())
        assertEquals(1, backend.changes.count { it.startsWith("POST /api/ingredients") })
    }

    @Test
    fun aProductNothingBeatsSaysYouHoldTheBestOne() {
        scan(SCANNED_LOW_CARB)
        waitFor("Jumbo Low carb wraps 4 stuks")
        waitFor("Nothing here beats yours on this. You hold the best one.")
        waitFor("AH Protein wraps")
    }

    @Test
    fun aBarcodeNobodyKnowsAsksWhatItIsAndSearchesOnlyTheWordTyped() {
        scan("4006381333931")
        waitFor("Nobody knows barcode")
        assertEquals(0, backend.requests.count { it == "GET /api/products/compare" }, "nothing searched")
        compose.onNode(hasSetTextAction()).performTextInput("wraps")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("best for the calories first")
        waitFor("Jumbo Low carb wraps 4 stuks")
        assertTrue(compose.onAllNodesWithText("than yours", substring = true).fetchSemanticsNodes().isEmpty(), "nothing to hold them against")
    }

    @Test
    fun changeAsksTheStoresForTheWordTyped() {
        scan(SCANNED_WRAPS)
        waitFor("Jumbo Low carb wraps 4 stuks")
        compose.onNodeWithContentDescription("Change the word for products like it: tortilla wraps").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("low carb wraps")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitUntil(timeoutMillis = 10_000) { backend.requests.count { it == "GET /api/products/compare" } == 4 }
        waitFor("low carb wraps")
        compose.onNodeWithContentDescription("Change the word for products like it: low carb wraps").assertExists()
    }

    /**
     * A re-created activity keeps the barcode, the sort and the open sheet, and asks the barcode and the word again; back closes
     * the sheet first, then the word's field, then the screen.
     */
    @Test
    fun theScanKeepsItsPlaceOverARecreatedActivityAndBackClosesTheInnermostFirst() {
        val restoration = StateRestorationTester(compose)
        var left = 0
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                ScanAlternativesScreen(api, onBack = { left++ }, scanner = null, use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { _, _ -> })
            }
        }
        waitFor("Type the number instead")
        compose.onNodeWithText("Type the number instead").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(SCANNED_WRAPS)
        compose.onNode(hasText("Look up") and hasAnyAncestor(isDialog())).performClick()
        waitFor("5 better for the calories than yours")
        compose.onNodeWithText("Protein").performScrollTo().performClick()
        waitFor("with more protein than yours")
        compose.onNodeWithText("Jumbo Low carb wraps 4 stuks").performScrollTo().performClick()
        waitFor("Tried it? Your verdict is kept for next time")

        restoration.emulateSavedInstanceStateRestore()
        waitFor("Tried it? Your verdict is kept for next time")
        assertEquals(2, backend.requests.count { it == "GET /api/products/scan" }, "the barcode asked again")
        val back = compose.activity.onBackPressedDispatcher
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Tried it?", substring = true).fetchSemanticsNodes().isEmpty() }
        waitFor("with more protein than yours")
        compose.onNode(hasText("Protein") and isSelected()).assertExists()

        compose.onNodeWithContentDescription("Change the word for products like it: tortilla wraps").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        assertEquals(0, left, "the sheet and the field closed first")
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitUntil(timeoutMillis = 10_000) { left == 1 }
    }

    /** A list scrolled down is where it was after a re-created activity, also while the barcode and the stores are asked again. */
    @Test
    fun theListOfAlternativesIsWhereItWasScrolledToOverARecreatedActivity() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.English) {
                ScanAlternativesScreen(api, onBack = {}, scanner = null, use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { _, _ -> })
            }
        }
        waitFor("Type the number instead")
        compose.onNodeWithText("Type the number instead").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(SCANNED_WRAPS)
        compose.onNode(hasText("Look up") and hasAnyAncestor(isDialog())).performClick()
        waitFor("No better than yours")
        // Both stores have answered, so that no row comes in above the one scrolled to.
        waitFor("AH Protein wraps")
        waitFor("Jumbo Low carb wraps 4 stuks")
        waitFor("Santa Maria Tortillawraps Volkorenmeel Original Medium 8 Stuks")
        compose.waitForIdle()
        val last = compose.onNodeWithText("Santa Maria Tortillawraps Volkorenmeel Original Medium 8 Stuks", substring = true)
        last.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("You scanned").assertIsNotDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        // Once the barcode and the stores have answered, the list is long enough for the place it was at.
        waitFor("No better than yours")
        compose.waitUntil(timeoutMillis = 10_000) { runCatching { last.assertIsDisplayed() }.isSuccess }
        compose.onNodeWithText("You scanned").assertIsNotDisplayed()
    }
}
