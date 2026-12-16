package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.barcodeIn
import dev.tobins.mealplanner.app.recipes.startingAmount
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.nutrition.units
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * What the diary's scanner of `docs/design/log-ux/Scan.dc.html` loads, sends and shows (issue 523); the composable draws it
 * over the camera and tells it what the person did. A plain class in the screen's own [scope], with [Place] saved for a
 * re-created activity. The camera is not here: it hands over each barcode it reads ([read]), as "Type the number instead" does.
 *
 * A barcode is asked of the server, which answers the account's own food of it. For one the sheet opens ([sheet]) with the
 * amount of last time, less and more, and the food's units; "Add, scan next" puts it with the foods waiting ([waiting]) and
 * reads the next barcode, "Log at" logs it with those at [time] on [date] as one group of the day. A barcode the account has
 * no food of goes to the new-food form, which the caller opens ([read]'s `onNew`). One lookup and one logging at a time; a
 * failure is said with [say] and the scanner stays as it was.
 *
 * Opened from Log food ([Place.logFood]), the foods picked there wait in the scanner from the start, and the combos and
 * recipes picked there are counted with them; "Log at" then hands the foods back to Log food, which logs them with those.
 */
internal class ScannerState(
    private val server: ScannerServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place,
) {
    /** What the scanner keeps for a re-created activity: the day and time it logs at, the foods waiting, the sheet open and what was read. */
    @Serializable
    data class Place(
        val date: String,
        val time: String,
        val waiting: List<Waiting> = emptyList(),
        /** The sheet open over the camera, or null. */
        val sheet: AmountSheetState.Place? = null,
        /** How many times the account logged the sheet's food before. */
        val timesLogged: Int = 0,
        /** The barcode read last, while its lookup runs or its sheet is open. */
        val read: String? = null,
        /** Whether the number is being typed instead. */
        val typing: Boolean = false,
        /** Opened from Log food: what stays picked there (combos, recipes); null when opened from the diary. */
        val logFood: OnLogFood? = null,
        /** Whether the camera was refused: not asked again by a turn of the phone, only when the scanner is opened anew. */
        val refused: Boolean = false,
    )

    /** What stays picked on Log food while the scanner is open over it: [count] combos and recipes of [kcal] kcal. */
    @Serializable
    data class OnLogFood(val count: Int = 0, val kcal: Int = 0)

    /** A food waiting to be logged, after "Add, scan next": [amount] of [unit] of [food]. */
    @Serializable
    data class Waiting(val food: Ingredient, val amount: Double, val unit: String) {
        /** Its kcal, whole, or null when they cannot be counted. */
        val kcal: Int? get() = amountOf(food, amount, unit).kcal?.roundToInt()

        val input: MealFoodInput get() = MealFoodInput(food.id, amount, unit)
    }

    /** What was logged, for the diary's bar with "Undo": its [label] (the food's name, or how many foods), its [kcal] and the [entryIds] it made on [date]. */
    class Logged(val date: String, val label: String, val kcal: Int, val entryIds: List<Long>)

    /** Whether the camera may be used, as far as it is known; [ASKING] until the permission is answered. */
    enum class Camera { ASKING, ON, REFUSED, UNAVAILABLE }

    /** Opened from Log food: what stays picked there, counted with the foods waiting; null from the diary. */
    val logFood: OnLogFood? = place.logFood

    /** The ISO date the foods are logged on: the day the diary showed. */
    val date: String = place.date

    /** The time of day the foods are logged at, `HH:mm`: when the scanner was opened. */
    val time: String = place.time

    /** The foods waiting to be logged, in the order they were added. */
    val waiting = mutableStateListOf<Waiting>().apply { addAll(place.waiting) }

    /** The sheet of the food found, open over the camera, or null. */
    var sheet: AmountSheetState? by mutableStateOf(place.sheet?.let(::sheetAt))
        private set

    /** How many times the account logged the sheet's food before. */
    var timesLogged: Int by mutableStateOf(place.timesLogged)
        private set

    /** The barcode read last, while its lookup runs or its sheet is open; null while the camera waits for one. */
    var lastRead: String? by mutableStateOf(place.read)
        private set

    /** Whether a barcode is being looked up. */
    var looking: Boolean by mutableStateOf(false)
        private set

    /** Whether the foods are being logged; once they went through it stays, as the scanner is left. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** Whether the number is being typed instead ("Type the number instead"). */
    var typing: Boolean by mutableStateOf(place.typing)
        private set

    var camera: Camera by mutableStateOf(if (place.refused) Camera.REFUSED else Camera.ASKING)
        private set

    /** Whether the torch is lit. */
    var torch: Boolean by mutableStateOf(false)
        private set

    /** Whether the camera has a torch, as it says once it is open. */
    var hasTorch: Boolean by mutableStateOf(false)
        private set

    /** The barcode just added, which the camera still sees for a moment and is not read again for [IGNORE_MILLIS]. */
    private var ignored: String? = null

    val place: Place get() = Place(date, time, waiting.toList(), sheet?.place, timesLogged, lastRead, typing, logFood, camera == Camera.REFUSED)

    /** Whether the camera reads barcodes now: allowed, and nothing open or on its way over it. */
    val reading: Boolean get() = camera == Camera.ON && sheet == null && !looking && !busy && !typing

    /** How many foods wait, with what stays picked on Log food when the scanner was opened there. */
    val waitingCount: Int get() = waiting.size + (logFood?.count ?: 0)

    /** The kcal of the foods waiting, as their rows would say them: the sum of their whole numbers, with Log food's. */
    val waitingKcal: Int get() = waiting.sumOf { it.kcal ?: 0 } + (logFood?.kcal ?: 0)

    /** The camera's permission was answered: [allowed] or not. */
    fun cameraAnswered(allowed: Boolean) {
        camera = if (allowed) Camera.ON else Camera.REFUSED
    }

    /** The camera could not be opened. */
    fun cameraUnavailable() {
        camera = Camera.UNAVAILABLE
    }

    /** The camera said whether it has a torch. */
    fun torchKnown(has: Boolean) {
        hasTorch = has
        if (!has) torch = false
    }

    fun toggleTorch() {
        if (hasTorch) torch = !torch
    }

    /** Opens the field to type the number in, in place of the camera's reading. */
    fun typeNumber() {
        if (sheet == null && !looking && !busy) typing = true
    }

    fun cancelTyping() {
        typing = false
    }

    /** The number typed: looked up as a barcode the camera read, when it is one (8 to 14 digits, spaces left out); [onNew] as [read]'s. */
    fun typed(text: String, onNew: (String) -> Unit) {
        val digits = barcodeIn(text) ?: return
        typing = false
        lookUp(digits, onNew)
    }

    /**
     * A barcode the camera read: asked of the server, unless the camera does not read now ([reading]) or it is the one just
     * added. The account's food opens the sheet; a barcode the account has no food of goes to [onNew], for the new-food form.
     */
    fun read(digits: String, onNew: (String) -> Unit) {
        if (!reading || digits == ignored) return
        lookUp(digits, onNew)
    }

    private fun lookUp(digits: String, onNew: (String) -> Unit) {
        if (looking || busy || sheet != null) return
        lastRead = digits
        looking = true
        scope.launch {
            when (val answer = load { server.scannedFood(digits) }) {
                is Load.Ready -> {
                    looking = false
                    val food = answer.value.food
                    if (food != null) open(food, answer.value) else {
                        lastRead = null
                        onNew(digits)
                    }
                }
                is Load.Failed -> {
                    looking = false
                    lastRead = null
                    say(failureSentence(answer, TrackingMsg.SCAN_LOOKUP_FAILED))
                }
                Load.Loading -> looking = false
            }
        }
    }

    /**
     * Opens the sheet of [food] in the amount it was logged in last, when it still has that unit; else one of its first
     * portion, else the amount a food starts in.
     */
    private fun open(food: Ingredient, found: ScannedFood) {
        val lastUnit = found.lastUnit?.takeIf { unit -> food.units.any { portionKey(it) == portionKey(unit) } }
        val last = found.lastAmount?.takeIf { lastUnit != null && it > 0 }
        val (amount, unit) = when {
            last != null && lastUnit != null -> last to lastUnit
            food.portions.isNotEmpty() -> 1.0 to food.portions.first().name
            else -> startingAmount(food)
        }
        timesLogged = found.timesLogged
        sheet = sheetAt(AmountSheetState.Place(food, amount, unit, lastTime = last != null, selected = false, everyPortion = true))
    }

    /** Closes the sheet without adding its food: the camera reads again. */
    fun closeSheet() {
        if (busy) return
        sheet = null
        lastRead = null
    }

    /** "Add, scan next": the sheet's food waits with the others, and the camera reads the next barcode (not this one again at once). */
    fun addAndScanNext() {
        val open = sheet ?: return
        val amount = open.amount?.takeIf { open.ready } ?: return
        if (busy) return
        add(Waiting(open.food, amount, open.unit))
        val added = lastRead
        ignored = added
        sheet = null
        lastRead = null
        scope.launch {
            delay(IGNORE_MILLIS)
            if (ignored == added) ignored = null
        }
    }

    /**
     * Puts [food] with the foods waiting: a food scanned again is one food, its amounts added up, in its unit when both are
     * in the same one, else in its base unit (grams, millilitres for a drink) by what they weigh. Amounts that cannot be
     * added (a unit whose weight is not known) wait beside each other, one for each unit, and are all logged.
     */
    private fun add(food: Waiting) {
        val ofFood = waiting.indices.filter { waiting[it].food.id == food.food.id }
        val sameUnit = ofFood.firstOrNull { waiting[it].unit == food.unit }
        if (sameUnit != null) {
            waiting[sameUnit] = waiting[sameUnit].let { it.copy(amount = it.amount + food.amount) }
            return
        }
        for (at in ofFood) {
            val merged = inBaseUnit(waiting[at], food) ?: continue
            waiting[at] = merged
            return
        }
        waiting += food
    }

    /** [a] and [b] of one food together in its base unit, whole; null when what either weighs is not known. */
    private fun inBaseUnit(a: Waiting, b: Waiting): Waiting? {
        val sheet = AmountSheetState(AmountSheetState.Place(a.food, 1.0, AmountSheetState.baseUnit(a.food)))
        val weight = (sheet.weightOfOne(a.unit) ?: return null) * a.amount + (sheet.weightOfOne(b.unit) ?: return null) * b.amount
        return Waiting(a.food, weight.roundToInt().toDouble(), sheet.baseUnit)
    }

    /** The foods waiting as Log food picks them, for the caller that opens it with them (closing the scanner, a new food). */
    val picks: List<Pick.OfFood> get() = waiting.map { Pick.OfFood(it.food.id, it.amount, it.unit) }

    /**
     * "Log at" on the sheet: its food with the foods waiting, as one group; [onLogged] once it went through. Opened from
     * Log food, the sheet's food waits with the others and they all go to [onHandBack], for Log food to log with what it has.
     */
    fun logSheet(onLogged: (Logged) -> Unit, onHandBack: (List<Pick.OfFood>) -> Unit) {
        val open = sheet ?: return
        val amount = open.amount?.takeIf { open.ready } ?: return
        if (busy) return
        if (logFood != null) {
            add(Waiting(open.food, amount, open.unit))
            sheet = null
            lastRead = null
            handBack(onHandBack)
        } else {
            log(waiting.toList() + Waiting(open.food, amount, open.unit), onLogged)
        }
    }

    /** "Log at" beside the foods waiting: those, as one group, or handed back to Log food as [logSheet] does. */
    fun logWaiting(onLogged: (Logged) -> Unit, onHandBack: (List<Pick.OfFood>) -> Unit) {
        if (sheet != null || busy) return
        if (logFood != null) handBack(onHandBack) else log(waiting.toList(), onLogged)
    }

    /** The foods waiting go to Log food, which logs them; the scanner is left, so nothing is read or sent after. */
    private fun handBack(onHandBack: (List<Pick.OfFood>) -> Unit) {
        busy = true
        onHandBack(picks)
    }

    private fun log(foods: List<Waiting>, onLogged: (Logged) -> Unit) {
        if (busy || foods.isEmpty()) return
        busy = true
        scope.launch {
            when (val answer = load { server.logFoods(LogUsualInput(date, time, null, foods.map { it.input })) }) {
                is Load.Ready -> {
                    waiting.clear()
                    sheet = null
                    val t = strings()
                    val label = foods.singleOrNull()?.food?.name ?: t(TrackingMsg.GROUP_FOODS, foods.size)
                    onLogged(Logged(date, label, foods.sumOf { it.kcal ?: 0 }, answer.value.entryIds))
                }
                is Load.Failed -> {
                    busy = false
                    say(changeFailureSentence(answer, TrackingMsg.LOG_FAILED))
                }
                Load.Loading -> busy = false
            }
        }
    }

    private fun sheetAt(place: AmountSheetState.Place) = AmountSheetState(place, strings().locale.decimalSeparator)

    companion object {
        /** How long the barcode just added is not read again, while the pack is taken away from the camera. */
        const val IGNORE_MILLIS = 3_000L

        /** The place the scanner starts at: logging on [date] at [time] (`HH:mm`), with nothing waiting. */
        fun start(date: String, time: String) = Place(date, time)

        /** The place the scanner starts at from Log food: its [foods] waiting, and [others] staying picked there. */
        fun fromLogFood(date: String, time: String, foods: List<Waiting>, others: OnLogFood) = Place(date, time, foods, logFood = others)

        private val json = Json

        /** Saves [Place] as one text Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> ScannerState): Saver<ScannerState, String> = Saver(
            save = { json.encodeToString(Place.serializer(), it.place) },
            restore = { create(json.decodeFromString(Place.serializer(), it)) },
        )
    }
}
