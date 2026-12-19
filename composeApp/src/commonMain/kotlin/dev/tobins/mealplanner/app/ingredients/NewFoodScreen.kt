package dev.tobins.mealplanner.app.ingredients

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ConfirmAnswer
import dev.tobins.mealplanner.app.ui.ConfirmDialog
import dev.tobins.mealplanner.app.ui.ConfirmQuestion
import dev.tobins.mealplanner.app.ui.Outline
import dev.tobins.mealplanner.app.recipes.Segments
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.UnsavedChangesGuard
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.inlineMarkdown
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.tableOutline
import dev.tobins.mealplanner.nutrition.LabelNutrient
import dev.tobins.mealplanner.nutrition.LabelReading

/**
 * The form of a food the app does not know (issue 469), drawn as `docs/design/redesign/Label.dc.html` has it: the source
 * (a barcode, a photo of the label or typing), the name, six values per 100 g or 100 ml, one portion with what it counts, and "Save only" and
 * "Save and log". [onSaved] gets the food as saved and whether it is to be logged, for which the caller asks the amount
 * (issue 525); both buttons can be pressed as soon as the food can be saved, with a name and the kcal. [onCancel]
 * leaves, after asking when something was typed. A new food starts as [source] says, with [name] typed in.
 *
 * Only the energy is needed; a value left empty is unknown, not zero. A value a source could not read has the outline of
 * "check this" until it is typed over. A barcode is looked up at AH, then at Open Food Facts, and fills the form, with the
 * weight of one piece under the portion where the store counts the pack's pieces (issue 755); one neither knows leads on
 * to the label. Where there is a [scanner] (the Android app on a phone with a camera) the barcode can be scanned;
 * elsewhere it is typed. Where there is a [photos] reader (the same) the table on the pack can be photographed and is read on
 * the phone (issue 470); the browser has no photo, so its source control has two entries.
 *
 * With [edit] the form changes that food of the account instead (issue 501): the same fields and layout, filled in with the
 * food's name, values and portion, without the source control and its panel (the values are already there), titled "Edit
 * food" and with one button, "Save changes", which calls [onSaved] with false. A portion after the first is kept as it is.
 *
 * [scanned] is what a scan started on the screen before came to (Log food's "Scan", issue 521): the form takes it once, as it
 * takes a scan of its own, so that a barcode read there leads where one read here does.
 *
 * Saving a new food with a barcode that a scan finds another of the account's foods by asks first (issue 621): "Move
 * barcode" saves as the button pressed would have, "Open that food" leaves the form unsaved and hands that food to [onOpenFood] (which opens its edit form),
 * and "Keep editing" goes back to the form.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewFoodScreen(
    api: ApiClient,
    source: FoodSource,
    onSaved: (Ingredient, Boolean) -> Unit,
    onCancel: () -> Unit,
    name: String = "",
    edit: Ingredient? = null,
    catalogue: List<Ingredient> = emptyList(),
    scanner: BarcodeScanner? = rememberBarcodeScanner(),
    photos: LabelPhotoReader? = rememberLabelPhotoReader(),
    scanned: ScanResult? = null,
    onOpenFood: (Ingredient) -> Unit = {},
) {
    val t = LocalStrings.current
    val latest = rememberUpdatedState(t)
    val latestSaved by rememberUpdatedState(onSaved)
    val latestOpen by rememberUpdatedState(onOpenFood)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val server = remember(api) { api.newFoodServer() }
    // What it loads, sends and shows while that runs or fails is the state's; the composable draws it.
    fun newState(place: NewFoodState.Place) = NewFoodState(server, scope, { latest.value }, catalogue, { made, log -> latestSaved(made, log) }, { snackbar.showSnackbar(it) }, place, { latestOpen(it) })
    val state = rememberSaveable(server, saver = NewFoodState.saver(::newState)) { newState(edit?.let { NewFoodState.start(it, t.locale) } ?: NewFoodState.start(source, name)) }
    // Why the last scan gave no barcode, or the last photo no reading, said in the panel until the next lookup, scan or photo.
    var scanProblem by remember { mutableStateOf<ScanResult?>(null) }
    // The scan of the screen before, taken once: not again when the phone is turned, as the form keeps its lookup itself.
    var tookScan by rememberSaveable { mutableStateOf(false) }
    var photoProblem by remember { mutableStateOf<PhotoResult?>(null) }
    val leave = UnsavedChangesGuard(state.unsaved && !state.saving, onCancel)
    KeyboardMakesRoom()

    fun take(result: ScanResult, opening: Boolean = false) {
        if (result is ScanResult.Read) {
            scanProblem = null
            if (opening) state.startWith(result.digits) else state.lookUp(result.digits)
        } else {
            scanProblem = result
        }
    }
    DisposableEffect(scanner) {
        scanner?.onResult = ::take
        onDispose { scanner?.onResult = null }
    }
    LaunchedEffect(scanned) {
        if (scanned != null && !tookScan) {
            tookScan = true
            take(scanned, opening = true)
        }
    }
    DisposableEffect(photos) {
        photos?.onResult = { result ->
            photoProblem = result.takeIf { it == PhotoResult.Refused || it == PhotoResult.Unavailable }
            state.photoResult(result)
        }
        onDispose { photos?.onResult = null }
    }
    // The refusal is no longer true once the camera has been allowed (in the settings, then back to the form).
    val cameraAllowed = scanner?.cameraAllowed == true
    LaunchedEffect(cameraAllowed) { if (cameraAllowed && scanProblem == ScanResult.Refused) scanProblem = null }
    val photoAllowed = photos?.cameraAllowed == true
    LaunchedEffect(photoAllowed) { if (photoAllowed && photoProblem == PhotoResult.Refused) photoProblem = null }

    Scaffold(
        Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = { Footer(state) },
    ) { padding ->
        // After a reading the form shows its top, the source control and the panel with the result: the camera's return left it scrolled.
        val scroll = rememberScrollState()
        LaunchedEffect(state.labelPhoto) { if (state.labelPhoto != LabelPhoto.Idle) scroll.scrollTo(0) }
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            Header(edit != null, onBack = leave)
            Column(
                Modifier.weight(1f).verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (edit == null) Sources(state, photos = photos != null)
                if (edit == null) when (state.source) {
                    FoodSource.BARCODE -> BarcodePanel(state, scanner, scanProblem, photos != null, onScan = { scanProblem = null; scanner?.scan() }, onOpenSettings = scanner?.let { it::openSettings })
                    FoodSource.PHOTO -> PhotoPanel(state, photoProblem, onTake = { photoProblem = null; photos?.photograph() }, onOpenSettings = photos?.let { it::openSettings })
                    FoodSource.TYPED -> TypedPanel(state)
                }
                // The barcode field is hidden on the other tabs, but its text still goes with the food: its fault is said where the person is.
                if (edit == null && state.source != FoodSource.BARCODE && state.barcodeBad) {
                    Text(LocalStrings.current(IngredientsMsg.NEW_FOOD_BARCODE_BAD), style = text(13), color = MaterialTheme.colorScheme.error)
                }
                NameField(state)
                Values(state)
                PortionCard(state)
            }
        }
    }
    state.barcodeTaken?.let { asked ->
        val t = LocalStrings.current
        ConfirmDialog(
            t(IngredientsMsg.NEW_FOOD_BARCODE_TAKEN_TITLE), t(IngredientsMsg.NEW_FOOD_BARCODE_TAKEN_TEXT, asked.name),
            t(CommonMsg.KEEP_EDITING), t(IngredientsMsg.NEW_FOOD_MOVE_BARCODE),
            onKeep = state::keepEditing, onAction = state::moveBarcode,
            other = ConfirmAnswer(t(IngredientsMsg.NEW_FOOD_OPEN_TAKEN), state::openTaken),
        )
    }
}

/** The question about a barcode another food has, without its window, which the screenshot test draws (see `Shot`). */
@Composable
internal fun BarcodeTakenQuestion(name: String) {
    val t = LocalStrings.current
    ConfirmQuestion(
        t(IngredientsMsg.NEW_FOOD_BARCODE_TAKEN_TITLE), t(IngredientsMsg.NEW_FOOD_BARCODE_TAKEN_TEXT, name),
        t(CommonMsg.KEEP_EDITING), t(IngredientsMsg.NEW_FOOD_MOVE_BARCODE), {}, {},
        other = ConfirmAnswer(t(IngredientsMsg.NEW_FOOD_OPEN_TAKEN)) {},
    )
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The way back and the title. */
@Composable
private fun Header(editing: Boolean, onBack: () -> Unit) {
    val t = LocalStrings.current
    // The arrow sits 10 closer to the edge than the 16 of the rest, so that its drawing, not its touch area, is in line with it.
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = t(CommonMsg.BACK) },
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.ChevronLeft, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) }
        Text(t(if (editing) IngredientsMsg.EDIT_FOOD else IngredientsMsg.NEW_FOOD), style = text(24, FontWeight.Bold))
    }
}

