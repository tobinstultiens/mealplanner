package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.PIECE
import dev.tobins.mealplanner.app.recipes.unitLabel
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.nutrition.values
import kotlin.math.roundToInt

/**
 * A button of the amount sheet: its [label], and what it does with the amount the sheet holds. One that [needsAmount] waits
 * for an amount the server takes; a [removes] one says so in the error colour (an entry's "Remove").
 */
class AmountAction private constructor(val label: String, val needsAmount: Boolean, val removes: Boolean, val onClick: () -> Unit) {
    /** A button that waits for an amount. */
    constructor(label: String, onClick: () -> Unit) : this(label, needsAmount = true, removes = false, onClick)

    companion object {
        /** A button that does not need the amount: an entry's "Remove" ([removes]) and "Move, copy". */
        fun anyAmount(label: String, removes: Boolean = false, onClick: () -> Unit) = AmountAction(label, needsAmount = false, removes, onClick)
    }
}

/**
 * The amount sheet of `docs/design/log-ux/Search.dc.html` (issue 521), over the screen that opens it: the food's name and
 * its kcal per 100 g with the amount of last time, "Cancel", the amount with its unit and kcal, a choice between grams and
 * the food's portion, the sheet's own number keys (the platform's keyboard stays closed) and the caller's two buttons,
 * [secondary] on the quiet fill and [primary] filled. Both wait for an amount. Back and a tap beside the sheet are [onCancel].
 *
 * It is drawn in the app's [Overlay], over the screen and the bottom bar, which its dimming covers and a screen reader no
 * longer reaches while it is open; a screen drawn on its own (a test, a picture) has it over itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmountSheet(state: AmountSheetState, onCancel: () -> Unit, secondary: AmountAction, primary: AmountAction) {
    Overlay { Sheet(state, onCancel, listOf(secondary), primary, link = null) }
}

/**
 * The amount sheet with the [quiet] buttons before the [primary] one, as an entry of the diary has it (issue 524,
 * `Entry.dc.html`: "Remove", "Move, copy" and "Save"), and a [link] under the food's name ("Edit food", issue 501). Three
 * buttons share a row where they fit their words; on a narrow phone at a large font the quiet ones share a row and the
 * primary one has the next.
 */
@Composable
fun AmountSheet(state: AmountSheetState, onCancel: () -> Unit, quiet: List<AmountAction>, primary: AmountAction, link: AmountAction? = null) {
    Overlay { Sheet(state, onCancel, quiet, primary, link) }
}

@Composable
private fun BoxScope.Sheet(state: AmountSheetState, onCancel: () -> Unit, quiet: List<AmountAction>, primary: AmountAction, link: AmountAction?) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    BackHandler(enabled = true, onBack = onCancel)
    // The scrim: a tap on it closes the sheet. It says nothing to a screen reader, which has Cancel and Back.
    Box(
        Modifier.matchParentSize().background(colors.scrim.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
            .clearAndSetSemantics {},
    )
    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(sheetShape).background(colors.surfaceContainer)
            .semantics { paneTitle = t(TrackingMsg.AMOUNT_OF, state.food.name) }
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title(state, onCancel, link)
        Amount(state)
        Units(state)
        Keys(state)
        Buttons(state, quiet, primary)
    }
}

/**
 * The sheet's buttons, the [quiet] ones on the quiet fill and the [primary] one filled, in one row; three of them only where
 * each has room for its words, else the primary one on a row of its own under the others.
 */
@Composable
private fun Buttons(state: AmountSheetState, quiet: List<AmountAction>, primary: AmountAction) {
    // A button that waits for an amount waits for one the server takes: more than nothing, and no more than a food may weigh.
    val ready = state.ready
    // A narrower padding than Material's keeps "Log at 10:30" on one line on the narrowest phone.
    val padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    @Composable
    fun RowScope.Quiet(action: AmountAction) {
        SecondaryButton(action.onClick, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), enabled = ready || !action.needsAmount, contentPadding = padding) {
            Text(
                action.label, style = text(15, FontWeight.SemiBold), textAlign = TextAlign.Center,
                color = if (action.removes) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
            )
        }
    }
    @Composable
    fun RowScope.Primary() {
        PrimaryButton(primary.onClick, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), enabled = ready || !primary.needsAmount, contentPadding = padding) {
            Text(primary.label, style = text(15, FontWeight.Bold), textAlign = TextAlign.Center)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val each = (maxWidth - 10.dp * quiet.size) / (quiet.size + 1)
        val oneRow = quiet.size < 2 || each >= MIN_BUTTON_WIDTH * LocalDensity.current.fontScale
        if (oneRow) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                quiet.forEach { Quiet(it) }
                Primary()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { quiet.forEach { Quiet(it) } }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { Primary() }
            }
        }
    }
}

