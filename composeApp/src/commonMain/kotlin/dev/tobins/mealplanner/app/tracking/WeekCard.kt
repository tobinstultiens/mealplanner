package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.numeric
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/*
 * The sizes of the week's chart are the design's (docs/design/redesign/Progress.dc.html): the bars' ground is 96 high,
 * and the target's line sits 76 above its bottom, which gives the scale of the bars.
 */
private val ChartHeight = 96.dp
private const val TARGET_HEIGHT = 76f

/**
 * The week's kcal a day as bars against a dashed line at the target, and under them the averages of the week's full days
 * against their targets. While the week loads there is a spinner; when it could not be loaded, the sentence and a retry.
 */
@Composable
internal fun WeekCard(week: Load<WeekProgress>, onRetry: () -> Unit) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (week) {
                Load.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is Load.Failed -> {
                    Text(t(TrackingMsg.WEEK_LOAD_FAILED), style = cardLabel())
                    TextButton(onClick = onRetry) { Text(t(CommonMsg.TRY_AGAIN)) }
                }
                is Load.Ready -> WeekContent(week.value)
            }
        }
    }
}

@Composable
private fun WeekContent(week: WeekProgress) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(t(TrackingMsg.WEEK_TITLE), Modifier.weight(1f), style = cardLabel())
        week.kcalTarget?.let { Text(t(TrackingMsg.TARGET_LINE, it), Modifier.padding(start = Spacing.Related), style = smallPrint().numeric()) }
    }
    Bars(week)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
        for (day in week.days) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val weekday = LocalDate.parse(day.date).dayOfWeek.isoDayNumber - 1
                Text(t.locale.dayNames[weekday], style = smallPrint(), maxLines = 1)
                if (day.kind != DayKind.EMPTY) {
                    // A number of four digits at the largest font is wider than its column: it may reach into the gap.
                    Text(
                        day.kcal.toString(),
                        Modifier.wrapContentWidth(unbounded = true),
                        style = smallPrint().copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface).numeric(),
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.appColors.divider)
    Averages(week)
}

/** A bar per day on a ground [ChartHeight] high, with the target's dashed line across them. */
@Composable
private fun Bars(week: WeekProgress) {
    val colors = MaterialTheme.appColors
    val full = MaterialTheme.colorScheme.primary
    // The tallest bar or the line at its design height, whichever is higher, reaches the top.
    val ceiling = maxOf(week.days.maxOf { it.kcal }.toFloat(), (week.kcalTarget ?: 0) * ChartHeight.value / TARGET_HEIGHT, 1f)
    fun height(kcal: Int): Dp = (ChartHeight.value * kcal / ceiling).dp
    val line = colors.targetLine
    Box(
        Modifier.fillMaxWidth().height(ChartHeight).drawBehind {
            week.kcalTarget?.let {
                val y = size.height - height(it).toPx()
                drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().height(ChartHeight), horizontalArrangement = Arrangement.spacedBy(Spacing.Related), verticalAlignment = Alignment.Bottom) {
            for (day in week.days) {
                val (color: Color, shape, size) = when (day.kind) {
                    DayKind.FULL -> Triple(full, BarShape, height(day.kcal))
                    DayKind.GOING -> Triple(line, BarShape, height(day.kcal))
                    DayKind.EMPTY -> Triple(colors.tableLine, RoundedCornerShape(0.dp), 2.dp)
                }
                Box(Modifier.weight(1f).height(size).background(color, shape))
            }
        }
    }
}

private val BarShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)

/** The averages of the full days: kcal, protein and fibre, each with its target when the profile has one. */
@Composable
private fun Averages(week: WeekProgress) {
    val t = LocalStrings.current
    val averages = week.averages
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
        Average(Modifier.weight(1f), averages?.kcal?.toString(), MaterialTheme.colorScheme.onSurface, TrackingMsg.AVG_KCAL, week.kcalTarget)
        Average(Modifier.weight(1f), averages?.proteinG?.let { "$it g" }, MaterialTheme.appColors.protein, TrackingMsg.AVG_PROTEIN, week.proteinTarget)
        Average(Modifier.weight(1f), averages?.fibreG?.let { "$it g" }, MaterialTheme.appColors.fibre, TrackingMsg.AVG_FIBRE, week.fibreTarget)
    }
    Text(
        when (averages?.days) {
            null -> t(TrackingMsg.AVERAGES_NONE)
            1 -> t(TrackingMsg.AVERAGES_ONE)
            else -> t(TrackingMsg.AVERAGES_MANY, averages.days)
        },
        style = smallPrint(),
    )
}

/** One average: its [value] (a dash when there is no full day) over what it is of and, when there is one, its [target]. */
@Composable
private fun Average(modifier: Modifier, value: String?, color: Color, what: TrackingMsg, target: Int?) {
    val t = LocalStrings.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value ?: "–", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color).numeric())
        Text(target?.let { t(TrackingMsg.AVG_WITH_TARGET, t(what), it) } ?: t(what), style = smallPrint().numeric())
    }
}