/**
 * The segmented control of the sources, no photo where [photos] is false. It is the recipes tab's [Segments] with fitted labels,
 * so that a long word ("Streepjescode" at a large font, issue 616) gets the room it needs from the shorter labels.
 */
@Composable
private fun Sources(state: NewFoodState, photos: Boolean) {
    val t = LocalStrings.current
    val parts = FoodSource.entries.filter { it != FoodSource.PHOTO || photos }.map { source ->
        source to t(
            when (source) {
                FoodSource.BARCODE -> IngredientsMsg.NEW_FOOD_BARCODE
                FoodSource.PHOTO -> IngredientsMsg.NEW_FOOD_PHOTO
                FoodSource.TYPED -> IngredientsMsg.NEW_FOOD_TYPED
            },
        )
    }
    Segments(parts, state.source, { state.choose(it) }, textStyle = text(14, FontWeight.SemiBold), fitLabels = true)
}

/** The dark panel of a source: [content] in a column on the forest colour. */
@Composable
private fun ForestPanel(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.appColors.forest).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** The small capitals over a forest panel, in the accent colour. */
@Composable
private fun PanelLabel(text: String) {
    Text(
        text.uppercase(), style = text(12, FontWeight.Bold).copy(letterSpacing = 0.04.em), color = MaterialTheme.appColors.lime,
    )
}

