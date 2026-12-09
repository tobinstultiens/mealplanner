package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ingredients.ChosenFood
import dev.tobins.mealplanner.app.ingredients.FoodScreen
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.dayLabel
import kotlinx.serialization.Serializable

/*
 * Food eaten outside the plan, picked from the catalogue in an amount (issue 362) or typed. The server counts a food when it
 * is logged or its amount changed, and the entry keeps those numbers. README, "Food eaten outside the plan".
 */

/** The log's food screen on [date], with [entry] when it opens a logged food to change, or none for a food to add. */
@Serializable
data class LogFoodPlace(val date: String, val entry: LogEntry? = null)

/**
 * A food eaten on [LogFoodPlace.date] outside the plan (issue 362), picked on the [FoodScreen] under "Also eaten" and the
 * day; for a logged food, under "Change food": what it counted, its amount and unit to change, which the server
 * recounts, and removing the entry. [onDone] gets the day as the server answers the change.
 */
@Composable
fun LogFoodScreen(api: ApiClient, place: LogFoodPlace, onBack: () -> Unit, onDone: (DayView) -> Unit) {
    val t = LocalStrings.current
    val entry = place.entry
    val food = entry?.food
    val state = remember(api, place) { LogFoodState(api.logFoodServer(), place) }
    FoodScreen(
        api, t(if (entry == null) CommonMsg.ALSO_EATEN else TrackingMsg.LOG_CHANGE_FOOD_TITLE), dayLabel(place.date, t.locale),
        food?.ingredientId?.let { ChosenFood(it, food.name, food.amount, food.unit, entry.kcal, entry.proteinG) }, onBack,
        save = state::save,
        remove = state::remove,
        onDone = onDone,
    )
}
