package dev.tobins.mealplanner.app.shopping

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.AppMsg
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.DetailsDialog
import dev.tobins.mealplanner.app.ui.EmptyState
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Spot
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.UndoBar
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dealText
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.instantLabel
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.shortName

/**
 * The short shopping list of the redesign (issue 476), as `docs/design/redesign/Shopping.dc.html` draws it: how many rows
 * are ticked and what the week's offers save, the suggestions to stock up on, then what the picks need per store, and a
 * field for something else to buy. Before that field, which the design does not draw: what is probably at home (issue 782). The week, the list and its ticks live in [session], which the app keeps: leaving the
 * tab for a recipe or another tab loses none of it. [onCompare] opens the comparison of the stores' products (issue 680),
 * which `docs/design/compare-products/Entry.dc.html` puts at the top of the list; [onCompareRow] opens it for a row's food
 * (issue 683), which the same board gives every row of a food; [onScan] opens the scan in the shop (issue 709) beside it.
 */
@Composable
internal fun ShoppingScreen(session: ShoppingSession, onCompare: () -> Unit, onCompareRow: (RowComparison) -> Unit = {}, onScan: () -> Unit = {}) {
    val t = LocalStrings.current
    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    // The session keeps the list current while the screen shows, and stops when it goes.
    DisposableEffect(session) {
        session.resume()
        onDispose { session.leave() }
    }

    // What the session has to tell, also from while the screen was not shown. A technical text
    // stays behind "Details", as in an error banner.
    val notice = session.notices.firstOrNull()
    var technicalDetails by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val answer = snackbar.showSnackbar(
            t(notice.msg, notice.detail),
            actionLabel = notice.technical?.let { t(CommonMsg.DETAILS) },
            duration = if (notice.technical != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (answer == SnackbarResult.ActionPerformed) technicalDetails = notice.technical
        session.shown(notice)
    }
    technicalDetails?.let { DetailsDialog(t(CommonMsg.DETAILS), it) { technicalDetails = null } }

    // The food whose sheet "for every week" is open, by its key: a list that changes meanwhile leaves the sheet on that food.
    var settingFood by rememberSaveable { mutableStateOf<Long?>(null) }
    settingFood?.let { food ->
        val row = (session.state as? Load.Ready)?.value?.settable(food)
        if (row != null) AlwaysSheet(row, session) { settingFood = null } else LaunchedEffect(Unit) { settingFood = null }
    }

    // The row whose food is being chosen, by its key, likewise.
    var choosingFor by rememberSaveable { mutableStateOf<String?>(null) }
    choosingFor?.let { key ->
        val row = (session.state as? Load.Ready)?.value?.rows?.firstOrNull { it.key == key && it.unlinkedText != null }
        if (row != null) FoodChoiceSheet(row, session) { choosingFor = null } else LaunchedEffect(Unit) { choosingFor = null }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            val bar = Modifier.padding(horizontal = Spacing.ScreenEdge)
            session.alwaysDone?.let { UndoBar(it.text(t), onUndo = session::undoAlways, bar) }
            session.linkDone?.let { UndoBar(it.text(t), onUndo = session::undoLink, bar) }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        when (val current = session.state) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> Column(Modifier.padding(padding)) {
                ErrorMessage(t(ShoppingMsg.SHOPPING_LOAD_FAILED), current) { session.retry() }
            }
            is Load.Ready -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(scroll)) {
                Header(current.value)
                Notes(session)
                Column(
                    Modifier.padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
                ) {
                    CompareEntry(onCompare, onScan)
                    StockUp(session.suggestions(current.value), session)
                    ThisWeek(current.value, session, onCompareRow, onSet = { settingFood = it }, onChoose = { choosingFor = it })
                    AtHome(current.value.probablyAtHome, session, onSet = { settingFood = it })
                    OwnItem(session)
                }
            }
        }
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The title, how many rows are ticked, one line of what the list is and what the week's offers save on it, and what it costs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(list: WeekShopping) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val picks = list.pickCount
    Column(Modifier.padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, top = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A flow, so that at a large font the count goes under the title instead of breaking the title's word.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.Bottom) {
            Text(t(AppMsg.TAB_SHOPPING), style = MaterialTheme.typography.headlineMedium)
            Text(t(ShoppingMsg.TICKED_COUNT, list.tickedCount, list.rowsToBuy.size), style = text(13), color = muted)
        }
        val intro = if (picks == 0) t(ShoppingMsg.INTRO_NO_PICKS) else t.plural(ShoppingPlural.INTRO, picks)
        Text(
            buildAnnotatedString {
                append(intro)
                val saving = list.savingToBuy
                if (saving > 0) {
                    append(" ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.appColors.offer)) { append(t(ShoppingMsg.SAVED, formatEuro(saving, t.locale))) }
                    append(" ${t(ShoppingMsg.SAVED_WITH_OFFERS)}")
                }
            },
            style = text(13).copy(lineHeight = 1.45.em),
            color = muted,
        )
        list.priceToBuy?.let { SumText(it, ShoppingMsg.PRICE_TOTAL, 13) }
    }
}