@Composable
private fun PanelText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = text(13).copy(lineHeight = 19.sp), color = MaterialTheme.appColors.mutedOnForest)
}

/** A text button in the accent colour, for a panel's own action. */
@Composable
private fun PanelLink(label: String, onClick: () -> Unit) {
    TextButton(onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.appColors.lime)) { Text(label, style = text(14, FontWeight.SemiBold)) }
}

/**
 * What the barcode is and what its lookup found. Before one is asked, the barcode is typed or scanned and looked up; once it
 * is answered the panel says where the values came from, or that neither source knows it and the label is what is left.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BarcodePanel(state: NewFoodState, scanner: BarcodeScanner?, scanProblem: ScanResult?, photos: Boolean, onScan: () -> Unit, onOpenSettings: (() -> Unit)?) {
    val t = LocalStrings.current
    val onForest = MaterialTheme.appColors.onForest
    ForestPanel {
        val lookup = state.lookup
        if (lookup is BarcodeLookup.Answered) {
            AnsweredBarcode(state, lookup.answer, photos)
            return@ForestPanel
        }
        PanelLabel(t(IngredientsMsg.NEW_FOOD_BARCODE))
        PanelText(t(IngredientsMsg.NEW_FOOD_BARCODE_HINT))
        val busy = lookup == BarcodeLookup.Busy
        AppTextField(
            state.barcode, state::typeBarcode,
            enabled = !busy,
            placeholder = { Text(t(IngredientsMsg.NEW_FOOD_BARCODE_FIELD)) },
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { state.lookUp() }),
            description = t(IngredientsMsg.NEW_FOOD_BARCODE_FIELD),
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton({ state.lookUp() }, enabled = !busy) { Text(t(IngredientsMsg.LOOKUP), style = text(15, FontWeight.SemiBold)) }
            if (scanner != null) SecondaryButton(onScan, enabled = !busy) { Text(t(IngredientsMsg.SCAN), style = text(15, FontWeight.SemiBold)) }
        }
        when (scanProblem) {
            ScanResult.Refused -> {
                PanelText(t(IngredientsMsg.SCAN_REFUSED))
                onOpenSettings?.let { PanelLink(t(IngredientsMsg.SCAN_SETTINGS), it) }
            }
            ScanResult.Unavailable -> PanelText(t(IngredientsMsg.SCAN_UNAVAILABLE))
            is ScanResult.Read, null -> Unit
        }
        when (lookup) {
            BarcodeLookup.Busy -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = onForest)
                Text(t(IngredientsMsg.LOOKUP_BUSY), style = text(13), color = onForest)
            }
            BarcodeLookup.NotABarcode -> Text(t(IngredientsMsg.NEW_FOOD_BARCODE_BAD), style = text(13), color = onForest)
            is BarcodeLookup.Failed -> Text(failureSentence(lookup.failed, IngredientsMsg.LOOKUP_FAILED), style = text(13), color = onForest)
            BarcodeLookup.Idle -> if (state.barcodeBad) Text(t(IngredientsMsg.NEW_FOOD_BARCODE_BAD), style = text(13), color = onForest)
            is BarcodeLookup.Answered -> Unit
        }
    }
}

/**
 * The photo of the label. Before one is taken the panel says what to photograph and has the button; while it is read, that
 * it is; once read, the values it found as a table, how many, and "Another photo"; when nothing could be read, that.
 */
