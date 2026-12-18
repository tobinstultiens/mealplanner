package dev.tobins.mealplanner.app.ingredients

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.PillChip
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.BackButton
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.forestOutline
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.reasonOf
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.ui.unbrokenParts
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.first

/*
 * The scan in the shop (issue 709), as the board "Alternatives" of `docs/design/compare-products/Scan.dc.html` draws it: the
 * diary's camera first ([ScanCameraScreen]), then the scanned product on a forest card with its calories, protein and fibre per
 * 100 g, "To the shopping list" and "Save to my foods"; the word the products like it were found by, with "Change"; the
 * comparison's sorts; and the stores' products of the word in two cards, those that beat the scanned one on the sort with
 * how much more or less each has, and those that do not. What it asks and shows is [ScanAlternativesState]'s; a product's
 * sheet, its verdicts and saving are the comparison's ([ProductSheet]), and "To the shopping list" is [use], as where the
 * comparison is opened from.
 */

/**
 * The scan over the Shopping tab: the camera until a barcode is read or typed, then "Alternatives". Back closes a product's
 * sheet first, then the word's field, then the screen; closing the camera closes the screen. [use] is "To the shopping
 * list", on the scanned product and on a product's sheet. [start] is where it opens, for a test or a picture.
 */
@Composable
internal fun ScanAlternativesScreen(
    api: ApiClient,
    onBack: () -> Unit,
    use: CompareUse,
    start: ScanAlternativesState.Place? = null,
    scanner: BarcodeScanner? = rememberBarcodeScanner(),
) {
    val t = LocalStrings.current
    val latest = rememberUpdatedState(t)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val server = remember(api) { api.scanServer() }
    fun newState(place: ScanAlternativesState.Place) =
        ScanAlternativesState(server, scope, { latest.value }, { snackbar.showSnackbar(it) }, place)
    val state = rememberSaveable(server, saver = ScanAlternativesState.saver(::newState)) { newState(start ?: ScanAlternativesState.Place()) }
    // On opening, and after a re-created activity: the barcode and the word are asked again (the server has them stored).
    LaunchedEffect(state) { state.ask() }
    KeyboardMakesRoom()
    BackHandler(enabled = true) { if (!state.back()) onBack() }

    state.camera?.let { camera ->
        ScanCameraScreen(
            camera, scanner,
            title = t(IngredientsMsg.SCAN_CAMERA_TITLE),
            snackbar = snackbar,
            onClose = onBack,
            onBack = onBack,
            onRead = state::scanned,
            onTyped = state::typedBarcode,
        )
        return
    }

    Scaffold(
        Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp, end = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Text(t(IngredientsMsg.SCAN_ALTERNATIVES), Modifier.weight(1f).padding(start = 2.dp), style = text(22, FontWeight.Bold).copy(letterSpacing = (-0.55).sp))
            }
            RestoreScroll(state)
            Column(
                Modifier.weight(1f).verticalScroll(state.scroll).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ScannedCard(state, use)
                if (state.scan is Load.Ready) {
                    WordRow(state)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CompareSort.entries.forEach { sort -> PillChip(t(sort.label), on = state.compare.sort == sort, onClick = { state.compare.sortBy(sort) }) }
                    }
                    Alternatives(state)
                }
            }
        }
    }
    if (state.compare.sheet is CompareSheet.Product) state.compare.openRow?.let { row -> ProductSheet(state.compare, row, use) }
}

/** How many frames the list is given to be drawn after the last answer. */
private const val LAYOUT_FRAMES = 10

/**
 * Puts the list back where it was scrolled to before a re-created activity. The list is short while the barcode and the
 * stores are asked again, and a scroll state cuts a position past its end back to the top: the position waits until everything
 * has answered, so that the list is long enough and no row comes in above the one it was at.
 */
