package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.MealFoodInput

/**
 * What the log's food screen of [place] sends. The screen it sits in ([dev.tobins.mealplanner.app.ingredients.FoodScreen])
 * shows a failure and leaves itself as it is, so what the server throws is thrown on; the day the server answers goes to
 * that screen's `onDone`.
 */
internal class LogFoodState(private val server: LogFoodServer, private val place: LogFoodPlace) {
    /** Logs [sent] on the day, or for a logged food changes it to [sent]. */
    suspend fun save(sent: MealFoodInput): DayView {
        val entry = place.entry ?: return server.logPickedFood(LogFoodInput(place.date, sent.ingredientId, sent.amount, sent.unit))
        return server.changeLoggedFood(entry.id, sent)
    }

    /** Takes the logged food out of the log and asks for the day as it is then. */
    suspend fun remove(): DayView {
        server.deleteLog(checkNotNull(place.entry).id)
        return server.day(place.date)
    }
}
