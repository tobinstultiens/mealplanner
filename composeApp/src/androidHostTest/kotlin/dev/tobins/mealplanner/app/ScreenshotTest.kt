package dev.tobins.mealplanner.app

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LoggedFood
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import dev.tobins.mealplanner.api.AccountRequest
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.RegistrationReceipt
import dev.tobins.mealplanner.api.BatchToMake
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.MealPrep
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PrepMeal
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.SparePortion
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.api.ShoppingItem
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.StandardMeal
import dev.tobins.mealplanner.api.StandardSwitch
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.accounts.AccountDecisions
import dev.tobins.mealplanner.app.accounts.AccountRequestsCard
import dev.tobins.mealplanner.app.accounts.AccountShops
import dev.tobins.mealplanner.app.accounts.AccountsMsg
import dev.tobins.mealplanner.app.accounts.ExcludedOffers
import dev.tobins.mealplanner.app.accounts.LoggedOut
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.LoginLauncher
import dev.tobins.mealplanner.app.accounts.LoginScreen
import dev.tobins.mealplanner.app.accounts.NotificationsCard
import dev.tobins.mealplanner.app.accounts.ProfileScreen
import dev.tobins.mealplanner.app.accounts.RegistrationDraft
import dev.tobins.mealplanner.app.accounts.RegistrationForm
import dev.tobins.mealplanner.app.accounts.RegistrationScreen
import dev.tobins.mealplanner.app.accounts.RegistrationSent
import dev.tobins.mealplanner.app.accounts.ServerSettingsScreen
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.registrationProblems
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.accounts.shops
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.IngredientsMsg
import dev.tobins.mealplanner.app.ingredients.LocalProductImageLoader
import dev.tobins.mealplanner.app.ingredients.PantryScreen
import dev.tobins.mealplanner.app.ingredients.ProductScreen
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ingredients.SectionChoices
import dev.tobins.mealplanner.app.plan.AddSideChoices
import dev.tobins.mealplanner.app.plan.AdjustMealScreen
import dev.tobins.mealplanner.app.plan.AnotherDinnerScreen
import dev.tobins.mealplanner.app.plan.FoodPlace
import dev.tobins.mealplanner.app.plan.PlanMsg
import dev.tobins.mealplanner.app.plan.PlanScreen
import dev.tobins.mealplanner.app.plan.PlanningScreen
import dev.tobins.mealplanner.app.plan.PrepChoice
import dev.tobins.mealplanner.app.plan.PrepChoices
import dev.tobins.mealplanner.app.plan.RemovePrepText
import dev.tobins.mealplanner.app.plan.SkipSheetBody
import dev.tobins.mealplanner.app.plan.SlotFoodScreen
import dev.tobins.mealplanner.app.plan.SpareCard
import dev.tobins.mealplanner.app.plan.StandardMealRow
import dev.tobins.mealplanner.app.plan.prepDays
import dev.tobins.mealplanner.app.plan.slotLabel
import dev.tobins.mealplanner.app.prices.DealDetail
import dev.tobins.mealplanner.app.prices.OffersScreen
import dev.tobins.mealplanner.app.prices.PricesScreen
import dev.tobins.mealplanner.app.recipes.CookMode
import dev.tobins.mealplanner.app.recipes.CookProgress
import dev.tobins.mealplanner.app.recipes.CookingSiteChoices
import dev.tobins.mealplanner.app.recipes.IngredientSearch
import dev.tobins.mealplanner.app.recipes.LocalRecipeImages
import dev.tobins.mealplanner.app.recipes.MealPlace
import dev.tobins.mealplanner.app.recipes.MealToCook
import dev.tobins.mealplanner.app.recipes.RecipeBankScreen
import dev.tobins.mealplanner.app.recipes.RecipeDetailScreen
import dev.tobins.mealplanner.app.recipes.RecipeEditorScreen
import dev.tobins.mealplanner.app.recipes.RecipeImages
import dev.tobins.mealplanner.app.recipes.RecipeListScreen
import dev.tobins.mealplanner.app.recipes.RecipePageScreen
import dev.tobins.mealplanner.app.recipes.RecipesTab
import dev.tobins.mealplanner.app.recipes.withUnlinkedLine
import dev.tobins.mealplanner.app.recipes.RecipePickerBody
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import dev.tobins.mealplanner.app.recipes.RotationChoice
import dev.tobins.mealplanner.app.recipes.SiteChoice
import dev.tobins.mealplanner.app.recipes.announceAdded
import dev.tobins.mealplanner.app.recipes.recipe
import dev.tobins.mealplanner.app.recipes.recipes
import dev.tobins.mealplanner.app.recipes.rememberFound
import dev.tobins.mealplanner.app.shopping.ShoppingCache
import dev.tobins.mealplanner.app.shopping.ShoppingScreen
import dev.tobins.mealplanner.app.shopping.ShoppingSession
import dev.tobins.mealplanner.app.shopping.dealOffers
import dev.tobins.mealplanner.app.shopping.shoppingList
import dev.tobins.mealplanner.app.shopping.shoppingServer
import dev.tobins.mealplanner.app.tracking.KeptWeightNote
import dev.tobins.mealplanner.app.tracking.DiaryScreen
import dev.tobins.mealplanner.app.tracking.LogFoodPlace
import dev.tobins.mealplanner.app.tracking.LogFoodScreen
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
import dev.tobins.mealplanner.app.ui.appClock
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.focusRing
import dev.tobins.mealplanner.app.ui.plusDays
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

/** One way of looking at a screen: light or dark, how wide the phone is, and the font scale in the settings. */
data class Look(val dark: Boolean, val widthDp: Int, val fontScale: Float) {
    val name get() = "${if (dark) "dark" else "light"}-${widthDp}dp-x$fontScale"
}

/** The title and body of the deals of the shopping row [key] ([DealDialog]), as a dialog is a window of its own. */
@Composable
private fun dealDetail(api: ApiClient, key: String) {
    var item by remember { mutableStateOf<ShoppingItem?>(null) }
    LaunchedEffect(Unit) { item = api.shoppingList(FakeBackend.WEEK_START).items.single { it.key == key } }
    val row = item ?: return
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(row.name, style = MaterialTheme.typography.headlineSmall)
        DealDetail(row.dealOffers(Store.entries.toSet(), FakeBackend.TODAY), FakeBackend.TODAY, onExclude = {})
    }
}

/** A shopping session over [api] on a device of its own, for the screens that use its "Not this ingredient". */
@Composable
private fun rememberSession(api: ApiClient): ShoppingSession {
    val scope = rememberCoroutineScope()
    return remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(MemorySettingsStorage())) }
}

@Composable
private fun offers(api: ApiClient, initiallyOpen: Set<String> = emptySet()) =
    OffersScreen(api, rememberSession(api).exclusions, {}, {}, initiallyOpen)

/** The "Not this ingredient" list of Settings' Shopping card ([ExcludedOffers]), with what the server lists. */
@Composable
private fun excludedOffers(api: ApiClient) {
    val exclusions = rememberSession(api).exclusions
    Column(Modifier.padding(16.dp)) { ExcludedOffers(exclusions, remember { SnackbarHostState() }) }
}

@Composable
private fun shopping(api: ApiClient, shoppingMode: Boolean, view: ShoppingView = ShoppingView.SECTION, store: Store? = null, shops: Set<Store>? = null) {
    val storage = remember {
        MemorySettingsStorage().also {
            it.saveShoppingMode(shoppingMode)
            it.saveShoppingView(view)
            it.saveShoppingStore(store)
        }
    }
    val scope = rememberCoroutineScope()
    val session = remember { ShoppingSession(scope, api.shoppingServer(), ShoppingCache(storage)) }
    ShoppingScreen(session, storage, remember { AccountShops(storage, { shops?.let { ShopsSetting(it.toList()) } ?: api.shops() }, { it }) }, {}, {})
}

/** A saved profile with a portion range, a priority and a fibre target other than the defaults, for the profile screen. */
private val sampleProfile = Profile(
    82.5, 180.0, 40, Sex.MALE, ActivityLevel.LIGHT, likes = listOf("Korean", "spicy"), dislikes = listOf("mushroom"),
    minPortions = 1.0, maxPortions = 1.75, priority = PlanPriority.FIBRE, fibreOverrideG = 35, carbsOverrideG = 220, fatOverrideG = 65,
)

