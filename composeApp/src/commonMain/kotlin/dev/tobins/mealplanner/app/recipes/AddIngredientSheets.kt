package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.Language
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.IngredientsMsg
import dev.tobins.mealplanner.app.ingredients.fromOpenFoodFacts
import dev.tobins.mealplanner.app.ingredients.groupedBarcode
import dev.tobins.mealplanner.app.ingredients.sourceLabel
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.nutrition.Values
import dev.tobins.mealplanner.nutrition.values
import kotlin.math.roundToLong

/*
 * The two sheets of adding an ingredient (issue 639), as `docs/design/recipe-editor-ux/Main.dc.html` draws them: the search
 * "Add an ingredient" and the amount sheet. Both are drawn in the app's overlay, over the editor and its footer, with the
 * dimming; what they show and do is [RecipeEditorState]'s.
 */

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/**
 * A sheet at the bottom of the app, over the dimmed screen, with [title] read as its pane's title: Back and a tap on the
 * dimming are [onCancel]. It rises with the on-screen keyboard, stays below the status bar and, where its content is taller
 * than the window leaves it, scrolls.
 */
@Composable
private fun BottomSheet(title: String, onCancel: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Overlay {
        BackHandler(enabled = true, onBack = onCancel)
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier.matchParentSize().background(colors.scrim.copy(alpha = 0.45f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
                .clearAndSetSemantics {},
        )
        // Never under the status bar: with the keyboard open the sheet of a row in the recipe is taller than what is left.
        Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.statusBars)) { SheetColumn(title, content) }
    }
}

@Composable
private fun BoxScope.SheetColumn(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .semantics { paneTitle = title }
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
        content = content,
    )
}

