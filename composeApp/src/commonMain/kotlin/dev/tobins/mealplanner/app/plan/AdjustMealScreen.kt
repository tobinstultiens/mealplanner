package dev.tobins.mealplanner.app.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.MealLine
import dev.tobins.mealplanner.api.MealLines
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.recipes.MealPlace
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.macrosText
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.plusDays
import dev.tobins.mealplanner.app.ui.servingsText
import dev.tobins.mealplanner.app.ui.unbrokenParts
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton

/**
 * What was in one planned meal (issue 226): its recipe's ingredients for its portions, each of which can
 * be changed or left out, and ingredients of the catalogue added to it; the meal then counts that, on
 * Today and in the Plan. Every edit is saved at once and can be undone from its snackbar; "Reset to
 * recipe" takes every change away. The recipe itself is never changed.
 */
@Composable
fun AdjustMealScreen(api: ApiClient, place: MealPlace, onBack: () -> Unit) {
    val t = LocalStrings.current
    val frontReturns = rememberFrontReturns()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val memory = rememberScreenMemory()
    val server = remember(api) { api.adjustMealServer() }
    val latestStrings by rememberUpdatedState(t)
    // What the screen loads, sends and shows while that runs or fails is the state's; the composable draws it.
    val state = remember(server, memory, place) {
        AdjustMealState(
            server, scope, memory, place,
            say = { snackbar.showSnackbar(it) },
            offerUndo = { snackbar.showSnackbar(it, latestStrings(CommonMsg.UNDO), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed },
        )
    }
    // The line whose amount is being changed, and the ingredient being added once one is picked.
    var editing by remember { mutableStateOf<MealLine?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf<Ingredient?>(null) }

    LaunchedEffect(state, frontReturns, state.reloads) { state.refresh() }
    LaunchedEffect(state, state.recipeId, state.reloads) { state.recipeId?.let { state.loadAddOns(it) } }

    SubScreen(t(PlanMsg.ADJUST_TITLE), onBack, snackbar, notice = { RefreshNotice(state.loaded, aboveSystemBar = true) { state.reload() } }) { padding ->
        when (val current = state.lines) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> Column(Modifier.padding(padding)) { ErrorMessage(t(PlanMsg.ADJUST_LOAD_FAILED), current) { state.reload() } }
            is Load.Ready -> if (!state.addOnsAnswered) LoadingState(Modifier.padding(padding)) else {
                val meal = current.value
                LazyColumn(
                    Modifier.padding(padding).fillMaxSize(),
                    contentPadding = PaddingValues(Spacing.ScreenEdge),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Related),
                ) {
                    item { MealHeader(meal, enabled = !state.busy, onReset = { state.reset(t(PlanMsg.ADJUST_RESET_DONE)) }) }
                    // First on the screen: a warning an edit brings is seen at once, and a known topping is two taps
                    // from Today however long the recipe is.
                    if (meal.shortfalls.isNotEmpty()) item { LaterMealsShort(meal) }
                    val quick = meal.quickAddOns(state.addOns)
                    if (quick.isNotEmpty()) {
                        item {
                            QuickAddOns(quick, enabled = !state.busy) { chosen ->
                                state.add(chosen, t(PlanMsg.ADJUST_ADDED_DONE, chosen.addOn.name))
                            }
                        }
                    }
                    item { SectionHeader(t(PlanMsg.ADJUST_IN_MEAL), Modifier.padding(top = Spacing.Related)) }
                    items(meal.lines, key = { "${it.ingredientId}:${it.name}" }) { line ->
                        LineRow(
                            line,
                            enabled = !state.busy,
                            onEdit = { editing = line },
                            onLeaveOut = {
                                val done = if (line.fromRecipe) PlanMsg.ADJUST_LEFT_OUT_DONE else PlanMsg.ADJUST_REMOVED_DONE
                                state.leaveOut(line, t(done, line.name))
                            },
                            onPutBack = { state.putBack(line) },
                        )
                    }
                    item {
                        PrimaryButton(enabled = !state.busy, onClick = { picking = true }, modifier = Modifier.padding(top = Spacing.Related)) { Text(t(PlanMsg.ADJUST_ADD)) }
                    }
                }
                editing?.let { line ->
                    AmountDialog(line.name, line.gramsPerPiece, line.grams, onDismiss = { editing = null }) { grams ->
                        editing = null
                        state.setAmount(line.ingredientId!!, grams)
                    }
                }
                if (picking) {
                    IngredientPicker(api, t(PlanMsg.ADJUST_ADD), left = meal.lines.mapNotNullTo(HashSet()) { it.ingredientId }, onDismiss = { picking = false }) { ingredient ->
                        picking = false
                        adding = ingredient
                    }
                }
                adding?.let { ingredient ->
                    // Prefilled with one piece when the catalogue knows its weight: "1 egg, 60 g".
                    AmountDialog(ingredient.name, ingredient.gramsPerPiece, ingredient.gramsPerPiece, onDismiss = { adding = null }) { grams ->
                        adding = null
                        state.setAmount(ingredient.id, grams)
                    }
                }
            }
        }
    }
}

