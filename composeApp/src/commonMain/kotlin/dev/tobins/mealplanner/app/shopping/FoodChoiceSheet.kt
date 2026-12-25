package dev.tobins.mealplanner.app.shopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.named
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.ChoiceSheet
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.SheetColumn
import dev.tobins.mealplanner.app.ui.SheetHeader
import dev.tobins.mealplanner.app.ui.SheetRow
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.failureSentence

/**
 * The sheet "Which food is …?" of a row of a line linked to no food (issue 795): one of the account's foods is chosen for it,
 * and then the sheet says what that changes before it is done ([ShoppingSession.linkFood]).
 */
@Composable
internal fun FoodChoiceSheet(row: ShoppingRow, session: ShoppingSession, onDismiss: () -> Unit) {
    LaunchedEffect(session) { session.loadFoods() }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    val food = (session.foods as? Load.Ready)?.value?.firstOrNull { it.id == chosen }
    ChoiceSheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (food == null) {
                FoodChoice(row, session.foods, query, { query = it }, session.canChangeExtras, onRetry = session::loadFoods, onChoose = { chosen = it.id }, onDismiss)
            } else {
                FoodChosen(row, food, session.canChangeExtras, onConfirm = { onDismiss(); session.linkFood(row.key, food) }, onAnother = { chosen = null }, onDismiss)
            }
        }
    }
}

/**
 * The sheet's first step, apart from the sheet so that a picture shows it on its own: the search in the account's [foods], and
 * before a word is typed the likely ones ([likelyFoods]). Not [online] it says why nothing can be chosen.
 */
@Composable
internal fun FoodChoice(
    row: ShoppingRow,
    foods: Load<List<Ingredient>>,
    query: String,
    onQuery: (String) -> Unit,
    online: Boolean,
    onRetry: () -> Unit,
    onChoose: (Ingredient) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalStrings.current
    SheetColumn {
        Title(t(ShoppingMsg.WHICH_FOOD_NAMED, row.name), onDismiss)
        val typed = query.trim().length >= 2
        if (!online) {
            Explanation(t(ShoppingMsg.LINK_NEEDS_CONNECTION))
            return@SheetColumn
        }
        // Gone once a name is typed: on a small phone with a large font what is found would be behind the keyboard.
        if (!typed) Explanation(t(ShoppingMsg.WHICH_FOOD_WHY))
        when (foods) {
            Load.Loading -> Explanation(t(CommonMsg.LOADING))
            is Load.Failed -> {
                Explanation(failureSentence(foods, ShoppingMsg.WHICH_FOOD_LOAD_FAILED))
                TextButton(onRetry, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(t(ShoppingMsg.RETRY)) }
            }
            is Load.Ready -> {
                val found = if (typed) foods.value.named(query).take(MAX_FOUND) else likelyFoods(row.unlinkedText.orEmpty(), foods.value)
                AppTextField(
                    query, onQuery,
                    Modifier.fillMaxWidth(),
                    onCard = true,
                    description = t(ShoppingMsg.WHICH_FOOD_SEARCH),
                    placeholder = { Text(t(ShoppingMsg.WHICH_FOOD_SEARCH)) },
                    singleLine = true,
                    keyboardOptions = Typing.Plain.copy(imeAction = ImeAction.Search),
                )
                if (!typed && found.isNotEmpty()) {
                    Text(
                        t(ShoppingMsg.WHICH_FOOD_LIKELY),
                        Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (typed && found.isEmpty()) Explanation(t(ShoppingMsg.WHICH_FOOD_NONE), Modifier.padding(top = 10.dp))
                Column { found.forEach { food -> SheetRow(food.name, detail = null) { onChoose(food) } } }
            }
        }
    }
}

/** The sheet's second step: what choosing [food] for the row changes, on the list and in the recipes, and the buttons to do it or go back. */
@Composable
internal fun FoodChosen(row: ShoppingRow, food: Ingredient, online: Boolean, onConfirm: () -> Unit, onAnother: () -> Unit, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    SheetColumn {
        Title(t(ShoppingMsg.LINK_IS, row.name, food.name), onDismiss)
        Explanation(t(ShoppingMsg.LINK_ON_THE_LIST, food.name))
        Explanation(t(ShoppingMsg.LINK_IN_RECIPES, row.name, food.name))
        if (!online) Explanation(t(ShoppingMsg.LINK_NEEDS_CONNECTION))
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(onConfirm, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = online) { Text(t(ShoppingMsg.LINK_CHOOSE), textAlign = TextAlign.Center) }
            SecondaryButton(onAnother, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t(ShoppingMsg.LINK_ANOTHER), textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun Title(text: String, onDismiss: () -> Unit) =
    SheetHeader(text, onDismiss, MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))

/** A sentence of the sheet, muted under its title. */
@Composable
private fun Explanation(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** What the bar with "Undo" says was chosen; a food that is probably at home is no row to buy, so the bar says where it went. */
internal fun LinkDone.text(strings: Strings): String = strings(if (atHome) ShoppingMsg.LINK_DONE_AT_HOME else ShoppingMsg.LINK_DONE, food)

/** At most this many foods a search shows; typing on narrows them. */
private const val MAX_FOUND = 20