@Composable
private fun PhotoPanel(state: NewFoodState, problem: PhotoResult?, onTake: () -> Unit, onOpenSettings: (() -> Unit)?) {
    val t = LocalStrings.current
    val photo = state.labelPhoto
    ForestPanel {
        if (photo is LabelPhoto.Read && !photo.nothing) {
            ReadFromPhoto(state, photo.reading)
            PanelLink(t(IngredientsMsg.NEW_FOOD_PHOTO_AGAIN), onTake)
            return@ForestPanel
        }
        PanelLabel(t(if (photo is LabelPhoto.Read) IngredientsMsg.NEW_FOOD_PHOTO_NOTHING else IngredientsMsg.NEW_FOOD_PHOTO))
        PanelText(
            t(
                when (photo) {
                    is LabelPhoto.Read -> IngredientsMsg.NEW_FOOD_PHOTO_NOTHING_HINT
                    LabelPhoto.Failed -> IngredientsMsg.NEW_FOOD_PHOTO_FAILED
                    else -> IngredientsMsg.NEW_FOOD_PHOTO_HINT
                },
            ),
        )
        val reading = photo == LabelPhoto.Reading
        SecondaryButton(onTake, enabled = !reading) {
            Text(t(if (photo is LabelPhoto.Read || photo == LabelPhoto.Failed) IngredientsMsg.NEW_FOOD_PHOTO_AGAIN else IngredientsMsg.NEW_FOOD_PHOTO_TAKE), style = text(15, FontWeight.SemiBold))
        }
        when (problem) {
            PhotoResult.Refused -> {
                PanelText(t(IngredientsMsg.PHOTO_REFUSED))
                onOpenSettings?.let { PanelLink(t(IngredientsMsg.SCAN_SETTINGS), it) }
            }
            PhotoResult.Unavailable -> PanelText(t(IngredientsMsg.PHOTO_UNAVAILABLE))
            else -> Unit
        }
        if (reading) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.appColors.onForest)
                Text(t(IngredientsMsg.NEW_FOOD_PHOTO_READING), style = text(13), color = MaterialTheme.appColors.onForest)
            }
        }
    }
}

