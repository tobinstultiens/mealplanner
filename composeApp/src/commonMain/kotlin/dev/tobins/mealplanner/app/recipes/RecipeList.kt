package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.BackButton
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.EmptyState
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MenuAction
import dev.tobins.mealplanner.app.ui.OverflowMenu
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Spot
import dev.tobins.mealplanner.app.ui.WarningBadge
import dev.tobins.mealplanner.app.ui.rowText
import dev.tobins.mealplanner.app.ui.AppTextField

/**
 * The Recipes tab: my recipes, the ones added from the bank and the ones made in the app. A long press (or
 * "Select recipes" in the menu, for whoever has no long press) selects several, to remove in one step.
 * [initiallySelected] only says where a new screen starts: pictures and tests start it with a selection. With [onBack] the list is a screen opened from the Recipes tab ("All my recipes")
 * and has a back arrow; without, it is a tab.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeListScreen(
    api: ApiClient,
    onOpen: (Long) -> Unit,
    onOpenBank: () -> Unit,
    onNewRecipe: () -> Unit,
    initiallySelected: Set<Long>? = null,
    onBack: (() -> Unit)? = null,
) {
    val t = LocalStrings.current
    val frontReturns = rememberFrontReturns()
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    var mealsOnly by rememberSaveable { mutableStateOf(true) }
    val selection = rememberSaveable(saver = Selection.Saver) { Selection(initiallySelected) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipeListServer() }
    val latestStrings by rememberUpdatedState(t)
    // What the screen loads, sends and shows while that runs or fails is the state's; the composable draws it.
    val state = remember(server, memory) {
        RecipeListState(server, scope, memory, { latestStrings }, ListSnackbarVoice(snackbar), onChanged = selection::stop)
    }
    val loaded = state.loaded
    val bank = rememberBankOffered(api, state.reloads)

    LaunchedEffect(state, state.reloads, frontReturns) { state.refresh() }

    val mine = (state.recipes as? Load.Ready)?.value.orEmpty()
    val chosen = selection.ids.orEmpty()
    // Back leaves selecting instead of whatever Back does on a tab.
    BackHandler(enabled = selection.selecting, onBack = selection::stop)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selection.selecting) t(RecipesMsg.SELECT_RECIPES) else t(RecipesMsg.TAB_RECIPES)) },
                navigationIcon = {
                    if (selection.selecting) BarAction(AppIcons.Close, t(RecipesMsg.STOP_SELECTING), selection::stop) else onBack?.let { BackButton(it) }
                },
                actions = {
                    if (!selection.selecting) {
                        BarAction(AppIcons.Add, t(RecipesMsg.NEW_RECIPE), onNewRecipe)
                        BarAction(
                            AppIcons.Sync,
                            if (state.syncing) t(RecipesMsg.SYNCING) else t(RecipesMsg.SYNC),
                            busy = state.syncing,
                            onClick = { state.sync(bank = bank != null, onShow = onOpenBank) },
                        )
                        OverflowMenu(
                            MenuAction(AppIcons.Check, t(RecipesMsg.SELECT_RECIPES)) { selection.start() },
                        )
                    }
                },
            )
        },
        // The lines have a place of their own: the content ends above them, and snackbars show above them.
        bottomBar = {
            Column {
                if (selection.selecting) {
                    val shown = searched(mine, mealsOnly, query)
                    SelectionBar(chosen.size, onSelectAll = { selection.selectAll(shown.map { it.id }) }, aboveSystemBar = false) {
                        val any = chosen.isNotEmpty() && !state.acting
                        val picked = { mine.filter { it.id in chosen } }
                        // Only recipes of the cooking site not changed in the app go back to the bank; the rest are left out and counted.
                        SelectionAction(t(RecipesMsg.REMOVE_FROM_MINE), any) {
                            state.removeFromMine(picked())
                        }
                    }
                }
                RefreshNotice(loaded) { state.reload() }
            }
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        // The header scrolls with the rows, so that a short screen (landscape, a large font) is not taken up by it.
        val header: @Composable () -> Unit = {
            Column {
                AppTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(t(RecipesMsg.SEARCH_RECIPES)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.ScreenEdge),
                )
                FlowRow(Modifier.padding(horizontal = Spacing.ScreenEdge), horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                    FilterChip(
                        selected = mealsOnly,
                        onClick = { mealsOnly = !mealsOnly },
                        label = { Text(t(RecipesMsg.MEALS_ONLY)) },
                    )
                }
                // What "Meals only" leaves out is said, so that a recipe just added (a sauce) does not seem to have vanished.
                val hidden = if (mealsOnly) notMealsHidden(mine, query) else 0
                if (hidden > 0) NotShownLine(hidden) { mealsOnly = false }
                // With none of my recipes the empty state below has the button.
                if (mine.isNotEmpty()) BankLink(bank?.size, onOpenBank)
            }
        }
        when (val current = state.recipes) {
            Load.Loading -> Column(Modifier.padding(padding).fillMaxSize()) { header(); LoadingState() }
            is Load.Failed -> Column(Modifier.padding(padding).fillMaxSize()) {
                header()
                ErrorMessage(t(RecipesMsg.RECIPES_LOAD_FAILED), current) { state.reload() }
            }
            is Load.Ready -> {
                val shown = searched(current.value, mealsOnly, query)
                if (current.value.isEmpty()) {
                    Column(Modifier.padding(padding).fillMaxSize()) {
                        header()
                        EmptyState(
                            Spot.NoRecipes,
                            t(if (bank != null) RecipesMsg.NO_RECIPES_YET_BANK else RecipesMsg.NO_RECIPES_YET),
                            actionLabel = if (bank != null) t(RecipesMsg.BROWSE_BANK_COUNT, bank.size) else t(RecipesMsg.NEW_RECIPE),
                            onAction = if (bank != null) onOpenBank else onNewRecipe,
                            otherActionLabel = if (bank != null) t(RecipesMsg.NEW_RECIPE) else null,
                            onOtherAction = onNewRecipe,
                        )
                    }
                } else {
                    LazyColumn(Modifier.padding(padding).fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.ScreenEdge)) {
                        item(key = "header") { header() }
                        if (shown.isEmpty()) item(key = "none") { Text(t(RecipesMsg.NO_RECIPES_MATCH), Modifier.padding(Spacing.ScreenEdge)) }
                        items(shown, key = { it.id }) { recipe ->
                            val selecting = selection.selecting
                            RecipeRow(
                                recipe,
                                onClick = { if (selecting) selection.toggle(recipe.id) else onOpen(recipe.id) },
                                onLongClick = { if (!selecting) selection.start(recipe.id) },
                                selected = if (selecting) selection.contains(recipe.id) else null,
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

/** "2 recipes not shown (not meals)" with the way to show them: "Meals only" is on by default. */
@Composable
private fun NotShownLine(count: Int, onShow: () -> Unit) {
    val t = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onShow).padding(start = Spacing.ScreenEdge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t.plural(RecipesPlural.NOT_SHOWN, count), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onShow) { Text(t(RecipesMsg.SHOW_THEM)) }
    }
}

