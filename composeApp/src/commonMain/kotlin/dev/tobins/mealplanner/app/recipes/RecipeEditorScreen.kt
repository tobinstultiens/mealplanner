package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeNutrition
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.ProductScreen
import dev.tobins.mealplanner.app.plan.jsonSaver
import dev.tobins.mealplanner.app.runsInBrowser
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.UnsavedChangesGuard
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.formatMillilitres
import dev.tobins.mealplanner.app.ui.headline
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.measured
import dev.tobins.mealplanner.nutrition.values
import dev.tobins.mealplanner.units.Dimension
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.recipes.oneLine
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

/**
 * Writes a recipe as rows of picked ingredients (issue 342), or edits one of mine ([recipeId] set), also one taken from
 * the cooking site. An ingredient is searched among the account's own and the NEVO foods it does not have yet (picking
 * one of those adds it to the catalogue), and its row gets an amount and a unit that ingredient has; no syntax is typed.
 * The bar under the title says what a serving has, as the saved recipe will ([RecipeDraft.nutrition]). Pasted lines
 * become rows ([PlainLines]), looked up as a save looks them up (`POST /api/recipes/lines`); a row that means nothing is
 * tapped to choose its ingredient, or left as text, which it says is not counted. Tags, groups, steps, slots and how
 * long it keeps are edited here too, and what is not changed is saved as it was ([DraftRow.input]). Under what the search
 * finds, "New product" opens the product's form with the text typed (issue 354); saved, the product is a row.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeEditorScreen(api: ApiClient, recipeId: Long?, onDone: (Long?) -> Unit, onCancel: () -> Unit) {
    val t = LocalStrings.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val latestStrings by rememberUpdatedState(t)
    val latestOnDone by rememberUpdatedState(onDone)
    val server = remember(api) { api.recipeEditorServer() }
    // What it loads, sends and shows while that runs or fails is the state's; the composable draws it. Kept over a
    // re-created activity with the recipe as it was loaded (or last saved) to tell what is unsaved.
    fun newState(place: RecipeEditorState.Place) =
        RecipeEditorState(server, scope, recipeId, place, { latestStrings }, { snackbar.showSnackbar(it) }, { latestOnDone(it) })
    val places = jsonSaver(RecipeEditorState.Place.serializer())
    val state = rememberSaveable(
        server,
        saver = Saver<RecipeEditorState, String>(save = { with(places) { save(it.place) } }, restore = { places.restore(it)?.let(::newState) }),
    ) { newState(RecipeEditorState.Place(RecipeDraft(), if (recipeId == null) RecipeDraft() else null, recipeId)) }
    var query by rememberSaveable { mutableStateOf("") }
    var openRow by rememberSaveable { mutableStateOf<Long?>(null) }
    var pasting by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var newGroup by rememberSaveable { mutableStateOf(false) }
    // The name of a new product being made from the search, whose form is open.
    var newProduct by rememberSaveable { mutableStateOf<String?>(null) }
    val rowFocus = remember { HashMap<Long, FocusRequester>() }
    var focusRow by remember { mutableStateOf<Long?>(null) }
    val focusManager = LocalFocusManager.current

    /** Opens a dialog with [open]: the field being typed in lets go first, so its keyboard does not stay up behind the dialog. */
    fun opening(open: () -> Unit) {
        focusManager.clearFocus()
        open()
    }

    LaunchedEffect(state, state.reloads) { state.load() }

    val ingredients = state.ingredients
    val byId = remember(ingredients) { ingredients.orEmpty().associateBy { it.id } }
    val ready = state.ready
    // One that could not be loaded has nothing to lose.
    val leave = UnsavedChangesGuard(state.baseline != null && state.draft != state.baseline, onCancel)
    // The keyboard makes room below the column instead of sliding the window, title and totals, up under the status bar.
    KeyboardMakesRoom()

    fun add(found: Found) = state.add(found) { key ->
        query = ""
        focusRow = key
    }

    // A new product from the search (issue 354), in place of the editor, whose draft waits as it is: saved, the product is
    // a row of it; cancelled, the editor is as it was.
    newProduct?.let { name ->
        ProductScreen(
            api, null,
            onDone = { made ->
                val key = state.adopt(made)
                query = ""
                newProduct = null
                focusRow = key
            },
            onCancel = { newProduct = null },
            name = name,
            catalogue = ingredients.orEmpty(),
        )
        return
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (recipeId == null) t(RecipesMsg.NEW_RECIPE) else t(RecipesMsg.EDIT_RECIPE)) },
                    navigationIcon = { BarAction(AppIcons.Close, t(CommonMsg.CANCEL), leave) },
                    actions = {
                        TextButton(onClick = state::save, enabled = ready && state.draft.canSave && !state.saving && !state.busy) { Text(t(CommonMsg.SAVE)) }
                    },
                )
                if (ready) Totals(state.draft.nutrition(byId), state.draft.servingCount != null)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val failed = state.failure
        if (failed != null) {
            Box(Modifier.padding(padding)) {
                ErrorMessage(t(if (state.recipeFailed != null) RecipesMsg.RECIPE_LOAD_FAILED else CommonMsg.INGREDIENTS_LOAD_FAILED), failed) { state.reload() }
            }
            return@Scaffold
        }
        if (!ready) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        val enabled = !state.saving
        Column(
            // The column ends above the keyboard (its height less the navigation bar the padding has already), so what it
            // brings into view is not behind the keyboard.
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.ScreenEdge),
            verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
        ) {
            OutlinedTextField(
                state.draft.title, { state.draft = state.draft.copy(title = it) },
                label = { Text(t(CommonMsg.NAME)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                state.draft.servings, { state.draft = state.draft.copy(servings = it) },
                label = { Text(t(RecipesMsg.SERVINGS)) },
                isError = state.draft.servingCount == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(t(RecipesMsg.PLAN_AS), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                MealSlot.entries.forEach { slot ->
                    FilterChip(
                        selected = slot in state.draft.slots,
                        onClick = { state.draft = state.draft.copy(slots = if (slot in state.draft.slots) state.draft.slots - slot else state.draft.slots + slot) },
                        label = { Text(t.slot(slot, capitalised = true)) },
                    )
                }
            }

            Text(t(RecipesMsg.INGREDIENTS), style = MaterialTheme.typography.titleMedium)
            if (state.draft.unread.isNotEmpty()) {
                UnreadLines(state.draft.unread, enabled = !state.busy) {
                    state.paste(state.draft.unread.joinToString("\n"))
                    state.draft = state.draft.copy(unread = emptyList())
                }
            }
            if (state.draft.rows.isEmpty()) {
                Text(t(RecipesMsg.EDITOR_NO_ROWS), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.draft.rows.forEachIndexed { index, row ->
                key(row.key) {
                    // A heading where the group changes, as the recipe shows them; none for rows outside a group.
                    if (row.group != null && row.group != state.draft.rows.getOrNull(index - 1)?.group) {
                        GroupHeading(row.group, enabled) { opening { renaming = row.group } }
                    }
                    DraftRowItem(
                        row, row.ingredientId?.let(byId::get), rowFocus.getOrPut(row.key) { FocusRequester() }, enabled,
                        onChange = { changed -> state.draft = state.draft.changing(row.key) { changed } },
                        onOpen = { opening { openRow = row.key } },
                        onRemove = { state.draft = state.draft.removing(row.key) },
                    )
                    // A row just added takes the focus, so its amount is typed at once (and Next moves on from it). Asked
                    // from the row, a frame after it is laid out: after the product form's detour the whole editor is new,
                    // and asked any earlier the window gave the focus to the first field in view instead (issue 354).
                    if (focusRow == row.key) {
                        LaunchedEffect(row.key) {
                            withFrameNanos { }
                            rowFocus[row.key]?.requestFocus()
                            focusRow = null
                        }
                    }
                }
            }
            state.draft.addingTo?.takeIf { it != state.draft.rows.lastOrNull()?.group }?.let { next ->
                GroupHeading(next, enabled) { opening { renaming = next } }
                Text(t(RecipesMsg.EDITOR_NEXT_GROUP), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val (found, searchFailed) = rememberFound(api, ingredients.orEmpty(), query)
            IngredientSearch(
                query, { query = it }, found, searchFailed, enabled = enabled && !state.busy,
                onNewProduct = { name -> opening { newProduct = name } },
                onPick = ::add,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                TextButton(onClick = { opening { pasting = true } }, enabled = enabled && !state.busy) { Text(t(RecipesMsg.EDITOR_PASTE)) }
                TextButton(onClick = { opening { newGroup = true } }, enabled = enabled) { Text(t(RecipesMsg.EDITOR_NEW_GROUP)) }
            }

            // The recipe's Markdown as it is; untouched, it is saved as it was, whatever more than steps it holds.
            OutlinedTextField(
                state.draft.instructions, { state.draft = state.draft.copy(instructions = it) },
                label = { Text(t(RecipesMsg.STEPS_OPTIONAL)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            TagsEditor(state.draft.tags, enabled) { state.draft = state.draft.copy(tags = it) }
            // Only a meal is prepped, so only a meal keeps.
            if (state.draft.meal) {
                KeepsSettings(
                    state.draft.keeps,
                    enabled,
                    onDays = { state.draft = state.draft.copy(keeps = state.draft.keeps.copy(days = it)) },
                    onVacuumDays = { state.draft = state.draft.copy(keeps = state.draft.keeps.copy(vacuumDays = it)) },
                )
            }
        }
    }

    openRow?.let { key -> state.draft.rows.firstOrNull { it.key == key } }?.let { row ->
        RowDialog(
            row, row.ingredientId?.let(byId::get), api, ingredients.orEmpty(),
            pick = state::ingredientOf,
            onDismiss = { openRow = null },
            onDone = { changed ->
                state.draft = state.draft.changing(row.key) { changed }
                openRow = null
            },
        )
    }
    if (pasting) {
        PasteDialog(onDismiss = { pasting = false }) {
            pasting = false
            state.paste(it)
        }
    }
    renaming?.let { from ->
        GroupDialog(t(RecipesMsg.EDITOR_RENAME_GROUP, from), from, onDismiss = { renaming = null }) {
            state.draft = state.draft.renaming(from, it)
            renaming = null
        }
    }
    if (newGroup) {
        GroupDialog(t(RecipesMsg.EDITOR_NEW_GROUP), "", onDismiss = { newGroup = false }) {
            state.draft = state.draft.copy(addingTo = it?.oneLine()?.ifEmpty { null })
            newGroup = false
        }
    }
}

/** What a serving has, as the saved recipe will have it: under the title, so it moves as the rows change. */
@Composable
private fun Totals(nutrition: RecipeNutrition?, servingsKnown: Boolean) {
    val t = LocalStrings.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Spacing.ScreenEdge, vertical = Spacing.Related)) {
            when {
                !servingsKnown -> Text(t(RecipesMsg.EDITOR_NO_SERVINGS), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                nutrition == null -> Text(t(RecipesMsg.EDITOR_NO_TOTALS), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    Text(t(RecipesMsg.EDITOR_PER_SERVING, nutrition.headline(t)), style = MaterialTheme.typography.titleMedium.numeric())
                    if (!nutrition.complete) {
                        Text(
                            t.plural(RecipesPlural.INCOMPLETE, nutrition.uncounted.size, nutrition.uncounted.joinToString("; ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

/**
 * One row: what it is and how it counts (a tap chooses its ingredient, its text and group), its amount and unit. Also the
 * food being picked for a slot of the plan (issue 358) or the log (issue 362), as a food is picked as a recipe's row is;
 * [keptKcal] is what a logged food counted, shown instead of what its values give now (see [rowNote]).
 */
@Composable
internal fun DraftRowItem(
    row: DraftRow,
    ingredient: Ingredient?,
    focus: FocusRequester,
    enabled: Boolean,
    onChange: (DraftRow) -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    keptKcal: Double? = null,
) {
    val t = LocalStrings.current
    val label = row.label(ingredient).ifBlank { ingredient?.name.orEmpty() }
    val count = row.count(ingredient)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled = enabled, onClick = onOpen).padding(vertical = 4.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    rowNote(row, ingredient, count, t, keptKcal),
                    style = MaterialTheme.typography.bodySmall.numeric(),
                    color = if (row.countsAsWritten(ingredient, count)) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            BarAction(AppIcons.Close, t(RecipesMsg.EDITOR_REMOVE_ROW, label), onRemove, enabled = enabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalAlignment = Alignment.CenterVertically) {
            AmountField(row, focus, enabled, Modifier.weight(1f)) { onChange(row.copy(amount = it)) }
            UnitChoice(row.unit, unitChoices(ingredient, row.unit), enabled) { onChange(row.inUnit(it, ingredient)) }
        }
    }
}

/**
 * Whether [this] row counts as it should: counted, an ingredient that is left out on purpose, or seasoning without an
 * amount ("salt to taste"). Any other is said in the error colour, as it makes the totals too low.
 */
private fun DraftRow.countsAsWritten(ingredient: Ingredient?, count: RowCount): Boolean = when (count) {
    RowCount.COUNTED, RowCount.NEGLIGIBLE -> true
    RowCount.NO_AMOUNT -> NutritionCalculator.isSeasoning(label(ingredient), ingredient)
    else -> false
}

/**
 * What a row says under its name: the ingredient with its weight and kcal, or why it is not counted. A volume of an
 * ingredient whose density is not known (a drink counted per 100 ml, a portion in ml) says its millilitres: its weight
 * would be a guess. [keptKcal], when given, are the kcal a logged food counted and keeps (issue 362), said instead of
 * what the ingredient's values give now.
 */
internal fun rowNote(row: DraftRow, ingredient: Ingredient?, count: RowCount, t: Strings, keptKcal: Double? = null): String {
    val name = ingredient?.name.orEmpty()
    return when (count) {
        RowCount.NO_INGREDIENT -> t.onWeb(RecipesMsg.ROW_NO_INGREDIENT, RecipesMsg.ROW_NO_INGREDIENT_BROWSER)
        RowCount.NEGLIGIBLE -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.NOT_COUNTED))
        RowCount.NO_AMOUNT -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_NO_AMOUNT))
        RowCount.NO_NUTRITION -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_NO_NUTRITION))
        RowCount.PORTION_GONE -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_PORTION_GONE, row.unit.orEmpty()))
        RowCount.WEIGHT_UNKNOWN -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_WEIGHT_UNKNOWN))
        RowCount.COUNTED -> {
            val line = row.line()!!
            val volume = measured(line, ingredient!!)?.takeIf { it.dimension == Dimension.VOLUME && ingredient.gramsPerMl == null }?.baseAmount
            val quantity = volume?.let { formatMillilitres(it, t.locale) } ?: formatGrams(NutritionCalculator.quantityOf(line, ingredient)!!.grams, t.locale)
            val kcal = keptKcal ?: NutritionCalculator.ofLines(listOf(row.input() to ingredient), servings = 1)?.perServing?.kcal ?: 0.0
            t(RecipesMsg.ROW_COUNTED, name, quantity, kcal.roundToLong())
        }
    }
}

/**
 * A row's amount. Its whole text is selected when it gets the focus, so that the number a picked row starts with is
 * replaced by the one typed; Next moves on to the next row's amount, and from the last to the search.
 */
@Composable
private fun AmountField(row: DraftRow, focus: FocusRequester, enabled: Boolean, modifier: Modifier, onAmount: (String) -> Unit) {
    val t = LocalStrings.current
    var field by remember(row.key) { mutableStateOf(TextFieldValue(row.amount)) }
    var focused by remember { mutableStateOf(false) }
    // Changed elsewhere (another unit converts it): the new amount, with the cursor at its end.
    val shown = if (field.text == row.amount) field else TextFieldValue(row.amount, TextRange(row.amount.length))
    OutlinedTextField(
        value = shown,
        onValueChange = {
            field = it
            if (it.text != row.amount) onAmount(it.text)
        },
        label = { Text(t(RecipesMsg.EDITOR_AMOUNT)) },
        isError = !row.amountValid,
        supportingText = if (row.amountValid) null else ({ Text(t(RecipesMsg.EDITOR_AMOUNT_UNREADABLE)) }),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        // The whole field, label and border included, not only the line the cursor is on.
        modifier = modifier.keptInView(focused).focusRequester(focus).onFocusChanged { state ->
            focused = state.isFocused
            if (state.isFocused) field = shown.copy(selection = TextRange(0, shown.text.length))
        },
    )
}

/**
 * Brings what this marks wholly into view of the scrolling screen while [wanted]: when it becomes so, when [content]
 * changes, and each time the on-screen keyboard's height changes (as it opens, the screen's column ends higher up,
 * [KeyboardMakesRoom]), so that it ends above the keyboard rather than behind it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.keptInView(wanted: Boolean, content: Any? = null): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(wanted, content, keyboard) { if (wanted) requester.bringIntoView() }
    return bringIntoViewRequester(requester)
}

/** The row's unit, a button that opens the units the ingredient has ([unitChoices]). */
@Composable
private fun UnitChoice(unit: String?, choices: List<String>, enabled: Boolean, onChoose: (String) -> Unit) {
    val t = LocalStrings.current
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(unit?.let { unitLabel(it, t) } ?: t(RecipesMsg.EDITOR_UNIT)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(unitLabel(choice, t)) }, onClick = { open = false; if (choice != unit) onChoose(choice) })
            }
        }
    }
}