@Composable
private fun RestoreScroll(state: ScanAlternativesState) {
    LaunchedEffect(state) {
        if (state.scrollToRestore == null) return@LaunchedEffect
        snapshotFlow { state.answered }.first { it }
        // The rows of the last answer are drawn a frame or two later; a list that stays short is shorter than it was.
        var frames = 0
        while (state.scrollToRestore.let { it != null && state.scroll.maxValue < it } && frames++ < LAYOUT_FRAMES) withFrameNanos { }
        state.restoreScroll()
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** A product's name as the stores write it, in Dutch and often long: whole, hyphenated at a Dutch syllable where a word does not fit. */
private fun TextStyle.dutchName() = copy(hyphens = Hyphens.Auto, localeList = LocaleList("nl"))

/**
 * The forest card on top: what the barcode is with its values per 100 g or ml, "To the shopping list" and "Save to my foods"
 * (or "In your foods"); while it is looked up, that; a barcode nobody knows, that, and what is asked of the person; a lookup
 * that failed, why, with "Try again".
 */
@Composable
private fun ScannedCard(state: ScanAlternativesState, use: CompareUse) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    // The barcode as printed under the bars, held together: a line breaks before it or after it, never inside it.
    val barcode = state.barcode?.let(::groupedBarcode).orEmpty().replace(' ', '\u00A0')
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(app.forest).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val label = @Composable { Text(t(IngredientsMsg.SCAN_YOU_SCANNED), style = text(12, FontWeight.SemiBold), color = app.lime) }
        when (val scan = state.scan) {
            null, Load.Loading -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                label()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = app.onForest)
                    Text(t(IngredientsMsg.CAMERA_LOOKING, barcode), style = text(14), color = app.onForest)
                }
            }
            is Load.Failed -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                label()
                Text(t(IngredientsMsg.SCAN_FAILED, barcode, reasonOf(scan)), style = text(14).copy(lineHeight = 20.sp), color = app.onForest)
                ForestLink(t(IngredientsMsg.COMPARE_RETRY), state::retryScan)
            }
            is Load.Ready -> {
                val product = state.scanned
                if (product == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        label()
                        Text(t(IngredientsMsg.SCAN_UNKNOWN, barcode), style = text(16, FontWeight.Bold).copy(lineHeight = 20.sp), color = app.onForest)
                        Text(t(IngredientsMsg.SCAN_WHAT_IS_IT), style = text(13).copy(lineHeight = 19.sp), color = app.mutedOnForest)
                    }
                    state.scanNotes.forEach { note -> ScanNote(note, state::retryScan) }
                } else {
                    ScannedProduct(state, product, use)
                }
            }
        }
    }
}

/** The scanned product on the forest card: name, pack and price, store, its three values, and its two buttons. */
@Composable
private fun ScannedProduct(state: ScanAlternativesState, product: ComparedProduct, use: CompareUse) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(t(IngredientsMsg.SCAN_YOU_SCANNED), style = text(12, FontWeight.SemiBold), color = app.lime)
            Text(product.name, style = text(16, FontWeight.Bold).copy(lineHeight = 20.sp).dutchName(), color = app.onForest)
            packAndPrice(product, t).takeIf { it.isNotEmpty() }?.let { Text(it, style = text(12), color = app.mutedOnForest) }
        }
        product.store?.let { store ->
            Text(
                store.shortName(),
                Modifier.clip(RoundedCornerShape(8.dp)).background(app.onForest.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 4.dp),
                style = text(12, FontWeight.Bold), color = app.onForest, maxLines = 1,
            )
        }
    }
    val values = state.scannedValues
    if (values == null) {
        Text(t(IngredientsMsg.COMPARE_NO_VALUES), style = text(14), color = app.onForest)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigValue(Modifier.weight(1f), values.kcal.roundToLong().toString(), t(IngredientsMsg.COMPARE_KCAL))
            BigValue(Modifier.weight(1f), values.proteinG?.let { formatGrams(it, t.locale) }, t(IngredientsMsg.COMPARE_PROTEIN))
            BigValue(Modifier.weight(1f), values.fibreG?.let { formatGrams(it, t.locale) }, t(IngredientsMsg.COMPARE_FIBRE))
        }
        // Under "Best mix" the scanned product's own score, which the rows' differences are counted from (issue 734).
        Text(
            listOfNotNull(
                t(if (product.perMl) IngredientsMsg.COMPARE_PER_100_ML else IngredientsMsg.COMPARE_PER_100_G).lowercase(),
                scoreText(product, state.compare.sort, t)?.lowercase(),
            ).joinToString(PARTS) { it.replace(' ', '\u00A0') },
            style = text(12), color = app.mutedOnForest,
        )
    }
    val compare = state.compare
    val shape = RoundedCornerShape(12.dp)
    SideBySideOrStacked {
        ForestButton(t(use.label), filled = true, enabled = compare.saving == null) { use.use(product, compare.foodOf(product)) }
        when {
            compare.foodOf(product) != null -> Box(
                Modifier.heightIn(min = 44.dp).clip(shape).background(app.onForest.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(t(IngredientsMsg.COMPARE_IN_YOUR_FOODS), style = text(13, FontWeight.Bold), color = app.onForest, textAlign = TextAlign.Center) }
            compare.canSave(product) -> ForestButton(t(IngredientsMsg.COMPARE_SAVE_TO_FOODS), filled = false, enabled = compare.saving == null) { compare.save(product) }
        }
    }
}

