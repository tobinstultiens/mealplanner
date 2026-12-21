package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The stores the comparison asks, in the order their products are listed. */
val comparedStores: List<Store> = listOf(Store.AH, Store.JUMBO)

/** A sheet open over the comparison: the side-by-side table of the ticked products, or one product's. */
@Serializable
sealed interface CompareSheet {
    @Serializable
    data object SideBySide : CompareSheet

    /** The product of [key] ([ComparedProduct.key]). */
    @Serializable
    data class Product(val key: String) : CompareSheet
}

/** What a store answered for the word: still being asked, its answer, or the call that failed. */
internal sealed interface StoreAnswer {
    data object Asking : StoreAnswer

    /** Its products, and what the server says of its list ([StoreSearch]: how old, and why it could not be fetched now). */
    data class Answered(val products: List<ComparedProduct>, val search: StoreSearch?) : StoreAnswer

    data class Failed(val failed: Load.Failed) : StoreAnswer
}

/**
 * The comparison of the stores' products of a word (issue 680, `docs/design/compare-products/Main.dc.html`): what it asks
 * (each store on its own, in the screen's [scope], so that the faster one shows first), the list in the chosen order with
 * its best values, the ticks for the side-by-side table, the sheet open, saving a product as one of the account's foods, and
 * the account's verdict on a product (issue 681). What a re-created activity must not lose is its [place]; the answers are
 * asked again ([ask]), and bring the verdicts with them.
 */
