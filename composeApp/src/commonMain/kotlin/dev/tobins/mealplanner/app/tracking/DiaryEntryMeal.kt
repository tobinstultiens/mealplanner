package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * An entry and a meal of the diary (issue 524), as `docs/design/log-ux/Entry.dc.html` draws them: an entry opens the amount
 * sheet with "Remove", "Move, copy" and "Save"; a meal has a menu behind its three dots. What changes the diary shows on the
 * bar with "Undo" ([barText]).
 */

/**
 * The amount sheet of the entry [DiaryState.opened]: its amount selected in its unit, the keys, grams or the portion, the
 * kcal, and "Remove", "Move, copy" and "Save"; for a food of the account's own also "Edit food" (issue 501) under its name.
 */
@Composable
internal fun EntrySheet(state: DiaryState, onMoveCopy: (DiaryEntry) -> Unit, onEditFood: (Long) -> Unit) {
    val t = LocalStrings.current
    val sheet = state.sheet ?: return
    val entry = state.opened ?: return
    val editable = state.editableFood(entry)
    AmountSheet(
        sheet,
        onCancel = state::close,
        quiet = listOf(
            AmountAction.anyAmount(t(CommonMsg.REMOVE), removes = true, onClick = state::removeOpened),
            AmountAction.anyAmount(t(TrackingMsg.ENTRY_MOVE_COPY)) { state.close(); onMoveCopy(entry) },
        ),
        primary = AmountAction(t(CommonMsg.SAVE), state::saveSheet),
        link = editable?.let { food -> AmountAction.anyAmount(t(TrackingMsg.ENTRY_EDIT_FOOD)) { state.close(); onEditFood(food.id) } },
    )
}

/** The three dots of a meal's card, which open its menu; an icon only, so it has a spoken name. */
@Composable
internal fun MealMenuButton(group: DiaryGroup, onClick: () -> Unit) {
    val t = LocalStrings.current
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = t(TrackingMsg.MEAL_MORE, group.time) },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.MoreHoriz, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) }
}

/** What a meal's menu can do, in its order. */
internal enum class MealAction { LOG_AGAIN, COPY_TOMORROW, COPY_DAY, SAVE_COMBO, REMOVE }

/**
 * The menu of the meal [group] of the day [date], over the app: its time, foods and kcal with "Cancel", and the five things
 * it can do, each with a line on what it does. [now] is the present time "Log again now" logs at.
 */
@Composable
internal fun MealMenu(group: DiaryGroup, date: String, now: String, onCancel: () -> Unit, onAction: (MealAction) -> Unit) {
    Overlay { MenuSheet(group, date, now, onCancel, onAction) }
}

