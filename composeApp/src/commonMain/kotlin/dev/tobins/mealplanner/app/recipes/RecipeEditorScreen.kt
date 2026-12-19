package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.CompareScreen
import dev.tobins.mealplanner.app.ingredients.CompareState
import dev.tobins.mealplanner.app.ingredients.CompareUse
import dev.tobins.mealplanner.app.ingredients.ProductScreen
import dev.tobins.mealplanner.app.ingredients.ScanCameraScreen
import dev.tobins.mealplanner.app.ingredients.rememberBarcodeScanner
import dev.tobins.mealplanner.app.runsInBrowser
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ConfirmDialog
import dev.tobins.mealplanner.app.ui.ConfirmQuestion
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.UnsavedChangesGuard
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.formatMillilitres
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.jsonSaver
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.unbrokenParts
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.nutrition.inPortionOf
import dev.tobins.mealplanner.nutrition.measured
import dev.tobins.mealplanner.recipes.oneLine
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import dev.tobins.mealplanner.units.Dimension
import kotlin.math.roundToLong
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.nullable

/**
 * Writes a recipe (issue 342), or edits one of mine ([recipeId] set), also one taken from the cooking site, as
 * `docs/design/recipes-ux/New.dc.html` draws it (issue 534), with the numbers and the adding of
 * `docs/design/recipe-editor-ux/` (issues 638 and 639): the name, the numbers card ([NumbersCard]) with the servings, the
 * ingredients as one row each with "Add ingredient" and "Paste a list" under them, the steps, the card of the time, the
 * photo and the tags ([TimePhotoAndTags], issue 645), and a footer with one serving's calories and "Save"; scrolled past
 * the card, the slim bar ([SlimBar]) keeps the numbers in view.
 * "Add ingredient" opens the search sheet and a food found the amount sheet ([SearchSheet], [AmountSheet]); a counted row
 * opens its amount sheet. The search sheet's scan button opens the diary's camera ([ScanCameraScreen], issue 640) with
 * [scanner], or where there is none (the browser) only the field to type the number; its band "Compare at AH and Jumbo"
 * opens the comparison of the stores' products in place of the editor ([CompareScreen], issue 682). A row whose food is not known opens the sheet "Which food is …?" ([FoodSheet]), and any other that
 * does not count opens what changes its amount, unit, food, text and group ([RowDialog]). Pasted lines are read as before
 * ([RecipeEditorState.paste]). Groups stay with the rows, as before the redesign; what is not changed (the meal types,
 * which no screen shows) is saved as it was ([DraftRow.input]). Save closes the editor and the recipe's page opens; the
 * design's sheet "Saved to my recipes" is not built (issue 645).
 *
 * A new recipe starts empty, or with [pasted], a recipe read from a text (issue 536): filled in and not saved, its
 * ingredient lines read as typed ones are ([RecipeEditorState.Place.pasted]), or with [copied], one of the account's recipes
 * copied (issue 577), also not saved. [pasted] and [copied] count only when the editor is made,
 * not when it is made again after Android re-created the activity, which restores what it had.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeEditorScreen(
    api: ApiClient,
    recipeId: Long?,
    onDone: (Long?) -> Unit,
    onCancel: () -> Unit,
    pasted: PastedRecipe? = null,
    copied: RecipeDraft? = null,
    scanner: BarcodeScanner? = rememberBarcodeScanner(),
) {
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
    ) { newState(if (recipeId == null) RecipeEditorState.Place.newRecipe(pasted, copied) else RecipeEditorState.Place(RecipeDraft(), null, recipeId)) }
    // The row whose dialog is open, the row whose food is being chosen, and the dialogs of pasting and of groups.
    var openRow by rememberSaveable { mutableStateOf<Long?>(null) }
    var foodFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var pasting by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var newGroup by rememberSaveable { mutableStateOf(false) }
    // A new product being made from the food sheet, whose form is open: the row it is for and the name typed.
    var productFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var productName by rememberSaveable { mutableStateOf("") }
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
    val leave = UnsavedChangesGuard(state.unsaved, onCancel)
    // A photo is taken or chosen as on the recipe's page (issue 538), and kept until Save (issue 645); where it cannot be
    // ([picker] null, the browser), the card shows the recipe's picture alone.
    var photoMenuOpen by rememberSaveable { mutableStateOf(false) }
    val picker = rememberRecipePhotoPicker(
        onPicked = state::choosePhoto,
        onProblem = { problem -> scope.launch { snackbar.showSnackbar(latestStrings(problem.message())) } },
    )
    // The keyboard makes room below the column instead of sliding the window, title and footer, up under the status bar.
    KeyboardMakesRoom()

    // A new product for a row's food (issue 354), in place of the editor, whose draft waits as it is: saved, the product is
    // the row's food; cancelled, the editor is as it was.
    productFor?.let { key ->
        ProductScreen(
            api, null,
            onDone = { made ->
                // Made from the search, it is added with an amount; made for a row's word, it is that row's food.
                if (key == NEW_PRODUCT_FROM_SEARCH) state.pickMade(made) else state.adoptFor(key, made)
                productFor = null
                state.productClosed()
            },
            onCancel = { productFor = null; state.productClosed() },
            name = productName,
            catalogue = ingredients.orEmpty(),
            barcode = state.newProductBarcode,
        )
        return
    }

    // The comparison of the stores' products of the word typed in the search sheet (issue 682), in place of the editor and
    // its sheets, whose draft and typed word wait as they are: Back or Cancel is the search sheet again, and "Use in the
    // recipe" the product's amount sheet. It keeps its own place over a re-created activity, as the editor keeps the word.
    state.comparing?.let { word ->
        CompareScreen(
            api, onBack = state::closeCompare, start = CompareState.Place(typed = word, word = word),
            use = CompareUse(RecipesMsg.EDITOR_COMPARE_USE, countedOnly = true, use = state::useCompared),
        )
        return
    }

    Scaffold(
        Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = { if (ready) Footer(RecipeNumbers(state.draft, byId), stepsAndTimeText(state.draft, t), enabled = state.draft.canSave && !state.saving && !state.busy, onSave = state::save) },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            EditorHeader(t(if (recipeId == null) RecipesMsg.NEW_RECIPE else RecipesMsg.EDIT_RECIPE), onClose = leave)
            val failed = state.failure
            if (failed != null) {
                ErrorMessage(t(if (state.recipeFailed != null) RecipesMsg.RECIPE_LOAD_FAILED else CommonMsg.INGREDIENTS_LOAD_FAILED), failed) { state.reload() }
                return@Column
            }
            if (!ready) {
                LoadingState()
                return@Column
            }
            val enabled = !state.saving
            val numbers = RecipeNumbers(state.draft, byId)
            // Where the numbers card ends and where the scrolling part begins, on the screen: once the card is wholly
            // above it, the slim bar under the title keeps one serving's numbers in view.
            var cardBottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }
            var viewTop by remember { mutableFloatStateOf(0f) }
            Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { viewTop = it.positionInRoot().y }) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = Spacing.ScreenEdge),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppTextField(
                        state.draft.title, { state.draft = state.draft.copy(title = it) },
                        label = { Text(t(CommonMsg.NAME)) },
                        placeholder = { Text(t(RecipesMsg.EDITOR_NAME_HINT)) },
                        enabled = enabled,
                        singleLine = true,
                        keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NumbersCard(
                        numbers, state.wholeRecipe, onWhole = { state.wholeRecipe = it }, state.dayKcal, enabled,
                        onStep = { state.draft = state.draft.stepServings(it) },
                        Modifier.onGloballyPositioned { cardBottom = it.positionInRoot().y + it.size.height },
                    )
                    Ingredients(
                        state, numbers, byId, enabled,
                        onOpen = { row ->
                            opening {
                                when {
                                    row.count(row.ingredientId?.let(byId::get)) == RowCount.NO_INGREDIENT -> foodFor = row.key
                                    // A counted row opens its amount sheet (issue 639); any other its dialog, as before.
                                    numbers.share(row.key) != null -> state.openRow(row.key)
                                    else -> openRow = row.key
                                }
                            }
                        },
                        onRename = { group -> opening { renaming = group } },
                        onAdd = { opening { state.openSearch() } },
                        onPaste = { opening { pasting = true } },
                        onNewGroup = { opening { newGroup = true } },
                    )
                    Steps(state, enabled)
                    TimePhotoAndTags(state, enabled, onPhoto = { opening { photoMenuOpen = true } }.takeIf { picker != null })
                }
                if (cardBottom <= viewTop) SlimBar(numbers)
            }
        }
    }

    if (ready) {
        SearchSheet(state, api, onNewProduct = { name -> state.openNewProduct(); productName = name; productFor = NEW_PRODUCT_FROM_SEARCH })
        AmountSheet(state, byId)
        // The diary's camera, opened from the search sheet (issue 640): Close and Back go back to the sheet as it was.
        state.scan?.let { camera ->
            ScanCameraScreen(
                camera, scanner,
                title = t(if (state.choosingAnother) RecipesMsg.EDITOR_ANOTHER_FOOD else RecipesMsg.EDITOR_ADD_INGREDIENT),
                snackbar = snackbar,
                onClose = state::closeScan,
                onBack = state::closeScan,
                onRead = state::scanned,
                onTyped = state::typedBarcode,
            )
        }
    }
    foodFor?.let { key -> state.draft.rows.firstOrNull { it.key == key } }?.let { row ->
        ModalBottomSheet(
            onDismissRequest = { foodFor = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            dragHandle = null,
        ) {
            FoodSheet(
                api, row, ingredients.orEmpty(), enabled = !state.busy,
                onPick = { found -> foodFor = null; state.choose(row.key, found) },
                onLeaveOut = { foodFor = null; state.leaveOut(row.key) },
                onNewProduct = { name -> foodFor = null; productName = name; productFor = row.key },
                onCancel = { foodFor = null },
            )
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
        GroupDialog(
            t(RecipesMsg.EDITOR_GROUP_TITLE, from), from,
            onDismiss = { renaming = null },
            onSave = {
                state.draft = state.draft.renaming(from, it)
                renaming = null
            },
            // No question first: the group's ingredients stay, and "Discard your changes?" still has the recipe as it was.
            onRemove = {
                state.draft = state.draft.ungrouping(from)
                renaming = null
            },
        )
    }
    if (photoMenuOpen && picker != null) {
        PhotoMenuSheet(
            state.draft.title.oneLine().ifEmpty { t(if (recipeId == null) RecipesMsg.NEW_RECIPE else RecipesMsg.EDIT_RECIPE) },
            canPhotograph = picker.canPhotograph,
            canRemove = state.hasPhoto,
            // Nothing is stored until Save, and Cancel brings the photo back: no question first, unlike the page.
            actions = PhotoMenuActions(onTake = picker::photograph, onChoose = picker::choose, onRemove = state::removePhoto),
            onDismiss = { photoMenuOpen = false },
        )
    }
    if (state.askingAbout.isNotEmpty()) {
        val (title, text) = emptyGroupSentences(t, state.askingAbout)
        ConfirmDialog(title, text, t(CommonMsg.KEEP_EDITING), t(RecipesMsg.EMPTY_GROUP_SAVE), onKeep = state::keepEditing, onAction = state::saveWithoutThem)
    }
    if (newGroup) {
        // A group not made yet has nothing to remove.
        GroupDialog(t(RecipesMsg.EDITOR_NEW_GROUP), "", onDismiss = { newGroup = false }, onSave = {
            state.draft = state.draft.startingGroup(it?.oneLine()?.ifEmpty { null })
            newGroup = false
        })
    }
}

/** The tag of an ingredient's row, by which a test counts them: a counted row has no cross of its own to count by. */
internal const val INGREDIENT_ROW = "ingredient row"