/**
 * What rows cost together (issue 787), of [size] sp: the sum, worded by [wording] when it has one, and quieter how many rows
 * have no price, so that the sum is not taken for the whole bill.
 */
@Composable
private fun SumText(sum: PriceSum, wording: ShoppingMsg? = null, size: Int = 12) {
    val t = LocalStrings.current
    val spoken = sum.spoken(t)
    Text(
        buildAnnotatedString {
            sum.euroText(t)?.let { euros ->
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { append(wording?.let { t(it, euros) } ?: euros) }
            }
            sum.unpricedText(t)?.let { append(if (sum.euros == null) it else " +\u00A0$it") }
        },
        Modifier.semantics { contentDescription = spoken },
        style = text(size),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** What the list says about itself when it is not the server's latest: that it was saved earlier, and ticks that wait to be sent. */
@Composable
private fun Notes(session: ShoppingSession) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    session.offlineSince?.let { since ->
        Row(Modifier.padding(horizontal = Spacing.ScreenEdge), verticalAlignment = Alignment.CenterVertically) {
            Text(
                // Lists saved by older versions hold the time as text, not as an instant.
                t(ShoppingMsg.OFFLINE_LIST, runCatching { instantLabel(since, t) }.getOrDefault(since)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { session.retry() }) { Text(t(ShoppingMsg.RETRY)) }
        }
    }
    if (session.stuckTicks > 0) {
        Text(
            t.plural(ShoppingPlural.TICKS_NOT_SENT, session.stuckTicks),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            modifier = Modifier.padding(horizontal = Spacing.ScreenEdge),
        )
    }
}

/**
 * "Compare products at the stores": a row with a magnifier that opens the comparison; and beside it "Scan" (issue 709,
 * `docs/design/compare-products/Scan.dc.html`), which opens the camera to scan a product in the shop.
 */
@Composable
private fun CompareEntry(onCompare: () -> Unit, onScan: () -> Unit) {
    val t = LocalStrings.current
    val shape = MaterialTheme.shapes.small
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(role = Role.Button, onClick = onCompare).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.Search, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(t(ShoppingMsg.COMPARE_PRODUCTS), Modifier.weight(1f).padding(vertical = 12.dp), style = text(15, FontWeight.SemiBold))
        }
        PrimaryButton(
            onScan,
            Modifier.fillMaxHeight().heightIn(min = 52.dp).semantics { contentDescription = t(ShoppingMsg.SCAN_NAMED) },
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Icon(AppIcons.Barcode, contentDescription = null, Modifier.size(22.dp))
            Text(t(ShoppingMsg.SCAN), Modifier.padding(start = 8.dp), style = text(15, FontWeight.Bold), maxLines = 1)
        }
    }
}

/** "Stock up": what is eaten often and on offer, each with "Add"; nothing at all while there is no suggestion. */
@Composable
private fun StockUp(suggestions: List<StockUpSuggestion>, session: ShoppingSession) {
    if (suggestions.isEmpty()) return
    val t = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
        Text(t(ShoppingMsg.STOCK_UP_TITLE), style = MaterialTheme.typography.titleMedium)
        Text(t(ShoppingMsg.STOCK_UP_HINT, suggestions.first().ofDays), style = text(13).copy(lineHeight = 1.45.em), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = Spacing.InsideCard, vertical = 6.dp)) {
                suggestions.forEach { suggestion ->
                    Suggestion(suggestion, onList = session.onList(suggestion.ingredientId), onAdd = { session.addStockUp(suggestion.ingredientId) })
                }
            }
        }
    }
}