/** One of the scanned product's values: the number large (a dash where the label does not give it), what it is under it. */
@Composable
private fun BigValue(modifier: Modifier, shown: String?, label: String) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Column(modifier.clearAndSetSemantics { contentDescription = shown?.let { "$it $label" } ?: t(IngredientsMsg.COMPARE_NOT_KNOWN, label) }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(shown ?: "–", style = text(20, FontWeight.ExtraBold).copy(letterSpacing = (-0.4).sp), color = app.onForest, maxLines = 1)
        Text(label, style = text(12), color = app.mutedOnForest, maxLines = 1)
    }
}

/**
 * The card's buttons: side by side in halves as the design draws them, or under each other at full width where a button's
 * words would not keep to one line in a half (a narrow phone, a large font, the Dutch words), so that no word is broken.
 */
@Composable
private fun SideBySideOrStacked(content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val half = (width - gap) / 2
        val beside = measurables.size == 2 && measurables.all { it.maxIntrinsicWidth(Int.MAX_VALUE) <= half }
        if (beside) {
            // Both as tall as the taller one.
            val height = measurables.maxOf { it.minIntrinsicHeight(half) }
            val placeables = measurables.map { it.measure(Constraints.fixed(half, height)) }
            layout(width, height) {
                placeables.forEachIndexed { index, placeable -> placeable.placeRelative(index * (half + gap), 0) }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
            val height = placeables.sumOf { it.height } + gap * (placeables.size - 1).coerceAtLeast(0)
            layout(width, height) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + gap
                }
            }
        }
    }
}

/** A button of the forest card: [filled] in lime with the forest's colour, else outlined in the panel's text colour. */
@Composable
private fun ForestButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val app = MaterialTheme.appColors
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.heightIn(min = 44.dp).clip(shape)
            .then(if (filled) Modifier.background(app.lime) else Modifier.forestOutline(shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.6f)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = text(13, FontWeight.Bold), color = if (filled) app.forest else app.onForest, textAlign = TextAlign.Center)
    }
}

/** A word in lime on the forest card, for its own action ("Try again"). */
@Composable
private fun ForestLink(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(label, style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.lime) }
}

/** What the scan says of a store that did not answer it, for a barcode nobody knew: it may be that store's; with "Try again". */
@Composable
private fun ScanNote(note: StoreNote, onRetry: () -> Unit) {
    val t = LocalStrings.current
    val name = note.store.shortName()
    val sentence = when {
        note is StoreNote.Old && note.problem == StoreSearchProblem.TOO_MANY_SEARCHES -> t(IngredientsMsg.SCAN_STORE_BUSY, name)
        else -> t(IngredientsMsg.COMPARE_STORE_NO_ANSWER, name)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(sentence, Modifier.weight(1f), style = text(13).copy(lineHeight = 18.sp), color = MaterialTheme.appColors.onForest)
        ForestLink(t(IngredientsMsg.COMPARE_RETRY), onRetry)
    }
}

