// Frozen from v0.1.25 (d935253e78bc372ae12d850bf63e449efd7f370b) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/*
 * Looking a product's label up (issue 354): the server asks AH, and for a barcode AH cannot answer Open Food Facts and
 * then Jumbo (issue 747); the app asks only the server. An answer is a suggestion that fills the product's form: nothing
 * is saved by it.
 */

/** `GET /api/products/search?q=`: AH's products for a name, to pick one of; [problems] as in [ProductLookup]. */
@Serializable
data class ProductSearch(
    val products: List<ProductHit> = emptyList(),
    val problems: List<String> = emptyList(),
)

/** One product a search found: what helps to pick it, and the id its values are looked up by. */
@Serializable
data class ProductHit(
    /** AH's product id, for `GET /api/products/ah/{id}`; of a multi-pack sold as one ([packOf]), that of its single item. */
    val id: Long,
    val name: String,
    val brand: String? = null,
    /** The pack as AH writes it: `50 g`, `1 l`, `4 stuks`. */
    val netContent: String? = null,
    /** A multi-pack sold as one (a "4-pack"): how many items it holds, [id] being one of them; null for a single product. */
    val packOf: Int? = null,
)

/**
 * `GET /api/products/ah/{id}` and `GET /api/products/barcode/{code}`: the product found, null when no source has it or
 * none could be asked; and what went wrong on the way ([LookupProblem]), which the form says. Both empty: not found.
 */
@Serializable
data class ProductLookup(
    val product: FoundProduct? = null,
    val problems: List<String> = emptyList(),
)

/**
 * A product as a source gives it, to fill the form with. Values are as the source gives them, salt as sodium ([per100],
 * [dev.tobins.mealplanner.nutrition.Salt]); one it does not give is null, and one it gives in a form that cannot be read
 * is null and named in [unread]. Without any value ([hasValues]) the source had no table per 100 g or 100 ml that reads:
 * then only the name and the pack are of use, and [source] is not where any value came from. [basis] is null then, and
 * also when the source gives values without saying whether per 100 g or per 100 ml (Open Food Facts without a quantity):
 * the person chooses.
 */
@Serializable
data class FoundProduct(
    /** What `LabelNutrition.source` keeps once it is saved ([LabelSource]): `ah:61758`, `off:8712800035626`, `jumbo:778049ZK`. */
    val source: String,
    val name: String,
    val brand: String? = null,
    val basis: FoodBasis? = null,
    val per100: Nutrition = Nutrition(null, null, null, null, null, null, null, null),
    /** The values given but not read, by the name of their field of [Nutrition] (`fibreG`, salt as `sodiumMg`). */
    val unread: List<String> = emptyList(),
    /** The pack's net content, to offer as a portion; null when it cannot be read. */
    val pack: PackSize? = null,
    /** Of a multi-pack sold as one: how many items it holds; the values and [pack] are those of one item. */
    val packOf: Int? = null,
    /**
     * How many pieces the pack holds and what one weighs or holds (issue 755), as the comparison reads them
     * ([ComparedProduct.pieces]): `8` and `29 g` of 8 wraps in 232 g. Both null unless the store's pack says both; of a
     * multi-pack each item is a piece. AH and Jumbo give them, Open Food Facts does not. Later than v0.1.22, which ignores them.
     */
    val pieces: Int? = null,
    val piece: PackSize? = null,
)

/** Whether the source gave any of the eight values. */
val FoundProduct.hasValues: Boolean
    get() = with(per100) { listOf(kcal, proteinG, fatG, saturatedFatG, carbsG, sugarG, fibreG, sodiumMg).any { it != null } }

/**
 * `GET /api/diary/barcode/{code}` (issue 523): the account's own food of a barcode, for the scanner to log at once. Found
 * among the account's foods before any store is asked: one saved with the barcode, or whose label came from Open Food Facts
 * for it; else, when AH knows the barcode, one whose label came from that AH product. [food] is null when the account has
 * none: the app then looks the barcode up as a new food (`GET /api/products/barcode/{code}`). [timesLogged] is how many
 * entries of the account are of it, and [lastAmount] in [lastUnit] the amount it was logged in last (both null when never).
 */
@Serializable
data class ScannedFood(
    val food: Ingredient? = null,
    val timesLogged: Int = 0,
    val lastAmount: Double? = null,
    val lastUnit: String? = null,
)

