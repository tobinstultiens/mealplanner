package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePhotoReason
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.RecipeSettings
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.ChangeQueue
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.scaled
import dev.tobins.mealplanner.app.ui.shortName
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What the recipe's page shows (issue 472): the recipe with its ingredients, a serving of it as the week's offers at the
 * account's stores make it ([serving], null for a recipe that is no meal with servings), its pick for the week ([pick]) and
 * today's diary ([day], null until the account has targets or when it could not be read), which "left today" is worked out from.
 */
internal data class RecipePageData(
    val detail: RecipeDetail,
    val serving: RecipeServing?,
    val pick: RecipePick?,
    val day: DiaryDay?,
)

/**
 * One serving of the recipe: the week's [RecipePageData.serving] when the ranking has the recipe, else what the recipe itself
 * says (its nutrition and cost, with no offers), so that a recipe the ranking leaves out still shows its numbers. Null when
 * it has no amounts to count.
 */
internal val RecipePageData.oneServing: RecipeServing?
    get() = serving ?: detail.summary.nutrition?.let { nutrition ->
        val each = nutrition.perServing
        val cost = detail.summary.cost
        RecipeServing(
            recipeId = detail.summary.id,
            title = detail.summary.title,
            imageUrl = detail.summary.imageUrl,
            kcal = each.kcal,
            proteinG = each.proteinG,
            carbsG = each.carbsG,
            fatG = each.fatG,
            fibreG = each.fibreG,
            nutritionComplete = nutrition.complete,
            costPerServing = cost?.perServingWithOffers,
            savingPerServing = cost?.let { it.perServing - it.perServingWithOffers },
        )
    }

/**
 * What the recipe's page loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. A plain class in the screen's own [scope], as [RecipesTabState] is; what it loaded stays in the [memory].
 *
 * The recipe is [loaded] with what lies beside it, which the page can do without: when the ranking, the picks or the diary
 * cannot be read the page shows the recipe alone. "Ingredients for N" ([servings]) starts at what the recipe makes and
 * scales the amounts ([lines]); it is also the number of servings a pick takes. "Log it now" logs a serving of the pick when
 * the recipe is picked and has one left, so that the pick counts it, else of the recipe.
 *
 * The page of a recipe of mine has its rating and its menu (issue 535): "Duplicate", "Not a meal" and "Delete" ([acting], one
 * at a time: a tap while one is on its way does nothing). Where they lead the page hands to the app (the copy, "My
 * recipes"), and so the bar with "Undo" there ([RecipeUndo]); "Undo" of a copy is this page's ([undoCopy]), and is never
 * ignored. A recipe of the bank has neither, only "Add to my recipes" ([add]). These changes of the recipe go to the server
 * one at a time in the recipe's [changes], which outlive the page ([change]); the pick and the log are the page's own.
 *
 * One of my recipes can be given a photo, taken or chosen on the phone, and have its picture replaced or taken off
 * ([setPhoto], [removePhoto], issue 538); [sendingPhoto] while one of them is on its way, and a photo the server has no room
 * for says so in the app's words.
 */
