package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.followedDate
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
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

/**
 * A pick the diary offers to eat: the [pick] with servings left, and the kcal [left] of the shown day after one serving of
 * it (negative when that goes over the target); null when the day has no target or the serving's kcal are not known.
 */
data class DiaryPick(val pick: RecipePick, val left: Int?) {
    /** Whether eating the serving goes over the day's target. */
    val over: Boolean get() = (left ?: 0) < 0
}

/** The kcal of an entry as its row shows it: rounded half up, the one rule the group's sum uses too. */
fun DiaryEntry.shownKcal(): Int? = kcal?.roundToInt()

/**
 * The kcal these entries add up to, for a group's line: the sum of what their rows show, so that a group of one entry reads the
 * same in both places; an entry that does not know its kcal adds nothing.
 */
fun List<DiaryEntry>.kcalSum(): Int = sumOf { it.shownKcal() ?: 0 }

/** The grams of protein these entries add up to, each rounded as [kcalSum] does. */
fun List<DiaryEntry>.proteinSum(): Int = sumOf { it.proteinG?.roundToInt() ?: 0 }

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
 * follows when it moves on ([followedDate]), and the shown day ([day]). Under the day it lists the week's picks that still
 * have a serving to eat ([picks]), each with the kcal the day would have left after it, and logs a serving of one ([logPick]). The strip of the week's days needs the kcal of the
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
    /** The present time of day, `HH:mm`: the hour the usual foods are around and the time they are logged at. */
    private val clock: () -> String = ::timeNow,
    /** The decimal separator of the language shown, for the amount sheet's keys. */
    private val decimal: () -> Char = { Strings.current.locale.decimalSeparator },
) {
    /** What the screen keeps for a re-created activity: the day that was today when it last looked and the day shown. */
    data class Place(val today: String, val date: String)

    /** The day that was today when the screen last looked; [date] follows it when it moves on. */
    var today: String by mutableStateOf(place.today)
        private set

    /** The account's ingredients, loaded when an entry is opened ([loadFoods]): which food of an entry "Edit food" can change. */
    var foods: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** The ISO date of the day shown. */
    var date: String by mutableStateOf(place.date)
        private set

    /** The shown day as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]; another day has its own. */
    var loaded: LoadState<DiaryDay> by mutableStateOf(LoadState(memory, dayKey(place.date)))
        private set

    /** What the screen shows of the day: the spinner, the day, or why there is none. */
    val day: Load<DiaryDay> get() = loaded.value

    /** The picks of the shown day's week as they are loaded; nothing is shown of them until they are there. */
    var picksLoaded: LoadState<WeekPicks> by mutableStateOf(LoadState(memory, picksKey(place.date)))
        private set

    /** The picks that still have a serving to eat, in the order they were picked; empty until the day and the picks are loaded. */
    val picks: List<DiaryPick>
        get() {
            val ready = (picksLoaded.value as? Load.Ready)?.value ?: return emptyList()
            val left = numbers?.left
            return ready.picks.filter { it.servingsLeft > 0 }.map { pick ->
                DiaryPick(pick, left?.let { l -> pick.recipe.kcal?.let { l - it.roundToInt() } })
            }
        }

    /** Whether the week's picks are known, so that the block can say there are none instead of showing nothing. */
    val picksKnown: Boolean get() = picksLoaded.value is Load.Ready

    /** Whether the week has no pick at all, as opposed to picks that are all eaten. */
    val picksAreNone: Boolean get() = (picksLoaded.value as? Load.Ready)?.value?.picks.isNullOrEmpty()

    /** What is usual around the present hour, as it was last asked for; null until it is there, or when it could not be had. */
    private var usualAround: UsualAround? by mutableStateOf(null)

    /**
     * What the section "Usual around <hour>" shows: the foods and combos the account usually logs around the present hour,
     * only on today (another day has none) and only when there is one.
     */
    val usual: UsualAround? get() = usualAround?.takeIf { date == today && it.usual.isNotEmpty() }

    /**
     * Whether [food] is logged on the day shown, by whichever way: every food it holds has an entry on the day. It follows
     * the day, so that an Undo (which answers the day without the entries) brings the row back.
     */
    fun isLogged(food: UsualFood): Boolean {
        val day = (day as? Load.Ready)?.value ?: return false
        val eaten = (day.untimed + day.groups.flatMap { it.entries }).mapNotNull { it.food?.ingredientId }.toSet()
        return food.items.all { it.ingredientId in eaten }
    }

    /** The names of the foods being logged from [usual], so that a second press on one does not log it twice. */
    private val usualOnItsWay = mutableSetOf<String>()

    /**
     * What was just done that the bar names for a few seconds with "Undo" (issue 524): logged from [usual] or the scanner, an
     * entry or a meal removed, copied or moved, a meal saved as a combo; null when there is none.
     */
    var bar: Undoable? by mutableStateOf(null)
        private set

    /** What was just logged from [usual] or the scanner, while the bar names it. */
    val justLogged: JustLogged? get() = bar as? JustLogged

    /** The picks being logged, so that a second tap on the same one does not log a second serving. */
    private val logging = mutableStateMapOf<Long, Boolean>()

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
        val previous = date
        // The bar stays for its time: its "Undo" works from any day (issue 524), the day after a move being the next press.
        date = other
        loaded = LoadState(memory, dayKey(other))
        if (mondayOf(other) != mondayOf(previous)) picksLoaded = LoadState(memory, picksKey(other))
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

    /**
     * The hour of the day (`HH`) as the screen last looked at the clock: what [usual] is asked for again when it changes, so
     * that a diary left open past the turn of an hour shows the new hour's foods.
     */
    var hour: String by mutableStateOf(clock().take(2))
        private set

    /** Reads the clock: true when the hour has turned since the last look. It reads the clock only and asks nothing itself. */
    fun followHour(): Boolean {
        val now = clock().take(2)
        if (now == hour) return false
        hour = now
        return true
    }

    /**
     * Asks for what is usual around the present hour, on today; on another day there is none. A failure keeps what was
     * there: the section is a shortcut and the diary works without it.
     */
    suspend fun refreshUsual() {
        if (date != today) return
        val answer = load { server.usual(date, clock()) }
        (answer as? Load.Ready)?.let { usualAround = it.value }
    }

    /**
     * Logs [food] on today at the present time in the amounts of last time, in one group named as a combo is. The day it
     * answers is shown, and the bar names it for [UNDO_MILLIS]: [undo] takes out the entries it added. Logged on the day
     * shown only when that is today; a second press on the same food, while it is on its way or once it is logged, logs
     * nothing more (a food eaten twice is logged from Log food).
     */
    fun logUsual(food: UsualFood) {
        if (date != today || isLogged(food) || !usualOnItsWay.add(food.name)) return
        val on = date
        var added = emptyList<Long>()
        change(
            action = {
                val input = LogUsualInput(on, clock(), food.name.takeIf { food.combo }, food.items.map { MealFoodInput(it.ingredientId, it.amount, it.unit) })
                server.logUsual(input).also { added = it.entryIds }.day
            },
            afterwards = { saved ->
                usualOnItsWay.remove(food.name)
                // The bar belongs to the day it logged on: not shown when the person has moved to another day meanwhile.
                if (saved && date == on) showBar(JustLogged(food.name, food.kcal.roundToInt(), added))
            },
        )
    }

    /**
     * What the scanner logged on [on] (issue 523): the day is asked again, and the bar names [logged] with "Undo" for
     * [UNDO_MILLIS], as after [logUsual], when that day is the one shown. A log that names no entries (a server from before
     * it answered them) has nothing "Undo" could take out: no bar.
     */
    fun scanned(on: String, logged: JustLogged) {
        foodsMayHaveChanged()
        reload()
        if (date == on && logged.entryIds.isNotEmpty()) showBar(logged)
    }

    /**
     * Undoes what the bar names, and the bar goes: what was logged or copied is removed (only the entries it made), what was
     * removed is put back as it was, a moved entry goes back into its meal, a combo saved is deleted. The bar is gone before
     * the call is sent, so a second press sends nothing; an entry already gone is left alone by the server.
     *
     * It works from whichever day is shown, which stays shown: each day the undo changed is answered, the one shown is shown
     * as it is now, another is kept for when it is shown and its bar in the strip follows ([answered]).
     */
    fun undo() {
        val done = bar ?: return
        bar = null
        when (done) {
            is JustLogged -> if (done.entryIds.isNotEmpty()) undoing { listOf(done.entryIds.map { server.remove(it) }.last()) }
            is Removed -> undoing { listOf(server.restoreEntries(DiaryRestoreInput(done.key))) }
            is Copied -> undoing { listOf(server.removeEntries(DiaryRemoveInput(done.to, done.entryIds)).day) }
            // The entry goes back to its day, which answers; the day it had moved to is asked for after it.
            is Moved -> undoing { server.placeEntry(done.entryId, done.back).let { back -> if (back.date == done.to) listOf(back) else listOf(back, server.day(done.to)) } }
            is ComboSaved -> undoing { server.deleteCombo(done.comboId); emptyList() }
        }
    }

    /**
     * Runs an undo at once, as [change] runs a change, and takes each day it answers with [answered], whichever day is
     * shown by then. A failure is said and the day shown is asked for again.
     */
    private fun undoing(action: suspend () -> List<DiaryDay>) {
        changes.alongside {
            val result = load(action)
            val failed = (result as? Load.Failed)?.let { changeFailure(it) { showSaved() } }
            if (scope.isActive) {
                scope.launch {
                    (result as? Load.Ready)?.value?.forEach(::answered)
                    failed?.let { say(it) }
                    if (failed != null) reload()
                }
            }
        }
    }

    /**
     * Takes [answer], a day as the server has it after a change: shown when it is the day shown, else kept for when it is
     * shown and counted for its bar in the strip.
     */
    private fun answered(answer: DiaryDay) {
        if (answer.date == date) {
            loaded.value = Load.Ready(answer)
        } else {
            memory.keep(dayKey(answer.date), answer)
            known(answer)
        }
    }

    /** Shows [done] on the bar for [UNDO_MILLIS], or until another replaces it. */
    private fun showBar(done: Undoable) {
        bar = done
        scope.launch {
            delay(UNDO_MILLIS)
            if (bar === done) bar = null
        }
    }

    // --- An entry and a meal (issue 524)

    /**
     * Saves [amount] of [unit] for the food of [entry], which the server recounts; nothing is sent when it is as the entry
     * has it, or the entry has no food to recount (typed, or its food gone). No bar: the amount can be changed again.
     */
    fun saveAmount(entry: DiaryEntry, amount: Double, unit: String) {
        val food = entry.food ?: return
        val id = food.ingredientId ?: return
        if (amount == food.amount && unit == food.unit) return
        change({ server.changeAmount(entry.id, MealFoodInput(id, amount, unit)) })
    }

    /** Takes [entry] out of the diary, and the bar offers to put it back. */
    fun remove(entry: DiaryEntry) = removeAll(listOf(entry), What(entryName(entry), 1))

    /** Takes the meal [group] out of the diary, all its entries as the day shows them, and the bar offers to put it back. */
    fun removeMeal(group: DiaryGroup) = removeAll(group.entries, What.of(group))

    private fun removeAll(entries: List<DiaryEntry>, what: What) {
        val on = date
        var key: String? = null
        change(
            action = { server.removeEntries(DiaryRemoveInput(on, entries.map { it.id })).also { key = it.undoKey }.day },
            afterwards = { saved -> key?.takeIf { saved }?.let { showBar(Removed(what, it)) } },
        )
    }

    /** The meal [group] logged again today at the present time, the same foods in the same amounts. */
    fun logAgain(group: DiaryGroup) = copyMeal(group, today, clock(), again = true)

    /** The meal [group] copied to the day after the one shown, at its own time. */
    fun copyToTomorrow(group: DiaryGroup) = copyMeal(group, plusDays(date, 1), group.time)

    /**
     * The meal [group] copied to [to] at [time]. The bar names it with "Undo", which removes exactly the copy's entries;
     * [again] when it is the meal logged again now, which the bar says so.
     */
    fun copyMeal(group: DiaryGroup, to: String, time: String, again: Boolean = false) =
        copy(What.of(group), to, time, again, withTime = time != group.time) { server.copyMeal(group.id, it) }

    /** [entry] copied to [to] at [time], a food of its own there; the bar offers to remove the copy. */
    fun copyEntry(entry: DiaryEntry, to: String, time: String) =
        copy(What(entryName(entry), 1), to, time, again = false, withTime = time != entry.time) { server.copyEntry(entry.id, it) }

    private fun copy(what: What, to: String, time: String, again: Boolean, withTime: Boolean, send: suspend (DiaryCopyInput) -> DiaryCopied) {
        val on = date
        var made: DiaryCopied? = null
        change(
            action = { send(DiaryCopyInput(to, time)).also { made = it }.day.takeIf { to == on } },
            afterwards = { saved ->
                val copied = made
                if (saved && copied != null) {
                    if (to != on) answered(copied.day)
                    showBar(Copied(what, to, time, again, withTime, copied.entryIds))
                }
            },
        )
    }

    /**
     * [entry] moved to [to] at [time]. The bar offers to move it back: to its day and time, into the meal it was in. Nothing
     * is sent when it is there already.
     */
    fun moveEntry(entry: DiaryEntry, to: String, time: String) {
        if (to == entry.date && time == entry.time) return
        val on = date
        // Back as it was: an entry without a time goes back without one, and so in no group.
        val back = EntryPlaceInput(entry.date, entry.time, entry.time?.let { groupOf(entry) })
        var moved: DiaryDay? = null
        change(
            action = { server.placeEntry(entry.id, EntryPlaceInput(to, time)).also { moved = it }.takeIf { to == on } ?: server.day(on) },
            afterwards = { saved ->
                if (saved) {
                    moved?.takeIf { to != on }?.let(::answered)
                    showBar(Moved(entryName(entry), entry.id, to, time, withTime = time != entry.time, back))
                }
            },
        )
    }

    /**
     * The meal [group] saved as a combo named [name] (the combos of Log food, issue 467): its foods in their amounts. The
     * diary stays as it is; the bar offers to delete the combo again.
     */
    fun saveAsCombo(group: DiaryGroup, name: String) {
        var made: Long? = null
        change(
            action = { made = server.comboFromGroup(ComboFromGroupInput(group.id, name.trim())).id; null },
            afterwards = { saved -> made?.takeIf { saved }?.let { showBar(ComboSaved(name.trim(), it)) } },
        )
    }

    /** The present time of day, `HH:mm`, at which "Log again now" logs. */
    fun now(): String = clock()

    /** The group of the shown day that [entry] is in; null when it is in none (an entry from before times). */
    private fun groupOf(entry: DiaryEntry): Long? = (day as? Load.Ready)?.value?.groups?.firstOrNull { g -> g.entries.any { it.id == entry.id } }?.id

    /** What [day] adds up to, for its bar in the strip when it is another day of the week shown. */
    private fun known(day: DiaryDay) {
        if (day.date != date && day.date in week) otherDays[day.date] = day.eaten.kcal.roundToInt()
    }

    /** Asks for the week's picks again behind what is shown; a failure keeps them. */
    suspend fun refreshPicks() {
        val week = mondayOf(date)
        picksLoaded.refresh { server.picks(week) }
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
        change({
            val recounted = newFood?.let { server.changeAmount(entry.id, it) }
            newTime?.let { server.changeTime(entry.id, it) } ?: recounted!!
        })
    }

    /**
     * Logs one serving of [pick] on the shown day, now. The day it answers is shown, which has the serving on its timeline
     * and in its ring, and the pick has one serving fewer left; with none left it leaves the list. A pick being logged is
     * not logged again by a second tap.
     */
    fun logPick(pick: RecipePick) {
        if (logging.put(pick.id, true) == true) return
        val ofThisWeek = picksLoaded
        val on = date
        change(
            action = { server.logPick(on, pick.id) },
            afterwards = { saved ->
                logging.remove(pick.id)
                if (saved) (ofThisWeek.value as? Load.Ready)?.let { ofThisWeek.value = Load.Ready(it.value.eatenOne(pick.id)) }
            },
        )
    }

    /**
     * Loads the account's ingredients: the food of an entry pressed, for its amount sheet, and [editableFood]. A failure
     * leaves an entry with the dialog of a typed one. An entry pressed while they load opens once they are there.
     */
    suspend fun loadFoods() {
        foodsAsked = true
        foods = load { server.ingredients() }
        waiting?.let { press(it) }
    }

    /**
     * The food last asked for again because a pressed entry's food was not in the list held: asked once, so that a food
     * that is gone opens the dialog after one ask and does not ask again and again.
     */
    private var askedAgainFor: Long? = null

    /**
     * Forgets that the list held may be complete: the person was on Log food or in the scanner, where a food can be made
     * (a first NEVO pick, a typed new food, a scanned product). The next entry pressed whose food is not in the list asks again.
     */
    fun foodsMayHaveChanged() {
        askedAgainFor = null
    }

    /** Whether the ingredients were asked for: once, when something needs them ([needFoods]), not with the day. */
    private var foodsAsked = false

    /**
     * Asks for the account's ingredients when they were not asked for yet: an entry of a food pressed, or the form of a
     * food being edited shown again. The diary itself does not need them, so they are not loaded with the day.
     */
    fun needFoods() {
        if (foodsAsked) return
        foodsAsked = true
        scope.launch { loadFoods() }
    }

    /** The entry whose amount sheet is open (issue 524), and that sheet; both null when none is. */
    var opened: DiaryEntry? by mutableStateOf(null)
        private set
    var sheet: AmountSheetState? by mutableStateOf(null)
        private set

    /** The entry pressed that has no amount sheet (typed, its food gone, or the foods could not be loaded): the screen's dialog shows it. */
    var inDialog: DiaryEntry? by mutableStateOf(null)
        private set

    /** An entry pressed while the foods load, opened once they are there. */
    private var waiting: DiaryEntry? = null

    /**
     * What a press on [entry] opens: for a food still in the account's catalogue the amount sheet of `Entry.dc.html`, with its
     * amount selected in the unit it was logged in, so that typing a number and "Save" change it; else the dialog of a typed
     * entry. While the foods load, it waits for them.
     */
    fun press(entry: DiaryEntry) {
        waiting = null
        val id = entry.food?.ingredientId
        val food = id?.let(::foodOf)
        val logged = entry.food
        when {
            food != null && logged != null -> {
                if (askedAgainFor == id) askedAgainFor = null
                opened = entry
                sheet = AmountSheetState(AmountSheetState.Place(food, logged.amount, logged.unit, loggedOn = entry.date), decimal())
            }
            id != null && foods is Load.Loading -> {
                waiting = entry
                needFoods()
            }
            // A food made since the list was loaded (on Log food, in the scanner): the list is asked for again, once, and the
            // sheet opens when it has the food; a food that is still not there is gone, and the entry opens the dialog.
            id != null && id != askedAgainFor -> {
                askedAgainFor = id
                waiting = entry
                foodsAsked = true
                scope.launch { loadFoods() }
            }
            else -> inDialog = entry
        }
    }

    /** Closes the amount sheet or the dialog without a change. */
    fun close() {
        waiting = null
        opened = null
        sheet = null
        inDialog = null
    }

    /** "Save" of the amount sheet: the amount typed in its unit, when it is one the server takes ([saveAmount]). */
    fun saveSheet() {
        val entry = opened ?: return
        val typed = sheet ?: return
        val amount = typed.amount?.takeIf { typed.ready } ?: return
        close()
        saveAmount(entry, amount, typed.unit)
    }

    /** "Remove" of the amount sheet or the dialog: the entry goes, and the bar offers to put it back. */
    fun removeOpened() {
        val entry = opened ?: inDialog ?: return
        close()
        remove(entry)
    }

    /**
     * The food of [entry] that "Edit food" can change: an ingredient of the account with values of its own, which is what a
     * food of the shared catalogue (NEVO) is not; null for a typed entry, a food that is gone, or while the ingredients load.
     */
    fun editableFood(entry: DiaryEntry): Ingredient? {
        val id = entry.food?.ingredientId ?: return null
        return (foods as? Load.Ready)?.value?.firstOrNull { it.id == id && it.label != null }
    }

    /** The ingredient [id], whatever it is, for the form that is open on it. */
    fun foodOf(id: Long): Ingredient? = (foods as? Load.Ready)?.value?.firstOrNull { it.id == id }

    /**
     * Takes the food as the form saved it. The entries of the diary keep the numbers they were counted with, so the day is
     * only asked for again, to show what the server has.
     */
    fun foodChanged(food: Ingredient) {
        (foods as? Load.Ready)?.let { list -> foods = Load.Ready(list.value.map { if (it.id == food.id) food else it }) }
        reload()
    }

    /**
     * Runs a change at once and shows the day it answers, saying a failure and then asking for the day again. The change
     * outlives the screen; what follows it is the screen's, and is left once the person has left it. One that got no
     * answer in time may have been made all the same (issue 437): the day is asked for before that is said.
     */
    private fun change(action: suspend () -> DiaryDay?, afterwards: (saved: Boolean) -> Unit = {}) {
        // The answer is of the day shown now: it goes to that day's load, not to whichever day is shown when it arrives.
        val ofThisDay = loaded
        changes.alongside {
            val result = load(action)
            val failed = (result as? Load.Failed)?.let { changeFailure(it) { showSaved() } }
            if (scope.isActive) {
                scope.launch {
                    (result as? Load.Ready)?.value?.let { ofThisDay.value = Load.Ready(it) }
                    afterwards(result is Load.Ready)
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

    /** What the bar names, which "Undo" undoes. */
    sealed interface Undoable

    /** What the bar says was logged: the food's [name] and its [kcal], and the ids of the [entryIds] it added to the day. */
    class JustLogged(val name: String, val kcal: Int, val entryIds: List<Long>) : Undoable

    /**
     * An entry or a meal [what] removed, which "Undo" puts back: the server keeps what it took under [key], and only that key
     * brings it back, once and for a few minutes.
     */
    class Removed(val what: What, val key: String) : Undoable

    /**
     * [what] copied to [to] at [time] ([again]: the meal logged again now; [withTime]: at another time than its own, which the
     * bar then says), with the ids of the copy's [entryIds], which "Undo" removes.
     */
    class Copied(val what: What, val to: String, val time: String, val again: Boolean, val withTime: Boolean, val entryIds: List<Long>) : Undoable

    /** The entry [name] moved to [to] at [time] ([withTime] as for [Copied]), which "Undo" moves [back]. */
    class Moved(val name: String, val entryId: Long, val to: String, val time: String, val withTime: Boolean, val back: EntryPlaceInput) : Undoable

    /** A meal saved as the combo [name], which "Undo" deletes. */
    class ComboSaved(val name: String, val comboId: Long) : Undoable

    /** An entry or a meal as the bar names it: by its [name] when it has one (a food, a combo, a recipe), else by how many [foods] it holds. */
    data class What(val name: String?, val foods: Int) {
        companion object {
            fun of(group: DiaryGroup) = What(group.name, group.entries.size)
        }
    }

    companion object {
        /** How long the bar offers "Undo". */
        const val UNDO_MILLIS = 5_000L

        /** The place the screen starts at: [now], the day that is today. */
        fun start(now: String) = Place(now, now)

        /** Saves [Place] as values Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> DiaryState): Saver<DiaryState, Any> = listSaver(
            save = { listOf(it.place.today, it.place.date) },
            restore = { saved -> create(Place(saved[0], saved[1])) },
        )

        /** What an entry is called: its food's name, or what was typed. */
        fun entryName(entry: DiaryEntry): String = entry.food?.name ?: entry.description

        private fun dayKey(date: String) = "diary:$date"

        private fun picksKey(date: String) = "diary-picks:${mondayOf(date)}"

        /** These picks after a serving of pick [id] was eaten. */
        private fun WeekPicks.eatenOne(id: Long) = copy(
            picks = picks.map { if (it.id == id) it.copy(servingsEaten = it.servingsEaten + 1, servingsLeft = maxOf(0, it.servingsLeft - 1)) else it },
        )
    }
}
