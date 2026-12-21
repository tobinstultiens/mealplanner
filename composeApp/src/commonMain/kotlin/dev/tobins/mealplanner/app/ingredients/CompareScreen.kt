package dev.tobins.mealplanner.app.ingredients

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.PillChip
import dev.tobins.mealplanner.app.recipes.Segments
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.BackButton
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.formatGrams
import dev.tobins.mealplanner.app.ui.formatMillilitres
import dev.tobins.mealplanner.app.ui.instantLabel
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.reasonOf
import dev.tobins.mealplanner.app.ui.shortName
import kotlin.math.roundToLong

/*
 * The comparison of the stores' products of a word (issue 680), as `docs/design/compare-products/Main.dc.html` draws it: the
 * search, a switch per store, per 100 g or per piece where it is offered, the sorts, the list with each product's calories,
 * protein and fibre and a bar each, the bar at the bottom that puts the ticked ones side by side, and a product's sheet with
 * the account's verdict on it (issue 681). What it asks and shows is [CompareState]'s. Opened from a recipe's search (issue
 * 682) or a row of the shopping list (issue 683), a product's sheet has a main button that hands the product to where it was
 * opened from ([CompareUse]): "Use in the recipe", "To the shopping list". The comparison knows nothing more of either.
 * The scan in the shop (issue 709, `ScanAlternativesScreen.kt`) draws its products' sheets, store notes and tags with the
 * same parts as this screen.
 */

/**
 * The main button of a product's sheet, by where the comparison was opened from: its [label], in the texts of the feature
 * that opened it, and what a press does ([use]: the product, and the account's food it already is, if it is one:
 * [CompareState.foodOf]). [countedOnly]: offered only for a product that can be counted as a food ([CompareState.counted]),
 * as a recipe needs.
 */
internal class CompareUse(
    val label: Msg,
    val countedOnly: Boolean,
    val use: (product: ComparedProduct, savedFood: Long?) -> Unit,
)

/**
 * The comparison over the screen it was opened from; back closes an open sheet first, then the screen. [start] is where it
 * opens: the word already asked, from a recipe's search, a row of the shopping list, or for a test or a picture. With [use]
 * (opened from a recipe or a row), a product's sheet has that main button ([CompareUse]).
 */