/** What a photo gave, as the design has it: how many values, the table of them on the surface colour, and the small print. */
@Composable
private fun ReadFromPhoto(state: NewFoodState, reading: LabelReading) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        PanelLabel(t(IngredientsMsg.NEW_FOOD_PHOTO_READ))
        Text(t(IngredientsMsg.NEW_FOOD_PHOTO_COUNT, reading.values.size.toString()), style = text(12), color = app.mutedOnForest)
    }
    val rows = LabelNutrient.entries.filter { it in reading.values }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val on = MaterialTheme.colorScheme.onSurface
        Text(
            t(IngredientsMsg.NEW_FOOD_PHOTO_TABLE, "100 ${state.unit}"),
            Modifier.fillMaxWidth().drawBehind { drawLine(on, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2.dp.toPx()) },
            style = text(13, FontWeight.Bold).copy(lineHeight = 25.sp), color = on,
        )
        rows.forEachIndexed { index, nutrient ->
            val last = index == rows.lastIndex
            Row(
                Modifier.fillMaxWidth().then(if (last) Modifier else Modifier.drawBehind { drawLine(app.tableLine, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx()) }),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(t(nutrient.labelValue.msg), style = text(13).copy(lineHeight = 25.sp), color = on)
                Text(readText(nutrient, reading, t), style = text(13).copy(lineHeight = 25.sp), color = on)
            }
        }
    }
    PanelText(t(IngredientsMsg.NEW_FOOD_PHOTO_PRIVACY))
}

/** A value as the table of a photo's reading shows it: the energy with its kilojoules when the table gave them. */
private fun readText(nutrient: LabelNutrient, reading: LabelReading, t: Strings): String {
    val amount = formatLabelValue(reading.values.getValue(nutrient).amount, t.locale)
    val kilojoules = reading.kilojoules
    return when {
        nutrient != LabelNutrient.ENERGY -> "$amount g"
        kilojoules != null -> "${formatLabelValue(kilojoules, t.locale)} kJ / $amount kcal"
        else -> "$amount kcal"
    }
}

/** A barcode the sources answered: where it was found with its digits and what the values are, or that neither knows it. */
@Composable
private fun AnsweredBarcode(state: NewFoodState, answer: ProductLookup, photos: Boolean) {
    val t = LocalStrings.current
    val found = state.foundAt
    PanelLabel(if (found != null) t(IngredientsMsg.NEW_FOOD_FOUND_AT, found) else t(IngredientsMsg.NEW_FOOD_NOT_FOUND))
    Text(groupedBarcode(state.barcode), style = text(20, FontWeight.Bold).copy(letterSpacing = (-0.025).em), color = MaterialTheme.appColors.onForest)
    val notes = when {
        answer.product == null -> listOf(t(IngredientsMsg.NEW_FOOD_UNKNOWN_BARCODE)) + answer.problems.map { problemText(it, t) }
        else -> listOf(t(if (fromOpenFoodFacts(answer.product?.source)) IngredientsMsg.NEW_FOOD_FROM_OFF else IngredientsMsg.NEW_FOOD_FROM_PAGE)) + lookupNotes(answer, t, withUnread = false)
    }
    notes.forEach { PanelText(it) }
    if (fromOpenFoodFacts(answer.product?.source)) {
        val link = SpanStyle(color = MaterialTheme.appColors.lime, textDecoration = TextDecoration.Underline)
        Text(
            inlineMarkdown(t(IngredientsMsg.OFF_LICENCE, "[openfoodfacts.org]($OPEN_FOOD_FACTS_URL)"), link),
            style = text(12), color = MaterialTheme.appColors.mutedOnForest,
        )
    }
    if (state.offersLabel) {
        SecondaryButton({ state.toLabel(photo = photos) }) {
            Text(t(if (photos) IngredientsMsg.NEW_FOOD_TO_PHOTO else IngredientsMsg.NEW_FOOD_TO_LABEL), style = text(15, FontWeight.SemiBold))
        }
    }
    PanelLink(t(IngredientsMsg.NEW_FOOD_OTHER_BARCODE), state::forgetBarcode)
}

