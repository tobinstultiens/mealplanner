package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.ui.todayIso
import kotlin.math.roundToInt

/**
 * The Recipes tab (issue 472, `docs/design/redesign/Recipes.dc.html`): my recipes ranked by this week's offers, each with its
 * saving and store, cost, kcal, protein, fibre and the offers on its ingredients, and "Pick for this week" on every card. A
 * bar says how many are picked and leads to the shopping list ([onOpenShopping]); the chips of the [shops] switch a store's
 * offers off, and the three parts of the control above the cards change the order. [onOpen] opens a recipe's page, and
 * [onOpenAll] the list of every recipe, which has the editor and the recipe bank.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipesTab(
    api: ApiClient,
    shops: Set<Store>,
    onOpen: (Long) -> Unit,
    onOpenAll: () -> Unit,
    onOpenShopping: () -> Unit,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val frontReturns = rememberFrontReturns()
    val snackbar = remember { SnackbarHostState() }
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipesTabServer() }
    val latestShops by rememberUpdatedState(shops)
    val week = remember { mondayOf(todayIso()) }
    val state = remember(server, memory) { RecipesTabState(server, scope, memory, TabVoice(snackbar), week) { latestShops } }

    LaunchedEffect(state, state.order, state.selected, state.reloads, frontReturns) { state.refresh() }

    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = { RefreshNotice(state.loaded) { state.reload() } },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            val selected = state.selected
            val ranked = (state.ranking as? Load.Ready)?.value?.recipes.orEmpty()
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
            ) {
                item(key = "header") { Header() }
                item(key = "bar") { PickedBar(state.pickedCount, onOpenShopping) }
                item(key = "stores") { StoreChips(state.chips, state::toggle) }
                item(key = "order") { OrderControl(state.order, state::orderBy) }
                when {
                    selected.isEmpty() -> item(key = "no-store") { Notice(t(RecipesMsg.NO_STORE_SELECTED)) }
                    state.ranking is Load.Loading -> item(key = "loading") { LoadingState(Modifier.heightIn(min = 200.dp)) }
                    state.ranking is Load.Failed -> item(key = "failed") {
                        ErrorMessage(t(RecipesMsg.RECIPES_LOAD_FAILED), state.ranking as Load.Failed) { state.reload() }
                    }
                    ranked.isEmpty() -> item(key = "nothing") { Notice(t(RecipesMsg.NOTHING_TO_RANK)) }
                    else -> {
                        if (ranked.none { it.offers.isNotEmpty() }) item(key = "no-offers") { Notice(t(RecipesMsg.NO_OFFERS_ON_RECIPES)) }
                        items(ranked, key = { it.recipeId }) { recipe ->
                            RecipeCard(
                                recipe,
                                picked = state.isPicked(recipe),
                                busy = state.isBusy(recipe),
                                onOpen = { onOpen(recipe.recipeId) },
                                onPick = { state.togglePick(recipe) },
                            )
                        }
                    }
                }
                item(key = "all") { AllMyRecipes(onOpenAll) }
            }
        }
    }
}

/** The tab's [PicksVoice] as snackbars. */
private class TabVoice(private val snackbar: SnackbarHostState) : PicksVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }
}