/**
 * "Browse the bank" with how many recipes wait in it: the way from my recipes to the ones to add. With the bank not
 * known ([count] null: its answer is on the way, or the server has no bank) the link keeps its place but is not drawn,
 * so that the rows under it do not move when the answer comes.
 */
@Composable
private fun BankLink(count: Int?, onClick: () -> Unit) {
    val t = LocalStrings.current
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (count != null) Modifier.clickable(onClick = onClick) else Modifier.alpha(0f).clearAndSetSemantics {})
            .padding(horizontal = Spacing.ScreenEdge, vertical = Spacing.Related),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(t(RecipesMsg.BROWSE_BANK), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            t.plural(RecipesPlural.BANK_RECIPES, count ?: 0),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A recipe in a list: the title, then nutrition left and cost right, then details and a warning badge.
 * A recipe with a photo shows it as a thumbnail at the end of the row, so the text of every row starts
 * at the same place; one without keeps the plain row, with no box in its place. [action] is a button under it, which has the text's whole width
 * (the bank's Add, whose Dutch word would squeeze it); [selected] is a checkbox in front while selecting several, and a
 * long press runs [onLongClick].
 */
@Composable
internal fun RecipeRow(
    recipe: RecipeSummary,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val t = LocalStrings.current
    val text = recipe.rowText(t)
    val picture = recipePicture(recipe.imageUrl)
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClick?.let { t(RecipesMsg.SELECT_RECIPES) })
            .padding(horizontal = Spacing.ScreenEdge, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
    ) {
        if (selected != null) Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.align(Alignment.CenterVertically))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
            Text(recipe.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (text.nutrition != null || text.cost != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
                    Text(text.nutrition.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    text.cost?.let { Text(it, style = MaterialTheme.typography.bodyMedium, softWrap = false) }
                }
            }
            text.details?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            text.warning?.let { WarningBadge(it) }
            // Cook this week ranks meals only (issue 471), so a building block of mine is never there.
            if (recipe.added && recipe.kind == RecipeKind.COMPONENT) WarningBadge(t(RecipesMsg.NOT_A_MEAL_SKIPPED))
            if (recipe.removedFromSite) {
                Text(t(RecipesMsg.REMOVED_FROM_SITE), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            action?.invoke()
        }
        picture?.let { RecipePhoto(it, Modifier.size(72.dp)) }
    }
}

/** The Recipes tab's [RecipeListVoice] as snackbars. */
private class ListSnackbarVoice(private val snackbar: SnackbarHostState) : RecipeListVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }

    override suspend fun offer(message: String, actionLabel: String?): Boolean =
        snackbar.showSnackbar(message, actionLabel = actionLabel) == SnackbarResult.ActionPerformed
}
