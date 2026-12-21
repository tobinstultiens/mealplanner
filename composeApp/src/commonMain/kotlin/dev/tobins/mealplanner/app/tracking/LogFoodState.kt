package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.UsualAround
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.app.Language
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.recipes.FoodSearchState
import dev.tobins.mealplanner.app.recipes.Found
import dev.tobins.mealplanner.app.recipes.alsoNamed
import dev.tobins.mealplanner.app.recipes.found
import dev.tobins.mealplanner.app.recipes.nameFor
import dev.tobins.mealplanner.app.recipes.startingAmount
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.nutrition.portionKey
import dev.tobins.mealplanner.nutrition.units
import dev.tobins.mealplanner.search.folded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** The three lists under the search: what was logged lately, the account's combos and its recipes. */
enum class LogTab { RECENT, COMBOS, RECIPES }

/**
 * Something picked to be logged: a food in an amount of one of its units, a combo, or a serving of one of my recipes. A
 * pick is kept by its [key], so a food, a combo or a recipe is picked once; only the scanner hands back a food in two units
 * that cannot be added, which are then two picks of one key.
 */
@Serializable
sealed interface Pick {
    val key: String

    @Serializable
    @SerialName("food")
    data class OfFood(val ingredientId: Long, val amount: Double, val unit: String) : Pick {
        override val key: String get() = "food:$ingredientId"
    }

    @Serializable
    @SerialName("combo")
    data class OfCombo(val comboId: Long) : Pick {
        override val key: String get() = "combo:$comboId"
    }

    @Serializable
    @SerialName("recipe")
    data class OfRecipe(val recipeId: Long) : Pick {
        override val key: String get() = "recipe:$recipeId"
    }
}

/**
 * One row of the list: its [name], the [kcal] it counts (null when they cannot be counted) and what picking it picks. The
 * numbers beside the name are what the row's [pick] counts, so that the picked sum is the sum of the rows shown.
 */
internal sealed interface LogRow {
    val key: String
    val name: String
    val kcal: Int?

    /** What a tap on the row's plus picks; null for a NEVO food the account does not have yet, which picking first adds. */
    val pick: Pick?

    /** A food in [amount] of [unit]: the one last logged, the one picked, or the one a food starts in. */
    data class OfFood(
        override val key: String,
        override val name: String,
        override val kcal: Int?,
        override val pick: Pick.OfFood?,
        val amount: Double,
        val unit: String,
        val grams: Double?,
        val proteinG: Double?,
        val fibreG: Double?,
        /** The other amounts picked of the food, in units that cannot be added to [amount] (see [Pick]); empty for nearly every row. */
        val also: List<Pick.OfFood> = emptyList(),
        /** The NEVO food this row stands for, while the account has no ingredient of it. */
        val newFood: Food? = null,
        /** Whether the food is one the account made, with values of its own, which "Edit food" can change. */
        val editable: Boolean = false,
        /** The name the search found the food by when [name] does not hold what was typed (issue 775): its other language's name or its synonym. */
        val alsoNamed: String? = null,
    ) : LogRow {
        /**
         * The one number a row says besides its amount: the protein of a food that is rich in it, else its fibre when it has
         * a good deal, else none, so that a row is not full of numbers that do not matter for that food.
         */
        val highlight: Highlight?
            get() = when {
                (proteinG ?: 0.0) >= HIGH_PROTEIN_G -> Highlight(Nutrient.PROTEIN, proteinG!!)
                (fibreG ?: 0.0) >= HIGH_FIBRE_G -> Highlight(Nutrient.FIBRE, fibreG!!)
                else -> null
            }
    }

    /** A combo: its foods' names and what they add up to now. */
    data class OfCombo(
        override val name: String,
        override val kcal: Int?,
        override val pick: Pick.OfCombo,
        val foodNames: List<String>,
        val proteinG: Double,
    ) : LogRow {
        override val key: String get() = pick.key
    }

    /** One serving of one of my recipes. */
    data class OfRecipe(
        override val name: String,
        override val kcal: Int?,
        override val pick: Pick.OfRecipe,
        val proteinG: Double?,
        val fibreG: Double?,
    ) : LogRow {
        override val key: String get() = pick.key
    }

    /** [grams] of a [nutrient]. */
    data class Highlight(val nutrient: Nutrient, val grams: Double)

