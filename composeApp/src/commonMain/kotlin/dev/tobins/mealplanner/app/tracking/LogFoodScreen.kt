package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.NewFoodScreen
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ingredients.rememberBarcodeScanner
import dev.tobins.mealplanner.app.ingredients.rememberLabelPhotoReader
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorBanner
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appClock
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.dayMonthLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.reasonOf
import kotlinx.serialization.json.Json
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.ExperimentalTime

/**
 * What the screen of [LogFoodScreen] logs at when it opens: the time of day now, `HH:mm`, as the device tells it.
 */
@OptIn(ExperimentalTime::class)
internal fun timeNow(): String =
    appClock.now().toLocalDateTime(TimeZone.currentSystemDefault()).time.let { LogFoodState.clock(it.hour, it.minute) }

/**
 * The screen that logs food (issue 468), drawn as `docs/design/redesign/Add.dc.html` has it: the time to log at, a search over
 * foods, products and my recipes, "Scan" and "Type" for a food the app does not know, the lists Recent, Combos
 * and Recipes, and under them what is picked with "Log at". Foods, combos and recipes picked in any list are logged together
 * on [date]; [onDone] is called once all of it went through, with what it added (for the diary's bar with "Undo"), [onBack] when the person leaves without. A food saved in the
 * new-food form comes back picked, or, by "Save and log" (issue 525), in its amount sheet over the list (`LogFoodState.adopt`).
 *
 * Issue 521 (`docs/design/log-ux/Search.dc.html`): the search has the focus with the keyboard up when the screen opens and
 * after each food added; the header says the day beside the time; a food's name opens the amount sheet ([AmountSheet]) with
 * "Add to the meal" and "Log at"; and "Scan" opens the [scanner]'s camera at once where there is one (elsewhere it opens
 * the new-food form, where the barcode is typed).
 *
 * Issue 523: "Scan" opens the diary's scanner ([OpenScanner]) over Log food, with the foods picked here waiting in it. A
 * product of the account's opens its sheet there; "Log at" logs what the scanner and Log food have together; closing it
 * comes back here with the foods waiting picked; a barcode the account has no food of goes on to the new-food form.
 */
@Composable
internal fun LogFoodScreen(api: ApiClient, date: String, onBack: () -> Unit, onDone: (ScannerState.Logged) -> Unit) =
    LogFoodScreen(api, date, onBack, onDone, rememberBarcodeScanner())

/**
 * [LogFoodScreen] with the [scanner] given, which a test gives as a fake camera, opening at [start] when it is given: the
 * diary's scanner hands on the foods waiting picked, and a barcode the account has no food of in the new-food form (issue 523).
 */
