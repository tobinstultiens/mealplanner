package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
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
import dev.tobins.mealplanner.app.ui.UndoBar
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.ui.todayIso
import kotlin.math.roundToInt

/** The three parts of the Recipes tab (issue 533), each with the address it has in the browser (`Route`). */
enum class RecipesPart(val slug: String) {
    /** My recipes ranked by this week's offers, as the tab was before (issue 472). */
    WEEK("week"),

    /** Every recipe of mine, with the search and the filters. */
    MINE("mine"),

    /** The recipes of the cooking site, to add to mine. */
    BANK("bank");

    companion object {
        /** The part of [slug]; this week for one the app does not know. */
        fun of(slug: String): RecipesPart = entries.firstOrNull { it.slug == slug } ?: WEEK

        /** Keeps the part shown in the saved instance state by its slug. */
        val Saver: Saver<RecipesPart, String> = Saver(save = { it.slug }, restore = { of(it) })
    }
}

/**
 * The Recipes tab (issue 533, `docs/design/recipes-ux/Main.dc.html`): the title with "New recipe", which opens the sheet of the
 * ways to start one ([onPasteRecipe] is "Paste a recipe", the paste screen, and [onNewRecipe] "Type it", the empty editor), and the three parts, of which [part] is shown and
 * [onPart] changes it. "This week" is the ranking of issue 472 (`docs/design/redesign/Recipes.dc.html`): my recipes ranked by
 * this week's offers at the [shops], a bar with the picks that leads to the shopping list ([onOpenShopping]), the stores' chips
 * with the order beside them, and "Pick for this week" on every card. "My recipes" is every recipe of mine with a search and filters, and "Bank"
 * the recipes of the cooking site to add. [onOpen] opens one of my recipes on its page, and [onOpenFromBank] a recipe of the
 * bank, on the same page. Holding a row of "My recipes" or the bank selects several; [initiallySelected] only says where a new
 * screen starts (pictures and tests start it with a selection).
 *
 * "Copy one of mine" in the New recipe sheet asks which recipe and hands [onCopied] a copy of it, not saved, for the editor. After
 * a recipe was deleted from its page, "My recipes" shows the bar of [undo] with "Undo", which brings it back and opens it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipesTab(
    api: ApiClient,
    shops: Set<Store>,
    part: RecipesPart,
    onPart: (RecipesPart) -> Unit,
    onOpen: (Long) -> Unit,
    onOpenFromBank: (Long) -> Unit,
    onNewRecipe: () -> Unit,
    onPasteRecipe: () -> Unit,
    onOpenShopping: () -> Unit,
    onCopied: (RecipeDraft) -> Unit = {},
    undo: RecipeUndo = rememberRecipeUndo(),
    initiallySelected: Set<Long>? = null,
    /** "Ask Claude or ChatGPT" in the sheet: the screen with the request to a chat assistant (issue 539). */
    onAskAssistant: () -> Unit = {},
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val frontReturns = rememberFrontReturns()
    val snackbar = remember { SnackbarHostState() }
    val memory = rememberScreenMemory()
    val latestShops by rememberUpdatedState(shops)
    val latestStrings by rememberUpdatedState(t)
    val week = remember { mondayOf(todayIso()) }
    val selection = rememberSaveable(saver = Selection.Saver) { Selection(initiallySelected) }
    // What each part loads, sends and shows is its state's; the composables draw it. All three load with the tab, as the
    // control above the parts counts my recipes and the bank.
    fun newWeekState(order: RecipeOrder?, off: Set<Store>?) =
        RecipesTabState(api.recipesTabServer(), scope, memory, TabVoice(snackbar), week, order, off) { latestShops }
    val weekState = rememberSaveable(api, memory, saver = RecipesTabState.saver(::newWeekState)) { newWeekState(null, null) }
    // One rule for all three parts: whatever changes the account's recipes in one part (Remove, Add, the Undo of either, a
    // sync, an import) ends selecting and loads the other two again; the part it happened in shows the answer already. A
    // recipe saved or deleted in the editor or on its page shows when the tab is in front again ([frontReturns]), as every
    // part loads again then.
    // Each part's reload, set below once the parts exist (a part's state is made before the others it reloads).
    val reloads = remember { mutableMapOf<RecipesPart, () -> Unit>() }
    fun recipesChanged(by: RecipesPart) {
        selection.stop()
        reloads.filterKeys { it != by }.values.forEach { it() }
    }
    val mine = remember(api, memory) {
        RecipeListState(api.recipeListServer(), scope, memory, { latestStrings }, TabVoice(snackbar)) { recipesChanged(RecipesPart.MINE) }
    }
    val bank = remember(api, memory) {
        RecipeBankState(api.recipeBankServer(), scope, memory, { latestStrings }, BankSnackbarVoice(snackbar) { latestStrings }) {
            recipesChanged(RecipesPart.BANK)
        }
    }
    reloads[RecipesPart.WEEK] = weekState::reload
    reloads[RecipesPart.MINE] = mine::reload
    reloads[RecipesPart.BANK] = bank::reload
    // Each part keeps its place while another is shown, and while a recipe opened from it is in front.
    val weekList = rememberLazyListState()
    val mineList = rememberLazyListState()
    val bankList = rememberLazyListState()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var choosingCopy by rememberSaveable { mutableStateOf(false) }
    // What the person is doing in "My recipes" and the bank: what is typed in the search, which is one for both (issue 581), the
    // filter of "My recipes" and the section of the bank chosen.
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(MineFilter.ALL) }
    var section by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(weekState, weekState.order, weekState.selected, weekState.reloads, frontReturns) { weekState.refresh() }
    LaunchedEffect(mine, mine.reloads, frontReturns) { mine.refresh() }
    LaunchedEffect(bank, bank.reloads, frontReturns) { bank.refresh() }
    // A selection belongs to the part it was made in.
    LaunchedEffect(part) { if (part == RecipesPart.WEEK) selection.stop() }
    // Back leaves selecting instead of whatever Back does on a tab.
    BackHandler(enabled = selection.selecting, onBack = selection::stop)

    val header: @Composable () -> Unit = {
        TabHeader(
            selecting = selection.selecting,
            part = part,
            mineCount = mine.count,
            bankCount = bank.count,
            onPart = { if (it != part) { selection.stop(); onPart(it) } },
            onNew = { sheetOpen = true },
            onStopSelecting = selection::stop,
        )
    }

    // The bar of a recipe deleted from its page shows over "My recipes", where the app went after it.
    val deleted = (undo.offered as? RecipeUndoOffer.Deleted)?.takeIf { part == RecipesPart.MINE }
    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbar) },
        floatingActionButton = {
            deleted?.let { offer ->
                UndoBar(t(RecipesMsg.DELETED_ONE, offer.title), onUndo = { if (undo.take(offer)) mine.restore(offer, onOpen) }, Modifier.padding(horizontal = 16.dp))
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        // The lines have a place of their own: the content ends above them, and snackbars show above them.
        bottomBar = {
            Column {
                if (selection.selecting) {
                    val chosen = selection.ids.orEmpty()
                    when (part) {
                        RecipesPart.MINE -> SelectionBar(chosen.size, onSelectAll = { selection.selectAll(mine.shown(filter, query).map { it.id }) }, aboveSystemBar = false) {
                            SelectionAction(t(RecipesMsg.REMOVE_FROM_MINE), chosen.isNotEmpty() && !mine.acting) {
                                mine.removeFromMine(mine.shown(MineFilter.ALL, "").filter { it.id in chosen })
                            }
                        }
                        RecipesPart.BANK -> SelectionBar(chosen.size, onSelectAll = { selection.selectAll(bank.toAdd(section.ifEmpty { null }, query).map { it.id }) }, aboveSystemBar = false) {
                            SelectionAction(t(RecipesMsg.ADD_TO_MY_RECIPES), chosen.isNotEmpty() && !bank.acting) {
                                bank.add(bank.toAdd(null).filter { it.id in chosen })
                            }
                        }
                        RecipesPart.WEEK -> Unit
                    }
                }
                when (part) {
                    RecipesPart.WEEK -> RefreshNotice(weekState.loaded) { weekState.reload() }
                    RecipesPart.MINE -> RefreshNotice(mine.loaded) { mine.reload() }
                    RecipesPart.BANK -> RefreshNotice(bank.loaded) { bank.reload() }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (part) {
                RecipesPart.WEEK -> WeekPart(weekState, weekList, header, onOpen, onOpenShopping)
                RecipesPart.MINE -> MinePart(
                    mine, mineList, selection, header,
                    query = query, onQuery = { query = it }, filter = filter, onFilter = { filter = it },
                    bankCount = bank.count, onOpen = onOpen, onBank = { onPart(RecipesPart.BANK) }, onNew = { sheetOpen = true },
                )
                RecipesPart.BANK -> BankPart(
                    bank, bankList, selection, header,
                    query = query, onQuery = { query = it }, section = section, onSection = { section = it }, onOpen = onOpenFromBank,
                )
            }
        }
    }

    if (sheetOpen) {
        NewRecipeSheet(
            ways = newRecipeWays(
                onPaste = { sheetOpen = false; onPasteRecipe() },
                onTypeIt = { sheetOpen = false; onNewRecipe() },
                onCopy = { sheetOpen = false; choosingCopy = true },
                onAsk = { sheetOpen = false; onAskAssistant() },
            ),
            onDismiss = { sheetOpen = false },
        )
    }
    if (choosingCopy) {
        CopyOneOfMineSheet(
            mine.shown(MineFilter.ALL, ""),
            onChoose = { recipe -> choosingCopy = false; mine.copy(recipe, onCopied) },
            onDismiss = { choosingCopy = false },
        )
    }
}

/** The tab's [PicksVoice] and [RecipeListVoice] as snackbars. */
private class TabVoice(private val snackbar: SnackbarHostState) : PicksVoice, RecipeListVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }
}

