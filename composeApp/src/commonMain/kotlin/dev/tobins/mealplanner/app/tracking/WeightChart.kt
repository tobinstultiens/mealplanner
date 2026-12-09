package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.dayMonthLabel
import dev.tobins.mealplanner.app.ui.daysBetween
import dev.tobins.mealplanner.app.ui.formatAmount
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/*
 * The chart is drawn in the design's own units (docs/design/redesign/Progress.dc.html): a plot 326 wide and 150 high,
 * value labels in a gutter of 36 on the left, the grid between y = 10 and y = 130 and the dates under it. It scales
 * with the card's width.
 */
private const val VIEW_WIDTH = 326f
private const val VIEW_HEIGHT = 150f
private const val GUTTER = 36f
private const val RIGHT = 322f
private const val TOP = 10f
private const val BOTTOM = 130f
private const val FIRST_DOT = 43f
private const val LAST_DOT = 320f

/** The steps a grid line may be apart, in kg, the smallest first. */
private val Steps = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 20.0)

/** The grid the weights fit in: the lowest and highest line and how far apart the lines are. */
internal class WeightGrid(val low: Double, val high: Double, val step: Double) {
    val lines: List<Double> get() = generateSequence(low) { (it + step).takeIf { next -> next <= high + 1e-9 } }.toList()

    companion object {
        /** The grid for the readings of [entries]: round kg values, three intervals or fewer, a little room around the data. */
        fun of(entries: List<WeightEntry>): WeightGrid {
            val min = entries.minOf { minOf(it.kg, it.trendKg) } - 0.1
            val max = entries.maxOf { maxOf(it.kg, it.trendKg) } + 0.1
            val step = Steps.firstOrNull { ceil(max / it) - floor(min / it) <= 3 } ?: Steps.last()
            return WeightGrid(floor(min / step) * step, ceil(max / step) * step, step)
        }
    }
}

/**
 * Weight over time: each weighing as a grey dot, the smoothed trend as the green line. One series, so the caption
 * names both and no legend is needed. Touch or drag across the chart to read a single day.
 */
@Composable
internal fun WeightChart(entries: List<WeightEntry>) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    val lineColor = colors.greenText
    val dotColor = colors.weighIn
    val gridColor = colors.divider
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    var selected by remember(entries) { mutableStateOf<Int?>(null) }

    val grid = remember(entries) { WeightGrid.of(entries) }
    // Position along the time axis: days since the first weighing, so gaps show as gaps.
    val days = remember(entries) { entries.map { daysBetween(entries.first().date, it.date) } }
    val span = days.last().coerceAtLeast(1)

    /** The weighing closest in time to a position given as a fraction of the way from the first dot to the last. */
    fun nearest(fraction: Float): Int {
        val day = fraction.coerceIn(0f, 1f) * span
        return days.indices.minBy { abs(days[it] - day) }
    }

    val description = t(TrackingMsg.CHART_DESCRIPTION, kg(entries.first().trendKg, t.locale), kg(entries.last().trendKg, t.locale))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(VIEW_WIDTH / VIEW_HEIGHT)
                .semantics { contentDescription = description }
                .pointerInput(entries) {
                    val unit = size.width / VIEW_WIDTH
                    detectTapGestures { selected = nearest((it.x - FIRST_DOT * unit) / ((LAST_DOT - FIRST_DOT) * unit)) }
                }
                .pointerInput(entries) {
                    val unit = size.width / VIEW_WIDTH
                    detectDragGestures(onDragEnd = { selected = null }) { change, _ ->
                        selected = nearest((change.position.x - FIRST_DOT * unit) / ((LAST_DOT - FIRST_DOT) * unit))
                    }
                },
        ) {
            val unit = size.width / VIEW_WIDTH
            fun x(index: Int) = (FIRST_DOT + (LAST_DOT - FIRST_DOT) * days[index] / span) * unit
            fun y(value: Double) = ((BOTTOM - (BOTTOM - TOP) * ((value - grid.low) / (grid.high - grid.low))) * unit).toFloat()

            // The grid, with a value label in the gutter at each line.
            for (value in grid.lines) {
                drawLine(gridColor, Offset(GUTTER * unit, y(value)), Offset(RIGHT * unit, y(value)), strokeWidth = 1.dp.toPx())
                val label = measurer.measure(formatAmount(value, t.locale), labelStyle)
                drawText(label, topLeft = Offset(0f, y(value) - label.size.height / 2))
            }
            val firstLabel = measurer.measure(dayMonthLabel(entries.first().date, t.locale), labelStyle)
            val lastLabel = measurer.measure(dayMonthLabel(entries.last().date, t.locale), labelStyle)
            val labelTop = (VIEW_HEIGHT * unit - firstLabel.size.height).coerceAtLeast((BOTTOM + 4) * unit)
            drawText(firstLabel, topLeft = Offset(GUTTER * unit, labelTop))
            drawText(lastLabel, topLeft = Offset(RIGHT * unit - lastLabel.size.width, labelTop))

            entries.forEachIndexed { index, entry -> drawCircle(dotColor, radius = 3.dp.toPx(), center = Offset(x(index), y(entry.kg))) }

            val path = Path()
            entries.forEachIndexed { index, entry ->
                if (index == 0) path.moveTo(x(index), y(entry.trendKg)) else path.lineTo(x(index), y(entry.trendKg))
            }
            drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            selected?.let { index ->
                drawLine(gridColor, Offset(x(index), TOP * unit), Offset(x(index), BOTTOM * unit), strokeWidth = 1.dp.toPx())
                drawCircle(lineColor, radius = 5.dp.toPx(), center = Offset(x(index), y(entries[index].trendKg)))
            }
        }
        Text(
            selected?.let { entries[it] }?.let { t(TrackingMsg.CHART_SELECTED, dayLabel(it.date, t.locale), kg(it.kg, t.locale), kg(it.trendKg, t.locale)) }
                ?: t(TrackingMsg.CHART_CAPTION),
            style = smallPrint(),
        )
    }
}