/**
 * "Products like it: <word>" with "Change"; while it is changed, and for a barcode nobody knows, the field to type the word,
 * which asks the stores when the search key is pressed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordRow(state: ScanAlternativesState) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val compare = state.compare
    if (state.wordFieldOpen) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = remember { FocusRequester() }
        AppTextField(
            compare.typed, state::typeWord,
            description = t(IngredientsMsg.SCAN_LIKE_IT),
            placeholder = { Text(t(IngredientsMsg.COMPARE_SEARCH_EXAMPLE)) },
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                state.searchWord()
                keyboard?.hide()
            }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        return
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).hairlineShadow(shape).clip(shape).background(colors.surfaceContainer).padding(start = 14.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A flow, so that where the word does not fit beside its label it goes under it, whole.
        FlowRow(Modifier.weight(1f).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(t(IngredientsMsg.SCAN_LIKE_IT), style = text(13), color = colors.onSurfaceVariant)
            Text(compare.word, style = text(15, FontWeight.SemiBold))
        }
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = state::change)
                .semantics { contentDescription = t(IngredientsMsg.SCAN_CHANGE_NAMED, compare.word) }
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(t(IngredientsMsg.SCAN_CHANGE), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
    }
}

/**
 * The products like the scanned one: the card of those better on the sort, with what the stores have not given as they
 * should, and the card of the rest. Without values to hold them against (a barcode nobody knows, a product without its
 * label), one card in the sort's order, as the comparison lists them.
 */
@Composable
private fun Alternatives(state: ScanAlternativesState) {
    val t = LocalStrings.current
    val compare = state.compare
    if (compare.word.isEmpty()) return
    val notes = compare.storeNotes
    val asking = notes.any { it is StoreNote.Asking }
    val groups = state.groups
    val open = { row: CompareRow -> compare.open(row.product.key) }
    if (groups == null) {
        val rows = state.rows
        val title = if (rows.isEmpty()) t(IngredientsMsg.COMPARE_NOTHING_YET) else t.plural(IngredientsPlural.COMPARE_PRODUCTS, rows.size, t(compare.orderLine))
        GroupCard(title, strong = true) {
            Notes(state, notes)
            if (state.nothingFound) Quiet(t(IngredientsMsg.COMPARE_NOTHING_FOUND, compare.word))
            Rows(state, rows, withDifferences = false, open)
        }
        return
    }
    val better = groups.better
    GroupCard(if (better.isEmpty()) t(IngredientsMsg.SCAN_BETTER) else t(state.betterLine, better.size), strong = true) {
        Notes(state, notes)
        when {
            state.nothingFound -> Quiet(t(IngredientsMsg.COMPARE_NOTHING_FOUND, compare.word))
            better.isEmpty() && !asking -> Quiet(t(IngredientsMsg.SCAN_NONE_BETTER))
        }
        Rows(state, better, withDifferences = true, open)
    }
    if (groups.rest.isNotEmpty() || better.isNotEmpty()) {
        GroupCard(t(if (groups.rest.isEmpty()) IngredientsMsg.SCAN_ALL_BETTER else IngredientsMsg.SCAN_NO_BETTER), strong = false) {
            val firstDisliked = groups.rest.indexOfFirst { it.product.disliked }
            groups.rest.forEachIndexed { index, row -> RestRow(state, row, heading = index == firstDisliked) { open(row) } }
        }
    }
}