internal class CompareState(
    private val server: CompareServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place = Place(),
) {
    /**
     * What a re-created activity keeps: what is typed, the word asked, the stores switched on, the order, whether per piece,
     * the ticked products (oldest first), the sheet open, and the products saved as foods with the food each became.
     */
    @Serializable
    data class Place(
        val typed: String = "",
        val word: String = "",
        val stores: Set<Store> = comparedStores.toSet(),
        val sort: CompareSort = CompareSort.MIX,
        val perPiece: Boolean = false,
        val ticked: List<String> = emptyList(),
        val sheet: CompareSheet? = null,
        val saved: Map<String, Long> = emptyMap(),
    )

    var typed: String by mutableStateOf(place.typed)
        private set

    /** The word whose products are listed, as it was asked; empty before the first search. */
    var word: String by mutableStateOf(place.word)
        private set

    var stores: Set<Store> by mutableStateOf(place.stores)
        private set

    var sort: CompareSort by mutableStateOf(place.sort)
        private set

    /** Whether per piece was chosen; it shows only while it is offered ([perPieceShown]). */
    var perPiece: Boolean by mutableStateOf(place.perPiece)
        private set

    var ticked: List<String> by mutableStateOf(place.ticked)
        private set

    var sheet: CompareSheet? by mutableStateOf(place.sheet)
        private set

    /** The products saved as the account's foods here, by their key, with the food each became ([foodOf] knows them all). */
    var saved: Map<String, Long> by mutableStateOf(place.saved)
        private set

    /** The product whose saving is on its way, by its key; one at a time. */
    var saving: String? by mutableStateOf(null)
        private set

    val place: Place get() = Place(typed, word, stores, sort, perPiece, ticked, sheet, saved)

    /** What each store answered for [word], kept while the screen is: none yet for a store not asked. */
    val answers = mutableStateMapOf<Store, StoreAnswer>()

    private val asking = mutableMapOf<Store, Job>()

    /** The verdicts the server has, by product key, for the products whose verdict was changed here: what a refused change goes back to. */
    private val confirmed = mutableMapOf<String, ProductVerdict?>()

    /** The verdicts' calls, one at a time, so that the server gets them in the order they were pressed. */
    private val judging = Mutex()

    fun type(text: String) {
        typed = text.take(MAX_WORD)
    }

    /**
     * Asks the stores switched on for what is typed, each on its own: what was listed, ticked and open for the word before
     * goes. A text under two letters asks nothing.
     */
    fun search() {
        val text = typed.trim().replace(Regex("\\s+"), " ")
        if (text.length < MIN_WORD) return
        asking.values.forEach { it.cancel() }
        asking.clear()
        answers.clear()
        word = text
        ticked = emptyList()
        sheet = null
        ask()
    }

    /** Asks each store switched on that has no answer for [word] and is not being asked: on opening, and after a re-created activity. */
    fun ask() {
        if (word.isEmpty()) return
        stores.filter { it !in answers }.forEach(::askStore)
    }

    /** Asks [store] again, after it failed or the server said it could not be fetched now. */
    fun retry(store: Store) {
        if (word.isEmpty() || answers[store] == StoreAnswer.Asking) return
        askStore(store)
    }

    private fun askStore(store: Store) {
        val asked = word
        answers[store] = StoreAnswer.Asking
        asking[store] = scope.launch {
            val answer = when (val result = load { server.compare(asked, store) }) {
                is Load.Ready -> answered(result.value, store)
                is Load.Failed -> StoreAnswer.Failed(result)
                Load.Loading -> return@launch
            }
            if (word == asked) {
                answers[store] = answer
                // The answer's verdicts are the server's now.
                (answer as? StoreAnswer.Answered)?.products?.forEach { confirmed.remove(it.key) }
            }
            asking.remove(store)
        }
    }

    private fun answered(comparison: ProductComparison, store: Store) = StoreAnswer.Answered(
        comparison.products.filter { it.store == store },
        comparison.stores.firstOrNull { it.store == store },
    )

    /** Switches [store] on or off; one switched on is asked for the word when it has no answer yet. */
    fun toggle(store: Store) {
        stores = if (store in stores) stores - store else stores + store
        ask()
    }

    fun sortBy(sort: CompareSort) {
        this.sort = sort
    }

    fun showPerPiece(on: Boolean) {
        perPiece = on
    }

    /** The products listed: of the stores switched on that answered, AH's first, each in its store's order. */
    val listed: List<ComparedProduct>
        get() = comparedStores.filter { it in stores }.flatMap { (answers[it] as? StoreAnswer.Answered)?.products.orEmpty() }

    /** Whether per piece can be chosen ([pieceOffered]). */
    val pieceOffered: Boolean get() = pieceOffered(listed)

    /** Whether the list shows its values per piece: chosen, and offered. */
    val perPieceShown: Boolean get() = perPiece && pieceOffered

    /** Whether the values of the listed products that have values are all per 100 ml (a list of drinks): then the list says so. */
    val allPerMl: Boolean get() = listed.filter { it.hasValues }.let { it.isNotEmpty() && it.all { p -> p.perMl } }

    /**
     * The line above the list says what the order is. The price's order names what the listed prices are per (issue 734):
     * per litre when every pack with a price per kg or litre is measured in millilitres, per kg or litre when both are
     * listed, else per kg.
     */
    val orderLine: Msg
        get() {
            if (sort != CompareSort.PRICE) return sort.order
            val units = listed.mapNotNull { it.unitPrice?.perLitre }.toSet()
            return when (units) {
                setOf(true) -> IngredientsMsg.COMPARE_ORDER_PRICE_LITRE
                setOf(true, false) -> IngredientsMsg.COMPARE_ORDER_PRICE_MIXED
                else -> IngredientsMsg.COMPARE_ORDER_PRICE
            }
        }

    val rows: List<CompareRow> get() = compareRows(listed, sort, perPieceShown, namedFirst = true)

    /** Ticks [key]'s product, or takes its tick away; a fourth tick takes the oldest one's place. */
    fun tick(key: String) {
        ticked = if (key in ticked) ticked - key else (ticked + key).takeLast(MAX_TICKED)
    }

    /** The ticked products that are listed, as their rows show them, in the order they were ticked. */
    val tickedRows: List<CompareRow>
        get() {
            val shown = rows.associateBy { it.product.key }
            return ticked.mapNotNull { shown[it] }
        }

    /** Whether the side-by-side table can be opened: two or three of the listed products are ticked. */
    val canCompare: Boolean get() = tickedRows.size >= 2

    fun openSideBySide() {
        if (canCompare) sheet = CompareSheet.SideBySide
    }

    fun open(key: String) {
        sheet = CompareSheet.Product(key)
    }

    fun closeSheet() {
        sheet = null
    }

    /** The row of the product whose sheet is open, while it is listed. */
    val openRow: CompareRow?
        get() = (sheet as? CompareSheet.Product)?.let { open -> rows.firstOrNull { it.product.key == open.key } }

    /**
     * The account's food that [product] is, null for none: the one it was saved as here, or the one the server says it already
     * is ([ComparedProduct.ingredientId], issue 715), saved in an earlier visit, from another word, by a scan or from a recipe.
     * Such a product shows "In your foods", and what takes it takes that food rather than make a second one.
     */
    fun foodOf(product: ComparedProduct): Long? = saved[product.key] ?: product.ingredientId

    /** Whether [product] can be saved as a food: it has its values per 100 g or ml with its calories. */
    fun canSave(product: ComparedProduct): Boolean = comparedFood(product, emptyList(), strings()) != null

    /** Whether [product] can be counted in a recipe: it is one of the account's foods ([foodOf]) or could be saved as one. */
    fun counted(product: ComparedProduct): Boolean = foodOf(product) != null || canSave(product)

    /**
     * Saves [product] as one of the account's foods ([comparedFood]), named as none of its foods is; once saved it says so and
     * the product shows it. One that is a food already ([foodOf]) is not saved again. A failure is said; one save runs at a time.
     */
    fun save(product: ComparedProduct) {
        if (saving != null || foodOf(product) != null) return
        val key = product.key
        saving = key
        scope.launch {
            val t = strings()
            val result = load {
                val input = comparedFood(product, server.ingredients(), t) ?: return@load null
                server.createIngredient(input)
            }
            saving = null
            when (result) {
                is Load.Ready -> result.value?.let { food ->
                    saved = saved + (key to food.id)
                    say(t(IngredientsMsg.COMPARE_SAVED, food.name))
                }
                is Load.Failed -> say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                Load.Loading -> Unit
            }
        }
    }

    /**
     * Gives [pressed] as the account's verdict on the product of [key], or takes it back when it is the verdict the product
     * has. It shows at once: "Not again" moves the product last, under its heading, and takes its tick away. When the server
     * refuses, the verdict it has comes back, with the tick, and the failure is said.
     */
    fun judge(key: String, pressed: ProductVerdict) {
        val product = answered.firstOrNull { it.key == key } ?: return
        val store = product.store ?: return
        val before = product.verdict
        val after = if (before == pressed) null else pressed
        confirmed.getOrPut(key) { before }
        val untick = after == ProductVerdict.NOT_AGAIN && key in ticked
        mark(key, after)
        if (untick) ticked = ticked - key
        scope.launch {
            val result = judging.withLock { load { server.judge(store, product.id, after) } }
            when (result) {
                is Load.Ready -> confirmed[key] = after
                is Load.Failed -> {
                    // Put back only when no later press changed it since.
                    if (verdictOf(key) == after) {
                        mark(key, if (key in confirmed) confirmed[key] else before)
                        if (untick && key !in ticked && verdictOf(key) != ProductVerdict.NOT_AGAIN) ticked = (ticked + key).takeLast(MAX_TICKED)
                    }
                    say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                }
                Load.Loading -> Unit
            }
        }
    }

    /** Every product a store answered with, switched on or not. */
    private val answered: List<ComparedProduct>
        get() = answers.values.flatMap { (it as? StoreAnswer.Answered)?.products.orEmpty() }

    private fun verdictOf(key: String): ProductVerdict? = answered.firstOrNull { it.key == key }?.verdict

    /** Sets the verdict of the product of [key] in its store's answer, which every row is drawn from. */
    private fun mark(key: String, verdict: ProductVerdict?) {
        for ((store, answer) in answers.toMap()) {
            if (answer !is StoreAnswer.Answered || answer.products.none { it.key == key }) continue
            answers[store] = answer.copy(products = answer.products.map { if (it.key == key) it.copy(verdict = verdict) else it })
        }
    }

    /** What the list says of each store switched on that has not given its products as it should, in the stores' order. */
    val storeNotes: List<StoreNote>
        get() = comparedStores.filter { it in stores }.mapNotNull { store ->
            when (val answer = answers[store]) {
                null -> null
                StoreAnswer.Asking -> StoreNote.Asking(store)
                is StoreAnswer.Failed -> StoreNote.Failed(store, answer.failed)
                is StoreAnswer.Answered -> answer.search?.problem?.let { problem ->
                    StoreNote.Old(store, problem, answer.search.fetchedAt.takeIf { answer.products.isNotEmpty() })
                }
            }
        }

    /** Whether every store switched on has answered and none of them has a product for the word. */
    val nothingFound: Boolean
        get() = word.isNotEmpty() && stores.isNotEmpty() && listed.isEmpty() &&
            stores.all { answers[it] is StoreAnswer.Answered } && stores.any { (answers[it] as? StoreAnswer.Answered)?.search?.problem == null }

    companion object {
        const val MIN_WORD = 2
        const val MAX_WORD = 80
        const val MAX_TICKED = 3

        private val json = Json { ignoreUnknownKeys = true }

        /** Keeps the [place] over a re-created activity and makes a new state with it by [create]. */
        fun saver(create: (Place) -> CompareState): Saver<CompareState, String> = Saver(
            save = { json.encodeToString(Place.serializer(), it.place) },
            restore = { create(json.decodeFromString(Place.serializer(), it)) },
        )
    }
}

/** What the list says of a store that has not given its products as it should. */
internal sealed interface StoreNote {
    val store: Store

    /** Still being asked: a new word can take AH ten to fifteen seconds. */
    data class Asking(override val store: Store) : StoreNote

    /** The call to the server failed. */
    data class Failed(override val store: Store, val failed: Load.Failed) : StoreNote

    /**
     * The server could not fetch the store's list now ([problem], a [dev.tobins.mealplanner.api.StoreSearchProblem]): the
     * products shown are those fetched at [since], older than they should be; none when [since] is null.
     */
    data class Old(override val store: Store, val problem: String, val since: String?) : StoreNote
}