/** A unit as the app's language writes it: the table's keys that differ in Dutch (`el` for `tbsp`), any other as it is. */
internal fun unitLabel(unit: String, t: Strings): String = when (unit) {
    PIECE -> t(RecipesMsg.UNIT_PIECE)
    "tbsp" -> t(RecipesMsg.UNIT_TBSP)
    "tsp" -> t(RecipesMsg.UNIT_TSP)
    "clove" -> t(RecipesMsg.UNIT_CLOVE)
    "cup" -> t(RecipesMsg.UNIT_CUP)
    else -> unit
}

/** A group's heading, with the pencil that renames it. */
@Composable
private fun GroupHeading(name: String, enabled: Boolean, onRename: () -> Unit) {
    val t = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeader(name, Modifier.weight(1f))
        BarAction(AppIcons.Edit, t(RecipesMsg.EDITOR_RENAME_GROUP, name), onRename, enabled = enabled)
    }
}

/** The lines of a recipe of the cooking site that the site could not read, which would be lost, with the way to make them rows. */
@Composable
private fun UnreadLines(lines: List<String>, enabled: Boolean, onAdd: () -> Unit) {
    val t = LocalStrings.current
    Column {
        Text(t(RecipesMsg.EDITOR_UNREAD, lines.joinToString(" / ") { "“$it”" }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onAdd, enabled = enabled) { Text(t(RecipesMsg.EDITOR_ADD_ROWS)) }
    }
}

/**
 * A row opened: its ingredient (searched and picked as below the rows; the search starts with the row's text when it has
 * none), the text the recipe shows and the group it is in. [pick] makes a picked NEVO food an ingredient of the account,
 * only when the row is saved: a dialog cancelled leaves the account's ingredients as they were.
 */
@Composable
private fun RowDialog(
    row: DraftRow,
    ingredient: Ingredient?,
    api: ApiClient,
    catalogue: List<Ingredient>,
    pick: suspend (Found) -> Ingredient?,
    onDismiss: () -> Unit,
    onDone: (DraftRow) -> Unit,
) {
    val t = LocalStrings.current
    var chosen by remember { mutableStateOf(ingredient) }
    // A NEVO food picked and not yet an ingredient: it becomes one when the row is saved.
    var chosenFood by remember { mutableStateOf<Found.NewFood?>(null) }
    val chosenName = chosenFood?.let { nameFor(it.food, catalogue) } ?: chosen?.name
    var text by rememberSaveable { mutableStateOf(row.text) }
    var group by rememberSaveable { mutableStateOf(row.group.orEmpty()) }
    var query by rememberSaveable { mutableStateOf(if (ingredient == null) row.label() else "") }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val (found, failed) = rememberFound(api, catalogue, query)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(RecipesMsg.EDITOR_CHOOSE_INGREDIENT)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                Text(chosenName?.let { t(RecipesMsg.EDITOR_CHOSEN, it) } ?: t(RecipesMsg.EDITOR_NONE_CHOSEN), style = MaterialTheme.typography.bodyMedium)
                IngredientSearch(query, { query = it }, found, failed, enabled = !picking) { picked ->
                    // A row named after its ingredient is named after the new one; a text of the recipe's own stays.
                    val name = when (picked) {
                        is Found.Mine -> picked.ingredient.name
                        is Found.NewFood -> nameFor(picked.food, catalogue)
                    }
                    if (text.isBlank() || text == chosenName) text = name
                    chosen = (picked as? Found.Mine)?.ingredient
                    chosenFood = picked as? Found.NewFood
                    query = ""
                }
                OutlinedTextField(text, { text = it }, label = { Text(t(RecipesMsg.EDITOR_ROW_TEXT)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    group, { group = it },
                    label = { Text(t(RecipesMsg.EDITOR_GROUP)) },
                    supportingText = { Text(t(RecipesMsg.EDITOR_GROUP_HINT)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !picking, onClick = {
                fun done(ingredientId: Long?) = onDone(row.copy(ingredientId = ingredientId, text = text, group = group.oneLine().ifEmpty { null }))
                val food = chosenFood
                if (food == null) {
                    done(chosen?.id)
                } else {
                    picking = true
                    scope.launch {
                        // Not made (the editor says so) leaves the dialog open to try again.
                        pick(food)?.let { done(it.id) }
                        picking = false
                    }
                }
            }) { Text(t(CommonMsg.SAVE)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/**
 * Asks for ingredient lines to paste, one per line. In the browser the field has the focus, so a paste goes there at
 * once; on a phone the paste is a long press in the field, which opens the keyboard there and then.
 */
@Composable
private fun PasteDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val t = LocalStrings.current
    var text by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    if (runsInBrowser()) LaunchedEffect(Unit) { field.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(RecipesMsg.EDITOR_PASTE_TITLE)) },
        text = {
            OutlinedTextField(
                text, { text = it },
                label = { Text(t(RecipesMsg.EDITOR_PASTE_LINES)) },
                supportingText = { Text(t(RecipesMsg.EDITOR_PASTE_HINT)) },
                minLines = 5,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onAdd(text) }) { Text(t(RecipesMsg.EDITOR_ADD_ROWS)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/** Names a group, under [title], starting from [initial]; an empty name is no group. */
@Composable
private fun GroupDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    val t = LocalStrings.current
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it },
                label = { Text(t(RecipesMsg.EDITOR_GROUP)) },
                supportingText = { Text(t(RecipesMsg.EDITOR_GROUP_HINT)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(name.oneLine().ifEmpty { null }) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name.oneLine().ifEmpty { null }) }) { Text(t(CommonMsg.SAVE)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/** The recipe's tags: a tap on one takes it off, and the field adds one with Enter or the button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsEditor(tags: List<String>, enabled: Boolean, onChange: (List<String>) -> Unit) {
    val t = LocalStrings.current
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        val tag = text.oneLine()
        if (tag.isNotEmpty() && tag !in tags) onChange(tags + tag)
        text = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
        Text(t(RecipesMsg.EDITOR_TAGS), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
            tags.forEach { tag ->
                InputChip(
                    selected = false,
                    onClick = { onChange(tags - tag) },
                    enabled = enabled,
                    label = { Text(tag) },
                    trailingIcon = { Icon(AppIcons.Close, t(RecipesMsg.EDITOR_REMOVE_TAG, tag), Modifier.size(18.dp)) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it },
                label = { Text(t(RecipesMsg.EDITOR_ADD_TAG)) },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = ::add, enabled = enabled && text.isNotBlank()) { Icon(AppIcons.Add, t(RecipesMsg.EDITOR_ADD_TAG)) }
        }
    }
}
