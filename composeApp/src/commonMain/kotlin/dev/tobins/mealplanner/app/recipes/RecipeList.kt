package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.EmptyState
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Spot
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatEuro

/**
 * The Recipes tab's part "My recipes" (issue 533): the tab's search over the name, the tags and the ingredients, the filters "All", "On offer",
 * "Meals" and "To check", and a row for each recipe they leave, under the tab's [header]. A row opens the recipe ([onOpen]);
 * holding it starts selecting several ([selection]), to put back in the bank in one step. With none of my recipes yet it
 * says so, with the way to the bank (of [bankCount] recipes, when there is one: [onBank]) and to a new recipe ([onNew]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MinePart(
    state: RecipeListState,
    listState: LazyListState,
    selection: Selection,
    header: @Composable () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    filter: MineFilter,
    onFilter: (MineFilter) -> Unit,
    bankCount: Int?,
    onOpen: (Long) -> Unit,
    onBank: () -> Unit,
    onNew: () -> Unit,
) {
    val t = LocalStrings.current
    // Until my recipes are there, no list: one with only the spinner in it would lose the place it was left at (a re-created
    // activity restores it before the rows come).
    if (state.recipes == Load.Loading) {
        Column(Modifier.fillMaxSize().padding(horizontal = Spacing.ScreenEdge)) {
            header()
            LoadingState(Modifier.heightIn(min = 200.dp))
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
    ) {
        item(key = "header") { header() }
        when (val current = state.recipes) {
            Load.Loading -> Unit
            is Load.Failed -> item(key = "failed") { ErrorMessage(t(RecipesMsg.RECIPES_LOAD_FAILED), current) { state.reload() } }
            is Load.Ready -> if (current.value.isEmpty()) {
                item(key = "empty") {
                    val bank = bankCount?.takeIf { it > 0 }
                    EmptyState(
                        Spot.NoRecipes,
                        t(if (bank != null) RecipesMsg.NO_RECIPES_YET_BANK else RecipesMsg.NO_RECIPES_YET),
                        Modifier.heightIn(min = 360.dp),
                        actionLabel = if (bank != null) t(RecipesMsg.BROWSE_BANK_COUNT, bank) else t(RecipesMsg.NEW_RECIPE),
                        onAction = if (bank != null) onBank else onNew,
                        otherActionLabel = if (bank != null) t(RecipesMsg.NEW_RECIPE) else null,
                        onOtherAction = onNew,
                    )
                }
            } else {
                item(key = "search") { RecipeSearchField(query, onQuery) }
                item(key = "filters") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                        MineFilter.entries.forEach { entry ->
                            PillChip(entry.label(t, state.count(entry)), on = entry == filter, onClick = { onFilter(entry) })
                        }
                    }
                }
                item(key = "rows") {
                    val shown = state.shown(filter, query)
                    RowsCard(footer = t(if (shown.isEmpty()) RecipesMsg.NO_RECIPES_MATCH else RecipesMsg.HOLD_TO_SELECT)) {
                        shown.forEach { recipe ->
                            val selecting = selection.selecting
                            MineRow(
                                recipe,
                                selected = if (selecting) selection.contains(recipe.id) else null,
                                onClick = { if (selecting) selection.toggle(recipe.id) else onOpen(recipe.id) },
                                onLongClick = { if (!selecting) selection.start(recipe.id) },
                            )
                            HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The tab's search: one text for "My recipes" and the bank (issue 581), which each part shows above its filter, matched against
 * a recipe's name, its tags and its ingredients.
 */
@Composable
internal fun RecipeSearchField(query: String, onQuery: (String) -> Unit) {
    val t = LocalStrings.current
    AppTextField(
        value = query,
        onValueChange = onQuery,
        description = t(RecipesMsg.SEARCH_MINE),
        placeholder = { Text(t(RecipesMsg.SEARCH_MINE)) },
        singleLine = true,
        keyboardOptions = Typing.Plain,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The filter's chip: its name, with how many recipes it leaves for the two that are about a number ([count]). */
private fun MineFilter.label(t: Strings, count: Int): String = when (this) {
    MineFilter.ALL -> t(RecipesMsg.FILTER_ALL)
    MineFilter.ON_OFFER -> t(RecipesMsg.FILTER_ON_OFFER, count)
    MineFilter.MEALS -> t(RecipesMsg.FILTER_MEALS)
    MineFilter.TO_CHECK -> t(RecipesMsg.FILTER_TO_CHECK, count)
}

/** A card of rows, as "My recipes" and the bank list them, with a line of small print under the last ([footer]). */
@Composable
internal fun RowsCard(footer: String, rows: @Composable ColumnScope.() -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            rows()
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                Text(footer, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A recipe in "My recipes": its photo (the picture's ground where it has none), its name, and under it the kcal, protein and
 * cost of a serving, or in the check colour why it is not ranked, and, muted, when it is no longer on the cooking site; and this week's saving where there is one, at the end of
 * the row, or under the numbers where the row is too narrow for the name beside it (a small phone, a large font). [selected]
 * is a checkbox in front while selecting several, and a long press runs [onLongClick].
 */
@Composable
internal fun MineRow(recipe: RecipeSummary, selected: Boolean?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    val check = recipe.check()
    val picture = recipePicture(recipe.imageUrl)
    val saving = recipe.savingThisWeek()?.let { t(RecipesMsg.SAVE_EACH, formatEuro(it, t.locale)) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The width the row has, in the units of its text: below this the name would get too little room beside the tag.
        val narrow = maxWidth / LocalDensity.current.fontScale < 290.dp
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = t(RecipesMsg.SELECT_RECIPES))
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected != null) Checkbox(checked = selected, onCheckedChange = null)
            if (picture != null) {
                RecipePhoto(picture, Modifier.size(52.dp), corner = 12.dp)
            } else {
                Box(Modifier.size(52.dp).background(colors.picture, ThumbShape))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    recipe.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    recipe.mineFacts(t),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = if (check != null) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (check != null) colors.checkText else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Muted, not in the check colour: the recipe is still mine and counts as it did; there is nothing to do about it.
                if (recipe.removedFromSite) {
                    Text(t(RecipesMsg.REMOVED_FROM_SITE), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (narrow) saving?.let { Box(Modifier.padding(top = 2.dp)) { SavingTag(it) } }
            }
            if (!narrow) saving?.let { SavingTag(it) }
        }
    }
}

private val ThumbShape = RoundedCornerShape(12.dp)