/** One suggestion: the food, on how many days it was logged, the deal and where, and "Add" (or "On list" while it is on its way). */
@Composable
private fun Suggestion(suggestion: StockUpSuggestion, onList: Boolean, onAdd: () -> Unit) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(suggestion.name, style = text(15, FontWeight.SemiBold))
            Text(t(ShoppingMsg.STOCK_UP_HABIT, suggestion.days, suggestion.ofDays), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                t(ShoppingMsg.STOCK_UP_DEAL, suggestion.offer.dealText(t), suggestion.offer.store.shortName()),
                style = text(12, FontWeight.SemiBold),
                color = MaterialTheme.appColors.offer,
            )
        }
        if (onList) {
            val soft = MaterialTheme.appColors
            Box(
                Modifier.heightIn(min = 44.dp).widthIn(min = 76.dp).clip(MaterialTheme.shapes.small).background(soft.softGreen),
                contentAlignment = Alignment.Center,
            ) {
                Text(t(ShoppingMsg.STOCK_UP_ON_LIST), Modifier.padding(horizontal = 16.dp), style = text(14, FontWeight.Bold), color = soft.onSoftGreen)
            }
        } else {
            PrimaryButton(onAdd, Modifier.widthIn(min = 76.dp).semantics { contentDescription = t(ShoppingMsg.STOCK_UP_ADD_NAMED, suggestion.name) }) {
                Text(t(ShoppingMsg.STOCK_UP_ADD), style = text(14, FontWeight.Bold))
            }
        }
    }
}

/**
 * "For this week's picks": how to set a food for every week ([onSet]), then a card per store with its rows, "Any store" last,
 * where a row of a line linked to no food asks which food it is ([onChoose], with the row's key);
 * or why there is nothing to buy.
 */
