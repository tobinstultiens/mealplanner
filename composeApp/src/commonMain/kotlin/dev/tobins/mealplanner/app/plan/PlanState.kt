package dev.tobins.mealplanner.app.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.GenerateRequest
import dev.tobins.mealplanner.api.MealPrep
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.PlannedMeal
import dev.tobins.mealplanner.api.PrepInput
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SpareMove
import dev.tobins.mealplanner.api.SparePortion
import dev.tobins.mealplanner.api.StandardChosen
import dev.tobins.mealplanner.api.StandardMeal
import dev.tobins.mealplanner.api.StandardMeals
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.followedDate
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.PairSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.Json

/**
 * What the plan screen loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. It is a plain class made by the screen (`remember`, with [Place] saved for a re-created
 * activity) and runs in the screen's own [scope], so leaving the screen ends what it was doing, as it always did.
 * It uses no `ViewModel` because the web client has none and the screen keeps nothing
 * that must outlive it: what it loaded stays in the [ScreenMemory].
 *
 * It holds the week shown ([weekStart], [plan]), the shares in the box ([spares]), the week's standard meals
 * ([standard]), my recipes ([myRecipes]), the week after ([nextWeek], while the Prep dialog needs it) and the sheet of
 * standard meals offered for a meal just skipped ([skipped]), which is kept with the [Place] so that it stays open as
 * the activity is made again. Which other dialog is open and what is chosen in it stays with the composable.
 *
 * Changes go to the server one at a time, in the order the person made them: one made while another runs waits its
 * turn ([inTurn]) and is sent once that one has ended, so the plan's buttons stay usable and [busy] only shows that
 * a change is on its way (issue 399). Each is sent for the week shown when it was made, and its answer goes to that
 * week though the person steps to another meanwhile ([Turn]). What went wrong with a change is said with [say]
 * beside the line of changes, so the next one does not wait for the sentence to go. A failed refresh keeps what was
 * shown (see [LoadState.refresh]).
 */