@Composable
private fun BoxScope.MenuSheet(group: DiaryGroup, date: String, now: String, onCancel: () -> Unit, onAction: (MealAction) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    BackHandler(enabled = true, onBack = onCancel)
    // The scrim, as the amount sheet's: a tap on it closes the menu; a screen reader has Cancel and Back.
    Box(
        Modifier.matchParentSize().background(colors.scrim.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
            .clearAndSetSemantics {},
    )
    val title = listOf(group.time, mealName(group, t), t(TrackingMsg.ENTRY_KCAL, group.entries.kcalSum())).joinToString(" · ")
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(shape).background(colors.surfaceContainer)
            .semantics { paneTitle = title }
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = diaryText(17, FontWeight.Bold))
            Box(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(t(CommonMsg.CANCEL), style = diaryText(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
        }
        MealAction.entries.forEach { action ->
            val (name, detail) = when (action) {
                MealAction.LOG_AGAIN -> t(TrackingMsg.MEAL_LOG_AGAIN) to t(TrackingMsg.MEAL_LOG_AGAIN_DETAIL, now)
                MealAction.COPY_TOMORROW -> t(TrackingMsg.MEAL_COPY_TOMORROW) to t(TrackingMsg.MEAL_COPY_TOMORROW_DETAIL, dayLabel(plusDays(date, 1), t.locale))
                MealAction.COPY_DAY -> t(TrackingMsg.MEAL_COPY_DAY) to t(TrackingMsg.MEAL_COPY_DAY_DETAIL)
                MealAction.SAVE_COMBO -> t(TrackingMsg.MEAL_SAVE_COMBO) to t(TrackingMsg.MEAL_SAVE_COMBO_DETAIL)
                MealAction.REMOVE -> t(TrackingMsg.MEAL_REMOVE) to t(TrackingMsg.MEAL_REMOVE_DETAIL)
            }
            HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
            Column(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onAction(action) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Text(name, style = diaryText(15, FontWeight.SemiBold), color = if (action == MealAction.REMOVE) colors.error else colors.onSurface)
                Text(detail, style = diaryText(12), color = colors.onSurfaceVariant)
            }
        }
    }
}

/** What an entry or a meal is moved or copied to: the day, then the time. */
internal class Destination(val date: String, val time: String)

/**
 * "Move, copy" of an entry, and "Copy to another day" of a meal: the platform's date picker asks for the day (starting on
 * [date]), then a dialog for the time as the entry's dialog asks it (starting at [time]), with "Copy", and "Move" for an
 * entry ([onMove]; null for a meal, which is only copied). The day can be picked again from the dialog.
 */
@Composable
internal fun MoveOrCopy(title: String, date: String, time: String, onDismiss: () -> Unit, onCopy: (Destination) -> Unit, onMove: ((Destination) -> Unit)?) {
    val t = LocalStrings.current
    var day by remember { mutableStateOf(date) }
    var picking by remember { mutableStateOf(true) }
    var timeText by remember { mutableStateOf(time) }
    if (picking) {
        DayPicker(day, onPicked = { day = it; picking = false }, onDismiss = { if (day == date && timeText == time) onDismiss() else picking = false })
        return
    }
    val at = entryTime(timeText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t(TrackingMsg.MOVE_DAY), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SecondaryButton({ picking = true }, Modifier.fillMaxWidth()) { Text(dayLabel(day, t.locale)) }
                AppTextField(
                    timeText, { timeText = it }, label = { Text(t(TrackingMsg.ENTRY_TIME)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = at != null, onClick = { at?.let { onCopy(Destination(day, it)) } }) { Text(t(TrackingMsg.MOVE_COPY)) }
                if (onMove != null) {
                    // Moving it to where it is changes nothing.
                    TextButton(enabled = at != null && (day != date || at != time), onClick = { at?.let { onMove(Destination(day, it)) } }) { Text(t(TrackingMsg.MOVE_MOVE)) }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/** The platform's date picker on [date] (ISO): its OK answers the day picked. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTime::class)
@Composable
private fun DayPicker(date: String, onPicked: (String) -> Unit, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    val picker = rememberDatePickerState(initialSelectedDateMillis = LocalDate.parse(date).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = picker.selectedDateMillis != null,
                onClick = { picker.selectedDateMillis?.let { onPicked(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date.toString()) } },
            ) { Text(t(TrackingMsg.MOVE_DAY_PICKED)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    ) { DatePicker(picker) }
}

/** What the title of "Move, copy" says of [entry]. */
internal fun moveTitle(entry: DiaryEntry, t: Strings): String = t(TrackingMsg.MOVE_TITLE, DiaryState.entryName(entry))

/** A meal as its card and its menu name it: a combo's or a recipe's name, else how many foods it holds. */
internal fun mealName(group: DiaryGroup, t: Strings): String = whatText(DiaryState.What.of(group), t)

/** An entry or a meal as the bar names it. */
private fun whatText(what: DiaryState.What, t: Strings): String =
    what.name ?: if (what.foods == 1) t(TrackingMsg.GROUP_ONE_FOOD) else t(TrackingMsg.GROUP_FOODS, what.foods)

/** A day, with the time after it when it was chosen: `Thu 10 Dec`, `Thu 10 Dec, 08:00`. */
private fun placeText(date: String, time: String, withTime: Boolean, t: Strings): String =
    dayLabel(date, t.locale).let { if (withTime) t(TrackingMsg.PLACE_AT, it, time) else it }

/** What the bar says of [done]. */
internal fun barText(done: DiaryState.Undoable, t: Strings): String = when (done) {
    is DiaryState.JustLogged -> t(TrackingMsg.USUAL_LOGGED, done.name, done.kcal)
    is DiaryState.Removed -> t(TrackingMsg.BAR_REMOVED, whatText(done.what, t))
    is DiaryState.Copied ->
        if (done.again) t(TrackingMsg.BAR_LOGGED_AGAIN, whatText(done.what, t), done.time)
        else t(TrackingMsg.BAR_COPIED, whatText(done.what, t), placeText(done.to, done.time, done.withTime, t))
    is DiaryState.Moved -> t(TrackingMsg.BAR_MOVED, done.name, placeText(done.to, done.time, done.withTime, t))
    is DiaryState.ComboSaved -> t(TrackingMsg.BAR_COMBO_SAVED)
}
