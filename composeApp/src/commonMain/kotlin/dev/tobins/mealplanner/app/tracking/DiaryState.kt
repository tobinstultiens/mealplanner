package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.followedDate
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The four nutrients the diary's bars show, in the order it draws them. */
enum class Nutrient { PROTEIN, FIBRE, CARBS, FAT }

/**
 * One nutrient eaten in a day, in whole grams, against its [target]: null when the profile sets none (carbs and fat are
 * empty until set by hand, and a server from before fibre counted sends no fibre target).
 */
data class NutrientBar(val nutrient: Nutrient, val eaten: Int, val target: Int?) {
    /** How full the bar is, 0 to 1: empty without a target, full when the target is reached or passed. */
    val fraction: Float get() = fractionOf(eaten, target)
}

/**
 * What the ring and the bars of a day say: kcal [eaten] against the [target] (null until a profile exists), and the
 * four [bars]. All in whole numbers, so that what is shown adds up: [left] is the target minus the eaten as shown.
 */
data class DayNumbers(val eaten: Int, val target: Int?, val bars: List<NutrientBar>) {
    /** The kcal left today; negative when over the target; null without a target. */
    val left: Int? get() = target?.let { it - eaten }

    /** Whether more was eaten than the target. */
    val over: Boolean get() = (left ?: 0) < 0

    /** How much of the ring is filled, 0 to 1. */
    val ring: Float get() = fractionOf(eaten, target)
}

private fun fractionOf(eaten: Int, target: Int?): Float =
    if (target == null || target <= 0) 0f else (eaten.toFloat() / target).coerceIn(0f, 1f)

/** What the ring and the bars say of this day. */
fun DiaryDay.numbers(): DayNumbers = DayNumbers(
    eaten = eaten.kcal.roundToInt(),
    target = targets?.kcal,
    bars = listOf(
        NutrientBar(Nutrient.PROTEIN, eaten.proteinG.roundToInt(), targets?.proteinG),
        NutrientBar(Nutrient.FIBRE, eaten.fibreG.roundToInt(), targets?.fibreG),
        NutrientBar(Nutrient.CARBS, eaten.carbsG.roundToInt(), targets?.carbsG),
        NutrientBar(Nutrient.FAT, eaten.fatG.roundToInt(), targets?.fatG),
    ),
)

/** The kcal these entries add up to, for a group's line; an entry that does not know its kcal adds nothing. */
fun List<DiaryEntry>.kcalSum(): Int = sumOf { it.kcal ?: 0.0 }.roundToInt()

/** The grams of protein these entries add up to, as [kcalSum]. */
fun List<DiaryEntry>.proteinSum(): Int = sumOf { it.proteinG ?: 0.0 }.roundToInt()