/** Controls of three kinds; the test gives the one tagged [FOCUSED] keyboard focus, to see the ring on each. */
/** The recipe picker's body for a dinner, over the fake backend's recipes: a dialog is a window the picture does not include. */
/** Monday's dinner of the fake week, which "Another recipe" suggests others for (issue 255). */
private val sampleDinner = PlannedMeal(0, MealSlot.DINNER, 4, "Slow-cooked chicken thighs with coconut, lemon and spinach", 1.0, 810.0, 55.0)

/** The chicken thighs as the Prep dialog offers them: three days in a box, six vacuum sealed. */
private val keepingRecipe = RecipeSummary(
    4, "Slow-cooked chicken thighs with coconut, lemon and spinach", "Dinner", emptyList(), 2, RecipeSource.COOKING_SITE, RecipeKind.MEAL,
    plannable = true, keepsDays = 3, keepsVacuumDays = 6,
)

/** A prep being made today (Wednesday) at dinner, eaten on Thursday's and Friday's lunches and Saturday's dinner. */
private val samplePrep = PrepChoice(keepingRecipe, FakeBackend.TODAY, firstDay = FakeBackend.TODAY).let { choice ->
    listOf(0 to MealSlot.DINNER, 1 to MealSlot.LUNCH, 2 to MealSlot.LUNCH, 3 to MealSlot.DINNER)
        .fold(choice) { prep, (day, slot) -> prep.toggled(plusDays(FakeBackend.TODAY, day), slot) }
}

@Composable
private fun prepChoices() {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(PlanMsg.PREP_TITLE), style = MaterialTheme.typography.headlineSmall)
        // The days from today on are offered: Monday and Tuesday have passed.
        PrepChoices(samplePrep, prepDays(FakeBackend.WEEK_START, FakeBackend.TODAY), listOf(keepingRecipe), hosts = emptyMap()) {}
    }
}

/**
 * The same recipe eaten as a side of half a serving, next to today's dinner and Friday's lunch: today's lunch was eaten,
 * Thursday's dinner is skipped and Friday's has a side already, so none of those can be picked.
 */
@Composable
private fun prepSideChoices() {
    val hosts = listOf(0 to MealSlot.DINNER, 1 to MealSlot.LUNCH, 2 to MealSlot.LUNCH, 3 to MealSlot.LUNCH, 3 to MealSlot.DINNER)
        .associate { (day, slot) -> PrepSlot(plusDays(FakeBackend.TODAY, day), slot) to 5L }
    val choice = PrepChoice(keepingRecipe, FakeBackend.TODAY, firstDay = FakeBackend.TODAY)
        .eatenAs(0.5).toggled(FakeBackend.TODAY, MealSlot.DINNER).toggled(plusDays(FakeBackend.TODAY, 2), MealSlot.LUNCH)
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(PlanMsg.PREP_TITLE), style = MaterialTheme.typography.headlineSmall)
        PrepChoices(choice, prepDays(FakeBackend.WEEK_START, FakeBackend.TODAY), listOf(keepingRecipe), hosts) {}
    }
}

/**
 * One batch eaten both ways (issue 269): today's and Saturday's dinner as the meal, a quarter of a serving next to Thursday's
 * lunch and half a serving next to Friday's; half a serving is chosen for the next one picked, so only the meals a side can
 * go next to (and those picked already) can be tapped.
 */
@Composable
private fun prepMixedChoices() {
    val hosts = listOf(1 to MealSlot.LUNCH, 1 to MealSlot.DINNER, 2 to MealSlot.LUNCH, 3 to MealSlot.LUNCH)
        .associate { (day, slot) -> PrepSlot(plusDays(FakeBackend.TODAY, day), slot) to 5L }
    val choice = PrepChoice(keepingRecipe, FakeBackend.TODAY, firstDay = FakeBackend.TODAY)
        .toggled(FakeBackend.TODAY, MealSlot.DINNER).toggled(plusDays(FakeBackend.TODAY, 3), MealSlot.DINNER)
        .eatenAs(0.25).toggled(plusDays(FakeBackend.TODAY, 1), MealSlot.LUNCH)
        .eatenAs(0.5).toggled(plusDays(FakeBackend.TODAY, 2), MealSlot.LUNCH)
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(PlanMsg.PREP_TITLE), style = MaterialTheme.typography.headlineSmall)
        PrepChoices(choice, prepDays(FakeBackend.WEEK_START, FakeBackend.TODAY), listOf(keepingRecipe), hosts) {}
    }
}

/**
 * "Add a prepped side…" on Friday's dinner: the chicken thighs made today and the chickpea salad made on Monday can still take
 * a side, the first chosen, of half a serving.
 */
@Composable
private fun addSideChoices() {
    val batches = listOf(
        BatchToMake(keepingRecipe.id, keepingRecipe.title, MealPrep(1, FakeBackend.TODAY, plusDays(FakeBackend.TODAY, 3), false, emptyList())),
        BatchToMake(2, "Chickpea salad with feta and roasted peppers", MealPrep(2, FakeBackend.WEEK_START, plusDays(FakeBackend.WEEK_START, 4), false, emptyList())),
    )
    val slot = PrepSlot(plusDays(FakeBackend.TODAY, 2), MealSlot.DINNER)
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(PlanMsg.ADD_SIDE_TITLE, slotLabel(slot, LocalStrings.current)), style = MaterialTheme.typography.headlineSmall)
        AddSideChoices(batches, batches.first(), 0.5, onBatch = {}, onPortions = {}, onNewPrep = {})
    }
}

/** Wednesday's skipped lunch of a prep that keeps until today, with today's dinner free for it. */
@Composable
private fun spareOnItsLastDay() {
    val spare = SparePortion(
        1, 4, keepingRecipe.title, 1.0, PrepSlot(plusDays(FakeBackend.TODAY, -1), MealSlot.LUNCH), lastDay = FakeBackend.TODAY,
        room = listOf(PrepSlot(FakeBackend.TODAY, MealSlot.DINNER)), proposed = PrepSlot(FakeBackend.TODAY, MealSlot.DINNER),
    )
    // Today's dinner is empty and the only meal with room, so the card proposes it and has no other.
    Column(Modifier.padding(16.dp)) { SpareCard(spare, FakeBackend.TODAY, enabled = true) {} }
}

/**
 * The question that removes [samplePrep], whose Friday lunch is skipped already; once [made] (today's dinner eaten), what
 * the dialog says instead, of a batch eaten as the meals, as [sides], or [mixed]: Thursday's and Friday's lunches as sides.
 */
@Composable
private fun removePrepQuestion(made: Boolean = false, sides: Boolean = false, mixed: Boolean = false) {
    val prep = MealPrep(
        1, FakeBackend.TODAY, plusDays(FakeBackend.TODAY, 3), false,
        samplePrep.input().meals.mapIndexed { i, meal ->
            val status = when {
                made && i == 0 -> MealStatus.EATEN
                i == 2 -> MealStatus.SKIPPED
                else -> MealStatus.PLANNED
            }
            PrepMeal(meal.date, meal.slot, 1.0, status, side = sides || (mixed && meal.slot == MealSlot.LUNCH))
        },
    )
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(if (made) PlanMsg.REMOVE_PREP_MADE_TITLE else PlanMsg.REMOVE_PREP_TITLE, keepingRecipe.title), style = MaterialTheme.typography.headlineSmall)
        RemovePrepText(prep)
    }
}

@Composable
private fun recipePicker(api: ApiClient, standard: Boolean = false) {
    val recipes by produceState<List<RecipeSummary>?>(null) { value = api.recipes() }
    val t = LocalStrings.current
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(t(PlanMsg.PLAN_CHOOSE_FOR, "dinner", "Friday"), style = MaterialTheme.typography.headlineSmall)
        // Two recipes of each group: the dialog lists 480 dp at most, and both headings are to be seen. With [standard] the two out
        // of the rotation are standard meals, first under their own heading, for a later meal of a prep still to make (issue 265).
        recipes?.filter { it.id in setOf(2L, 3L, 5L, 6L) }?.let {
            if (standard) {
                RecipePickerBody(it, MealSlot.DINNER, standard = setOf(3L, 6L), note = t(PlanMsg.PICKER_SHRINKS_PREP), onBrowseBank = {}, onPick = {})
            } else {
                RecipePickerBody(it, MealSlot.DINNER, onBrowseBank = {}, onPick = {})
            }
        }
    }
}