/** A sheet's [title] and its Cancel, as the design has them at the top of both sheets. */
@Composable
private fun SheetTitle(title: String, onCancel: () -> Unit, subtitle: String? = null) {
    val t = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).heightIn(min = 44.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
            Text(title, style = text(19, FontWeight.Bold).copy(letterSpacing = (-0.015).em))
            subtitle?.let { Text(it, style = text(13), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) { Text(t(CommonMsg.CANCEL), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
    }
}

/**
 * The search sheet "Add an ingredient": the field, which also reads an amount and a food ("400 ml coconut milk") and then
 * offers the row that adds them in one press; before a word is typed the foods used lately; what a word finds, from the
 * account's foods and the food table, each pressed to give it an amount; and, where a word finds nothing, so said, with
 * "New product" named as typed ([onNewProduct]). The field has the focus as the sheet opens. Beside the field, the square
 * button scans a pack's barcode (issue 640): the camera opens in place of the sheet ([RecipeEditorState.scanBarcode]), and
 * a barcode nobody knows is said under the field, with "New product". With a word typed, the band "Compare at AH and Jumbo"
 * under all of it opens the comparison of what the stores sell under the word (issue 682, [CompareBand]).
 */
@Composable
internal fun SearchSheet(state: RecipeEditorState, api: ApiClient, onNewProduct: (String) -> Unit) {
    val t = LocalStrings.current
    val query = state.searching ?: return
    // The camera opened from it is drawn in its place; the sheet comes back as it was.
    if (state.scan != null) return
    val catalogue = state.ingredients.orEmpty()
    val words = searchWords(query).trim()
    val (found, failed) = rememberFound(api, catalogue, words)
    LaunchedEffect(query) { state.readTyped(query) }
    val quick = state.quick(query, found)
    val shown = if (words.isEmpty()) state.usedLately.map(Found::Mine) else found
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    // "Another food" for a row in the recipe: the same search, which goes back to the row's sheet and adds nothing itself.
    val another = state.choosingAnother
    val title = t(if (another) RecipesMsg.EDITOR_ANOTHER_FOOD else RecipesMsg.EDITOR_ADD_INGREDIENT)
    BottomSheet(title, state::closeSheets) {
        SheetTitle(title, state::closeSheets)
        Row(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppTextField(
                query, state::search,
                onCard = true,
                // The search of "Another food" takes a food's name only: the row keeps its amount, so typing one would be ignored.
                description = t(if (another) RecipesMsg.EDITOR_SEARCH_FOOD else RecipesMsg.EDITOR_SEARCH_DESCRIPTION),
                // Beside the scan button the hint may not hold on one line (360 dp at a large font): it takes a second, and the
                // field grows with it; what is typed stays on one line.
                placeholder = { Text(t(if (another) RecipesMsg.EDITOR_ANOTHER_FOOD_PLACEHOLDER else RecipesMsg.EDITOR_SEARCH_PLACEHOLDER), maxLines = 2) },
                singleLine = true,
                keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Search),
                modifier = Modifier.weight(1f).focusRequester(field),
            )
            ScanSquare(enabled = !state.busy, onClick = state::scanBarcode)
        }
        failed?.takeIf { words.length >= 2 }?.let {
            Text(failureSentence(it, RecipesMsg.EDITOR_SEARCH_FAILED), Modifier.padding(top = 8.dp), style = text(13), color = MaterialTheme.colorScheme.error)
        }
        quick?.takeUnless { another }?.let { (line, food) ->
            QuickRow(line, food, catalogue, enabled = !state.busy) { state.addQuick(line, food) }
        }
        val label = when {
            words.isEmpty() -> RecipesMsg.EDITOR_USED_LATELY.takeIf { shown.isNotEmpty() }
            quick != null && !another -> RecipesMsg.EDITOR_OTHER_FOOD
            else -> RecipesMsg.EDITOR_FOODS_FOUND.takeIf { shown.isNotEmpty() }
        }
        label?.let { Text(t(it), Modifier.padding(top = 10.dp, bottom = 6.dp), style = text(12, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        shown.forEach { FoodRow(it, enabled = !state.busy) { state.pick(it) } }
        val unknown = state.unknownBarcode
        when {
            unknown != null -> {
                val message = if (state.unknownBarcodeNotAsked) RecipesMsg.EDITOR_BARCODE_NOT_ASKED else RecipesMsg.EDITOR_BARCODE_UNKNOWN
                NothingFound(t(message, groupedBarcode(unknown)), words, onNewProduct)
            }
            words.length >= 2 && found.isEmpty() && failed == null -> NothingFound(t(RecipesMsg.EDITOR_NOTHING_UNDER_WORD), words, onNewProduct)
        }
        state.compareWord?.let { word -> CompareBand(word, another, enabled = !state.busy, onCompare = state::compare) }
    }
}

/**
 * The band of `docs/design/compare-products/Entry.dc.html` under what the search found: "Compare at AH and Jumbo", what it
 * shows for [word], and "Compare"; under it, what becomes of the product chosen there, which for "Another food" ([another])
 * comes back to the row's sheet.
 */
@Composable
private fun CompareBand(word: String, another: Boolean, enabled: Boolean, onCompare: () -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(app.softGreen)
            .padding(start = 14.dp, top = 12.dp, end = 10.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(t(RecipesMsg.EDITOR_COMPARE_TITLE), style = text(15, FontWeight.Bold), color = app.onSoftGreen)
            Text(t(RecipesMsg.EDITOR_COMPARE_WHAT, word), style = text(12).copy(lineHeight = 17.sp), color = app.onSoftGreen)
        }
        PrimaryButton(onCompare, enabled = enabled) { Text(t(RecipesMsg.EDITOR_COMPARE), style = text(14, FontWeight.Bold)) }
    }
    Text(
        t(if (another) RecipesMsg.EDITOR_COMPARE_NOTE_ANOTHER else RecipesMsg.EDITOR_COMPARE_NOTE),
        Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp),
        style = text(12).copy(lineHeight = 17.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The design's square beside the search field: a barcode on the quiet fill, read as "Scan a barcode". */
@Composable
private fun ScanSquare(enabled: Boolean, onClick: () -> Unit) {
    val t = LocalStrings.current
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.appColors.quietFill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = t(RecipesMsg.EDITOR_SCAN) },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.Barcode, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface) }
}

/** The row that adds the typed amount and food in one press: the food's name with the amount, what it adds, and "Add". */
@Composable
private fun QuickRow(line: RecipeLineInput, found: Found, catalogue: List<Ingredient>, enabled: Boolean, onAdd: () -> Unit) {
    val t = LocalStrings.current
    val sheet = IngredientAmount.adding(found, catalogue, line)
    val app = MaterialTheme.appColors
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(app.softGreen)
            .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t(RecipesMsg.EDITOR_QUICK_NAME, sheet.food.name, sheet.row.typedAmount(sheet.food, t)), style = text(15, FontWeight.Bold), color = app.onSoftGreen)
            Text(addsText(sheet.adds(), t, RecipesMsg.EDITOR_QUICK_ADDS), style = text(12), color = app.onSoftGreen)
        }
        PrimaryButton(onAdd, enabled = enabled) { Text(t(CommonMsg.ADD), style = text(14, FontWeight.Bold)) }
    }
}