@Composable
private fun ThisWeek(list: WeekShopping, session: ShoppingSession, onCompareRow: (RowComparison) -> Unit, onSet: (Long) -> Unit, onChoose: (String) -> Unit) {
    val t = LocalStrings.current
    val groups = list.groupsToBuy
    if (groups.isEmpty()) {
        EmptyState(Spot.NothingToBuy, t(if (list.probablyAtHome.isEmpty()) ShoppingMsg.NOTHING_TO_BUY else ShoppingMsg.ALL_AT_HOME))
        return
    }
    // The heading has the distance of 8 above it that the design gives it, on top of the gap between the parts.
    Column(Modifier.padding(top = Spacing.Related), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t(ShoppingMsg.FOR_THE_PICKS), style = MaterialTheme.typography.titleMedium)
        // The one place that says so: a control on each row would be in the way of ticking.
        if (list.rowsToBuy.any { it.canSetAlways }) {
            Text(t(ShoppingMsg.ALWAYS_HINT), style = text(13).copy(lineHeight = 1.45.em), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val priced = list.priceToBuy != null
    groups.forEach { group -> StoreCard(group, priced, session, onCompareRow, onSet, onChoose) }
}

/**
 * One store's card: its name and how many rows are still to get, what going there saves (issue 786) and, on a [priced] list,
 * what its rows cost (issue 787), above their prices; then its rows. A group that saves nothing known says nothing of it. "Any store" says once why the offers its rows name are not gone for.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreCard(group: ShoppingGroup, priced: Boolean, session: ShoppingSession, onCompareRow: (RowComparison) -> Unit, onSet: (Long) -> Unit, onChoose: (String) -> Unit) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            val saving = group.savingToBuy.takeIf { it > 0 }
            val sum = group.priceToBuy.takeIf { priced && (it.euros != null || it.unpriced > 0) }
            Column(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(group.store?.shortName() ?: t(ShoppingMsg.ANY_STORE), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
                    Text(
                        if (group.toGet == 0) t(ShoppingMsg.ALL_DONE) else t(ShoppingMsg.TO_GET, group.toGet),
                        Modifier.padding(start = Spacing.Related),
                        style = text(12),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // On one line where both fit; the sum at the end, above the rows' prices.
                if (saving != null || sum != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = if (saving == null) Arrangement.End else Arrangement.SpaceBetween) {
                    saving?.let {
                        Text(t(ShoppingMsg.SAVES, formatEuro(it, t.locale)), Modifier.padding(end = Spacing.Related), style = text(12, FontWeight.SemiBold), color = MaterialTheme.appColors.offer)
                    }
                    sum?.let { SumText(it) }
                }
            }
            if (group.rows.any { it.offerElsewhere != null }) {
                Text(t(ShoppingMsg.OFFERS_ELSEWHERE), Modifier.padding(bottom = 6.dp), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            group.rows.forEach { row -> RowOfList(row, group.store, session, onCompareRow, onSet, onChoose) }
        }
    }
}

/**
 * Whether a row of this width, in the units of its text, has too little room for its name beside a button (a large font); the
 * button then goes under the texts.
 */
@Composable
private fun Dp.isNarrow(): Boolean = this / LocalDensity.current.fontScale < 210.dp

/**
 * One row: a tick box, the food with what to pick up of it, what is needed and what for, and its deal under them;
 * at its end what it costs (issue 787), and "Compare" under that for a row of a food (issue 683), an own item's way to remove it there instead. Ticking strikes it
 * through. A ticked row that has come to need more than was bought (issue 816) is one to buy again, un-ticked, saying what is
 * still to buy; a tap on it says that the rest is bought too. A row whose food has a product taken for it names the product in place of the food, with its store, its pack and
 * what the row costs by it, and, when the stores no longer list it, from when its price is. A long press on a row of a food
 * opens its sheet ([onSet]: [AlwaysSheet]); what is set for every week is a line of the row. A row that is there only because of "Add" under "Probably at home" has the way back under its texts, until it
 * is ticked. A row of a line linked to no food asks which food it is there ([onChoose]), and cannot be ticked while one is
 * being chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowOfList(row: ShoppingRow, store: Store?, session: ShoppingSession, onCompareRow: (RowComparison) -> Unit, onSet: (Long) -> Unit, onChoose: (String) -> Unit) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val product = row.product
    val food = row.foodId
    val done = row.isDone
    // A row with a long press stays a check box to a screen reader.
    val press = if (food != null && row.canSetAlways) {
        Modifier.combinedClickable(role = Role.Checkbox, onLongClickLabel = t(ShoppingMsg.ALWAYS_SET), onLongClick = { onSet(food) }) { session.tick(row.key, !done) }
            .semantics { toggleableState = ToggleableState(done) }
    } else {
        Modifier.toggleable(done, enabled = row.key !in session.linking, role = Role.Checkbox, onValueChange = { session.tick(row.key, it) })
    }
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    val compare: (@Composable () -> Unit)? = row.comparison?.let { compared ->
        {
            SecondaryButton(
                { onCompareRow(compared) },
                Modifier.semantics { contentDescription = t(ShoppingMsg.ROW_COMPARE_NAMED, row.name) },
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { Text(t(ShoppingMsg.ROW_COMPARE), style = text(13, FontWeight.Bold)) }
        }
    }
    val price: (@Composable () -> Unit)? = row.priceText(t)?.let { euros -> { RowPrice(euros, row.priceStoreText(store, t), done) } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth.isNarrow()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).then(press).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TickBox(done)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // Whole, as the amount ends it. A product's name is the store's, often long and in Dutch: hyphenated where it must be.
                Text(
                    product?.name ?: row.nameWithAmount(t),
                    style = if (product != null) text(15, FontWeight.Medium).copy(hyphens = Hyphens.Auto, localeList = LocaleList("nl")) else text(15, FontWeight.Medium),
                    color = if (done) muted else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                product?.let { chosen ->
                    row.productLine(t)?.takeIf { it.isNotEmpty() }?.let { Text(it, style = text(12, FontWeight.SemiBold), color = muted) }
                    chosen.lastPriceDay(t.locale)?.let { Text(t(ShoppingMsg.PRODUCT_GONE, it), style = text(12), color = muted) }
                }
                row.forWhat(t).takeIf { it.isNotEmpty() }?.let {
                    // A line more when the need starts it, so that it does not push the picks' names off.
                    val lines = if (row.need(t) != null || row.stillToBuy != null) 3 else 2
                    Text(it, style = text(12), color = muted, maxLines = lines, overflow = TextOverflow.Ellipsis)
                }
                row.offer?.let {
                    // In the colour of a saving only where the row's price has the deal in it.
                    if (row.dealIsInPrice) Text(it.dealText(t), style = text(12, FontWeight.SemiBold), color = MaterialTheme.appColors.offer)
                    else Text(it.dealText(t), style = text(12), color = muted)
                }
                // Quiet, in the colour of the row's other lines: this is no store to go to.
                row.elsewhereText(t)?.let { Text(it, style = text(12), color = muted) }
                row.alwaysText(t)?.let { AlwaysLine(it) }
                if (row.addedToBuy && !row.checked && food != null) HaveAtHome(row.name, enabled = !session.isMoving(food)) { session.setToBuy(food, false) }
                if (row.unlinkedText != null) {
                    val chosen = session.linking[row.key]
                    if (chosen != null) AlwaysLine(t(ShoppingMsg.LINK_UNDERWAY, chosen)) else WhichFood(row.name) { onChoose(row.key) }
                }
                if (narrow && (compare != null || price != null)) {
                    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                        compare?.invoke()
                        price?.invoke()
                    }
                }
            }
            // As wide as the button, or as a price that cannot break: a longer one goes on two lines and leaves the texts their room.
            if (!narrow && (compare != null || price != null)) {
                Column(Modifier.width(IntrinsicSize.Min), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    price?.invoke()
                    compare?.invoke()
                }
            }
            row.extraId?.let { id ->
                IconButton(onClick = { session.remove(id) }) { Icon(AppIcons.Close, t(ShoppingMsg.EXTRA_REMOVE, row.name)) }
            }
        }
    }
}

/** What a row costs (issue 787), [euros], and quieter whose price that is where it is not the card's store ([at]); quiet too once [done]. */
@Composable
private fun RowPrice(euros: String, at: String?, done: Boolean) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val spoken = t(ShoppingMsg.PRICE_SPOKEN, listOfNotNull(euros, at).joinToString(" "))
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (done) muted else MaterialTheme.colorScheme.onSurface)) { append(euros) }
            at?.let { append(" $it") }
        },
        // After the row's texts a bare amount would sound like the offer's.
        Modifier.semantics { contentDescription = spoken },
        style = text(13),
        color = muted,
        textAlign = TextAlign.End,
    )
}

