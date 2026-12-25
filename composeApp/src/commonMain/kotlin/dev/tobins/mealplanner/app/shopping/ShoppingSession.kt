package dev.tobins.mealplanner.app.shopping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.AppFront
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.prices.OfferExclusionQueue
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.noAnswerMsg
import dev.tobins.mealplanner.app.ui.nowIso
import dev.tobins.mealplanner.app.ui.todayIso
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The Shopping tab's state, owned by the app for as long as one account is logged in, so that
 * leaving the tab (another tab, a recipe, the settings) cancels nothing and forgets nothing. The
 * screen shows what is here, calls [resume] when it appears and [leave] when it goes; the app says
 * when it comes to the front or goes behind ([inFront]).
 *
 * It owns the list of the current week as loaded ([state], [offlineSince]), the ticks of each week
 * with their requests, and [notices] not shown yet. Every request to the server goes out in
 * [scope], one at a time and in order ([turn]): an answer that overtook a later request could
 * otherwise put an older list on screen. Each gets [TIME_LIMIT], so one that hangs never holds back
 * the rest; no answer counts as no connection.
 *
 * Adding and deleting an own item, and putting a suggestion to stock up on the list, need the
 * server ([canChangeExtras]): they go through the same queue, their answer is the list like a
 * tick's, and without a connection nothing is queued and a notice says so. Ticking works offline
 * for any row, an own item too.
 *
 * Putting a food that is probably at home on the list, and back ([setToBuy], issue 782), needs the server in the same way; the
 * food moves at once and the answer confirms it. So does setting a food to always at home or always to buy, for every week
 * ([setAlways], issue 784), after which [alwaysDone] can be undone for a few seconds.
 *
 * Taking a store's product for a food (issue 683, [chooseProduct]) and clearing it ([clearProduct]) need the server too, in
 * the same way; the answer is the list with the row going by the product, or by the plain food again.
 *
 * Ticks are written to the [cache] before they are sent (see [ShoppingTicks]); the ones left from
 * before, of every week, go out before each list is fetched. So does "Not this ingredient"
 * ([exclusions]), which the Offers screen makes. [close] ends it all, before logging out.
 *
 * The list keeps itself current, as another device on the same login may tick too: it is fetched
 * when the app comes back to the front and, while the screen shows in front, every [REFRESH].
 * Offline it is tried again every [RECONNECT]. Behind other apps or on another screen nothing is
 * asked, apart from the current week's list once on coming to the front ([prefetch]).
 */