/**
 * The tab's title with "New recipe", and under it the control of the three parts, "My recipes" and "Bank" each with how
 * many recipes they hold once that is known ([mineCount], [bankCount]). While selecting several, the title says so and a
 * close takes the place of "New recipe".
 */
@Composable
private fun TabHeader(
    selecting: Boolean,
    part: RecipesPart,
    mineCount: Int?,
    bankCount: Int?,
    onPart: (RecipesPart) -> Unit,
    onNew: () -> Unit,
    onStopSelecting: () -> Unit,
) {
    val t = LocalStrings.current
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleRow(
            title = { Text(if (selecting) t(RecipesMsg.SELECT_RECIPES) else t(RecipesMsg.TAB_RECIPES), style = MaterialTheme.typography.headlineMedium) },
            action = { if (selecting) BarAction(AppIcons.Close, t(RecipesMsg.STOP_SELECTING), onStopSelecting) else NewRecipeButton(onNew) },
        )
        val labels = listOf(
            t(RecipesMsg.PART_WEEK),
            mineCount?.let { t(RecipesMsg.PART_MINE_COUNT, it) } ?: t(RecipesMsg.PART_MINE),
            bankCount?.let { t(RecipesMsg.PART_BANK_COUNT, it) } ?: t(RecipesMsg.PART_BANK),
        )
        Segments(RecipesPart.entries.zip(labels), part, onPart, textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), fitLabels = true)
    }
}