internal class RecipePageState(
    private val server: RecipePageServer,
    private val scope: CoroutineScope,
    /** The recipe's changes on their way, which outlive this page ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
    private val changes: ChangeQueue,
    memory: ScreenMemory,
    private val recipeId: Long,
    private val strings: () -> Strings,
    private val voice: PicksVoice,
    /** The Monday of this week, for the pick and the serving's offers. */
    private val week: String,
    /** Today's date (ISO), the day eating it is counted in. */
    private val today: String,
) {
    /** The page as it was loaded, for [RefreshNotice][dev.tobins.mealplanner.app.RefreshNotice]. */
    val loaded = LoadState<RecipePageData>(memory, "recipe-page:$recipeId")

    /** What the page shows: the spinner, the recipe, or why there is none. */
    val page: Load<RecipePageData> get() = loaded.value

    private var chosenServings: Int? by mutableStateOf(null)

    /** True while the pick is being changed. */
    var picking: Boolean by mutableStateOf(false)
        private set

    /** True while a serving is being logged. */
    var logging: Boolean by mutableStateOf(false)
        private set

    private val data: RecipePageData? get() = (page as? Load.Ready)?.value

    /** The servings the ingredients are shown for: the person's choice, else what the recipe makes, else one. */
    val servings: Int get() = chosenServings ?: data?.detail?.summary?.servings?.takeIf { it > 0 } ?: 1

    /** Whether the recipe says how many servings it makes: without, there is no serving to count, pick or log. */
    val hasServings: Boolean get() = data?.detail?.summary?.servings?.takeIf { it > 0 } != null

    /** Whether the recipe is picked for the week. */
    val picked: Boolean get() = data?.pick != null

    /** What eating a serving today leaves of the day; null when the diary or a serving is not known. */
    val leftToday: LeftToday? get() = data?.let { leftToday(it.day, it.oneServing) }

    /** One serving's numbers, cost and saving, for the numbers on the page. */
    val oneServing: RecipeServing? get() = data?.oneServing

    /** The ingredient lines for [servings], each with the week's offer on it. */
    val lines: List<PageLine> get() = data?.let { pageLines(it.detail, it.serving, servings, strings()) }.orEmpty()

    /** Whether changes of the recipe made before the page was opened again were on their way when it was: its first load waits for them. */
    private var behindEarlier = changes.busy

    /**
     * Loads the recipe and what lies beside it; whether the recipe was answered. The page opened again while the changes
     * made on it before are on their way asks after them, as their answers went to the page that was left (issue 433).
     */
    suspend fun refresh(): Boolean = if (behindEarlier) {
        changes.afterThoseMade { loadPage() }.also { behindEarlier = false }
    } else {
        loadPage()
    }

    /** Asks for the page: for [refresh], and from inside a change, which holds the queue's turn and must not wait for it again. */
    private suspend fun loadPage(): Boolean = loaded.refresh {
        val detail = server.recipe(recipeId)
        val serving = beside { server.ranked(week, RecipeOrder.SAVING) }?.recipes?.firstOrNull { it.recipeId == recipeId }
        val pick = beside { server.picks(week) }?.picks?.firstOrNull { it.recipe.recipeId == recipeId }
        RecipePageData(detail, serving, pick, beside { server.diary(today) })
    }

    /** What the page can do without: null when it could not be read. */
    private suspend fun <T> beside(call: suspend () -> T): T? = (load(call) as? Load.Ready)?.value

    /** One serving more in "Ingredients for N", at most what a pick may take. */
    fun more() {
        chosenServings = (servings + 1).coerceAtMost(PickInput.MAX_SERVINGS)
    }

    /** One serving fewer, at least one. */
    fun fewer() {
        chosenServings = (servings - 1).coerceAtLeast(1)
    }

    /** "Pick for this week" with [servings] servings, or takes the pick back when the recipe is picked. */
    fun togglePick() {
        val current = data ?: return
        if (picking || !hasServings) return
        picking = true
        scope.launch {
            val result = load {
                if (current.pick != null) server.unpick(week, recipeId) else server.pick(week, recipeId, servings)
            }
            picking = false
            when (result) {
                is Load.Ready -> showPick(result.value.picks.firstOrNull { it.recipe.recipeId == recipeId })
                is Load.Failed -> voice.say(changeFailure(result, RecipesMsg.PICK_FAILED) { refresh() })
                Load.Loading -> Unit
            }
        }
    }

    /** "Log it now": one serving eaten today, and today's diary as the server answers it. */
    fun logNow() {
        val current = data ?: return
        if (logging || !hasServings) return
        logging = true
        scope.launch {
            val pick = current.pick?.takeIf { it.servingsLeft > 0 }
            val result = load { if (pick != null) server.logPick(today, pick.id) else server.logRecipe(today, recipeId) }
            logging = false
            when (result) {
                is Load.Ready -> {
                    showDay(result.value)
                    // The pick has a serving fewer to eat now.
                    beside { server.picks(week) }?.let { showPick(it.picks.firstOrNull { p -> p.recipe.recipeId == recipeId }) }
                    voice.say(strings()(RecipesMsg.SERVING_LOGGED, current.detail.summary.title))
                }
                is Load.Failed -> voice.say(changeFailure(result, RecipesMsg.LOG_FAILED) { refresh() })
                Load.Loading -> Unit
            }
        }
    }

    /**
     * Says that [offer] is not the ingredient it was matched to, "Not this ingredient": the server leaves it out of every
     * saving from then on, so the page is asked for again, and a sentence says it was noted. [line] is the ingredient's line.
     */
    fun notThisIngredient(line: PageLine, offer: RecipeOffer) {
        val ingredientId = line.mapped.ingredientId ?: return
        scope.launch {
            val result = load { server.excludeOffer(OfferExclusionRequest(offer.store, offer.product, ingredientId)) }
            when (result) {
                is Load.Ready -> {
                    refresh()
                    voice.say(strings()(RecipesMsg.OFFER_EXCLUDED, offer.product, offer.ingredient))
                }
                is Load.Failed -> voice.say(changeFailure(result, RecipesMsg.EXCLUDE_FAILED) { refresh() })
                Load.Loading -> Unit
            }
        }
    }

    /** Whether the recipe is one of mine; false for a recipe of the bank, and while it loads. */
    val mine: Boolean get() = data?.detail?.summary?.added == true

    /** Whether the recipe is a meal, which "This week" ranks; false for a sauce or a side ("Not a meal"). */
    val isMeal: Boolean get() = data?.detail?.summary?.kind == RecipeKind.MEAL

    /** Whether the recipe has a picture: its own photo, or the cooking site's. */
    val hasPicture: Boolean get() = data?.detail?.summary?.imageUrl != null

    /** True while a photo or its removal is on its way: the picture's place shows that, and takes no other. */
    var sendingPhoto: Boolean by mutableStateOf(false)
        private set

    /**
     * Makes [jpeg], a photo taken or chosen on the phone and made smaller there, the photo of one of my recipes, in place of
     * the picture it had; the page shows it once the server has it. One at a time.
     */
    fun setPhoto(jpeg: ByteArray) = photoChange { server.setPhoto(recipeId, jpeg) }

    /** Takes the picture off one of my recipes: its own photo, or the cooking site's. */
    fun removePhoto() {
        if (hasPicture) photoChange { server.removePhoto(recipeId) }
    }

    private fun photoChange(send: suspend () -> RecipeDetail) {
        if (!mine || sendingPhoto) return
        sendingPhoto = true
        change(RecipesMsg.PHOTO_FAILED, send, always = { sendingPhoto = false }, reasons = PHOTO_REASONS) { showDetail(it) }
    }

    /** The rating tapped last while it is on its way; null when none is. */
    private var tapped: Rated? by mutableStateOf(null)

    /** The rating the page shows: the one tapped last while it is on its way, else the recipe's; null when it has none. */
    val stars: Int? get() = tapped.let { if (it != null) it.stars else data?.detail?.summary?.rating }

    /** How many of "Duplicate", "Not a meal", "Delete", "Add to my recipes" and the "Undo" of a copy run or wait their turn. */
    private var running: Int by mutableIntStateOf(0)

    /** True while "Duplicate", "Not a meal", "Delete", "Add to my recipes" or the "Undo" of a copy runs or waits its turn. */
    val acting: Boolean get() = running > 0

    /** Whether the recipe was deleted here: a change made before that was known has nothing left to change. */
    private var gone = false

    /**
     * Rates one of my recipes, or clears the rating for null. The stars show the tap at once, and every tap is sent in its
     * turn, so that what is saved is what was tapped last. A failure says so and the stars show what the server has.
     */
    fun rate(rating: Int?) {
        if (!mine) return
        val tap = Rated(rating)
        tapped = tap
        change(RecipesMsg.RATING_FAILED, { server.rate(recipeId, rating) }, always = { if (tapped === tap) tapped = null }) { showDetail(it) }
    }

    /** "Duplicate": a copy of the recipe, "<name> (copy)", which [onCopied] opens. */
    fun duplicate(onCopied: (RecipeDetail) -> Unit) = menuChange(RecipesMsg.COPY_FAILED, { server.copy(recipeId) }) { copy ->
        onPage { onCopied(copy) }
    }

    /**
     * "Delete": the recipe is deleted so that the server can bring it back for a while, and [onDeleted] leaves the page for
     * "My recipes", where the bar offers "Undo". What was made on the page after it is not sent.
     */
    fun delete(onDeleted: (DeletedRecipe) -> Unit) = menuChange(RecipesMsg.DELETE_FAILED, { server.delete(recipeId) }) { deleted ->
        gone = true
        onPage { onDeleted(deleted) }
    }

    /**
     * "Not a meal" ([meal] false) keeps the recipe out of "This week", and turned back ([meal] true) puts it in again; its
     * slots stay as they are. The page is loaded again, as the week ranks it or not now, and a sentence says what it did.
     */
    fun setMeal(meal: Boolean) {
        val summary = data?.detail?.summary ?: return
        val kind = if (meal) RecipeKind.MEAL else RecipeKind.COMPONENT
        menuChange(RecipesMsg.KIND_FAILED, { server.setSettings(recipeId, RecipeSettings(kind, summary.mealSlots)) }) {
            showDetail(it)
            loadPage()
            scope.launch { voice.say(strings()(if (meal) RecipesMsg.NOW_A_MEAL else RecipesMsg.NOW_NOT_A_MEAL, summary.title)) }
        }
    }

    /**
     * "Add to my recipes" on a recipe of the bank: it is one of mine then, in the rotation, and the page shows it so, with its
     * rating and its menu; [onAdded] offers "Undo" ([undoAdd]).
     */
    fun add(onAdded: (RecipeUndoOffer.Added) -> Unit) =
        menuChange(RecipesMsg.ADDED_FAILED, { server.setAdded(recipeId, added = true) }, ofMine = false) { added ->
            showDetail(added)
            onPage { onAdded(RecipeUndoOffer.Added(recipeId, added.summary.title, unlinkedIngredients(listOf(added.summary)))) }
        }

    /** "Undo" on the bar after "Add to my recipes": the recipe goes back to the bank. */
    fun undoAdd() = change(RecipesMsg.REMOVE_FAILED, { server.setAdded(recipeId, added = false) }) { showDetail(it) }

    /**
     * "Undo" on the bar of [copied], shown on the copy's page: the copy is deleted, and [onUndone] opens the original again.
     * The bar is gone once it is tapped, and the copy's id is all it needs, so it is sent whatever the page shows: while the
     * copy still loads, after its load failed, and behind a change on its way.
     */
    fun undoCopy(copied: RecipeUndoOffer.Copied, onUndone: (Long) -> Unit) {
        running++
        change(RecipesMsg.DELETE_FAILED, { server.deleteForGood(copied.copyId) }, always = { running-- }) {
            gone = true
            onPage { onUndone(copied.originalId) }
        }
    }

    /**
     * A [change] of the menu or the header: one at a time ([acting]), a tap while one is on its way does nothing. The menu is
     * a recipe of mine's ([ofMine]), "Add to my recipes" one of the bank's.
     */
    private fun <T> menuChange(failed: RecipesMsg, send: suspend () -> T, ofMine: Boolean = true, done: suspend (T) -> Unit) {
        if (acting || data == null || mine != ofMine) return
        running++
        change(failed, send, always = { running-- }, done = done)
    }

    /**
     * Makes a change of the recipe on the server in its turn ([ChangeQueue]), as the recipe's screen before it did (issues 399,
     * 401 and 433): one made while another runs is sent once that one has ended, and one made as the person leaves is sent
     * all the same. [done] gets the answer and [always] runs at the end of the turn. A failure is said beside the line of
     * changes; when no answer came in time the change may have been made all the same, so the page is asked for again in the
     * same turn (issue 437), and a change waiting behind it works from what the server has. Nothing is sent once the recipe
     * was deleted here.
     */
    private fun <T> change(
        failed: RecipesMsg,
        send: suspend () -> T,
        always: () -> Unit = {},
        /** What the app says, in its own words, for a refusal with one of these reasons of the server's. */
        reasons: Map<String, RecipesMsg> = emptyMap(),
        done: suspend (T) -> Unit,
    ) {
        changes.inTurn {
            // The changes made before this page was opened again have ended by now: a later load need not wait for them.
            behindEarlier = false
            try {
                if (gone) return@inTurn
                when (val result = load(send)) {
                    is Load.Ready -> done(result.value)
                    is Load.Failed -> {
                        // In this change's turn: straight to the server, not through [refresh], which would wait for this turn.
                        val sentence = reasons[result.reason]?.let { strings()(it) } ?: changeFailure(result, failed) { loadPage() }
                        scope.launch { voice.say(sentence) }
                        if (result.lostConnection && !result.timedOut) loadPage()
                    }
                    Load.Loading -> Unit
                }
            } finally {
                always()
            }
        }
    }

    /**
     * Runs [block], which acts on the page (leaves it, opens another), while the person is on it: a change sent after they
     * left must not take them from the screen they went to.
     */
    private fun onPage(block: () -> Unit) {
        if (scope.isActive) block()
    }

    /**
     * Shows a change's answer. While the page is still loading (opened again after the phone turned, an "Undo" tapped at
     * once) it shows the recipe alone, so that the load's answer, which the server may have read before the change, does
     * not undo it on the page (issue 439); the page is then asked for again to have what lies beside it.
     */
    private fun showDetail(detail: RecipeDetail) {
        val current = data
        if (current != null) {
            loaded.value = Load.Ready(current.copy(detail = detail))
        } else {
            loaded.value = Load.Ready(RecipePageData(detail, null, null, null))
            scope.launch { loadPage() }
        }
    }

    private fun showPick(pick: RecipePick?) {
        data?.let { loaded.value = Load.Ready(it.copy(pick = pick)) }
    }

    private fun showDay(day: DiaryDay) {
        data?.let { loaded.value = Load.Ready(it.copy(day = day)) }
    }
}