/** A pack's net content: [grams] or [ml]; [single] when it is one item of a multi-pack ("6 x 250 ml" is 250 ml). */
@Serializable
data class PackSize(
    val grams: Double? = null,
    val ml: Double? = null,
    val single: Boolean = false,
)

/**
 * What can go wrong in a lookup, as [ProductLookup.problems] and [ProductSearch.problems] name it. Codes rather than an
 * enum, so that an app that does not know a later one still reads the answer (it says something went wrong).
 */
object LookupProblem {
    /** AH did not answer, or answered in a form that is not understood. */
    const val AH_FAILED = "ah_failed"

    /** AH has the product but no table per 100 g or 100 ml with its energy (a bundle's, a table per portion only). */
    const val AH_NO_TABLE = "ah_no_table"

    /** Open Food Facts did not answer, or answered in a form that is not understood. */
    const val OFF_FAILED = "off_failed"

    /** Open Food Facts was asked as often as its terms allow this minute; try again in a moment. */
    const val OFF_BUSY = "off_busy"

    /** Open Food Facts would have been asked, but the server has no contact for it (`MEALPLANNER_OPENFOODFACTS_CONTACT`). */
    const val OFF_NOT_CONFIGURED = "off_not_configured"

    /** Jumbo did not answer, or answered in a form that is not understood (issue 747). */
    const val JUMBO_FAILED = "jumbo_failed"

    /**
     * Jumbo would have been asked, but the account had the stores asked for as many barcodes this minute as its scans may
     * (issue 747); try again in a moment.
     */
    const val JUMBO_BUSY = "jumbo_busy"
}

/**
 * Where a label's values came from, as `LabelNutrition.source` keeps it: `ah:<product id>`, `off:<barcode>` or, for a
 * product of the comparison saved from Jumbo (issue 720) or a barcode looked up at Jumbo (issue 747), `jumbo:<sku>`;
 * followed by `;changed` once a value was changed by hand after the lookup. Text of another form (none is written) reads
 * as null.
 *
 * An app from before `jumbo` (v0.1.20 and older) reads a Jumbo source as text of another form: it counts the food as
 * before, its form says "Values from jumbo:<sku>" as the text stands, and it saves the text back unchanged, without
 * `;changed` after a change by hand.
 */
data class LabelSource(val origin: Origin, val reference: String, val changedByHand: Boolean = false) {
    /** The sources, by the key the text starts with; [names] says what a reference of each is made of. */
    enum class Origin(val key: String, private val letters: Boolean) {
        /** AH's product id, digits. */
        AH("ah", letters = false),

        /** The barcode the values were found by, digits. */
        OPEN_FOOD_FACTS("off", letters = false),

        /** Jumbo's sku, letters and digits (`778049ZK`). */
        JUMBO("jumbo", letters = true),
        ;

        /** Whether [reference] can be one of this source's: digits, or for Jumbo letters and digits; never empty. */
        fun names(reference: String): Boolean =
            reference.isNotEmpty() && reference.all { it in '0'..'9' || (letters && (it in 'A'..'Z' || it in 'a'..'z')) }
    }

    fun changed(): LabelSource = copy(changedByHand = true)

    override fun toString(): String = "${origin.key}:$reference" + if (changedByHand) CHANGED else ""

    companion object {
        private const val CHANGED = ";changed"

        fun parse(text: String?): LabelSource? {
            val changed = text?.endsWith(CHANGED) == true
            val (key, reference) = text?.removeSuffix(CHANGED)?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
            val origin = Origin.entries.firstOrNull { it.key == key } ?: return null
            return LabelSource(origin, reference, changed).takeIf { origin.names(reference) }
        }

        /**
         * The source of a food made from [store]'s product [id] in the comparison or a scan: AH's and Jumbo's products name
         * theirs; null for another store, or an [id] that is not of its store's form. The app writes it into the food it saves,
         * and the server finds the food by it ([ComparedProduct.ingredientId]), so both take it from here.
         */
        fun ofProduct(store: Store?, id: String): LabelSource? {
            val origin = when (store) {
                Store.AH -> Origin.AH
                Store.JUMBO -> Origin.JUMBO
                Store.LIDL, null -> null
            }
            return origin?.takeIf { it.names(id) }?.let { LabelSource(it, id) }
        }
    }
}