/**
 * The title with the [action] at its end, centred on it. The title starts where every tab's title does, also where the
 * action is taller than it: the action then reaches into the space above.
 */
@Composable
private fun TitleRow(title: @Composable () -> Unit, action: @Composable () -> Unit) {
    Layout(content = { title(); action() }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val button = measurables[1].measure(loose)
        val gap = 12.dp.roundToPx()
        val text = measurables[0].measure(loose.copy(maxWidth = (constraints.maxWidth - button.width - gap).coerceAtLeast(0)))
        val shift = (text.height - button.height) / 2
        val height = maxOf(text.height, shift + button.height)
        layout(constraints.maxWidth, height) {
            text.placeRelative(0, 0)
            button.placeRelative(constraints.maxWidth - button.width, shift)
        }
    }
}

/** "New recipe": a pill in the primary colour with a plus, as "Log food" is on the diary. */
@Composable
private fun NewRecipeButton(onClick: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    // The plus is lime on the light green, and as the text on the dark one, where lime does not stand out.
    val plus = if (colors.primary.luminance() > 0.5f) colors.onPrimary else MaterialTheme.appColors.lime
    Row(
        Modifier.clip(CircleShape).background(colors.primary).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp).padding(start = 12.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Add, contentDescription = null, tint = plus, modifier = Modifier.size(18.dp))
        Text(t(RecipesMsg.NEW_RECIPE), style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = colors.onPrimary, maxLines = 1)
    }
}