internal class ShoppingSession(
    parent: CoroutineScope,
    private val server: ShoppingServer,
    private val cache: ShoppingCache,
    private val today: () -> String = ::todayIso,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val turn = Mutex()
    private val ticks = mutableMapOf<String, ShoppingTicks>()

    /** The weeks whose list waits in the queue to be fetched, so that none is asked for twice in a row. */
    private val queued = mutableSetOf<String>()

    private var screenShown = false
    private var appInFront = false
    private var tidied = false

    /** Keeps the list shown current while the screen shows in front ([keepCurrent]). */
    private var keeper: Job? = null

    /** The week shown: the current one, which changes by itself when the app stays open into a new week. */
    var weekStart: String by mutableStateOf(thisWeek())
        private set

    /** The list of [weekStart] as it came, from the server or the device's copy, with the waiting ticks laid over. */
    private var loaded: Load<WeekShopping> by mutableStateOf(Load.Loading)

    /**
     * "Not this ingredient" (issue 316), sent in the same turn as the ticks; a change fetches the list shown, as a
     * tick's answer would bring it.
     */
    val exclusions = OfferExclusionQueue(scope, cache, server, turn, sendSoon = { fetch(weekStart) }, rejected = { waitingNotices += it })

    /** The foods on their way from what is probably at home to the rows to buy (true), or back (false). */
    private var moving: Map<Long, Boolean> by mutableStateOf(emptyMap())

    /** What is on its way to be set for foods, every week: always at home, always to buy, or null for the rule again. */
    private var setting: Map<Long, ShoppingAlways?> by mutableStateOf(emptyMap())

    /** The list of [weekStart], never another week's, with the foods on their way ([setToBuy], [setAlways]) where they go. */
    val state: Load<WeekShopping>
        get() = (loaded as? Load.Ready)?.takeIf { moving.isNotEmpty() || setting.isNotEmpty() }
            ?.let { Load.Ready(it.value.withAlways(setting).withMoves(moving)) } ?: loaded

    /** When the stored copy shown was saved, while the server cannot be reached; null when online. */
    var offlineSince: String? by mutableStateOf(null)
        private set

    /**
     * How many stored ticks the server answered with an error or an answer the app could not read at
     * the last attempt, so they have not reached it yet; they stay stored and are tried again. Ticks
     * that got no answer at all are the offline line's business ([offlineSince]).
     */
    var stuckTicks: Int by mutableStateOf(0)
        private set

    /** True while an own item is being added, so a second tap or Enter does not add it twice. */
    var adding: Boolean by mutableStateOf(false)
        private set

    /** The suggestions to stock up on that are on their way to the list, so a second tap does not send them twice. */
    var stockingUp: Set<Long> by mutableStateOf(emptySet())
        private set

    /**
     * The suggestions put on the list while this session shows [weekStart], each with its place among the suggestions, so
     * the card keeps showing them as "On list" after the server's answer no longer suggests them. They are gone with the
     * session and when another week is shown: a list loaded fresh has only what the server suggests.
     */
    private var putOnList: List<Pair<Int, StockUpSuggestion>> by mutableStateOf(emptyList())

    /** The suggestions the card shows: the server's, and the ones put on the list in this session in their old places. */
    fun suggestions(list: WeekShopping): List<StockUpSuggestion> =
        putOnList.fold(list.stockUp) { shown, (place, suggestion) ->
            if (shown.any { it.ingredientId == suggestion.ingredientId }) shown
            else shown.toMutableList().apply { add(place.coerceAtMost(size), suggestion) }
        }

    /** Whether the suggestion for [ingredientId] is on the list now or on its way there: its button says "On list". */
    fun onList(ingredientId: Long): Boolean = ingredientId in stockingUp || putOnList.any { it.second.ingredientId == ingredientId }

    private val waitingNotices = mutableStateListOf<Notice>()

    /** Oldest first; each stays until [shown], so one is not lost when the screen is left while it shows. */
    val notices: List<Notice> get() = waitingNotices

    /**
     * The screen appears: the current week (the app may have stayed open into a new week). Fetched
     * again, as another device may have ticked; what is shown stays until the answer.
     */
    fun resume() {
        screenShown = true
        show(thisWeek())
        keepCurrent()
    }

    /** The screen is gone (another tab or screen): the list is no longer fetched by itself. */
    fun leave() {
        screenShown = false
        keepCurrent()
    }

    /**
     * The app comes to the front ([front] true) or goes behind other apps or browser tabs. Coming
     * to the front the ticks left from before are sent and the list shown is fetched again, or,
     * with the screen not shown, the current week's for the shop. Behind, nothing is asked.
     */
    fun inFront(front: Boolean) {
        val cameBack = front && !appInFront
        appInFront = front
        if (cameBack) {
            if (!tidied) cache.tidy(today())
            tidied = true
            if (screenShown) fetch(weekStart) else prefetch()
        }
        keepCurrent()
    }

    /** Calls [inFront] whenever [front] changes, until cancelled; never in front while not [loggedIn]. */
    suspend fun follow(front: AppFront, loggedIn: Boolean): Nothing = front.inFront.collect { inFront(it && loggedIn) }

    /**
     * Fetches the current week's list into the device's storage, so it is there in a shop without
     * reception even if the list was not opened, and it follows a plan that just changed. Not
     * while the screen shows, which fetches its own week; a failure shows nowhere.
     */
    fun prefetch() {
        if (!screenShown) fetch(thisWeek(), onlyIfShown = false)
    }

    /** Tries the server again, after a failed load or while offline. */
    fun retry() = show(weekStart)

    /** The user ticks or un-ticks an item of the week shown: shown at once, kept, sent in turn. */
    fun tick(key: String, checked: Boolean) {
        // A row whose food is being chosen has another key once it is, which a tick of this one would miss.
        if (key !in linking) ticksOf(weekStart).choose(key, checked)
    }

    /**
     * The notice of a change of the list that got no answer within [TIME_LIMIT] (issue 437): the server may have made it,
     * so the list is asked for again ([noAnswerMsg], twice) and the notice says whether it shows what is saved now. Null for
     * any other failure, which is said as before.
     */
    private suspend fun noAnswerNotice(week: String, failed: Load.Failed): Notice? =
        if (failed.timedOut) Notice(noAnswerMsg { load(week) }, "") else null

    /** False while the list shown is the stored copy of a lost connection. */
    private val online: Boolean get() = offlineSince == null

    /** Whether own items can be added or deleted: only with a connection. */
    val canChangeExtras: Boolean get() = online

    /**
     * Puts [name] on the list as an own item; [added] is called once the server has it, so the
     * screen can clear its field, and not on a failure, which is a notice and leaves the typed
     * text alone. Ignored while an earlier item is still on its way. Without an answer in time the
     * list is asked for again ([noAnswerNotice]); when it has one more own item of that name than
     * before, the server added it, and [added] is called as after an answer, so that a second tap
     * does not add it twice.
     */
    fun add(name: String, added: () -> Unit) {
        if (adding) return
        if (!canChangeExtras) return needsConnection()
        val week = weekStart
        adding = true
        scope.launch {
            try {
                turn.withLock {
                    when (val result = timed { server.addExtra(week, name.trim()) }) {
                        is Load.Ready -> {
                            cache.save(result.value, nowIso())
                            display(week, ticksOf(week).reset(result.value))
                            added()
                        }
                        is Load.Failed -> {
                            val before = ownItemsNamed(week, name)
                            val notice = noAnswerNotice(week, result)
                            if (notice == null) {
                                waitingNotices += noticeFor(ShoppingMsg.EXTRA_ADD_FAILED, result)
                            } else {
                                waitingNotices += notice
                                if (ownItemsNamed(week, name) > before) added()
                            }
                        }
                        Load.Loading -> Unit
                    }
                }
            } finally {
                adding = false
            }
        }
    }

    /** How many own items called [name] the list of [week] last answered has. */
    private fun ownItemsNamed(week: String, name: String): Int =
        cache.load(week)?.first?.rows.orEmpty().count { it.key.startsWith("x:") && it.name == name.trim() }

    /** Takes the own item [id] off the list; a tick of it that still waits on the device is dropped with it. */
    fun remove(id: Long) {
        if (!canChangeExtras) return needsConnection()
        val week = weekStart
        scope.launch {
            turn.withLock {
                when (val result = timed { server.removeExtra(week, id) }) {
                    is Load.Ready -> {
                        cache.pending(week)["x:$id"]?.let { cache.forget(week, "x:$id", it) }
                        cache.save(result.value, nowIso())
                        display(week, ticksOf(week).reset(result.value))
                    }
                    is Load.Failed -> waitingNotices += noAnswerNotice(week, result) ?: noticeFor(ShoppingMsg.EXTRA_REMOVE_FAILED, result)
                    Load.Loading -> Unit
                }
            }
        }
    }

    private fun needsConnection() {
        waitingNotices += Notice(ShoppingMsg.EXTRA_NEEDS_CONNECTION, "")
    }

    /**
     * Puts the suggestion to stock up on [ingredientId] on the list, where it shows as an own item of the food's name.
     * Needs a connection; ignored while the same suggestion is on its way. The answer is the list, which no longer
     * suggests it. Without an answer in time the list is asked for again ([noAnswerNotice]), so the screen shows
     * whether the server put it there.
     */
    fun addStockUp(ingredientId: Long) {
        if (ingredientId in stockingUp) return
        if (!canChangeExtras) return needsConnection()
        val week = weekStart
        val suggested = (loaded as? Load.Ready)?.value?.stockUp.orEmpty()
        val place = suggested.indexOfFirst { it.ingredientId == ingredientId }
        val suggestion = suggested.getOrNull(place)
        stockingUp += ingredientId
        scope.launch {
            try {
                turn.withLock {
                    when (val result = timed { server.addStockUp(week, ingredientId) }) {
                        is Load.Ready -> {
                            cache.save(result.value, nowIso())
                            if (suggestion != null && week == weekStart && result.value.stockUp.none { it.ingredientId == ingredientId }) {
                                putOnList += place to suggestion
                            }
                            display(week, ticksOf(week).reset(result.value))
                        }
                        is Load.Failed -> waitingNotices += noAnswerNotice(week, result) ?: noticeFor(ShoppingMsg.STOCK_UP_ADD_FAILED, result)
                        Load.Loading -> Unit
                    }
                }
            } finally {
                stockingUp -= ingredientId
            }
        }
    }

    /** The foods whose product is being taken or cleared, so that a second press does not send it twice. */
    var choosingProduct: Set<Long> by mutableStateOf(emptySet())
        private set

    /**
     * "To the shopping list" in the comparison opened from a row (issue 683): takes [store]'s product [id] for the food
     * [ingredientId], every week from now on (the server keeps it). The answer is the list, whose row then names the product
     * under its store. Needs a connection; a failure is a notice, and without an answer in time the list is asked for again.
     */
    fun chooseProduct(ingredientId: Long, store: Store, id: String) =
        changeProduct(ingredientId, ShoppingMsg.PRODUCT_CHOOSE_FAILED) { week -> server.chooseProduct(week, ingredientId, ShoppingProductInput(store, id)) }

    /** "Clear the product" on a row: its food is the plain row again, as the picks and the week's offers make it. As [chooseProduct]. */
    fun clearProduct(ingredientId: Long) =
        changeProduct(ingredientId, ShoppingMsg.PRODUCT_CLEAR_FAILED) { week -> server.clearProduct(week, ingredientId) }

    private fun changeProduct(ingredientId: Long, failed: Msg, request: suspend (String) -> Load<WeekShopping>) {
        if (ingredientId in choosingProduct) return
        if (!online) {
            waitingNotices += Notice(ShoppingMsg.PRODUCT_NEEDS_CONNECTION, "")
            return
        }
        val week = weekStart
        choosingProduct += ingredientId
        scope.launch {
            try {
                change(week, failed) { request(week) }
            } finally {
                choosingProduct -= ingredientId
            }
        }
    }

    /** Sends a change of [week]'s list in its turn and shows the list it answers; a failure is a notice, [failed] unless no answer came in time. */
    private suspend fun change(week: String, failed: Msg, request: suspend () -> Load<WeekShopping>): Load<WeekShopping> = turn.withLock {
        val result = timed(request)
        when (result) {
            is Load.Ready -> {
                cache.save(result.value, nowIso())
                display(week, ticksOf(week).reset(result.value))
            }
            is Load.Failed -> waitingNotices += noAnswerNotice(week, result) ?: noticeFor(failed, result)
            Load.Loading -> Unit
        }
        result
    }

    /** Whether the food [ingredientId] is on its way to the list or back, or being set, so that its buttons wait for the answer. */
    fun isMoving(ingredientId: Long): Boolean = ingredientId in moving || ingredientId in setting

    /**
     * "Add" on a food that is probably at home (issue 782): it becomes a row to buy, this week only; with [toBuy] false that is
     * undone. It shows where it goes at once, and goes back with a notice when the server does not take it. Needs a
     * connection. A refusal means the picks have changed elsewhere, so the list is fetched again.
     */
    fun setToBuy(ingredientId: Long, toBuy: Boolean) {
        if (isMoving(ingredientId)) return
        if (!canChangeExtras) return needsConnection()
        val week = weekStart
        moving += ingredientId to toBuy
        scope.launch {
            try {
                val failed = if (toBuy) ShoppingMsg.STOCK_UP_ADD_FAILED else ShoppingMsg.AT_HOME_UNDO_FAILED
                val result = change(week, failed) { server.setToBuy(week, ingredientId, toBuy) }
                if (result is Load.Failed && result.refused) fetch(week)
            } finally {
                moving -= ingredientId
            }
        }
    }

    /** What was just set for every week, for the bar with "Undo"; null when no bar shows. */
    var alwaysDone: AlwaysDone? by mutableStateOf(null)
        private set

    /**
     * Sets the food [ingredientId] to always at home or always to buy, for every week, or with null leaves it to the rule
     * again (issue 784). It shows at once, with the bar to undo it once the server has it ([alwaysDone]), and goes back with a
     * notice when the server does not take it. Needs a connection. Nothing is sent for what is set already, nor for a food
     * the list no longer has.
     */
    fun setAlways(ingredientId: Long, always: ShoppingAlways?) {
        if (isMoving(ingredientId)) return
        val row = (state as? Load.Ready)?.value?.settable(ingredientId) ?: return
        if (row.always == always) return
        if (!online) return settingNeedsConnection()
        val week = weekStart
        alwaysDone = null
        setting += ingredientId to always
        scope.launch {
            try {
                if (sendAlways(week, ingredientId, always) && week == weekStart) offerUndo(always = AlwaysDone(ingredientId, row.name, always, row.always, row.addedToBuy))
            } finally {
                setting -= ingredientId
            }
        }
    }

    /**
     * "Undo" on the bar: what was set before is set again. A food that was on this week's list by "Add" is put there again
     * too, as the server takes that back when a food becomes always at home.
     */
    fun undoAlways() {
        val done = alwaysDone ?: return
        val food = done.ingredientId
        if (isMoving(food)) return
        if (!online) return settingNeedsConnection()
        val week = weekStart
        alwaysDone = null
        setting += food to done.before
        if (done.wasAdded) moving += food to true
        scope.launch {
            try {
                if (sendAlways(week, food, done.before) && done.wasAdded) change(week, ShoppingMsg.STOCK_UP_ADD_FAILED) { server.setToBuy(week, food, true) }
            } finally {
                setting -= food
                moving -= food
            }
        }
    }

    /** Sends what to set for [ingredientId] and gives whether the server took it; a refusal fetches the list again, as in [setToBuy]. */
    private suspend fun sendAlways(week: String, ingredientId: Long, always: ShoppingAlways?): Boolean {
        val result = change(week, ShoppingMsg.ALWAYS_FAILED) { server.setAlways(week, ingredientId, always) }
        if (result is Load.Failed && result.refused) fetch(week)
        return result is Load.Ready
    }

    /** Offers "Undo" of the one change just made, in place of an earlier one's. */
    private fun offerUndo(always: AlwaysDone? = null, link: LinkDone? = null) {
        alwaysDone = always
        linkDone = link
        scope.launch {
            delay(UNDO_TIME)
            if (alwaysDone === always && linkDone === link) {
                alwaysDone = null
                linkDone = null
            }
        }
    }

    private fun settingNeedsConnection() {
        waitingNotices += Notice(ShoppingMsg.ALWAYS_NEEDS_CONNECTION, "")
    }

    /** The account's foods, to choose which one a row is; as last loaded while they load again ([loadFoods]). */
    var foods: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** Loads the [foods]; beside the turn of the changes, as it changes nothing. */
    fun loadFoods() {
        if (foods is Load.Failed) foods = Load.Loading
        scope.launch {
            val result = timed { server.foods() }
            if (result is Load.Ready || foods !is Load.Ready) foods = result
        }
    }

    /** The rows whose food is being chosen, by key, with the food's name; they cannot be ticked meanwhile. */
    var linking: Map<String, String> by mutableStateOf(emptyMap())
        private set

    /** The food just chosen for a row, for the bar with "Undo"; null when no bar shows. */
    var linkDone: LinkDone? by mutableStateOf(null)
        private set

    /**
     * Says that the row [key], of a line linked to no food, is [food] (issue 795), for every recipe with its text and every
     * week. The server's answer is not the list, so that is fetched: the row is then the food's, a tick of it too. Until then
     * the row says what is being chosen, as only the server knows how the two add up. Then a bar offers to undo it
     * ([linkDone]). Needs a connection; a failure is a notice, and a refusal fetches the list again.
     */
    fun linkFood(key: String, food: Ingredient) {
        val row = (state as? Load.Ready)?.value?.rows?.firstOrNull { it.key == key } ?: return
        val text = row.unlinkedText ?: return
        if (key in linking) return
        if (!online) return linkingNeedsConnection()
        val week = weekStart
        alwaysDone = null
        linkDone = null
        linking += key to food.name
        scope.launch {
            try {
                turn.withLock {
                    val result = sendTicksOf(key) ?: timed { server.linkText(text, food.id) }
                    if (result is Load.Failed) return@withLock linkingFailed(week, ShoppingMsg.LINK_FAILED, result)
                    load(week)
                    if (week != weekStart) return@withLock
                    val atHome = (state as? Load.Ready)?.value?.probablyAtHome.orEmpty().any { it.foodId == food.id }
                    offerUndo(link = LinkDone(text, food.name, atHome))
                }
            } finally {
                linking -= key
            }
        }
    }

    /** "Undo" on the bar: the text is linked to no food again, and its row is back as it was, ticked or not. */
    fun undoLink() {
        val done = linkDone ?: return
        if (!online) return linkingNeedsConnection()
        val week = weekStart
        linkDone = null
        scope.launch {
            turn.withLock {
                val result = timed { server.unlinkText(done.text) }
                if (result is Load.Failed) linkingFailed(week, ShoppingMsg.LINK_UNDO_FAILED, result) else load(week)
            }
        }
    }

    private suspend fun linkingFailed(week: String, msg: Msg, failed: Load.Failed) {
        waitingNotices += noAnswerNotice(week, failed) ?: noticeFor(msg, failed)
        if (failed.refused) load(week)
    }

    /**
     * Sends the ticks of row [key] that wait from before, as the server moves a tick to the row's food only when it has it.
     * Gives why nothing can be linked now: no answer, or a tick the server keeps failing on.
     */
    private suspend fun sendTicksOf(key: String): Load.Failed? {
        fun waits() = cache.weeksWithTicks().any { key in cache.pending(it) }
        if (!waits()) return null
        return sendWaiting() ?: if (waits()) Load.Failed(Strings.current.plural(ShoppingPlural.TICKS_NOT_SENT, 1)) else null
    }

    private fun linkingNeedsConnection() {
        waitingNotices += Notice(ShoppingMsg.LINK_NEEDS_CONNECTION, "")
    }

    fun shown(notice: Notice) {
        waitingNotices.remove(notice)
    }

    /** Cancels every request still queued or under way, and the checks; nothing more is sent or stored. */
    fun close() = scope.cancel()

    /**
     * Runs the checks while the screen shows in front, and stops them otherwise. Every
     * [RECONNECT] the list is tried again while offline or failed, and fetched when it is due,
     * after [REFRESH]. Not while a request is under way,
     * as a tick's answer is a fresh list anyway. A list the server refused is not asked for by
     * itself, as asking again would not help; Retry and showing the screen again still ask.
     */
    private fun keepCurrent() {
        if (!(screenShown && appInFront)) {
            keeper?.cancel()
            keeper = null
            return
        }
        if (keeper?.isActive == true) return
        keeper = scope.launch {
            var waited = Duration.ZERO
            while (true) {
                delay(RECONNECT)
                waited += RECONNECT
                val failed = loaded as? Load.Failed
                val due = when {
                    failed != null -> !failed.refused
                    offlineSince != null -> true
                    else -> waited >= REFRESH
                }
                if (due && !turn.isLocked) {
                    waited = Duration.ZERO
                    fetch(weekStart)
                }
            }
        }
    }

    /**
     * Shows [week] at once: the list already shown if it is that week's, else its stored copy,
     * else the loading state; never the rows of another week. Then loads it.
     */
    private fun show(week: String) {
        val sameWeek = week == weekStart
        weekStart = week
        if (!sameWeek) {
            offlineSince = null
            putOnList = emptyList()
            moving = emptyMap()
            setting = emptyMap()
            alwaysDone = null
            linkDone = null
        }
        if (!sameWeek || loaded !is Load.Ready) loaded = cache.load(week)?.let { Load.Ready(ticksOf(week).reset(it.first)) } ?: Load.Loading
        fetch(week)
    }

    /**
     * Queues loading [week]'s list, unless that is queued already. [onlyIfShown]: dropped when
     * another week is shown by the time it is its turn.
     */
    private fun fetch(week: String, onlyIfShown: Boolean = true) {
        if (!queued.add(week)) return
        scope.launch {
            turn.withLock {
                queued.remove(week)
                if (!onlyIfShown || week == weekStart) load(week)
            }
        }
    }

    /**
     * Sends the ticks left from before, then fetches the list; the list is laid under the ticks
     * not sent yet, as a tick's answer is, so it never flips a row back. Without an answer or with
     * a server error the stored copy is shown, with when it was saved; once a tick got no answer
     * the list is not waited for as well, but a server error on a tick does not hold the list up.
     * A list on screen is never replaced by a refusal; with nothing to show, a failure shows as such.
     */
    private suspend fun load(week: String): Boolean {
        val result = sendWaiting() ?: timed { server.list(week) }
        val stored = cache.load(week)
        when {
            result is Load.Ready -> {
                cache.save(result.value, nowIso())
                display(week, ticksOf(week).reset(result.value))
                if (week == weekStart) offlineSince = null
            }
            result is Load.Failed && !result.refused && stored != null -> {
                display(week, ticksOf(week).reset(stored.first))
                if (week == weekStart) offlineSince = stored.second
            }
            week == weekStart && loaded !is Load.Ready -> {
                loaded = result
                offlineSince = null
            }
        }
        return result is Load.Ready
    }

    /**
     * Sends the "Not this ingredient" changes that wait ([OfferExclusionQueue.sendWaiting]), then
     * the ticks of every week that wait in the cache from an earlier visit, a lost connection or
     * an app that was closed, oldest week first: the list fetched next includes them, and next
     * week's plan knows what was bought ahead. When a change gets no answer, no tick is tried
     * either: there is no connection. A tick the server refuses is dropped and reported. One it
     * fails on (a 5xx) stays stored for the next time and the rest still go: the server
     * answered, so the list can load, and one tick it keeps failing on must not stop
     * every list from loading. When one gets no answer at all the rest wait for the next time, and
     * that failure is returned. An answer the app cannot read is the server's answer too, so it
     * counts as an error and not as no answer. The ticks left stored are counted in [stuckTicks].
     */
    private suspend fun sendWaiting(): Load.Failed? {
        exclusions.sendWaiting()?.let { return it }
        var stuck = 0
        for (week in cache.weeksWithTicks()) {
            // Ticks of this session that are still to go are sent in their own turn.
            val waiting = cache.pending(week) - ticks[week]?.unsent.orEmpty()
            for ((key, checked) in waiting) {
                when (val result = sendTick(week, key, checked)) {
                    is Load.Ready -> cache.confirm(result.value, nowIso(), key, checked)
                    is Load.Failed -> when {
                        result.refused -> {
                            cache.forget(week, key, checked)
                            waitingNotices += noticeFor(ShoppingMsg.TICK_FAILED, result)
                        }
                        // Nothing answered: no connection, or the time limit ran out.
                        result.noAnswer -> {
                            stuckTicks = stuck
                            return result
                        }
                        else -> stuck++
                    }
                    Load.Loading -> Unit
                }
            }
        }
        stuckTicks = stuck
        return null
    }

    /**
     * Sends a tick, at once or after it waited (made offline, or not answered at the time), with what the row showed
     * when it was ticked ([ShoppingCache.shown]), for the server to remember in place of what the row
     * says now: the weight, which may have grown since the list shown was fetched, and the saving of an offer that may have
     * ended since. A server from before that refuses the field it does not know (400): the tick goes again without it, as
     * the server took ticks before.
     *
     * A tick of a row that is ticked already and needs more ([ShoppingCache.needsMore]) says that the rest is bought too.
     * When the server refuses that, the row was un-ticked elsewhere or no pick needs it any more: a plain tick then has it
     * ticked, or leaves it as it is.
     */
    private suspend fun sendTick(week: String, key: String, checked: Boolean): Load<WeekShopping> {
        val shown = if (checked) cache.shown(week, key) else null
        if (checked && cache.needsMore(week, key)) {
            val again = timed { server.tickAgain(week, key, shown) }
            if (again !is Load.Failed || !again.refused) return again
        }
        val result = timed { server.check(week, key, checked, shown) }
        if (shown == null || result !is Load.Failed || result.status != 400) return result
        return timed { server.check(week, key, checked) }
    }

    /** One week's ticks, made once: their requests go in the same turn as everything else. */
    private fun ticksOf(week: String): ShoppingTicks = ticks.getOrPut(week) {
        ShoppingTicks(
            scope,
            week,
            cache,
            send = { key, checked -> sendTick(week, key, checked) },
            isOffline = { offlineSince != null },
            today = today,
            show = { display(week, it) },
            offline = { _, _ ->
                // The first tick without an answer shows the line that says the list is offline.
                if (week == weekStart && offlineSince == null) offlineSince = cache.load(week)?.second ?: nowIso()
            },
            rejected = { waitingNotices += Notice(ShoppingMsg.TICK_FAILED, it) },
            turn = turn,
        )
    }

    /** Shows [list] if [week] is still the one shown. */
    private fun display(week: String, list: WeekShopping) {
        if (week == weekStart) loaded = Load.Ready(list)
    }

    private suspend fun <T> timed(request: suspend () -> Load<T>): Load<T> =
        withTimeoutOrNull(TIME_LIMIT) { request() } ?: noAnswerInTime()

    /** What a request that got no answer within [TIME_LIMIT] failed with: sent, and maybe made by the server all the same. */
    private fun noAnswerInTime() = Load.Failed(Strings.current(CommonMsg.NO_ANSWER), timedOut = true)

    private fun thisWeek() = mondayOf(today())

    companion object {
        /** How long one request may take; the answer to a tick is the whole list, so this allows a slow connection. */
        val TIME_LIMIT = 10.seconds

        /** How long the bar offers "Undo", as the diary's does. */
        val UNDO_TIME = 5.seconds

        /** How often the list shown is fetched: someone elsewhere may be changing it, but rarely by the minute. */
        val REFRESH = 2.minutes

        /** How often the server is tried again while offline or failed; also how often the checks run. */
        val RECONNECT = 30.seconds
    }
}

/**
 * What was set for the food [ingredientId], called [name], for every week: [after], in place of [before] (null: the rule
 * decides). [wasAdded]: it was on this week's list by "Add".
 */
internal class AlwaysDone(val ingredientId: Long, val name: String, val after: ShoppingAlways?, val before: ShoppingAlways?, val wasAdded: Boolean)

/** The food called [food] just chosen for a line's [text], linked to none before; [atHome]: its row is probably at home. */
internal class LinkDone(val text: String, val food: String, val atHome: Boolean)
