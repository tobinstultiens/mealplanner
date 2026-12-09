package dev.tobins.mealplanner.app.prices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import dev.tobins.mealplanner.api.Offer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.PriceVerdict
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.CommonMsg

/**
 * The verdict's few words ([chipText]) under an offer's deal, or nothing while there is nothing to say. A real deal
 * is in the theme's primary colour and bold, every other verdict in the plain colour of small print: the words say
 * which it is, in dark mode and to a colour-blind eye as well, and only the one worth acting on stands out.
 */
@Composable
internal fun VerdictLabel(verdict: PriceVerdict?, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    val text = verdict?.chipText(LocalStrings.current) ?: return
    val good = verdict.tone == VerdictTone.GOOD
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.labelMedium,
        color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = if (good) FontWeight.Bold else FontWeight.Normal,
        textAlign = textAlign,
    )
}

/** "Not this ingredient" under an offer (issue 316): one tap and no question, as the snackbar that follows has Undo. */
@Composable
internal fun NotThisIngredientButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(LocalStrings.current(CommonMsg.NOT_THIS_INGREDIENT)) }
}

/**
 * The verdict at length: its line ([line]; "Too new to judge (2 of 56 days)" while the history is short), what else it
 * knows ([notes]), and the latest earlier offers of the pack, each with its dates, deal and value.
 */
@Composable
internal fun VerdictDetail(verdict: PriceVerdict, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(verdict.line(t), style = MaterialTheme.typography.bodyMedium)
        verdict.notes(t).forEach { Text(it, style = small, color = quiet) }
        if (verdict.earlier.isNotEmpty()) {
            Text(t(PricesMsg.VERDICT_EARLIER), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = quiet)
            verdict.earlier.forEach { Text(it.historyLine(verdict.measure, t), style = small, color = quiet) }
        }
    }
}