/** "Which food is this?" under the texts of the row [name], a line linked to no food. */
@Composable
private fun WhichFood(name: String, onClick: () -> Unit) =
    RowAction(LocalStrings.current(ShoppingMsg.WHICH_FOOD), LocalStrings.current(ShoppingMsg.WHICH_FOOD_NAMED, name), onClick = onClick)

/**
 * A quiet button under a row's texts and in line with them, so without padding beside [label]. Its shape has no round
 * corners: those of a button cut letters off a label on two lines.
 */
@Composable
private fun RowAction(label: String, description: String, enabled: Boolean = true, onClick: () -> Unit) = TextButton(
    onClick,
    Modifier.heightIn(min = 44.dp).semantics { contentDescription = description },
    enabled = enabled,
    shape = RectangleShape,
    contentPadding = PaddingValues(0.dp),
) { Text(label, style = text(13, FontWeight.Bold)) }

/** What is set for a food for every week, or being chosen for a row, under its texts. */
@Composable
private fun AlwaysLine(set: String) = Text(set, style = text(12, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)

/** "I have it at home": takes the food [name] off the rows to buy, back to what is probably at home. */
@Composable
private fun HaveAtHome(name: String, enabled: Boolean, onClick: () -> Unit) =
    RowAction(LocalStrings.current(ShoppingMsg.AT_HOME_UNDO), LocalStrings.current(ShoppingMsg.AT_HOME_UNDO_NAMED, name), enabled, onClick)

/**
 * "Probably at home" (issue 782): the [foods] the picks need only a little of and those that only season, which are not rows to
 * buy. Closed it names them all, so that the cupboard can be checked without opening it; open it has a line per food with
 * "Add", which makes it a row of its store this week, and a tap on its name for what counts every week ([onSet]). Without a connection "Add" waits, and the card says why, as [OwnItem] does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AtHome(foods: List<ShoppingRow>, session: ShoppingSession, onSet: (Long) -> Unit) {
    if (foods.isEmpty()) return
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var open by rememberSaveable { mutableStateOf(false) }
    val turn = {
        open = !open
        true
    }
    AppCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { turn() }
                // Says "expanded" or "collapsed" to a screen reader, with the action to change it.
                .semantics { if (open) collapse(action = turn) else expand(action = turn) }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalAlignment = Alignment.CenterVertically) {
                // A flow, so that at a large font the count goes under the title instead of breaking the title's words.
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(t(ShoppingMsg.AT_HOME_TITLE), Modifier.padding(end = Spacing.Related), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
                    Text(t.plural(ShoppingPlural.AT_HOME_COUNT, foods.size), style = text(12), color = muted)
                }
                Icon(AppIcons.ChevronDown, contentDescription = null, Modifier.size(20.dp).rotate(if (open) 180f else 0f), tint = muted)
            }
            Text(
                // Between dots, as a food's name may have a comma of its own ("Skyr, plain").
                if (open) t(ShoppingMsg.AT_HOME_HINT) else foods.joinToString("\u00A0· ") { it.name },
                Modifier.padding(bottom = 6.dp),
                style = text(13).copy(lineHeight = 1.45.em),
                color = muted,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
                if (!session.canChangeExtras) {
                    Text(t(ShoppingMsg.EXTRA_NEEDS_CONNECTION), Modifier.padding(bottom = Spacing.Related), style = text(12), color = muted)
                }
                foods.forEach { food -> FoodAtHome(food, session, onSet) }
            }
        }
    }
}

/** One food that is probably at home, with the little the picks need of it and what is set for it, which open its sheet ([onSet]), and "Add". */
@Composable
private fun FoodAtHome(food: ShoppingRow, session: ShoppingSession, onSet: (Long) -> Unit) {
    val t = LocalStrings.current
    val id = food.foodId ?: return
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    val add = @Composable {
        SecondaryButton(
            { session.setToBuy(id, true) },
            Modifier.semantics { contentDescription = t(ShoppingMsg.STOCK_UP_ADD_NAMED, food.name) },
            enabled = session.canChangeExtras && !session.isMoving(id),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) { Text(t(ShoppingMsg.STOCK_UP_ADD), style = text(13, FontWeight.Bold)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth.isNarrow()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClickLabel = t(ShoppingMsg.ALWAYS_SET), role = Role.Button) { onSet(id) },
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Text(food.nameWithLittle(t), style = text(15, FontWeight.Medium))
                    food.alwaysText(t)?.let { AlwaysLine(it) }
                }
                if (narrow) add()
            }
            if (!narrow) add()
        }
    }
}