/** An EAN-13 as it is printed under the bars, `8 712345 678906`; any other length as the digits are. */
internal fun groupedBarcode(digits: String): String {
    val code = digits.filterNot { it == ' ' }
    return if (code.length == 13) "${code[0]} ${code.substring(1, 7)} ${code.substring(7)}" else code
}

/** What typing the label asks of the person, on a white card. */
@Composable
private fun TypedPanel(state: NewFoodState) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Text(
            t(IngredientsMsg.NEW_FOOD_TYPED_HINT, "100 ${state.unit}"), Modifier.padding(16.dp),
            style = text(13).copy(lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FieldLabel(label: String) {
    Text(label, style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The name, with its label above it as the design has it. A name that is missing or taken has the error outline all round
 * and its reason under it.
 */
@Composable
private fun NameField(state: NewFoodState) {
    val t = LocalStrings.current
    val problem = when {
        state.nameTaken -> t(IngredientsMsg.NEW_FOOD_NAME_TAKEN)
        state.edited && state.nameNeeded -> t(IngredientsMsg.PRODUCT_NAME_NEEDED)
        else -> null
    }
    val shape = MaterialTheme.shapes.small
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(t(IngredientsMsg.NEW_FOOD_NAME_HINT))
        Box(
            Modifier.fillMaxWidth().height(48.dp).hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                .tableOutline(shape, if (problem != null) Outline.ERROR else Outline.NONE).padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                state.draft.name, state::setName,
                Modifier.fillMaxWidth().semantics { contentDescription = t(IngredientsMsg.NEW_FOOD_NAME_HINT) },
                enabled = !state.saving,
                textStyle = text(16).copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                singleLine = true,
                keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Next),
            )
        }
        problem?.let { Text(it, style = text(12), color = MaterialTheme.colorScheme.error) }
    }
}

/** The text of a value's box. */
private fun valueLabel(value: LabelValue, t: Strings): String = if (value == LabelValue.ENERGY) "kcal" else t(
    when (value) {
                LabelValue.PROTEIN -> IngredientsMsg.NEW_FOOD_PROTEIN
        LabelValue.FIBRE -> IngredientsMsg.NEW_FOOD_FIBRE
        LabelValue.CARBS -> IngredientsMsg.NEW_FOOD_CARBS
        LabelValue.SUGARS -> IngredientsMsg.NEW_FOOD_SUGAR
        else -> IngredientsMsg.NEW_FOOD_FAT
    },
)

/**
 * The values per 100 g or 100 ml in a grid of three, and under them what needs the person: the values to check, then what
 * keeps saving off. Where a source did not say whether the values are per 100 g or per 100 ml the person chooses.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Values(state: NewFoodState) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val basis = state.draft.basisNeeded
        if (basis) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                FieldLabel(t(IngredientsMsg.NEW_FOOD_PER, ""))
                FilterChip(selected = false, onClick = { state.chooseBasis(ml = false) }, label = { Text("100 g") }, enabled = !state.saving)
                FilterChip(selected = false, onClick = { state.chooseBasis(ml = true) }, label = { Text("100 ml") }, enabled = !state.saving)
            }
            Text(t(IngredientsMsg.PRODUCT_BASIS_NEEDED), style = text(12), color = MaterialTheme.colorScheme.error)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FieldLabel(t(IngredientsMsg.NEW_FOOD_PER, "100 ${state.unit}"))
                TextButton({ state.chooseBasis(ml = !state.draft.perMl) }, enabled = !state.saving) {
                    Text(t(if (state.draft.perMl) IngredientsMsg.NEW_FOOD_PER_G else IngredientsMsg.NEW_FOOD_PER_ML), style = text(13, FontWeight.SemiBold))
                }
            }
        }
        FORM_VALUES.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { value ->
                    val problem = if (state.edited) state.valueProblem(value) else null
                    ValueBox(
                        valueLabel(value, t), state.draft.value(value), { state.setValue(value, it) },
                        // The kcal are all a food needs (issue 525): its key is "Done" and closes the keyboard; the others go on to the next.
                        done = value == LabelValue.ENERGY,
                        outline = when {
                            problem != null -> Outline.ERROR
                            value in state.toCheck -> Outline.CHECK
                            else -> Outline.TABLE
                        },
                        enabled = !state.saving,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
        if (state.toCheck.isNotEmpty()) {
            val names = FORM_VALUES.filter { it in state.toCheck }.joinToString(", ") { it.lowerName(t) }
            Text(t(IngredientsMsg.NEW_FOOD_CHECK, names), style = text(12).copy(lineHeight = 17.sp), color = app.offer)
        }
        if (state.edited) {
            FORM_VALUES.forEach { value ->
                state.valueProblem(value)?.let { problem ->
                    val said = numberProblemText(problem, t(IngredientsMsg.PRODUCT_NEEDS_ENERGY), t)
                    Text(if (problem == NumberProblem.NEEDED) said else "${valueLabel(value, t)}: $said", style = text(12), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** One value: its label over its number, in a box with the outline of [outline]; with [done] the keyboard's key is "Done", which closes it. */
@Composable
private fun ValueBox(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    done: Boolean,
    outline: Outline,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).tableOutline(shape, outline).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = text(12, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().heightIn(min = 28.dp).semantics { contentDescription = label },
            enabled = enabled,
            textStyle = text(18, FontWeight.Bold).copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Decimal, imeAction = if (done) ImeAction.Done else ImeAction.Next),
            keyboardActions = if (done) KeyboardActions(onDone = { focus.clearFocus(); keyboard?.hide() }) else KeyboardActions.Default,
        )
    }
}