/** What an amount adds (`Adds 788 kcal · 8 g protein`, with [message]), or that it is not counted in its unit. */
private fun addsText(adds: Macros?, t: Strings, message: RecipesMsg): String =
    adds?.let { t(message, it.kcal.roundToLong(), it.proteinG.roundToLong()) } ?: t(RecipesMsg.EDITOR_AMOUNT_NOT_COUNTED)

/** A food the search found or the account used lately: its name, what 100 g or 100 ml of it has, and where it is from. */
@Composable
private fun FoodRow(found: Found, enabled: Boolean, onPick: () -> Unit) {
    val t = LocalStrings.current
    val (name, values) = when (found) {
        is Found.Mine -> found.ingredient.name to found.ingredient.values
        is Found.NewFood -> found.food.let { (if (t.language == Language.DUTCH) it.nameNl else it.nameEn) to Values(it.basis, it.per100) }
    }
    Column {
        HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onPick)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = text(15, FontWeight.SemiBold))
                Text(foodDetail(found, values, t), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(t(sourceOf(found)), style = text(12, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText)
        }
    }
}

/** Where a found food is from: the account's own foods, or the food table (NEVO) it is not one of yet. */
private fun sourceOf(found: Found): RecipesMsg = if (found is Found.Mine) RecipesMsg.EDITOR_MY_FOODS else RecipesMsg.EDITOR_FOOD_TABLE

/** `180 kcal · 19 g protein per 100 g`, with Open Food Facts' credit where its values are shown, as its licence asks. */
private fun foodDetail(found: Found, values: Values?, t: Strings): String {
    val credit = "Open Food Facts".takeIf { found is Found.Mine && fromOpenFoodFacts(found.ingredient.label?.source) }
    return listOfNotNull(values?.let { per100Text(it, t) } ?: t(CommonMsg.FOUND_NO_NUTRITION), credit).joinToString(" · ")
}

/**
 * A word that found nothing, or a barcode scanned that nobody knows: said as the design does ([sentence]), with "New
 * product" under it, named as typed when a word is.
 */
@Composable
private fun NothingFound(sentence: String, word: String, onNewProduct: (String) -> Unit) {
    val t = LocalStrings.current
    Column {
        HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.appColors.rowDivider)
        Text(sentence, Modifier.padding(horizontal = 4.dp, vertical = 10.dp), style = text(13), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onNewProduct(word) }.padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val label = if (word.isBlank()) t(IngredientsMsg.NEW_PRODUCT) else t(RecipesMsg.NEW_PRODUCT_NAMED, word)
            Text(label, style = text(15, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText)
        }
    }
}