/** Two standard meals for lunch (issue 265), the second with an ingredient that is out. */
private val sampleStandardMeals = listOf(
    StandardMeal(3, "Tuna pasta salad", MealSlot.LUNCH, 1.0, 610.0, 38.0, 4.0),
    StandardMeal(6, "Shakshuka with feta and crusty bread", MealSlot.LUNCH, 1.25, 700.0, 36.0, 6.0, missing = listOf("Eggs", "Feta")),
)

/** The skip sheet's body, as the Plan shows it when a lunch is skipped: a dialog is a window the picture does not include. */
@Composable
private fun skipSheet() {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(LocalStrings.current(PlanMsg.SKIP_SHEET_TITLE, "Chickpea salad with feta and roasted peppers"), style = MaterialTheme.typography.headlineSmall)
        SkipSheetBody(sampleStandardMeals) {}
    }
}

/** A recipe's standard-meal switch just turned on: what it made staples, and a line linked to nothing. */
@Composable
private fun standardSwitch() {
    val marked = StandardSwitch(
        RecipeDetail(keepingRecipe.copy(standardMeal = true), emptyList(), "", emptyList()),
        addedStaples = listOf("Chicken thigh fillet", "Coconut milk", "Spinach"), unlinked = listOf("lemon, juiced"),
    )
    Column(Modifier.padding(16.dp)) { StandardMealRow(standard = true, report = marked, enabled = true) {} }
}

/**
 * The recipe editor's search with [query] typed, and what it found: the account's own ingredients, a NEVO food to add,
 * and last a new product named as typed.
 */