@Composable
internal fun CompareScreen(
    api: ApiClient,
    onBack: () -> Unit,
    start: CompareState.Place? = null,
    use: CompareUse? = null,
) {
    val t = LocalStrings.current
    val latest = rememberUpdatedState(t)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val server = remember(api) { api.compareServer() }
    fun newState(place: CompareState.Place) = CompareState(server, scope, { latest.value }, { snackbar.showSnackbar(it) }, place)
    val state = rememberSaveable(server, saver = CompareState.saver(::newState)) { newState(start ?: CompareState.Place()) }
    // On opening, and after a re-created activity: the word's products are asked again (the server has them stored).
    LaunchedEffect(state) { state.ask() }
    KeyboardMakesRoom()
    // A sheet that is open but not drawn yet (re-created screen, stores not answered) is still closed first by back.
    BackHandler(enabled = true) { if (state.sheet != null) state.closeSheet() else onBack() }

    Scaffold(
        Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = { Footer(state) },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp, end = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Text(t(IngredientsMsg.COMPARE_TITLE), Modifier.weight(1f).padding(start = 2.dp), style = text(24, FontWeight.Bold).copy(letterSpacing = (-0.6).sp))
            }
            Controls(state)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                ProductList(state)
            }
        }
    }
    when (state.sheet) {
        CompareSheet.SideBySide -> if (state.canCompare) SideBySideSheet(state)
        is CompareSheet.Product -> state.openRow?.let { row -> ProductSheet(state, row, use) }
        null -> Unit
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The search, the stores with per 100 g or per piece beside them, the sorts, and what the list holds in what order. */
@Composable
private fun Controls(state: CompareState) {
    val t = LocalStrings.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // A word is asked when the search key is pressed, not as it is typed: each new word makes the server ask the stores.
        AppTextField(
            state.typed, state::type,
            description = t(IngredientsMsg.COMPARE_SEARCH_FIELD),
            placeholder = { Text(t(IngredientsMsg.COMPARE_SEARCH_EXAMPLE)) },
            singleLine = true,
            keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                state.search()
                keyboard?.hide()
            }),
            modifier = Modifier.fillMaxWidth(),
        )
        StoresAndMeasure(state)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CompareSort.entries.forEach { sort -> PillChip(t(sort.label), on = state.sort == sort, onClick = { state.sortBy(sort) }) }
        }
        val count = state.rows.size
        Text(
            if (count == 0) t(IngredientsMsg.COMPARE_NOTHING_YET) else t.plural(IngredientsPlural.COMPARE_PRODUCTS, count, t(state.orderLine)),
            style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A chip for each store, and where per piece is offered the choice of per 100 g or per piece beside them; where that choice
 * does not keep its words on one line there (a narrow phone, a large font), it goes on a line of its own under them.
 */
@Composable
private fun StoresAndMeasure(state: CompareState) {
    val t = LocalStrings.current
    val offered = state.pieceOffered
    val hundred = t(if (state.allPerMl) IngredientsMsg.COMPARE_PER_100_ML else IngredientsMsg.COMPARE_PER_100_G)
    Layout(
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                comparedStores.forEach { store -> PillChip(store.shortName(), on = store in state.stores, onClick = { state.toggle(store) }) }
            }
            if (offered) {
                Segments(
                    listOf(false to hundred, true to t(IngredientsMsg.COMPARE_PER_PIECE)), state.perPieceShown, state::showPerPiece,
                    textStyle = text(13, FontWeight.Bold), role = Role.RadioButton,
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val stores = measurables[0].measure(loose)
        val measure = measurables.getOrNull(1)
        if (measure == null) return@Layout layout(constraints.maxWidth, stores.height) { stores.placeRelative(0, 0) }
        val gap = 8.dp.roundToPx()
        val left = constraints.maxWidth - stores.width - gap
        val beside = left > 0 && measure.maxIntrinsicWidth(Int.MAX_VALUE) <= left
        val width = if (beside) left else constraints.maxWidth
        val choice = measure.measure(Constraints.fixedWidth(width))
        if (beside) {
            val height = maxOf(stores.height, choice.height)
            layout(constraints.maxWidth, height) {
                stores.placeRelative(0, (height - stores.height) / 2)
                choice.placeRelative(constraints.maxWidth - choice.width, (height - choice.height) / 2)
            }
        } else {
            layout(constraints.maxWidth, stores.height + gap + choice.height) {
                stores.placeRelative(0, 0)
                choice.placeRelative(0, stores.height + gap)
            }
        }
    }
}

/** The card of the list: what a store has not given as it should, what there is when there is nothing, and the products. */
@Composable
private fun ProductList(state: CompareState) {
    val t = LocalStrings.current
    val rows = state.rows
    val notes = state.storeNotes
    val empty = when {
        state.word.isEmpty() -> t(IngredientsMsg.COMPARE_START)
        state.stores.isEmpty() -> t(IngredientsMsg.COMPARE_STORES_OFF)
        state.nothingFound -> t(IngredientsMsg.COMPARE_NOTHING_FOUND, state.word)
        else -> null
    }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 4.dp)) {
            notes.forEachIndexed { index, note ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                NoteLine(note, onRetry = { state.retry(note.store) })
            }
            empty?.let {
                if (notes.isNotEmpty()) HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                Text(it, Modifier.padding(horizontal = 4.dp, vertical = 14.dp), style = text(13).copy(lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val bests = bests(rows)
            val tops = Tops(rows)
            val firstDisliked = rows.indexOfFirst { it.product.disliked }
            val firstApart = rows.indexOfFirst { it.apart && !it.product.disliked }
            rows.forEachIndexed { index, row ->
                ProductRow(
                    row, bests, tops,
                    divider = index > 0 || notes.isNotEmpty() || empty != null,
                    heading = when (index) {
                        firstDisliked -> IngredientsMsg.COMPARE_DISLIKED
                        firstApart -> IngredientsMsg.COMPARE_NOT_NAMED
                        else -> null
                    },
                    ticked = row.product.key in state.ticked,
                    saved = state.foodOf(row.product) != null,
                    noPiece = state.perPieceShown && !row.perPiece && row.values != null,
                    score = scoreText(row.product, state.sort, t),
                    onOpen = { state.open(row.product.key) },
                    onTick = { state.tick(row.product.key) },
                )
            }
        }
    }
}

/** What the list says of a store: still being asked, not reached, or giving an older list; with "Try again" where it has none to show. */
@Composable
internal fun NoteLine(note: StoreNote, onRetry: () -> Unit) {
    val t = LocalStrings.current
    val name = note.store.shortName()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (sentence, retry) = when (note) {
        is StoreNote.Asking -> t(IngredientsMsg.COMPARE_ASKING, name) to false
        is StoreNote.Failed -> t(IngredientsMsg.COMPARE_STORE_FAILED, name, reasonOf(note.failed)) to true
        is StoreNote.Old -> {
            val busy = note.problem == StoreSearchProblem.TOO_MANY_SEARCHES
            val since = note.since?.let { runCatching { instantLabel(it, t) }.getOrDefault(it) }
            when {
                since == null && busy -> t(IngredientsMsg.COMPARE_STORE_BUSY, name) to true
                since == null -> t(IngredientsMsg.COMPARE_STORE_NO_ANSWER, name) to true
                busy -> t(IngredientsMsg.COMPARE_STORE_OLD_BUSY, name, since) to false
                else -> t(IngredientsMsg.COMPARE_STORE_OLD, name, since) to false
            }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (note is StoreNote.Asking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(sentence, Modifier.weight(1f), style = text(13).copy(lineHeight = 18.sp), color = if (retry) MaterialTheme.colorScheme.error else muted)
        if (retry) TextButton(onClick = onRetry) { Text(t(IngredientsMsg.COMPARE_RETRY), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
    }
}

/** The largest calories, protein and fibre the rows show, which a full bar stands for. */
private class Tops(rows: List<CompareRow>) {
    val kcal = rows.mapNotNull { it.values?.kcal }.maxOrNull() ?: 0.0
    val protein = rows.mapNotNull { it.values?.proteinG }.maxOrNull() ?: 0.0
    val fibre = rows.mapNotNull { it.values?.fibreG }.maxOrNull() ?: 0.0
}

/** The pack as the row and the sheet say it: so many pieces of a weight where both are known, else as the store writes it. */
private fun packText(product: ComparedProduct, t: Strings): String? {
    val pieces = product.pieces
    val piece = product.piece?.grams?.let { formatGrams(it, t.locale) } ?: product.piece?.ml?.let { formatMillilitres(it, t.locale) }
    return if (pieces != null && piece != null) t.plural(IngredientsPlural.COMPARE_PIECES_OF, pieces, piece) else product.packSize
}

/** Between the parts of a line ("6 pieces of 40 g · €2.49 · €10.38 per kg"): a line breaks after the dot, never before it. */
internal const val PARTS = "\u00A0· "

/** The store's promotion text of a product on offer, as the store gives it, on its own line under the pack and price; nothing without one. */
@Composable
internal fun Promotion(product: ComparedProduct, size: Int) {
    val promotion = product.promotion?.trim()?.takeIf { it.isNotEmpty() } ?: return
    Text(promotion, style = text(size), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The pack, its price and what that is per kg or litre (issue 734; the pack's price alone when its size is not known). The
 * pack ("4 pieces of 40 g") may break between its words at a large font, so that none of them is cut.
 */
internal fun packAndPrice(product: ComparedProduct, t: Strings): String =
    listOfNotNull(packText(product, t), product.priceEur?.let { formatEuro(it, t.locale) }, unitPriceText(product, t)).joinToString(PARTS)

/** `€4.98 per kg`, `€1.89 per litre`: what the pack's price is per kg or litre; null when the pack's size or price is not known. */
internal fun unitPriceText(product: ComparedProduct, t: Strings): String? = product.unitPrice?.let {
    t(if (it.perLitre) IngredientsMsg.COMPARE_PRICE_PER_LITRE else IngredientsMsg.COMPARE_PRICE_PER_KG, formatEuro(it.eur, t.locale))
}

/** A score as the rows show it, always to one decimal: `9.6`, `7.0` (`9,6` with a decimal comma). */
internal fun formatScore(score: Double, locale: FormatLocale): String {
    val tenths = (score * 10).roundToLong()
    return "${tenths / 10}${locale.decimalSeparator}${tenths % 10}"
}

/** `Score 9.6` of [product] under "Best mix" (issue 734), so that the order can be followed; null in another sort or without a score. */
internal fun scoreText(product: ComparedProduct, sort: CompareSort, t: Strings): String? =
    productScoreText(product, t).takeIf { sort == CompareSort.MIX }

/** `Score 9.6` of [product] whatever the order is (the sheet shows it so); null without a score. */
internal fun productScoreText(product: ComparedProduct, t: Strings): String? =
    product.shownScore?.let { t(IngredientsMsg.COMPARE_SCORE, formatScore(it, t.locale)) }

/** What the row says of the account's verdict, kept on one line: "You liked it" for "Good", "Not again" for that; nothing for "Fine" or none. */
internal fun verdictMark(product: ComparedProduct, t: Strings): String? = when (product.verdict) {
    ProductVerdict.GOOD -> t(IngredientsMsg.COMPARE_LIKED)
    ProductVerdict.NOT_AGAIN -> t(IngredientsMsg.COMPARE_VERDICT_NOT_AGAIN)
    ProductVerdict.FINE, null -> null
}

/**
 * One product: its place, name, pack and price (and per kg or litre), under "Best mix" its score, its store, then its calories, protein and fibre with a bar each and the plus
 * that ticks it. The best of each in the list is green and heavier, and says so to a screen reader. A product the account said
 * "Not again" of is dimmed, says so, and the first of them carries the heading "You did not like these" ([heading]); the first
 * whose name lacks a word of the search carries "Names without all your words" in the same way (issue 776).
 */
@Composable
private fun ProductRow(
    row: CompareRow, bests: Bests, tops: Tops, divider: Boolean, heading: Msg?, ticked: Boolean, saved: Boolean, noPiece: Boolean,
    score: String?, onOpen: () -> Unit, onTick: () -> Unit,
) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val product = row.product
    val store = product.store?.shortName().orEmpty()
    if (divider) HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Column(
        Modifier.fillMaxWidth().alpha(if (product.disliked) DISLIKED_ALPHA else 1f).padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (heading != null) {
            Text(
                t(heading), Modifier.padding(start = 2.dp, top = 2.dp, end = 2.dp).semantics { heading() },
                style = text(12, FontWeight.SemiBold), color = colors.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Rank(row.rank)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(product.name, style = text(15, FontWeight.SemiBold).copy(hyphens = Hyphens.Auto, localeList = LocaleList("nl")))
                val sub = listOfNotNull(
                    packAndPrice(product, t).takeIf { it.isNotEmpty() }, verdictMark(product, t)?.replace(' ', '\u00A0'), t(IngredientsMsg.COMPARE_IN_YOUR_FOODS).takeIf { saved },
                ).joinToString(PARTS)
                if (sub.isNotEmpty()) Text(sub, style = text(12), color = colors.onSurfaceVariant)
                Promotion(product, 12)
                if (noPiece) {
                    val hundred = t(if (product.perMl) IngredientsMsg.COMPARE_PER_100_ML else IngredientsMsg.COMPARE_PER_100_G)
                    Text(t(IngredientsMsg.COMPARE_NO_PIECE, hundred), style = text(12), color = colors.onSurfaceVariant)
                }
                if (score != null) Text(score, style = text(12, FontWeight.SemiBold))
            }
            StoreTag(store)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val values = row.values
            if (values == null) {
                Text(t(IngredientsMsg.COMPARE_NO_VALUES), Modifier.weight(1f).padding(horizontal = 2.dp), style = text(13), color = colors.onSurfaceVariant)
            } else {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val cell = Modifier.weight(1f)
                    Value(cell, values.kcal.roundToLong().toString(), values.kcal, tops.kcal, bests.kcal(row), t(IngredientsMsg.COMPARE_KCAL))
                    Value(cell, values.proteinG?.let { formatGrams(it, t.locale) }, values.proteinG, tops.protein, bests.protein(row), t(IngredientsMsg.COMPARE_PROTEIN))
                    Value(cell, values.fibreG?.let { formatGrams(it, t.locale) }, values.fibreG, tops.fibre, bests.fibre(row), t(IngredientsMsg.COMPARE_FIBRE))
                }
            }
            TickButton(ticked, t(IngredientsMsg.COMPARE_TICK, product.name, store), onTick)
        }
    }
}

/** How much of its colour a product the account said "Not again" of keeps, as the design dims it. */
internal const val DISLIKED_ALPHA = 0.62f

/** The product's place in the list, the first filled; a dash for one that is not ranked. */
@Composable
private fun Rank(rank: Int?) {
    val colors = MaterialTheme.colorScheme
    val first = rank == 1
    Box(
        // A circle that grows into a pill with the font size, so a large font's number is not cut.
        Modifier.defaultMinSize(26.dp, 26.dp).clip(RoundedCornerShape(50)).background(if (first) colors.primary else MaterialTheme.appColors.quietFill)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(rank?.toString() ?: "–", style = text(13, FontWeight.Bold), color = if (first) colors.onPrimary else colors.onSurface, maxLines = 1)
    }
}

/** The store's short name in a tag. */
@Composable
internal fun StoreTag(store: String) {
    Text(
        store,
        Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.appColors.quietFill).padding(horizontal = 8.dp, vertical = 3.dp),
        style = text(12, FontWeight.Bold),
        maxLines = 1,
    )
}

/**
 * One value of a row: the number ([shown], a dash where the label does not give it), a bar as long as its share of the
 * largest the list shows ([top]), and what it is. The [best] of the list is green and heavier.
 */
@Composable
private fun Value(modifier: Modifier, shown: String?, number: Double?, top: Double, best: Boolean, label: String) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    val said = when {
        shown == null -> t(IngredientsMsg.COMPARE_NOT_KNOWN, label)
        best -> t(IngredientsMsg.COMPARE_BEST_IN_LIST, "$shown $label")
        else -> "$shown $label"
    }
    Column(modifier.clearAndSetSemantics { contentDescription = said }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            shown ?: "–",
            style = text(15, if (best) FontWeight.ExtraBold else FontWeight.SemiBold),
            color = if (best) colors.greenText else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        val share = if (number == null || top <= 0) 0f else (number / top).toFloat().coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(colors.track)) {
            if (share > 0f) {
                Box(Modifier.fillMaxWidth(share).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (best) MaterialTheme.colorScheme.primary else colors.targetLine))
            }
        }
        Text(label, style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** The plus that ticks a product for the side-by-side table, a check on green while it is ticked. */
@Composable
private fun TickButton(ticked: Boolean, description: String, onTick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
            .background(if (ticked) colors.primary else MaterialTheme.appColors.quietFill)
            .toggleable(ticked, role = Role.Checkbox, onValueChange = { onTick() })
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (ticked) AppIcons.Check else AppIcons.Add, contentDescription = null, Modifier.size(20.dp), tint = if (ticked) colors.onPrimary else colors.onSurface)
    }
}

/**
 * The bar at the bottom: "Compare 2 side by side" once two or three are ticked, else what the plus and the green are for, in
 * two short sentences with the plus drawn in the line as the rows have it, so that at twice the font the bar keeps to about a
 * tenth of a phone's height and the list has the rest (issue 757). A screen reader, which does not see the plus, hears the
 * hint in full.
 */
@Composable
private fun Footer(state: CompareState) {
    val t = LocalStrings.current
    val line = MaterialTheme.appColors.barLine
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding()
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.canCompare) {
            PrimaryButton(state::openSideBySide, Modifier.weight(1f).heightIn(min = 52.dp)) {
                Text(t(IngredientsMsg.COMPARE_COMPARE_SIDE_BY_SIDE, state.tickedRows.size), style = text(15, FontWeight.Bold))
            }
        } else {
            TickHint(Modifier.weight(1f))
        }
    }
}

/** "Compare 2 or 3 with [+]. Green is the best.", the plus a small one of the rows' that grows with the font. */
@Composable
private fun TickHint(modifier: Modifier) {
    val t = LocalStrings.current
    val said = t(IngredientsMsg.COMPARE_TICK_HINT)
    val (before, after) = t(IngredientsMsg.COMPARE_TICK_HINT_SHORT, PLUS_MARK).split(PLUS_MARK, limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    val shown = buildAnnotatedString {
        append(before)
        appendInlineContent(PLUS_MARK, "+")
        append(after)
    }
    val plus = InlineTextContent(Placeholder(1.5.em, 1.2.em, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 1.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.appColors.quietFill), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Add, contentDescription = null, Modifier.fillMaxSize(0.75f), tint = MaterialTheme.colorScheme.onSurface)
        }
    }
    Text(
        shown,
        // The description is what a screen reader says in place of the shown words.
        modifier.semantics { contentDescription = said },
        style = text(13),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        inlineContent = mapOf(PLUS_MARK to plus),
    )
}

/** Where the plus goes in the hint's text, and its key among the text's inline parts. */
private const val PLUS_MARK = "\uE000"

/** A sheet over the app with the scrim behind it: a tap on the scrim, back and [onClose] close it. */
@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Overlay { SheetBody(title, onClose, content) }
}