internal class PlanState(
    private val server: PlanServer,
    private val scope: CoroutineScope,
    private val memory: ScreenMemory,
    /** Today's ISO date, as the screen last read it. */
    private val today: () -> String,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place,
) {
    /**
     * What the screen keeps for a re-created activity: the week that was this week when it last looked, which the shown
     * week follows when it moves on ([followedDate]), the week shown, and the standard meals offered for a meal just
     * skipped ([PlanState.skipped]), which nothing else brings back once the activity is made again.
     */
    data class Place(val thisWeek: String, val weekStart: String, val skipped: Pair<PlannedMeal, List<StandardMeal>>? = null)

    private var thisWeek = place.thisWeek

    /** The Monday of the week shown. */
    var weekStart: String by mutableStateOf(place.weekStart)
        private set

    /** The shown week's plan as it is loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]; a new week has a new one. */
    var loaded: LoadState<WeekPlan> by mutableStateOf(LoadState(memory, planKey(place.weekStart)))
        private set

    /** What the screen shows of the week: the spinner, the plan, or why there is none. */
    val plan: Load<WeekPlan> get() = loaded.value

    /** How many changes were made and have not ended: the one running and those waiting their turn. */
    private var unfinished by mutableIntStateOf(0)

    /** True while a change runs or waits its turn; the screen shows that one is on its way. */
    val busy: Boolean get() = unfinished > 0

    /** Held by the change that runs; the others wait for it in the order they were made ([inTurn]). */
    private val saving = Mutex()

    /** The shares of skipped prepped meals in the box today. */
    var spares: List<SparePortion> by mutableStateOf(emptyList())
        private set

    /** The shown week's standard meals, for the skip sheet and the picker; null until known and from a server from before them. */
    var standard: StandardMeals? by mutableStateOf(null)
        private set

    /** The meal just skipped with the standard meals offered for its place, until the person chooses or leaves. */
    var skipped: Pair<PlannedMeal, List<StandardMeal>>? by mutableStateOf(place.skipped)
        private set

    /** The shares in the box whose eating was sent and has not ended: a second tap would eat one twice, so its card waits. */
    var eating: Set<SparePortion> by mutableStateOf(emptySet())
        private set

    /** The week after the one shown, while the Prep dialog is open; a batch may be eaten into it. */
    var nextWeek: WeekPlan? by mutableStateOf(null)
        private set

    /** My recipes, null until they are known: the screen works without them. */
    var myRecipes: List<RecipeSummary>? by mutableStateOf(null)
        private set

    /** How often the person asked to load again; a key of the screen's loads. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** How many preps were started; my recipes are asked again for each, as what keeps may have been set elsewhere meanwhile. */
    var prepsStarted: Int by mutableIntStateOf(0)
        private set

    val place: Place get() = Place(thisWeek, weekStart, skipped)

    /** Loads everything again: the retry of an error or of a failed refresh, and a screen opened over this one closing. */
    fun reload() {
        reloads++
    }

    fun prepStarted() {
        prepsStarted++
    }

    /** Shows [week], which the person stepped to. */
    fun show(week: String) = open(week)

    /**
     * Notices that the week that is this week has moved on (the app was open past Sunday): the week shown follows it
     * when it was the one that was this week. True when it moved, so that the screen shows it from its top.
     */
    fun followToday(now: String): Boolean {
        if (now == thisWeek) return false
        open(followedDate(thisWeek, weekStart, now))
        thisWeek = now
        return true
    }

    /** Shows [plan], which a screen opened over this one made, and asks again for what follows from it. */
    fun showPlanned(plan: WeekPlan) {
        open(plan.weekStart)
        loaded.value = Load.Ready(plan)
        scope.launch { refreshBeside() }
    }

    private fun open(week: String) {
        if (week == weekStart) return
        weekStart = week
        loaded = LoadState(memory, planKey(week))
        standard = null
        nextWeek = null
    }

    /** Asks for the week again behind what is shown; a failure keeps it (see [LoadState.refresh]). */
    suspend fun refresh() {
        loaded.refresh { server.plan(weekStart) }
    }

    /** Asks for the shares in the box today again; a failure leaves the card as it was, as the plan says what went wrong. */
    suspend fun refreshSpares() {
        (load { server.spareShares(today()) } as? Load.Ready)?.let { spares = it.value }
    }

    /** Asks for the week's standard meals again, as what the plan holds says which slots can take one; a failure keeps those shown. */
    suspend fun refreshStandard() {
        val week = weekStart
        // An answer for a week left meanwhile is not the shown week's.
        (load { server.standardMeals(weekStart) } as? Load.Ready)?.let { if (week == weekStart) standard = it.value }
    }

    /** Asks for my recipes again; without them the screen shows what it can, so a failure says nothing. */
    suspend fun refreshMyRecipes() {
        runCatching { server.myRecipes() }.onSuccess { myRecipes = it }
    }

    /** Asks for the week after the shown one, which the Prep dialog needs. */
    suspend fun loadNextWeek() {
        val week = weekStart
        (load { server.plan(plusDays(weekStart, 7)) } as? Load.Ready)?.let { if (week == weekStart) nextWeek = it.value }
    }

    /**
     * A change as it was made: it is sent for [week], the week shown then, and its answer goes to that week though the
     * person steps to another before it ends. A week stepped away from keeps the answer ([ScreenMemory]) for when they
     * come back; it is never written into the week shown instead.
     */
    private inner class Turn(val week: String) {
        private val madeIn = loaded

        /** The week's plan as the screen holds it now: the shown one when the person is on that week again, else the one left. */
        private val target: LoadState<WeekPlan> get() = if (week == weekStart) loaded else madeIn

        /** Whether the week the change was made in is the one shown. */
        val stillShown: Boolean get() = week == weekStart

        fun show(plan: WeekPlan) {
            target.value = Load.Ready(plan)
        }

        /** Shows [meal] as [status] in the week as it is held, without asking the server. */
        fun mark(meal: PlannedMeal, status: MealStatus) {
            val plan = (target.value as? Load.Ready)?.value ?: return
            show(plan.copy(days = plan.days.map { day -> day.copy(meals = day.meals.map { if (it.day == meal.day && it.slot == meal.slot) it.copy(status = status) else it }) }))
        }

        /** Asks for the week again behind what is shown; a failure keeps it and says so in the line at the bottom. */
        suspend fun refresh() = target.refresh { server.plan(week) }
    }

    /**
     * Runs [block] once the changes made before it have ended, in the state's own [scope]: a dialog that closes when its
     * change went through ends its own coroutine, and what follows the change must still run. It starts at once, not
     * dispatched, so its place in the line is the moment it was made. [block] catches what the server throws, as a
     * failure here would end the scope.
     */
    private fun <T> inTurn(block: suspend () -> T): Deferred<T> {
        unfinished++
        return scope.async(start = CoroutineStart.UNDISPATCHED) {
            try {
                saving.withLock { block() }
            } finally {
                unfinished--
            }
        }
    }

    /** Asks again for what a change of the plan may change beside it: the shares in the box and the week's standard meals. */
    private suspend fun refreshBeside() {
        refreshSpares()
        refreshStandard()
    }

    /**
     * Makes a change on the server in its turn; [send] shows the plan it returns ([Turn.show]). Then asks again for what is
     * beside the plan and runs [then]; a failure is said and the plan stays as it was. [ended] runs either way.
     */
    private fun change(then: suspend Turn.() -> Unit = {}, ended: () -> Unit = {}, send: suspend Turn.() -> Unit) {
        val turn = Turn(weekStart)
        inTurn<Unit> {
            try {
                when (val result = load { turn.send() }) {
                    is Load.Ready -> {
                        refreshBeside()
                        turn.then()
                    }
                    // Beside the line of changes: the next one does not wait for the sentence to go.
                    is Load.Failed -> scope.launch { say(failureSentence(result)) }
                    Load.Loading -> Unit
                }
            } finally {
                ended()
            }
        }
    }

    /**
     * Makes a change a dialog waits for, in its turn as [change] does: the dialog gets what [send] returned, or what it
     * threw, as soon as it is in, to close or to say why not. What is beside the plan is asked again in a turn of its own,
     * which goes on after the dialog has closed.
     */
    private suspend fun <T> changeFromDialog(send: suspend Turn.() -> T): T {
        val turn = Turn(weekStart)
        return inTurn {
            attempt { turn.send() }.also { if (it.isSuccess) inTurn { refreshBeside() } }
        }.await().getOrThrow()
    }

    fun reroll(meal: PlannedMeal) = change { show(server.rerollMeal(week, meal.day, meal.slot)) }

    fun move(meal: PlannedMeal, toDay: Int) = change { show(server.moveDinner(week, meal.day, toDay)) }

    /** Locks or unlocks the meal as its button said when tapped: a second tap before the first is answered asks the same. */
    fun toggleLock(meal: PlannedMeal) = change { show(server.setMealLocked(week, meal.day, meal.slot, !meal.locked)) }

    /** Takes the meal out of the plan; a standard meal over a skipped prepped meal gives the slot back to it. */
    fun remove(meal: PlannedMeal) = change { show(server.removeMeal(week, meal.day, meal.slot)) }

    fun removeSide(meal: PlannedMeal) = change { show(server.removeSide(week, meal.day, meal.slot)) }

    fun removePrep(prep: MealPrep) = change { show(server.removePrep(week, prep.id)) }

    fun eatSpare(spare: SparePortion, slot: PrepSlot) {
        eating += spare
        change(ended = { eating -= spare }) { show(server.eatSpare(week, spare.prepId, SpareMove(spare.skipped, slot))) }
    }

    /** Marks the meal skipped or planned again; skipped, the standard meals that can take its place are offered at once ([skipped]). */
    fun toggleSkipped(meal: PlannedMeal) {
        val status = if (meal.status == MealStatus.SKIPPED) MealStatus.PLANNED else MealStatus.SKIPPED
        val offer: suspend Turn.() -> Unit = {
            val choices = standardChoices(standard, meal.day, meal.slot, skipped = meal.recipeId)
            // The standard meals known are the shown week's: a meal of a week left meanwhile gets no offer.
            if (status == MealStatus.SKIPPED && stillShown && choices.isNotEmpty()) skipped = meal to choices
        }
        change(then = offer) {
            server.setMealStatus(week, meal.day, meal.slot, status)
            // Marked on the server: shown so at once, and kept so when the week cannot be fetched after it, with the line at
            // the bottom saying the week shown may be out of date.
            mark(meal, status)
            refresh()
        }
    }

    /** Puts [choice] in the place of the skipped [meal]. */
    fun chooseInPlaceOfSkipped(meal: PlannedMeal, choice: StandardMeal) {
        skipped = null
        change { show(server.chooseStandard(week, meal.day, meal.slot, choice.recipeId, eaten = false).also(::sayRestocked).plan) }
    }

    fun dismissSkipped() {
        skipped = null
    }

    /**
     * Puts the recipe [recipeId] in [day]'s [slot] and shows the plan, by the route of the standard meals when it is one of
     * [standardIds] (it keeps a skipped prepped meal's share in the box); [closePicker] runs once it went in. A refusal, or a
     * server from before the route, is thrown as an [AppError] for the picker to show; the picker then stays open.
     */
    suspend fun choose(day: Int, slot: MealSlot, recipeId: Long, standardIds: Set<Long>, closePicker: () -> Unit) {
        val result = load {
            changeFromDialog {
                val plan = if (recipeId in standardIds) {
                    server.chooseStandard(week, day, slot, recipeId, eaten = false).also(::sayRestocked).plan
                } else {
                    server.chooseRecipe(week, day, slot, recipeId) ?: throw AppError(strings()(PlanMsg.PLAN_CHOOSE_UNSUPPORTED))
                }
                show(plan)
            }
        }
        when (result) {
            is Load.Ready -> closePicker()
            is Load.Failed -> throw AppError(failureSentence(result))
            Load.Loading -> Unit
        }
    }

    /** Writes a recipe for [meal] and puts it in the plan; what goes wrong is thrown for the dialog that asked. */
    suspend fun generate(meal: PlannedMeal, request: GenerateRequest) {
        changeFromDialog { show(server.generateIntoPlan(week, meal.day, meal.slot, request)) }
    }

    /** Makes the prep [input] and shows the plan; null when it went through ([closeDialog] ran first), else the sentence for the dialog. */
    suspend fun makePrep(input: PrepInput, closeDialog: () -> Unit): String? =
        closingWhenSent(closeDialog) { show(server.createPrep(week, input)) }

    /** Adds a side of [side] next to a meal from prep [prepId] and shows the plan; null when it went through, else the sentence for the dialog. */
    suspend fun addSide(prepId: Long, side: PrepSlot, closeDialog: () -> Unit): String? =
        closingWhenSent(closeDialog) { show(server.addSide(week, prepId, side)) }

    /** Makes a dialog's change ([changeFromDialog]): null when it went through ([closeDialog] ran), else the sentence for the dialog. */
    private suspend fun closingWhenSent(closeDialog: () -> Unit, send: suspend Turn.() -> Unit): String? =
        when (val result = load { changeFromDialog(send) }) {
            is Load.Ready -> {
                closeDialog()
                null
            }
            is Load.Failed -> failureSentence(result)
            Load.Loading -> null
        }

    /** Tells which ingredients choosing a standard meal made staples again, so the shopping list names them to restock. */
    private fun sayRestocked(chosen: StandardChosen) {
        if (chosen.addedStaples.isNotEmpty()) scope.launch { say(strings()(PlanMsg.STANDARD_RESTOCK, chosen.addedStaples.joinToString(", "))) }
    }

    companion object {
        /** The place the screen starts at: this week, or [startWeek], which a tapped notification asks for. */
        fun start(now: String, startWeek: String?) = Place(now, startWeek ?: now)

        /** Saves [Place] as values Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> PlanState): Saver<PlanState, Any> = listSaver(
            save = { listOf(it.place.thisWeek, it.place.weekStart, Json.encodeToString(skippedSerializer, it.place.skipped)) },
            restore = { saved ->
                val skipped = (saved.getOrNull(2) as String?)?.let { Json.decodeFromString(skippedSerializer, it) }
                create(Place(saved[0] as String, saved[1] as String, skipped))
            },
        )

        private val skippedSerializer = PairSerializer(PlannedMeal.serializer(), ListSerializer(StandardMeal.serializer())).nullable

        private fun planKey(week: String) = "plan:$week"

        /** What [block] returned or what it threw; a cancellation goes on, as it ends the coroutine. */
        private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