@Composable
private fun ingredientSearch(api: ApiClient, query: String) {
    val catalogue by produceState(emptyList<dev.tobins.mealplanner.api.Ingredient>()) { value = api.ingredients() }
    val (found, failed) = rememberFound(api, catalogue, query)
    Column(Modifier.padding(16.dp)) { IngredientSearch(query, {}, found, failed, enabled = true, onNewProduct = {}, onPick = {}) }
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

/** The protein bar of the fake backend's log ([Shot.loggedFoods]): one bar, counted when its label said less than now. */
private val loggedProteinBar = LogEntry(
    0, FakeBackend.TODAY, "1 bar Protein bar chocolate", 160.0, 13.0, fibreG = 2.5,
    food = LoggedFood(40, "Protein bar chocolate", 1.0, "bar"),
)

/** The snackbar of a recipe added with ingredients to link, shown the way [announceAdded] shows it. */
@Composable
private fun addedSnackbar() {
    val t = LocalStrings.current
    val host = remember { SnackbarHostState() }
    LaunchedEffect(host) {
        host.announceAdded(t, t(RecipesMsg.ADDED_ONE, "Asperge soup"), unlinked = 1, onLink = {}, onUndo = {})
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
    val emptyOffers: Boolean = false,
    val emptyPrices: Boolean = false,
    val emptyRecipes: Boolean = false,
    /** The fake backend's week with a prep (issue 234). */
    val prepped: Boolean = false,
    /** The fake backend's week with a side prepped next to three meals (issue 234, step 2). */
    val sides: Boolean = false,
    /** The fake backend's week with that batch eaten as a side next to two meals and as the meal at a third (issue 269). */
    val mixed: Boolean = false,
    /** The fake backend's week holding only a lunch of last week's batch (issue 263). */
    val tailOnly: Boolean = false,
    /** The fake backend's week naming these slots empty although it has meals (issue 374). */
    val emptySlots: List<MealSlot> = emptyList(),
    /** The fake backend's week leaving five fresh ingredients over (issue 244). */
    val weekRest: Boolean = false,
    /** The prep of [prepped] kept vacuum sealed (issue 263). */
    val vacuum: Boolean = false,
    /** The fake backend's week with standard meals and today's lunch skipped (issue 265). */
    val standardMeals: Boolean = false,
    /** The fake backend's planning of the week (issue 255): two dinners chosen, a recipe hidden, suggestions on every ground. */
    val planning: Boolean = false,
    /** That planning with no dinner to suggest. */
    val nothingToSuggest: Boolean = false,
    /** The screen in Dutch (the others are English), for a screen whose texts are longer there. */
    val dutch: Boolean = false,
    val heightDp: Int = 640,
    val profile: Profile? = null,
    /** A font scale of its own instead of the look's, for a size a screen must survive that the looks do not cover. */
    val fontScale: Float? = null,
    /** The fake backend's offers judged by weeks of price history (issue 118); without it, every one is too new to judge. */
    val laterVerdicts: Boolean = false,
    /** The fake backend for writing recipes (issue 342): a catalogue with foods, foods to add, the stew taken with its groups. */
    val writing: Boolean = false,
    /** The fake backend's week with foods in slots (issue 358): Monday's snack two foods alone, its breakfast a food next to the oats. */
    val slotFoods: Boolean = false,
    /** The fake backend without a weigh-in and without anything logged this week, as an account that has just begun. */
    val emptyProgress: Boolean = false,
    /** The fake backend's log with foods (issue 362): after the typed apple, a bar of the protein bar and a muesli bar since gone. */
    val loggedFoods: Boolean = false,
    /** The fake backend's diary of three groups (issue 466). */
    val diary: Boolean = false,
    /** Texts to type before the [taps], each into the text field labelled with the first of the pair. */
    val types: List<Pair<String, String>> = emptyList(),
    /** Texts to tap in turn once each is shown, each with a text to wait for after it, such as a dialog's or a snackbar's. */
    val taps: List<Pair<String, String>> = emptyList(),
    /** A text the picture must show, waited for before it is taken: one that comes from the last answer the screen needs. */
    val shows: String? = null,
    /** What the fake backend is given before the screen loads, such as the recipes picked for the week. */
    val setup: (FakeBackend) -> Unit = {},
    val content: @Composable (ApiClient, ServerSettings) -> Unit,
) {
    // The diary (issue 466): a day of three groups with the ring and the bars, in both languages;
    // the empty day (no entries, the targets) and a day without targets are the same screen with less in it.
    DIARY(diary = true, heightDp = 1500, content = { api, _ -> DiaryScreen(api) }),
    DIARY_NL(diary = true, dutch = true, heightDp = 1500, content = { api, _ -> DiaryScreen(api) }),
    DIARY_EMPTY(heightDp = 700, content = { api, _ -> DiaryScreen(api) }),
    PLAN(weekRest = true, heightDp = 4400, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // The planning screen (issue 255): the dinners left to choose, the strip, the two chosen, six suggestions with their
    // reasons, "Show others", the recipe hidden and "Fill the rest"; in Dutch, and at the largest font in both languages.
    PLANNING(planning = true, heightDp = 2900, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}) }),
    PLANNING_NL(planning = true, dutch = true, heightDp = 3000, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}) }),
    PLANNING_X2(planning = true, heightDp = 5600, fontScale = 2.0f, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}) }),
    PLANNING_X2_NL(planning = true, dutch = true, heightDp = 6000, fontScale = 2.0f, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}) }),
    // Nothing to suggest: why, and the way to the recipes, in both languages.
    // What a phone shows before any scrolling: the chosen dinners are one line, so that several suggestions fit above "Fill the rest".
    PLANNING_PHONE(planning = true, heightDp = 800, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}) }),
    // A week wholly in the past: it says so and offers nothing to plan.
    PLANNING_WEEK_OVER(planning = true, heightDp = 640, content = { api, _ -> PlanningScreen(api, plusDays(FakeBackend.WEEK_START, -7), {}, {}) }),
    PLANNING_WEEK_OVER_NL(planning = true, dutch = true, heightDp = 640, content = { api, _ -> PlanningScreen(api, plusDays(FakeBackend.WEEK_START, -7), {}, {}) }),
    PLANNING_NOTHING(planning = true, nothingToSuggest = true, heightDp = 1200, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}, onOpenRecipes = {}) }),
    PLANNING_NOTHING_NL(planning = true, nothingToSuggest = true, dutch = true, heightDp = 1300, content = { api, _ -> PlanningScreen(api, FakeBackend.WEEK_START, {}, {}, onOpenRecipes = {}) }),
    // "Another recipe" for Monday's dinner: the same suggestions to choose from, and the planner's own choice.
    ANOTHER_DINNER(planning = true, heightDp = 2500, content = { api, _ -> AnotherDinnerScreen(api, FakeBackend.WEEK_START, sampleDinner, {}, {}) }),
    ANOTHER_DINNER_NL(planning = true, dutch = true, heightDp = 2600, content = { api, _ -> AnotherDinnerScreen(api, FakeBackend.WEEK_START, sampleDinner, {}, {}) }),
    // The top of the Plan of a week with dinners chosen and not on days yet: "Continue planning", in both languages.
    PLAN_CONTINUE(planning = true, heightDp = 700, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_CONTINUE_NL(planning = true, dutch = true, heightDp = 700, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_NL(weekRest = true, dutch = true, heightDp = 4400, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // Foods in slots (issue 358): Monday's snack of two foods alone, each in its own unit with its kcal, and Greek yoghurt next to
    // the breakfast's oats; every day offers "Add a food…" for its empty snack. In both languages and at the largest font.
    PLAN_FOODS(slotFoods = true, heightDp = 1300, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_FOODS_NL(slotFoods = true, dutch = true, heightDp = 1350, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_FOODS_X2(slotFoods = true, fontScale = 2.0f, heightDp = 2600, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // A food picked for Tuesday's empty snack: the protein bar found among the account's own, starting in 100 g, its weight
    // and kcal under its name, its units on the button. In both languages and at the largest font.
    SLOT_FOOD_PICKED(
        writing = true, slotFoods = true, heightDp = 640,
        types = listOf("Add an ingredient" to "protein"), taps = listOf("Protein bar chocolate" to "Amount"),
        content = { api, _ -> SlotFoodScreen(api, FakeBackend.WEEK_START, FoodPlace(1, MealSlot.SNACK), {}, {}) },
    ),
    SLOT_FOOD_PICKED_NL(
        writing = true, slotFoods = true, dutch = true, heightDp = 640,
        types = listOf("Ingrediënt toevoegen" to "protein"), taps = listOf("Protein bar chocolate" to "Hoeveelheid"),
        content = { api, _ -> SlotFoodScreen(api, FakeBackend.WEEK_START, FoodPlace(1, MealSlot.SNACK), {}, {}) },
    ),
    SLOT_FOOD_PICKED_X2(
        writing = true, slotFoods = true, fontScale = 2.0f, heightDp = 900,
        types = listOf("Add an ingredient" to "protein"), taps = listOf("Protein bar chocolate" to "Amount"),
        content = { api, _ -> SlotFoodScreen(api, FakeBackend.WEEK_START, FoodPlace(1, MealSlot.SNACK), {}, {}) },
    ),
    // A food picked for the log: "Also eaten" and the day above the protein bar found among the account's own, starting in
    // 100 g, its weight and kcal under its name. In both languages and at the largest font.
    LOG_FOOD_PICKED(
        writing = true, loggedFoods = true, heightDp = 640,
        types = listOf("Add an ingredient" to "protein"), taps = listOf("Protein bar chocolate" to "Amount"),
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY), {}, {}) },
    ),
    LOG_FOOD_PICKED_NL(
        writing = true, loggedFoods = true, dutch = true, heightDp = 640,
        types = listOf("Ingrediënt toevoegen" to "protein"), taps = listOf("Protein bar chocolate" to "Hoeveelheid"),
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY), {}, {}) },
    ),
    LOG_FOOD_PICKED_X2(
        writing = true, loggedFoods = true, fontScale = 2.0f, heightDp = 900,
        types = listOf("Add an ingredient" to "protein"), taps = listOf("Protein bar chocolate" to "Amount"),
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY), {}, {}) },
    ),
    // The protein bar of the log opened to change: what it counted when logged, kept, and that its values have changed since.
    LOG_FOOD_CHANGED(
        writing = true, loggedFoods = true, heightDp = 640, shows = "Protein bar chocolate · 45",
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY, loggedProteinBar), {}, {}) },
    ),
    LOG_FOOD_CHANGED_NL(
        writing = true, loggedFoods = true, dutch = true, heightDp = 640, shows = "Protein bar chocolate · 45",
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY, loggedProteinBar), {}, {}) },
    ),
    LOG_FOOD_CHANGED_X2(
        writing = true, loggedFoods = true, fontScale = 2.0f, heightDp = 1000, shows = "Protein bar chocolate · 45",
        content = { api, _ -> LogFoodScreen(api, LogFoodPlace(FakeBackend.TODAY, loggedProteinBar), {}, {}) },
    ),
    // What the search finds for the snack, as the recipe editor's: the account's product first, "New product" last.
    SLOT_FOOD_SEARCH(
        writing = true, slotFoods = true, heightDp = 640, types = listOf("Add an ingredient" to "protein"), shows = "New product",
        content = { api, _ -> SlotFoodScreen(api, FakeBackend.WEEK_START, FoodPlace(1, MealSlot.SNACK), {}, {}) },
    ),
    // A prep made on Monday's dinner, eaten until Thursday, with Wednesday's skipped lunch still in the box (issue 234).
    PLAN_PREP(prepped = true, heightDp = 4600, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_PREP_NL(prepped = true, dutch = true, heightDp = 4600, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // The same prep kept vacuum sealed, which its labels say next to the meal's buttons (issue 263): in both languages, and
    // at the largest font, where the label is longest for its room.
    PLAN_PREP_VACUUM(prepped = true, vacuum = true, heightDp = 4600, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_PREP_VACUUM_NL(prepped = true, vacuum = true, dutch = true, heightDp = 4600, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_PREP_VACUUM_X2(prepped = true, vacuum = true, heightDp = 4600, fontScale = 2.0f, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // The Prep dialog's body, as a dialog is a window of its own: in both languages, and at the largest font.
    PREP_CHOICES(heightDp = 1300, content = { _, _ -> prepChoices() }),
    PREP_CHOICES_NL(dutch = true, heightDp = 1550, content = { _, _ -> prepChoices() }),
    PREP_CHOICES_X2(heightDp = 2000, fontScale = 2.0f, content = { _, _ -> prepChoices() }),
    // Half a serving of a salad as a side next to three meals: the side under each, what the meal comes to with it, and the
    // days it takes over the calories (issue 234, step 2); in both languages, and on Today, where the batch is made.
    PLAN_SIDES(sides = true, heightDp = 4800, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_SIDES_NL(sides = true, dutch = true, heightDp = 4800, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // The Prep dialog eaten as a side: only the meals a side can go next to can be picked.
    PREP_SIDE_CHOICES(heightDp = 1500, content = { _, _ -> prepSideChoices() }),
    PREP_SIDE_CHOICES_NL(dutch = true, heightDp = 1650, content = { _, _ -> prepSideChoices() }),
    PREP_SIDE_CHOICES_X2(heightDp = 2000, fontScale = 2.0f, content = { _, _ -> prepSideChoices() }),
    // One batch as a side next to two meals and as the meal of a third: each labelled as what it is (issue 269).
    PLAN_MIXED(mixed = true, heightDp = 4800, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_MIXED_NL(mixed = true, dutch = true, heightDp = 4800, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    // The Prep dialog with meals picked as the meal and as sides of both sizes (issue 269).
    PREP_MIXED_CHOICES(heightDp = 1400, content = { _, _ -> prepMixedChoices() }),
    PREP_MIXED_CHOICES_NL(dutch = true, heightDp = 1600, content = { _, _ -> prepMixedChoices() }),
    PREP_MIXED_CHOICES_X2(heightDp = 2200, fontScale = 2.0f, content = { _, _ -> prepMixedChoices() }),
    // "Add a prepped side…" with two batches still to make that can take it (issue 269).
    ADD_SIDE_CHOICES(heightDp = 700, content = { _, _ -> addSideChoices() }),
    ADD_SIDE_CHOICES_NL(dutch = true, heightDp = 760, content = { _, _ -> addSideChoices() }),
    ADD_SIDE_CHOICES_X2(heightDp = 1200, fontScale = 2.0f, content = { _, _ -> addSideChoices() }),
    // Removing a prep names every meal that goes, and which were skipped; once made, it says beforehand that it stays (issue 263).
    REMOVE_PREP(heightDp = 420, content = { _, _ -> removePrepQuestion() }),
    REMOVE_PREP_NL(dutch = true, heightDp = 420, content = { _, _ -> removePrepQuestion() }),
    REMOVE_PREP_MADE(heightDp = 500, content = { _, _ -> removePrepQuestion(made = true) }),
    REMOVE_PREP_MADE_NL(dutch = true, heightDp = 560, content = { _, _ -> removePrepQuestion(made = true) }),
    REMOVE_SIDE_PREP_MADE(heightDp = 560, content = { _, _ -> removePrepQuestion(made = true, sides = true) }),
    REMOVE_SIDE_PREP_MADE_NL(dutch = true, heightDp = 640, content = { _, _ -> removePrepQuestion(made = true, sides = true) }),
    // Of a batch eaten as meals and as sides, in words of both (issue 269).
    REMOVE_MIXED_PREP(heightDp = 500, content = { _, _ -> removePrepQuestion(mixed = true) }),
    REMOVE_MIXED_PREP_NL(dutch = true, heightDp = 560, content = { _, _ -> removePrepQuestion(mixed = true) }),
    REMOVE_MIXED_PREP_MADE(heightDp = 640, content = { _, _ -> removePrepQuestion(made = true, mixed = true) }),
    REMOVE_MIXED_PREP_MADE_NL(dutch = true, heightDp = 720, content = { _, _ -> removePrepQuestion(made = true, mixed = true) }),
    // A week whose only meal is of last week's batch: still to plan, no recipes missing, and nothing to buy because last week's list bought it.
    PLAN_PREPPED_TAIL(tailOnly = true, heightDp = 2400, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    SHOPPING_PREPPED_TAIL(tailOnly = true, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_PREPPED_TAIL_NL(tailOnly = true, dutch = true, content = { api, _ -> shopping(api, shoppingMode = false) }),
    // A share in the box on its last day: eat it today or throw it away; with the meals it can still go to.
    SPARE_LAST_DAY(heightDp = 400, content = { _, _ -> spareOnItsLastDay() }),
    SPARE_LAST_DAY_NL(dutch = true, heightDp = 400, content = { _, _ -> spareOnItsLastDay() }),
    // What was in Wednesday's dinner: a line changed, one left out, one added in pieces, one linked to nothing; the
    // later dinner the extra chicken leaves short, and the quick add-ons (#226).
    ADJUST_MEAL(heightDp = 1400, content = { api, _ -> AdjustMealScreen(api, MealPlace(FakeBackend.WEEK_START, 2, MealSlot.DINNER), {}) }),
    ADJUST_MEAL_NL(dutch = true, heightDp = 1400, content = { api, _ -> AdjustMealScreen(api, MealPlace(FakeBackend.WEEK_START, 2, MealSlot.DINNER), {}) }),
    // No recipe of mine is in the rotation, so the week stays empty and says why, with a way to the Recipes tab.
    // Dinner and lunch have recipes, so only breakfast and snack are said to lack them (issue 374).
    PLAN_SLOTS_WITHOUT_RECIPES(emptySlots = listOf(MealSlot.BREAKFAST, MealSlot.DINNER, MealSlot.SNACK), heightDp = 900, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_SLOTS_WITHOUT_RECIPES_NL(emptySlots = listOf(MealSlot.BREAKFAST, MealSlot.DINNER, MealSlot.SNACK), dutch = true, heightDp = 900, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    PLAN_EMPTY_ROTATION(emptyWeek = true, emptyRecipes = true, content = { api, _ -> PlanScreen(api, { _, _ -> }, {}, {}, {}) }),
    RECIPE_PICKER(heightDp = 1300, content = { api, _ -> recipePicker(api) }),
    // Standard meals (issue 265): Today with a skipped lunch and its chips, the Plan's skip sheet, the recipe's switch and the
    // picker with them first; in Dutch, and the sheet, switch and picker at font scale 2.
    SKIP_SHEET(heightDp = 420, content = { _, _ -> skipSheet() }),
    SKIP_SHEET_NL(dutch = true, heightDp = 460, content = { _, _ -> skipSheet() }),
    SKIP_SHEET_X2(heightDp = 760, fontScale = 2.0f, content = { _, _ -> skipSheet() }),
    STANDARD_SWITCH(heightDp = 340, content = { _, _ -> standardSwitch() }),
    STANDARD_SWITCH_NL(dutch = true, heightDp = 400, content = { _, _ -> standardSwitch() }),
    STANDARD_SWITCH_X2(heightDp = 560, fontScale = 2.0f, content = { _, _ -> standardSwitch() }),
    RECIPE_PICKER_STANDARD(heightDp = 1400, content = { api, _ -> recipePicker(api, standard = true) }),
    RECIPE_PICKER_STANDARD_NL(dutch = true, heightDp = 1400, content = { api, _ -> recipePicker(api, standard = true) }),
    RECIPE_PICKER_STANDARD_X2(heightDp = 2200, fontScale = 2.0f, content = { api, _ -> recipePicker(api, standard = true) }),
    SHOPPING(heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_MODE(heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = true) }),
    SHOPPING_WITHOUT_JUMBO(heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false, shops = setOf(Store.AH, Store.LIDL)) }),
    SHOPPING_EMPTY(emptyWeek = true, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_STORES(heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false, view = ShoppingView.STORE) }),
    SHOPPING_AT_JUMBO(heightDp = 1500, content = { api, _ -> shopping(api, shoppingMode = false, view = ShoppingView.STORE, store = Store.JUMBO) }),
    // The price verdicts under the deals (issue 118), weeks into the history, by section and per store, in both languages and at the largest font.
    SHOPPING_VERDICTS(laterVerdicts = true, shows = "Real deal", heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_VERDICTS_NL(laterVerdicts = true, shows = "Echte aanbieding", dutch = true, heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_VERDICTS_X2(laterVerdicts = true, shows = "No real discount", fontScale = 2.0f, heightDp = 6400, content = { api, _ -> shopping(api, shoppingMode = false) }),
    // In Dutch, whose words are longest ("aanbieding", "goedkoper"), down to the buy-ahead and stock-up rows.
    SHOPPING_VERDICTS_X2_NL(laterVerdicts = true, dutch = true, shows = "Geen echte korting", fontScale = 2.0f, heightDp = 7000, content = { api, _ -> shopping(api, shoppingMode = false) }),
    // A tap on a deal (issues 118 and 316): the dialog's title and body with the chicken's offer, its verdict, the cheaper pack, its
    // earlier offers and "Not this ingredient". Early on, the pepper's: too new to judge.
    DEAL_DETAIL(laterVerdicts = true, shows = "Earlier offers", heightDp = 640, content = { api, _ -> dealDetail(api, "i1") }),
    DEAL_DETAIL_NL(laterVerdicts = true, dutch = true, shows = "Eerdere aanbiedingen", heightDp = 700, content = { api, _ -> dealDetail(api, "i1") }),
    DEAL_DETAIL_X2(laterVerdicts = true, fontScale = 2.0f, shows = "Earlier offers", heightDp = 1400, content = { api, _ -> dealDetail(api, "i1") }),
    DEAL_DETAIL_X2_NL(laterVerdicts = true, dutch = true, fontScale = 2.0f, shows = "Eerdere aanbiedingen", heightDp = 1500, content = { api, _ -> dealDetail(api, "i1") }),
    DEAL_DETAIL_EARLY(shows = "Too new to judge", heightDp = 360, content = { api, _ -> dealDetail(api, "i9") }),
    SHOPPING_VERDICTS_STORES(laterVerdicts = true, shows = "Real deal", heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = false, view = ShoppingView.STORE) }),
    SHOPPING_VERDICTS_MODE_NL(laterVerdicts = true, shows = "Echte aanbieding", dutch = true, heightDp = 2200, content = { api, _ -> shopping(api, shoppingMode = true) }),
    // "Not this ingredient" on the pepper's deal (issue 316): the row without its chip, and the snackbar with Undo.
    SHOPPING_NOT_THIS_INGREDIENT(
        heightDp = 900,
        taps = listOf("AH €2.24" to "Not this ingredient", "Not this ingredient" to "no longer counts as"),
        content = { api, _ -> shopping(api, shoppingMode = false) },
    ),
    SHOPPING_NOT_THIS_INGREDIENT_NL(
        dutch = true,
        heightDp = 900,
        taps = listOf("AH €2,24" to "Niet dit ingrediënt", "Niet dit ingrediënt" to "telt niet meer als"),
        content = { api, _ -> shopping(api, shoppingMode = false) },
    ),
    SHOPPING_NOT_THIS_INGREDIENT_X2(
        fontScale = 2.0f,
        heightDp = 1500,
        taps = listOf("AH €2.24" to "Not this ingredient", "Not this ingredient" to "no longer counts as"),
        content = { api, _ -> shopping(api, shoppingMode = false) },
    ),
    RECIPES(heightDp = 1100, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}) }),
    RECIPES_ROTATION(heightDp = 1100, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}, initialChoice = RotationChoice.IN_ROTATION) }),
    RECIPES_NOT_IN_ROTATION(heightDp = 800, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}, initialChoice = RotationChoice.OUT_OF_ROTATION) }),
    // Two recipes ticked: the bar has the count, "Select all" and the three buttons.
    RECIPES_SELECTING(heightDp = 1100, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}, initiallySelected = setOf(3L, 6L)) }),
    // In Dutch at 360 dp with the larger font, where the choices and the bar's buttons are longest (#190).
    RECIPES_NL(dutch = true, heightDp = 1100, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}) }),
    RECIPES_SELECTING_NL(dutch = true, heightDp = 1100, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}, initiallySelected = setOf(3L, 6L)) }),
    BANK(heightDp = 1100, content = { api, _ -> RecipeBankScreen(api, {}, {}, {}) }),
    BANK_NL(dutch = true, heightDp = 1100, content = { api, _ -> RecipeBankScreen(api, {}, {}, {}) }),
    // A short screen, as in landscape, in Dutch with the larger font: the header scrolls away with the rows and the sections slide sideways.
    BANK_SHORT_NL(dutch = true, heightDp = 360, content = { api, _ -> RecipeBankScreen(api, {}, {}, {}) }),
    // A recipe of the bank opened: read-only, with the way to add it and the planner's choice under it.
    BANK_RECIPE(heightDp = 1700, content = { api, _ -> RecipeDetailScreen(api, 9, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}) }),
    // One of my recipes outside the rotation, and one whose file has left the cooking site.
    RECIPE_NOT_IN_ROTATION(heightDp = 1700, content = { api, _ -> RecipeDetailScreen(api, 3, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}) }),
    RECIPE_REMOVED_FROM_SITE(heightDp = 1700, content = { api, _ -> RecipeDetailScreen(api, 6, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}) }),
    // The list was loaded, then the server could not be reached on a refresh: the list stays, with the line and its Retry below.
    RECIPES_REFRESH_FAILED(heightDp = 1100, content = { api, _ -> recipesRefreshFailed(api) }),
    // The Recipes tab (issue 472): my recipes ranked by the week's offers with one picked, in Dutch, with every store switched off,
    // and with no recipe to rank; and the recipe's page, with a line the app could not count, picked, in Dutch.
    RECIPES_TAB(heightDp = 2200, setup = { it.pickedRecipes += 4L to 2 }, shows = "Biggest saving", content = { api, _ -> RecipesTab(api, allStores, {}, {}, {}) }),
    RECIPES_TAB_NL(dutch = true, heightDp = 2300, setup = { it.pickedRecipes += 4L to 2 }, shows = "Grootste besparing", content = { api, _ -> RecipesTab(api, allStores, {}, {}, {}) }),
    RECIPES_TAB_NO_STORE(
        heightDp = 700, shows = "Biggest saving", taps = listOf("AH" to "Jumbo", "Jumbo" to "Lidl", "Lidl" to "Pick at least one store"),
        content = { api, _ -> RecipesTab(api, allStores, {}, {}, {}) },
    ),
    RECIPES_TAB_EMPTY(emptyRecipes = true, heightDp = 800, shows = "None of your recipes", content = { api, _ -> RecipesTab(api, allStores, {}, {}, {}) }),
    RECIPE_PAGE(heightDp = 1500, setup = { it.withUnlinkedLine(4) }, shows = "If you eat it today", content = { api, _ -> RecipePageScreen(api, 4, {}, {}, {}, {}, {}) }),
    RECIPE_PAGE_PICKED(heightDp = 1500, setup = { it.withUnlinkedLine(4); it.pickedRecipes += 4L to 2 }, shows = "Picked for this week", content = { api, _ -> RecipePageScreen(api, 4, {}, {}, {}, {}, {}) }),
    RECIPE_PAGE_NL(dutch = true, heightDp = 1600, setup = { it.withUnlinkedLine(4) }, shows = "Als je het vandaag eet", content = { api, _ -> RecipePageScreen(api, 4, {}, {}, {}, {}, {}) }),
    RECIPES_EMPTY(emptyRecipes = true, content = { api, _ -> RecipeListScreen(api, {}, {}, {}, {}) }),
    // With its optional toppings, one counted in pieces (#226).
    RECIPE_DETAIL(heightDp = 1900, content = { api, _ -> RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}) }),
    RECIPE_DETAIL_NL(dutch = true, heightDp = 1900, content = { api, _ -> RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}) }),
    // The editor of rows (issue 342) on a recipe taken from the cooking site: the totals, two groups, rows that count, salt
    // left out on purpose, a unit of the site's own (the lemon) and a row that means nothing; tags, steps and keeps. In
    // both languages and at the largest font; and the search under the rows, with the account's own and a food to add.
    RECIPE_EDITOR(writing = true, heightDp = 2500, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_NL(writing = true, dutch = true, heightDp = 2600, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_X2(writing = true, heightDp = 3800, fontScale = 2.0f, shows = "coriander", content = { api, _ -> RecipeEditorScreen(api, 4, {}, {}) }),
    RECIPE_EDITOR_SEARCH(writing = true, heightDp = 640, shows = "Chickpeas", content = { api, _ -> ingredientSearch(api, "chick") }),
    RECIPE_EDITOR_SEARCH_NL(writing = true, dutch = true, heightDp = 640, shows = "Kikkererwten", content = { api, _ -> ingredientSearch(api, "chick") }),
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
    // Opened from a planned meal: the amounts of 1.5 of the recipe's 2 servings, and nothing to cook for leftovers.
    RECIPE_FROM_MEAL(heightDp = 1900, content = { api, _ ->
        RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}, meal = MealToCook(4, 0.75, 1.5, skipped = false))
    }),
    RECIPE_FROM_LEFTOVERS(heightDp = 1900, content = { api, _ ->
        RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}, meal = MealToCook(4, 0.75, 0.0, skipped = false))
    }),
    // A later meal of a batch made on Monday: nothing to cook, and what is in its box of 1.25 servings (issue 263).
    RECIPE_FROM_PREPPED_DAY(heightDp = 1900, content = { api, _ ->
        RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}, meal = MealToCook(4, 1.25, 0.0, skipped = false, prepMadeOn = FakeBackend.WEEK_START))
    }),
    RECIPE_FROM_PREPPED_DAY_NL(dutch = true, heightDp = 1900, content = { api, _ ->
        RecipeDetailScreen(api, 4, "NEVO online version 2025/9.0, RIVM, Bilthoven", {}, {}, meal = MealToCook(4, 1.25, 0.0, skipped = false, prepMadeOn = FakeBackend.WEEK_START))
    }),
    // Cook mode on the day a batch of 4 servings is made: what it cooks for whom, as the recipe says it (issue 263).
    COOK_MODE_PREP_DAY(heightDp = 1500, content = { api, _ ->
        RecipeDetailScreen(api, 4, null, {}, {}, meal = MealToCook(4, 1.5, 4.0, skipped = false, prepMadeOn = FakeBackend.TODAY), initiallyCooking = true)
    }),
    COOK_MODE_PREP_DAY_NL(dutch = true, heightDp = 1500, content = { api, _ ->
        RecipeDetailScreen(api, 4, null, {}, {}, meal = MealToCook(4, 1.5, 4.0, skipped = false, prepMadeOn = FakeBackend.TODAY), initiallyCooking = true)
    }),
    // Cook mode of a planned meal, the way it opens: scaled amounts, the first step current.
    COOK_MODE(heightDp = 1400, content = { api, _ ->
        RecipeDetailScreen(api, 4, null, {}, {}, meal = MealToCook(4, 0.75, 1.5, skipped = false), initiallyCooking = true)
    }),
    COOK_MODE_NL(dutch = true, heightDp = 1400, content = { api, _ ->
        RecipeDetailScreen(api, 4, null, {}, {}, meal = MealToCook(4, 0.75, 1.5, skipped = false), initiallyCooking = true)
    }),
    // Two ingredients and the first step ticked, so that the dimmed rows and the moved highlight are to be seen.
    COOK_MODE_TICKED(heightDp = 1400, content = { api, _ -> cookModeTicked(api, setOf(0, 1), setOf(0), eatable = false) }),
    // Every step done on a planned meal: the button that marks it eaten.
    COOK_MODE_DONE(heightDp = 1400, content = { api, _ -> cookModeTicked(api, setOf(0, 1, 2, 3, 4), setOf(0, 1, 2), eatable = true) }),
    OFFERS(heightDp = 800, content = { api, _ -> offers(api) }),
    OFFERS_EMPTY(emptyOffers = true, content = { api, _ -> offers(api) }),
    // The price verdicts (issue 118). Early, two days into the history: no offer says anything until it is opened.
    OFFERS_VERDICTS_EARLY(shows = "Too new to judge", heightDp = 800, content = { api, _ -> offers(api, initiallyOpen = setOf("Rode paprika 500 g")) }),
    // Weeks later: a real deal, one usually cheaper (opened: its line, the cheaper pack, its history and "Not this ingredient"), one better than usual.
    OFFERS_VERDICTS(laterVerdicts = true, shows = "Usually cheaper:", heightDp = 900, content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) }),
    OFFERS_VERDICTS_NL(laterVerdicts = true, shows = "Meestal goedkoper:", dutch = true, heightDp = 900, content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) }),
    OFFERS_VERDICTS_X2(laterVerdicts = true, shows = "Usually cheaper:", fontScale = 2.0f, heightDp = 1800, content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) }),
    OFFERS_VERDICTS_X2_NL(laterVerdicts = true, shows = "Meestal goedkoper:", dutch = true, fontScale = 2.0f, heightDp = 1900, content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) }),
    // "Not this ingredient" on the opened chicken (issue 316): gone from "My ingredients", and the snackbar with Undo.
    OFFERS_NOT_THIS_INGREDIENT(
        heightDp = 800,
        taps = listOf("Not this ingredient" to "no longer counts as"),
        content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) },
    ),
    OFFERS_NOT_THIS_INGREDIENT_NL(
        dutch = true,
        heightDp = 800,
        taps = listOf("Niet dit ingrediënt" to "telt niet meer als"),
        content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) },
    ),
    OFFERS_NOT_THIS_INGREDIENT_X2(
        fontScale = 2.0f,
        heightDp = 1500,
        taps = listOf("Not this ingredient" to "no longer counts as"),
        content = { api, _ -> offers(api, initiallyOpen = setOf("Kipdijfilet 600 g")) },
    ),
    PRICES(heightDp = 800, content = { api, _ -> PricesScreen(api, {}) }),
    PRICES_EMPTY(emptyPrices = true, content = { api, _ -> PricesScreen(api, {}) }),
    // The Progress tab (issue 477): the trend and its chart, the week with three days logged (the third still going) and the
    // averages of the two full ones, the advice and the weighings; in Dutch; and for an account without a weigh-in or a day logged.
    PROGRESS(heightDp = 1800, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_NL(dutch = true, heightDp = 1800, content = { api, _ -> ProgressScreen(api, {}, {}) }),
    PROGRESS_EMPTY(emptyProgress = true, heightDp = 1050, content = { api, _ -> ProgressScreen(api, {}, {}) }),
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
    // A screen's load error: the plain sentence, with the exception's own text behind "Details".
    LOAD_FAILED(content = { _, _ ->
        ErrorMessage(
            LocalStrings.current(TrackingMsg.WEIGHT_LOAD_FAILED),
            Load.Failed("unexpected end of stream on http://192.168.1.2:8080/api/weights", technical = true, lostConnection = true),
        ) {}
    }),
    PANTRY(heightDp = 760, content = { api, _ -> PantryScreen(api, {}) }),
    FOCUS_FILLED_BUTTON(heightDp = 200, content = { _, _ -> focusRing(0) }),
    FOCUS_OUTLINED_BUTTON(heightDp = 200, content = { _, _ -> focusRing(1) }),
    FOCUS_ICON_BUTTON(heightDp = 200, content = { _, _ -> focusRing(2) }),
    // What adding a recipe with an ingredient still to link says: two actions, in a snackbar.
    SNACKBAR_LINK(heightDp = 200, content = { _, _ -> addedSnackbar() }),
    SNACKBAR_LINK_NL(dutch = true, heightDp = 200, content = { _, _ -> addedSnackbar() }),
    // In Dutch, where "Boodschappen" and "Voortgang" are the longest labels of the bottom bar (#190).
    SHELL_NL(dutch = true, content = { _, settings -> shell(settings, AppLanguage.DUTCH) }),
    // The week of the shopping list must stay readable at the largest font setting (#190).
    SHOPPING_HEADER_X2(heightDp = 700, fontScale = 2.0f, content = { api, _ -> shopping(api, shoppingMode = false) }),
    SHOPPING_HEADER_X2_NL(dutch = true, heightDp = 700, fontScale = 2.0f, content = { api, _ -> shopping(api, shoppingMode = false) }),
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
    // The correction dialog of an ingredient's section and "keeps": its body, for the same reason.
    SECTION_CHOICES(heightDp = 1050, content = { _, _ ->
        val entry = IngredientSection(7, "Minced beef", "MEAT", "MEAT", "Albert Heijn: Rundergehakt", byHand = false, keeps = true, keepsAutomatic = true)
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(LocalStrings.current(IngredientsMsg.SECTION_FOR, entry.name), style = MaterialTheme.typography.headlineSmall)
            SectionChoices(entry, choice = null, onChoice = {}, keeps = true, onKeeps = {})
        }
    }),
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
    // Issue 314: a server that takes requests for an account offers the form; a login whose request waits says so.
    LOGIN_REGISTER(heightDp = 820, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.LOGIN_OPENED, error = null, busy = false, {}, {}, onRegister = {})
    }),
    LOGIN_WAITING(heightDp = 820, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.WAITING_FOR_APPROVAL, error = null, busy = false, {}, {}, onRegister = {})
    }),
    LOGIN_WAITING_NL(dutch = true, heightDp = 820, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.WAITING_FOR_APPROVAL, error = null, busy = false, {}, {}, onRegister = {})
    }),
    // The same at the largest font (issue 337).
    LOGIN_REGISTER_X2(heightDp = 1500, fontScale = 2.0f, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.LOGIN_OPENED, error = null, busy = false, {}, {}, onRegister = {})
    }),
    LOGIN_WAITING_X2(heightDp = 1700, fontScale = 2.0f, content = { _, _ ->
        LoginScreen(ServerSettings("https://mealplanner.example.nl"), serverKnown = true, LoggedOut.WAITING_FOR_APPROVAL, error = null, busy = false, {}, {}, onRegister = {})
    }),
    // The form that asks for an account (issue 314): empty; after Send with every field wrong; refused by the server; sent.
    // Each in Dutch and at font scale 2 too.
    REGISTER(heightDp = 900, content = { _, _ -> RegistrationScreen(send = { RegistrationReceipt(it.username) }, onBack = {}) }),
    REGISTER_NL(dutch = true, heightDp = 900, content = { _, _ -> RegistrationScreen(send = { RegistrationReceipt(it.username) }, onBack = {}) }),
    REGISTER_X2(heightDp = 1500, fontScale = 2.0f, content = { _, _ -> RegistrationScreen(send = { RegistrationReceipt(it.username) }, onBack = {}) }),
    REGISTER_PROBLEMS(heightDp = 1200, content = { _, _ -> registrationForm(wrongDraft, AccountsMsg.REGISTER_FIX_FIELDS) }),
    REGISTER_PROBLEMS_NL(dutch = true, heightDp = 1250, content = { _, _ -> registrationForm(wrongDraft, AccountsMsg.REGISTER_FIX_FIELDS) }),
    REGISTER_PROBLEMS_X2(heightDp = 2300, fontScale = 2.0f, content = { _, _ -> registrationForm(wrongDraft, AccountsMsg.REGISTER_FIX_FIELDS) }),
    REGISTER_REFUSED(heightDp = 960, content = { _, _ -> registrationForm(goodDraft, AccountsMsg.REFUSED_UNAVAILABLE) }),
    REGISTER_REFUSED_NL(dutch = true, heightDp = 960, content = { _, _ -> registrationForm(goodDraft, AccountsMsg.REFUSED_UNAVAILABLE) }),
    REGISTER_REFUSED_X2(heightDp = 1700, fontScale = 2.0f, content = { _, _ -> registrationForm(goodDraft, AccountsMsg.REFUSED_UNAVAILABLE) }),
    REGISTER_SENT(heightDp = 500, content = { _, _ -> RegistrationSent("zoe", onBack = {}) }),
    REGISTER_SENT_NL(dutch = true, heightDp = 500, content = { _, _ -> RegistrationSent("zoe", onBack = {}) }),
    REGISTER_SENT_X2(heightDp = 800, fontScale = 2.0f, content = { _, _ -> RegistrationSent("zoe", onBack = {}) }),
    // No server known yet (a debug build): the address is asked for; the last attempt could not reach it.
    LOGIN_ASKS_SERVER(heightDp = 860, content = { _, _ ->
        LoginScreen(
            ServerSettings("http://10.0.2.2:8080"), serverKnown = false, reason = null,
            error = "Could not start the login: Connection refused", busy = false, onLogin = {}, onOpenSettings = {},
        )
    }),
    SETTINGS(heightDp = 1350, content = { _, _ ->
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
            productPictures = true,
            onProductPictures = {},
            accountShops = AccountShops(MemorySettingsStorage().also { it.saveShops(setOf(Store.AH, Store.LIDL)) }, { ShopsSetting() }, { it }),
            loadShoppingAdvice = { ShoppingAdvice(stockUp = false) },
            saveShoppingAdvice = { it },
            onSave = {},
            onBack = {},
        )
    }),
    // The Notifications card (Android only): the defaults with weigh-in turned on, in both languages, with notifications refused
    // by Android, and at font scale 2 in both languages, where the hints are longest (prepped food to throw away, issue 264).
    // The "Not this ingredient" list of the Shopping card (issue 316): two offers set apart, each with "Take back"; in Dutch
    // and at font scale 2.
    SETTINGS_EXCLUSIONS(shows = "Hela curry", heightDp = 360, content = { api, _ -> excludedOffers(api) }),
    SETTINGS_EXCLUSIONS_NL(dutch = true, shows = "Hela curry", heightDp = 400, content = { api, _ -> excludedOffers(api) }),
    SETTINGS_EXCLUSIONS_X2(fontScale = 2.0f, shows = "Hela curry", heightDp = 800, content = { api, _ -> excludedOffers(api) }),
    // The owner's requests for an account in Settings (issue 314), in Dutch and at font scale 2 too; and the owner's
    // Notifications card, which has the switch for them.
    SETTINGS_REQUESTS(shows = "Max Muster", heightDp = 560, content = { _, _ -> accountRequests() }),
    SETTINGS_REQUESTS_NL(dutch = true, shows = "Max Muster", heightDp = 600, content = { _, _ -> accountRequests() }),
    SETTINGS_REQUESTS_X2(fontScale = 2.0f, shows = "Max Muster", heightDp = 1100, content = { _, _ -> accountRequests() }),
    NOTIFICATIONS_OWNER(heightDp = 960, content = { _, _ -> notificationsCard(allowed = true, owner = true) }),
    NOTIFICATIONS(heightDp = 860, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_NL(dutch = true, heightDp = 920, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_REFUSED(heightDp = 960, content = { _, _ -> notificationsCard(allowed = false) }),
    NOTIFICATIONS_X2(heightDp = 1600, fontScale = 2.0f, content = { _, _ -> notificationsCard(allowed = true) }),
    NOTIFICATIONS_X2_NL(dutch = true, heightDp = 1800, fontScale = 2.0f, content = { _, _ -> notificationsCard(allowed = true) }),
}

/** A form for an account filled in wrongly in every field. */
private val wrongDraft = RegistrationDraft("", "Zoe Example", "zoe@example", "zoe", "zoë")

/** A form for an account filled in rightly. */
private val goodDraft = RegistrationDraft("Zoe Example", "zoe", "zoe@example.org", "correct horse battery", "correct horse battery")

/** The form that asks for an account with [draft], every problem of it shown, and [refusal] under Send. */
@Composable
private fun registrationForm(draft: RegistrationDraft, refusal: Msg) {
    val t = LocalStrings.current
    RegistrationForm(draft, registrationProblems(draft, t), t(refusal), sending = false, onChange = {}, onFocus = { _, _ -> }, onSend = {}, onBack = {})
}

/** The owner's Requests card in Settings, with two requests waiting. */
@Composable
private fun accountRequests() {
    val waiting = listOf(
        AccountRequest("zoe", "Zoe Example", "zoe@example.org", "2026-11-17T09:12:00Z", "2026-12-01T09:12:00Z"),
        AccountRequest("max.muster", "Max Muster", "max.muster@example.org", "2026-11-18T08:00:00Z", "2026-12-02T08:00:00Z"),
    )
    val decisions = remember { AccountDecisions({ waiting }, { waiting }, { waiting }) }
    Column(Modifier.padding(16.dp)) { AccountRequestsCard(decisions, remember { SnackbarHostState() }) }
}

/**
 * The Notifications card with the default switches and the weigh-in on; [allowed] is whether Android lets the app post,
 * [owner] whether the account decides on requests for an account (issue 314), which only then has their switch.
 */
@Composable
private fun notificationsCard(allowed: Boolean, owner: Boolean = false) {
    val storage = remember { MemorySettingsStorage().also { it.saveNotificationOn(NotificationKind.WEIGH_IN, true) } }
    val access = object : NotificationAccess {
        override val allowed = MutableStateFlow(allowed)

        override fun ask() = Unit

        override fun openSettings() = Unit
    }
    Column(Modifier.padding(16.dp)) { NotificationsCard(NotificationSettings(storage, access), approvesRequests = owner) }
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
        shot.emptyWeek, shot.emptyOffers, shot.emptyPrices, shot.emptyRecipes, prepped = shot.prepped, sides = shot.sides, mixed = shot.mixed, tailOnly = shot.tailOnly, weekRest = shot.weekRest, emptySlots = shot.emptySlots,
        vacuum = shot.vacuum,
        standardMeals = shot.standardMeals,
        planning = shot.planning,
        nothingToSuggest = shot.nothingToSuggest,
        laterVerdicts = shot.laterVerdicts,
        writing = shot.writing,
        slotFoods = shot.slotFoods,
        loggedFoods = shot.loggedFoods,
        diary = shot.diary,
    )
        .also { it.profile = shot.profile }
        .also {
            if (shot.emptyProgress) {
                it.weights = WeightLog(emptyList(), actualKgPerWeek = null, suggestion = null)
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
            // Each comes from more than one answer (the list, the account's stores): wait for the node itself.
            shot.shows?.let { waitForText(it) }
            shot.taps.forEach { (target, shown) ->
                waitForText(target)
                compose.onNodeWithText(target).performClick()
                waitForText(shown)
                compose.waitForIdle()
            }
            compose.onNodeWithTag(FRAME).captureRoboImage(
                filePath = "src/androidHostTest/screenshots/${shot.name.lowercase()}_${look.name}.png",
                roborazziOptions = options(),
            )
        }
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
            LocalProductImageLoader provides pictures,
            LocalRecipeImages provides RecipeImages(pictures, "http://fake", { null }),
        ) {
            MealPlannerTheme(look.dark) {
                Surface(Modifier.testTag(FRAME).size(look.widthDp.dp, shot.heightDp.dp)) { content() }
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
                .map { arrayOf<Any>(shot, it) }
        }
    }
}

