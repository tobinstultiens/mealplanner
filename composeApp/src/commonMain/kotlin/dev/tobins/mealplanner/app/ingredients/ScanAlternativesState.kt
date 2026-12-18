package dev.tobins.mealplanner.app.ingredients

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The camera of the scan in the shop (issue 709), the diary's (`ScanCamera.kt`): it reads while the camera is allowed and
 * the number is not being typed. The first barcode read or typed closes it.
 */
internal class ShopScanCamera(place: Place = Place()) : BarcodeCameraState(place.refused, place.typing, read = null) {
    /** What a re-created activity keeps of it: the number being typed, and a refused camera, which is not asked again. */
    @Serializable
    data class Place(val typing: Boolean = false, val refused: Boolean = false)

    val place: Place get() = Place(typing, camera == CameraAccess.REFUSED)

    override val reading: Boolean get() = camera == CameraAccess.ON && !typing
}

/** The products like the scanned one in two groups: those better than it on the sort chosen, best first, and the rest. */
data class ScanGroups(val better: List<CompareRow>, val rest: List<CompareRow>)

/**
 * The scan in the shop (issue 709, `docs/design/compare-products/Scan.dc.html`): the camera until a barcode is read or typed,
 * then what the server says the barcode is (`GET /api/products/scan`) and the products like it that the stores sell, held
 * against it. The products like it are the comparison's ([compare]): the word, asked of each store on its own, the sort, the
 * verdicts, saving as a food and a product's sheet are [CompareState]'s, so that both screens list and judge alike; this
 * class adds the scanned product, leaves it out of the list, and splits the list into what beats it and what does not
 * ([groups]). What a re-created activity must not lose is its [place]; the barcode and the word are asked again ([ask]).
 */