@Composable
internal fun LogFoodScreen(api: ApiClient, date: String, onBack: () -> Unit, onDone: (ScannerState.Logged) -> Unit, scanner: BarcodeScanner?, start: LogFoodState.Place? = null) {
    val t = LocalStrings.current
    val latest = rememberUpdatedState(t)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val server = remember(api) { api.logFoodServer() }
    // What it loads, sends and shows while that runs or fails is the state's; the composable draws it. The state keeps the
    // time, the search and what is picked for a re-created activity.
    fun newState(place: LogFoodState.Place) = LogFoodState(server, scope, { latest.value }, { snackbar.showSnackbar(it) }, place)
    val state = rememberSaveable(server, date, saver = LogFoodState.saver(::newState)) { newState(start ?: LogFoodState.start(date, timeNow())) }
    // Photographing a label is offered where the phone has a camera to do it with; the browser has none.
    val photos = rememberLabelPhotoReader() != null
    // The scanner open over Log food (issue 523), at the place it opened at; kept for a re-created activity, as it keeps its own.
    var scanningFrom by rememberSaveable { mutableStateOf<String?>(null) }
    fun openScanner() {
        val start = state.toScanner() ?: return
        scanningFrom = Json.encodeToString(ScannerState.Place.serializer(), start)
    }
    var namingCombo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state, state.reloads) { state.loadAll() }
    LaunchedEffect(state, state.usualHour) { state.loadUsual() }
    LaunchedEffect(state, state.query) { state.searchFoods() }
    // The keyboard makes room below the column instead of sliding the window up under the status bar.
    KeyboardMakesRoom()

    state.editing?.let { food ->
        NewFoodScreen(
            api, FoodSource.TYPED,
            onSaved = { made, _ -> state.changed(made) },
            onCancel = state::cancelNew,
            edit = food,
            catalogue = state.ingredients.orEmpty(),
        )
        return
    }
    state.newFood?.let { source ->
        NewFoodScreen(
            api, source,
            onSaved = { made, log -> state.adopt(made, log) },
            onCancel = state::cancelNew,
            name = if (source == FoodSource.TYPED) state.query.trim() else "",
            catalogue = state.ingredients.orEmpty(),
            scanned = state.scanned,
            onOpenFood = state::editTaken,
        )
        return
    }
    BackHandler(enabled = true, onBack = onBack)
    val search = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val sheet = state.sheet

    Box(Modifier.fillMaxSize()) {
        // While the amount sheet is open, what is under it is not there for a screen reader: the sheet is all there is.
        Scaffold(
            Modifier.imePadding().then(if (sheet != null) Modifier.clearAndSetSemantics {} else Modifier),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { AppSnackbarHost(snackbar) },
            bottomBar = { Footer(state, onLog = { state.log(onDone) }) },
        ) { padding ->
            Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                Header(state, onClose = onBack)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Search(state, Modifier.focusRequester(search))
                    NewFood(photos = photos, onPick = { source -> if (source == FoodSource.BARCODE && scanner != null) openScanner() else state.addNew(source) })
                    if (!state.searching) Tabs(state.tab, onShow = state::show)
                    ListNote(state)
                    ListCard(
                        state,
                        onToggle = state::toggle,
                        onEdit = state::edit,
                        onAmount = state::openAmount,
                        onSaveCombo = { namingCombo = true },
                    )
                }
            }
        }
        sheet?.let { open ->
            AmountSheet(
                open,
                onCancel = state::closeAmount,
                secondary = AmountAction(t(TrackingMsg.AMOUNT_ADD_TO_MEAL), state::addFromSheet),
                primary = AmountAction(t(TrackingMsg.LOG_AT, state.time)) { state.logFromSheet(onDone) },
            )
        }
    }
    // The search has the focus and the keyboard is up when the screen opens and after a food is added (issue 521), not when
    // the sheet is only cancelled (LogFoodState.closeAmount); the sheet has number keys of its own, so the keyboard goes while it is open.
    LaunchedEffect(state.searchFocus) {
        if (state.sheet == null) {
            runCatching { search.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(sheet != null) {
        if (sheet != null) {
            focus.clearFocus()
            keyboard?.hide()
        }
    }
    scanningFrom?.let { from ->
        OpenScanner(
            api, { Json.decodeFromString(ScannerState.Place.serializer(), from) }, scanner,
            onClose = { scanning ->
                scanningFrom = null
                state.fromScanner(scanning.picks)
            },
            onNew = { scanning, barcode ->
                scanningFrom = null
                state.fromScanner(scanning.picks, back = false)
                state.scanned(ScanResult.Read(barcode))
            },
            onHandBack = { foods ->
                scanningFrom = null
                state.fromScanner(foods, back = false)
                state.log(onDone)
            },
        )
    }
    if (namingCombo) {
        ComboNameDialog(onDismiss = { namingCombo = false }, onSave = { name -> namingCombo = false; state.saveCombo(name) })
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The close cross, the title and the time to log at, which is moved an hour at a time. */
@Composable
private fun Header(state: LogFoodState, onClose: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    // The cross sits 10 closer to the edge than the 16 of the rest, so that its drawing, not its touch area, is in line with it.
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = t(CommonMsg.CLOSE) },
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Close, contentDescription = null, Modifier.size(20.dp), tint = colors.onSurface) }
        // The day that is logged on, above the time between the steppers (issue 521). Where the title would not keep its line
        // beside the weekday (the narrowest phone, a large font), the day goes without it.
        var shortDay by remember(state.date) { mutableStateOf(false) }
        Text(
            t(TrackingMsg.LOG_FOOD), Modifier.weight(1f), style = text(24, FontWeight.Bold),
            onTextLayout = { if (it.lineCount > 1) shortDay = true },
        )
        Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.appColors.track), verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", t(TrackingMsg.LOG_EARLIER), state::earlier)
            Column(Modifier.widthIn(min = 48.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (shortDay) dayMonthLabel(state.date, t.locale) else dayLabel(state.date, t.locale),
                    style = text(11, FontWeight.SemiBold), color = colors.onSurfaceVariant, maxLines = 1,
                )
                Text(state.time, style = text(16, FontWeight.Bold), textAlign = TextAlign.Center, maxLines = 1)
            }
            StepButton("+", t(TrackingMsg.LOG_LATER), state::later)
        }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 40.dp, height = 44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, style = text(20)) }
}

