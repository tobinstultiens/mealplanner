package dev.tobins.mealplanner.app

import androidx.compose.ui.test.onFirst
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.TargetWait
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.accounts.AccountShops
import dev.tobins.mealplanner.app.accounts.ExcludedOffers
import dev.tobins.mealplanner.app.accounts.HealthWeightCard
import dev.tobins.mealplanner.app.accounts.LoggedOut
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.LoginScreen
import dev.tobins.mealplanner.app.accounts.NotificationsCard
import dev.tobins.mealplanner.app.accounts.ProfileScreen
import dev.tobins.mealplanner.app.accounts.ServerSettingsScreen
import dev.tobins.mealplanner.app.accounts.ShoppingCard
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.CompareScreen
import dev.tobins.mealplanner.app.ingredients.CompareSheet
import dev.tobins.mealplanner.app.ingredients.CompareState
import dev.tobins.mealplanner.app.ingredients.CompareUse
import dev.tobins.mealplanner.app.ingredients.SCANNED_LOW_CARB
import dev.tobins.mealplanner.app.ingredients.SCANNED_WRAPS
import dev.tobins.mealplanner.app.ingredients.ScanAlternativesScreen
import dev.tobins.mealplanner.app.ingredients.ScanAlternativesState
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.LabelPhotoReader
import dev.tobins.mealplanner.app.ingredients.NewFoodScreen
import dev.tobins.mealplanner.app.ingredients.PhotoResult
import dev.tobins.mealplanner.nutrition.LabelNutrient
import dev.tobins.mealplanner.nutrition.LabelReading
import dev.tobins.mealplanner.nutrition.ReadAmount
import dev.tobins.mealplanner.app.ingredients.ProductScreen
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.recipes.CookMode
import dev.tobins.mealplanner.app.recipes.CookProgress
import dev.tobins.mealplanner.app.recipes.CookingSiteChoices
import dev.tobins.mealplanner.app.recipes.DraftRow
import dev.tobins.mealplanner.app.recipes.FoodSheet
import dev.tobins.mealplanner.app.recipes.toDraft
import dev.tobins.mealplanner.app.recipes.LocalRecipeImages
import dev.tobins.mealplanner.app.recipes.CopyOneOfMine
import dev.tobins.mealplanner.app.recipes.RecipeMenu
import dev.tobins.mealplanner.app.recipes.PhotoMenu
import dev.tobins.mealplanner.app.recipes.PhotoMenuActions
import dev.tobins.mealplanner.app.recipes.RecipeMenuActions
import dev.tobins.mealplanner.app.recipes.RecipeUndo
import dev.tobins.mealplanner.app.recipes.RecipeUndoOffer
import dev.tobins.mealplanner.app.recipes.EmptyGroupQuestion
import dev.tobins.mealplanner.app.recipes.GroupNaming
import dev.tobins.mealplanner.app.ingredients.BarcodeTakenQuestion
import dev.tobins.mealplanner.app.recipes.RecipeDraft
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.recipes.RecipeImages
import dev.tobins.mealplanner.app.recipes.NewRecipeWays
import dev.tobins.mealplanner.app.recipes.RecipesPart
import dev.tobins.mealplanner.app.recipes.newRecipeWays
import dev.tobins.mealplanner.app.recipes.PasteRecipeScreen
import dev.tobins.mealplanner.app.recipes.AnswersOpened
import dev.tobins.mealplanner.app.recipes.AskAssistantScreen
import dev.tobins.mealplanner.recipes.pasted.RecipeReader
import dev.tobins.mealplanner.app.recipes.RecipePageScreen
import dev.tobins.mealplanner.app.recipes.LONG_NAME
import dev.tobins.mealplanner.app.recipes.withTitle
import dev.tobins.mealplanner.app.recipes.RecipesTab
import dev.tobins.mealplanner.app.recipes.withUnlinkedLine
import dev.tobins.mealplanner.app.recipes.copied
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import dev.tobins.mealplanner.app.recipes.SiteChoice
import dev.tobins.mealplanner.app.recipes.announceAdded
import dev.tobins.mealplanner.app.recipes.recipe
import dev.tobins.mealplanner.app.recipes.recipes
import dev.tobins.mealplanner.app.shopping.AlwaysChoice
import dev.tobins.mealplanner.app.shopping.FoodChoice
import dev.tobins.mealplanner.app.shopping.FoodChosen
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import dev.tobins.mealplanner.app.shopping.ShoppingScreen
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.shopping.shoppingServer
import dev.tobins.mealplanner.app.tracking.KeptWeightNote
import dev.tobins.mealplanner.app.tracking.DiaryScreen
import dev.tobins.mealplanner.app.tracking.logFoodUsual
import dev.tobins.mealplanner.app.tracking.sampleUsual
import dev.tobins.mealplanner.app.tracking.LogFoodScreen
import dev.tobins.mealplanner.app.tracking.LogFoodState
import dev.tobins.mealplanner.app.tracking.Pick
import dev.tobins.mealplanner.app.tracking.ProgressScreen
import dev.tobins.mealplanner.app.tracking.TrackingMsg
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.DiscardQuestion
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MealPlannerTheme
import dev.tobins.mealplanner.app.ui.OverlayHost
import dev.tobins.mealplanner.app.ui.appClock
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.focusRing
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Weighed for two weeks with six days logged in full: the weight's rate is known, the advice on the target waits. */
private val tooFewDays = WeightLog(
    listOf(WeightEntry("2026-11-04", 82.5, 82.5), WeightEntry("2026-11-11", 82.4, 82.4), WeightEntry("2026-11-18", 82.1, 82.3)),
    actualKgPerWeek = null,
    suggestion = null,
    lossKgPerWeek = 0.2,
    basis = TargetBasis(fullDays = 6, fullDaysNeeded = 10, fullDayKcal = 1240, foodMissing = true),
)

/** The same weighings with enough days logged, by a weight that jumps too much to go by. */
private val notSure = tooFewDays.copy(
    basis = TargetBasis(fullDays = 11, fullDaysNeeded = 10, fullDayKcal = 1240, weeks = 2, eatenKcal = 2084, lossKgPerWeek = 0.2, usedKcal = 2304, marginKcal = 452, unsure = true),
)

/** The same weighings with enough days logged, of who eats the target and loses as meant. */
private val targetFits = tooFewDays.copy(
    actualKgPerWeek = 0.47,
    lossKgPerWeek = 0.47,
    basis = TargetBasis(fullDays = 13, fullDaysNeeded = 10, fullDayKcal = 1240, weeks = 3, eatenKcal = 2084, lossKgPerWeek = 0.47, usedKcal = 2601, marginKcal = 150),
)

/** The same weighings of who gained a little on 2200 kcal a day: the target that fits is 1600, and what was eaten holds the step back. */
private val firstStep = tooFewDays.copy(
    suggestion = TargetSuggestion(2100, 1950, -0.05, 0.5, fittingKcal = 1600, eatenLatelyKcal = 2200),
    lossKgPerWeek = -0.05,
    basis = TargetBasis(fullDays = 12, fullDaysNeeded = 10, fullDayKcal = 1240, weeks = 2, eatenKcal = 2200, lossKgPerWeek = -0.05, usedKcal = 2145, marginKcal = 160),
)

/** The same without a suggestion, as the target is new, and as more than it is eaten. */
private val newTarget = firstStep.copy(suggestion = null, basis = firstStep.basis?.copy(wait = TargetWait.NOT_IN_DIARY_YET))
private val ateMore = firstStep.copy(suggestion = null, basis = firstStep.basis?.copy(wait = TargetWait.EATING_MORE))

/** The same weighings of an account without a profile. */
private val noProfile = tooFewDays.copy(basis = null, profileMissing = true)

/** One way of looking at a screen: light or dark, how wide the phone is, and the font scale in the settings. */
data class Look(val dark: Boolean, val widthDp: Int, val fontScale: Float) {
    val name get() = "${if (dark) "dark" else "light"}-${widthDp}dp-x$fontScale"
}

/** A shopping session over [api] on a device of its own, for the "Not this ingredient" list of Settings. */
@Composable
private fun rememberSession(api: ApiClient): ShoppingSession {
    val scope = rememberCoroutineScope()
    return remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(MemorySettingsStorage())) }
}

/** The "Not this ingredient" list of Settings' Shopping card ([ExcludedOffers]), with what the server lists. */
@Composable
private fun excludedOffers(api: ApiClient) {
    val exclusions = rememberSession(api).exclusions
    Column(Modifier.padding(16.dp)) { ExcludedOffers(exclusions, remember { SnackbarHostState() }) }
}

@Composable
private fun shopping(api: ApiClient) {
    val scope = rememberCoroutineScope()
    val session = remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(MemorySettingsStorage())) }
    ShoppingScreen(session, onCompare = {})
}

/**
 * The Shopping card of Settings of an account that shops at every store, where an extra one must save [least] (issue 786). A
 * change is not saved: the server can't be reached.
 */
@Composable
private fun shoppingCard(least: Double) {
    val storage = MemorySettingsStorage().also { it.saveLeastSaving(least) }
    val shops = remember { AccountShops(storage, { throw java.io.IOException("offline") }, { it }) }
    Column(Modifier.padding(16.dp)) { ShoppingCard(shops, remember { SnackbarHostState() }, exclusions = null) }
}

/** One stop, Jumbo: what is on offer at the other stores is under "Any store" (issue 786). Nothing is suggested, so that the picture is of the list. */
private fun oneStop(backend: FakeBackend) {
    backend.stockedUp += listOf(31L, 32L, 33L)
    backend.stops = setOf(Store.JUMBO)
}

/** Two stops, Jumbo and Lidl. */
private fun twoStops(backend: FakeBackend) {
    oneStop(backend)
    backend.stops += Store.LIDL
}

/** The comparison with "tortilla wraps" asked, both stores switched on. */
private val comparing = CompareState.Place(typed = "tortilla wraps", word = "tortilla wraps")

/** The comparison with three products ticked (the protein wraps, the long-named wholegrain and the low carb) and put side by side. */
private val sideBySide = comparing.copy(ticked = listOf("AH:441215", "JUMBO:81319ZK", "JUMBO:778049ZK"), sheet = CompareSheet.SideBySide)

@Composable
private fun compare(api: ApiClient, place: CompareState.Place = comparing, fromRecipe: Boolean = false, fromRow: Boolean = false) =
    CompareScreen(
        api, onBack = {}, start = place,
        use = when {
            fromRecipe -> CompareUse(RecipesMsg.EDITOR_COMPARE_USE, countedOnly = true) { _, _ -> }
            fromRow -> CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { _, _ -> }
            else -> null
        },
    )

/**
 * The scan in the shop (issue 709) with [barcode] read: no camera (it is closed once a barcode is read), "To the shopping
 * list" as the app has it.
 */
@Composable
private fun scanAlternatives(api: ApiClient, barcode: String) = ScanAlternativesScreen(
    api, onBack = {}, start = ScanAlternativesState.Place(barcode = barcode), scanner = null,
    use = CompareUse(ShoppingMsg.TO_THE_LIST, countedOnly = false) { _, _ -> },
)

/**
 * The spinach of the list goes by AH's fresh spinach (issue 683): two bags of 300 g for the 430 g the picks need. The red
 * peppers go by AH's three, so that their need in pieces shows under a product (issue 783).
 */
private fun spinachTaken(backend: FakeBackend) {
    backend.shoppingProducts[8] = ShoppingProduct(Store.AH, "200301", "AH Verse spinazie", "300 g", 1.99, "2026-11-18T09:00:00Z", packs = 2, price = 3.98)
    backend.shoppingProducts[9] = ShoppingProduct(Store.AH, "200302", "AH Rode paprika", "3 stuks", 2.29, "2026-11-18T09:00:00Z", packs = 2, price = 4.58)
}

/** The list says what it costs (issue 787), with two foods added from "Probably at home" and an own item, which has no price. */
private fun priced(backend: FakeBackend) {
    pinchesAdded(backend)
    backend.prices = true
    backend.ownItems += ShoppingRow("x:1", "Coffee", "Other")
}

/** The list says what it costs, and every row has a price: the spinach that of the product taken for it. The oats' offers are elsewhere. */
private fun allPriced(backend: FakeBackend) {
    spinachTaken(backend)
    twoStops(backend)
    backend.prices = true
}

/** Ticked rows that need more (issue 816), on a list that says what it costs. */
private fun pricedStillToBuy(backend: FakeBackend) {
    backend.grownNeeds = true
    backend.prices = true
    backend.stockedUp += listOf(31L, 32L, 33L)
}

/** The picks need pinches too, which are probably at home (issue 782); nothing is suggested, so that the picture is of the list. */
private fun withPinches(backend: FakeBackend) {
    backend.pinches = true
    backend.stockedUp += listOf(31L, 32L, 33L)
}

/** The picks need [withPinches], of which the sugar and the soy sauce were put on the list. */
private fun pinchesAdded(backend: FakeBackend) {
    withPinches(backend)
    backend.toBuy += listOf(41L, 43L)
}

/**
 * What is set for every week (issue 784): feta and soy sauce are always bought, the oats and sugar always at home, of which the
 * sugar was put on this week's list all the same.
 */
private fun alwaysSet(backend: FakeBackend) {
    withPinches(backend)
    backend.shoppingAlways += mapOf(2L to ShoppingAlways.BUY, 41L to ShoppingAlways.BUY, 6L to ShoppingAlways.AT_HOME, 43L to ShoppingAlways.AT_HOME)
    backend.toBuy += 43L
}

/** The sheet of a food on the list (issue 784), as it opens over the list: of the spinach with a product taken and nothing set, or of [row]. */
@Composable
private fun alwaysSheet(
    row: ShoppingRow = ShoppingRow("i8", "Spinach", "Vegetables", product = ShoppingProduct(Store.AH, "200301", "AH Verse spinazie", "300 g", 1.99)),
    online: Boolean = true,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) { AlwaysChoice(row, online, enabled = online, {}, {}, {}) }
    }
}

/** The picks need light mayo, a line linked to no food (issue 795), and the account has the foods the sheet offers for it. */
private fun lightMayo(backend: FakeBackend) {
    backend.unlinkedLine = true
    backend.catalogue += mayoFoods.takeLast(2)
}

private val lightMayoRow = ShoppingRow("t:light mayo", "Light mayo", "Other", grams = 50.0)
private val mayoFoods = listOf("Chicken thigh fillet", "Greek yoghurt", "Milk, light", "Mayonnaise").mapIndexed { index, name ->
    Ingredient(60L + index, name, null, null, null, null, null, isStaple = false)
}