/** What the product form is opened for when it is opened from the search sheet, not for a row's word. */
private const val NEW_PRODUCT_FROM_SEARCH = -1L

/** The title and the sentence of the question Save asks about the [groups] that have no ingredient. */
internal fun emptyGroupSentences(t: Strings, groups: List<String>): Pair<String, String> =
    t.plural(RecipesPlural.EMPTY_GROUP_TITLE, groups.size) to t.plural(RecipesPlural.EMPTY_GROUP_TEXT, groups.size, groups.joinToString(", "))

/** The question's content, which the screenshot test draws as a dialog is a window of its own (see `Shot`). */
@Composable
internal fun EmptyGroupQuestion(groups: List<String>) {
    val t = LocalStrings.current
    val (title, text) = emptyGroupSentences(t, groups)
    ConfirmQuestion(title, text, t(CommonMsg.KEEP_EDITING), t(RecipesMsg.EMPTY_GROUP_SAVE), {}, {})
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The way out (a bare cross, which asks first when something is unsaved) and the title; the paste screen has it too. */
@Composable
internal fun EditorHeader(title: String, onClose: () -> Unit) {
    val t = LocalStrings.current
    // The cross sits 10 closer to the edge than the 16 of the rest, so that its drawing, not its touch area, is in line with it.
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = t(CommonMsg.CANCEL) },
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Close, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) }
        Text(title, style = text(24, FontWeight.Bold))
    }
}

/** The servings, with a button for one fewer and one more: from 1 to [MAX_SERVINGS]; for the request to a chat assistant. */
@Composable
internal fun Servings(count: Int, enabled: Boolean, modifier: Modifier = Modifier.fillMaxWidth(), onStep: (Int) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    FieldCard(t(RecipesMsg.SERVINGS), modifier.padding(end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StepButton("−", t(RecipesMsg.EDITOR_FEWER_SERVINGS), enabled && count > 1, colors.onSurface, colors.onSurfaceVariant) { onStep(-1) }
            Text(count.toString(), Modifier.defaultMinSize(minWidth = 18.dp), style = text(16, FontWeight.Bold), textAlign = TextAlign.Center)
            StepButton("+", t(RecipesMsg.EDITOR_MORE_SERVINGS), enabled && count < MAX_SERVINGS, colors.onSurface, colors.onSurfaceVariant) { onStep(1) }
        }
    }
}

/**
 * A card of the editor with a [label] in front of what changes it ([control]), on one line where both fit and the control
 * under the label where they do not, as the rating of a recipe's page has it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldCard(label: String, modifier: Modifier, control: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.small
    FlowRow(
        Modifier.hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).then(modifier)
            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.padding(end = 8.dp).heightIn(min = 44.dp).wrapContentHeight(), style = text(13), color = MaterialTheme.colorScheme.onSurfaceVariant)
        control()
    }
}

/** A 44 square button that shows [sign] in [color] (or [disabledColor]) and is read as [description]. */
@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, color: Color, disabledColor: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(MaterialTheme.shapes.small).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(sign, Modifier.clearAndSetSemantics { }, style = text(20), color = if (enabled) color else disabledColor)
    }
}