    companion object {
        /** From this much protein a food says it in its row. */
        const val HIGH_PROTEIN_G = 10.0

        /** From this much fibre a food that is not rich in protein says it. */
        const val HIGH_FIBRE_G = 2.0
    }
}

/**
 * What the log-food screen loads, sends and shows while that runs or fails (issue 468); the composable draws what is here
 * and tells it what the person did. A plain class in the screen's own [scope], with [Place] saved for a re-created activity.
 *
 * It holds the day and the time to log at ([time], an hour at a time), the search ([query]), the list shown, and what is
 * picked ([picks]): foods in an amount, combos and servings of recipes, from any list. Logging sends the foods together as one
 * group, and each combo and each recipe as the group of its own that the server makes of it; what went through is no longer
 * picked, so that a second try sends only the rest. Only one change runs at a time ([busy]); a failure is said with [say] and
 * the screen stays as it was.
 *
 * Issue 521: the amount sheet of a food ([sheet]) picks it in another amount or logs it at once; what is added empties the
 * search and asks the focus for it again ([searchFocus]); a scan started on the screen opens the new-food form with what it
 * came to ([scanned]).
 */
internal class LogFoodState(
    private val server: LogFoodServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place,
) {
    /** What the screen keeps for a re-created activity: the day, the time, the list, the search, what is picked and the form open. */
    @Serializable
    data class Place(
        val date: String,
        val time: String,
        val tab: LogTab = LogTab.RECENT,
        val query: String = "",
        val picks: List<Pick> = emptyList(),
        val newFood: FoodSource? = null,
        /** The id of the food whose form is open to change it, or null. */
        val editFood: Long? = null,
        /** The amount sheet open over the list, or null. */
        val sheet: AmountSheetState.Place? = null,
        /** What the scan that opened the new-food form came to, for the form to take; null when it was not opened by a scan. */
        val scanned: ScanResult? = null,
    )

    /** The ISO date the food is logged on: the day the diary showed. */
    val date: String = place.date

    /** The time of day to log at, `HH:mm`. */
    var time: String by mutableStateOf(place.time)
        private set

    var tab: LogTab by mutableStateOf(place.tab)
        private set

    /** What is typed in the search; two letters or more search, and the list then shows what was found. */
    var query: String by mutableStateOf(place.query)
        private set

    /** The source the new-food form is open with, or null while it is not open. */
    var newFood: FoodSource? by mutableStateOf(place.newFood)
        private set

    /** The id of the food the new-food form is open to change, or null while it is not. */
    var editFood: Long? by mutableStateOf(place.editFood)
        private set

    /** What the scan that opened the new-food form came to, which the form takes as its first scan; null when it was not opened by a scan. */
    var scanned: ScanResult? by mutableStateOf(place.scanned)
        private set

    /** The amount sheet of a food, open over the list (issue 521), or null while it is not open. */
    var sheet: AmountSheetState? by mutableStateOf(place.sheet?.let(::sheetAt))
        private set

    /**
     * How often the search asked for the focus, with the keyboard: when the screen opens and after a food was added (issue 521).
     * A key of the screen's effect that gives it the focus.
     */
    var searchFocus: Int by mutableIntStateOf(1)
        private set

    /** What is picked, in the order it was picked. */
    val picks = mutableStateListOf<Pick>().apply { addAll(place.picks) }

    /** True while something is made or sent; once what was picked went through it stays, as the screen is left. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The account's ingredients: the numbers of every food are counted from them. */
    var catalogue: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set
    /** Every food the account logged, newest first, in the amount of last time (issue 764); the first ones are the Recent list. */
    private var logged: Load<List<RecentFood>> by mutableStateOf(Load.Loading)
    private var combos: Load<List<Combo>> by mutableStateOf(Load.Loading)
    private var recipes: Load<List<RecipeServing>> by mutableStateOf(Load.Loading)

    /** What the server last said is usual around an hour, which [usualRows] uses only while it is the hour logged at; null until it is there or when it could not be had. */
    private var usualAround: UsualAround? by mutableStateOf(null)
    private val search = FoodSearchState(server)

    /** The account's ingredients once loaded. */
    val ingredients: List<Ingredient>? get() = (catalogue as? Load.Ready)?.value

    val place: Place get() = Place(date, time, tab, query, picks.toList(), newFood, editFood, sheet?.place, scanned)

    /** The food the form is open to change, from the catalogue as it is now. */
    val editing: Ingredient? get() = editFood?.let { id -> ingredients?.firstOrNull { it.id == id } }

    /** Whether the list shows what the search found instead of the open tab. */
    val searching: Boolean get() = query.trim().length >= MIN_QUERY

    /** Why the search for NEVO foods failed, said under the list; what it found before stays. */
    val searchFailed: Load.Failed? get() = search.failed

    /** The rows of the list shown: what the search found while one is typed, else the open tab's. */
    val rows: Load<List<LogRow>> get() = if (searching) results() else when (tab) {
        LogTab.RECENT -> both(catalogue, logged) { all, foods -> usualRows(all).let { usual -> usual + recentRows(all, foods.take(RecentFood.LISTED)).filter { row -> usual.none { it.key == row.key } } } }
        LogTab.COMBOS -> both(catalogue, combos) { all, saved -> saved.map { comboRow(it, all) } }
        LogTab.RECIPES -> recipes.map { list -> list.map(::recipeRow) }
    }

    /** The hour the usual foods are around: the hour logged at, `16:00`. */
    val usualHour: String get() = clock(hourAndMinute(time).first, 0)

    /**
     * How many rows at the start of [rows] are the usual ones, under "Usual around [usualHour]" (issue 527); the rest follow
     * by when they were last logged. None on the other tabs, in a search, or while nothing is usual around the hour.
     */
    val usualCount: Int get() = ingredients?.takeIf { tab == LogTab.RECENT && !searching }?.let { usualRows(it).size } ?: 0

    /** The kcal of everything picked, as the rows say it: the sum of their whole numbers. */
    val pickedKcal: Int get() = picks.sumOf { kcalOf(it) ?: 0 }

    /** The names of what is picked, in the order it was picked; a food picked in two units is named once, as its row is one. */
    val pickedNames: List<String> get() = picks.distinctBy { it.key }.mapNotNull(::nameOf)

    /** The foods that are picked, which are what a new combo is made of. */
    val pickedFoods: List<Pick.OfFood> get() = picks.filterIsInstance<Pick.OfFood>()

    fun isPicked(row: LogRow): Boolean = picks.any { it.key == row.key }

    /** Loads again: the retry of an error, which also asks again for the usual foods that could not be had. */
    fun reload() {
        reloads++
        scope.launch { loadUsual() }
    }

    /** Loads what the lists are made of, all at once; a list that fails keeps the others usable. */
    suspend fun loadAll() = coroutineScope {
        launch { catalogue = load { server.ingredients() } }
        launch { logged = load { server.loggedFoods() } }
        launch { combos = load { server.combos() } }
        launch { recipes = load { server.recipes() } }
    }

    /**
     * Asks what is usual around [usualHour] on [date], by the rule of the diary; the screen runs it in an effect keyed by the
     * hour. A failure leaves the list without the section: the foods are all still there below.
     */
    suspend fun loadUsual() {
        val asked = usualHour
        (load { server.usual(date, asked) } as? Load.Ready)?.let { usualAround = it.value }
    }

    /** The search for NEVO foods, after a pause in typing; the screen runs it in an effect keyed by [query]. */
    suspend fun searchFoods() = search.search(query)

    fun show(tab: LogTab) {
        this.tab = tab
        query = ""
    }

    fun type(text: String) {
        query = text
    }

    /** An hour earlier: the whole hour before, or this one's when it is not whole; after midnight, 23:00. */
    fun earlier() {
        val (hour, minute) = hourAndMinute(time)
        time = clock(if (minute == 0) (hour + 23) % 24 else hour, 0)
    }

    /** An hour later: the next whole hour; after 23:00, 00:00. */
    fun later() {
        time = clock((hourAndMinute(time).first + 1) % 24, 0)
    }

    /**
     * Picks [row] or, when it is picked, takes it out again. A NEVO food the account has not got is made an ingredient first.
     * What is added empties the search and gives it the focus again, for the next food.
     */
    fun toggle(row: LogRow) {
        if (busy) return
        val pick = row.pick
        when {
            isPicked(row) -> picks.removeAll { it.key == row.key }
            pick != null -> {
                picks += pick
                readyForNext()
            }
            row is LogRow.OfFood && row.newFood != null -> addNewFood(row.newFood)
        }
    }

    /**
     * Opens the amount sheet of the food of [row], with the amount it shows selected: the one picked, else the one of last
     * time, else the one the food starts in. A NEVO food the account has not got is made an ingredient only once it is added.
     */
    fun openAmount(row: LogRow.OfFood) {
        if (busy) return
        val food = row.pick?.let { pick -> ingredients?.firstOrNull { it.id == pick.ingredientId } }
            ?: row.newFood?.let { Ingredient(NEW_FOOD_ID, row.name, it, null, null, null, null, false) }
            ?: return
        val lastTime = row.pick != null && !isPicked(row) && logged.ready.orEmpty().any { it.ingredientId == food.id && it.amount == row.amount && it.unit == row.unit }
        sheet = sheetAt(AmountSheetState.Place(food, row.amount, row.unit, lastTime))
    }

    /**
     * Closes the amount sheet without picking anything. The search does not ask for the focus: that would scroll the list up
     * to it under the person's finger, and a press during that scroll only stops it (the emulator check of issue 521).
     */
    fun closeAmount() {
        sheet = null
    }

    /** "Add to the meal": picks the food of the sheet in its amount, in place of what was picked of it, and closes the sheet. */
    fun addFromSheet() {
        val open = sheet ?: return
        val amount = open.amount?.takeIf { open.ready } ?: return
        if (busy) return
        pickFromSheet(open, amount) {}
    }

    /**
     * "Log at": picks the food of the sheet as [addFromSheet] does and logs it with everything picked before, at [time] on
     * [date]; [onLogged] once all of it went through, with what it added.
     */
    fun logFromSheet(onLogged: (ScannerState.Logged) -> Unit) {
        val open = sheet ?: return
        val amount = open.amount?.takeIf { open.ready } ?: return
        if (busy) return
        pickFromSheet(open, amount) { log(onLogged) }
    }

    /** Picks [amount] of the sheet's food in its unit, making a NEVO food an ingredient first; then [then]. */
    private fun pickFromSheet(open: AmountSheetState, amount: Double, then: () -> Unit) {
        val food = open.food
        if (food.id != NEW_FOOD_ID) {
            pick(Pick.OfFood(food.id, amount, open.unit))
            sheet = null
            readyForNext()
            then()
            return
        }
        val nevo = food.food ?: return
        busy = true
        scope.launch {
            val made = make(nevo) ?: return@launch
            pick(Pick.OfFood(made.id, amount, open.unit))
            busy = false
            sheet = null
            readyForNext()
            then()
        }
    }

    /** [pick] in place of what was picked of its food (in whatever units), or added after what is picked. */
    private fun pick(pick: Pick.OfFood) {
        val at = picks.indexOfFirst { it.key == pick.key }
        if (at < 0) {
            picks += pick
            return
        }
        picks[at] = pick
        picks.removeAll { it.key == pick.key && it !== pick }
    }

    /** After a food was added: the search is empty and has the focus again. */
    private fun readyForNext() {
        query = ""
        searchFocus++
    }

    /**
     * What a scan started from the row's "Scan" came to: the new-food form opens on its barcode source and takes it, as it
     * takes a scan of its own (a barcode is looked up; a refusal or a camera that could not open is said in its panel).
     */
    fun scanned(result: ScanResult) {
        if (busy) return
        scanned = result
        newFood = FoodSource.BARCODE
    }

    /**
     * "Scan" (issue 523): the place the scanner opens at, logging at [time] on [date], with the foods picked here waiting in
     * it. They are taken out of what is picked while the scanner is open and come back with [fromScanner]; the combos and
     * recipes picked stay here and are counted in the scanner. A food not in the catalogue (still loading) stays here too.
     * Null while something is being logged.
     */
    fun toScanner(): ScannerState.Place? {
        if (busy) return null
        val foods = ingredients.orEmpty().associateBy { it.id }
        val handed = picks.filterIsInstance<Pick.OfFood>().filter { it.ingredientId in foods }
        val staying = picks.filterNot { it in handed }
        picks.removeAll(handed)
        return ScannerState.fromLogFood(
            date, time,
            handed.map { ScannerState.Waiting(foods.getValue(it.ingredientId), it.amount, it.unit) },
            ScannerState.OnLogFood(staying.size, staying.sumOf { kcalOf(it) ?: 0 }),
        )
    }

    /**
     * The scanner was left: its foods waiting ([foods]; those it was handed among them) are picked again, each in its amount.
     * A food the scanner holds in two units that cannot be added is picked in both, and logged as two entries.
     * Closed onto Log food ([back]), the search asks the focus back, which the scanner took; not when Log food is left at
     * once (logged) or the new-food form opens.
     */
    fun fromScanner(foods: List<Pick.OfFood>, back: Boolean = true) {
        picks.removeAll { it is Pick.OfFood && foods.any { food -> food.ingredientId == it.ingredientId } }
        picks += foods
        if (back) searchFocus++
    }

    /** Opens the new-food form to add a food that was not found, with the source the person chose. */
    fun addNew(source: FoodSource) {
        scanned = null
        newFood = source
    }

    /** Closes the new-food form: nothing was saved. */
    fun cancelNew() {
        newFood = null
        editFood = null
        scanned = null
    }

    /** Opens the form filled in with the food of [row], to change it; nothing happens for a food that is not the account's to change. */
    fun edit(row: LogRow) {
        if (busy || row !is LogRow.OfFood || !row.editable) return
        editFood = row.pick?.ingredientId
    }

    /**
     * Takes the food as the form saved it into the catalogue, in the place it had, so that its rows say its new name and
     * values at once. What was picked of it stays, in the unit it has still; a unit the food no longer has is picked again
     * as a food starts. What was logged before is not touched: an entry keeps the numbers it was counted with.
     */
    fun changed(food: Ingredient) {
        catalogue = Load.Ready(ingredients.orEmpty().map { if (it.id == food.id) food else it })
        picks.forEachIndexed { at, pick ->
            if (pick is Pick.OfFood && pick.ingredientId == food.id && amountOf(food, pick.amount, pick.unit).grams == null) picks[at] = pickOf(food)
        }
        editFood = null
    }

    /**
     * Takes the food that was saved in the new-food form into the catalogue. Saved only, it is picked: one of its portion,
     * when it has one. Saved to be logged ([log], "Save and log", issue 525), it is not picked yet: its amount sheet opens,
     * at one piece where it has a weight per piece, else with one portion selected where it has one, else 100 g (100 ml for a drink). The sheet's buttons then do what they do
     * for a food of the search: "Log at" logs it with what was picked before and leaves, "Add to the meal" picks it, and
     * Cancel leaves the food saved and nothing picked, with the search as it was, so that the list shows the food.
     */
    fun adopt(made: Ingredient, log: Boolean = false) {
        catalogue = Load.Ready(ingredients.orEmpty().filterNot { it.id == made.id } + made)
        val portion = made.portions.firstOrNull()?.let { 1.0 to it.name }
        newFood = null
        scanned = null
        if (log) {
            // A food never logged starts as the search starts it: at one piece when its piece weighs something, else at its portion.
            val (amount, unit) = if (made.gramsPerPiece != null) startingAmountOf(made) else portion ?: startingAmountOf(made)
            sheet = sheetAt(AmountSheetState.Place(made, amount, unit))
        } else {
            val (amount, unit) = portion ?: startingAmountOf(made)
            picks += Pick.OfFood(made.id, amount, unit)
        }
    }

    /**
     * The new-food form found its barcode on the account's [food] and the person opened that food instead of saving (issue
     * 621): the form closes with nothing saved, and [food]'s edit form opens, as its pencil opens it ([edit]). What was typed
     * in the new-food form is gone; what was picked stays, and saving or leaving the edit form comes back to the list.
     */
    fun editTaken(food: Ingredient) {
        if (busy) return
        val all = ingredients.orEmpty()
        if (all.none { it.id == food.id }) catalogue = Load.Ready(all + food)
        newFood = null
        scanned = null
        editFood = food.id
    }

    /**
     * Logs what is picked at [time] on [date]: the foods together as one group, then each combo and each recipe. Calls
     * [onLogged] once all of it went through, with what it added (for the diary's bar with "Undo"); a failure is said, and
     * what was logged already is no longer picked.
     */
    fun log(onLogged: (ScannerState.Logged) -> Unit) {
        if (busy || picks.isEmpty()) return
        busy = true
        scope.launch {
            val logged = sendPicks()
            if (logged != null) onLogged(logged) else busy = false
        }
    }

    /** Saves the picked foods as a combo named [name], and picks the combo in their place. */
    fun saveCombo(name: String) {
        val foods = pickedFoods
        if (busy || name.isBlank() || foods.isEmpty()) return
        busy = true
        scope.launch {
            when (val made = load { server.createCombo(ComboInput(name.trim(), foods.map { MealFoodInput(it.ingredientId, it.amount, it.unit) })) }) {
                is Load.Ready -> {
                    combos = Load.Ready((combos.ready.orEmpty() + made.value).sortedBy { it.name.lowercase() })
                    picks.removeAll(foods)
                    picks += Pick.OfCombo(made.value.id)
                    busy = false
                }
                is Load.Failed -> {
                    busy = false
                    say(changeFailureSentence(made, TrackingMsg.LOG_COMBO_SAVE_FAILED))
                }
                Load.Loading -> busy = false
            }
        }
    }

    /**
     * Sends the foods, then the combos, then the recipes picked; what they added, or null when one failed. Each answer names
     * the ids of exactly the entries that call inserted ([DiaryDay.addedEntryIds]), which "Undo" removes. A server from before
     * it answers none: the log then has no ids and the diary shows no bar for it, as nothing is guessed.
     */
    private suspend fun sendPicks(): ScannerState.Logged? {
        val sent = picks.toList()
        val added = mutableListOf<DiaryEntry>()
        val foods = pickedFoods
        if (foods.isNotEmpty()) {
            val input = LogFoodsInput(date, time, foods.map { MealFoodInput(it.ingredientId, it.amount, it.unit) })
            added += addedBy(went { server.logFoods(input) } ?: return null)
            picks.removeAll(foods)
        }
        for (pick in picks.filterIsInstance<Pick.OfCombo>()) {
            added += addedBy(went { server.logCombo(LogComboInput(date, time, pick.comboId)) } ?: return null)
            picks.remove(pick)
        }
        for (pick in picks.filterIsInstance<Pick.OfRecipe>()) {
            added += addedBy(went { server.logRecipe(LogRecipeInput(date, time, pick.recipeId)) } ?: return null)
            picks.remove(pick)
        }
        return ScannerState.Logged(date, labelOf(sent, added.size), added.sumOf { it.kcal ?: 0.0 }.roundToInt(), added.map { it.id })
    }

    /** The entries of [day] that the call it answered added. */
    private fun addedBy(day: DiaryDay): List<DiaryEntry> {
        val ids = day.addedEntryIds.toSet()
        return (day.untimed + day.groups.flatMap { it.entries }).filter { it.id in ids }
    }

    /** What the bar calls what was logged: the name of the one food, combo or recipe, else how many foods [entries] were. */
    private fun labelOf(sent: List<Pick>, entries: Int): String =
        sent.singleOrNull()?.let(::nameOf) ?: strings()(TrackingMsg.GROUP_FOODS, entries)

    /** Runs one logging; the day it answered, else null after saying why and leaving the screen usable again. */
    private suspend fun went(action: suspend () -> DiaryDay): DiaryDay? = when (val result = load(action)) {
        is Load.Ready -> result.value
        is Load.Failed -> {
            busy = false
            say(changeFailureSentence(result, TrackingMsg.LOG_FAILED))
            null
        }
        Load.Loading -> null
    }

    /** Makes the account an ingredient of [food], which the search found, and picks it. A failure is said and nothing is picked. */
    private fun addNewFood(food: Food) {
        busy = true
        scope.launch {
            val made = make(food) ?: return@launch
            picks += pickOf(made)
            busy = false
            readyForNext()
        }
    }

    /** Makes the account an ingredient of the NEVO [food] and puts it in the catalogue; null, said and no longer [busy], when that failed. */
    private suspend fun make(food: Food): Ingredient? {
        val all = ingredients.orEmpty()
        return when (val made = load { server.createIngredient(IngredientInput(nameFor(food, all), nevoCode = food.nevoCode)) }) {
            is Load.Ready -> made.value.also { catalogue = Load.Ready(all + it) }
            is Load.Failed -> {
                busy = false
                say(changeFailureSentence(made, TrackingMsg.LOG_FOOD_ADD_FAILED))
                null
            }
            Load.Loading -> {
                busy = false
                null
            }
        }
    }

    private fun sheetAt(place: AmountSheetState.Place) = AmountSheetState(place, strings().locale.decimalSeparator)

    private fun pickOf(ingredient: Ingredient): Pick.OfFood = startingAmountOf(ingredient).let { (amount, unit) -> Pick.OfFood(ingredient.id, amount, unit) }

    /**
     * The amount a food starts in when it is picked or its sheet opens (issue 764): the one it was logged in last, else the
     * one a recipe line of it starts in, which is also the start when the unit last used is gone from the food.
     */
    private fun startingAmountOf(ingredient: Ingredient): Pair<Double, String> =
        (logged as? Load.Ready)?.value?.firstOrNull { it.ingredientId == ingredient.id }?.let { inUnitOf(ingredient, it.amount, it.unit) } ?: startingAmount(ingredient)

    /** [amount] of [unit] while [ingredient] still has that unit (its portion or piece may have gone since); else where it starts. */
    private fun inUnitOf(ingredient: Ingredient, amount: Double, unit: String): Pair<Double, String> =
        if (ingredient.units.any { portionKey(it) == portionKey(unit) }) amount to unit else startingAmount(ingredient)

    private fun recentRows(all: List<Ingredient>, lately: List<RecentFood>): List<LogRow> {
        val byId = all.associateBy { it.id }
        return lately.mapNotNull { food -> byId[food.ingredientId]?.let { ingredient -> inUnitOf(ingredient, food.amount, food.unit).let { (amount, unit) -> foodRow(ingredient, amount, unit) } } }
    }

    /**
     * The rows of what is usual around the hour logged at: a food in the amount of last time, a combo as the account's combo
     * of that name now. A food gone from the catalogue and a combo gone or renamed are left out; an answer for another hour is not used.
     */
    private fun usualRows(all: List<Ingredient>): List<LogRow> {
        val usual = usualAround?.takeIf { it.hour == usualHour } ?: return emptyList()
        val byId = all.associateBy { it.id }
        val saved = (combos as? Load.Ready)?.value.orEmpty()
        return usual.usual.mapNotNull { food -> usualRow(food, byId, saved, all) }
    }

    private fun usualRow(food: UsualFood, byId: Map<Long, Ingredient>, saved: List<Combo>, all: List<Ingredient>): LogRow? {
        if (food.combo) return saved.firstOrNull { it.name == food.name }?.let { comboRow(it, all) }
        val item = food.items.singleOrNull() ?: return null
        return byId[item.ingredientId]?.let { ingredient -> inUnitOf(ingredient, item.amount, item.unit).let { (amount, unit) -> foodRow(ingredient, amount, unit) } }
    }

    /**
     * [ingredient]'s row: in the amount picked of it, else in [amount] of [unit]. A food picked in two units that cannot be
     * added shows both amounts and counts both, as the footer does; the weight is told only of a single amount.
     */
    private fun foodRow(ingredient: Ingredient, amount: Double, unit: String): LogRow.OfFood {
        val picked = picks.filterIsInstance<Pick.OfFood>().filter { it.ingredientId == ingredient.id }
        val pick = picked.firstOrNull() ?: Pick.OfFood(ingredient.id, amount, unit)
        val counted = (picked.ifEmpty { listOf(pick) }).map { amountOf(ingredient, it.amount, it.unit) }
        val single = counted.size == 1
        return LogRow.OfFood(
            pick.key, ingredient.name, counted.sumOf { it.kcal ?: 0.0 }.roundToInt().takeIf { counted.any { c -> c.kcal != null } },
            pick, pick.amount, pick.unit, counted.first().grams.takeIf { single },
            counted.sumOf { it.proteinG ?: 0.0 }.takeIf { counted.any { c -> c.proteinG != null } },
            counted.sumOf { it.fibreG ?: 0.0 }.takeIf { counted.any { c -> c.fibreG != null } },
            also = picked.drop(1),
            editable = ingredient.label != null,
        )
    }

    private fun comboRow(combo: Combo, all: List<Ingredient>): LogRow.OfCombo {
        val byId = all.associateBy { it.id }
        val counted = combo.foods.mapNotNull { food -> food.ingredientId?.let(byId::get)?.let { amountOf(it, food.amount, food.unit) } }
        return LogRow.OfCombo(
            combo.name, counted.sumOf { it.kcal ?: 0.0 }.roundToInt(), Pick.OfCombo(combo.id), combo.foods.map { it.name }, counted.sumOf { it.proteinG ?: 0.0 },
        )
    }

    private fun recipeRow(serving: RecipeServing): LogRow.OfRecipe =
        LogRow.OfRecipe(serving.title, serving.kcal?.roundToInt(), Pick.OfRecipe(serving.recipeId), serving.proteinG, serving.fibreG)

    /** What the search for [query] found: foods of the account and NEVO foods, then those of my recipes whose title has it. */
    private fun results(): Load<List<LogRow>> = both(catalogue, recipes.orNone()) { all, mine ->
        val words = folded(query.trim())
        val foods = found(all, search.foods, query).map { hit ->
            val also = alsoNamed(hit, query, strings().language)
            when (hit) {
                is Found.Mine -> startingAmountOf(hit.ingredient).let { (amount, unit) -> foodRow(hit.ingredient, amount, unit).copy(alsoNamed = also) }
                is Found.NewFood -> newFoodRow(hit.food).copy(alsoNamed = also)
            }
        }
        foods + mine.filter { words in folded(it.title) }.map(::recipeRow)
    }

    /** A NEVO food that is not the account's yet, as 100 g (or 100 ml) of it, which is what its values are of. */
    private fun newFoodRow(food: Food): LogRow.OfFood {
        val dutch = strings().language == Language.DUTCH
        val unit = if (food.basis == FoodBasis.PER_100_ML) "ml" else "g"
        return LogRow.OfFood(
            "nevo:${food.nevoCode}", if (dutch) food.nameNl else food.nameEn, food.per100.kcal?.roundToInt(), null, 100.0, unit, 100.0,
            food.per100.proteinG, food.per100.fibreG, newFood = food,
        )
    }

    private fun kcalOf(pick: Pick): Int? = when (pick) {
        is Pick.OfFood -> ingredients?.firstOrNull { it.id == pick.ingredientId }?.let { amountOf(it, pick.amount, pick.unit).kcal?.roundToInt() }
        is Pick.OfCombo -> (combos as? Load.Ready)?.value?.firstOrNull { it.id == pick.comboId }?.let { combo -> ingredients?.let { comboRow(combo, it).kcal } }
        is Pick.OfRecipe -> (recipes as? Load.Ready)?.value?.firstOrNull { it.recipeId == pick.recipeId }?.kcal?.roundToInt()
    }

    private fun nameOf(pick: Pick): String? = when (pick) {
        is Pick.OfFood -> ingredients?.firstOrNull { it.id == pick.ingredientId }?.name
        is Pick.OfCombo -> (combos as? Load.Ready)?.value?.firstOrNull { it.id == pick.comboId }?.name
        is Pick.OfRecipe -> (recipes as? Load.Ready)?.value?.firstOrNull { it.recipeId == pick.recipeId }?.title
    }

    companion object {
        /** A search of fewer letters asks nothing. */
        const val MIN_QUERY = 2

        /** The id of the sheet's food while it is a NEVO food the account has not got yet. */
        private const val NEW_FOOD_ID = 0L

        /** The place the screen starts at: [date] at [now] (`HH:mm`), on the Recent list. */
        fun start(date: String, now: String) = Place(date, now)

        private val json = Json

        /** Saves [Place] as one text Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> LogFoodState): Saver<LogFoodState, String> = Saver(
            save = { json.encodeToString(Place.serializer(), it.place) },
            restore = { create(json.decodeFromString(Place.serializer(), it)) },
        )

        /** [text] (`HH:mm`) as its hour and minute; midnight when it is none. */
        internal fun hourAndMinute(text: String): Pair<Int, Int> {
            val parts = text.split(':')
            return (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        }

        internal fun clock(hour: Int, minute: Int) = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
    }
}

/** [a] and [b] once both are there; the first that failed, else the spinner while one is still loading. */
private inline fun <A, B, R> both(a: Load<A>, b: Load<B>, combine: (A, B) -> R): Load<R> = when {
    a is Load.Failed -> a
    b is Load.Failed -> b
    a is Load.Ready && b is Load.Ready -> Load.Ready(combine(a.value, b.value))
    else -> Load.Loading
}

private inline fun <T, R> Load<T>.map(transform: (T) -> R): Load<R> = when (this) {
    is Load.Ready -> Load.Ready(transform(value))
    is Load.Failed -> this
    Load.Loading -> Load.Loading
}

private val <T> Load<T>.ready: T? get() = (this as? Load.Ready)?.value

/** The recipes once loaded, none while they are not or could not be: a search of foods does not wait for them. */
private fun Load<List<RecipeServing>>.orNone(): Load<List<RecipeServing>> = if (this is Load.Ready) this else Load.Ready(emptyList())