/** The search field, with its label above it as the design has it; [modifier] is the field's, which takes the focus. */
@Composable
private fun Search(state: LogFoodState, modifier: Modifier) {
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t(TrackingMsg.LOG_SEARCH), style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextField(
            state.query, state::type,
            placeholder = { Text(t(TrackingMsg.LOG_SEARCH_EXAMPLE)) },
            singleLine = true,
            keyboardOptions = Typing.Plain,
            modifier = modifier.fillMaxWidth(),
        )
        state.searchFailed?.let { failed ->
            ErrorBanner(t(TrackingMsg.LOG_SEARCH_FAILED, reasonOf(failed)), failed.message)
        }
    }
}

/** What to do for a food the app does not know, and the ways to do it: Scan, Photo where the phone can take one (issue 470), and Type. */
@Composable
private fun NewFood(photos: Boolean, onPick: (FoodSource) -> Unit) {
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t(if (photos) TrackingMsg.LOG_NEW_FOOD_PHOTO else TrackingMsg.LOG_NEW_FOOD), style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val shape = RoundedCornerShape(18.dp)
        Row(Modifier.fillMaxWidth().hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).height(IntrinsicSize.Min)) {
            SourceButton(AppIcons.Barcode, t(TrackingMsg.LOG_SCAN), Modifier.weight(1f)) { onPick(FoodSource.BARCODE) }
            SourceDivider()
            if (photos) {
                SourceButton(AppIcons.Camera, t(TrackingMsg.LOG_PHOTO), Modifier.weight(1f)) { onPick(FoodSource.PHOTO) }
                SourceDivider()
            }
            SourceButton(AppIcons.Edit, t(TrackingMsg.LOG_TYPE), Modifier.weight(1f)) { onPick(FoodSource.TYPED) }
        }
    }
}

@Composable
private fun SourceDivider() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.appColors.track))
}

@Composable
private fun SourceButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, style = text(14, FontWeight.SemiBold), maxLines = 1)
    }
}

/** The segmented control of the three lists: the open one on the selected segment over the track. */
@Composable
private fun Tabs(selected: LogTab, onShow: (LogTab) -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(app.track).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LogTab.entries.forEach { tab ->
            val label = t(
                when (tab) {
                    LogTab.RECENT -> TrackingMsg.LOG_TAB_RECENT
                    LogTab.COMBOS -> TrackingMsg.LOG_TAB_COMBOS
                    LogTab.RECIPES -> TrackingMsg.LOG_TAB_RECIPES
                },
            )
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (tab == selected) app.selectedSegment else Color.Transparent)
                    .clickable(role = Role.Tab) { onShow(tab) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = text(14, FontWeight.SemiBold), maxLines = 1) }
        }
    }
}