/** A card of the list with its heading: [strong] in green and bold, as the better ones' is; else muted. */
@Composable
private fun GroupCard(title: String, strong: Boolean, content: @Composable () -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    title, Modifier.semantics { heading() },
                    style = text(13, if (strong) FontWeight.Bold else FontWeight.SemiBold),
                    color = if (strong) MaterialTheme.appColors.greenText else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

/** A sentence in the list, under a line, where a product would be: nothing found, nothing better. */
@Composable
private fun Quiet(sentence: String) {
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Text(sentence, Modifier.padding(vertical = 14.dp), style = text(14).copy(lineHeight = 20.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What the stores have not given as they should for the word, as the comparison says it, each under a line. */
@Composable
private fun Notes(state: ScanAlternativesState, notes: List<StoreNote>) {
    notes.forEach { note ->
        HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
        NoteLine(note, onRetry = { state.compare.retry(note.store) })
    }
}

/** The rows of a card in the design's form for the better ones: each value with what it is and, [withDifferences], how it differs from yours. */
@Composable
private fun Rows(state: ScanAlternativesState, rows: List<CompareRow>, withDifferences: Boolean, open: (CompareRow) -> Unit) {
    val firstDisliked = rows.indexOfFirst { it.product.disliked }
    rows.forEachIndexed { index, row ->
        ValuesRow(state, row, withDifferences, heading = index == firstDisliked) { open(row) }
    }
}

/** The line under a product's name: pack and price, the account's verdict on it, and "In your foods" where it is one. */
private fun subLine(state: ScanAlternativesState, product: ComparedProduct, t: Strings): String = listOfNotNull(
    packAndPrice(product, t).takeIf { it.isNotEmpty() },
    verdictMark(product, t)?.replace(' ', ' '),
    t(IngredientsMsg.COMPARE_IN_YOUR_FOODS).takeIf { state.compare.foodOf(product) != null },
).joinToString(PARTS)

/** "You did not like these" over the first product the account said "Not again" of, as the comparison has it. */
@Composable
private fun DislikedHeading() {
    Text(
        LocalStrings.current(IngredientsMsg.COMPARE_DISLIKED), Modifier.padding(top = 2.dp).semantics { heading() },
        style = text(12, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A product better than yours: its name, pack and price, and store; under "Best mix" its score and, [withDifferences], how much
 * higher it is than yours; then its calories, protein and fibre, each with what it is and, [withDifferences], how much more or
 * less it has than yours, green and heavier where that is better. Tapped, its sheet.
 */
@Composable
private fun ValuesRow(state: ScanAlternativesState, row: CompareRow, withDifferences: Boolean, heading: Boolean, onOpen: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val product = row.product
    val differences = if (withDifferences) state.differences(row) else null
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Column(
        Modifier.fillMaxWidth().alpha(if (product.disliked) DISLIKED_ALPHA else 1f).clickable(role = Role.Button, onClick = onOpen).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (heading) DislikedHeading()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(product.name, style = text(15, FontWeight.SemiBold).copy(lineHeight = 19.sp).dutchName())
                subLine(state, product, t).takeIf { it.isNotEmpty() }?.let { Text(it, style = text(12), color = colors.onSurfaceVariant) }
                Promotion(product, 12)
                scoreText(product, state.compare.sort, t)?.let { score -> ScoreLine(score, if (withDifferences) state.scoreDifference(row) else null) }
            }
            StoreTag(product.store?.shortName().orEmpty())
        }
        val values = row.values
        if (values == null) {
            Text(t(IngredientsMsg.COMPARE_NO_VALUES), style = text(13), color = colors.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cell = Modifier.weight(1f)
                DifferenceCell(cell, values.kcal.roundToLong().toString(), t(IngredientsMsg.COMPARE_KCAL), differences?.get(0), whole = true)
                DifferenceCell(cell, values.proteinG?.let { formatGrams(it, t.locale) }, t(IngredientsMsg.COMPARE_PROTEIN), differences?.get(1), whole = false)
                DifferenceCell(cell, values.fibreG?.let { formatGrams(it, t.locale) }, t(IngredientsMsg.COMPARE_FIBRE), differences?.get(2), whole = false)
            }
        }
    }
}

/** `Score 9.6`, and how it differs from yours (`· 7.8 more`), that part green and heavier where it is better. */
@Composable
private fun ScoreLine(score: String, difference: Difference?) {
    val t = LocalStrings.current
    val better = difference?.better == true
    val said = difference?.let { differenceText(it, whole = false, t, grams = false) }
    Text(
        buildAnnotatedString {
            append(score.replace(' ', '\u00A0'))
            if (said != null) {
                append(PARTS)
                withStyle(SpanStyle(color = if (better) MaterialTheme.appColors.greenText else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (better) FontWeight.Bold else FontWeight.Medium)) {
                    append(said.replace(' ', '\u00A0'))
                }
            }
        },
        style = text(12, FontWeight.SemiBold),
    )
}

/** How a value differs from yours, in words: "91 less", "5.9 g more" ("2.5 more" for a score, not [grams]), "the same", "not known". */
private fun differenceText(difference: Difference, whole: Boolean, t: Strings, grams: Boolean = true): String {
    val amount = difference.amount?.let {
        when {
            whole -> it.roundToLong().toString()
            grams -> formatGrams(it, t.locale)
            else -> formatScore(it, t.locale)
        }
    }.orEmpty()
    return when (difference.change) {
        ValueChange.MORE -> t(IngredientsMsg.SCAN_MORE, amount)
        ValueChange.LESS -> t(IngredientsMsg.SCAN_LESS, amount)
        ValueChange.SAME -> t(IngredientsMsg.SCAN_SAME)
        ValueChange.NOT_KNOWN -> t(IngredientsMsg.SCAN_NOT_KNOWN)
    }
}

/** One value of a row: the number (a dash where the label does not give it), what it is, and how it differs from yours. */
@Composable
private fun DifferenceCell(modifier: Modifier, shown: String?, label: String, difference: Difference?, whole: Boolean) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val said = difference?.let { differenceText(it, whole, t) }
    val value = shown?.let { "$it $label" } ?: t(IngredientsMsg.COMPARE_NOT_KNOWN, label)
    Column(modifier.clearAndSetSemantics { contentDescription = listOfNotNull(value, said).joinToString(", ") }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(shown ?: "–", style = text(16, FontWeight.Bold), maxLines = 1)
        Text(label, style = text(12), color = muted, maxLines = 1)
        if (said != null) {
            val better = difference?.better == true
            Text(said, style = text(12, if (better) FontWeight.Bold else FontWeight.Medium), color = if (better) MaterialTheme.appColors.greenText else muted)
        }
    }
}

/** A product no better than yours, in one line as the design has it: under "Best mix" its score, its values and price (and per kg or litre), and its store. Tapped, its sheet. */
@Composable
private fun RestRow(state: ScanAlternativesState, row: CompareRow, heading: Boolean, onOpen: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val product = row.product
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Column(
        Modifier.fillMaxWidth().alpha(if (product.disliked) DISLIKED_ALPHA else 1f).clickable(role = Role.Button, onClick = onOpen).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (heading) DislikedHeading()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(product.name, style = text(14, FontWeight.SemiBold).copy(lineHeight = 18.sp).dutchName(), color = colors.onSurface)
                val line = listOfNotNull(
                    scoreText(product, state.compare.sort, t)?.replace(' ', '\u00A0'),
                    // Each value kept with its unit ("1 g fibre"), as the score and the price per kg are.
                    row.values?.let { unbrokenParts(macros(it, t)).replace(" · ", PARTS) } ?: t(IngredientsMsg.COMPARE_NO_VALUES),
                    product.priceEur?.let { formatEuro(it, t.locale) },
                    unitPriceText(product, t)?.replace(' ', '\u00A0'),
                    verdictMark(product, t),
                    t(IngredientsMsg.COMPARE_IN_YOUR_FOODS).takeIf { state.compare.foodOf(product) != null },
                ).joinToString(PARTS)
                Text(line, style = text(12), color = colors.onSurfaceVariant)
            }
            StoreTag(product.store?.shortName().orEmpty())
        }
    }
}