/** The refusals of a photo the app says in its own words; any other is said as the server words it. */
internal val PHOTO_REASONS = mapOf(
    RecipePhotoReason.FULL to RecipesMsg.PHOTOS_FULL,
    RecipePhotoReason.NOT_A_PICTURE to RecipesMsg.PHOTO_UNREADABLE,
    RecipePhotoReason.TOO_LARGE to RecipesMsg.PHOTO_UNREADABLE,
)

/** A rating tapped: [stars], or null for none; each tap is its own, so that the last one is known by identity. */
private class Rated(val stars: Int?)

/**
 * What eating one serving today leaves of the day's targets: the kcal [kcalLeft] (negative when over), and the protein and
 * fibre the day would have then against their targets; fibre is null when the account has no fibre target.
 */
internal data class LeftToday(
    val kcalLeft: Int,
    val protein: Int,
    val proteinTarget: Int,
    val fibre: Int?,
    val fibreTarget: Int?,
)

/**
 * What eating a serving of [serving] today leaves of [day]: its targets less what was logged and the serving. Null without
 * a day with targets, or for a serving whose kcal are not known.
 */
internal fun leftToday(day: DiaryDay?, serving: RecipeServing?): LeftToday? {
    val targets = day?.targets ?: return null
    val kcal = serving?.kcal ?: return null
    return LeftToday(
        kcalLeft = (targets.kcal - day.eaten.kcal - kcal).roundToInt(),
        protein = (day.eaten.proteinG + (serving.proteinG ?: 0.0)).roundToInt(),
        proteinTarget = targets.proteinG,
        fibre = targets.fibreG?.let { (day.eaten.fibreG + (serving.fibreG ?: 0.0)).roundToInt() },
        fibreTarget = targets.fibreG,
    )
}