/** [text] as the `HH:mm` the server takes (`7:30` and `07:30` both), or null when it is no time of day. */
fun entryTime(text: String): String? {
    val parts = text.trim().split(':')
    if (parts.size != 2 || parts[0].length !in 1..2 || parts[1].length != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return "${hour.toString().padStart(2, '0')}:${parts[1]}"
}

/**
 * What the diary loads, sends and shows while that runs or fails; the composable draws what is here and tells it what
 * the person did. A plain class in the screen's own [scope], with [Place] saved for a re-created activity; what it loaded
 * stays in the [memory].
 *
 * It holds the day shown ([date]) and the day that was today when the screen last looked ([today]), which the shown day
 * follows when it moves on ([followedDate]), and the shown day ([day]). The strip of the week's days needs the kcal of the
 * other six, which are asked for one by one behind the shown one ([refreshWeek]); one that cannot be had leaves its bar empty.
 *
 * A change of an entry goes to the server at once, in the app's [changes] ([ChangeQueue.alongside]), which outlive the
 * screen (issue 433); the day the server answers is shown, and what went wrong is said with [say]. A failed refresh
 * keeps what was shown (see [LoadState.refresh]).
 */
internal class DiaryState(
    private val server: DiaryServer,
    private val scope: CoroutineScope,
    /** The diary's changes on their way, which outlive this screen ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
    private val changes: ChangeQueue,
    private val memory: ScreenMemory,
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
    var loaded: LoadState<DiaryDay> by mutableStateOf(LoadState(memory, dayKey(place.date)))
        private set

    /** What the screen shows of the day: the spinner, the day, or why there is none. */
    val day: Load<DiaryDay> get() = loaded.value

    /** The ring's and the bars' numbers of the shown day; null until it is there. */
    val numbers: DayNumbers? get() = (day as? Load.Ready)?.value?.numbers()

    /** The kcal eaten on the other days of the week, as far as they are known. */
    private val otherDays = mutableStateMapOf<String, Int>()

    /** The seven dates of the week shown, Monday first. */
    val week: List<String> get() = (0..6).map { plusDays(mondayOf(date), it) }

    /** How often the day is to be loaded again: after a failed change, or when the person asked to retry. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    val place: Place get() = Place(today, date)

    /** Loads again: the retry of an error or of a failed refresh. */
    fun reload() {
        reloads++
    }

    /** How full the bar under [dayDate] in the strip is, 0 to 1: its kcal against the target; empty while either is not known. */
    fun dayFill(dayDate: String): Float {
        val shown = (day as? Load.Ready)?.value
        val target = shown?.targets?.kcal ?: return 0f
        val eaten = if (dayDate == date) shown.eaten.kcal.roundToInt() else otherDays[dayDate] ?: return 0f
        return fractionOf(eaten, target)
    }

    /** Shows the day [other], which the person tapped. */
    fun show(other: String) {
        if (other == date) return
        (day as? Load.Ready)?.let { otherDays[date] = it.value.eaten.kcal.roundToInt() }
        date = other
        loaded = LoadState(memory, dayKey(other))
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

    /** Asks for the shown day again behind what is shown; a failure keeps it (see [LoadState.refresh]). */
    suspend fun refresh() {
        val shown = date
        loaded.refresh { server.day(shown) }
    }

    /** Asks for the kcal of the week's other days, for the strip; a day that cannot be had keeps what it had. */
    suspend fun refreshWeek() {
        for (other in week) {
            if (other == date) continue
            (load { server.day(other) } as? Load.Ready)?.let { otherDays[other] = it.value.eaten.kcal.roundToInt() }
        }
    }

    /**
     * Saves what the person changed of [entry]: its [time] (`HH:mm`, as [entryTime] gives it) and its [amount] in the unit
     * it was logged in, each only when it differs from what the entry has. The server recounts a food in its new amount.
     */
    fun edit(entry: DiaryEntry, time: String?, amount: Double?) {
        val newTime = time?.takeIf { it != entry.time }
        val food = entry.food
        val newFood = food?.ingredientId?.let { id -> amount?.takeIf { it != food.amount }?.let { MealFoodInput(id, it, food.unit) } }
        if (newTime == null && newFood == null) return
        change {
            val recounted = newFood?.let { server.changeAmount(entry.id, it) }
            newTime?.let { server.changeTime(entry.id, it) } ?: recounted!!
        }
    }

    /** Takes [entry] out of the diary. */
    fun remove(entry: DiaryEntry) = change { server.remove(entry.id) }

    /**
     * Runs a change at once and shows the day it answers, saying a failure and then asking for the day again. The change
     * outlives the screen; what follows it is the screen's, and is left once the person has left it. One that got no
     * answer in time may have been made all the same (issue 437): the day is asked for before that is said.
     */
    private fun change(action: suspend () -> DiaryDay) {
        // The answer is of the day shown now: it goes to that day's load, not to whichever day is shown when it arrives.
        val ofThisDay = loaded
        changes.alongside {
            val result = load(action)
            val failed = (result as? Load.Failed)?.let { changeFailure(it) { showSaved() } }
            if (scope.isActive) {
                scope.launch {
                    (result as? Load.Ready)?.let { ofThisDay.value = it }
                    failed?.let { say(it) }
                    if (failed != null) reload()
                }
            }
        }
    }

    /** Asks for the shown day again straight from the change, answering whether it was answered. */
    private suspend fun showSaved(): Boolean {
        val shown = date
        return loaded.refresh { server.day(shown) }
    }

    companion object {
        /** The place the screen starts at: [now], the day that is today. */
        fun start(now: String) = Place(now, now)

        /** Saves [Place] as values Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> DiaryState): Saver<DiaryState, Any> = listSaver(
            save = { listOf(it.place.today, it.place.date) },
            restore = { saved -> create(Place(saved[0], saved[1])) },
        )

        private fun dayKey(date: String) = "diary:$date"
    }
}