/** The sheet "Which food is …?" (issue 795) with [query] typed, or with [chosen] picked and to be confirmed, as it opens over the list. */
@Composable
private fun foodChoice(query: String = "", chosen: Ingredient? = null, row: ShoppingRow = lightMayoRow, online: Boolean = true, foods: Load<List<Ingredient>> = Load.Ready(mayoFoods)) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            if (chosen == null) FoodChoice(row, foods, query, {}, online, {}, {}, {}) else FoodChosen(row, chosen, online, {}, {}, {})
        }
    }
}

/** A long text and a long name, as recipes and stores have them. */
private val longRow = lightMayoRow.copy(key = "t:sun-dried tomatoes in oil or roasted red peppers", name = "Sun-dried tomatoes in oil or roasted red peppers")
private val longFood = Ingredient(70, "Zongedroogde tomaten in zonnebloemolie met knoflook en oregano", null, null, null, null, null, isStaple = false)

/** The sugar, always at home, as "Probably at home" opens its sheet. */
private val sugarAtHome = ShoppingRow("i43", "Sugar", "Baking", grams = 2.0, atHome = true, always = ShoppingAlways.AT_HOME)

/** The oats go by a product Jumbo no longer lists (issue 683): the row shows its last price, of 4 November. */
private fun oatsGone(backend: FakeBackend) {
    spinachTaken(backend)
    backend.shoppingProducts[6] = ShoppingProduct(
        Store.JUMBO, "123456PAK", "Jumbo Havermout Grof 500 g", "500 g", 0.99, "2026-11-04T09:00:00Z", stored = false, packs = 1, price = 0.99,
    )
}

/** The account's verdicts (issue 681): the low carb wraps, first by best mix, "Not again"; the protein wraps "Good". */
private fun judged(backend: FakeBackend) {
    backend.productVerdicts["JUMBO:778049ZK"] = ProductVerdict.NOT_AGAIN
    backend.productVerdicts["AH:441215"] = ProductVerdict.GOOD
}

/** A saved profile with its own targets, for the profile screen, and the planner's fields it no longer shows (issue 478). */
private val sampleProfile = Profile(
    82.5, 180.0, 40, Sex.MALE, ActivityLevel.LIGHT, likes = listOf("Korean", "spicy"), dislikes = listOf("mushroom"),
    minPortions = 1.0, maxPortions = 1.75, priority = PlanPriority.FIBRE, fibreOverrideG = 35, carbsOverrideG = 220, fatOverrideG = 65,
)

/**
 * The recipe editor's sheet "Which food is …?" (issue 534) for the coriander of the taken stew, which means nothing: the
 * search with its word, the NEVO food it finds, a new product named so, and "Leave it out of the numbers". On the sheet's
 * surface, as it opens over the editor (a sheet is a window of its own, which the picture does not take).
 */
@Composable
private fun foodSheet(api: ApiClient) {
    val catalogue by produceState(emptyList<dev.tobins.mealplanner.api.Ingredient>()) { value = api.ingredients() }
    val row by produceState<DraftRow?>(null) { value = api.recipe(4).toDraft().rows.single { it.text == "coriander" } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        row?.let { FoodSheet(api, it, catalogue, enabled = true, onPick = {}, onLeaveOut = {}, onNewProduct = {}, onCancel = {}) }
    }
}

/**
 * The recipe editor's dialog of the group [name], with "Remove group" when [removable]; of "New group" for none. A dialog is a
 * window of its own, so this is its content on the dialog's surface, kept 24 dp from the sides as the dialog's window is.
 */
@Composable
private fun groupDialog(name: String?, removable: Boolean) {
    val t = LocalStrings.current
    val title = if (name == null) t(RecipesMsg.EDITOR_NEW_GROUP) else t(RecipesMsg.EDITOR_GROUP_TITLE, name)
    Box(Modifier.padding(24.dp)) {
        Surface(shape = androidx.compose.material3.AlertDialogDefaults.shape, color = MaterialTheme.colorScheme.surfaceContainer) {
            GroupNaming(title, name.orEmpty(), {}, {}, {}, if (removable) ({}) else null)
        }
    }
}

/**
 * A protein bar as its form shows it (issue 351): the values of its label per 100 g, its fibre not given, salt as the label
 * has it, and two portions.
 */
private val proteinBar = dev.tobins.mealplanner.api.Ingredient(
    40, "Protein bar chocolate", null, null, null, null, null, false,
    label = dev.tobins.mealplanner.api.LabelNutrition(
        dev.tobins.mealplanner.api.FoodBasis.PER_100_G,
        dev.tobins.mealplanner.api.Nutrition(380.0, 31.0, 14.0, 6.5, 32.0, 3.2, null, dev.tobins.mealplanner.nutrition.Salt.sodiumMg(0.48)),
    ),
    portions = listOf(dev.tobins.mealplanner.api.Portion("bar", grams = 45.0), dev.tobins.mealplanner.api.Portion("half bar", grams = 22.5)),
)

/** The cooking-site dialog's body on a server that offers its site, with [choice] made and [url] typed. */
@Composable
private fun cookingSiteChoices(choice: SiteChoice, url: String) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(RecipesMsg.COOKING_SITE), style = MaterialTheme.typography.headlineSmall)
        CookingSiteChoices(true, "https://github.com/example/cooking.git", choice, {}, url, {}, error = null)
    }
}

/** The snackbar of a recipe added with ingredients to link, shown the way [announceAdded] shows it. */
@Composable
private fun addedSnackbar() {
    val t = LocalStrings.current
    val host = remember { SnackbarHostState() }
    LaunchedEffect(host) {
        host.announceAdded(t, t(RecipesMsg.ADDED_ONE, "Asperge soup"), unlinked = 1, onUndo = {})
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { AppSnackbarHost(host) }
}

@Composable
private fun removedWeighIn() {
    val t = LocalStrings.current
    val host = remember { SnackbarHostState() }
    LaunchedEffect(host) { host.showSnackbar(t(TrackingMsg.WEIGHING_REMOVED, dayLabel("2026-11-12", t.locale)), actionLabel = t(CommonMsg.UNDO)) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) { KeptWeightNote {} }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { AppSnackbarHost(host) }
    }
}

/** Controls of three kinds; the test gives the one tagged [FOCUSED] keyboard focus, to see the ring on each. */
@Composable
private fun focusRing(focused: Int) {
    // Controls only take focus when the last input was the keyboard, as when someone tabs through the screen.
    @OptIn(ExperimentalComposeUiApi::class)
    LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
    fun Modifier.tagged(index: Int) = if (index == focused) testTag(FOCUSED) else this
    Column(Modifier.fillMaxSize().focusRing().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onClick = {}, Modifier.tagged(0)) { Text("Save") }
        OutlinedButton(onClick = {}, Modifier.tagged(1)) { Text("Cancel") }
        Row { IconButton(onClick = {}, Modifier.tagged(2)) { Icon(AppIcons.Edit, contentDescription = "Edit") } }
    }
}

private const val FOCUSED = "focused"

/** The whole app as it starts for someone who is logged in: the bottom bar lives here, not in a screen. */
@Composable
private fun shell(settings: ServerSettings, language: AppLanguage = AppLanguage.ENGLISH) {
    val storage = remember {
        MemorySettingsStorage().also {
            it.saveSession(Session("token", expiresAt = Long.MAX_VALUE))
            it.saveAppLanguage(language)
        }
    }
    val launcher = remember {
        object : LoginLauncher {
            override fun redirectUri(serverUrl: String) = serverUrl

            override fun open(url: String) = Unit
        }
    }
    val scope = rememberCoroutineScope()
    App(settings, storage, launcher, remember { LoginExchange(storage, scope) })
}

/**
 * A screen under test and the sample data it gets. [heightDp] is the height of the picture: a
 * screen that scrolls gets a tall one, so what is lower down is checked too. The `empty` flags
 * leave that list of the fake backend empty; [profile] is the one the fake backend holds.
 */