/** What the combos and the recipes are, as the design says it above their lists. */
@Composable
private fun ListNote(state: LogFoodState) {
    val t = LocalStrings.current
    if (state.searching) return
    val note = when (state.tab) {
        LogTab.RECENT -> return
        LogTab.COMBOS -> TrackingMsg.LOG_COMBOS_NOTE
        LogTab.RECIPES -> TrackingMsg.LOG_RECIPES_NOTE
    }
    Text(t(note), style = text(13).copy(lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The list shown: its rows in a card, what it says while it loads or when it is empty, and on Combos the row that saves a combo. */
@Composable
private fun ListCard(state: LogFoodState, onToggle: (LogRow) -> Unit, onEdit: (LogRow) -> Unit, onAmount: (LogRow.OfFood) -> Unit, onSaveCombo: () -> Unit) {
    val t = LocalStrings.current
    when (val rows = state.rows) {
        Load.Loading -> LoadingState(Modifier.fillMaxWidth().height(160.dp))
        is Load.Failed -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ErrorBanner(t(TrackingMsg.LOG_LOAD_FAILED), rows.message)
            TextButton(onClick = state::reload) { Text(t(CommonMsg.TRY_AGAIN)) }
        }
        is Load.Ready -> {
            // The usual foods of the hour come first under their own heading, in a card of their own; the rest follow by when they were last logged.
            val usual = rows.value.take(state.usualCount)
            val rest = rows.value.drop(state.usualCount)
            if (usual.isNotEmpty()) {
                Text(t(TrackingMsg.USUAL_AROUND, state.usualHour), style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                RowsCard(state, usual, onToggle, onEdit, onAmount)
            }
            if (rest.isNotEmpty() || usual.isEmpty()) {
                RowsCard(state, rest, onToggle, onEdit, onAmount) {
                    if (state.tab == LogTab.COMBOS && !state.searching) {
                        val canSave = state.pickedFoods.isNotEmpty() && !state.busy
                        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = canSave, role = Role.Button, onClick = onSaveCombo), contentAlignment = Alignment.CenterStart) {
                            Text(
                                t(TrackingMsg.LOG_SAVE_COMBO), style = text(14, FontWeight.SemiBold),
                                color = if (canSave) MaterialTheme.appColors.greenText else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** [rows] in a card, or what the list says when there are none; [footer] is whatever stands under the last row. */
@Composable
private fun RowsCard(
    state: LogFoodState,
    rows: List<LogRow>,
    onToggle: (LogRow) -> Unit,
    onEdit: (LogRow) -> Unit,
    onAmount: (LogRow.OfFood) -> Unit,
    footer: @Composable () -> Unit = {},
) {
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.fillMaxWidth().hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        if (rows.isEmpty()) {
            Text(emptyText(state), Modifier.padding(vertical = 16.dp), style = text(14), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows.forEach { row -> ItemRow(row, state.isPicked(row), onToggle = { onToggle(row) }, onEdit = { onEdit(row) }, onAmount = onAmount, enabled = !state.busy) }
        footer()
    }
}

/** What an empty list says: the search found nothing, or what the open tab will hold. */
@Composable
private fun emptyText(state: LogFoodState): String {
    val t = LocalStrings.current
    return t(
        when {
            state.searching -> TrackingMsg.LOG_NOTHING_FOUND
            state.tab == LogTab.RECENT -> TrackingMsg.LOG_NO_RECENT
            state.tab == LogTab.COMBOS -> TrackingMsg.LOG_NO_COMBOS
            else -> TrackingMsg.LOG_NO_RECIPES
        },
    )
}

/**
 * One row: the name with its detail, the kcal, the pencil that edits the food (only on a food of the account's own) and the
 * plus that picks it. A tap on a food's name changes its amount.
 */
@Composable
private fun ItemRow(row: LogRow, picked: Boolean, onToggle: () -> Unit, onEdit: () -> Unit, onAmount: (LogRow.OfFood) -> Unit, enabled: Boolean) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val app = MaterialTheme.appColors
    val food = row as? LogRow.OfFood
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).drawBehind { drawLine(app.rowDivider, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).let { if (food != null && (food.pick != null || food.newFood != null)) it.clickable(enabled = enabled, role = Role.Button) { onAmount(food) } else it },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(row.name, style = text(15, FontWeight.Medium))
            Text(detailOf(row, t), style = text(12), color = colors.onSurfaceVariant)
        }
        row.kcal?.let { Text(t(TrackingMsg.ENTRY_KCAL, it), style = text(14, FontWeight.SemiBold), maxLines = 1) }
        // A small pencil on the rows of the account's own foods, which opens the new-food form filled in.
        if (food?.editable == true) {
            Box(
                Modifier.size(36.dp).alpha(if (enabled) 1f else 0.5f)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onEdit)
                    .semantics { contentDescription = t(TrackingMsg.LOG_EDIT_FOOD, row.name) },
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Edit, contentDescription = null, Modifier.size(18.dp), tint = colors.onSurfaceVariant) }
        }
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (picked) colors.primary else app.quietFill)
                .alpha(if (enabled) 1f else 0.5f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = t(if (picked) TrackingMsg.LOG_REMOVE else TrackingMsg.LOG_ADD, row.name) },
            contentAlignment = Alignment.Center,
        ) { Icon(if (picked) AppIcons.Check else AppIcons.Add, contentDescription = null, Modifier.size(20.dp), tint = if (picked) colors.onPrimary else colors.onSurface) }
    }
}

/** The line under a row's name, as the design words it: `1 bar · 55 g · 20 g protein`, `Apple + Protein bar · 20 g protein`, `1 serving · 52 g protein · 9 g fibre`. */
private fun detailOf(row: LogRow, t: Strings): String = when (row) {
    is LogRow.OfFood -> listOfNotNull(
        row.alsoNamed,
        t(TrackingMsg.LOG_DETAIL_NEW).takeIf { row.newFood != null },
        (listOf(foodAmount(row.amount, row.unit, t)) + row.also.map { foodAmount(it.amount, it.unit, t) }).joinToString(" + "),
        row.grams?.takeIf { row.unit != "g" }?.let { t(TrackingMsg.NUTRIENT_ONLY, formatAmount(it.roundToInt().toDouble(), t.locale)) },
        row.highlight?.let { gramsOf(it, t) },
    ).joinToString(" · ")
    is LogRow.OfCombo -> listOf(row.foodNames.joinToString(" + "), t(TrackingMsg.LOG_DETAIL_PROTEIN, gramText(row.proteinG, t))).joinToString(" · ")
    is LogRow.OfRecipe -> listOfNotNull(
        t(TrackingMsg.LOG_DETAIL_SERVING),
        row.proteinG?.let { t(TrackingMsg.LOG_DETAIL_PROTEIN, gramText(it, t)) },
        row.fibreG?.let { t(TrackingMsg.LOG_DETAIL_FIBRE, gramText(it, t)) },
    ).joinToString(" · ")
}

private fun gramsOf(highlight: LogRow.Highlight, t: Strings): String =
    t(if (highlight.nutrient == Nutrient.PROTEIN) TrackingMsg.LOG_DETAIL_PROTEIN else TrackingMsg.LOG_DETAIL_FIBRE, gramText(highlight.grams, t))

/** Grams as the rows say them: whole above ten, else to a tenth (`3.6`). */
private fun gramText(grams: Double, t: Strings): String =
    formatAmount(if (grams >= 10) grams.roundToInt().toDouble() else (grams * 10).roundToInt() / 10.0, t.locale)

/** What is picked, summed, and the button that logs it at the time shown. */
@Composable
private fun Footer(state: LogFoodState, onLog: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val line = MaterialTheme.appColors.barLine
    val enabled = state.picks.isNotEmpty() && !state.busy
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainer)
            .drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t(TrackingMsg.LOG_PICKED_KCAL, state.pickedKcal), style = text(15, FontWeight.Bold))
            val names = state.pickedNames
            Text(
                if (names.isEmpty()) t(TrackingMsg.LOG_PICK_HINT) else names.joinToString(", "),
                style = text(12), color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        // The app's primary button (its colours, disabled look and press feedback come from the theme), 48 high as the design has it.
        PrimaryButton(onLog, Modifier.heightIn(min = 48.dp), enabled) {
            Text(t(TrackingMsg.LOG_AT, state.time), style = text(15, FontWeight.SemiBold), maxLines = 1)
        }
    }
}

/** The name of the combo the picked foods are saved as. */
@Composable
internal fun ComboNameDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val t = LocalStrings.current
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(TrackingMsg.LOG_COMBO_TITLE)) },
        text = { AppTextField(name, { name = it }, label = { Text(t(CommonMsg.NAME)) }, singleLine = true, keyboardOptions = Typing.Sentence, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name) }) { Text(t(CommonMsg.SAVE)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}
