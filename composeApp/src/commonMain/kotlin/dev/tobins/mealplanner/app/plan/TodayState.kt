package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.StandardMeal
import dev.tobins.mealplanner.api.StandardMeals
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.followedDate
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.mondayOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What Today loads, sends and shows while that runs or fails; the composable draws what is here and tells it what the
 * person did. A plain class in the screen's own [scope], as [PlanState] is, with [Place] saved for a re-created activity;
 * what it loaded stays in the [memory].
 *
 * It holds the day shown ([date]) and the day that was today when the screen last looked ([today]), which the shown day
 * follows when it moves on ([followedDate]); the day ([day]), the shown week's standard meals ([standard], offered under
 * a skipped meal) and my recipes ([myRecipes], for the photos). Which dialog is open and the food screen of the log
 * stay with the composable.
 *
 * A change goes to the server at once, as the person made it, and then the day is loaded again ([reloads]); what went
 * wrong is said with [say]. Several may run together. Choosing a standard meal is the exception: while one is sent
 * ([placing]) a second is refused, as the server would answer it with a 409. A failed refresh keeps what was shown
 * (see [LoadState.refresh]).
 *
 * The changes run beside each other in the app's [changes] ([ChangeQueue.alongside]), which outlive the screen (issue
 * 433): one made just before the person leaves, or before the phone turns, is sent all the same, and the Today made again
 * after a turn asks for the day once it has been answered.
 */
internal class TodayState(
    private val server: TodayServer,
    private val scope: CoroutineScope,
    /** Today's changes on their way, which outlive this screen ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
    private val changes: ChangeQueue,
    private val memory: ScreenMemory,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place,
) {
    /** What the screen keeps for a re-created activity: the day that was today when it last looked and the day shown. */
    data class Place(val today: String, val date: String)

    /** The day that was today when the screen last looked; [date] follows it when it moves on. */
    var today: String by mutableStateOf(place.today)
        private set

    /** The ISO date of the day shown. */
    var date: String by mutableStateOf(place.date)
        private set

    /** The shown day as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]; another day has its own. */
    var loaded: LoadState<DayView> by mutableStateOf(LoadState(memory, dayKey(place.date)))
        private set

    /** What the screen shows of the day: the spinner, the day, or why there is none. */
    val day: Load<DayView> get() = loaded.value

    /** The Monday of the week shown, whose standard meals are asked for. */
    val week: String get() = mondayOf(date)

    /** The shown week's standard meals; null until known and from a server from before them. */
    var standard: StandardMeals? by mutableStateOf(null)
        private set

    /** True while a chosen standard meal is being sent: its chips wait, as a second tap would be a second request. */
    var placing: Boolean by mutableStateOf(false)
        private set

    /** My recipes, null until they are known: the screen works without them, only its photos wait. */
    var myRecipes: List<RecipeSummary>? by mutableStateOf(null)
        private set

    /** How often the day is to be loaded again: after a change, or when the person asked to retry. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    val place: Place get() = Place(today, date)

    /** Loads again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** Shows the day [other], which the person stepped to. */
    fun show(other: String) {
        if (other == date) return
        val oldWeek = week
        date = other
        loaded = LoadState(memory, dayKey(other))
        if (week != oldWeek) standard = null
    }

    /**
     * Notices that the day that is today has moved on (the app was open past midnight): the day shown follows it when it
     * was today. True when it moved, so that the screen shows it from its top.
     */
    fun followToday(now: String): Boolean {
        if (now == today) return false
        show(followedDate(today, date, now))
        today = now
        return true
    }

    /** Shows [answered], the day as the food screen of the log answered a change. */
    fun showDay(answered: DayView) {
        loaded.value = Load.Ready(answered)
    }

    /** Whether changes made on Today before it was made again were on their way when it was: its first load waits for them. */
    private var behindEarlier = changes.busy

    /**
     * Asks for the shown day again behind what is shown; a failure keeps it (see [LoadState.refresh]). Today made again
     * while the changes made before are on their way asks after them, as their answers went to the Today that was left.
     */
    suspend fun refresh() {
        val shown = date
        if (behindEarlier) {
            changes.afterThoseMade { loaded.refresh { server.day(shown) } }
            behindEarlier = false
        } else {
            loaded.refresh { server.day(shown) }
        }
    }

    /** Asks for the shown week's standard meals again; a failure keeps those shown. */
    suspend fun refreshStandard() {
        (load { server.standardMeals(week) } as? Load.Ready)?.let { standard = it.value }
    }

    /** Loads my recipes for their photos; a failure leaves the screen as it is. */
    suspend fun loadMyRecipes() {
        runCatching { server.myRecipes() }.onSuccess { myRecipes = it }
    }

    /** Marks [meal] of [day] as [status]. */
    fun setStatus(day: DayView, meal: PlannedMeal, status: MealStatus) =
        change { server.setMealStatus(day.weekStart, day.dayIndex, meal.slot, status) }

    /** Takes the entry [id] out of what was also eaten. */
    fun removeLog(id: Long) = change { server.deleteLog(id) }

    /** Logs something eaten beside the plan on the shown day, typed with its numbers. */
    fun logFood(description: String, kcal: Double, protein: Double) =
        change { server.logFood(LogEntry(date = date, description = description, kcal = kcal, proteinG = protein)) }

    /** Types [entry] over with new numbers. */
    fun retype(entry: LogEntry, description: String, kcal: Double, protein: Double) =
        change { server.retypeLog(entry.id, LogTextInput(description, kcal, protein)) }

    /**
     * Puts the standard meal [choice] in the place of [meal], skipped on [day]. A second choice made while one is sent
     * is dropped, and what the choice made staples again is said so that the shopping list's restock is not a surprise.
     */
    fun pickStandard(day: DayView, meal: PlannedMeal, choice: StandardMeal) {
        if (placing) return
        change {
            placing = true
            try {
                // Today's and a past day's meal was eaten: that is why it is picked here.
                val chosen = server.chooseStandard(day.weekStart, day.dayIndex, meal.slot, choice.recipeId, eaten = day.date <= today)
                if (chosen.addedStaples.isNotEmpty()) scope.launch { say(strings()(PlanMsg.STANDARD_RESTOCK, chosen.addedStaples.joinToString(", "))) }
            } finally {
                placing = false
            }
        }
    }

    /**
     * Runs a change at once and then loads the day again, saying a failure. The change outlives the screen; what follows
     * it is the screen's, and is left once the person has left it. One that got no answer in time may have been made all
     * the same (issue 437): the day is asked for before that is said ([showSaved]).
     */
    private fun change(action: suspend () -> Unit) {
        changes.alongside {
            val failed = (load(action) as? Load.Failed)?.let { changeFailure(it) { showSaved() } }
            if (scope.isActive) {
                scope.launch {
                    failed?.let { say(it) }
                    reload()
                }
            }
        }
    }

    /**
     * Asks for the shown day again, straight from the change: [refresh] may wait for the changes on their way, this one
     * among them. Answers whether the day was answered.
     */
    private suspend fun showSaved(): Boolean {
        val shown = date
        return loaded.refresh { server.day(shown) }
    }

    companion object {
        /** The place the screen starts at: [now], the day that is today. */
        fun start(now: String) = Place(now, now)

        /** Saves [Place] as values Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> TodayState): Saver<TodayState, Any> = listSaver(
            save = { listOf(it.place.today, it.place.date) },
            restore = { saved -> create(Place(saved[0], saved[1])) },
        )

        private fun dayKey(date: String) = "day:$date"
    }
}