/**
 * The card of the ingredients: how many rows count, the lines a site's recipe could not read, the rows under their
 * groups' headings (with a line that says how to start while there is none), "Add ingredient" and "Paste a list" side by
 * side as the design has them (issue 639; one under the other at the largest fonts, issue 652), and "New group" below them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ingredients(
    state: RecipeEditorState,
    numbers: RecipeNumbers,
    byId: Map<Long, Ingredient>,
    enabled: Boolean,
    onOpen: (DraftRow) -> Unit,
    onRename: (String) -> Unit,
    onAdd: () -> Unit,
    onPaste: () -> Unit,
    onNewGroup: () -> Unit,
) {
    val t = LocalStrings.current
    val draft = state.draft
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t(RecipesMsg.INGREDIENTS), Modifier.padding(end = 8.dp), style = text(13, FontWeight.SemiBold), color = muted)
                Text(headingText(numbers, t), Modifier.weight(1f), style = text(12), color = muted, textAlign = TextAlign.End)
            }
            if (draft.unread.isNotEmpty()) {
                UnreadLines(draft.unread, enabled = enabled && !state.busy) {
                    state.paste(draft.unread.joinToString("\n"))
                    state.draft = state.draft.copy(unread = emptyList())
                }
            }
            draft.rows.forEachIndexed { index, row ->
                key(row.key) {
                    // A heading where the group changes, as the recipe shows them; none for rows outside a group.
                    if (row.group != null && row.group != draft.rows.getOrNull(index - 1)?.group) {
                        GroupHeading(row.group, enabled) { onRename(row.group) }
                    }
                    DraftRowItem(
                        row, row.ingredientId?.let(byId::get), numbers, enabled && !state.busy,
                        onOpen = { onOpen(row) }, onRemove = { state.draft = state.draft.removing(row.key) },
                    )
                }
            }
            // The groups without a row keep their headings below the rows; the one new rows go under says so.
            draft.emptyGroups.forEach { empty ->
                GroupHeading(empty, enabled) { onRename(empty) }
                if (empty == draft.addingTo) Text(t(RecipesMsg.EDITOR_NEXT_GROUP), style = text(12), color = muted)
            }
            if (draft.rows.isEmpty()) {
                HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                Text(t(RecipesMsg.EDITOR_EMPTY_HINT), Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 14.dp), style = text(13), color = muted)
            }
            HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
            // "Add ingredient" and "Paste a list" share the row, each half of it; at the largest fonts half a row would break a
            // word in the middle (issue 652), so they go one under the other, as wide, as the steps' "Add" does.
            val beside = LocalDensity.current.fontScale <= 1.5f
            val buttons = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            val padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            val add = @Composable { modifier: Modifier ->
                PrimaryButton(onAdd, modifier, enabled = enabled && !state.busy, contentPadding = padding) {
                    Text(t(RecipesMsg.EDITOR_ADD), style = text(14, FontWeight.Bold), textAlign = TextAlign.Center)
                }
            }
            val paste = @Composable { modifier: Modifier ->
                SecondaryButton(onPaste, modifier, enabled = enabled && !state.busy, contentPadding = padding) {
                    Text(t(RecipesMsg.EDITOR_PASTE), style = text(14, FontWeight.SemiBold), textAlign = TextAlign.Center)
                }
            }
            if (beside) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    add(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp))
                    paste(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp))
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    add(buttons)
                    paste(buttons)
                }
            }
            // Groups are not drawn in the design and stay as they were, under the two buttons.
            TextButton(onClick = onNewGroup, enabled = enabled) { Text(t(RecipesMsg.EDITOR_NEW_GROUP)) }
        }
    }
}

/**
 * One row. A counted row is drawn as `docs/design/recipe-editor-ux/Main.dc.html` has it (issue 638): the food it counts
 * as, its amount as typed and the calories it adds, and under them a bar and the words of its share of the recipe's calories. Any other row is the
 * line as it was typed ([typed]) with why it does not count under it, in the check colour when that makes the numbers too
 * low. A press opens it ([onOpen]): a counted row's amount sheet (issue 639), which removes it too; any other row has a cross
 * that removes it.
 */
@Composable
private fun DraftRowItem(row: DraftRow, ingredient: Ingredient?, numbers: RecipeNumbers, enabled: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    val t = LocalStrings.current
    val count = row.count(ingredient)
    val counts = row.countsAsWritten(ingredient, count)
    val typed = row.typed(ingredient, t)
    val share = numbers.share(row.key)
    Column(Modifier.fillMaxWidth().testTag(INGREDIENT_ROW)) {
        HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val press = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            if (share != null) {
                CountedRow(row, ingredient, numbers.rowKcal[row.key] ?: 0.0, share, press)
            } else {
                Column(press.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(typed, style = text(15, FontWeight.Medium))
                    Text(
                        rowNote(row, ingredient, count, t),
                        style = text(12, if (counts) FontWeight.Normal else FontWeight.SemiBold),
                        color = if (counts) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.appColors.checkText,
                    )
                }
            }
            // A counted row is removed in its amount sheet, as the design has it; any other keeps its cross.
            if (share == null) Box(Modifier.offset(x = 4.dp)) { BarAction(AppIcons.Close, t(RecipesMsg.EDITOR_REMOVE_ROW, typed), onRemove, enabled = enabled) }
        }
    }
}

/**
 * A counted row's name, amount and [kcal], under the name the recipe's own words where they say more ([ownWords]), and its
 * [share] of the recipe's calories as a bar and in words. Where the name
 * does not fit on one line beside the amount and the calories (a long name, a large font) it has a line of its own above
 * them, so that it is not squeezed to a few letters.
 */
@Composable
private fun CountedRow(row: DraftRow, ingredient: Ingredient?, kcal: Double, share: Double, modifier: Modifier) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // The food it counts as, as the design names a row: what a typed word was taken for shows (the text stays the recipe's).
    val name = ingredient?.name ?: row.typedName(ingredient)
    val amount = row.typedAmount(ingredient, t)
    // The recipe's own words, small under the food's name, where they say more than it (issue 639, the owner's "Food name, note below").
    val own = ingredient?.let { row.ownWords(it) }
    Column(modifier.heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        NameBeside(
            name = { Text(name, style = text(15, FontWeight.SemiBold)) },
            beside = {
                Row {
                    if (amount.isNotEmpty()) {
                        Text(amount, Modifier.padding(start = 8.dp).alignByBaseline(), style = text(13, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText, maxLines = 1)
                    }
                    Text(
                        t(RecipesMsg.EDITOR_ROW_KCAL, kcal.roundToLong()),
                        Modifier.padding(start = 8.dp).widthIn(min = 74.dp).alignByBaseline(),
                        style = text(13, FontWeight.Bold), textAlign = TextAlign.End, maxLines = 1,
                    )
                }
            },
        )
        own?.let { Text(it, style = text(12), color = muted) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareBar(share, MaterialTheme.appColors.quietFill, MaterialTheme.colorScheme.primary, 5.dp, Modifier.weight(1f))
            Text(
                t(RecipesMsg.EDITOR_ROW_SHARE, percent(share)),
                Modifier.padding(start = 8.dp).widthIn(min = 74.dp),
                style = text(12), color = muted, textAlign = TextAlign.End, maxLines = 1,
            )
        }
    }
}

/**
 * [name] on the left and [beside] at the end of one line, on their first baselines, when the name fits there on one line;
 * else the name on a line of its own and [beside] under it at the end.
 */