/**
 * The portion's name and size on the quiet fill, under them the weight of one piece where a lookup offered one (issue 755),
 * and under those what one portion counts.
 */
@Composable
private fun PortionCard(state: NewFoodState) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val row = state.portion
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FieldLabel(t(IngredientsMsg.NEW_FOOD_PORTION))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PortionField(row.name, state::setPortionName, t(IngredientsMsg.NEW_FOOD_PORTION_NAME), t(IngredientsMsg.NEW_FOOD_PORTION_NAME_HINT), !state.saving, Modifier.weight(1f), decimal = false, weight = FontWeight.Normal)
                Text("=", style = text(15), color = colors.onSurfaceVariant)
                PortionField(row.size, state::setPortionSize, t(IngredientsMsg.NEW_FOOD_PORTION_SIZE, state.portionUnit), state.portionUnit, !state.saving, Modifier.width(84.dp), decimal = true, weight = FontWeight.Bold)
                Text(state.portionUnit, style = text(15), color = colors.onSurfaceVariant)
            }
            if (state.edited) {
                state.portionNameProblem?.let { Text(portionNameText(it, row.name, t), style = text(12), color = colors.error) }
                state.portionSizeProblem?.let {
                    Text(numberProblemText(it, t(IngredientsMsg.PORTION_SIZE_NEEDED, state.portionUnit), t), style = text(12), color = colors.error)
                }
            }
            state.piece?.let { PieceLine(it, state) }
            HorizontalDivider(color = MaterialTheme.appColors.divider)
            Counted(state)
        }
    }
}

/**
 * The weight of one piece as the portion's line has its size: "piece = 29 g", the word being the unit's, which is not
 * typed. Emptied, the food is saved without it; what is wrong with the weight is said under it.
 */