/** The stores of the Recipes tab's pictures: every one the app knows. */
private val allStores = Store.entries.toSet()

/** Cook mode of the fake backend's recipe 4 with [ingredients] and [steps] ticked, as it is while cooking; [eatable] for a meal still planned. */
@Composable
private fun cookModeTicked(api: ApiClient, ingredients: Set<Int>, steps: Set<Int>, eatable: Boolean) {
    val recipe by produceState<RecipeDetail?>(null) { value = api.recipe(4) }
    // The test waits for the loading text to go, so it stays until the recipe is there.
    recipe?.let { CookMode(it, 1.5 / 2, CookProgress(ingredients, steps), {}, onMarkEaten = if (eatable) ({}) else null) } ?: LoadingState()
}

/** The recipe list as loaded from [api], then shown with a client that cannot reach the server for its refresh. */
@Composable
private fun recipesRefreshFailed(api: ApiClient) {
    val memory = remember { ScreenMemory().apply { keep("recipes", runBlocking { api.recipes() }) } }
    val unreachable = remember {
        ApiClient(ServerSettings("http://localhost"), engine = MockEngine { respond("""{"error":"down"}""", HttpStatusCode.InternalServerError) })
    }
    CompositionLocalProvider(LocalScreenMemory provides memory) { RecipeListScreen(unreachable, {}, {}, {}, {}) }
}

/** A scanner whose camera permission is refused, for the pictures of the form's scan button. */
private val refusingScanner = object : BarcodeScanner {
    override var onResult: ((ScanResult) -> Unit)? = null
    override val cameraAllowed = false

    override fun scan() {
        onResult?.invoke(ScanResult.Refused)
    }

    override fun openSettings() = Unit
}