@Composable
private fun BoxScope.SheetBody(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BackHandler(enabled = true, onBack = onClose)
    Box(
        Modifier.matchParentSize().background(colors.scrim.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .clearAndSetSemantics {},
    )
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).statusBarsPadding().fillMaxWidth().clip(shape).background(colors.surfaceContainer)
            .semantics { paneTitle = title }
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** "Close" as the design draws it: a green word, 44 high. */
@Composable
private fun CloseWord(onClose: () -> Unit) {
    val t = LocalStrings.current
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClose).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(t(CommonMsg.CLOSE), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
}

/** What one row's values are per. */
private fun measureOf(row: CompareRow): Msg = when {
    row.perPiece -> IngredientsMsg.COMPARE_PER_PIECE
    row.product.perMl -> IngredientsMsg.COMPARE_PER_100_ML
    else -> IngredientsMsg.COMPARE_PER_100_G
}

/** What a measure is called in the sheets' headings, in lower case: "per 100 g", "per 100 ml" or "per piece". */
private fun measureWord(row: CompareRow, t: Strings): String = t(measureOf(row)).lowercase()

/**
 * The ticked products side by side: calories, protein, fibre, carbs and fat in the list's measure, the pack's price and the
 * protein one euro buys, the best of each on soft green and heavier; "Open" under each opens its sheet.
 */
@Composable
private fun SideBySideSheet(state: CompareState) {
    val t = LocalStrings.current
    val columns = state.tickedRows
    val table = sideBySide(columns)
    val measure = tableMeasure(columns)
    Sheet(t(IngredientsMsg.COMPARE_SIDE_BY_SIDE), state::closeSheet) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t(IngredientsMsg.COMPARE_SIDE_BY_SIDE), Modifier.weight(1f), style = text(19, FontWeight.Bold).copy(letterSpacing = (-0.3).sp))
            Text(t(measure).lowercase(), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
            CloseWord(state::closeSheet)
        }
        val labelStyle = text(12, FontWeight.SemiBold)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val names = columns.map { "${it.product.name} · ${it.product.store?.shortName().orEmpty()}" }
            val nameStyle = text(13, FontWeight.Bold)
            val openStyle = text(13, FontWeight.Bold)
            fun widthOf(word: String, style: TextStyle) = with(density) { measurer.measure(word, style).size.width.toDp() }
            // The largest size from 13 down to 10 sp at which every word of the names fits a column, so none is broken mid-word;
            // null when not even "Open" fits.
            fun nameSize(labelWidth: Dp): Int? {
                val column = (maxWidth - labelWidth - 4.dp * columns.size) / columns.size - 8.dp
                if (widthOf(t(IngredientsMsg.COMPARE_OPEN), openStyle) > column) return null
                return (13 downTo 10).firstOrNull { size ->
                    names.all { name -> name.split(' ').all { widthOf(it, nameStyle.copy(fontSize = size.sp)) <= column } }
                }
            }
            // The labels' column is as wide as its longest label, and at most a third of the table. Where a label's word or a
            // name's word does not fit beside it (a narrow phone, a large font), each label goes above its line instead.
            val labels = TableLine.entries.map { t(it.label) }
            val labelCap = maxWidth / 3
            val besideWidth = (labels.maxOf { widthOf(it, labelStyle) } + 16.dp).coerceAtMost(labelCap)
            val labelsFit = labels.all { label -> label.split(' ').all { widthOf(it, labelStyle) + 16.dp <= labelCap } }
            val besideSize = if (labelsFit) nameSize(besideWidth) else null
            val stacked = besideSize == null
            val labelWidth = if (stacked) 0.dp else besideWidth
            val size = besideSize ?: nameSize(0.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!stacked) Spacer(Modifier.width(labelWidth))
                    columns.forEachIndexed { index, column ->
                        Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 6.dp)) {
                            // Only a word wider than a column at 10 sp is broken, at a Dutch syllable: the stores name their products in Dutch.
                            val style = if (size != null) nameStyle.copy(fontSize = size.sp) else nameStyle.copy(fontSize = 10.sp, hyphens = Hyphens.Auto, localeList = LocaleList("nl"))
                            Text(names[index], style = style)
                            if (measureOf(column) != measure) {
                                Text(measureWord(column, t), style = text(11), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                table.forEach { line -> TableLineRow(line, columns, labelWidth, labelStyle, stacked) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!stacked) Spacer(Modifier.width(labelWidth))
                    columns.forEach { column -> OpenButton(t(IngredientsMsg.COMPARE_OPEN_NAMED, column.product.name)) { state.open(column.product.key) } }
                }
            }
        }
    }
}

