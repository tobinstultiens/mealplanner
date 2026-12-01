package dev.tobins.mealplanner.app.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ingredients
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load

/**
 * Searches the account's ingredients for one to add, under [title]; those in [left] are left out, as they have a
 * line of their own. A failure to load them is said in place of the list. It loads the catalogue itself and is shared by
 * the Adjust screen and the recipe's toppings, so it has no state class yet (see `docs/architecture.md`).
 */
@Composable
internal fun IngredientPicker(api: ApiClient, title: String, left: Set<Long>, onDismiss: () -> Unit, onPick: (Ingredient) -> Unit) {
    val t = LocalStrings.current
    var catalogue by remember { mutableStateOf<Load<List<Ingredient>>>(Load.Loading) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { catalogue = load { api.ingredients() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                OutlinedTextField(query, { query = it }, label = { Text(t(CommonMsg.SEARCH_INGREDIENTS)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                when (val all = catalogue) {
                    Load.Loading -> Text(t(CommonMsg.LOADING))
                    is Load.Failed -> Text(failureSentence(all), color = MaterialTheme.colorScheme.error)
                    is Load.Ready -> {
                        val shown = ingredientsMatching(all.value, query, left)
                        if (shown.isEmpty()) Text(t(PlanMsg.ADJUST_NO_MATCH), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(shown, key = { it.id }) { ingredient ->
                                Text(
                                    ingredient.name,
                                    Modifier.fillMaxWidth().clickable { onPick(ingredient) }.padding(vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}
