package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.RecipeCost
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeepScreenOn
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberRecreation
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MarkdownText
import dev.tobins.mealplanner.app.ui.MenuAction
import dev.tobins.mealplanner.app.ui.OverflowMenu
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.SwitchRow
import dev.tobins.mealplanner.app.ui.displayText
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.headline
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.rememberChangeQueue
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.PrimaryButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeDetailScreen(
    api: ApiClient,
    recipeId: Long,
    nutritionSource: String?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    initiallyCooking: Boolean = false,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val frontReturns = rememberFrontReturns()
    val scroll = rememberScrollState()
    val snackbar = remember { SnackbarHostState() }
    // What the page loads, sends and shows while that runs or fails is the state's; this draws it. The state reads the latest
    // language when it needs it.
    val latestStrings by rememberUpdatedState(t)
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipeServer() }
    val accessibility = LocalAccessibilityManager.current
    val voice = remember(snackbar, accessibility) { SnackbarVoice(snackbar, accessibility) { latestStrings } }
    // The changes outlive the page: one still waiting its turn when the person goes back is sent all the same (issue 433).
    val changes = rememberChangeQueue("recipe:$recipeId")
    // The "Undo" on offer is kept for a re-created activity (issue 401), and only for that (issue 433); the rest is loaded again.
    val recreating = rememberRecreation()
    val page = rememberSaveable(server, changes, memory, recipeId, saver = RecipeState.saver(recreating) { RecipeState(server, scope, changes, memory, recipeId, { latestStrings }, voice, it) }) {
        RecipeState(server, scope, changes, memory, recipeId, { latestStrings }, voice)
    }
    val state = page.recipe
    var confirmingDelete by remember { mutableStateOf(false) }
    // Cook mode and its ticks live as long as the recipe is open (App forgets them with the screen).
    var cookMode by rememberSaveable(recipeId) { mutableStateOf(initiallyCooking) }
    var progress by rememberSaveable(recipeId, stateSaver = CookProgress.Saver) { mutableStateOf(CookProgress()) }
    BackHandler(enabled = cookMode) { cookMode = false }
    LaunchedEffect(page.loaded, page.reloads, frontReturns) { page.refresh() }
    LaunchedEffect(page) { page.offerKept() }

    val opened = (state as? Load.Ready)?.value?.summary
    if (confirmingDelete && opened != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(t(RecipesMsg.DELETE_RECIPE_TITLE, opened.title)) },
            // A copy of a cooking-site recipe goes for good too, but the site's file comes back to the bank.
            text = { Text(t(if (opened.source == RecipeSource.COOKING_SITE) RecipesMsg.DELETE_TAKEN_RECIPE_TEXT else RecipesMsg.DELETE_RECIPE_TEXT)) },
            confirmButton = { TextButton(onClick = { confirmingDelete = false; page.delete(onBack) }) { Text(t(RecipesMsg.DELETE), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text(t(CommonMsg.CANCEL)) } },
        )
    }

    KeepScreenOn(cookMode)
    // Back from cook mode goes to the recipe, back from the recipe leaves it.
    // A change on its way: the controls stay usable, and one tapped meanwhile is sent after it (issue 401).
    val saving = t(RecipesMsg.RECIPE_SAVING).takeIf { page.busy }
    SubScreen(opened?.title ?: t(RecipesMsg.RECIPE), if (cookMode) ({ cookMode = false }) else onBack, snackbar = snackbar, notice = { RefreshNotice(page.loaded, aboveSystemBar = true) { page.reload() } }, saving = saving, actions = {
        // Every one of my recipes is edited in the app (issue 342), also one taken from the cooking site; the bank's is the site's.
        if (opened != null && opened.added) {
            BarAction(AppIcons.Edit, t(RecipesMsg.EDIT_RECIPE), onEdit)
            // What leaves a recipe: one of the cooking site not changed in the app goes back to the bank, any other is deleted.
            if (opened.hasBank()) {
                OverflowMenu(MenuAction(AppIcons.Close, t(RecipesMsg.REMOVE_FROM_MINE)) { page.putBack() })
            } else {
                OverflowMenu(MenuAction(AppIcons.Close, t(RecipesMsg.DELETE)) { confirmingDelete = true })
            }
        }
    }) { padding ->
        when (val current = state) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> Box(Modifier.padding(padding)) {
                ErrorMessage(t(RecipesMsg.RECIPE_LOAD_FAILED), current) { page.reload() }
            }
            is Load.Ready -> {
                val recipe = current.value
                if (cookMode) {
                    CookMode(recipe, null, progress, { progress = it }, modifier = Modifier.padding(padding))
                    return@SubScreen
                }
                Column(
                    Modifier.padding(padding).fillMaxSize().verticalScroll(scroll).padding(Spacing.ScreenEdge),
                    verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
                ) {
                    if (recipe.ingredients.isNotEmpty() || recipe.instructions.isNotBlank()) {
                        PrimaryButton(onClick = { cookMode = true }, Modifier.fillMaxWidth()) { Text(t(RecipesMsg.COOK)) }
                    }
                    recipePicture(recipe.summary.imageUrl)?.let { RecipePhoto(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) }
                    if (recipe.summary.tags.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                            recipe.summary.tags.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                        }
                    }
                    recipe.summary.servings?.let {
                        Text(t.plural(RecipesPlural.MAKES_SERVINGS, it), style = MaterialTheme.typography.labelLarge)
                    }
                    if (recipe.summary.removedFromSite) {
                        Text(t(RecipesMsg.REMOVED_FROM_SITE), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!recipe.summary.added) {
                        PrimaryButton(onClick = { page.add() }, modifier = Modifier.fillMaxWidth()) { Text(t(RecipesMsg.ADD_TO_MY_RECIPES)) }
                    }
                    recipe.summary.nutrition?.let { NutritionCard(it, nutritionSource) }
                    recipe.summary.cost?.let { CostCard(it) }
                    // Rating and the rotation are about one of my recipes: none until it is added.
                    if (recipe.summary.added) {
                        // Each control sends what it shows it will do; one tapped while a change is on its way goes after it.
                        RatingRow(recipe.summary.rating) { rating -> page.rate(rating) }
                        RotationRow(recipe.summary.inRotation) { inRotation -> page.setInRotation(inRotation) }
                    }
                    // The reading content can be selected and copied; the controls above stay out of it.
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
                            if (recipe.ingredients.isEmpty()) {
                                Text(
                                    t(RecipesMsg.NO_STRUCTURED_INGREDIENTS),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(t(RecipesMsg.INGREDIENTS), style = MaterialTheme.typography.titleMedium)
                                var group: String? = null
                                for (mapped in recipe.ingredients) {
                                    val line = mapped.line
                                    if (line.group != group) {
                                        group = line.group
                                        group?.let { SectionHeader(it) }
                                    }
                                    Column {
                                        Text("•  ${line.displayText(t.locale)}")
                                        mapped.ingredientName?.let { name ->
                                            Text(
                                                "     $name" + when {
                                                    mapped.negligible -> " · " + t(RecipesMsg.NOT_COUNTED)
                                                    mapped.grams != null -> " · ${formatGrams(mapped.grams, t.locale)}"
                                                    mapped.line.amount == null -> ""
                                                    else -> " · " + t(RecipesMsg.WEIGHT_UNKNOWN)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                            if (recipe.instructions.isNotBlank()) {
                                HorizontalDivider()
                                MarkdownText(recipe.instructions)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The recipe page's [RecipeVoice]: snackbars on [snackbar], in the language [strings] gives. "Undo" shows until the state stops waiting for it, which counts its time itself so that a
 * re-created page offers it for the time it has left; that time is a long snackbar's, as [accessibility] adjusts it.
 */
private class SnackbarVoice(
    private val snackbar: SnackbarHostState,
    private val accessibility: AccessibilityManager?,
    private val strings: () -> Strings,
) : RecipeVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }

    // As Material's snackbar host times a long snackbar with an action.
    override val undoMillis: Long
        get() = accessibility?.calculateRecommendedTimeoutMillis(LONG_SNACKBAR_MILLIS, containsIcons = true, containsText = true, containsControls = true)
            ?: LONG_SNACKBAR_MILLIS

    override suspend fun announceAdded(message: String, unlinked: Int): Boolean {
        var tapped = false
        snackbar.announceAdded(strings(), message, unlinked, SnackbarDuration.Indefinite) { tapped = true }
        return tapped
    }

    override suspend fun offerUndo(message: String): Boolean =
        snackbar.showSnackbar(message, actionLabel = strings()(CommonMsg.UNDO), duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed

    private companion object {
        /** How long Material shows a [SnackbarDuration.Long] snackbar. */
        const val LONG_SNACKBAR_MILLIS = 10_000L
    }
}

/**
 * The switch that puts one of my recipes in my rotation, with a line on what that means: the choice of the list of my recipes
 * it is filed under. Nothing else in the app reads it since the planner went (issue 478); the server's planner still does.
 */
@Composable
private fun RotationRow(inRotation: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
        SwitchRow(t(RecipesMsg.IN_MY_ROTATION), inRotation, enabled = true, onChange)
        Text(
            t(if (inRotation) RecipesMsg.ROTATION_ON_HINT else RecipesMsg.ROTATION_OFF_HINT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Five stars, each a 48 dp target; tapping the current rating clears it. */
@Composable
private fun RatingRow(rating: Int?, onRate: (Int?) -> Unit) {
    val t = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(t(RecipesMsg.RATING), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
        for (star in 1..5) {
            val filled = rating != null && star <= rating
            IconButton(onClick = { onRate(if (rating == star) null else star) }) {
                Icon(
                    if (filled) AppIcons.StarFilled else AppIcons.Star,
                    contentDescription = t.plural(RecipesPlural.RATE_STARS, star),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun NutritionCard(nutrition: RecipeNutrition, source: String?) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
            Text(t(RecipesMsg.PER_SERVING), style = MaterialTheme.typography.labelLarge)
            Text(nutrition.headline(t), style = MaterialTheme.typography.titleLarge)
            with(nutrition.perServing) {
                Text(
                    t(RecipesMsg.NUTRITION_MACROS, formatGrams(fatG, t.locale), formatGrams(carbsG, t.locale), formatGrams(fibreG, t.locale)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!nutrition.complete) {
                Text(
                    t.plural(RecipesPlural.INCOMPLETE, nutrition.uncounted.size, nutrition.uncounted.joinToString("; ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (nutrition.unquantified.isNotEmpty()) {
                Text(
                    t(RecipesMsg.TOO_LOW, nutrition.unquantified.joinToString("; ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (nutrition.approximate) {
                Text(
                    t(RecipesMsg.APPROXIMATE),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            source?.let {
                Text(t(RecipesMsg.SOURCE, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CostCard(cost: RecipeCost) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
            Text(t(RecipesMsg.COST_PER_SERVING), style = MaterialTheme.typography.labelLarge)
            Text("≈ ${formatEuro(cost.perServingWithOffers, t.locale)}", style = MaterialTheme.typography.titleLarge.numeric())
            if (cost.perServingWithOffers < cost.perServing - 0.005) {
                Text(
                    t(RecipesMsg.COST_SAVED, formatEuro(cost.perServing, t.locale), formatEuro(cost.perServing - cost.perServingWithOffers, t.locale)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (cost.estimated.isNotEmpty()) {
                Text(
                    t(RecipesMsg.COST_ESTIMATED, cost.estimated.joinToString("; ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(t(RecipesMsg.COST_SOURCE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