@Composable
private fun NameBeside(name: @Composable () -> Unit, beside: @Composable () -> Unit) {
    Layout(content = { name(); beside() }) { (nameM, besideM), constraints ->
        val width = constraints.maxWidth
        val end = besideM.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val room = (width - end.width).coerceAtLeast(0)
        if (nameM.maxIntrinsicWidth(Constraints.Infinity) <= room) {
            val first = nameM.measure(Constraints(maxWidth = room))
            val nameBase = first[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: first.height
            val endBase = end[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: end.height
            val top = maxOf(nameBase, endBase)
            val height = maxOf(top - nameBase + first.height, top - endBase + end.height)
            layout(width, height) {
                first.place(0, top - nameBase)
                end.place(width - end.width, top - endBase)
            }
        } else {
            val first = nameM.measure(Constraints(maxWidth = width))
            val gap = 2.dp.roundToPx()
            layout(width, first.height + gap + end.height) {
                first.place(0, 0)
                end.place(width - end.width, first.height + gap)
            }
        }
    }
}

/** A bar of [height] on [track], filled with [fill] for [share] of it (0 to 1); drawn only, as words beside it say it. */
@Composable
private fun ShareBar(share: Double, track: Color, fill: Color, height: Dp, modifier: Modifier = Modifier.fillMaxWidth()) {
    val shape = RoundedCornerShape(height / 2)
    Box(modifier.height(height).clip(shape).background(track)) {
        val part = share.toFloat().coerceIn(0f, 1f)
        if (part > 0f) Box(Modifier.fillMaxWidth(part).fillMaxHeight().clip(shape).background(fill))
    }
}

/**
 * A row as it was typed: its amount, its unit as the app's language writes it, and what it names (`400 ml coconut milk`,
 * `1 lemon, juiced`). A count of pieces says no unit (`2 Egg`), and a unit that names the ingredient is in the name.
 */
internal fun DraftRow.typed(ingredient: Ingredient?, t: Strings): String =
    listOfNotNull(typedAmount(ingredient, t).ifEmpty { null }, typedName(ingredient).ifEmpty { null }).joinToString(" ")

/** The amount part of [typed]: the amount with its unit (`400 ml`, `2` for pieces); empty without an amount. */
internal fun DraftRow.typedAmount(ingredient: Ingredient?, t: Strings): String {
    val line = line()
    val unitInName = line?.unitIsTheIngredient == true && (ingredient == null || !line.inPortionOf(ingredient))
    val unitShown = unit?.takeIf { amount.isNotBlank() && it != PIECE && !unitInName }?.let { unitLabel(it, t) }
    return listOfNotNull(amount.trim().ifEmpty { null }, unitShown).joinToString(" ")
}

/** The name part of [typed]: what the row names, or the ingredient's name when it names nothing. */
internal fun DraftRow.typedName(ingredient: Ingredient?): String = label(ingredient).ifBlank { ingredient?.name.orEmpty() }

/**
 * What a row says under its line: the ingredient with its weight and kcal, or why it is not counted. A volume of an
 * ingredient whose density is not known (a drink counted per 100 ml, a portion in ml) says its millilitres: its weight
 * would be a guess.
 */
internal fun rowNote(row: DraftRow, ingredient: Ingredient?, count: RowCount, t: Strings): String {
    val name = ingredient?.name.orEmpty()
    return when (count) {
        RowCount.NO_INGREDIENT -> t(RecipesMsg.ROW_CHOOSE_FOOD)
        RowCount.NEGLIGIBLE -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.NOT_COUNTED))
        RowCount.NO_AMOUNT -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_NO_AMOUNT))
        RowCount.NO_NUTRITION -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_NO_NUTRITION))
        RowCount.PORTION_GONE -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_PORTION_GONE, row.unit.orEmpty()))
        RowCount.WEIGHT_UNKNOWN -> t(RecipesMsg.ROW_NOT_COUNTED, name, t(RecipesMsg.ROW_WEIGHT_UNKNOWN))
        RowCount.COUNTED -> t(RecipesMsg.ROW_COUNTED, name, quantityText(row, ingredient!!, t), kcalOf(row, ingredient).roundToLong())
    }
}

/** The quantity a counted [row] of [ingredient] has: its weight, or its millilitres when its density is not known. */
private fun quantityText(row: DraftRow, ingredient: Ingredient, t: Strings): String {
    val line = row.line()!!
    val volume = measured(line, ingredient)?.takeIf { it.dimension == Dimension.VOLUME && ingredient.gramsPerMl == null }?.baseAmount
    return volume?.let { formatMillilitres(it, t.locale) } ?: formatGrams(NutritionCalculator.quantityOf(line, ingredient)!!.grams, t.locale)
}

/** The kcal a counted [row] of [ingredient] adds to the recipe. */
private fun kcalOf(row: DraftRow, ingredient: Ingredient): Double =
    NutritionCalculator.ofLines(listOf(row.input() to ingredient), servings = 1)?.perServing?.kcal ?: 0.0

/**
 * What [found] would count as the food of [row] (`30 g · 7 kcal`), for the food sheet; null when it would not count as
 * the row is (a unit the food has no weight for), and the sheet says what 100 g of it has instead.
 */
internal fun foundDetail(row: DraftRow, found: Found, catalogue: List<Ingredient>, t: Strings): String? {
    val ingredient = when (found) {
        is Found.Mine -> found.ingredient
        is Found.NewFood -> Ingredient(0, nameFor(found.food, catalogue), found.food, null, null, null, null, false)
    }
    val withIt = row.copy(ingredientId = ingredient.id)
    if (withIt.count(ingredient) != RowCount.COUNTED) return null
    return t(RecipesMsg.EDITOR_FOUND_COUNTS, quantityText(withIt, ingredient, t), kcalOf(withIt, ingredient).roundToLong())
}

/**
 * The steps as `docs/design/recipe-editor-ux/Steps.dc.html` draws them (issue 641): "Steps" with how many there are, a
 * numbered row each, and under them the field "Write the next step" with "Add" (or the keyboard's Done). A press on a row
 * opens it ([RecipeEditorState.pressStep]): its words become a field in place, typed into at once ("Press it, then type"),
 * with "Move up", "Move down" and "Remove" under them; a press on it again, on another step or on "Add" closes it. What is
 * typed in the field stays over a turned phone, as the open step and its words do (they are the state's).
 */