/** The screen's title and the line under it that says what the ranking is and that the day is decided later. */
@Composable
private fun Header() {
    val t = LocalStrings.current
    Column(Modifier.padding(top = 20.dp, bottom = 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t(RecipesMsg.RANKED_TITLE), style = MaterialTheme.typography.headlineMedium)
        Text(t(RecipesMsg.RANKED_INTRO), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The dark bar: how many dinners are picked, and the way to the shopping list. */
@Composable
private fun PickedBar(count: Int, onOpenShopping: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    Row(
        Modifier.fillMaxWidth().background(colors.forest, RoundedCorner18).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            t.plural(RecipesPlural.DINNERS_PICKED, count),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onForest,
        )
        Text(
            t(RecipesMsg.SHOPPING_LIST),
            Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpenShopping).padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.lime,
        )
    }
}

private val RoundedCorner18 = RoundedCornerShape(18.dp)

/** A chip for each store the account shops at: filled green while its offers count, an outline when switched off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreChips(chips: List<StoreChoice>, onToggle: (Store) -> Unit) {
    val colors = MaterialTheme.appColors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { chip ->
            FilterChip(
                selected = chip.on,
                onClick = { onToggle(chip.store) },
                label = { Text(chip.store.shortName(), Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)) },
                modifier = Modifier.heightIn(min = 44.dp),
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = chip.on,
                    borderColor = colors.line,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

/** The three orders as one control: the track with the chosen part raised on it. */
@Composable
private fun OrderControl(order: RecipeOrder, onChoose: (RecipeOrder) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    Row(
        Modifier.fillMaxWidth().background(colors.track, MaterialTheme.shapes.small).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RecipeOrder.entries.forEach { entry ->
            val chosen = entry == order
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp)
                    .background(if (chosen) colors.selectedSegment else Color.Transparent, SegmentShape)
                    .clickable(role = Role.Tab, onClick = { onChoose(entry) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    t(entry.label),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private val SegmentShape = RoundedCornerShape(11.dp)

private val RecipeOrder.label: RecipesMsg
    get() = when (this) {
        RecipeOrder.SAVING -> RecipesMsg.ORDER_SAVING
        RecipeOrder.PROTEIN -> RecipesMsg.ORDER_PROTEIN
        RecipeOrder.FIBRE -> RecipesMsg.ORDER_FIBRE
    }

/** A sentence in the middle of the list: why there are no cards. */
@Composable
private fun Notice(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** A recipe of the ranking: its saving and cost, its title, three numbers, the offers on it and the button that picks it. */
@Composable
private fun RecipeCard(recipe: RecipeServing, picked: Boolean, busy: Boolean, onOpen: () -> Unit, onPick: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { recipe.saveText(t)?.let { SavingTag(it) } }
                recipe.costPerServing?.let { Text(t(RecipesMsg.COST_EACH, formatEuro(it, t.locale)), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(
                recipe.title,
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 23.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Number(Modifier.weight(1f), recipe.kcal.kcalText(), "kcal", MaterialTheme.colorScheme.onSurface)
                Number(Modifier.weight(1f), recipe.proteinG.gramsText(), t(RecipesMsg.UNIT_PROTEIN), colors.protein)
                Number(Modifier.weight(1f), recipe.fibreG.gramsText(), t(RecipesMsg.UNIT_FIBRE), colors.fibre)
            }
            if (recipe.offers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = colors.divider)
                    recipe.offers.forEach { offer ->
                        Row(Modifier.fillMaxWidth().padding(top = if (offer == recipe.offers.first()) 4.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(offer.product, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                offer.deal?.takeIf { it.isNotBlank() } ?: t(CommonMsg.ON_OFFER),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.offer,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            PickButton(picked, enabled = !busy, onClick = onPick, Modifier.fillMaxWidth())
        }
    }
}

/** "Save €2.40 at AH": what the week's offers take off a serving, on the offer's own ground. */
@Composable
internal fun SavingTag(text: String) {
    val colors = MaterialTheme.appColors
    Text(
        text,
        Modifier.background(colors.offerTag, MaterialTheme.shapes.extraSmall).padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
        color = colors.offer,
    )
}

/** One number of a serving, big, with its unit under it in the muted colour. */
@Composable
private fun Number(modifier: Modifier, value: String, unit: String, color: Color) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em).numeric(), color = color)
        Text(unit, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * "Pick for this week" in the primary colour, or "Picked for this week" on soft green once picked; tapping a picked recipe
 * takes the pick back. [modifier] sets its width.
 */
@Composable
internal fun PickButton(picked: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small) {
    val t = LocalStrings.current
    if (picked) {
        val colors = MaterialTheme.appColors
        Button(
            onClick,
            modifier.heightIn(min = 44.dp),
            enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.softGreen,
                contentColor = colors.onSoftGreen,
                disabledContainerColor = colors.softGreen,
                disabledContentColor = colors.onSoftGreen,
            ),
        ) { Text(t(RecipesMsg.PICKED_FOR_WEEK), fontWeight = FontWeight.Bold) }
    } else {
        Button(onClick, modifier.heightIn(min = 44.dp), enabled, shape = shape) { Text(t(RecipesMsg.PICK_FOR_WEEK), fontWeight = FontWeight.Bold) }
    }
}

/** "All my recipes": the way to the list of every recipe, with its search, the editor and the recipe bank. */
@Composable
private fun AllMyRecipes(onClick: () -> Unit) {
    val t = LocalStrings.current
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .hairlineShadow(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(t(RecipesMsg.ALL_MY_RECIPES), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** "Save €2.40 at AH", from the offer that saves most; null when the week's offers take nothing off a serving. */
internal fun RecipeServing.saveText(t: Strings): String? =
    biggestSaving()?.let { (saving, store) -> t(RecipesMsg.SAVE_AT, formatEuro(saving, t.locale), store.shortName()) }

/** What the week's offers take off a serving and the store of the offer that saves most; null when they take nothing off. */
internal fun RecipeServing.biggestSaving(): Pair<Double, Store>? {
    val saving = savingPerServing?.takeIf { it >= 0.005 } ?: return null
    return offers.firstOrNull()?.let { saving to it.store }
}

internal fun Double?.kcalText(): String = this?.roundToInt()?.toString() ?: "–"

internal fun Double?.gramsText(): String = this?.roundToInt()?.let { "$it g" } ?: "–"
