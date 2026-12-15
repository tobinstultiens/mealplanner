package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.SoftButton
import dev.tobins.mealplanner.app.ui.appColors
import kotlin.math.roundToInt

/*
 * "Usual around <hour>" between the day's numbers and the timeline (issue 522), as `docs/design/log-ux/Main.dc.html` draws
 * it: a card with a row per food or combo the account usually logs around the present hour, each with the amount of last
 * time, its kcal and "Log", which logs it at once.
 */

/** The section of what is [usual] around its hour; [onLog] logs one food or combo as it was last time. */
@Composable
internal fun UsualBlock(usual: UsualAround, onLog: (UsualFood) -> Unit) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            // The title stays whole; the note takes the rest of the line, on the right, and wraps when the screen is narrow.
            Text(t(TrackingMsg.USUAL_AROUND, usual.hour), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
            Text(
                t(TrackingMsg.USUAL_LAST_TIME), style = diaryText(13), color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End, modifier = Modifier.weight(1f),
            )
        }
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                usual.usual.forEachIndexed { index, food ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                    UsualRow(food, onLog = { onLog(food) })
                }
            }
        }
    }
}

/** A food or combo: its name, its amount as last time, its kcal and "Log". */
@Composable
private fun UsualRow(food: UsualFood, onLog: () -> Unit) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(food.name, style = diaryText(15, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(usualDetail(food, t), style = diaryText(12), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(t(TrackingMsg.ENTRY_KCAL, food.kcal.roundToInt()), style = diaryText(14, FontWeight.SemiBold), maxLines = 1, softWrap = false)
        SoftButton(onLog, Modifier.semantics { contentDescription = t(TrackingMsg.USUAL_LOG_FOOD, food.name) }) {
            Text(t(TrackingMsg.PICK_LOG), style = diaryText(14, FontWeight.Bold))
        }
    }
}

/** What a row says under its name: a food's amount as last time ("1 bar"), or a combo's foods ("Combo · Apple + Protein bar"). */
internal fun usualDetail(food: UsualFood, t: Strings): String =
    if (food.combo) t(TrackingMsg.USUAL_COMBO, food.items.joinToString(" + ") { it.name })
    else food.items.single().let { foodAmount(it.amount, it.unit, t) }