internal class ScanAlternativesState(
    private val server: ScanServer,
    private val scope: CoroutineScope,
    strings: () -> Strings,
    say: suspend (String) -> Unit,
    place: Place = Place(),
) {
    /**
     * What a re-created activity keeps: the barcode once read (null while the camera is open), the camera's own place, whether
     * the word is being changed, the comparison's place (the word typed and asked, the sort, the sheet open, what was saved) and
     * how far the list is scrolled.
     */
    @Serializable
    data class Place(
        val barcode: String? = null,
        val camera: ShopScanCamera.Place = ShopScanCamera.Place(),
        val changing: Boolean = false,
        val compare: CompareState.Place = CompareState.Place(),
        val scrolled: Int = 0,
    )

    /** The products like the scanned one, as the comparison asks, orders, judges and saves them. */
    val compare = CompareState(server, scope, strings, say, place.compare)

    /** The barcode read or typed; null while the camera is open. */
    var barcode: String? by mutableStateOf(place.barcode)
        private set

    /** The camera, open until a barcode is read or typed. */
    var camera: ShopScanCamera? by mutableStateOf(if (place.barcode == null) ShopScanCamera(place.camera) else null)
        private set

    /** Whether the word of the products like it is being typed ("Change"). */
    var changing: Boolean by mutableStateOf(place.changing)
        private set

    /** What the server said the barcode is; null before a barcode is read. */
    var scan: Load<ProductScan>? by mutableStateOf(null)
        private set

    private var scanning: Job? = null

    /** The list's scroll, held here so that [place] reads where it is when the activity is saved, not where a collector last saw it. */
    val scroll = ScrollState(0)

    /** Where the list was scrolled to before a re-created activity, until the screen put it back: the list is short while it is asked again. */
    var scrollToRestore: Int? = place.scrolled.takeIf { it > 0 }

    /** Puts the list back where it was, once, and keeps its scroll from then on. */
    suspend fun restoreScroll() {
        val wanted = scrollToRestore ?: return
        scroll.scrollTo(wanted)
        scrollToRestore = null
    }

    /** Whether the barcode and each store have answered, so that the list is as long as it will be (shorter, a restored scroll would be cut). */
    val answered: Boolean
        get() = scan != null && scan != Load.Loading && compare.stores.none { compare.answers[it] == StoreAnswer.Asking }

    val place: Place get() = Place(barcode, camera?.place ?: ShopScanCamera.Place(), changing, compare.place, scrollToRestore ?: scroll.value)

    /** Asks what the barcode is when it is not known yet, and the stores for the word: on opening, and after a re-created activity. */
    fun ask() {
        val digits = barcode
        if (digits != null && scan == null) lookUp(digits)
        compare.ask()
    }

    /** A barcode the camera read: taken while the camera reads. */
    fun scanned(digits: String) {
        if (camera?.reading == true) take(digits)
    }

    /** The number typed in place of the camera's reading: taken when it is a barcode (8 to 14 digits, spaces left out). */
    fun typedBarcode(text: String) {
        val digits = barcodeIn(text) ?: return
        if (camera != null) take(digits)
    }

    private fun take(digits: String) {
        camera = null
        barcode = digits
        lookUp(digits)
    }

    /** Asks again what the barcode is, after the call failed or a store did not answer. */
    fun retryScan() {
        val digits = barcode ?: return
        if (scan == Load.Loading) return
        lookUp(digits)
    }

    private fun lookUp(digits: String) {
        scanning?.cancel()
        scan = Load.Loading
        scanning = scope.launch {
            val result = load { server.scan(digits) }
            if (result == Load.Loading || barcode != digits) return@launch
            scan = result
            (result as? Load.Ready)?.value?.let(::found)
        }
    }

    /**
     * The barcode is answered: the stores are asked for the word that finds products like it. A barcode nobody knows has no
     * word, and nothing is asked until one is typed ([wordFieldOpen]). A word asked before (a re-created activity, a word
     * typed while a store was asked again) stays.
     */
    private fun found(answer: ProductScan) {
        if (compare.word.isNotEmpty()) return
        val word = answer.word?.trim()?.takeIf { it.length >= CompareState.MIN_WORD } ?: return
        compare.type(word)
        compare.search()
    }

    /** The products the barcode is, the one with values first; none while it is not answered or not known. */
    val scannedProducts: List<ComparedProduct> get() = (scan as? Load.Ready)?.value?.products.orEmpty()

    /** The product the screen holds the others against: the first the barcode is. */
    val scanned: ComparedProduct? get() = scannedProducts.firstOrNull()

    /** The scanned product's values per 100 g or ml; null when it has none, or nothing is known of the barcode. */
    val scannedValues: ShownValues? get() = scanned?.values()

    /** Whether the server answered and nobody knows the barcode. */
    val unknown: Boolean get() = scan is Load.Ready && scannedProducts.isEmpty()

    /** Whether the word's field is open: while "Change" is pressed, and when the barcode was answered without a word. */
    val wordFieldOpen: Boolean get() = changing || (scan is Load.Ready && compare.word.isEmpty())

    /** "Change": the word's field opens with the word in it. */
    fun change() {
        compare.type(compare.word)
        changing = true
    }

    fun typeWord(text: String) = compare.type(text)

    /** The search key in the word's field: the stores are asked for it, and the field closes; under two letters nothing happens. */
    fun searchWord() {
        if (compare.typed.trim().length < CompareState.MIN_WORD) return
        compare.search()
        changing = false
    }

    /** Back closes the innermost thing first: a product's sheet, then the word's field. False when nothing was open: the screen goes. */
    fun back(): Boolean = when {
        compare.sheet != null -> {
            compare.closeSheet()
            true
        }
        changing && compare.word.isNotEmpty() -> {
            changing = false
            true
        }
        else -> false
    }

    /**
     * The stores' products of the word, without the scanned product: neither the same store's product nor one with the
     * scanned barcode (Jumbo gives its barcodes; the leading zeros of a 12- or 14-digit one aside).
     */
    val alternatives: List<ComparedProduct>
        get() {
            val own = scannedProducts.map { it.key }.toSet()
            val code = (scan as? Load.Ready)?.value?.barcode ?: barcode
            return compare.listed.filter { it.key !in own && (code == null || it.ean?.trimStart('0') != code.trimStart('0')) }
        }

    /** The alternatives in the order of the sort, per 100 g or ml, as the comparison ranks them. */
    val rows: List<CompareRow> get() = compareRows(alternatives, compare.sort, perPiece = false)

    /**
     * The rows that beat the scanned product on the sort and the rest, each in the sort's order; null when there is nothing
     * to hold them against (the barcode not known, or the product without values): then the list is [rows] alone. A product
     * without a value the sort needs, one without values at all (the comparison ranks it under every product that has them,
     * also on price), or one the account said "Not again" of, is never better.
     */
    val groups: ScanGroups?
        get() {
            val base = scanned ?: return null
            val values = scannedValues ?: return null
            val (better, rest) = rows.partition {
                !it.product.disliked && it.values != null && ranksAbove(compare.sort, it.product, it.values, base, values)
            }
            return ScanGroups(better, rest)
        }

    /** How a row's calories, protein and fibre differ from the scanned product's. */
    fun differences(row: CompareRow): List<Difference> = differences(row.values, scannedValues)

    /** How a row's score differs from the scanned product's, as both show it ([scoreDifference]); shown under "Best mix". */
    fun scoreDifference(row: CompareRow): Difference = scoreDifference(row.product, scanned)

    /** The heading of the better ones, by the sort: "3 with more protein than yours"; the price's per kg, or per litre for a scanned pack in millilitres. */
    val betterLine: Msg
        get() = when (compare.sort) {
            CompareSort.MIX -> IngredientsMsg.SCAN_BETTER_MIX
            CompareSort.PROTEIN -> IngredientsMsg.SCAN_BETTER_PROTEIN
            CompareSort.CALORIES -> IngredientsMsg.SCAN_BETTER_CALORIES
            CompareSort.FIBRE -> IngredientsMsg.SCAN_BETTER_FIBRE
            CompareSort.PRICE -> if (scanned?.unitPrice?.perLitre == true) IngredientsMsg.SCAN_BETTER_PRICE_LITRE else IngredientsMsg.SCAN_BETTER_PRICE
        }

    /** What the scan says of each store that did not answer it, when nothing is known of the barcode: it may be that store's. */
    val scanNotes: List<StoreNote>
        get() {
            if (!unknown) return emptyList()
            val stores = (scan as? Load.Ready)?.value?.stores.orEmpty()
            return comparedStores.mapNotNull { store ->
                stores.firstOrNull { it.store == store }?.problem?.let { StoreNote.Old(store, it, since = null) }
            }
        }

    /** Whether every store has answered the word and none has a product like the scanned one. */
    val nothingFound: Boolean
        get() {
            val answers = compare.stores.map { compare.answers[it] }
            return compare.word.isNotEmpty() && alternatives.isEmpty() && answers.all { it is StoreAnswer.Answered } &&
                answers.any { (it as StoreAnswer.Answered).search?.problem == null }
        }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Keeps the [place] over a re-created activity and makes a new state with it by [create]. */
        fun saver(create: (Place) -> ScanAlternativesState): Saver<ScanAlternativesState, String> = Saver(
            save = { json.encodeToString(Place.serializer(), it.place) },
            restore = { create(json.decodeFromString(Place.serializer(), it)) },
        )
    }
}