/**
 * An ingredient of the page: its [name] and [amount] for the servings shown, the [offer] the week has on it, and the
 * [mapped] line it is made from. [notCounted] says why the numbers leave it out: no food is linked to it, or the food has no
 * weight for what it counts ("3 sticks celery", issue 804), which the person can fix in the editor. Null for a line that
 * counts, and for one that is to be left out.
 */
internal data class PageLine(
    val name: String,
    val amount: String?,
    val offer: RecipeOffer?,
    val mapped: MappedLine,
    val notCounted: RecipesMsg?,
)

/**
 * The lines of [detail] for [servings] servings: amounts scaled from what the recipe makes (as written when it says no
 * number), each with the offer of [serving] on its ingredient.
 */
internal fun pageLines(detail: RecipeDetail, serving: RecipeServing?, servings: Int, strings: Strings): List<PageLine> {
    val makes = detail.summary.servings?.takeIf { it > 0 }
    val factor = makes?.let { servings.toDouble() / it }
    return detail.ingredients.map { mapped ->
        val line = factor?.let { mapped.line.scaled(it) } ?: mapped.line
        val quantity = line.amount?.let { formatAmount(it, strings.locale) }
        PageLine(
            name = if (line.unitIsTheIngredient) line.ingredientText else line.item,
            amount = listOfNotNull(quantity, line.unit?.takeIf { quantity != null && !line.unitIsTheIngredient }).joinToString(" ").ifEmpty { null },
            offer = mapped.ingredientName?.let { name -> serving?.offers?.firstOrNull { it.ingredient == name } },
            mapped = mapped,
            notCounted = mapped.whyNotCounted(),
        )
    }
}

private fun MappedLine.whyNotCounted(): RecipesMsg? = when {
    negligible || line.amount == null -> null
    ingredientName == null -> RecipesMsg.LINE_NOT_COUNTED
    grams == null -> RecipesMsg.LINE_WEIGHT_UNKNOWN
    else -> null
}

/** The offer as the page words it: its deal, or "on offer", at its store (`35% off at AH`). */
internal fun RecipeOffer.dealAt(strings: Strings): String =
    strings(RecipesMsg.DEAL_AT, deal?.takeIf { it.isNotBlank() } ?: strings(CommonMsg.ON_OFFER), store.shortName())