enum class Shot(
    val emptyWeek: Boolean = false,
    val emptyRecipes: Boolean = false,
    /** The screen in Dutch (the others are English), for a screen whose texts are longer there. */
    val dutch: Boolean = false,
    val heightDp: Int = 640,
    val profile: Profile? = null,
    /** A width of its own instead of the looks' (360 and 411 dp), for a phone narrower than the design draws. */
    val widthDp: Int? = null,
    /** A font scale of its own instead of the look's, for a size a screen must survive that the looks do not cover. */
    val fontScale: Float? = null,
    /** The fake backend for writing recipes (issue 342): a catalogue with foods, foods to add, the stew taken with its groups. */
    val writing: Boolean = false,
    /** The fake backend without a weigh-in and without anything logged this week, as an account that has just begun. */
    val emptyProgress: Boolean = false,
    /** The fake backend's diary of three groups (issue 466). */
    val diary: Boolean = false,
    /** The fake backend's lists for the log-food screen (issue 468): six recent foods, three combos and three recipes. */
    val logFood: Boolean = false,
    /** Texts to type before the [taps], each into the text field labelled with the first of the pair. */
    val types: List<Pair<String, String>> = emptyList(),
    /** Texts to type into fields that carry a description instead of a label (the new-food form's), each into the field with the first of the pair. */
    val fills: List<Pair<String, String>> = emptyList(),
    /** Texts to tap in turn once each is shown, each with a text to wait for after it, such as a dialog's or a snackbar's. */
    val taps: List<Pair<String, String>> = emptyList(),
    /** Texts to type after the [taps], as [fills]: into a field that a tap opened (the editor's search). */
    val fillsAfter: List<Pair<String, String>> = emptyList(),
    /** Descriptions of buttons that carry no text (a plus), pressed in turn once each is shown, each with a text to wait for after it. */
    val presses: List<Pair<String, String>> = emptyList(),
    /** Texts to tap in turn after the [presses], as [taps]: what a press opened (the scanner's sheet). */
    val tapsAfter: List<Pair<String, String>> = emptyList(),
    /** A text the picture must show, waited for before it is taken: one that comes from the last answer the screen needs. */
    val shows: String? = null,
    /** A second such text, for a screen whose last answers come from two stores, each asked on its own. */
    val showsToo: String? = null,
    /**
     * Framed as `App.kt` frames a screen: in the theme without a Surface around it, under an [OverlayHost], so that a layer
     * the screen asks for (the amount sheet) is drawn by the host as in the app, not in place.
     */
    val inApp: Boolean = false,
    /** What the fake backend is given before the screen loads, such as the recipes picked for the week. */
    val setup: (FakeBackend) -> Unit = {},
    /** A text scrolled into view last, so that the picture shows the screen scrolled down (the editor's slim bar), with a text to wait for then. */
    val scrollTo: Pair<String, String>? = null,
    /** Whether the screen's scrolling part is scrolled to its end last, so that the picture shows its last card whole. */
    val scrolledToEnd: Boolean = false,
    val content: @Composable (ApiClient, ServerSettings) -> Unit,
) {
    // The diary (issue 466): a day of three groups with the ring and the bars, in both languages;
    // the empty day (no entries, the targets) and a day without targets are the same screen with less in it.
    DIARY(diary = true, heightDp = 1500, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_NL(diary = true, dutch = true, heightDp = 1500, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_PICKS(diary = true, heightDp = 2000, shows = "Dinner picks this week", setup = { it.pickedRecipes += listOf(4L to 3, 2L to 2, 5L to 1) }, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_PICKS_NL(diary = true, dutch = true, heightDp = 2000, shows = "Dinerkeuzes van deze week", setup = { it.pickedRecipes += listOf(4L to 3, 2L to 2, 5L to 1) }, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    // "Usual around 10:00" with a food, a portion and a combo (issue 522), and the bar with "Undo" after "Log" on the apple, whose row then shows a check and "Logged" (issue 574).
    DIARY_USUAL(diary = true, heightDp = 1900, shows = "Usual around 10:00", setup = { it.usual = sampleUsual }, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_USUAL_NL(diary = true, dutch = true, heightDp = 1900, shows = "Gewoonlijk rond 10:00", setup = { it.usual = sampleUsual }, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_UNDO(
        diary = true, heightDp = 1900, shows = "Usual around 10:00", setup = { it.usual = sampleUsual },
        presses = listOf("Log Apple" to "Logged Apple · 78 kcal"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    DIARY_UNDO_NL(
        diary = true, dutch = true, heightDp = 1900, shows = "Gewoonlijk rond 10:00", setup = { it.usual = sampleUsual },
        presses = listOf("Apple loggen" to "Apple gelogd · 78 kcal"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    DIARY_EMPTY(heightDp = 700, content = { api, _ -> DiaryScreen(api, {}, {}) }),
    // The diary's scanner (issue 523): the round scan button beside "Log food"; the scanner with the sheet of a product the
    // account has, which the fake camera reads at once, in English, Dutch and at twice the font; the foods waiting after "Add, scan next".
    DIARY_SCAN_BUTTON(diary = true, heightDp = 700, content = { api, _ -> DiaryScreen(api, {}, {}, remember { SeeingScanner(sees = false) }) }),
    SCAN_SHEET(
        diary = true, writing = true, inApp = true, heightDp = 760, presses = listOf("Scan a barcode" to "Add, scan next"),
        content = { api, _ -> DiaryScreen(api, {}, {}, remember { SeeingScanner() }) },
    ),
    SCAN_SHEET_NL(
        diary = true, writing = true, inApp = true, dutch = true, heightDp = 760, presses = listOf("Streepjescode scannen" to "Toevoegen, volgende scannen"),
        content = { api, _ -> DiaryScreen(api, {}, {}, remember { SeeingScanner() }) },
    ),
    SCAN_SHEET_X2(
        diary = true, writing = true, inApp = true, fontScale = 2.0f, heightDp = 1100, presses = listOf("Scan a barcode" to "Add, scan next"),
        content = { api, _ -> DiaryScreen(api, {}, {}, remember { SeeingScanner() }) },
    ),
    SCAN_WAITING(
        diary = true, writing = true, inApp = true, heightDp = 760,
        presses = listOf("Scan a barcode" to "Add, scan next"), tapsAfter = listOf("Add, scan next" to "Scan the next one, or log these"),
        content = { api, _ -> DiaryScreen(api, {}, {}, remember { SeeingScanner() }) },
    ),
    // An entry pressed (issue 524): the amount sheet with its amount selected, the keys, gram or the portion, and "Remove", "Move,
    // copy" and "Save", drawn by the app's OverlayHost; in Dutch and at twice the font. The meal's menu behind its three dots, and
    // the bar with "Undo" after "Copy to tomorrow".
    DIARY_ENTRY_SHEET(diary = true, inApp = true, heightDp = 900, taps = listOf("Hummus" to "Move, copy"), content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_ENTRY_SHEET_NL(diary = true, inApp = true, dutch = true, heightDp = 900, taps = listOf("Hummus" to "Verplaats, kopieer"), content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_ENTRY_SHEET_X2(diary = true, inApp = true, fontScale = 2.0f, heightDp = 1500, taps = listOf("Hummus" to "Move, copy"), content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_MEAL_MENU(diary = true, inApp = true, heightDp = 900, presses = listOf("More for the meal of 12:30" to "Copy to tomorrow"), content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_MEAL_MENU_NL(
        diary = true, inApp = true, dutch = true, heightDp = 900, presses = listOf("Meer voor de maaltijd van 12:30" to "Kopieer naar morgen"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    DIARY_MEAL_COPIED(
        diary = true, inApp = true, heightDp = 900, presses = listOf("More for the meal of 12:30" to "Copy to tomorrow"),
        tapsAfter = listOf("Copy to tomorrow" to "Copied 3 foods to Thu 19 Nov"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    // Two foods logged through Log food ("Log at"): back on the diary with the bar "Logged 2 foods" and "Undo" (issue 575).
    DIARY_LOGGED_SEVERAL(
        diary = true, writing = true, logFood = true, inApp = true, heightDp = 900,
        taps = listOf("Log food" to "Tap + on a food"),
        presses = listOf("Add Apple" to "78 kcal picked", "Add Skyr, plain" to "267 kcal picked"),
        // The ring shows the day with the two foods in it once the reload after the log has answered; the picture waits for that.
        tapsAfter = listOf("Log at 10:30" to "1220 of 2100"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    // A tap on an entry of a food of the account's own offers "Edit food" in its sheet (issue 501).
    DIARY_ENTRY_EDIT(diary = true, writing = true, inApp = true, heightDp = 1500, taps = listOf("Protein bar chocolate" to "Edit food"), content = { api, _ -> DiaryScreen(api, {}, {}) }),
    DIARY_ENTRY_EDIT_NL(
        diary = true, writing = true, inApp = true, dutch = true, heightDp = 1500, taps = listOf("Protein bar chocolate" to "Product wijzigen"),
        content = { api, _ -> DiaryScreen(api, {}, {}) },
    ),
    // The log-food screen (issue 468): the three lists with something picked from each, in English, in Dutch and at the largest font.
    LOG_FOOD_RECENT(
        writing = true, logFood = true, heightDp = 900,
        presses = listOf("Add Apple" to "78 kcal picked", "Add Skyr, plain" to "267 kcal picked"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_RECENT_NL(
        writing = true, logFood = true, dutch = true, heightDp = 900,
        presses = listOf("Voeg Apple toe" to "78 kcal gekozen", "Voeg Skyr, plain toe" to "267 kcal gekozen"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_RECENT_X2(
        writing = true, logFood = true, fontScale = 2.0f, heightDp = 1500,
        presses = listOf("Add Apple" to "78 kcal picked"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // A food picked in two units that cannot be added (200 g and 2 scoop of unknown weight), its row saying both amounts.
    LOG_FOOD_TWO_AMOUNTS(
        writing = true, logFood = true, heightDp = 900, shows = "200 g + 2 scoop",
        content = { api, _ ->
            val picks = listOf(Pick.OfFood(303, 200.0, "g"), Pick.OfFood(303, 2.0, "scoop"))
            LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, LogFoodState.Place(FakeBackend.TODAY, "10:30", picks = picks))
        },
    ),
    // The first list with "Usual around 10:00" above the foods logged lately (issue 527): the skyr and the combo are usual, the skyr not shown again below.
    LOG_FOOD_USUAL(
        writing = true, logFood = true, heightDp = 900, shows = "Usual around 10:00", setup = { it.usual = logFoodUsual },
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // The amount sheet (issue 521): a food counted in bars opened from its name, the bar of last time selected; at twice the
    // font; and in Dutch, whose texts are longer.
    LOG_FOOD_AMOUNT(
        writing = true, logFood = true, heightDp = 900,
        taps = listOf("Protein bar, caramel" to "Add to the meal"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // The same sheet drawn by the app's OverlayHost, outside the screen's Surface, as on the phone (its text colours come from the host).
    LOG_FOOD_AMOUNT_IN_APP(
        writing = true, logFood = true, heightDp = 900, inApp = true,
        taps = listOf("Protein bar, caramel" to "Add to the meal"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_AMOUNT_NL(
        writing = true, logFood = true, dutch = true, heightDp = 900,
        taps = listOf("Protein bar, caramel" to "Voeg toe aan de maaltijd"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_AMOUNT_X2(
        writing = true, logFood = true, fontScale = 2.0f, heightDp = 1500,
        taps = listOf("Protein bar, caramel" to "Add to the meal"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // The search finds foods of the account, each with its pencil for "Edit food" (issue 501), and a food of the shared catalogue without.
    LOG_FOOD_SEARCH_EDIT(
        writing = true, logFood = true, heightDp = 900, types = listOf("skyr, protein bar, traybake" to "rice"), shows = "Rice white raw",
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // A food found by its name in the other language says that name on its row (issue 775): "rijst" finds "Rice white raw" in English.
    LOG_FOOD_SEARCH_OTHER_NAME(
        writing = true, logFood = true, heightDp = 900, types = listOf("skyr, protein bar, traybake" to "rijst"), shows = "Rijst wit rauw",
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_COMBOS(
        writing = true, logFood = true, heightDp = 900,
        taps = listOf("Combos" to "A combo is a set of foods"), presses = listOf("Add Afternoon snack" to "kcal picked"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    LOG_FOOD_RECIPES(
        writing = true, logFood = true, heightDp = 900,
        taps = listOf("Recipes" to "One serving of a recipe"), presses = listOf("Add Lentil soup with spinach" to "420 kcal picked"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}) },
    ),
    // The short list of the redesign (issue 476): three suggestions to stock up on, a card each for Jumbo, Lidl and AH with
    // the chicken ticked, and "Any store" with an own item; in Dutch, at the largest font, and a week with nothing picked.
    SHOPPING(heightDp = 1500, content = { api, _ -> shopping(api) }),
    SHOPPING_NL(dutch = true, heightDp = 1500, content = { api, _ -> shopping(api) }),
    SHOPPING_X2(fontScale = 2.0f, heightDp = 3350, content = { api, _ -> shopping(api) }),
    // What each stop saves, and the offers of stores that are no stop, named under "Any store" (issue 786).
    SHOPPING_ONE_STOP(heightDp = 1450, shows = "At Lidl", setup = ::oneStop, content = { api, _ -> shopping(api) }),
    SHOPPING_ONE_STOP_NL(dutch = true, heightDp = 1550, shows = "Bij Lidl", setup = ::oneStop, content = { api, _ -> shopping(api) }),
    SHOPPING_ONE_STOP_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 2900, shows = "Bij Lidl", setup = ::oneStop, content = { api, _ -> shopping(api) }),
    SHOPPING_TWO_STOPS(heightDp = 1450, shows = "At AH", setup = ::twoStops, content = { api, _ -> shopping(api) }),
    SHOPPING_TWO_STOPS_NL(dutch = true, heightDp = 1600, shows = "Bij AH", setup = ::twoStops, content = { api, _ -> shopping(api) }),
    // What the rows and the list cost (issue 787): with rows that have no price, one with too few packs for its offer, and one
    // at a price set by hand; where every row has a price; and ticked rows that need more.
    SHOPPING_PRICES(heightDp = 2000, shows = "Total", setup = ::priced, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_NL(dutch = true, heightDp = 2300, shows = "Totaal", setup = ::priced, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 4100, shows = "Totaal", setup = ::priced, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_ALL(heightDp = 1500, shows = "Total", setup = ::allPriced, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_ALL_NL(dutch = true, heightDp = 1600, shows = "Totaal", setup = ::allPriced, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_STILL_TO_BUY(heightDp = 1800, shows = "in\u00A0all", setup = ::pricedStillToBuy, content = { api, _ -> shopping(api) }),
    SHOPPING_PRICES_STILL_TO_BUY_NL(dutch = true, heightDp = 2000, shows = "in\u00A0totaal", setup = ::pricedStillToBuy, content = { api, _ -> shopping(api) }),
    SHOPPING_EMPTY(emptyWeek = true, content = { api, _ -> shopping(api) }),
    // A product taken for a food (issue 683): the spinach goes by AH's, under AH, with its pack and what the row costs by it,
    // in English and Dutch; and the oats by a product Jumbo no longer lists, with the day of its last price.
    SHOPPING_PRODUCT(heightDp = 1500, shows = "AH Verse spinazie", setup = ::spinachTaken, content = { api, _ -> shopping(api) }),
    SHOPPING_PRODUCT_NL(dutch = true, heightDp = 1500, shows = "AH Verse spinazie", setup = ::spinachTaken, content = { api, _ -> shopping(api) }),
    SHOPPING_PRODUCT_GONE(heightDp = 1500, shows = "No longer sold", setup = ::oatsGone, content = { api, _ -> shopping(api) }),
    // What nobody weighs (issue 793): a tin and a drink by their count and volume, and cloves and millilitres needed of packs.
    SHOPPING_BUYING_WORDS(heightDp = 1300, shows = "Sweetcorn", setup = { it.buyingWords = true }, content = { api, _ -> shopping(api) }),
    SHOPPING_BUYING_WORDS_NL(dutch = true, heightDp = 1600, shows = "Sweetcorn", setup = { it.buyingWords = true }, content = { api, _ -> shopping(api) }),
    // Ticked rows that have come to need more than was bought (issue 816), each saying what is still to buy, and one that the
    // pack covers; in English, Dutch and Dutch at the largest font.
    SHOPPING_STILL_TO_BUY(heightDp = 2150, shows = "more", setup = { it.grownNeeds = true }, content = { api, _ -> shopping(api) }),
    SHOPPING_STILL_TO_BUY_NL(dutch = true, heightDp = 2400, shows = "Deels gekocht", setup = { it.grownNeeds = true }, content = { api, _ -> shopping(api) }),
    SHOPPING_STILL_TO_BUY_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 4350, shows = "Deels gekocht", setup = { it.grownNeeds = true }, content = { api, _ -> shopping(api) }),
    // What is probably at home (issue 782): closed, naming the foods; open, with "Add" on each, also in Dutch and in Dutch at the
    // largest font; two of them put on the list, with the way back; and picks that need nothing else.
    SHOPPING_AT_HOME(heightDp = 1500, shows = "Probably at home", setup = ::withPinches, content = { api, _ -> shopping(api) }),
    SHOPPING_AT_HOME_OPEN(heightDp = 1800, setup = ::withPinches, taps = listOf("Probably at home" to "Sugar, 2\u00A0g"), content = { api, _ -> shopping(api) }),
    SHOPPING_AT_HOME_OPEN_NL(dutch = true, heightDp = 2150, setup = ::withPinches, taps = listOf("Waarschijnlijk in huis" to "Sugar, 2\u00A0g"), content = { api, _ -> shopping(api) }),
    SHOPPING_AT_HOME_OPEN_NL_X2(
        dutch = true, fontScale = 2.0f, heightDp = 3450, setup = ::withPinches,
        taps = listOf("Waarschijnlijk in huis" to "Sugar, 2\u00A0g"), content = { api, _ -> shopping(api) },
    ),
    SHOPPING_AT_HOME_ADDED(heightDp = 1800, shows = "Probably at home", setup = ::pinchesAdded, content = { api, _ -> shopping(api) }),
    SHOPPING_ALL_AT_HOME(
        heightDp = 900, shows = "Probably at home", setup = { withPinches(it); it.onlyPinches = true }, content = { api, _ -> shopping(api) },
    ),
    // Foods set for every week (issue 784): what is set on the rows and under "Probably at home", in English, Dutch and Dutch at
    // the largest font; the sheet to choose, from a row with a product and from "Probably at home", and offline; the bar after.
    SHOPPING_ALWAYS(heightDp = 2050, setup = ::alwaysSet, taps = listOf("Probably at home" to "Rolled oats, 350\u00A0g"), content = { api, _ -> shopping(api) }),
    SHOPPING_ALWAYS_NL(dutch = true, heightDp = 2350, setup = ::alwaysSet, taps = listOf("Waarschijnlijk in huis" to "Rolled oats, 350\u00A0g"), content = { api, _ -> shopping(api) }),
    SHOPPING_ALWAYS_NL_X2(
        dutch = true, fontScale = 2.0f, heightDp = 3950, setup = ::alwaysSet,
        taps = listOf("Waarschijnlijk in huis" to "Rolled oats, 350\u00A0g"), content = { api, _ -> shopping(api) },
    ),
    SHOPPING_ALWAYS_SHEET(content = { _, _ -> alwaysSheet() }),
    SHOPPING_ALWAYS_SHEET_NL(dutch = true, content = { _, _ -> alwaysSheet() }),
    SHOPPING_ALWAYS_SHEET_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 1150, content = { _, _ -> alwaysSheet() }),
    SHOPPING_ALWAYS_SHEET_AT_HOME(content = { _, _ -> alwaysSheet(sugarAtHome) }),
    SHOPPING_ALWAYS_SHEET_AT_HOME_NL(dutch = true, content = { _, _ -> alwaysSheet(sugarAtHome) }),
    SHOPPING_ALWAYS_SHEET_LONG_NL(dutch = true, heightDp = 800, content = { _, _ -> alwaysSheet(sugarAtHome.copy(name = longFood.name)) }),
    SHOPPING_ALWAYS_SHEET_OFFLINE(content = { _, _ -> alwaysSheet(sugarAtHome, online = false) }),
    SHOPPING_ALWAYS_DONE(
        heightDp = 1900, setup = ::withPinches,
        taps = listOf("Probably at home" to "Sugar, 2\u00A0g", "Sugar, 2\u00A0g" to "Always buy", "Always at home" to "Sugar: always at home"), content = { api, _ -> shopping(api) },
    ),
    // A row of a line linked to no food (issue 795): it asks which food it is, in English, Dutch and at the largest font; the
    // sheet with the likely foods, a search that finds none, what a choice changes, with long names, without a connection and
    // when the foods could not be loaded; the bar after.
    SHOPPING_WHICH_FOOD(heightDp = 2050, shows = "Which food is this?", setup = ::lightMayo, content = { api, _ -> shopping(api) }),
    SHOPPING_WHICH_FOOD_NL(dutch = true, heightDp = 2500, shows = "Welk voedingsmiddel is dit?", setup = ::lightMayo, content = { api, _ -> shopping(api) }),
    SHOPPING_WHICH_FOOD_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 4500, shows = "Welk voedingsmiddel is dit?", setup = ::lightMayo, content = { api, _ -> shopping(api) }),
    SHOPPING_WHICH_FOOD_SHEET(content = { _, _ -> foodChoice() }),
    SHOPPING_WHICH_FOOD_SHEET_NL(dutch = true, content = { _, _ -> foodChoice() }),
    // A title of several lines is whole, also the longest at 360 dp with font scale 1.3 (issue 818).
    SHOPPING_WHICH_FOOD_SHEET_LONG_NL(dutch = true, heightDp = 800, content = { _, _ -> foodChoice(row = longRow) }),
    SHOPPING_WHICH_FOOD_SHEET_NONE(content = { _, _ -> foodChoice("gochujang") }),
    SHOPPING_WHICH_FOOD_SHEET_NONE_NL(dutch = true, content = { _, _ -> foodChoice("gochujang") }),
    SHOPPING_WHICH_FOOD_SHEET_OFFLINE(content = { _, _ -> foodChoice(online = false) }),
    SHOPPING_WHICH_FOOD_SHEET_FAILED(content = { _, _ -> foodChoice(foods = Load.Failed("The server is busy", 503)) }),
    SHOPPING_WHICH_FOOD_CHOSEN(content = { _, _ -> foodChoice(chosen = mayoFoods.last()) }),
    SHOPPING_WHICH_FOOD_CHOSEN_NL(dutch = true, content = { _, _ -> foodChoice(chosen = mayoFoods.last()) }),
    SHOPPING_WHICH_FOOD_CHOSEN_LONG_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 1200, content = { _, _ -> foodChoice(chosen = longFood, row = longRow) }),
    SHOPPING_WHICH_FOOD_DONE(
        heightDp = 2050, setup = ::lightMayo,
        taps = listOf("Which food is this?" to "Likely", "Mayonnaise" to "Choose this food", "Choose this food" to "Counts as Mayonnaise"),
        content = { api, _ -> shopping(api) },
    ),
    SHOPPING_WHICH_FOOD_DONE_NL(
        dutch = true, heightDp = 2400, setup = ::lightMayo,
        taps = listOf("Welk voedingsmiddel is dit?" to "Waarschijnlijk", "Mayonnaise" to "Kies dit voedingsmiddel", "Kies dit voedingsmiddel" to "Telt als Mayonnaise"),
        content = { api, _ -> shopping(api) },
    ),
    SHOPPING_ALWAYS_DONE_NL(
        dutch = true, heightDp = 2150, setup = ::withPinches,
        taps = listOf("Waarschijnlijk in huis" to "Sugar, 2\u00A0g", "Sugar, 2\u00A0g" to "Altijd kopen", "Altijd in huis" to "Sugar: altijd in huis"), content = { api, _ -> shopping(api) },
    ),
    // The comparison of the stores' products of a word (issue 680): the list, with AH still being asked, per piece, the
    // side-by-side table of three ticked products and a product's sheet, in English and Dutch; the list in Dutch at twice the font.
    COMPARE(heightDp = 1500, shows = "AH Protein wraps", content = { api, _ -> compare(api) }),
    COMPARE_NL(dutch = true, heightDp = 1500, shows = "AH Protein wraps", content = { api, _ -> compare(api) }),
    COMPARE_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 3200, shows = "AH Protein wraps", content = { api, _ -> compare(api) }),
    // The list as a phone of 411 × 891 dp shows it at twice the font, in English and Dutch (issue 757): the bar at the bottom
    // keeps to about a sixth of the height, so the list has the rest.
    COMPARE_X2_PHONE(widthDp = 411, fontScale = 2.0f, heightDp = 891, shows = "AH Protein wraps", content = { api, _ -> compare(api) }),
    COMPARE_NL_X2_PHONE(dutch = true, widthDp = 411, fontScale = 2.0f, heightDp = 891, shows = "AH Protein wraps", content = { api, _ -> compare(api) }),
    COMPARE_ASKING(
        heightDp = 1100, shows = "Jumbo Low carb wraps", setup = { it.ahComparisonAnswer = java.util.concurrent.CountDownLatch(1) },
        content = { api, _ -> compare(api) },
    ),
    COMPARE_ASKING_NL(
        dutch = true, heightDp = 1100, shows = "Jumbo Low carb wraps", setup = { it.ahComparisonAnswer = java.util.concurrent.CountDownLatch(1) },
        content = { api, _ -> compare(api) },
    ),
    COMPARE_PER_PIECE(heightDp = 1500, shows = "AH Protein wraps", content = { api, _ -> compare(api, comparing.copy(perPiece = true)) }),
    COMPARE_SIDE_BY_SIDE(inApp = true, heightDp = 900, shows = "Protein for €1", content = { api, _ -> compare(api, sideBySide) }),
    COMPARE_SIDE_BY_SIDE_NL(inApp = true, dutch = true, heightDp = 900, shows = "Eiwit voor €1", content = { api, _ -> compare(api, sideBySide) }),
    COMPARE_SIDE_BY_SIDE_DRINKS(
        inApp = true, heightDp = 900, shows = "Protein for €1",
        content = { api, _ ->
            compare(api, CompareState.Place(typed = "yoghurt drink", word = "yoghurt drink", ticked = listOf("AH:510010", "JUMBO:510011ZK"), sheet = CompareSheet.SideBySide))
        },
    ),
    COMPARE_PRODUCT(inApp = true, heightDp = 900, shows = "Save to my foods", content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215"))) }),
    COMPARE_PRODUCT_NL(
        inApp = true, dutch = true, heightDp = 900, shows = "Opslaan in mijn producten",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215"))) },
    ),
    // The scan in the shop (issue 709): the plain Jumbo wraps scanned, four products like it better and three not; the low
    // carb wraps, which nothing beats; and a barcode nobody knows, with the field that asks what it is; in English and Dutch.
    SCAN_ALTERNATIVES(heightDp = 1900, shows = "AH Maïs tortilla's", showsToo = "Santa Maria", content = { api, _ -> scanAlternatives(api, SCANNED_WRAPS) }),
    SCAN_ALTERNATIVES_NL(dutch = true, heightDp = 1900, shows = "AH Maïs tortilla's", showsToo = "Santa Maria", content = { api, _ -> scanAlternatives(api, SCANNED_WRAPS) }),
    SCAN_NONE_BETTER(heightDp = 1500, shows = "AH Maïs tortilla's", showsToo = "Santa Maria", content = { api, _ -> scanAlternatives(api, SCANNED_LOW_CARB) }),
    SCAN_NONE_BETTER_NL(dutch = true, heightDp = 1500, shows = "AH Maïs tortilla's", showsToo = "Santa Maria", content = { api, _ -> scanAlternatives(api, SCANNED_LOW_CARB) }),
    SCAN_UNKNOWN(heightDp = 700, shows = "Nobody knows barcode", content = { api, _ -> scanAlternatives(api, "4006381333931") }),
    SCAN_UNKNOWN_NL(dutch = true, heightDp = 700, shows = "Niemand kent streepjescode", content = { api, _ -> scanAlternatives(api, "4006381333931") }),
    // Opened from a recipe's search (issue 682): the product's sheet with "Use in the recipe" as its main button, in English and Dutch.
    COMPARE_PRODUCT_RECIPE(
        inApp = true, heightDp = 900, shows = "Use in the recipe",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215")), fromRecipe = true) },
    ),
    // Opened from a row of the shopping list (issue 683): the product's sheet with "To the shopping list" as its main button.
    COMPARE_PRODUCT_SHOPPING(
        inApp = true, heightDp = 900, shows = "To the shopping list",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215")), fromRow = true) },
    ),
    COMPARE_PRODUCT_SHOPPING_NL(
        inApp = true, dutch = true, heightDp = 900, shows = "Op de boodschappenlijst",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215")), fromRow = true) },
    ),
    COMPARE_PRODUCT_RECIPE_NL(
        inApp = true, dutch = true, heightDp = 900, shows = "Gebruiken in het recept",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("AH:441215")), fromRecipe = true) },
    ),
    // The verdicts (issue 681): the list with a product said "Not again" of, last under its heading, and one liked; the sheet
    // of the one said "Not again" of, in English and Dutch.
    COMPARE_NOT_AGAIN(heightDp = 1800, shows = "You did not like these", setup = ::judged, content = { api, _ -> compare(api) }),
    COMPARE_NOT_AGAIN_NL(dutch = true, heightDp = 1800, shows = "Deze vond je niet lekker", setup = ::judged, content = { api, _ -> compare(api) }),
    // The products named what was searched first, ranked; the others under their heading, without a rank (issue 776).
    COMPARE_NOT_NAMED(
        heightDp = 1800, shows = "Names without all your words",
        content = { api, _ -> compare(api, CompareState.Place(typed = "wraps", word = "wraps")) },
    ),
    COMPARE_NOT_NAMED_NL(
        dutch = true, heightDp = 1800, shows = "Namen zonder al je woorden",
        content = { api, _ -> compare(api, CompareState.Place(typed = "wraps", word = "wraps")) },
    ),
    COMPARE_PRODUCT_VERDICT(
        inApp = true, heightDp = 900, shows = "Tried it? Your verdict is kept for next time", setup = ::judged,
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("JUMBO:778049ZK"))) },
    ),
    COMPARE_PRODUCT_VERDICT_NL(
        inApp = true, dutch = true, heightDp = 900, shows = "Geprobeerd? Je oordeel wordt bewaard voor de volgende keer", setup = ::judged,
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("JUMBO:778049ZK"))) },
    ),
    // A product on offer (issue 696): its promotion text under its pack and price. The list pictures above show it on the Jumbo naturel
    // wraps at every look (360 dp at font 1.3 too); here its sheet, in English and Dutch.
    COMPARE_PROMOTION_SHEET(
        inApp = true, heightDp = 900, shows = "Save to my foods",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("JUMBO:778050ZK"))) },
    ),
    COMPARE_PROMOTION_SHEET_NL(
        inApp = true, dutch = true, heightDp = 900, shows = "Opslaan in mijn producten",
        content = { api, _ -> compare(api, comparing.copy(sheet = CompareSheet.Product("JUMBO:778050ZK"))) },
    ),
    // The Recipes tab's part "My recipes" (issue 533): the search, the filters with their counts, and a row per recipe with its
    // photo or the picture's ground, its numbers or why it is not ranked, and this week's saving. In both languages, with two
    // recipes ticked, and with "To check" chosen.
    RECIPES_MINE(heightDp = 1300, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.MINE) }),
    RECIPES_MINE_NL(dutch = true, heightDp = 1400, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.MINE) }),
    RECIPES_MINE_SELECTING(heightDp = 1300, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.MINE, selected = setOf(3L, 6L)) }),
    RECIPES_MINE_SELECTING_NL(dutch = true, heightDp = 1400, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.MINE, selected = setOf(3L, 6L)) }),
    RECIPES_MINE_TO_CHECK(heightDp = 700, shows = "Bank\u00A0·\u00A05", taps = listOf("To check\u00A0·\u00A01" to "1 ingredient is not counted"), content = { api, _ -> recipesTab(api, RecipesPart.MINE) }),
    // The part "Bank": where its recipes come from with Sync, the sections, and Add on every row; in both languages, and short,
    // as in landscape, in Dutch with the larger font: the header scrolls away with the rows and the sections slide sideways.
    RECIPES_BANK(heightDp = 1100, shows = "My recipes\u00A0·\u00A07", content = { api, _ -> recipesTab(api, RecipesPart.BANK) }),
    RECIPES_BANK_NL(dutch = true, heightDp = 1200, shows = "Mijn recepten\u00A0·\u00A07", content = { api, _ -> recipesTab(api, RecipesPart.BANK) }),
    RECIPES_BANK_SHORT_NL(dutch = true, heightDp = 360, shows = "Mijn recepten\u00A0·\u00A07", content = { api, _ -> recipesTab(api, RecipesPart.BANK) }),
    // The tab's search in the bank (issue 581): a word that matches a bank recipe, in both languages; and one that matches none
    // in the section chosen, which says how many it matches in the others.
    RECIPES_BANK_SEARCH(
        heightDp = 900, fills = listOf("Search a name, an ingredient or a tag" to "chickpea"), shows = "Harissa chickpea stew",
        content = { api, _ -> recipesTab(api, RecipesPart.BANK) },
    ),
    RECIPES_BANK_SEARCH_NL(
        dutch = true, heightDp = 900, fills = listOf("Zoek op naam, ingrediënt of label" to "chickpea"), shows = "Harissa chickpea stew",
        content = { api, _ -> recipesTab(api, RecipesPart.BANK) },
    ),
    RECIPES_BANK_SEARCH_NONE(
        heightDp = 800, fills = listOf("Search a name, an ingredient or a tag" to "vegan"), taps = listOf("Breakfast" to "No match for “vegan” in Breakfast"),
        content = { api, _ -> recipesTab(api, RecipesPart.BANK) },
    ),
    RECIPES_BANK_SEARCH_NONE_NL(
        dutch = true, heightDp = 800, fills = listOf("Zoek op naam, ingrediënt of label" to "vegan"), taps = listOf("Breakfast" to "Niets gevonden voor “vegan” in Breakfast"),
        content = { api, _ -> recipesTab(api, RecipesPart.BANK) },
    ),
    // The sheet "New recipe" opens: the ways to start one that the app has.
    NEW_RECIPE_SHEET(heightDp = 580, content = { _, _ -> newRecipeSheet() }),
    NEW_RECIPE_SHEET_NL(dutch = true, heightDp = 620, content = { _, _ -> newRecipeSheet() }),
    // A recipe of the bank opened (issue 535): the same page, with "Add to my recipes" in the header and no rating or buttons.
    BANK_RECIPE(heightDp = 1700, shows = "Ingredients for", content = { api, _ -> recipePage(api, 9) }),
    BANK_RECIPE_NL(dutch = true, heightDp = 1800, shows = "Ingrediënten voor", content = { api, _ -> recipePage(api, 9) }),
    // My recipes were loaded, then the server could not be reached on a refresh: the list stays, with the line and its Retry below.
    RECIPES_REFRESH_FAILED(heightDp = 1300, content = { api, _ -> recipesRefreshFailed(api) }),
    // The Recipes tab (issue 472): my recipes ranked by the week's offers with one picked, in Dutch, with every store switched off,
    // and with no recipe to rank; and the recipe's page, with a line the app could not count, picked, in Dutch.
    RECIPES_TAB(heightDp = 2200, setup = { it.pickedRecipes += 4L to 2 }, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.WEEK) }),
    RECIPES_TAB_NL(dutch = true, heightDp = 2300, setup = { it.pickedRecipes += 4L to 2 }, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.WEEK) }),
    RECIPES_TAB_NO_STORE(
        heightDp = 700, shows = "Bank\u00A0·\u00A05", taps = listOf("AH" to "Jumbo", "Jumbo" to "Lidl", "Lidl" to "Pick at least one store"),
        content = { api, _ -> recipesTab(api, RecipesPart.WEEK) },
    ),
    RECIPES_TAB_EMPTY(emptyRecipes = true, heightDp = 800, shows = "None of your recipes", content = { api, _ -> recipesTab(api, RecipesPart.WEEK) }),
    RECIPE_PAGE(heightDp = 2100, setup = { it.withUnlinkedLine(4) }, shows = "If you eat it today", content = { api, _ -> recipePage(api, 4) }),
    RECIPE_PAGE_PICKED(heightDp = 2100, setup = { it.withUnlinkedLine(4); it.pickedRecipes += 4L to 2 }, shows = "Picked for this week", content = { api, _ -> recipePage(api, 4) }),
    RECIPE_PAGE_NL(dutch = true, heightDp = 2200, setup = { it.withUnlinkedLine(4) }, shows = "Als je het vandaag eet", content = { api, _ -> recipePage(api, 4) }),
    // A name of 130 characters on a narrow phone at the largest font (issue 828): the whole page, whose name takes many lines;
    // the first screen of it; and scrolled to the last step, with the header that stays, its name cut to two lines.
    RECIPE_PAGE_LONG_NAME(widthDp = 360, fontScale = 2.0f, heightDp = 3300, setup = { it.withTitle(4, LONG_NAME) }, shows = "If you eat it today", content = { api, _ -> recipePage(api, 4) }),
    RECIPE_PAGE_LONG_NAME_FIRST(widthDp = 360, fontScale = 2.0f, setup = { it.withTitle(4, LONG_NAME) }, shows = "If you eat it today", content = { api, _ -> recipePage(api, 4) }),
    RECIPE_PAGE_LONG_NAME_END(widthDp = 360, fontScale = 2.0f, setup = { it.withTitle(4, LONG_NAME) }, shows = "If you eat it today", scrolledToEnd = true, content = { api, _ -> recipePage(api, 4) }),
    RECIPES_EMPTY(emptyRecipes = true, heightDp = 800, shows = "Bank\u00A0·\u00A05", content = { api, _ -> recipesTab(api, RecipesPart.MINE) }),
    // One of my recipes without a photo (issue 538): the place of one says "Add a photo", which opens the photo's choices;
    // in both languages. Those choices are a sheet, Material's own window: their body, with "Remove the photo" for a recipe
    // that has one.
    RECIPE_PAGE_ADD_PHOTO(heightDp = 900, shows = "Add a photo", content = { api, _ -> recipePage(api, 2) }),
    RECIPE_PAGE_ADD_PHOTO_NL(dutch = true, heightDp = 900, shows = "Foto toevoegen", content = { api, _ -> recipePage(api, 2) }),
    RECIPE_PHOTO_MENU(heightDp = 520, content = { _, _ -> photoMenu() }),
    RECIPE_PHOTO_MENU_NL(dutch = true, heightDp = 560, content = { _, _ -> photoMenu() }),
    // The menu of one of my recipes (issue 535), in both languages, and of a recipe that is not a meal. The sheet is Material's
    // own window, which a picture of the screen does not hold: this is its body, as the sheet shows it.
    RECIPE_MENU(heightDp = 520, content = { _, _ -> recipeMenu(isMeal = true) }),
    RECIPE_MENU_NL(dutch = true, heightDp = 560, content = { _, _ -> recipeMenu(isMeal = true) }),
    RECIPE_MENU_NOT_A_MEAL(heightDp = 520, content = { _, _ -> recipeMenu(isMeal = false) }),
    // The bar with "Undo" on the copy's page after "Duplicate", and over "My recipes" after "Delete", in both languages.
    RECIPE_COPIED(heightDp = 900, setup = { it.copied(4) }, shows = "Copy made, open here", content = { api, _ -> recipePage(api, 13, RecipeUndoOffer.Copied(copyId = 13, originalId = 4)) }),
    RECIPE_COPIED_NL(
        dutch = true, heightDp = 900, setup = { it.copied(4) }, shows = "Kopie gemaakt, hier geopend",
        content = { api, _ -> recipePage(api, 13, RecipeUndoOffer.Copied(copyId = 13, originalId = 4)) },
    ),
    RECIPE_DELETED(heightDp = 900, shows = "Deleted Pasta pesto", content = { api, _ -> recipesTab(api, RecipesPart.MINE, offered = RecipeUndoOffer.Deleted(10, "Pasta pesto")) }),
    RECIPE_DELETED_NL(dutch = true, heightDp = 900, shows = "Pasta pesto verwijderd", content = { api, _ -> recipesTab(api, RecipesPart.MINE, offered = RecipeUndoOffer.Deleted(10, "Pasta pesto")) }),
    // "Copy one of mine" asks which recipe; its sheet is Material's own window too, so this is its body.
    COPY_ONE_OF_MINE(heightDp = 900, shows = "Lentil soup", content = { api, _ -> copyOneOfMine(api) }),
    COPY_ONE_OF_MINE_NL(dutch = true, heightDp = 900, shows = "Lentil soup", content = { api, _ -> copyOneOfMine(api) }),
    // The editor (issues 342 and 534) on a recipe taken from the cooking site: two groups, rows that count, salt left out
    // on purpose, a unit of the site's own (the lemon) and a row that means nothing, flagged; the steps, the tags and the
    // footer. Under the name the numbers card (issue 638) of one serving against the profile's 2100 kcal a day, and each
    // counted row's calories and share. In both languages and at the largest font; the empty editor of a new recipe; the
    // card on "Whole recipe"; scrolled down with the slim bar under the title; and the sheet that chooses the food of the
    // flagged row.
    RECIPE_EDITOR(writing = true, heightDp = 2200, profile = sampleProfile, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_NL(writing = true, dutch = true, heightDp = 2300, profile = sampleProfile, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_X2(writing = true, heightDp = 3700, fontScale = 2.0f, profile = sampleProfile, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_EMPTY(writing = true, heightDp = 1300, profile = sampleProfile, shows = "None yet", content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) }),
    RECIPE_EDITOR_EMPTY_NL(writing = true, dutch = true, heightDp = 1400, profile = sampleProfile, shows = "Nog geen", content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) }),
    RECIPE_EDITOR_WHOLE(
        writing = true, heightDp = 900, profile = sampleProfile, shows = "coriander",
        taps = listOf("Whole recipe" to "Whole recipe"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_WHOLE_NL(
        writing = true, dutch = true, heightDp = 900, profile = sampleProfile, shows = "coriander",
        taps = listOf("Hele recept" to "Hele recept"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_SCROLLED(
        writing = true, heightDp = 800, profile = sampleProfile, shows = "coriander",
        scrollTo = "Add a tag" to "One of 2 servings", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_SCROLLED_NL(
        writing = true, dutch = true, heightDp = 800, profile = sampleProfile, shows = "coriander",
        scrollTo = "Label toevoegen" to "Eén van 2 porties", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_SCROLLED_X2(
        writing = true, heightDp = 1600, fontScale = 2.0f, profile = sampleProfile, shows = "coriander",
        scrollTo = "Add a tag" to "One of 2 servings", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_SCROLLED_X2_NL(
        writing = true, dutch = true, heightDp = 1600, fontScale = 2.0f, profile = sampleProfile, shows = "coriander",
        scrollTo = "Label toevoegen" to "Eén van 2 porties", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    // On a phone of 308 dp (narrower than the 360 dp the design draws) at the font scale 1.3: the slim bar with the steps
    // card in view under it (the editor scrolled to its end), no word broken, every number there. In both languages.
    RECIPE_EDITOR_NARROW(
        writing = true, widthDp = 308, heightDp = 1000, profile = sampleProfile, shows = "coriander", scrolledToEnd = true,
        content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_NARROW_NL(
        writing = true, dutch = true, widthDp = 308, heightDp = 1000, profile = sampleProfile, shows = "coriander", scrolledToEnd = true,
        content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_FOOD_SHEET(writing = true, heightDp = 640, shows = "Coriander fresh", content = { api, _ -> foodSheet(api) }),
    RECIPE_EDITOR_FOOD_SHEET_NL(writing = true, dutch = true, heightDp = 640, shows = "Koriander vers", content = { api, _ -> foodSheet(api) }),
    // Adding an ingredient (issue 639), drawn by the app's overlay host as in the app: the search sheet on "Add ingredient"
    // with the foods used lately; an amount and a food typed, with the row that adds them in one press above the foods
    // found; a word that finds nothing. The amount sheet of a food picked (the chicken, which starts as one fillet of its
    // known weight); of a counted row pressed (the spinach in grams), with "Remove from the recipe"; and of a row with a unit
    // of its own (the taken stew's "1 lemon"), which opens in it. A row of the stew, which has groups, has the recipe's own
    // words of the row in a field (issue 657), "Another food" and its group in its sheet; "Another food" opens the search over
    // it. The editor's own picture above shows the recipe's own words ("juiced") under the lemon's name. Each in both languages.
    RECIPE_EDITOR_SEARCH(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    // At twice the font the hint beside the scan button takes two lines, the field growing with it (issue 640).
    RECIPE_EDITOR_SEARCH_X2(
        writing = true, inApp = true, fontScale = 2.0f, heightDp = 1300, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_NL_X2(
        writing = true, dutch = true, inApp = true, fontScale = 2.0f, heightDp = 1700, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_TYPED(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), fillsAfter = listOf("Search a food, or type an amount and a food" to "400 ml coconut milk"),
        tapsAfter = listOf("Or choose another food" to "Coconut milk · 400 ml"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_TYPED_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"),
        fillsAfter = listOf("Zoek een voedingsmiddel, of typ een hoeveelheid en een voedingsmiddel" to "400 ml kokosmelk"),
        tapsAfter = listOf("Of kies een ander voedingsmiddel" to "Coconut milk · 400 ml"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_NOTHING(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), fillsAfter = listOf("Search a food, or type an amount and a food" to "sambal oelek"),
        tapsAfter = listOf("No food under that word. Scan its pack, or add it as a new food." to "New product"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_NOTHING_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"),
        fillsAfter = listOf("Zoek een voedingsmiddel, of typ een hoeveelheid en een voedingsmiddel" to "sambal oelek"),
        tapsAfter = listOf("Geen voedingsmiddel onder dat woord. Scan de verpakking, of voeg het toe als nieuw product." to "Nieuw product"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    // A word typed in the search (issue 682): what it found, and under it the band "Compare at AH and Jumbo" with what becomes
    // of the product chosen there, in both languages (in Dutch at 360 dp and the font 1.3 too, as every light picture is).
    RECIPE_EDITOR_SEARCH_COMPARE(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), fillsAfter = listOf("Search a food, or type an amount and a food" to "greek yoghurt"),
        tapsAfter = listOf("Compare at AH and Jumbo" to "Foods"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_SEARCH_COMPARE_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"),
        fillsAfter = listOf("Zoek een voedingsmiddel, of typ een hoeveelheid en een voedingsmiddel" to "greek yoghurt"),
        tapsAfter = listOf("Vergelijk bij AH en Jumbo" to "Voedingsmiddelen"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    // A pack scanned from the search sheet (issue 640): the diary's camera with the sheet's title, in both languages; a
    // barcode nobody knows, said in the search under the word typed before, in both languages; and a store's product the
    // account does not have yet in its amount sheet, its values from AH.
    RECIPE_EDITOR_SCAN(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), presses = listOf("Scan a barcode" to "Hold the barcode inside the frame"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(sees = false) }) },
    ),
    RECIPE_EDITOR_SCAN_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"), presses = listOf("Streepjescode scannen" to "Houd de streepjescode in het kader"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(sees = false) }) },
    ),
    RECIPE_EDITOR_SCAN_UNKNOWN(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), fillsAfter = listOf("Search a food, or type an amount and a food" to "sambal oelek"),
        presses = listOf("Scan a barcode" to "is not one of your foods"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(barcode = UNKNOWN_BARCODE) }) },
    ),
    RECIPE_EDITOR_SCAN_UNKNOWN_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"),
        fillsAfter = listOf("Zoek een voedingsmiddel, of typ een hoeveelheid en een voedingsmiddel" to "sambal oelek"),
        presses = listOf("Streepjescode scannen" to "is geen van je producten"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(barcode = UNKNOWN_BARCODE) }) },
    ),
    // The same on a server without Open Food Facts (issue 668): the message says it was not asked.
    RECIPE_EDITOR_SCAN_NOT_ASKED(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), fillsAfter = listOf("Search a food, or type an amount and a food" to "sambal oelek"),
        presses = listOf("Scan a barcode" to "was not asked"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(barcode = FakeBackend.OFF_NOT_SET_UP) }) },
    ),
    RECIPE_EDITOR_SCAN_NOT_ASKED_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt"),
        fillsAfter = listOf("Zoek een voedingsmiddel, of typ een hoeveelheid en een voedingsmiddel" to "sambal oelek"),
        presses = listOf("Streepjescode scannen" to "niet gevraagd"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(barcode = FakeBackend.OFF_NOT_SET_UP) }) },
    ),
    RECIPE_EDITOR_SCAN_PRODUCT(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately"), presses = listOf("Scan a barcode" to "Add to the recipe"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, scanner = remember { SeeingScanner(barcode = "8712800035626") }) },
    ),
    RECIPE_EDITOR_AMOUNT(
        writing = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "None yet",
        taps = listOf("Add ingredient" to "Used lately", "Chicken thigh fillet" to "Add to the recipe"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_NL(
        writing = true, dutch = true, inApp = true, heightDp = 800, profile = sampleProfile, shows = "Nog geen",
        taps = listOf("Ingrediënt toevoegen" to "Laatst gebruikt", "Chicken thigh fillet" to "Aan het recept toevoegen"), content = { api, _ -> RecipeEditorScreen(api, null, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_CHANGE(
        writing = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Change the amount"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_CHANGE_NL(
        writing = true, dutch = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Hoeveelheid wijzigen"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_ANOTHER_FOOD(
        writing = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Change the amount", "Another food" to "Used lately"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_ANOTHER_FOOD_NL(
        writing = true, dutch = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Hoeveelheid wijzigen", "Ander voedingsmiddel" to "Laatst gebruikt"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_OWN_UNIT(
        writing = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Lemon" to "Change the amount"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_OWN_UNIT_NL(
        writing = true, dutch = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Lemon" to "Hoeveelheid wijzigen"), content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    // The field of the recipe's own words of a row (issue 657) emptied: the food's name is its hint, and what the row reads as.
    RECIPE_EDITOR_AMOUNT_WORDS_EMPTIED(
        writing = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Change the amount"), fillsAfter = listOf("Written in the recipe as" to ""),
        content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_AMOUNT_WORDS_EMPTIED_NL(
        writing = true, dutch = true, inApp = true, heightDp = 1100, profile = sampleProfile, shows = "coriander",
        taps = listOf("Spinach" to "Hoeveelheid wijzigen"), fillsAfter = listOf("In het recept geschreven als" to ""),
        content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    // The dialog of a group's heading (issue 623): renaming it, with "Remove group" beside Cancel and Save, in both languages;
    // and the dialog of "New group", which has nothing to remove yet.
    RECIPE_EDITOR_GROUP_DIALOG(heightDp = 440, content = { _, _ -> groupDialog("Sauce", removable = true) }),
    RECIPE_EDITOR_GROUP_DIALOG_NL(dutch = true, heightDp = 520, content = { _, _ -> groupDialog("Saus", removable = true) }),
    RECIPE_EDITOR_NEW_GROUP_DIALOG(heightDp = 360, content = { _, _ -> groupDialog(null, removable = false) }),
    // "Ask Claude or ChatGPT" (issue 539): the request with the servings my recipes usually make, the targets of the sample
    // profile and the week's offers on foods my recipes use, as a phone shows it; as tall as the whole request, in English
    // and Dutch; at twice the font. With each other choice of offers (issue 573), "All offers" and "None", in both languages.
    ASK_ASSISTANT(heightDp = 760, profile = sampleProfile, shows = "What I feel like eating:", content = { api, _ -> askAssistant(api) }),
    ASK_ASSISTANT_WHOLE(heightDp = 1950, profile = sampleProfile, shows = "What I feel like eating:", content = { api, _ -> askAssistant(api) }),
    ASK_ASSISTANT_WHOLE_NL(dutch = true, heightDp = 2100, profile = sampleProfile, shows = "Waar ik zin in heb:", content = { api, _ -> askAssistant(api) }),
    ASK_ASSISTANT_X2(fontScale = 2.0f, heightDp = 1000, profile = sampleProfile, shows = "What I feel like eating:", content = { api, _ -> askAssistant(api) }),
    ASK_ASSISTANT_ALL(
        heightDp = 2150, profile = sampleProfile, shows = "What I feel like eating:",
        taps = listOf("All offers" to "Every offer at your stores"), content = { api, _ -> askAssistant(api) },
    ),
    ASK_ASSISTANT_ALL_NL(
        dutch = true, heightDp = 2400, profile = sampleProfile, shows = "Waar ik zin in heb:",
        taps = listOf("Alles" to "Alle aanbiedingen bij je winkels"), content = { api, _ -> askAssistant(api) },
    ),
    // "All offers" when the list of all offers could not be loaded (issue 592): the line says so with Try again, and no request.
    ASK_ASSISTANT_ALL_DOWN(
        heightDp = 760, profile = sampleProfile, shows = "What I feel like eating:",
        setup = { it.rankedOffersDown = true }, taps = listOf("All offers" to "The offers could not be loaded"), content = { api, _ -> askAssistant(api) },
    ),
    ASK_ASSISTANT_ALL_DOWN_NL(
        dutch = true, heightDp = 760, profile = sampleProfile, shows = "Waar ik zin in heb:",
        setup = { it.rankedOffersDown = true }, taps = listOf("Alles" to "De aanbiedingen konden niet worden geladen"), content = { api, _ -> askAssistant(api) },
    ),
    ASK_ASSISTANT_NONE(
        heightDp = 1650, profile = sampleProfile, shows = "What I feel like eating:",
        taps = listOf("None" to "No offers: the request"), content = { api, _ -> askAssistant(api) },
    ),
    ASK_ASSISTANT_NONE_NL(
        dutch = true, heightDp = 1800, profile = sampleProfile, shows = "Waar ik zin in heb:",
        taps = listOf("Geen" to "Geen aanbiedingen: de vraag"), content = { api, _ -> askAssistant(api) },
    ),
    // "Paste a recipe" (issue 536): the paste screen empty, with the design's sample text in both languages, and the editor
    // "Read it" opens with it: filled in, one food to choose; and with a text in which no ingredient was found.
    PASTE_RECIPE_EMPTY(heightDp = 640, content = { api, _ -> PasteRecipeScreen(api, {}, {}, {}) }),
    PASTE_RECIPE(heightDp = 640, fills = listOf("The recipe's text" to pastedSample), content = { api, _ -> PasteRecipeScreen(api, {}, {}, {}) }),
    PASTE_RECIPE_NL(dutch = true, heightDp = 640, fills = listOf("De tekst van het recept" to pastedSample), content = { api, _ -> PasteRecipeScreen(api, {}, {}, {}) }),
    // A link that is refused (an http:// one) says so under the field, and keeps what was typed.
    PASTE_RECIPE_LINK_REFUSED(
        heightDp = 640, fills = listOf("The recipe's text" to "http://recipes.example.org/pasta"),
        taps = listOf("Read it" to "Only links starting with https://"), content = { api, _ -> PasteRecipeScreen(api, {}, {}, {}) },
    ),
    RECIPE_EDITOR_PASTED(
        writing = true, heightDp = 1300, shows = "coriander",
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    // The steps as numbered rows (issue 641): a pasted recipe's three steps with the count in the card's heading, the field
    // for the next one with "Add", and the footer's line of the steps and the time; the third step pressed open, its words a
    // field with "Move up", "Move down" and "Remove" under them. In both languages, and opened in Dutch at twice the font.
    RECIPE_EDITOR_STEPS(writing = true, heightDp = 1800, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) }),
    RECIPE_EDITOR_STEPS_NL(
        writing = true, dutch = true, heightDp = 1900, shows = "coriander",
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_STEP_OPEN(
        writing = true, heightDp = 1900, shows = "coriander", taps = listOf("Stir in the spinach until it wilts." to "Move up"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_STEP_OPEN_NL(
        writing = true, dutch = true, heightDp = 2000, shows = "coriander", taps = listOf("Stir in the spinach until it wilts." to "Omhoog"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_STEP_OPEN_X2_NL(
        writing = true, dutch = true, fontScale = 2.0f, heightDp = 3700, shows = "coriander", taps = listOf("Stir in the spinach until it wilts." to "Omhoog"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    // The card of the time, the photo and the tags (issue 645), scrolled into view: a saved recipe with its photo, its time
    // one of the five choices and two tags; a pasted recipe without a photo, whose 50 minutes are none of the choices. In both
    // languages, and in Dutch at twice the font, the second with the field "Add a tag" opens.
    RECIPE_EDITOR_TIME_PHOTO(
        writing = true, heightDp = 800, profile = sampleProfile, shows = "coriander",
        scrolledToEnd = true, content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_TIME_PHOTO_NL(
        writing = true, dutch = true, heightDp = 800, profile = sampleProfile, shows = "coriander",
        scrolledToEnd = true, content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_TIME_PHOTO_X2_NL(
        writing = true, dutch = true, fontScale = 2.0f, heightDp = 1200, profile = sampleProfile, shows = "coriander",
        scrolledToEnd = true, content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) },
    ),
    RECIPE_EDITOR_NO_PHOTO(
        writing = true, heightDp = 800, shows = "coriander", scrolledToEnd = true,
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_NO_PHOTO_NL(
        writing = true, dutch = true, heightDp = 800, shows = "coriander", scrolledToEnd = true,
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_TAG_FIELD_X2_NL(
        writing = true, dutch = true, fontScale = 2.0f, heightDp = 2900, shows = "coriander", taps = listOf("Label toevoegen" to "Label toevoegen"),
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read(pastedSample)) },
    ),
    RECIPE_EDITOR_PASTED_NO_INGREDIENTS(
        writing = true, heightDp = 800, shows = "No ingredients were found",
        content = { api, _ -> RecipeEditorScreen(api, null, {}, {}, pasted = RecipeReader.read("Toast with butter\nToast the bread.\nPut butter on it.")) },
    ),
    // A product's form (issue 351): its name, the values of its label with one left empty, and two portions. In both
    // languages and at the largest font.
    PRODUCT_FORM(heightDp = 1850, content = { api, _ -> ProductScreen(api, proteinBar, {}, {}) }),
    PRODUCT_FORM_NL(dutch = true, heightDp = 1900, content = { api, _ -> ProductScreen(api, proteinBar, {}, {}) }),
    PRODUCT_FORM_X2(heightDp = 2800, fontScale = 2.0f, content = { api, _ -> ProductScreen(api, proteinBar, {}, {}) }),
    // A new product: what keeps Save off is said in red at its field.
    PRODUCT_FORM_NEW(heightDp = 1600, content = { api, _ -> ProductScreen(api, null, {}, {}) }),
    // A product looked up at AH by name (issue 354), opened as "New product" from the editor's search: what the search
    // found, with brand and pack; then the form filled with the one picked, its source, what AH does not give and its pack
    // as a portion. In both languages and at the largest font.
    PRODUCT_LOOKUP(heightDp = 900, taps = listOf("Look up" to "Optimel · 1 l"), content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") }),
    PRODUCT_LOOKUP_NL(dutch = true, heightDp = 900, taps = listOf("Opzoeken" to "Optimel · 1 l"), content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") }),
    PRODUCT_LOOKUP_X2(heightDp = 1600, fontScale = 2.0f, taps = listOf("Look up" to "Optimel · 1 l"), content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") }),
    PRODUCT_LOOKED_UP(
        heightDp = 1700,
        taps = listOf("Look up" to "Optimel · 1 l", "Optimel Drinkyoghurt framboos" to "Values from AH"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") },
    ),
    PRODUCT_LOOKED_UP_NL(
        dutch = true,
        heightDp = 1700,
        taps = listOf("Opzoeken" to "Optimel · 1 l", "Optimel Drinkyoghurt framboos" to "Waarden van AH"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") },
    ),
    PRODUCT_LOOKED_UP_X2(
        heightDp = 2700,
        fontScale = 2.0f,
        taps = listOf("Look up" to "Optimel · 1 l", "Optimel Drinkyoghurt framboos" to "Values from AH"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, name = "drinkyoghurt") },
    ),
    // The lookup with the scan button of the Android app (issue 356), and after a scan whose camera permission was refused:
    // the line that says so and what to do. The camera's preview is not pictured: the scanner is a fake. Both languages and the largest font.
    PRODUCT_SCAN(heightDp = 760, content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) }),
    PRODUCT_SCAN_NL(dutch = true, heightDp = 760, content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) }),
    PRODUCT_SCAN_X2(heightDp = 1300, fontScale = 2.0f, content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) }),
    PRODUCT_SCAN_REFUSED(
        heightDp = 900,
        taps = listOf("Scan barcode" to "The camera is not allowed"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) },
    ),
    PRODUCT_SCAN_REFUSED_NL(
        dutch = true,
        heightDp = 900,
        taps = listOf("Streepjescode scannen" to "De camera is niet toegestaan"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) },
    ),
    PRODUCT_SCAN_REFUSED_X2(
        heightDp = 1700,
        fontScale = 2.0f,
        taps = listOf("Scan barcode" to "The camera is not allowed"),
        content = { api, _ -> ProductScreen(api, null, {}, {}, scanner = refusingScanner) },
    ),
    // The new-food form (issue 469): a barcode AH knows, with the fibre it could not read marked to check; a barcode no source
    // knows, which leads on to the label (also in Dutch, issue 747); and the label typed, in English and Dutch. Light and dark
    // come with every picture.
    NEW_FOOD_BARCODE(
        heightDp = 1250, fills = listOf("Barcode, 8 to 14 digits" to FakeBackend.FIBRE_UNREAD), taps = listOf("Look up" to "FOUND AT AH"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) },
    ),
    // A pack the store counts the pieces of (issue 755): one piece under the pack, in English and Dutch.
    NEW_FOOD_BARCODE_PIECE(
        heightDp = 1250, fills = listOf("Barcode, 8 to 14 digits" to FakeBackend.PACK_OF_PIECES), taps = listOf("Look up" to "FOUND AT JUMBO"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) },
    ),
    NEW_FOOD_BARCODE_PIECE_NL(
        dutch = true, heightDp = 1300, fills = listOf("Streepjescode, 8 tot 14 cijfers" to FakeBackend.PACK_OF_PIECES), taps = listOf("Opzoeken" to "GEVONDEN BIJ JUMBO"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) },
    ),
    NEW_FOOD_BARCODE_UNKNOWN(
        heightDp = 1150, fills = listOf("Barcode, 8 to 14 digits" to "8712345000009"), taps = listOf("Look up" to "NOT FOUND"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) },
    ),
    NEW_FOOD_BARCODE_UNKNOWN_NL(
        dutch = true, heightDp = 1200, fills = listOf("Streepjescode, 8 tot 14 cijfers" to "8712345000009"), taps = listOf("Opzoeken" to "NIET GEVONDEN"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) },
    ),
    NEW_FOOD_BARCODE_OPEN(heightDp = 1050, content = { api, _ -> NewFoodScreen(api, FoodSource.BARCODE, { _, _ -> }, {}, scanner = refusingScanner) }),
    NEW_FOOD_TYPED(
        heightDp = 1100,
        fills = listOf(
            "Name" to "Protein bar, caramel", "kcal" to "360", "Protein g" to "36", "Fibre g" to "5,5", "Carbs g" to "31", "of which sugar" to "4,2",
            "Fat g" to "12", "Portion name" to "bar", "Portion size in g" to "55",
        ),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    NEW_FOOD_TYPED_NL(
        dutch = true, heightDp = 1150,
        fills = listOf("Naam" to "Eiwitreep, karamel", "kcal" to "360", "Eiwit g" to "36", "Vezels g" to "5,5", "Koolh. g" to "31", "Vet g" to "12", "Naam van de portie" to "reep", "Grootte van de portie in g" to "55"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    // The form on a saved food (issue 501): the same layout filled in, with "Save changes"; in Dutch too. Its second portion is kept, not shown.
    EDIT_FOOD(heightDp = 1000, content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}, edit = proteinBar) }),
    EDIT_FOOD_NL(dutch = true, heightDp = 1050, content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}, edit = proteinBar) }),
    // What keeps saving off, said under the values: a value that is no number and the energy that is missing.
    NEW_FOOD_TYPED_PROBLEMS(
        heightDp = 1100, fills = listOf("Name" to "Protein bar", "Fat g" to "twelve", "Portion name" to "bar"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    // The form's photo of the label (issue 470): before a photo, a photo read with the fibre marked to check, the same in Dutch, and a photo
    // with nothing in it that could be read. The camera is not pictured: the reader is a fake.
    NEW_FOOD_PHOTO_OPEN(heightDp = 1050, content = { api, _ -> NewFoodScreen(api, FoodSource.PHOTO, { _, _ -> }, {}, scanner = refusingScanner, photos = photographing(photoTable)) }),
    NEW_FOOD_PHOTO_READ(
        heightDp = 1450,
        fills = listOf("Name" to "Protein bar, caramel", "Portion name" to "bar", "Portion size in g" to "55"),
        taps = listOf("Take a photo" to "READ FROM YOUR PHOTO"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.PHOTO, { _, _ -> }, {}, scanner = refusingScanner, photos = photographing(photoTable)) },
    ),
    NEW_FOOD_PHOTO_READ_NL(
        dutch = true, heightDp = 1500,
        fills = listOf("Naam" to "Eiwitreep, karamel", "Naam van de portie" to "reep", "Grootte van de portie in g" to "55"),
        taps = listOf("Maak een foto" to "GELEZEN UIT JE FOTO"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.PHOTO, { _, _ -> }, {}, scanner = refusingScanner, photos = photographing(photoTable)) },
    ),
    NEW_FOOD_PHOTO_NOTHING(
        heightDp = 1150,
        taps = listOf("Take a photo" to "NOTHING READ"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.PHOTO, { _, _ -> }, {}, scanner = refusingScanner, photos = photographing(LabelReading())) },
    ),
    // The form's two buttons with only a name and the kcal typed (issue 525): "Save and log" can be pressed, as "Save only" can;
    // in Dutch, whose texts are longer, and at twice the font, where the two must still fit side by side.
    NEW_FOOD_SAVE_AND_LOG(
        heightDp = 1000, fills = listOf("Name" to "Oat bar", "kcal" to "400"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    NEW_FOOD_SAVE_AND_LOG_NL(
        dutch = true, heightDp = 1050, fills = listOf("Naam" to "Haverreep", "kcal" to "400"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    NEW_FOOD_SAVE_AND_LOG_X2(
        fontScale = 2.0f, heightDp = 1900, fills = listOf("Name" to "Oat bar", "kcal" to "400"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    NEW_FOOD_SAVE_AND_LOG_NL_X2(
        dutch = true, fontScale = 2.0f, heightDp = 2000, fills = listOf("Naam" to "Haverreep", "kcal" to "400"),
        content = { api, _ -> NewFoodScreen(api, FoodSource.TYPED, { _, _ -> }, {}) },
    ),
    // What "Save and log" leads to on Log food: the food saved, its amount sheet open over the list at 100 g, drawn by the app's OverlayHost.
    NEW_FOOD_LOGGED_SHEET(
        writing = true, logFood = true, inApp = true, heightDp = 900, fills = listOf("Name" to "Oat bar", "kcal" to "400"),
        taps = listOf("Save and log" to "Log at 10:30"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.TYPED)) },
    ),
    NEW_FOOD_LOGGED_SHEET_NL(
        writing = true, logFood = true, inApp = true, dutch = true, heightDp = 900, fills = listOf("Naam" to "Haverreep", "kcal" to "400"),
        taps = listOf("Opslaan en loggen" to "Log om 10:30"),
        content = { api, _ -> LogFoodScreen(api, FakeBackend.TODAY, {}, {}, null, LogFoodState.Place(FakeBackend.TODAY, "10:30", newFood = FoodSource.TYPED)) },
    ),
    // Cook mode the way it opens: the recipe's amounts, the first step current.
    COOK_MODE(heightDp = 1400, content = { api, _ -> RecipePageScreen(api, 4, null, {}, {}, {}, {}, initiallyCooking = true) }),
    COOK_MODE_NL(dutch = true, heightDp = 1400, content = { api, _ -> RecipePageScreen(api, 4, null, {}, {}, {}, {}, initiallyCooking = true) }),
    // Two ingredients and the first step ticked, so that the dimmed rows and the moved highlight are to be seen.
    COOK_MODE_TICKED(heightDp = 1400, content = { api, _ -> cookModeTicked(api, setOf(0, 1), setOf(0)) }),
    // The Progress tab (issue 477): the trend and its chart, the week with three days logged (the third still going) and the
    // averages of the two full ones, the advice and the weighings; in Dutch; and for an account without a weigh-in or a day logged.
    PROGRESS(heightDp = 1800, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NL(dutch = true, heightDp = 1800, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_EMPTY(emptyProgress = true, heightDp = 1050, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    // The target's card (issue 800) with too few full days logged and with a measurement that is not sure enough, in both languages,
    // and with a target that fits.
    PROGRESS_FEW_DAYS(heightDp = 1500, setup = { it.weights = tooFewDays }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_FEW_DAYS_NL(dutch = true, heightDp = 1500, setup = { it.weights = tooFewDays }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_UNSURE(heightDp = 1500, setup = { it.weights = notSure }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_UNSURE_NL(dutch = true, heightDp = 1500, setup = { it.weights = notSure }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_FITS(heightDp = 1500, setup = { it.weights = targetFits }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    // A step towards the target that fits, the two reasons to wait and no profile (issue 817), in both languages.
    PROGRESS_STEP(heightDp = 1500, setup = { it.weights = firstStep }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_STEP_NL(dutch = true, heightDp = 1500, setup = { it.weights = firstStep }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NEW_TARGET(heightDp = 1500, setup = { it.weights = newTarget }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NEW_TARGET_NL(dutch = true, heightDp = 1500, setup = { it.weights = newTarget }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_ATE_MORE(heightDp = 1500, setup = { it.weights = ateMore }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_ATE_MORE_NL(dutch = true, heightDp = 1500, setup = { it.weights = ateMore }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NO_PROFILE(heightDp = 1500, setup = { it.weights = noProfile }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NO_PROFILE_NL(dutch = true, heightDp = 1500, setup = { it.weights = noProfile }, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    // After the only weigh-in was removed (issue 196): the note that the profile keeps its weight, and the undo snackbar, in both languages.
    PROGRESS_KEPT(heightDp = 360, content = { _, _ -> removedWeighIn() }),
    PROGRESS_KEPT_NL(dutch = true, heightDp = 400, content = { _, _ -> removedWeighIn() }),
    PROGRESS_KEPT_X2(heightDp = 800, fontScale = 2.0f, content = { _, _ -> removedWeighIn() }),
    // The profile with a portion range, a priority and a fibre target of its own, in both languages: the range's fields side by side.
    PROFILE(heightDp = 1800, profile = sampleProfile, content = { api, _ -> ProfileScreen(api, {}) }),
    PROFILE_NL(dutch = true, heightDp = 1800, profile = sampleProfile, content = { api, _ -> ProfileScreen(api, {}) }),
    // Going back from the profile or the recipe editor with unsaved changes: the dialog's body, as a dialog is a window of its own.
    DISCARD_QUESTION(heightDp = 260, content = { _, _ -> DiscardQuestion({}, {}) }),
    DISCARD_QUESTION_NL(dutch = true, heightDp = 260, content = { _, _ -> DiscardQuestion({}, {}) }),
    // Save in the recipe editor with a group that has no ingredient: the question, with one empty group and with two.
    EMPTY_GROUP_QUESTION(heightDp = 300, content = { _, _ -> EmptyGroupQuestion(listOf("Sauce")) }),
    EMPTY_GROUP_QUESTION_NL(dutch = true, heightDp = 320, content = { _, _ -> EmptyGroupQuestion(RecipeDraft().startingGroup("Saus").startingGroup("Om te serveren").emptyGroups) }),
    // Save in New food with a barcode a scan finds another of my foods by (issue 621): the question, with a long name in Dutch.
    BARCODE_TAKEN_QUESTION(heightDp = 380, content = { _, _ -> BarcodeTakenQuestion("Protein bar chocolate") }),
    BARCODE_TAKEN_QUESTION_NL(dutch = true, heightDp = 440, content = { _, _ -> BarcodeTakenQuestion("Drinkyoghurt aardbei, halfvol") }),
    // A screen's load error: the plain sentence, with the exception's own text behind "Details".
    LOAD_FAILED(content = { _, _ ->
        ErrorMessage(
            LocalStrings.current(TrackingMsg.WEIGHT_LOAD_FAILED),
            Load.Failed("unexpected end of stream on http://192.168.1.2:8080/api/weights", technical = true, lostConnection = true),
        ) {}
    }),
    FOCUS_FILLED_BUTTON(heightDp = 200, content = { _, _ -> focusRing(0) }),
    FOCUS_OUTLINED_BUTTON(heightDp = 200, content = { _, _ -> focusRing(1) }),
    FOCUS_ICON_BUTTON(heightDp = 200, content = { _, _ -> focusRing(2) }),
    // What adding a recipe with an ingredient still to link says, with its Undo.
    SNACKBAR_LINK(heightDp = 200, content = { _, _ -> addedSnackbar() }),
    SNACKBAR_LINK_NL(dutch = true, heightDp = 200, content = { _, _ -> addedSnackbar() }),
    // In Dutch, where "Boodschappen" and "Voortgang" are the longest labels of the bottom bar (#190).
    SHELL_NL(dutch = true, content = { _, settings -> shell(settings, AppLanguage.DUTCH) }),
    SHELL(content = { _, settings -> shell(settings) }),
    // The dialog's body: a dialog is a window of its own that the picture of the frame does not include.
    UPDATE_NOTES(content = { _, _ ->
        val update = AppUpdate(
            "0.2.0",
            "- Shopping mode: a list made for use in the shop\n- Dutch interface, with a language setting\n- Recipe photos from the cooking site\n- Swap never gives the same recipe again",
            "", "",
        )
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(LocalStrings.current(AppMsg.UPDATE_AVAILABLE, update.version), style = MaterialTheme.typography.headlineSmall)
            UpdateBody(update, "0.1.1")
        }
    }),
    // The cooking-site dialog's body, for the same reason: a repository of one's own being typed, and in Dutch the server's site chosen.
    COOKING_SITE_CHOICES(heightDp = 700, content = { _, _ -> cookingSiteChoices(SiteChoice.OWN, "https://github.com/anna/koken.git") }),
    COOKING_SITE_CHOICES_NL(dutch = true, heightDp = 700, content = { _, _ -> cookingSiteChoices(SiteChoice.SERVER, "") }),
    // Logged out after the provider would not renew the session, with the server built in.
    LOGIN(heightDp = 760, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.EXPIRED, error = null, busy = false, {}, {})
    }),
    // Logged out because the server lets only its group in and this account is not in it (issue 314); in Dutch too.
    LOGIN_NOT_ALLOWED(heightDp = 760, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.NOT_ALLOWED, error = null, busy = false, {}, {})
    }),
    LOGIN_NOT_ALLOWED_NL(dutch = true, heightDp = 760, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.NOT_ALLOWED, error = null, busy = false, {}, {})
    }),
    // No server known yet (a debug build): the address is asked for; the last attempt could not reach it.
    LOGIN_ASKS_SERVER(heightDp = 860, content = { _, _ ->
        LoginScreen(
            ServerSettings("http://10.0.2.2:8080"), serverKnown = false, reason = null,
            error = "Could not start the login: Connection refused", busy = false, onLogin = {}, onOpenSettings = {},
        )
    }),
    SETTINGS(heightDp = 1950, content = { _, _ ->
        ServerSettingsScreen(
            current = ServerSettings("https://mealplanner.example.nl"),
            account = "Anna",
            loggedIn = true,
            loginError = null,
            loggingIn = false,
            onLogin = {},
            onLogout = {},
            updater = null,
            theme = ThemeMode.SYSTEM,
            onTheme = {},
            language = AppLanguage.ENGLISH,
            onLanguage = {},
            systemColors = false,
            onSystemColors = {},
            accountShops = AccountShops(MemorySettingsStorage().also { it.saveShops(setOf(Store.AH, Store.LIDL)); it.saveLeastSaving(5.0) }, { ShopsSetting(listOf(Store.AH, Store.LIDL), 5.0) }, { it }),
            onSave = {},
            onBack = {},
            notifications = NotificationSettings(MemorySettingsStorage(), notificationAccess(allowed = true)),
            healthWeights = HealthWeightSettings(MemorySettingsStorage(), healthSource(HealthAccess.NotAllowed)),
        )
    }),
    // From what saving an extra store is worth the trip (issue 786): the €5 it starts at, every offer, an amount that is none of
    // the choices, and a change that could not be saved.
    SETTINGS_EXTRA_STORE(heightDp = 560, content = { _, _ -> shoppingCard(5.0) }),
    SETTINGS_EXTRA_STORE_NL(dutch = true, heightDp = 600, content = { _, _ -> shoppingCard(5.0) }),
    SETTINGS_EXTRA_STORE_NL_X2(dutch = true, fontScale = 2.0f, heightDp = 1150, content = { _, _ -> shoppingCard(5.0) }),
    SETTINGS_EXTRA_STORE_ANY_NL(dutch = true, heightDp = 560, content = { _, _ -> shoppingCard(0.0) }),
    SETTINGS_EXTRA_STORE_OTHER_NL(dutch = true, heightDp = 660, content = { _, _ -> shoppingCard(7.5) }),
    SETTINGS_EXTRA_STORE_FAILED(heightDp = 640, taps = listOf("From €10" to "Could not save the amount"), content = { _, _ -> shoppingCard(5.0) }),
    SETTINGS_EXTRA_STORE_FAILED_NL(dutch = true, heightDp = 680, taps = listOf("Vanaf €10" to "Het bedrag opslaan"), content = { _, _ -> shoppingCard(5.0) }),
    // The "Not this ingredient" list of the Shopping card (issue 316): two offers set apart, each with "Take back"; in Dutch
    // and at font scale 2.
    SETTINGS_EXCLUSIONS(shows = "Hela curry", heightDp = 360, content = { api, _ -> excludedOffers(api) }),
    SETTINGS_EXCLUSIONS_NL(dutch = true, shows = "Hela curry", heightDp = 400, content = { api, _ -> excludedOffers(api) }),
    SETTINGS_EXCLUSIONS_X2(fontScale = 2.0f, shows = "Hela curry", heightDp = 800, content = { api, _ -> excludedOffers(api) }),
    // The Notifications card (Android only): the update's switch, in both languages, with notifications refused by Android, and
    // at font scale 2 in both languages.
    NOTIFICATIONS(heightDp = 860, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_NL(dutch = true, heightDp = 920, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_REFUSED(heightDp = 960, content = { _, _ -> notificationsCard(allowed = false) }),
    NOTIFICATIONS_X2(heightDp = 1600, fontScale = 2.0f, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_X2_NL(dutch = true, heightDp = 1800, fontScale = 2.0f, content = { _, _ -> notificationsCard(allowed = true) }),
    // The Health Connect card (Android only, issue 506): switched on and allowed, switched on but refused (with the way to Health
    // Connect's settings), and where Health Connect is missing; the refusal also in Dutch.
    HEALTH_WEIGHT_ON(heightDp = 360, content = { _, _ -> healthWeightCard(HealthAccess.Allowed, on = true) }),
    HEALTH_WEIGHT_REFUSED(heightDp = 480, content = { _, _ -> healthWeightCard(HealthAccess.NotAllowed, on = true) }),
    HEALTH_WEIGHT_REFUSED_NL(dutch = true, heightDp = 520, content = { _, _ -> healthWeightCard(HealthAccess.NotAllowed, on = true) }),
    HEALTH_WEIGHT_WHILE_OPEN(heightDp = 640, content = { _, _ -> healthWeightCard(HealthAccess.Allowed, on = true, HealthBackground.NotGiven) }),
    HEALTH_WEIGHT_WHILE_OPEN_NL(dutch = true, heightDp = 700, content = { _, _ -> healthWeightCard(HealthAccess.Allowed, on = true, HealthBackground.NotGiven) }),
    HEALTH_WEIGHT_MISSING(heightDp = 400, content = { _, _ -> healthWeightCard(HealthAccess.Missing, on = false) }),
}

/** The Health Connect card with its switch [on] (as the person left it) where Health Connect is at [access]. */
@Composable
private fun healthWeightCard(access: HealthAccess, on: Boolean, background: HealthBackground = HealthBackground.Given) {
    val storage = remember { MemorySettingsStorage().also { it.saveHealthWeightOn(on) } }
    Column(Modifier.padding(16.dp)) { HealthWeightCard(HealthWeightSettings(storage, healthSource(access, background))) }
}

/** A Health Connect at [access], with reading in the background as [background] says, that is asked for nothing and holds nothing. */
private fun healthSource(access: HealthAccess, background: HealthBackground = HealthBackground.Given) = object : HealthWeightSource {
    override val access = MutableStateFlow(access)
    override val background = MutableStateFlow(background)

    override fun ask() = Unit

    override fun openSettings() = Unit

    override suspend fun weighingsSince(from: Instant) = emptyList<HealthWeighing>()
}

/** The Notifications card with its default switch; [allowed] is whether Android lets the app post. */
@Composable
private fun notificationsCard(allowed: Boolean) {
    val storage = remember { MemorySettingsStorage() }
    Column(Modifier.padding(16.dp)) { NotificationsCard(NotificationSettings(storage, notificationAccess(allowed))) }
}

/** A platform that reports [allowed] and asks for and opens nothing. */
private fun notificationAccess(allowed: Boolean) = object : NotificationAccess {
    override val allowed = MutableStateFlow(allowed)

    override fun ask() = Unit

    override fun openSettings() = Unit
}

/**
 * Renders every screen with fixed sample data on the JVM and compares the picture with the
 * one in `src/androidHostTest/screenshots`. Run through `recordScreenshots` and
 * `verifyScreenshots` (see the README); the normal `allTests` leaves these out.
 *
 * Two looks per screen keep the job short and the pictures small: the narrowest phone with
 * the largest font in light mode, where text is most likely to be cut off, and the usual
 * width with the normal font in dark mode, where colours are most likely to be wrong.
 */
@OptIn(ExperimentalTime::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreenshotTest(private val shot: Shot, private val look: Look) {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val backend = FakeBackend(
        shot.emptyWeek, shot.emptyRecipes,
        writing = shot.writing,
        diary = shot.diary,
        logFood = shot.logFood,
    )
        .also { it.profile = shot.profile }
        .also {
            if (shot.emptyProgress) {
                it.weights = WeightLog(
                    emptyList(), actualKgPerWeek = null, suggestion = null,
                    basis = TargetBasis(fullDays = 0, fullDaysNeeded = 10, fullDayKcal = 1240, foodMissing = true, weighingsMissing = true),
                )
                it.diaryWeekLogged = emptyList()
            }
        }
        .also(shot.setup)
    private val api = ApiClient(backend.settings)

    @Before
    fun fixTimeAndPlace() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        appClock = object : Clock {
            override fun now(): Instant = Instant.parse("${FakeBackend.TODAY}T10:30:00Z")
        }
        // The phone's size, as tall as the picture. mdpi makes one dp one pixel, which keeps the pictures small.
        // Night mode is set too, for the shell, which follows the device when nothing else is chosen.
        RuntimeEnvironment.setQualifiers("en-rGB-w${look.widthDp}dp-h${shot.heightDp}dp-${if (look.dark) "night" else "notnight"}-mdpi")
    }

    @After
    fun tearDown() {
        api.close()
        backend.close()
        appClock = Clock.System
    }

    @Test
    fun screenLooksAsRecorded() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent { Frame { shot.content(api, backend.settings) } }
            }
            compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(if (shot.dutch) "Laden…" else "Loading…").fetchSemanticsNodes().isEmpty() }
            waitForWeekOfDiaryDays()
            // Some screens load a second thing after the first; give it a moment, then let the UI settle.
            Thread.sleep(300)
            compose.waitForIdle()
            if (shot.name.startsWith("FOCUS")) {
                compose.onNodeWithTag(FOCUSED).requestFocus().assertIsFocused()
                // The ring shows for a keyboard user only; a key press (a harmless one) says this is one.
                compose.onNodeWithTag(FOCUSED).performKeyInput { pressKey(Key.ShiftLeft) }
                compose.waitForIdle()
            }
            shot.types.forEach { (field, text) ->
                val input = hasText(field) and hasSetTextAction()
                compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(input).performTextReplacement(text)
                compose.waitForIdle()
            }
            shot.fills.forEach { (description, text) ->
                val input = hasContentDescription(description) and hasSetTextAction()
                compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(input).performTextReplacement(text)
                compose.waitForIdle()
            }
            // Each comes from more than one answer (the list, the account's stores): wait for the node itself.
            shot.shows?.let { waitForText(it) }
            shot.showsToo?.let { waitForText(it) }
            shot.taps.forEach { (target, shown) ->
                waitForText(target)
                compose.onNodeWithText(target).performClick()
                waitForText(shown)
                compose.waitForIdle()
            }
            shot.fillsAfter.forEach { (description, text) ->
                val input = hasContentDescription(description) and hasSetTextAction()
                compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(input).performTextReplacement(text)
                compose.waitForIdle()
            }
            shot.presses.forEach { (description, shown) ->
                compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription(description).performClick()
                waitForText(shown)
                compose.waitForIdle()
            }
            shot.tapsAfter.forEach { (target, shown) ->
                waitForText(target)
                compose.onNodeWithText(target).performClick()
                waitForText(shown)
                compose.waitForIdle()
            }
            shot.scrollTo?.let { (target, shown) ->
                waitForText(target)
                compose.onNodeWithText(target, useUnmergedTree = true).performScrollTo()
                waitForText(shown)
                compose.waitForIdle()
            }
            if (shot.scrolledToEnd) {
                compose.onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
                compose.waitForIdle()
            }
            compose.onNodeWithTag(FRAME).captureRoboImage(
                filePath = "src/androidHostTest/screenshots/${shot.name.lowercase()}_${look.name}.png",
                roborazziOptions = options(),
            )
        }
    }

    /**
     * The diary asks for the other six days of the week one after the other, behind the shown one, for the bars of its strip.
     * A picture taken before the last answer has a bar that is a few pixels short, so the diary's pictures wait for all seven.
     */
    private fun waitForWeekOfDiaryDays() {
        if (!shot.diary) return
        val day = Regex("""GET /api/diary/\d{4}-\d{2}-\d{2}""")
        compose.waitUntil(timeoutMillis = 10_000) { backend.answered.filter(day::matches).toSet().size == 7 }
    }

    /** Waits until a node shows [text] (in part). */
    private fun waitForText(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        val density = LocalDensity.current
        // The language is pinned to English, whatever the machine's locale is.
        // Pictures come from a fake loader: a screenshot must never wait for, or depend on, the stores' servers.
        val pictures = remember { fakeImageLoader(RuntimeEnvironment.getApplication(), failing = { "feta" in it }) }
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, shot.fontScale ?: look.fontScale),
            LocalStrings provides if (shot.dutch) Strings.Dutch else Strings.English,
            LocalRecipeImages provides RecipeImages(pictures, "http://fake", { null }),
        ) {
            MealPlannerTheme(look.dark) {
                if (shot.inApp) {
                    Box(Modifier.testTag(FRAME).size(look.widthDp.dp, shot.heightDp.dp)) { OverlayHost { content() } }
                } else {
                    Surface(Modifier.testTag(FRAME).size(look.widthDp.dp, shot.heightDp.dp)) { content() }
                }
            }
        }
    }

    companion object {
        private const val FRAME = "frame"

        /** Pictures at half the size keep the references in the repository small; any changed pixel counts.
         * Made when used: Roborazzi reads Robolectric's state when it is created. */
        private fun options() = RoborazziOptions(
            recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5),
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        )

        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = Shot.entries.flatMap { shot ->
            listOf(Look(dark = false, widthDp = 360, fontScale = 1.3f), Look(dark = true, widthDp = 411, fontScale = 1.0f))
                .map { arrayOf<Any>(shot, shot.widthDp?.let { width -> it.copy(widthDp = width) } ?: it) }
        }
    }
}

/** The stores of the Recipes tab's pictures: every one the app knows. */
private val allStores = Store.entries.toSet()

/** The screen of "Ask Claude or ChatGPT", with no answer opened before and no choice of offers made on the device. */
@Composable
private fun askAssistant(api: ApiClient) = AskAssistantScreen(api, remember { AnswersOpened() }, remember { MemorySettingsStorage() }, {}, {})

/** The sample text of the paste screen in `docs/design/recipes-ux/New.dc.html`. */
private val pastedSample = """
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

/** The Recipes tab on [part], with the recipes [selected] ticked. */
@Composable
private fun recipesTab(api: ApiClient, part: RecipesPart, selected: Set<Long>? = null, offered: RecipeUndoOffer? = null) =
    RecipesTab(api, allStores, part, {}, {}, {}, {}, {}, {}, undo = offering(offered), initiallySelected = selected)

/** Recipe [id]'s page, with the bar of [offered] when there is one. */
@Composable
private fun recipePage(api: ApiClient, id: Long, offered: RecipeUndoOffer? = null) =
    RecipePageScreen(api, id, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}, {}, {}, undo = offering(offered))

/** The app's bar with "Undo", offering [offered] from the start. */
@Composable
private fun offering(offered: RecipeUndoOffer?): RecipeUndo {
    val scope = rememberCoroutineScope()
    return remember { RecipeUndo(scope).also { undo -> offered?.let(undo::offer) } }
}

/** The menu of the stew, a meal or not ([isMeal]), as its sheet shows it. */
@Composable
private fun recipeMenu(isMeal: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            RecipeMenu("Chicken stew with coconut and spinach", isMeal, canCook = true, RecipeMenuActions({}, {}, {}, {}), onDismiss = {})
        }
    }
}

/** The choices of the stew's photo on a phone with a camera, as its sheet shows them. */
@Composable
private fun photoMenu() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            PhotoMenu("Chicken stew with coconut and spinach", canPhotograph = true, canRemove = true, PhotoMenuActions({}, {}, {}), onDismiss = {})
        }
    }
}

/** "Copy one of mine" with my recipes as [api] lists them. */
@Composable
private fun copyOneOfMine(api: ApiClient) {
    val mine by produceState<List<RecipeSummary>?>(null) { value = api.recipes() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) { mine?.let { CopyOneOfMine(it, {}, {}) } ?: LoadingState() }
    }
}

/** The body of the sheet "New recipe" opens; the sheet around it is drawn by Material and not pictured. */
@Composable
private fun newRecipeSheet() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) { NewRecipeWays(newRecipeWays(onPaste = {}, onTypeIt = {}, onCopy = {}, onAsk = {}), onCancel = {}) }
    }
}

/** Cook mode of the fake backend's recipe 4 with [ingredients] and [steps] ticked, as it is while cooking. */
@Composable
private fun cookModeTicked(api: ApiClient, ingredients: Set<Int>, steps: Set<Int>) {
    val recipe by produceState<RecipeDetail?>(null) { value = api.recipe(4) }
    // The test waits for the loading text to go, so it stays until the recipe is there.
    recipe?.let { CookMode(it, 1.5 / 2, CookProgress(ingredients, steps), {}) } ?: LoadingState()
}

/** The recipe list as loaded from [api], then shown with a client that cannot reach the server for its refresh. */
@Composable
private fun recipesRefreshFailed(api: ApiClient) {
    val memory = remember { ScreenMemory().apply { keep("recipes", runBlocking { api.recipes() }) } }
    val unreachable = remember {
        ApiClient(ServerSettings("http://localhost"), engine = MockEngine { respond("""{"error":"down"}""", HttpStatusCode.InternalServerError) })
    }
    CompositionLocalProvider(LocalScreenMemory provides memory) { recipesTab(unreachable, RecipesPart.MINE) }
}

/** The table of the design's photo state: five values, the fibre read with doubt. */
private val photoTable = LabelReading(
    values = mapOf(
        LabelNutrient.ENERGY to ReadAmount(360.0),
        LabelNutrient.FAT to ReadAmount(12.0),
        LabelNutrient.CARBS to ReadAmount(31.0),
        LabelNutrient.FIBRE to ReadAmount(5.5, doubt = true),
        LabelNutrient.PROTEIN to ReadAmount(36.0),
    ),
    perMl = false,
    kilojoules = 1507.0,
)

/** A photo reader whose camera is allowed and whose photo is read as [reading], for the pictures of the form's photo. */
private fun photographing(reading: LabelReading) = object : LabelPhotoReader {
    override var onResult: ((PhotoResult) -> Unit)? = null
    override val cameraAllowed = true

    override fun photograph() {
        onResult?.invoke(PhotoResult.Reading)
        onResult?.invoke(PhotoResult.Read(reading))
    }

    override fun openSettings() = Unit
}

/**
 * A camera that is allowed and has a torch, and that reads [barcode] (the diary's protein bar) once while it reads (with
 * [sees]), for the pictures of the diary's scanner (issue 523) and of the recipe editor's (issue 640). It draws no picture: the frame shows the scanner's ground.
 */
private class SeeingScanner(private val sees: Boolean = true, private val barcode: String = FakeBackend.SCANNED_BAR) : BarcodeScanner {
    override var onResult: ((ScanResult) -> Unit)? = null
    override val cameraAllowed = true
    private var seen = false

    override fun scan() = Unit

    override fun openSettings() = Unit

    @Composable
    override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
        LaunchedEffect(Unit) { onTorch(true) }
        LaunchedEffect(reading) {
            if (sees && reading && !seen) {
                seen = true
                onRead(barcode)
            }
        }
    }
}

/** A barcode that no food of the account and no store knows, for the recipe editor's scan (issue 640). */
private const val UNKNOWN_BARCODE = "8712345678913"

/** A scanner whose camera permission is refused, for the pictures of the form's scan button. */
private val refusingScanner = object : BarcodeScanner {
    override var onResult: ((ScanResult) -> Unit)? = null
    override val cameraAllowed = false

    override fun scan() {
        onResult?.invoke(ScanResult.Refused)
    }

    override fun openSettings() = Unit

    @Composable
    override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) = Unit
}
