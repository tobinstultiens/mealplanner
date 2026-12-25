package dev.tobins.mealplanner.app.shopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.shortName

/**
 * The stores the account shops at, which the planner uses too; the last one stays on, as the list
 * needs at least one. The note under them says so, and what the savings are measured against.
 */
@Composable
fun ShopsInUse(
    shops: Set<Store>,
    onChange: (Set<Store>) -> Unit,
    modifier: Modifier = Modifier.padding(horizontal = Spacing.ScreenEdge, vertical = Spacing.Tight),
) {
    val t = LocalStrings.current
    Column(modifier) {
        Text(t(ShoppingMsg.STORES_I_SHOP_AT), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Store.entries.forEach { store ->
                FilterChip(
                    selected = store in shops,
                    onClick = { if (store !in shops) onChange(shops + store) else if (shops.size > 1) onChange(shops - store) },
                    label = { Text(store.shortName()) },
                )
            }
        }
        Text(t(ShoppingMsg.SHOPS_NOTE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The amounts one can choose from, in euros; 0 makes every offer count. */
private val leastSavings = listOf(0.0, 2.0, 5.0, 10.0)

/**
 * From what saving on the shopping list an extra store is worth the trip (issue 786): one of a few amounts, and [euros] too
 * when it is another, set by other means, so that what counts is always the one selected. The note under them says that the store
 * that saves most counts whatever is chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtraStoreFrom(euros: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    Column(modifier) {
        Text(t(ShoppingMsg.EXTRA_STORE_FROM), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (leastSavings + euros).distinct().sorted().forEach { amount ->
                FilterChip(selected = amount == euros, onClick = { if (amount != euros) onChange(amount) }, label = { Text(leastSavingText(amount, t)) })
            }
        }
        Text(
            t(if (euros == 0.0) ShoppingMsg.EXTRA_STORE_ANY_NOTE else ShoppingMsg.EXTRA_STORE_NOTE),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** `Every offer`, `From €5`, `From €7.50`. */
private fun leastSavingText(euros: Double, strings: Strings): String =
    if (euros == 0.0) strings(ShoppingMsg.EXTRA_STORE_ANY)
    else strings(ShoppingMsg.EXTRA_STORE_AMOUNT, formatEuro(euros, strings.locale).removeSuffix("${strings.locale.decimalSeparator}00"))