/** How wide a button of three in a row must be at the normal font for its words ("Verwijderen") to fit on their line. */
private val MIN_BUTTON_WIDTH = 110.dp

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The food's name, its kcal per 100 g with what was logged of it last time (or the day of its entry), the [link] if any, and Cancel. */
@Composable
private fun Title(state: AmountSheetState, onCancel: () -> Unit, link: AmountAction?) {
    val t = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(state.food.name, style = text(19, FontWeight.Bold).copy(letterSpacing = (-0.015).em))
            subtitle(state, t)?.let { Text(it, style = text(13), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            link?.let {
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = it.onClick),
                    contentAlignment = Alignment.CenterStart,
                ) { Text(it.label, style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
            }
        }
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) { Text(t(CommonMsg.CANCEL), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
    }
}

/**
 * `146 kcal per 100 g · 150 g last time`, the part about last time only when it was logged before; for an entry of the diary
 * `Logged on Wed 9 Dec · 63 kcal per 100 g`.
 */
private fun subtitle(state: AmountSheetState, t: Strings): String? {
    val values = state.food.values
    val logged = state.loggedOn?.let { t(TrackingMsg.AMOUNT_LOGGED_ON, dayLabel(it, t.locale)) }
    val per100 = values?.per100?.kcal?.let { t(if (state.baseUnit == "ml") TrackingMsg.AMOUNT_PER_100_ML else TrackingMsg.AMOUNT_PER_100_G, it.roundToInt()) }
    val last = if (state.lastTime) t(TrackingMsg.AMOUNT_LAST_TIME, foodAmount(state.startAmount, state.startUnit, t)) else null
    return listOfNotNull(logged, per100, last).joinToString(" · ").ifEmpty { null }
}

/** The amount, on the selection's ground while the next key replaces it, its unit and its kcal. */
@Composable
private fun Amount(state: AmountSheetState) {
    val t = LocalStrings.current
    val unitName = unitName(state, t)
    val spoken = t(TrackingMsg.AMOUNT_SPOKEN, state.text, unitName) + (if (state.selected) ", " + t(TrackingMsg.AMOUNT_SELECTED) else "")
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = listOfNotNull(spoken, state.kcal?.let { t(TrackingMsg.ENTRY_KCAL, it) }).joinToString(", ")
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            state.text,
            Modifier.clip(RoundedCornerShape(8.dp)).background(if (state.selected) MaterialTheme.appColors.selectedNumber else MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            style = text(36, FontWeight.ExtraBold).copy(letterSpacing = (-0.03).em),
            maxLines = 1,
        )
        Text(unitName, Modifier.weight(1f), style = text(17, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.kcal?.let { Text(t(TrackingMsg.ENTRY_KCAL, it), style = text(17, FontWeight.Bold), maxLines = 1) }
    }
}

/** The unit beside the number: `g`, or a portion with what the amount weighs, `bowl · 200 g`, `pieces · 300 g`. */
private fun unitName(state: AmountSheetState, t: Strings): String = when (state.unit) {
    state.baseUnit -> unitLabel(state.unit, t)
    else -> withWeight(oneOrMore(state.unit, state.amount != 1.0, t), state.weight, state.baseUnit, t)
}

/** [unit] as one of it (`piece`) or, with [more], as more (`pieces`); a portion keeps the name it was given. */
private fun oneOrMore(unit: String, more: Boolean, t: Strings): String =
    if (unit == PIECE && !more) t(TrackingMsg.AMOUNT_PIECE) else unitLabel(unit, t)

/** [name] with [weight] in [base] after it, when it is known. */
private fun withWeight(name: String, weight: Double?, base: String, t: Strings): String =
    weight?.let { "$name · ${formatAmount(it.roundToInt().toDouble(), t.locale)} ${unitLabel(base, t)}" } ?: name

/** The units to choose from: `gram` and the portion with what one weighs, `bar · 55 g`; the chosen one filled. The scanner's sheet has them too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Units(state: AmountSheetState) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.units.forEach { unit ->
            val label = when (unit) {
                state.baseUnit -> t(if (unit == "ml") TrackingMsg.AMOUNT_MILLILITRE else TrackingMsg.AMOUNT_GRAM)
                else -> withWeight(oneOrMore(unit, more = false, t), state.weightOfOne(unit), state.baseUnit, t)
            }
            val chosen = unit == state.unit
            FilterChip(
                selected = chosen,
                onClick = { state.choose(unit) },
                label = { Text(label, style = text(14, FontWeight.SemiBold)) },
                modifier = Modifier.heightIn(min = 44.dp),
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = colors.surfaceContainer,
                    labelColor = colors.onSurface,
                    selectedContainerColor = colors.primary,
                    selectedLabelColor = colors.onPrimary,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = chosen,
                    borderColor = MaterialTheme.appColors.line, selectedBorderColor = colors.primary,
                ),
            )
        }
    }
}

/** The sheet's own number keys: 1 to 9, the decimal separator, 0 and erase, three in a row. */
@Composable
private fun Keys(state: AmountSheetState) {
    val t = LocalStrings.current
    val separator = t.locale.decimalSeparator
    val keys = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', separator, '0', null)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val description = when (key) {
                        null -> t(TrackingMsg.AMOUNT_ERASE)
                        separator -> t(TrackingMsg.AMOUNT_DECIMAL)
                        else -> null
                    }
                    Box(
                        Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.background)
                            .clickable(role = Role.Button) { if (key == null) state.erase() else state.press(key) }
                            .let { if (description != null) it.semantics { contentDescription = description } else it },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (key == null) {
                            Icon(AppIcons.Erase, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
                        } else {
                            Text(key.toString(), style = text(20, FontWeight.SemiBold))
                        }
                    }
                }
            }
        }
    }
}