/** "Open" under a column of the table: a quiet button as narrow as the column, named for a screen reader by its product. */
@Composable
private fun RowScope.OpenButton(description: String, onClick: () -> Unit) {
    val t = LocalStrings.current
    Box(
        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.appColors.quietFill)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }.padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(t(IngredientsMsg.COMPARE_OPEN), style = text(13, FontWeight.Bold), maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * One line of the side-by-side table: its label (beside or [labelAbove]), and a cell for each product, the best ones on soft
 * green and heavier. The pack's price has its price per kg or litre under it (issue 734), by which its best is chosen.
 */
@Composable
private fun TableLineRow(line: TableRow, columns: List<CompareRow>, labelWidth: Dp, labelStyle: TextStyle, labelAbove: Boolean) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    if (labelAbove) Text(t(line.line.label), Modifier.padding(start = 8.dp, top = 4.dp), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!labelAbove) {
            Box(Modifier.width(labelWidth).fillMaxHeight().heightIn(min = 36.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                Text(t(line.line.label), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        line.numbers.forEachIndexed { index, number ->
            val best = index in line.best
            val shown = number?.let { tableNumber(line.line, it, t) }
            val under = if (line.line == TableLine.PACK) unitPriceText(columns[index].product, t) else null
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (best) colors.softGreen else MaterialTheme.colorScheme.background)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) {
                        val said = listOfNotNull(shown, under).joinToString(", ")
                        contentDescription = when {
                            shown == null -> t(IngredientsMsg.COMPARE_NOT_KNOWN, t(line.line.label))
                            best -> t(IngredientsMsg.COMPARE_BEST_IN_LIST, said)
                            else -> said
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Column {
                    Text(
                        shown ?: "–",
                        style = text(14, if (best) FontWeight.ExtraBold else FontWeight.SemiBold),
                        color = if (best) colors.onSoftGreen else MaterialTheme.colorScheme.onSurface,
                    )
                    if (under != null) {
                        Text(
                            under, style = text(11, if (best) FontWeight.Bold else FontWeight.Normal),
                            color = if (best) colors.onSoftGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** A number of the side-by-side table as its line writes it. */
private fun tableNumber(line: TableLine, number: Double, t: Strings): String = when (line) {
    TableLine.KCAL -> number.roundToLong().toString()
    TableLine.PROTEIN, TableLine.FIBRE, TableLine.CARBS, TableLine.FAT -> formatGrams(number, t.locale)
    TableLine.PACK -> formatEuro(number, t.locale)
    TableLine.PROTEIN_PER_EURO -> "${number.roundToLong()} g"
    TableLine.SCORE -> formatScore(number, t.locale)
}

/** `262 kcal · 21 g protein · 9.5 g fibre` of [values]. */
internal fun macros(values: ShownValues, t: Strings): String {
    val kcal = values.kcal.roundToLong()
    val protein = formatGrams(values.proteinG, t.locale)
    return values.fibreG?.let { t(IngredientsMsg.COMPARE_MACROS, kcal, protein, formatGrams(it, t.locale)) } ?: t(IngredientsMsg.COMPARE_MACROS_NO_FIBRE, kcal, protein)
}

/**
 * A product's sheet: its name, store, pack and price; its values per 100 g (or ml) and per piece where the weight of one is
 * known, and what a euro buys; the account's verdict on it; "Save to my foods", or that it is one of
 * the account's foods; and opened from a recipe or a row of the shopping list, the main button under them ([use]): for a
 * recipe only a product that can be counted.
 */
@Composable
internal fun ProductSheet(state: CompareState, row: CompareRow, use: CompareUse?) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val product = row.product
    Sheet(product.name, state::closeSheet) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(product.name, style = text(19, FontWeight.Bold).copy(letterSpacing = (-0.3).sp))
                val sub = listOfNotNull(product.store?.shortName(), packAndPrice(product, t).takeIf { it.isNotEmpty() }).joinToString(PARTS)
                Text(sub, style = text(13), color = colors.onSurfaceVariant)
                Promotion(product, 13)
            }
            CloseWord(state::closeSheet)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.background).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val per100 = product.values()
            if (per100 == null) {
                Text(t(IngredientsMsg.COMPARE_NO_VALUES), style = text(14).copy(lineHeight = 20.sp))
            } else {
                MeasureLine(t(if (product.perMl) IngredientsMsg.COMPARE_PER_100_ML else IngredientsMsg.COMPARE_PER_100_G), macros(per100, t))
                val piece = product.pieceAmount
                if (piece != null) {
                    val weight = if (product.perMl) formatMillilitres(piece, t.locale) else formatGrams(piece, t.locale)
                    product.values(piece)?.let { MeasureLine(t(IngredientsMsg.COMPARE_PIECE_OF, weight), macros(it, t)) }
                }
            }
            // The price per kg or litre is under the name, beside the pack's price (issue 734).
            product.proteinPerEuro?.let {
                Text(t(IngredientsMsg.COMPARE_PROTEIN_PER_EURO, "${it.roundToLong()} g").replace(' ', '\u00A0'), style = text(12), color = colors.onSurfaceVariant)
            }
            // The score as the list shows it, whatever its order; a product without one has no line (issue 748).
            productScoreText(product, t)?.let { Text(it, style = text(12), color = colors.onSurfaceVariant) }
        }
        Verdicts(product.verdict) { state.judge(product.key, it) }
        when {
            state.foodOf(product) != null -> Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.appColors.softGreen),
                contentAlignment = Alignment.Center,
            ) { Text(t(IngredientsMsg.COMPARE_IN_YOUR_FOODS), Modifier.padding(horizontal = 16.dp), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.onSoftGreen) }
            state.canSave(product) -> SecondaryButton({ state.save(product) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = state.saving == null) {
                Text(t(IngredientsMsg.COMPARE_SAVE_TO_FOODS), style = text(14, FontWeight.SemiBold))
            }
            else -> Text(t(IngredientsMsg.COMPARE_CANNOT_SAVE), style = text(13).copy(lineHeight = 18.sp), color = colors.onSurfaceVariant)
        }
        StorePageButton(product)
        if (use != null && (!use.countedOnly || state.counted(product))) {
            PrimaryButton({ use.use(product, state.foodOf(product)) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = state.saving == null) {
                Text(t(use.label), style = text(15, FontWeight.Bold))
            }
        }
    }
}

/** "Open at AH" or "Open at Jumbo": the product's page at its store, in the browser or a new tab; nothing for a product without a known address. */
@Composable
internal fun StorePageButton(product: ComparedProduct) {
    val t = LocalStrings.current
    val address = product.pageUrl ?: return
    val store = product.store ?: return
    val uris = LocalUriHandler.current
    SecondaryButton({ uris.openUri(address) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(t(IngredientsMsg.COMPARE_OPEN_AT_STORE, store.shortName()), style = text(14, FontWeight.SemiBold))
    }
}

/**
 * "Tried it?" with "Good", "Fine" and "Not again" side by side, the [current] one filled: green, or red for "Not again". A press
 * gives that verdict ([onPress]), or takes it back when it is the current one; a screen reader hears which is selected.
 */
@Composable
private fun Verdicts(current: ProductVerdict?, onPress: (ProductVerdict) -> Unit) {
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t(IngredientsMsg.COMPARE_VERDICT_ASK), style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (verdict in ProductVerdict.entries) {
                VerdictButton(t(verdictLabel(verdict)), on = verdict == current, red = verdict == ProductVerdict.NOT_AGAIN) { onPress(verdict) }
            }
        }
    }
}

private fun verdictLabel(verdict: ProductVerdict): Msg = when (verdict) {
    ProductVerdict.GOOD -> IngredientsMsg.COMPARE_VERDICT_GOOD
    ProductVerdict.FINE -> IngredientsMsg.COMPARE_VERDICT_FINE
    ProductVerdict.NOT_AGAIN -> IngredientsMsg.COMPARE_VERDICT_NOT_AGAIN
}

/** One verdict: the quiet fill, or filled while it is the product's ([on]), in the error's red when [red]. */
@Composable
private fun RowScope.VerdictButton(label: String, on: Boolean, red: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (fill, ink) = when {
        !on -> MaterialTheme.appColors.quietFill to colors.onSurface
        red -> colors.error to colors.onError
        else -> colors.primary to colors.onPrimary
    }
    Box(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).background(fill)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = text(13, FontWeight.Bold), color = ink, textAlign = TextAlign.Center)
    }
}

/** `Per 100 g · 262 kcal · 21 g protein · 9.5 g fibre`, the measure in bold. */
@Composable
private fun MeasureLine(measure: String, values: String) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(measure) }
            append(" · ")
            append(values)
        },
        style = text(14).copy(lineHeight = 20.sp),
    )
}

