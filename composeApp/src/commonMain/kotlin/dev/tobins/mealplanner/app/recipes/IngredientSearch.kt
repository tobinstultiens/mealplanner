package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.Language
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.fromOpenFoodFacts
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.nutrition.Values
import dev.tobins.mealplanner.nutrition.values
import kotlin.math.roundToLong
import dev.tobins.mealplanner.app.ui.AppTextField

/**
 * What a search for [query] finds ([found]), with the NEVO foods asked of the server after a pause in typing; and the
 * failure of that request, if it failed. The account's own ingredients are found at once.
 */
@Composable
internal fun rememberFound(api: ApiClient, catalogue: List<Ingredient>, query: String): Pair<List<Found>, Load.Failed?> {
    val search = remember(api) { FoodSearchState(api.foodSearchServer()) }
    LaunchedEffect(query) { search.search(query) }
    return found(catalogue, search.foods, query) to search.failed
}

/**
 * The search field for an ingredient to add, and under it what it found ([found]), each picked with a tap. With
 * [onNewProduct], the last row makes a new product named as typed (issue 354): what was meant may be found by nothing.
 * In the sheet that chooses a row's food ([inSheet], issue 534) the field has no label or hint of its own (the sheet's
 * title asks), and [detail] may say what a found food would count in the row instead of what 100 g of it has.
 */
@Composable
internal fun IngredientSearch(
    query: String,
    onQuery: (String) -> Unit,
    found: List<Found>,
    failed: Load.Failed?,
    enabled: Boolean,
    onNewProduct: ((String) -> Unit)? = null,
    inSheet: Boolean = false,
    detail: (Found) -> String? = { null },
    onPick: (Found) -> Unit,
) {
    val t = LocalStrings.current
    var typing by remember { mutableStateOf(false) }
    // What it found shows below the field, where the keyboard would cover it on a phone: brought into view as it comes.
    Column(Modifier.keptInView(typing && found.isNotEmpty(), found)) {
        AppTextField(
            query, onQuery,
            description = if (inSheet) t(RecipesMsg.EDITOR_SEARCH_FOOD) else null,
            label = if (inSheet) null else ({ Text(t(RecipesMsg.EDITOR_ADD_INGREDIENT)) }),
            supportingText = if (inSheet) null else ({ Text(t(RecipesMsg.EDITOR_SEARCH_HINT)) }),
            singleLine = true,
            keyboardOptions = Typing.Plain,
            modifier = Modifier.fillMaxWidth().onFocusChanged { typing = it.isFocused },
        )
        failed?.let { Text(failureSentence(it, RecipesMsg.EDITOR_SEARCH_FAILED), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (query.trim().length >= 2 && found.isEmpty() && failed == null) {
            Text(t(RecipesMsg.EDITOR_NOTHING_FOUND), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        found.forEach { FoundRow(it, alsoNamed(it, query, t.language), enabled, detail(it)) { onPick(it) } }
        val name = query.trim()
        if (onNewProduct != null && name.length >= 2) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = enabled) { onNewProduct(name) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
            ) {
                Text(t(RecipesMsg.NEW_PRODUCT_NAMED, name), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * One thing a search found: its name, and what 100 g or 100 ml of it has, or the [detail] given; a NEVO food says it is
 * new to the account, and the name it was found by comes first when the row's name is not it ([alsoNamed]).
 */
@Composable
private fun FoundRow(found: Found, alsoNamed: String?, enabled: Boolean, detail: String?, onPick: () -> Unit) {
    val t = LocalStrings.current
    val (name, counted) = when (found) {
        is Found.Mine -> found.ingredient.name to found.ingredient.values
        is Found.NewFood -> found.food.let { (if (t.language == Language.DUTCH) it.nameNl else it.nameEn) to Values(it.basis, it.per100) }
    }
    // Open Food Facts' values are credited wherever they are shown, as its licence asks.
    val credit = "Open Food Facts".takeIf { found is Found.Mine && fromOpenFoodFacts(found.ingredient.label?.source) }
    val values = listOfNotNull(detail ?: counted?.let { per100Text(it, t) } ?: t(CommonMsg.FOUND_NO_NUTRITION), credit).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onPick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(alsoNamed, t(RecipesMsg.FOUND_NEW).takeIf { found is Found.NewFood }, values).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.numeric(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

/** `165 kcal · 31 g protein per 100 g`, or per 100 ml for what is counted so: the values of a label or of a NEVO food. */
internal fun per100Text(values: Values, t: Strings): String =
    t(RecipesMsg.FOUND_PER_100, (values.per100.kcal ?: 0.0).roundToLong(), (values.per100.proteinG ?: 0.0).roundToLong(), per100(values.basis))

/** `100 g`, or `100 ml` for what is counted per volume. */
internal fun per100(basis: FoodBasis): String = if (basis == FoodBasis.PER_100_ML) "100 ml" else "100 g"