/**
 * The amount sheet of the design: the food's name, what 100 g of it has and where it is from, and Cancel; less, the amount
 * (typed in the box, too) with its unit, and more; the chips of 100 g, the row's own unit and the food's portions; what the
 * amount adds and what one serving of the recipe becomes with it; for a row pressed, the recipe's own words of it, "Another
 * food", its group and "Remove from the recipe"; and "Add to the recipe" or "Change the amount".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AmountSheet(state: RecipeEditorState, byId: Map<Long, Ingredient>) {
    val t = LocalStrings.current
    val sheet = state.amount ?: return
    // Under the search of "Another food", which comes back to it.
    if (state.searching != null) return
    val food = sheet.food
    val colors = MaterialTheme.colorScheme
    val app = MaterialTheme.appColors
    BottomSheet(food.name, state::closeSheets) {
        val per100 = food.values?.let { per100Text(it, t) } ?: t(CommonMsg.FOUND_NO_NUTRITION)
        val source = when {
            sheet.newFood != null -> t(RecipesMsg.EDITOR_FOOD_TABLE)
            // A store's product scanned (issue 640): where its values are from, as the product form says it.
            sheet.newProduct != null -> sourceLabel(sheet.newProduct.label?.source, t) ?: t(RecipesMsg.EDITOR_MY_FOODS)
            else -> t(RecipesMsg.EDITOR_MY_FOODS)
        }
        SheetTitle(food.name, state::closeSheets, "$per100 · $source")
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                StepSquare("−", t(RecipesMsg.EDITOR_LESS)) { state.changeAmount { it.less() } }
                AmountBox(sheet, Modifier.weight(1f)) { typed -> state.changeAmount { it.typing(typed) } }
                StepSquare("+", t(RecipesMsg.EDITOR_MORE)) { state.changeAmount { it.more() } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sheet.chips.forEach { chip ->
                    val chosen = sheet.isChosen(chip)
                    Box(
                        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (chosen) app.forest else app.quietFill)
                            .clickable(role = Role.Button) { state.changeAmount { it.choosing(chip) } }
                            .semantics { selected = chosen }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(chipLabel(chip, sheet, t), style = text(13, FontWeight.SemiBold), color = if (chosen) app.onForest else colors.onSurface)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.background).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(addsText(sheet.adds(), t, RecipesMsg.EDITOR_AMOUNT_ADDS), style = text(16, FontWeight.Bold))
                val after = sheet.servingAfter(state.draft, byId)
                Text(t(RecipesMsg.EDITOR_SERVING_BECOMES, after.kcal.roundToLong()), style = text(12), color = colors.onSurfaceVariant)
            }
            if (sheet.changing) {
                RowWords(sheet) { typed -> state.changeAmount { it.naming(typed) } }
                RowChoices(sheet, state.groupNames, state::anotherFood) { group -> state.changeAmount { it.inGroup(group) } }
                Button(
                    state::removeAmountRow,
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
                ) { Text(t(RecipesMsg.EDITOR_REMOVE_FROM_RECIPE), style = text(14, FontWeight.SemiBold)) }
            }
            PrimaryButton(state::confirmAmount, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = sheet.ready && !state.busy) {
                Text(t(if (sheet.changing) RecipesMsg.EDITOR_CHANGE_AMOUNT else RecipesMsg.EDITOR_ADD_TO_RECIPE), style = text(15, FontWeight.Bold))
            }
        }
    }
}

/**
 * The recipe's own words of a row in the recipe (issue 657, the owner's "Yes, in the amount sheet"; not drawn): a small
 * label and a field on the sheet's quiet fill, with the food's name as its hint, which is what the row reads as while it
 * is empty. The keyboard's Done closes the keyboard, so that "Change the amount" is in sight again.
 */
@Composable
private fun RowWords(sheet: IngredientAmount, onType: (String) -> Unit) {
    val t = LocalStrings.current
    val label = t(RecipesMsg.EDITOR_ROW_WORDS)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, Modifier.clearAndSetSemantics { }, style = text(12, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextField(
            sheet.shownWords, onType,
            Modifier.fillMaxWidth(),
            onCard = true,
            description = label,
            placeholder = { Text(sheet.food.name, maxLines = 1) },
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Done),
        )
    }
}