@Composable
private fun PieceLine(piece: PieceRow, state: NewFoodState) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t(IngredientsMsg.PORTION_PIECE), Modifier.weight(1f).padding(horizontal = 12.dp), style = text(16))
        Text("=", style = text(15), color = colors.onSurfaceVariant)
        PortionField(piece.size, state::setPieceSize, t(IngredientsMsg.PIECE_WEIGHT, "g"), "g", !state.saving, Modifier.width(84.dp), decimal = true, weight = FontWeight.Bold)
        Text("g", style = text(15), color = colors.onSurfaceVariant)
        BarAction(AppIcons.Close, t(IngredientsMsg.REMOVE_PIECE), state::removePiece, enabled = !state.saving)
    }
    // Never "needed": an empty weight is no piece.
    state.pieceSizeProblem?.let { Text(numberProblemText(it, "", t), style = text(12), color = colors.error) }
}

private fun portionNameText(problem: PortionNameProblem, name: String, t: Strings): String = when (problem) {
    PortionNameProblem.NEEDED -> t(IngredientsMsg.PORTION_NAME_NEEDED)
    PortionNameProblem.TAKEN -> t(IngredientsMsg.PORTION_NAME_TAKEN)
    PortionNameProblem.IS_UNIT -> t(IngredientsMsg.PORTION_NAME_IS_UNIT, name.trim())
    PortionNameProblem.BAD_CHARACTER -> t(IngredientsMsg.PORTION_NAME_BAD)
}

@Composable
private fun PortionField(
    value: String,
    onChange: (String) -> Unit,
    description: String,
    hint: String,
    enabled: Boolean,
    modifier: Modifier,
    decimal: Boolean,
    weight: FontWeight,
) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.appColors.quietFill).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().semantics { contentDescription = description },
            enabled = enabled,
            textStyle = text(16, weight).copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
            keyboardOptions = (if (decimal) Typing.Plain.copy(keyboardType = KeyboardType.Decimal) else Typing.Sentence).copy(imeAction = ImeAction.Next),
            decorationBox = { field ->
                // What the field is for, faint, while it is empty.
                if (value.isEmpty()) Text(hint, style = text(16, weight), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                field()
            },
        )
    }
}

/** What one portion counts, with a dash for what is unknown. */
@Composable
private fun Counted(state: NewFoodState) {
    val t = LocalStrings.current
    val counted = state.perPortion
    fun whole(n: Long?) = n?.toString() ?: DASH
    fun tenth(n: Double?) = n?.let { formatLabelValue(it, t.locale) } ?: DASH
    val big: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em)) { append("${whole(counted.kcal)} kcal") }
        append(" ${t(IngredientsMsg.NEW_FOOD_PER_PORTION)}")
    }
    Column {
        Text(big, style = text(14).copy(lineHeight = 28.sp))
        Text(
            t(IngredientsMsg.NEW_FOOD_PORTION_FIGURES, whole(counted.proteinG), whole(counted.carbsG), tenth(counted.fatG), tenth(counted.fibreG)),
            style = text(14).copy(lineHeight = 21.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val DASH = "–"

/** "Save only" and "Save and log", or for a saved food "Save changes", on the surface with a hairline above. */
@Composable
private fun Footer(state: NewFoodState) {
    val t = LocalStrings.current
    val line = MaterialTheme.appColors.barLine
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.editing != null) {
            PrimaryButton({ state.save(log = false) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = state.canSave) {
                Text(t(IngredientsMsg.EDIT_FOOD_SAVE), style = text(15, FontWeight.SemiBold))
            }
            return@Row
        }
        // Half the width each with the amount sheet's narrower padding (issue 525), so that neither word of "Save only" or
        // "Alleen opslaan" is broken on the narrowest phone at twice the font, as it was at a third of the width; both the same height.
        val padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton({ state.save(log = false) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), enabled = state.canSave, contentPadding = padding) {
                Text(t(IngredientsMsg.NEW_FOOD_SAVE_ONLY), style = text(15, FontWeight.SemiBold), textAlign = TextAlign.Center)
            }
            PrimaryButton({ state.save(log = true) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), enabled = state.canSave, contentPadding = padding) {
                Text(t(IngredientsMsg.NEW_FOOD_SAVE_AND_LOG), style = text(15, FontWeight.SemiBold), textAlign = TextAlign.Center)
            }
        }
    }
}