/**
 * A segmented control: the track with the chosen part raised on it, one part for each of [parts] with its label. Used for the
 * tab's three parts (each read as a tab), and for the offers in the request to a chat assistant (read as a choice, [role],
 * with the chosen label in [chosenStyle]).
 *
 * The parts are equally wide. With [fitLabels], a label that does not fit its share on one line (the Dutch "Mijn recepten · 7"
 * on a small phone with a large font, issue 581) takes room from the labels that need less, as [segmentWidths] shares it.
 */
@Composable
internal fun <T> Segments(
    parts: List<Pair<T, String>>,
    chosen: T,
    onChoose: (T) -> Unit,
    textStyle: TextStyle,
    chosenStyle: TextStyle = textStyle,
    role: Role = Role.Tab,
    fitLabels: Boolean = false,
) {
    val colors = MaterialTheme.appColors
    val segment: @Composable (Modifier, T, String) -> Unit = { modifier, entry, label ->
        val selected = entry == chosen
        Box(
            modifier.heightIn(min = 40.dp)
                .background(if (selected) colors.selectedSegment else Color.Transparent, SegmentShape)
                .selectable(selected, role = role, onClick = { onChoose(entry) })
                // Fitted, a part can be as wide as its label: a little more room keeps the label off the raised part's edges.
                .padding(horizontal = if (fitLabels) 8.dp else 4.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = if (selected) chosenStyle else textStyle, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        }
    }
    val track = Modifier.fillMaxWidth().background(colors.track, MaterialTheme.shapes.small).padding(4.dp)
    if (!fitLabels) {
        Row(track.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEach { (entry, label) -> segment(Modifier.weight(1f).fillMaxHeight(), entry, label) }
        }
        return
    }
    Layout(content = { parts.forEach { (entry, label) -> segment(Modifier, entry, label) } }, modifier = track) { measurables, constraints ->
        val gap = 4.dp.roundToPx()
        val room = (constraints.maxWidth - gap * (measurables.size - 1)).coerceAtLeast(0)
        val widths = segmentWidths(
            room,
            least = measurables.map { it.minIntrinsicWidth(Int.MAX_VALUE) },
            most = measurables.map { it.maxIntrinsicWidth(Int.MAX_VALUE) },
        )
        // Every part as high as the highest, as the track is one band.
        val height = measurables.indices.maxOf { measurables[it].maxIntrinsicHeight(widths[it]) }.coerceAtLeast(constraints.minHeight)
        val placeables = measurables.mapIndexed { i, it -> it.measure(Constraints.fixed(widths[i], height)) }
        layout(constraints.maxWidth, height) {
            var x = 0
            placeables.forEach { it.placeRelative(x, 0); x += it.width + gap }
        }
    }
}

/**
 * How wide each part of a [Segments] with fitted labels is, of the [room] there is: equally wide while every label fits its share
 * on one line ([most]); else each gets at least its longest word ([least]) and the rest of the room goes to the labels that
 * want more, in the measure that they do; where even the longest words do not fit, in the measure of those.
 */
internal fun segmentWidths(room: Int, least: List<Int>, most: List<Int>): List<Int> {
    val count = least.size
    if (count == 0) return emptyList()
    val share = room / count
    val widths = when {
        most.all { it <= share } -> List(count) { share }
        most.sum() <= room -> { val extra = (room - most.sum()) / count; most.map { it + extra } }
        least.sum() >= room -> least.map { (it.toLong() * room / least.sum().coerceAtLeast(1)).toInt() }
        else -> {
            val spare = room - least.sum()
            val wants = most.indices.sumOf { most[it] - least[it] }.coerceAtLeast(1)
            least.indices.map { least[it] + ((most[it] - least[it]).toLong() * spare / wants).toInt() }
        }
    }
    // What rounding left over goes to the last part, so that the parts fill the track.
    return widths.dropLast(1) + (widths.last() + room - widths.sum())
}

private val SegmentShape = RoundedCornerShape(11.dp)

/**
 * "This week": the bar with the picks, the stores' chips, the order, and the ranked cards with the notices that say why
 * there are none, under the tab's [header].
 */
@Composable
private fun WeekPart(
    state: RecipesTabState,
    listState: LazyListState,
    header: @Composable () -> Unit,
    onOpen: (Long) -> Unit,
    onOpenShopping: () -> Unit,
) {
    val t = LocalStrings.current
    val selected = state.selected
    val ranked = (state.ranking as? Load.Ready)?.value?.recipes.orEmpty()
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
    ) {
        item(key = "header") { header() }
        item(key = "bar") { PickedBar(state.pickedCount, onOpenShopping) }
        item(key = "stores") { StoresAndOrder(state.chips, state::toggle, state.order, state::orderBy) }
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

/**
 * One row of "This week" as `docs/design/recipes-ux/Main.dc.html` draws it (issue 581): a short chip for each store the account
 * shops at, filled green while its offers count and an outline when switched off, and at the end the [order] as one word, which
 * opens the three orders. The order takes the room the chips leave, on two lines if it must; where even its longest word does not
 * fit there (a large font), it goes on a line of its own under them.
 */
@Composable
private fun StoresAndOrder(chips: List<StoreChoice>, onToggle: (Store) -> Unit, order: RecipeOrder, onOrder: (RecipeOrder) -> Unit) {
    Layout(
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { chip -> StoreChip(chip.store.shortName(), chip.on, onClick = { onToggle(chip.store) }) }
            }
            OrderWord(order, onOrder)
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val stores = measurables[0].measure(loose)
        val gap = 8.dp.roundToPx()
        val left = constraints.maxWidth - stores.width - gap
        val beside = left > 0 && measurables[1].minIntrinsicWidth(Int.MAX_VALUE) <= left
        val word = measurables[1].measure(loose.copy(maxWidth = if (beside) left else constraints.maxWidth))
        if (beside) {
            val height = maxOf(stores.height, word.height)
            layout(constraints.maxWidth, height) {
                stores.placeRelative(0, (height - stores.height) / 2)
                word.placeRelative(constraints.maxWidth - word.width, (height - word.height) / 2)
            }
        } else {
            layout(constraints.maxWidth, stores.height + word.height) {
                stores.placeRelative(0, 0)
                word.placeRelative(constraints.maxWidth - word.width, stores.height)
            }
        }
    }
}

/** A store's chip: round and 36 high (44 to tap), filled green while [on], the surface with an outline when not. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreChip(label: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.appColors
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)) },
        modifier = Modifier.height(36.dp),
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = on,
            borderColor = colors.line,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/**
 * A round chip: filled green while [on], the surface with an outline when not. The filters of "My recipes" are such chips; the
 * stores of "This week" are the shorter [StoreChip].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PillChip(label: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.appColors
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)) },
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
            selected = on,
            borderColor = colors.line,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/**
 * The order of "This week" as one word in the muted colour, at the end of its row: tapping it opens the three orders, the one in
 * use with a check.
 */
@Composable
private fun OrderWord(order: RecipeOrder, onChoose: (RecipeOrder) -> Unit) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val label = t(order.label)
    Box {
        Box(
            Modifier.heightIn(min = 44.dp)
                .clickable(role = Role.DropdownList, onClickLabel = t(RecipesMsg.ORDER_CHOOSE, label)) { open = true }
                .semantics { contentDescription = t(RecipesMsg.ORDER_CHOOSE, label) }
                .padding(start = 4.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            RecipeOrder.entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(t(entry.label)) },
                    onClick = { open = false; if (entry != order) onChoose(entry) },
                    trailingIcon = if (entry == order) ({ Icon(AppIcons.Check, contentDescription = null) }) else null,
                )
            }
        }
    }
}

private val RecipeOrder.label: RecipesMsg
    get() = when (this) {
        RecipeOrder.SAVING -> RecipesMsg.ORDER_SAVING
        RecipeOrder.PROTEIN -> RecipesMsg.ORDER_PROTEIN
        RecipeOrder.FIBRE -> RecipesMsg.ORDER_FIBRE
    }

/** A sentence in the middle of the list: why there are no cards. */
@Composable
internal fun Notice(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** A recipe of the ranking: its saving and cost, its title (beside its photo where it has one), three numbers, the offers on it and the button that picks it. */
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
            val picture = recipePicture(recipe.imageUrl)
            if (picture == null) {
                CardTitle(recipe.title, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen), maxLines = 3)
            } else {
                // The photo as in "My recipes", beside the title and opening the recipe with it; a fourth line keeps a long
                // title whole in the room the photo leaves.
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RecipePhoto(picture, Modifier.size(52.dp), corner = 12.dp)
                    CardTitle(recipe.title, Modifier.weight(1f), maxLines = 4)
                }
            }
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

@Composable
private fun CardTitle(title: String, modifier: Modifier, maxLines: Int) {
    Text(
        title,
        modifier,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 23.sp),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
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