/** The meal's title and day, what it counts now, what is not counted, and the way back to its recipe. */
@Composable
private fun MealHeader(meal: MealLines, enabled: Boolean, onReset: () -> Unit) {
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "${t.slot(meal.slot, capitalised = true)} · ${dayLabel(plusDays(meal.weekStart, meal.day), t.locale)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(meal.title, style = MaterialTheme.typography.titleMedium)
        Text(
            "${unbrokenParts(servingsText(meal.portions, t))} · ${macrosText(meal.kcal, meal.proteinG, meal.fibreG, t)}",
            style = MaterialTheme.typography.bodyMedium.numeric(),
        )
        if (!meal.complete) {
            Text(t(PlanMsg.ADJUST_INCOMPLETE, meal.uncounted.joinToString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Text(t(PlanMsg.ADJUST_EXPLAIN), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (meal.adjusted) SecondaryButton(enabled = enabled, onClick = onReset) { Text(t(PlanMsg.ADJUST_RESET)) }
    }
}

/**
 * The later meals this one leaves short (issue 226): each with the ingredient and how much, and that the shopping
 * list asks for it again. An adjustment buys nothing itself; this is the one case where it does.
 */
@Composable
private fun LaterMealsShort(meal: MealLines) {
    val t = LocalStrings.current
    AppCard(
        Modifier.fillMaxWidth().padding(top = Spacing.Related),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
    ) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
            Text(t(PlanMsg.ADJUST_SHORT_TITLE), style = MaterialTheme.typography.titleSmall)
            meal.shortfallTexts(t).forEach { Text(it, style = MaterialTheme.typography.bodyMedium.numeric()) }
            Text(t(PlanMsg.ADJUST_SHORT_LISTED), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * The recipe's toppings and what its meals had added before, as chips: one tap adds one in its amount, on top of
 * what the meal has of it. A chip for something the meal has already says "+ 30 g" itself, so it has no plus icon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddOns(addOns: List<QuickAddOn>, enabled: Boolean, onAdd: (QuickAddOn) -> Unit) {
    val t = LocalStrings.current
    Column(Modifier.padding(top = Spacing.Related), verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
        SectionHeader(t(PlanMsg.ADJUST_QUICK))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
            addOns.forEach { quick ->
                AssistChip(
                    enabled = enabled,
                    onClick = { onAdd(quick) },
                    label = { Text(quick.chipText(t)) },
                    leadingIcon = if (quick.extra) null else {
                        { Icon(AppIcons.Add, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) }
                    },
                )
            }
        }
    }
}

/** One ingredient: tapped, its amount changes; the cross leaves it out; a line left out can be put back. */
@Composable
private fun LineRow(line: MealLine, enabled: Boolean, onEdit: () -> Unit, onLeaveOut: () -> Unit, onPutBack: () -> Unit) {
    val t = LocalStrings.current
    val changeable = line.ingredientId != null
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled && changeable && !line.leftOut, onClick = onEdit).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                line.name,
                textDecoration = if (line.leftOut) TextDecoration.LineThrough else null,
                color = if (changeable && !line.leftOut) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(line.note(t), style = MaterialTheme.typography.bodySmall.numeric(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            !changeable -> Unit
            line.leftOut -> TextButton(enabled = enabled, onClick = onPutBack) { Text(t(PlanMsg.ADJUST_PUT_BACK)) }
            else -> BarAction(AppIcons.Close, t(PlanMsg.ADJUST_LEAVE_OUT, line.name), onClick = onLeaveOut, enabled = enabled)
        }
    }
}

/**
 * Asks how much of [name] was eaten, starting from [grams]: in pieces when the catalogue knows the
 * weight of one ([gramsPerPiece]; halves allowed), else in grams. Left as it was, it answers [grams]
 * itself, so a piece count rounded for the field does not count as a change.
 */
@Composable
internal fun AmountDialog(name: String, gramsPerPiece: Double?, grams: Double?, onDismiss: () -> Unit, onConfirm: (Double) -> Unit) {
    val t = LocalStrings.current
    // In pieces for a new ingredient (prefilled with one) or an amount that is a sensible count; "0.09" is no count.
    val startInPieces = gramsPerPiece != null && (grams == null || inPieces(grams, gramsPerPiece))
    val startText = remember { amountFieldText(grams, startInPieces, gramsPerPiece) }
    var inPieces by remember { mutableStateOf(startInPieces) }
    var text by remember { mutableStateOf(startText) }
    val entered = gramsEntered(text, inPieces, gramsPerPiece)

    /** Shows the same amount in the other unit. */
    fun switchTo(pieces: Boolean) {
        if (pieces == inPieces) return
        text = entered?.let { amountFieldText(it, pieces, gramsPerPiece) } ?: text
        inPieces = pieces
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(PlanMsg.AMOUNT_OF, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                if (gramsPerPiece != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                        FilterChip(selected = inPieces, onClick = { switchTo(true) }, label = { Text(t(PlanMsg.AMOUNT_PIECES)) })
                        FilterChip(selected = !inPieces, onClick = { switchTo(false) }, label = { Text(t(PlanMsg.AMOUNT_GRAMS)) })
                    }
                }
                AppTextField(
                    text, { text = it },
                    label = { Text(if (inPieces) t(PlanMsg.AMOUNT_PIECES) else t(PlanMsg.AMOUNT_GRAMS)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (inPieces && entered != null) {
                    Text("= ${formatGrams(entered, t.locale)}", style = MaterialTheme.typography.bodySmall.numeric(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = entered != null, onClick = {
                val unchanged = text == startText && inPieces == startInPieces && grams != null
                onConfirm(if (unchanged) grams!! else entered!!)
            }) { Text(t(CommonMsg.SAVE)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}