/**
 * What else a row in the recipe can change in its sheet, quietly under the numbers (issue 639, the owner's "Add both to the
 * sheet"): "Another food", and, when the recipe has [groups], the row's group with a menu of the others and "No group".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowChoices(sheet: IngredientAmount, groups: List<String>, onAnotherFood: () -> Unit, onGroup: (String?) -> Unit) {
    val t = LocalStrings.current
    val green = MaterialTheme.appColors.greenText
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        QuietChoice(t(RecipesMsg.EDITOR_ANOTHER_FOOD), green, onAnotherFood)
        if (groups.isNotEmpty()) {
            Box {
                var open by remember { mutableStateOf(false) }
                val group = sheet.row.group ?: t(RecipesMsg.EDITOR_NO_GROUP)
                QuietChoice(t(RecipesMsg.EDITOR_ROW_GROUP, group) + " ▾", green, { open = true }, t(RecipesMsg.EDITOR_MOVE_TO_GROUP, group))
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    (groups.map { it to it } + (null to t(RecipesMsg.EDITOR_NO_GROUP))).forEach { (choice, name) ->
                        DropdownMenuItem(
                            text = { Text(name, fontWeight = if (choice == sheet.row.group) FontWeight.Bold else null) },
                            onClick = { open = false; onGroup(choice) },
                        )
                    }
                }
            }
        }
    }
}

/** A quiet choice of the sheet: its words in [color], at least 44 high to press, read as [description] when given. */
@Composable
private fun QuietChoice(words: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit, description: String? = null) {
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(words, style = text(14, FontWeight.SemiBold), color = color) }
}

/** A chip's words: `100 g`, `2 tbsp · 27 g`, `can · 400 ml`, `1 piece · 60 g`. */
private fun chipLabel(chip: AmountChip, sheet: IngredientAmount, t: Strings): String {
    val said = chip.count?.let { count -> "${formatAmount(count, t.locale)} ${unitWord(chip.name, count, t)}" } ?: chip.name
    val weight = chip.weight?.takeIf { chip.name != sheet.baseUnit }?.let { "${formatAmount(it.roundToLong().toDouble(), t.locale)} ${sheet.baseUnit}" }
    return listOfNotNull(said, weight).joinToString(" · ")
}

/** A unit as the sheet writes it after [count]: one piece or more pieces, any other as the app's language writes it. */
private fun unitWord(unit: String?, count: Double?, t: Strings): String = when {
    unit == null || unit == PIECE -> if (count == 1.0) t(RecipesMsg.EDITOR_PIECE) else t(RecipesMsg.UNIT_PIECE)
    else -> unitLabel(unit, t)
}

/** "−" or "+", a 52 square on the quiet fill, read as [description]. */
@Composable
private fun StepSquare(sign: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.appColors.quietFill)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(sign, Modifier.clearAndSetSemantics { }, style = text(22)) }
}

/**
 * The amount on the ground, large, with its unit after it. The number is a field: a press types another (the keys of
 * numbers), as the design's box shows it.
 */
@Composable
private fun AmountBox(sheet: IngredientAmount, modifier: Modifier, onType: (String) -> Unit) {
    val t = LocalStrings.current
    val unit = unitWord(sheet.row.unit, sheet.row.amountValue, t)
    val style = text(24, FontWeight.ExtraBold).copy(letterSpacing = (-0.02).em, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End)
    Box(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.background).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                sheet.row.amount, onType,
                Modifier.width(IntrinsicSize.Min).semantics { contentDescription = t(RecipesMsg.EDITOR_AMOUNT_IN, unit) },
                singleLine = true,
                textStyle = style,
                keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
            Text(" $unit", style = text(15, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
