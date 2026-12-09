package dev.tobins.mealplanner.app.shopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import dev.tobins.mealplanner.app.ui.Spacing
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