/** The tick box of a row, 22 across as the design draws it; the row around it is what is tapped. */
@Composable
private fun TickBox(checked: Boolean) {
    // Material's box is 20 across and asks for a touch area of 48 around it; the row is the touch area here.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            Checkbox(checked, onCheckedChange = null, Modifier.scale(1.1f))
        }
    }
}

/** "Something else to buy": Enter adds the text as an own item; the field then clears and keeps the focus for the next one. */
@Composable
private fun OwnItem(session: ShoppingSession) {
    val t = LocalStrings.current
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val enabled = session.canChangeExtras
    fun add() {
        val sent = text
        if (sent.isBlank()) return
        // Only what was sent is cleared: the user may have started the next item meanwhile.
        session.add(sent) {
            if (text == sent) text = ""
            focus.requestFocus()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t(ShoppingMsg.EXTRA_FIELD), style = text(13, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextField(
            text,
            { text = it.take(ShoppingExtraInput.MAX_NAME_LENGTH) },
            placeholder = { Text(t(ShoppingMsg.EXTRA_PLACEHOLDER)) },
            supportingText = if (enabled) null else ({ Text(t(ShoppingMsg.EXTRA_NEEDS_CONNECTION, "")) }),
            enabled = enabled,
            singleLine = true,
            keyboardOptions = Typing.Sentence.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}
