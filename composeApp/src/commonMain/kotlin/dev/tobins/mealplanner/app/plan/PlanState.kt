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
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.failedFrom
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.plusDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
 * turn ([ChangeQueue.inTurn]) and is sent once that one has ended, so the plan's buttons stay usable and [busy] only
 * shows that a change is on its way (issue 399). Each is sent for the week shown when it was made, and its answer goes
 * to that week though the person steps to another meanwhile ([Turn]). What went wrong with a change is said with [say]
 * beside the line of changes, so the next one does not wait for the sentence to go. A failed refresh keeps what was
 * shown (see [LoadState.refresh]).
 *
 * The [changes] outlive the screen (issue 433): a change still waiting its turn when the person leaves the Plan is sent
 * all the same, its answer kept in the [ScreenMemory], and the Plan opened again asks for its week after it. When
 * Android makes the activity again (the phone turns), the client goes with it; the taps still waiting then are handed to
 * the Plan made again ([handOver]), which sends them.
 */
internal class PlanState(
    private val server: PlanServer,
    private val scope: CoroutineScope,
    /** The Plan's changes on their way, which outlive this screen ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
    private val changes: ChangeQueue,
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

    /** True while a change runs or waits its turn; the screen shows that one is on its way. */
    val busy: Boolean get() = changes.busy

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

    /**
     * Shows [plan], which a screen opened over this one made (the planning screen, "Another recipe", a slot's foods), and
     * asks again for what follows from it. It takes its turn with the changes made before it, so that the answer of one
     * of those, which the server gave before this plan, does not take its place (issue 433).
     */
    fun showPlanned(plan: WeekPlan) {
        open(plan.weekStart)
        change { show(plan) }
    }

    private fun open(week: String) {
        if (week == weekStart) return
        weekStart = week
        loaded = LoadState(memory, planKey(week))
        standard = null
        nextWeek = null
    }

    /** Whether changes the Plan made before it was opened again were on their way when it was: its first load waits for them. */
    private var behindEarlier = changes.busy

    /**
     * Asks for the week again behind what is shown; a failure keeps it (see [LoadState.refresh]). The Plan opened again
     * while the changes made before are on their way asks after them, as their answers went to the Plan that was left.
     */
    suspend fun refresh() {
        if (behindEarlier) {
            changes.afterThoseMade { loaded.refresh { server.plan(weekStart) } }
            behindEarlier = false
        } else {
            loaded.refresh { server.plan(weekStart) }
        }
    }

    /** Asks for the shares in the box today again, answering whether they were answered; a failure leaves the card as it was, as the plan says what went wrong. */
    suspend fun refreshSpares(): Boolean {
        val again = load { server.spareShares(today()) } as? Load.Ready ?: return false
        spares = again.value
        return true
    }

    /**
     * Asks for the week's standard meals again, as what the plan holds says which slots can take one, answering whether they
     * were answered; a failure keeps those shown.
     */
    suspend fun refreshStandard(): Boolean {
        val week = weekStart
        val again = load { server.standardMeals(weekStart) } as? Load.Ready ?: return false
        // An answer for a week left meanwhile is not the shown week's.
        if (week == weekStart) standard = again.value
        return true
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
        // A tap handed over from the Plan before may be for a week this one does not show: its own week's, kept in the memory.
        private val madeIn = if (week == weekStart) loaded else LoadState<WeekPlan>(memory, planKey(week))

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

    /** Runs [block] once the changes made before it have ended ([ChangeQueue.inTurn]); one [handedOn] is a tap ([handOver]). */
    private fun <T> inTurn(handedOn: Boolean = false, block: suspend () -> T): Deferred<T> = changes.inTurn(handedOn, block)

    /** Asks again for what a change of the plan may change beside it: the shares in the box and the week's standard meals. */
    private suspend fun refreshBeside() {
        refreshSpares()
        refreshStandard()
    }

    /**
     * Makes a change on the server in its turn, for the week [tap] was made in or else the week shown; [send] shows the
     * plan it returns ([Turn.show]). Then asks again for what is beside the plan and runs [then], unless the person has
     * left the Plan: that is for the screen. A failure is said and the plan stays as it was; one that got no answer in
     * time may have been made all the same, so the week is asked for again first ([showSaved]). [ended] runs either way.
     */
    private fun change(tap: Tap? = null, then: suspend Turn.() -> Unit = {}, ended: () -> Unit = {}, send: suspend Turn.() -> Unit) {
        val turn = Turn(tap?.week ?: weekStart)
        inTurn<Unit>(handedOn = tap != null) {
            // Its turn has come: no longer waiting, so it is not handed on as the activity is made again.
            tap?.let { waiting.remove(it) }
            try {
                when (val result = load { turn.send() }) {
                    is Load.Ready -> if (scope.isActive) {
                        refreshBeside()
                        turn.then()
                    }
                    is Load.Failed -> {
                        val sentence = changeFailure(result) { showSaved(turn) }
                        // Beside the line of changes: the next one does not wait for the sentence to go.
                        scope.launch { say(sentence) }
                    }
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
     * which goes on after the dialog has closed. A change that got no answer in time is thrown as [NoAnswer], once the week
     * was asked for again in the same turn ([showSaved]).
     */
    private suspend fun <T> changeFromDialog(send: suspend Turn.() -> T): T {
        val turn = Turn(weekStart)
        return inTurn {
            val result = attempt { turn.send() }
            if (result.isSuccess && scope.isActive) inTurn { refreshBeside() }
            result.exceptionOrNull()?.let { noAnswerAfter(it, turn) } ?: result
        }.await().getOrThrow()
    }

    /** A dialog's change that got no answer in time, which the server may still have made: [sentence] says so. */
    private class NoAnswer(val sentence: String) : Exception(sentence)

    /**
     * [failure] as a [NoAnswer] when it is a change that got no answer in time, with the sentence of [changeFailure] once
     * the week was asked for again; null for any other failure.
     */
    private suspend fun <T> noAnswerAfter(failure: Throwable, turn: Turn): Result<T>? {
        val failed = failedFrom(failure).takeIf { it.timedOut } ?: return null
        return Result.failure(NoAnswer(changeFailure(failed) { showSaved(turn) }))
    }

    /**
     * Asks for [turn]'s week again after a change that got no answer in time (issue 437), straight from the change's turn:
     * through [refresh] it could wait for that very turn. While the person is on the Plan, what a change can alter beside
     * the week is asked for too: the shares in the box and the week's standard meals. Answers whether all were answered,
     * and stops at the first that was not, so that the page says it could not be refreshed without waiting for the rest.
     */
    private suspend fun showSaved(turn: Turn): Boolean = turn.refresh() && (!scope.isActive || (refreshSpares() && refreshStandard()))

    /**
     * Makes a dialog's change ([changeFromDialog]) and closes the dialog with [closeDialog] once it went through, or once it
     * got no answer in time: the server may have made it, so the dialog does not offer to send it again, and a snackbar
     * says that the Plan shows what is saved. Any other failure is thrown, for the dialog to say.
     */
    private suspend fun fromDialog(closeDialog: () -> Unit, send: suspend Turn.() -> Unit) {
        try {
            changeFromDialog(send)
        } catch (e: NoAnswer) {
            scope.launch { say(e.sentence) }
        }
        closeDialog()
    }

    /**
     * A tap's change of the plan as it was made: what it asks, for the [week] shown then. It is kept as data until its turn
     * comes, so that one still waiting when Android makes the activity again can be sent by the Plan made again ([handOver]).
     */
    private sealed interface Tap {
        val week: String

        data class Reroll(override val week: String, val meal: PlannedMeal) : Tap
        data class Move(override val week: String, val meal: PlannedMeal, val toDay: Int) : Tap
        data class Lock(override val week: String, val meal: PlannedMeal, val locked: Boolean) : Tap
        data class Remove(override val week: String, val meal: PlannedMeal) : Tap
        data class RemoveSide(override val week: String, val meal: PlannedMeal) : Tap
        data class RemovePrep(override val week: String, val prep: MealPrep) : Tap
        data class EatSpare(override val week: String, val spare: SparePortion, val slot: PrepSlot) : Tap
        data class Status(override val week: String, val meal: PlannedMeal, val status: MealStatus) : Tap
        data class InPlaceOfSkipped(override val week: String, val meal: PlannedMeal, val choice: StandardMeal) : Tap
    }

    /** The taps made that wait their turn, in the order they were made. */
    private val waiting = mutableListOf<Tap>()

    fun reroll(meal: PlannedMeal) = send(Tap.Reroll(weekStart, meal))

    fun move(meal: PlannedMeal, toDay: Int) = send(Tap.Move(weekStart, meal, toDay))

    /**
     * Locks or unlocks the meal as its button said when tapped: a second tap before the first is answered asks the same,
     * so Lock tapped twice leaves the meal locked, as the owner decided (issue 433).
     */
    fun toggleLock(meal: PlannedMeal) = send(Tap.Lock(weekStart, meal, !meal.locked))

    /** Takes the meal out of the plan; a standard meal over a skipped prepped meal gives the slot back to it. */
    fun remove(meal: PlannedMeal) = send(Tap.Remove(weekStart, meal))

    fun removeSide(meal: PlannedMeal) = send(Tap.RemoveSide(weekStart, meal))

    fun removePrep(prep: MealPrep) = send(Tap.RemovePrep(weekStart, prep))

    fun eatSpare(spare: SparePortion, slot: PrepSlot) = send(Tap.EatSpare(weekStart, spare, slot))

    /** Marks the meal skipped or planned again; skipped, the standard meals that can take its place are offered at once ([skipped]). */
    fun toggleSkipped(meal: PlannedMeal) =
        send(Tap.Status(weekStart, meal, if (meal.status == MealStatus.SKIPPED) MealStatus.PLANNED else MealStatus.SKIPPED))

    /** Puts [choice] in the place of the skipped [meal]. */
    fun chooseInPlaceOfSkipped(meal: PlannedMeal, choice: StandardMeal) {
        skipped = null
        send(Tap.InPlaceOfSkipped(weekStart, meal, choice))
    }

    /** Sends [tap] in its turn ([change]). */
    private fun send(tap: Tap) {
        waiting += tap
        when (tap) {
            is Tap.Reroll -> change(tap) { show(server.rerollMeal(week, tap.meal.day, tap.meal.slot)) }
            is Tap.Move -> change(tap) { show(server.moveDinner(week, tap.meal.day, tap.toDay)) }
            is Tap.Lock -> change(tap) { show(server.setMealLocked(week, tap.meal.day, tap.meal.slot, tap.locked)) }
            is Tap.Remove -> change(tap) { show(server.removeMeal(week, tap.meal.day, tap.meal.slot)) }
            is Tap.RemoveSide -> change(tap) { show(server.removeSide(week, tap.meal.day, tap.meal.slot)) }
            is Tap.RemovePrep -> change(tap) { show(server.removePrep(week, tap.prep.id)) }
            is Tap.EatSpare -> {
                eating += tap.spare
                change(tap, ended = { eating -= tap.spare }) { show(server.eatSpare(week, tap.spare.prepId, SpareMove(tap.spare.skipped, tap.slot))) }
            }
            is Tap.Status -> setStatus(tap)
            is Tap.InPlaceOfSkipped -> change(tap) {
                show(server.chooseStandard(week, tap.meal.day, tap.meal.slot, tap.choice.recipeId, eaten = false).also(::sayRestocked).plan)
            }
        }
    }

    /** Marks the meal of [tap] as it asks; skipped, the standard meals that can take its place are offered ([skipped]). */
    private fun setStatus(tap: Tap.Status) {
        val meal = tap.meal
        val status = tap.status
        val offer: suspend Turn.() -> Unit = {
            val choices = standardChoices(standard, meal.day, meal.slot, skipped = meal.recipeId)
            // The standard meals known are the shown week's: a meal of a week left meanwhile gets no offer.
            if (status == MealStatus.SKIPPED && stillShown && choices.isNotEmpty()) skipped = meal to choices
        }
        change(tap, then = offer) {
            server.setMealStatus(week, meal.day, meal.slot, status)
            // Marked on the server: shown so at once, and kept so when the week cannot be fetched after it, with the line at
            // the bottom saying the week shown may be out of date.
            mark(meal, status)
            refresh()
        }
    }

    /**
     * Hands the taps still waiting their turn to the Plan Android makes again in place of this one, as the activity is
     * made again (the phone turned): this Plan's client is closed with it, so they would be lost (issue 433). The change
     * that runs is not handed on, as it has reached the server or is about to, and sending it twice could eat a share or
     * swap twice: it ends on the closed client ([ChangeQueue.release]), and the queue made again waits for it.
     */
    fun handOver() {
        handedOver = waiting.toList()
    }

    /** The taps the Plan before this one handed over ([handOver]), taken as this one is made, for [sendHandedOver]. */
    private var fromBefore: List<Tap> = emptyList()

    /**
     * Sends the taps the Plan before this one handed over, in the order they were made, behind what it had on its way
     * ([ChangeQueue.release]); the screen does it once it is shown.
     */
    fun sendHandedOver() {
        fromBefore.forEach(::send)
        fromBefore = emptyList()
    }

    fun dismissSkipped() {
        skipped = null
    }

    /**
     * Puts the recipe [recipeId] in [day]'s [slot] and shows the plan, by the route of the standard meals when it is one of
     * [standardIds] (it keeps a skipped prepped meal's share in the box); [closePicker] runs once it went in, or got no
     * answer in time ([fromDialog]). A refusal, or a server from before the route, is thrown as an [AppError] for the
     * picker to show; the picker then stays open.
     */
    suspend fun choose(day: Int, slot: MealSlot, recipeId: Long, standardIds: Set<Long>, closePicker: () -> Unit) {
        val result = load {
            fromDialog(closePicker) {
                val plan = if (recipeId in standardIds) {
                    server.chooseStandard(week, day, slot, recipeId, eaten = false).also(::sayRestocked).plan
                } else {
                    server.chooseRecipe(week, day, slot, recipeId) ?: throw AppError(strings()(PlanMsg.PLAN_CHOOSE_UNSUPPORTED))
                }
                show(plan)
            }
        }
        if (result is Load.Failed) throw AppError(failureSentence(result))
    }

    /**
     * Writes a recipe for [meal] and puts it in the plan; what goes wrong is thrown for the dialog that asked, but for no
     * answer in time, which is said as the dialog closes ([fromDialog]).
     */
    suspend fun generate(meal: PlannedMeal, request: GenerateRequest) {
        fromDialog({}) { show(server.generateIntoPlan(week, meal.day, meal.slot, request)) }
    }

    /** Makes the prep [input] and shows the plan; null when it went through ([closeDialog] ran first), else the sentence for the dialog. */
    suspend fun makePrep(input: PrepInput, closeDialog: () -> Unit): String? =
        closingWhenSent(closeDialog) { show(server.createPrep(week, input)) }

    /** Adds a side of [side] next to a meal from prep [prepId] and shows the plan; null when it went through, else the sentence for the dialog. */
    suspend fun addSide(prepId: Long, side: PrepSlot, closeDialog: () -> Unit): String? =
        closingWhenSent(closeDialog) { show(server.addSide(week, prepId, side)) }

    /** Makes a dialog's change ([fromDialog]): null when it went through or got no answer ([closeDialog] ran), else the sentence for the dialog. */
    private suspend fun closingWhenSent(closeDialog: () -> Unit, send: suspend Turn.() -> Unit): String? =
        (load { fromDialog(closeDialog, send) } as? Load.Failed)?.let { failureSentence(it) }

    /** Tells which ingredients choosing a standard meal made staples again, so the shopping list names them to restock. */
    private fun sayRestocked(chosen: StandardChosen) {
        if (chosen.addedStaples.isNotEmpty()) scope.launch { say(strings()(PlanMsg.STANDARD_RESTOCK, chosen.addedStaples.joinToString(", "))) }
    }

    companion object {
        /** The place the screen starts at: this week, or [startWeek], which a tapped notification asks for. */
        fun start(now: String, startWeek: String?) = Place(now, startWeek ?: now)

        /**
         * The taps a Plan handed over as Android made the activity again ([handOver]), for the Plan made again in its place.
         * They live as long as the process, never in the saved state: after the process was ended they may have been sent.
         */
        private var handedOver: List<Tap> = emptyList()

        /** Drops the taps no Plan took; the app does it while no one is logged in, so none reach the next login. */
        fun dropHandedOver() {
            handedOver = emptyList()
        }

        /**
         * Saves [Place] as values Android can keep, and makes a new state at that place with [create]; the state made again
         * takes the taps the one before handed over ([handOver]).
         */
        fun saver(create: (Place) -> PlanState): Saver<PlanState, Any> = listSaver(
            save = { listOf(it.place.thisWeek, it.place.weekStart, Json.encodeToString(skippedSerializer, it.place.skipped)) },
            restore = { saved ->
                val skipped = (saved.getOrNull(2) as String?)?.let { Json.decodeFromString(skippedSerializer, it) }
                create(Place(saved[0] as String, saved[1] as String, skipped)).also {
                    it.fromBefore = handedOver
                    handedOver = emptyList()
                }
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
