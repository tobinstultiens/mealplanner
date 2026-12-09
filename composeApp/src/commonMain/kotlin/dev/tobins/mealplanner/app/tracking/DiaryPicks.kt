package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.saveText
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.SoftButton
import dev.tobins.mealplanner.app.ui.appColors
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The week's dinner picks under the diary's timeline (issue 473), as `docs/design/redesign/Main.dc.html` draws them: a title
 * with "Pick more", a line saying no day is attached, and a card with a row per pick that still has a serving to eat.
 */

/**
 * The block of the week's picks. [onOpenRecipe] opens the recipe of a pick, [onPickMore] the Recipes tab and [onLog] logs one
 * serving of a pick on the shown day. Without a pick to eat the card gives way to a line saying why, so that "Pick more"
 * is still the way on.
 */
@Composable
internal fun PicksBlock(state: DiaryState, onOpenRecipe: (Long) -> Unit, onPickMore: () -> Unit) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Until the week's picks are known (or when they cannot be had and none was kept) the day stands alone.
    if (!state.picksKnown) return
    val picks = state.picks
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(t(TrackingMsg.PICKS_TITLE), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
            Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onPickMore).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
                Text(t(TrackingMsg.PICKS_MORE), style = diaryText(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText)
            }
        }
        Text(t(TrackingMsg.PICKS_NOTE), style = diaryText(13), color = muted)
        if (picks.isEmpty()) {
            val none = state.picksAreNone
            Text(t(if (none) TrackingMsg.PICKS_NONE else TrackingMsg.PICKS_ALL_EATEN), style = diaryText(13, FontWeight.SemiBold), color = muted)
        } else {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    for (pick in picks) PickRow(pick, onOpen = { onOpenRecipe(pick.pick.recipe.recipeId) }, onLog = { state.logPick(pick.pick) })
                }
            }
        }
    }
}

/** A pick: its name, its numbers and what eating a serving leaves, and "Log". A tap on the text opens the recipe. */
@Composable
private fun PickRow(pick: DiaryPick, onOpen: () -> Unit, onLog: () -> Unit) {
    val t = LocalStrings.current
    val recipe = pick.pick.recipe
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpen),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Text(recipe.title, style = diaryText(15, FontWeight.SemiBold))
            pickNumbers(pick, t)?.let { Text(it, style = diaryText(13), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            leavesLine(pick, t)?.let { Text(it, style = diaryText(12, FontWeight.SemiBold)) }
        }
        SoftButton(onLog, Modifier.semantics { contentDescription = t(TrackingMsg.PICK_LOG_LABEL, recipe.title) }) {
            Text(t(TrackingMsg.PICK_LOG), style = diaryText(14, FontWeight.Bold))
        }
    }
}

/** "610 kcal · 52 g protein · 9 g fibre": what a serving gives, as far as it is known; null when none of it is. */
internal fun pickNumbers(pick: DiaryPick, t: Strings): String? {
    val recipe = pick.pick.recipe
    return listOfNotNull(
        recipe.kcal?.let { t(TrackingMsg.ENTRY_KCAL, it.roundToInt()) },
        recipe.proteinG?.let { t(TrackingMsg.PICK_PROTEIN, it.roundToInt()) },
        recipe.fibreG?.let { t(TrackingMsg.PICK_FIBRE, it.roundToInt()) },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** What the day has left after a serving of [pick] (or how much over), then what the offers save on it: the green and the offer's own colour. */
@Composable
private fun leavesLine(pick: DiaryPick, t: Strings): AnnotatedString? {
    val colors = MaterialTheme.appColors
    val leavesColor = if (pick.over) MaterialTheme.colorScheme.error else colors.greenText
    val leaves = pick.left?.let { if (it >= 0) t(TrackingMsg.PICK_LEAVES, it) else t(TrackingMsg.PICK_OVER, abs(it)) }
    val deal = pick.pick.recipe.saveText(t)
    if (leaves == null && deal == null) return null
    return buildAnnotatedString {
        withStyle(SpanStyle(color = leavesColor)) { append(leaves.orEmpty()) }
        if (leaves != null && deal != null) withStyle(SpanStyle(color = leavesColor)) { append(" · ") }
        withStyle(SpanStyle(color = colors.offer)) { append(deal.orEmpty()) }
    }
}