@Composable
private fun Steps(state: RecipeEditorState, enabled: Boolean) {
    val t = LocalStrings.current
    val steps = state.draft.steps
    var next by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (state.addStep(next)) next = ""
    }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(t(RecipesMsg.EDITOR_STEPS), Modifier.padding(end = 8.dp), style = text(13, FontWeight.SemiBold), color = muted)
                Text(stepCountText(steps.size, t), Modifier.weight(1f), style = text(12), color = muted, textAlign = TextAlign.End)
            }
            steps.forEachIndexed { index, step ->
                StepRow(
                    index, step, open = state.openStep == index, enabled,
                    onPress = { state.pressStep(index) },
                    onType = state::typeStep,
                    onMove = state::moveStep,
                    onRemove = state::removeStep,
                    last = index == steps.lastIndex,
                )
            }
            HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
            // On a narrow phone or at the largest fonts the field beside "Add" would break its words; "Add" goes under it then, as wide.
            val field = @Composable { modifier: Modifier ->
                AppTextField(
                    next, { next = RecipeSteps.typed(it) },
                    modifier,
                    onCard = true,
                    description = t(RecipesMsg.EDITOR_NEXT_STEP),
                    placeholder = { Text(t(RecipesMsg.EDITOR_NEXT_STEP)) },
                    enabled = enabled,
                    keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                )
            }
            val addButton = @Composable { modifier: Modifier ->
                PrimaryButton(::add, modifier.heightIn(min = 48.dp), enabled = enabled && next.isNotBlank(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(t(CommonMsg.ADD), style = text(14, FontWeight.Bold))
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                if (roomBeside(maxWidth)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        field(Modifier.weight(1f))
                        addButton(Modifier)
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        field(Modifier.fillMaxWidth())
                        addButton(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/** The steps' count in the card's heading: "None yet", "1 step", "3 steps". */
internal fun stepCountText(count: Int, t: Strings): String = if (count == 0) t(RecipesMsg.EDITOR_NONE_YET) else t.plural(RecipesPlural.EDITOR_STEP_COUNT, count)

/** The footer's second line: how many steps and the time ("3 steps · 45 min", "0 steps · no time set"). */
internal fun stepsAndTimeText(draft: RecipeDraft, t: Strings): String = t(
    RecipesMsg.EDITOR_STEPS_AND_TIME,
    t.plural(RecipesPlural.EDITOR_STEP_COUNT, draft.steps.size),
    draft.minutes?.let { t(RecipesMsg.TIME_MINUTES, it) } ?: t(RecipesMsg.EDITOR_NO_TIME),
)

/** The tag of a step's row, by which a test counts them. */
internal const val STEP_ROW = "step row"

/**
 * Step [index] in its row: its number in a forest disc and its words. [open], on the screen's ground, the words are a field
 * that has the focus, and "Move up", "Move down" and "Remove" are under them, in line with the words; the first step does not
 * move up nor the [last] one down.
 */
@Composable
private fun StepRow(
    index: Int,
    step: RecipeStep,
    open: Boolean,
    enabled: Boolean,
    onPress: () -> Unit,
    onType: (String) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    last: Boolean,
) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    val colors = MaterialTheme.colorScheme
    val words = text(14).copy(lineHeight = 20.sp)
    Column(Modifier.fillMaxWidth().testTag(STEP_ROW).keptInView(open)) {
        HorizontalDivider(color = app.rowDivider)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
                .background(if (open) colors.background else Color.Transparent)
                .clickable(enabled = enabled, role = Role.Button, onClick = onPress)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.defaultMinSize(minWidth = 26.dp, minHeight = 26.dp).clip(RoundedCornerShape(13.dp)).background(app.forest).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text((index + 1).toString(), style = text(13, FontWeight.Bold), color = app.onForest) }
            if (open) {
                StepField(step.text, index, enabled, words, onType, Modifier.weight(1f).padding(top = 3.dp))
            } else {
                Text(step.text, Modifier.weight(1f).padding(top = 3.dp), style = words)
            }
        }
        if (open) {
            StepButtons(
                Modifier.padding(start = 36.dp, top = 2.dp, bottom = 8.dp),
                listOf(
                    StepAction(t(RecipesMsg.EDITOR_MOVE_UP), enabled && index > 0, removes = false) { onMove(-1) },
                    StepAction(t(RecipesMsg.EDITOR_MOVE_DOWN), enabled && !last, removes = false) { onMove(1) },
                    StepAction(t(CommonMsg.REMOVE), enabled, removes = true, onRemove),
                ),
            )
        }
    }
}

/**
 * The open step's words, changed in place in the row's own type: the focus comes to it as the step opens, with the cursor
 * after the last word, so that the keyboard is up to type. Done lets go of it; the step stays open.
 */
@Composable
private fun StepField(words: String, index: Int, enabled: Boolean, style: TextStyle, onType: (String) -> Unit, modifier: Modifier) {
    val t = LocalStrings.current
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var value by remember(index) { mutableStateOf(TextFieldValue(words, TextRange(words.length))) }
    if (value.text != words) value = TextFieldValue(words, TextRange(words.length))
    LaunchedEffect(index) { runCatching { focus.requestFocus() } }
    BasicTextField(
        value,
        { typed ->
            value = typed.copy(text = RecipeSteps.typed(typed.text))
            onType(typed.text)
        },
        // A node of its own, not part of the row's button, so that it is read and typed into as a field.
        modifier.focusRequester(focus).semantics(mergeDescendants = true) { contentDescription = t(RecipesMsg.COOK_STEP_NUMBER, index + 1) },
        enabled = enabled,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    )
}

/** A button under an open step: its [label], whether it can be pressed, and whether it [removes] (the colour of removing). */
private class StepAction(val label: String, val enabled: Boolean, val removes: Boolean, val onClick: () -> Unit)

/**
 * The open step's three buttons, side by side in equal thirds where each fits its words on one line; else "Move up" and
 * "Move down" share a row with "Remove" under them (Dutch "Verwijderen" on a narrow phone at a large font), else one under the
 * other, as the macro tiles go to fewer columns.
 */
@Composable
private fun StepButtons(modifier: Modifier, actions: List<StepAction>) {
    val colors = MaterialTheme.colorScheme
    val padding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
    Layout(
        content = {
            actions.forEach { action ->
                val label = @Composable { Text(action.label, style = text(13, FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 1) }
                if (action.removes) {
                    Button(
                        action.onClick, Modifier.heightIn(min = 44.dp), enabled = action.enabled,
                        shape = MaterialTheme.shapes.small, contentPadding = padding,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
                    ) { label() }
                } else {
                    SecondaryButton(action.onClick, Modifier.heightIn(min = 44.dp), enabled = action.enabled, contentPadding = padding) { label() }
                }
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val gap = 6.dp.roundToPx()
        val width = constraints.maxWidth
        fun fits(count: Int, of: List<Measurable>) = of.all { it.maxIntrinsicWidth(Constraints.Infinity) <= (width - gap * (count - 1)) / count }
        // The rows of buttons: all three in one, else the two moves in one and "Remove" under them, else one each.
        val rows = when {
            fits(3, measurables) -> listOf(measurables)
            fits(2, measurables.take(2)) -> listOf(measurables.take(2), measurables.drop(2))
            else -> measurables.map { listOf(it) }
        }
        val placed = rows.map { row ->
            val each = (width - gap * (row.size - 1)) / row.size
            val height = row.maxOf { it.minIntrinsicHeight(each) }
            row.map { it.measure(Constraints.fixed(each, height)) }
        }
        val total = placed.sumOf { row -> row.first().height } + gap * (placed.size - 1)
        layout(width, total) {
            var y = 0
            placed.forEach { row ->
                row.forEachIndexed { i, placeable -> placeable.place(i * (placeable.width + gap), y) }
                y += row.first().height + gap
            }
        }
    }
}

/**
 * One serving's calories as the saved recipe will have them ([footerText]); under them how many steps and the time
 * ([stepsAndTimeText], issue 641); and under those, while some lines do not count, how many (in the check colour). With
 * "Save", on the surface with a hairline above.
 */
@Composable
private fun Footer(numbers: RecipeNumbers, stepsAndTime: String, enabled: Boolean, onSave: () -> Unit) {
    val t = LocalStrings.current
    val line = MaterialTheme.appColors.barLine
    val open = numbers.notCounted
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(footerText(numbers, t), style = text(15, FontWeight.Bold))
            Text(stepsAndTime, style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (open > 0) {
                Text(t.plural(RecipesPlural.EDITOR_NOT_COUNTED, open, open), style = text(12, FontWeight.SemiBold), color = MaterialTheme.appColors.checkText)
            }
        }
        PrimaryButton(onSave, Modifier.heightIn(min = 48.dp), enabled = enabled) { Text(t(CommonMsg.SAVE), style = text(15, FontWeight.Bold)) }
    }
}

/**
 * The numbers card under the name, as `docs/design/recipe-editor-ux/Main.dc.html` draws it (issue 638), on the forest
 * panel: "One serving" or "Whole recipe", the calories large with the servings that divide them beside them, protein,
 * carbs, fat and fibre in four tiles, and how much of the account's day ([dayKcal]) one serving is, which an account
 * without a calorie target does not have. Where the calories and the servings do not fit on one line (a narrow phone, a
 * large font) the servings go under them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumbersCard(
    numbers: RecipeNumbers,
    wholeRecipe: Boolean,
    onWhole: (Boolean) -> Unit,
    dayKcal: Int?,
    enabled: Boolean,
    onStep: (Int) -> Unit,
    modifier: Modifier,
) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    val shown = numbers.shown(wholeRecipe)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(app.forest).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WholeOrServing(wholeRecipe, onWhole)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.padding(end = 8.dp)) {
                Text(
                    numbers.kcalText(shown.kcal), Modifier.alignByBaseline(),
                    style = text(40, FontWeight.ExtraBold).copy(letterSpacing = (-0.03).em, lineHeight = 44.sp), color = app.onForest, maxLines = 1,
                )
                Text(t(RecipesMsg.EDITOR_KCAL), Modifier.padding(start = 8.dp).alignByBaseline(), style = text(15, FontWeight.SemiBold), color = app.lime)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t(RecipesMsg.EDITOR_SERVES), Modifier.padding(end = 8.dp), style = text(12), color = app.mutedOnForest)
                val count = numbers.servings
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(app.onForest.copy(alpha = 0.10f)), verticalAlignment = Alignment.CenterVertically) {
                    StepButton("−", t(RecipesMsg.EDITOR_FEWER_SERVINGS), enabled && count > 1, app.onForest, app.mutedOnForest) { onStep(-1) }
                    Text(count.toString(), Modifier.defaultMinSize(minWidth = 18.dp), style = text(16, FontWeight.Bold), color = app.onForest, textAlign = TextAlign.Center)
                    StepButton("+", t(RecipesMsg.EDITOR_MORE_SERVINGS), enabled && count < MAX_SERVINGS, app.onForest, app.mutedOnForest) { onStep(1) }
                }
            }
        }
        MacroTiles(shown)
        dayText(numbers, dayKcal, t)?.let { words ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                ShareBar(dayKcal?.let(numbers::dayShare) ?: 0.0, app.onForest.copy(alpha = 0.16f), app.lime, 6.dp)
                Text(words, style = text(12), color = app.mutedOnForest)
            }
        }
    }
}

/** "One serving" and "Whole recipe" side by side on the forest panel, the one shown raised; one press changes what the card shows. */
@Composable
private fun WholeOrServing(wholeRecipe: Boolean, onWhole: (Boolean) -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(app.onForest.copy(alpha = 0.10f)).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((whole, label) in listOf(false to RecipesMsg.EDITOR_ONE_SERVING, true to RecipesMsg.EDITOR_WHOLE_RECIPE)) {
            val selected = whole == wholeRecipe
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (selected) app.onForest else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton, onClick = { onWhole(whole) })
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(t(label), style = text(13, FontWeight.Bold), color = if (selected) app.forest else app.onForest, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Protein, carbs, fat and fibre of [macros] in tiles: four side by side, or two by two, or one under the other, as many
 * as fit with their words whole (Dutch "Koolhydraten", a large font).
 */
@Composable
private fun MacroTiles(macros: Macros) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    val tiles = listOf(
        RecipesMsg.EDITOR_PROTEIN to macros.proteinG,
        RecipesMsg.EDITOR_CARBS to macros.carbsG,
        RecipesMsg.EDITOR_FAT to macros.fatG,
        RecipesMsg.EDITOR_FIBRE to macros.fibreG,
    )
    Layout(
        content = {
            tiles.forEach { (label, grams) ->
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(app.onForest.copy(alpha = 0.08f)).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(t(RecipesMsg.EDITOR_GRAMS, grams.roundToLong()), style = text(16, FontWeight.Bold), color = app.onForest, maxLines = 1)
                    Text(t(label), style = text(12), color = app.mutedOnForest, maxLines = 1)
                }
            }
        },
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        fun columnWidth(columns: Int) = (width - gap * (columns - 1)) / columns
        val widest = measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val columns = listOf(4, 2).firstOrNull { widest <= columnWidth(it) } ?: 1
        val tileWidth = columnWidth(columns)
        val lines = measurables.chunked(columns).map { line ->
            val height = line.maxOf { it.maxIntrinsicHeight(tileWidth) }
            line.map { it.measure(Constraints.fixed(tileWidth, height)) }
        }
        val total = lines.sumOf { line -> line.maxOf { it.height } } + gap * (lines.size - 1)
        layout(width, total) {
            var y = 0
            lines.forEach { line ->
                line.forEachIndexed { i, placeable -> placeable.place(i * (tileWidth + gap), y) }
                y += line.maxOf { it.height } + gap
            }
        }
    }
}

/** The width inside a card (the screen less its edges and the card's padding) of a 360 dp phone, the narrowest the design draws. */
private val DRAWN_INSIDE_WIDTH = 300.dp

/**
 * Whether a field and its button, or the calories and their two lines, fit side by side in [inside] dp without breaking a
 * word: always at a normal font, at a larger one (up to 1.5) only from the width of a 360 dp phone, never above 1.5.
 * Narrower than the design draws, the stacked forms the largest fonts use take over.
 */
@Composable
private fun roomBeside(inside: Dp): Boolean {
    val fontScale = LocalDensity.current.fontScale
    return fontScale <= 1.5f && (fontScale <= 1.1f || inside >= DRAWN_INSIDE_WIDTH)
}

/**
 * The slim bar under the title once the numbers card is scrolled out of sight, as `docs/design/recipe-editor-ux/Steps.dc.html`
 * draws it: one serving's calories, protein, carbs and fat, and which serving of how many and how many foods. On the
 * screen's ground, so that what scrolls under it does not show beside it.
 */
@Composable
private fun SlimBar(numbers: RecipeNumbers) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    val (macros, servings) = slimTexts(numbers, t)
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 10.dp)) {
        val calories = @Composable {
            Row {
                Text(
                    numbers.kcalText(numbers.perServing.kcal), Modifier.alignByBaseline(),
                    style = text(22, FontWeight.ExtraBold).copy(letterSpacing = (-0.02).em), color = app.onForest, maxLines = 1,
                )
                Text(t(RecipesMsg.EDITOR_KCAL), Modifier.padding(start = 5.dp).alignByBaseline(), style = text(13, FontWeight.SemiBold), color = app.lime, maxLines = 1)
            }
        }
        val lines = @Composable { modifier: Modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(unbrokenParts(macros), style = text(13, FontWeight.SemiBold), color = app.onForest)
                Text(servings, style = text(12), color = app.mutedOnForest)
            }
        }
        val shape = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(app.forest).padding(horizontal = 14.dp, vertical = 10.dp)
        // The calories beside the two lines, as drawn; on a narrow phone or at the largest fonts above them, where beside them a word would break.
        if (roomBeside(maxWidth - 28.dp)) {
            Row(shape, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                calories()
                lines(Modifier.weight(1f))
            }
        } else {
            Column(shape, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                calories()
                lines(Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * The sheet "Which food is …?" of a row whose food is not known (issue 534): the search, starting with the row's
 * [word][DraftRow.word], what it finds with what each would count in the row, "New product" named as typed, and "Leave it
 * out of the numbers". What is chosen is linked to the word ([RecipeEditorState.choose]), so the next recipe knows it.
 */
@Composable
internal fun FoodSheet(
    api: ApiClient,
    row: DraftRow,
    catalogue: List<Ingredient>,
    enabled: Boolean,
    onPick: (Found) -> Unit,
    onLeaveOut: () -> Unit,
    onNewProduct: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val t = LocalStrings.current
    var query by rememberSaveable { mutableStateOf(row.word) }
    val (found, failed) = rememberFound(api, catalogue, query)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t(RecipesMsg.EDITOR_WHICH_FOOD, row.word), style = text(19, FontWeight.Bold))
                Text(t(RecipesMsg.EDITOR_WHICH_FOOD_HINT), style = text(13), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onCancel) { Text(t(CommonMsg.CANCEL)) }
        }
        IngredientSearch(
            query, { query = it }, found, failed, enabled = enabled,
            onNewProduct = onNewProduct,
            inSheet = true,
            detail = { foundDetail(row, it, catalogue, t) },
            onPick = onPick,
        )
        HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
        Column(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onLeaveOut)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Text(t(RecipesMsg.EDITOR_LEAVE_OUT), style = text(15, FontWeight.SemiBold))
            Text(t(RecipesMsg.EDITOR_LEAVE_OUT_HINT), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A row's amount. Its whole text is selected when it gets the focus, so that the number it has is replaced by the one
 * typed.
 */
@Composable
private fun AmountField(row: DraftRow, modifier: Modifier, onAmount: (String) -> Unit) {
    val t = LocalStrings.current
    var field by remember(row.key) { mutableStateOf(TextFieldValue(row.amount)) }
    // Changed elsewhere (another unit converts it): the new amount, with the cursor at its end.
    val shown = if (field.text == row.amount) field else TextFieldValue(row.amount, TextRange(row.amount.length))
    AppTextField(
        value = shown,
        onValueChange = {
            field = it
            if (it.text != row.amount) onAmount(it.text)
        },
        label = { Text(t(RecipesMsg.EDITOR_AMOUNT)) },
        isError = !row.amountValid,
        supportingText = if (row.amountValid) null else ({ Text(t(RecipesMsg.EDITOR_AMOUNT_UNREADABLE)) }),
        singleLine = true,
        keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        modifier = modifier.onFocusChanged { state ->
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
private fun UnitChoice(unit: String?, choices: List<String>, onChoose: (String) -> Unit) {
    val t = LocalStrings.current
    Box {
        var open by remember { mutableStateOf(false) }
        SecondaryButton(onClick = { open = true }) { Text(unit?.let { unitLabel(it, t) } ?: t(RecipesMsg.EDITOR_UNIT)) }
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

/** A group's heading, with the pencil that opens its dialog, to rename or remove it. */
@Composable
private fun GroupHeading(name: String, enabled: Boolean, onRename: () -> Unit) {
    val t = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeader(name, Modifier.weight(1f))
        BarAction(AppIcons.Edit, t(RecipesMsg.EDITOR_EDIT_GROUP, name), onRename, enabled = enabled)
    }
}

/** The lines of a recipe of the cooking site that the site could not read, which would be lost, with the way to make them rows. */
@Composable
private fun UnreadLines(lines: List<String>, enabled: Boolean, onAdd: () -> Unit) {
    val t = LocalStrings.current
    Column {
        Text(t(RecipesMsg.EDITOR_UNREAD, lines.joinToString(" / ") { "“$it”" }), style = text(13), color = MaterialTheme.appColors.checkText)
        TextButton(onClick = onAdd, enabled = enabled) { Text(t(RecipesMsg.EDITOR_ADD_ROWS)) }
    }
}

/**
 * A row opened: its amount and unit, its food (searched and picked as in the food sheet; the search starts with the
 * row's text when it has none), the text the recipe shows and the group it is in. [pick] makes a picked NEVO food an
 * ingredient of the account, only when the row is saved: a dialog cancelled leaves the account's ingredients as they were.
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
    // Kept over a re-created activity, as the text and the group are: an amount just typed, its unit and the food picked.
    var edited by rememberSaveable(stateSaver = jsonSaver(DraftRow.serializer())) { mutableStateOf(row) }
    var chosen by rememberSaveable(stateSaver = jsonSaver(Ingredient.serializer().nullable)) { mutableStateOf(ingredient) }
    // A NEVO food picked and not yet an ingredient: it becomes one when the row is saved.
    var newFood by rememberSaveable(stateSaver = jsonSaver(Food.serializer().nullable)) { mutableStateOf<Food?>(null) }
    val chosenFood = newFood?.let(Found::NewFood)
    val chosenName = chosenFood?.let { nameFor(it.food, catalogue) } ?: chosen?.name
    var rowText by rememberSaveable { mutableStateOf(row.text) }
    var group by rememberSaveable { mutableStateOf(row.group.orEmpty()) }
    var query by rememberSaveable { mutableStateOf(if (ingredient == null) row.label() else "") }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val (found, failed) = rememberFound(api, catalogue, query)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(t(RecipesMsg.EDITOR_CHANGE_ROW)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalAlignment = Alignment.CenterVertically) {
                    AmountField(edited, Modifier.weight(1f)) { edited = edited.copy(amount = it) }
                    UnitChoice(edited.unit, unitChoices(chosen, edited.unit)) { edited = edited.inUnit(it, chosen) }
                }
                Text(chosenName?.let { t(RecipesMsg.EDITOR_CHOSEN, it) } ?: t(RecipesMsg.EDITOR_NONE_CHOSEN), style = text(14))
                IngredientSearch(query, { query = it }, found, failed, enabled = !picking) { picked ->
                    // A row named after its ingredient is named after the new one; a text of the recipe's own stays.
                    val name = when (picked) {
                        is Found.Mine -> picked.ingredient.name
                        is Found.NewFood -> nameFor(picked.food, catalogue)
                    }
                    if (rowText.isBlank() || rowText == chosenName) rowText = name
                    chosen = (picked as? Found.Mine)?.ingredient
                    newFood = (picked as? Found.NewFood)?.food
                    query = ""
                }
                AppTextField(rowText, { rowText = it }, label = { Text(t(RecipesMsg.EDITOR_ROW_TEXT)) }, singleLine = true, keyboardOptions = Typing.Plain, modifier = Modifier.fillMaxWidth())
                AppTextField(
                    group, { group = it },
                    label = { Text(t(RecipesMsg.EDITOR_GROUP)) },
                    supportingText = { Text(t(RecipesMsg.EDITOR_GROUP_HINT)) },
                    singleLine = true,
                    keyboardOptions = Typing.Sentence,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !picking && edited.amountValid, onClick = {
                fun done(ingredientId: Long?) = onDone(edited.copy(ingredientId = ingredientId, text = rowText, group = group.oneLine().ifEmpty { null }))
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(t(RecipesMsg.EDITOR_PASTE_TITLE)) },
        text = {
            AppTextField(
                text, { text = it },
                label = { Text(t(RecipesMsg.EDITOR_PASTE_LINES)) },
                supportingText = { Text(t(RecipesMsg.EDITOR_PASTE_HINT)) },
                minLines = 5,
                keyboardOptions = Typing.Plain,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onAdd(text) }) { Text(t(RecipesMsg.EDITOR_ADD_ROWS)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/**
 * Names a group, under [title], starting from [initial]; an empty name is no group. With [onRemove], for a group that is
 * there already, "Remove group" removes it (issue 623). Drawn as Material's alert dialog is, in a window of its own whose
 * content ([GroupNaming]) the screenshot test draws.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String?) -> Unit, onRemove: (() -> Unit)? = null) {
    var name by rememberSaveable { mutableStateOf(initial) }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(shape = AlertDialogDefaults.shape, color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = AlertDialogDefaults.TonalElevation) {
            GroupNaming(title, name, { name = it }, onDismiss, { onSave(name.oneLine().ifEmpty { null }) }, onRemove)
        }
    }
}

/**
 * What [GroupDialog] shows: the [title], the group's [name], and the buttons Cancel, "Remove group" (only with [onRemove],
 * in the colour of removing, as an entry's "Remove" in the diary) and Save, at the end, wrapped whole onto a next line
 * where they do not fit side by side.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupNaming(title: String, name: String, onName: (String) -> Unit, onDismiss: () -> Unit, onSave: () -> Unit, onRemove: (() -> Unit)?) {
    val t = LocalStrings.current
    Column(Modifier.padding(24.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 16.dp))
        AppTextField(
            name, onName,
            label = { Text(t(RecipesMsg.EDITOR_GROUP)) },
            supportingText = { Text(t(RecipesMsg.EDITOR_GROUP_HINT)) },
            singleLine = true,
            keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave() }),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
        )
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) }
            onRemove?.let { TextButton(onClick = it) { Text(t(RecipesMsg.EDITOR_REMOVE_GROUP), color = MaterialTheme.colorScheme.error) } }
            TextButton(onClick = onSave) { Text(t(CommonMsg.SAVE)) }
        }
    }
}

/**
 * The card under the steps, as `docs/design/recipe-editor-ux/Steps.dc.html` draws it (issue 645): "Time" with the time or
 * "Not set" at the end of its heading and the five choices under it, then "Photo and tags" with the photo's place and the
 * tags as chips with "Add a tag". One press on a choice sets the time and a press on the chosen one clears it; another
 * number of minutes is typed into the heading's time itself ([TypedTime]), which then shows with no choice marked. The
 * photo's place opens the photo's choices ([onPhoto]); without them (the browser) it shows the recipe's picture alone, and
 * without a picture the card's second part is the tags only.
 */
@Composable
private fun TimePhotoAndTags(state: RecipeEditorState, enabled: Boolean, onPhoto: (() -> Unit)?) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val minutes = state.draft.minutes
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t(RecipesMsg.EDITOR_TIME), Modifier.weight(1f).padding(end = 8.dp), style = text(13, FontWeight.SemiBold), color = muted)
                TypedTime(state.draft.time, enabled) { state.draft = state.draft.timing(it) }
            }
            TimeChoices(minutes, enabled, state::chooseTime)
            val chosen = state.newPhoto
            val own = state.picture.takeIf { !state.photoRemoved }
            val withPhoto = onPhoto != null || chosen != null || own != null
            Text(
                t(if (withPhoto) RecipesMsg.EDITOR_PHOTO_AND_TAGS else RecipesMsg.EDITOR_TAGS),
                Modifier.heightIn(min = 40.dp).padding(top = 4.dp).wrapContentHeight(),
                style = text(13, FontWeight.SemiBold), color = muted,
            )
            val photo = @Composable {
                if (withPhoto) PhotoSlot(chosen?.let { chosenPicture(it) } ?: recipePicture(own), hasPhoto = state.hasPhoto, enabled, onPhoto)
            }
            var addingTag by rememberSaveable { mutableStateOf(false) }
            val changeTags = { tags: List<String> -> state.draft = state.draft.copy(tags = tags) }
            val tags = @Composable { modifier: Modifier -> TagChips(state.draft.tags, enabled, addingTag, modifier, onAdd = { addingTag = true }, onChange = changeTags) }
            // The tags beside the photo, as drawn; at the largest fonts under it, where beside it a word would not fit.
            if (!withPhoto) {
                tags(Modifier.fillMaxWidth())
            } else if (LocalDensity.current.fontScale <= 1.5f) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    photo()
                    tags(Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    photo()
                    tags(Modifier.fillMaxWidth())
                }
            }
            // The field of "Add a tag" under them, as wide as the card.
            if (addingTag) TagField(state.draft.tags, enabled, onDone = { addingTag = false }, onChange = changeTags)
        }
    }
}

/**
 * The time at the end of the card's heading, in the heading's small type: the minutes typed into it ([RecipeDraft.timing])
 * with "min" after them, or "Not set". It is a field: a press on it, also on "min", types another number of minutes than the
 * five choices, on the keyboard of numbers.
 */
@Composable
private fun TypedTime(time: String, enabled: Boolean, onTime: (String) -> Unit) {
    val t = LocalStrings.current
    val focus = remember { FocusRequester() }
    val style = text(12)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.heightIn(min = 40.dp).clickable(enabled = enabled, onClickLabel = t(RecipesMsg.EDITOR_TIME_TYPED)) { runCatching { focus.requestFocus() } }
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Empty, the field lies over "Not set", as wide as it, so that a tap on the words types the time; else it is as wide as its digits.
        Box(contentAlignment = Alignment.CenterEnd) {
            if (time.isEmpty()) Text(t(RecipesMsg.EDITOR_TIME_NOT_SET), style = style, color = muted, maxLines = 1)
            BasicTextField(
                time, onTime,
                (if (time.isEmpty()) Modifier.matchParentSize() else Modifier.width(IntrinsicSize.Min)).focusRequester(focus)
                    .semantics { contentDescription = t(RecipesMsg.EDITOR_TIME_TYPED) },
                enabled = enabled,
                singleLine = true,
                textStyle = style.copy(color = muted, textAlign = TextAlign.End),
                keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
        }
        if (time.isNotEmpty()) Text(" " + t(RecipesMsg.TIME_UNIT), style = style, color = muted, maxLines = 1)
    }
}

/** The tag of a time's choice, by which a test finds them apart from the footer's time. */
internal const val TIME_CHOICE = "time choice"

/**
 * The five times ([TIME_CHOICES]) as buttons of equal width, the one that is the recipe's time filled in forest: five side
 * by side, or as many in a row as fit their words on one line (a large font), as the macro tiles go to fewer columns.
 */
@Composable
private fun TimeChoices(minutes: Int?, enabled: Boolean, onChoose: (Int) -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Layout(
        content = {
            TIME_CHOICES.forEach { choice ->
                val chosen = choice == minutes
                Box(
                    Modifier.testTag(TIME_CHOICE).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (chosen) app.forest else app.quietFill)
                        .clickable(enabled = enabled, role = Role.Button) { onChoose(choice) }
                        .semantics { selected = chosen }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t(RecipesMsg.TIME_MINUTES, choice), style = text(13, FontWeight.SemiBold), textAlign = TextAlign.Center,
                        color = if (chosen) app.onForest else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val gap = 6.dp.roundToPx()
        val width = constraints.maxWidth
        fun columnWidth(columns: Int) = (width - gap * (columns - 1)) / columns
        val widest = measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val columns = listOf(5, 3, 2).firstOrNull { widest <= columnWidth(it) } ?: 1
        val each = columnWidth(columns)
        val lines = measurables.chunked(columns).map { line ->
            val height = line.maxOf { it.minIntrinsicHeight(each) }
            line.map { it.measure(Constraints.fixed(each, height)) }
        }
        val total = lines.sumOf { line -> line.first().height } + gap * (lines.size - 1)
        layout(width, total) {
            var y = 0
            lines.forEach { line ->
                line.forEachIndexed { i, placeable -> placeable.place(i * (each + gap), y) }
                y += line.first().height + gap
            }
        }
    }
}

/**
 * The photo's place of the design, 84 by 64: the [picture] (one chosen and not saved yet, or the recipe's own), or "Photo"
 * on the picture's ground. With [onPhoto] a press opens the photo's choices, read as "Add a photo" or "Change the photo"
 * ([hasPhoto]); without it, it is only shown.
 */
@Composable
private fun PhotoSlot(picture: RecipePicture?, hasPhoto: Boolean, enabled: Boolean, onPhoto: (() -> Unit)?) {
    val t = LocalStrings.current
    val shape = RoundedCornerShape(14.dp)
    val label = t(if (hasPhoto) RecipesMsg.CHANGE_PHOTO else RecipesMsg.ADD_A_PHOTO)
    Box(
        Modifier.size(width = 84.dp, height = 64.dp).clip(shape).background(MaterialTheme.appColors.picture)
            .then(
                if (onPhoto == null) Modifier
                else Modifier.clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onPhoto).semantics { contentDescription = label },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            RecipePhoto(picture, Modifier.fillMaxSize(), corner = 14.dp)
        } else {
            Text(t(RecipesMsg.EDITOR_PHOTO), Modifier.clearAndSetSemantics { }, style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/**
 * The recipe's tags as chips on the quiet fill, each taken off by a press (its cross says so), and "Add a tag" after them
 * while its field is not open ([adding]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagChips(tags: List<String>, enabled: Boolean, adding: Boolean, modifier: Modifier, onAdd: () -> Unit, onChange: (List<String>) -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        tags.forEach { tag ->
            InputChip(
                selected = false,
                onClick = { onChange(tags - tag) },
                enabled = enabled,
                label = { Text(tag, style = text(13, FontWeight.Medium)) },
                trailingIcon = { Icon(AppIcons.Close, t(RecipesMsg.EDITOR_REMOVE_TAG, tag), Modifier.size(16.dp)) },
                shape = RoundedCornerShape(16.dp),
                colors = InputChipDefaults.inputChipColors(containerColor = app.quietFill, labelColor = colors.onSurface, trailingIconColor = colors.onSurfaceVariant),
                border = null,
            )
        }
        if (!adding) {
            TextButton(
                onAdd, Modifier.heightIn(min = 44.dp), enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = app.greenText),
            ) { Text(t(RecipesMsg.EDITOR_ADD_TAG), style = text(13, FontWeight.SemiBold)) }
        }
    }
}

/**
 * The field "Add a tag" opens, the way the tags were typed before the design: it has the focus as it opens, Enter or "Add"
 * adds the tag typed, and it stays for the next one; left empty it closes ([onDone]). "Add" is beside it where both fit,
 * and under it at the largest fonts.
 */
@Composable
private fun TagField(tags: List<String>, enabled: Boolean, onDone: () -> Unit, onChange: (List<String>) -> Unit) {
    val t = LocalStrings.current
    var typed by rememberSaveable { mutableStateOf("") }
    fun add() {
        val tag = typed.oneLine()
        if (tag.isNotEmpty() && tag !in tags) onChange(tags + tag)
        typed = ""
    }
    val focus = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val field = @Composable { modifier: Modifier ->
        AppTextField(
            typed, { typed = it },
            modifier.focusRequester(focus).onFocusChanged {
                if (it.isFocused) hadFocus = true else if (hadFocus && typed.isBlank()) onDone()
            },
            onCard = true,
            label = { Text(t(RecipesMsg.EDITOR_ADD_TAG)) },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
        )
    }
    val addButton = @Composable { modifier: Modifier ->
        SecondaryButton(::add, modifier, enabled = enabled && typed.isNotBlank()) { Text(t(CommonMsg.ADD)) }
    }
    if (LocalDensity.current.fontScale <= 1.5f) {
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalAlignment = Alignment.CenterVertically) {
            field(Modifier.weight(1f))
            addButton(Modifier)
        }
    } else {
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
            field(Modifier.fillMaxWidth())
            addButton(Modifier.fillMaxWidth())
        }
    }
}
