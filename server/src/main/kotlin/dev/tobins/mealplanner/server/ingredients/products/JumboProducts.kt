package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.nutrition.Salt
import dev.tobins.mealplanner.server.prices.offers.BROWSER_AGENT
import dev.tobins.mealplanner.server.prices.offers.StoreImages
import dev.tobins.mealplanner.server.prices.offers.StoreTurn
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import kotlin.math.abs
import kotlin.time.TimeSource

/**
 * Jumbo's products for a word, for the comparison (issue 679), from the search of its site: one call gives up to 27
 * products with their pack, price, promotion, picture, barcode and nutrition table, so no call per product follows. What
 * the call needs and how Jumbo answered is in `docs/data-sources.md`, "Jumbo: search and product data". The server sends
 * Jumbo the word and the headers named there and nothing else: no account, no contact, nothing of this server. Every
 * call waits its turn in one [StoreTurn], [pause] after the end of the one before, whoever asks (issue 687). Throws
 * when Jumbo does not answer with a 200 and `data`, or answers in a form that is not understood.
 */
class JumboProducts(
    private val http: HttpClient,
    val pause: Duration = PAUSE,
    private val url: String = "https://www.jumbo.com/api/graphql",
    clock: TimeSource = TimeSource.Monotonic,
) : BarcodeSource {
    override val store = Store.JUMBO

    private val turn = StoreTurn(pause, clock)

    /** The first page of Jumbo's search for [word] (never a further one), with each product's values. */
    override suspend fun list(word: String): List<StoreListing> {
        val body = buildJsonObject {
            put("operationName", OPERATION)
            put("query", SEARCH_QUERY)
            putJsonObject("variables") {
                putJsonObject("input") {
                    put("searchType", "keyword")
                    put("searchTerms", word)
                    put("offSet", 0)
                }
            }
        }
        val response = turn.call {
            http.post(url) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.UserAgent, BROWSER_AGENT)
                header("apollographql-client-name", CLIENT_NAME)
                header("apollographql-client-version", CLIENT_VERSION)
                setBody(body.toString())
            }
        }
        check(response.status == HttpStatusCode.OK) { "jumbo.com answered ${response.status.value}" }
        return JumboProductReader.listings(response.bodyAsText())
    }

    /**
     * The barcode as the search word finds that product alone (`docs/data-sources.md`, "Scanning a product and finding
     * ones like it"); only a product whose own `ean` is [barcode] counts, never another that the search happens to list.
     */
    override suspend fun listing(barcode: String): StoreListing? = list(barcode).firstOrNull { it.ean == barcode }

    /** Not called: [list] gives every listing its values. */
    override suspend fun values(listing: StoreListing): ProductValues = listing.values ?: ProductValues.NONE

    companion object {
        const val OPERATION = "SearchMobileProducts"

        /** The site's own headers; Jumbo answers "No client headers provided" without them, and checks no version. */
        const val CLIENT_NAME = "JUMBO_WEB"
        const val CLIENT_VERSION = "master-v41.1.0-web"

        /** One call at a time with at least a second after each, as `docs/data-sources.md` says Jumbo is asked. */
        val PAUSE: Duration = Duration.ofSeconds(1)

        /**
         * Only the fields that are read, written from the shape of the answers recorded on 17 December 2026 (the site's
         * own query text was not kept with them). `categories { name }`, the product's shelves from the root (issue 744,
         * asked since 18 December 2026), is not in the site's own search, which asks for the root only.
         */
        const val SEARCH_QUERY = "query SearchMobileProducts(\$input: ProductSearchInput!) { searchProducts(input: \$input) { " +
            "start count products { id title subtitle brand ean image categories { name } price { price } promotions { tags { text } } " +
            "nutritionsTable { columns rows } } } }"
    }
}

/** Reads Jumbo's answers: pure, so that they are tested on recorded ones. */
object JumboProductReader {
    private val json = Json { ignoreUnknownKeys = true }

    /** `Per 100 g`, `per: 100 g`, `100 g`, `per 100g:`, `Per: 100ml`: the column of the values per 100 g or 100 ml. */
    private val PER_100 = Regex("""\b100\s*(g|ml)\b""", RegexOption.IGNORE_CASE)

    /** The weight of a portion in a column's header: `Per 61.7 g`, `per portie (29 g)`, `80 g = 1 Wrap`. */
    private val PORTION = Regex("""(\d+(?:[.,]\d+)?)\s*g\b""", RegexOption.IGNORE_CASE)

    /** kcal before or after its number: `297 kcal`, `0.3 kCal`, `kcal 282`. */
    private val KCAL = Regex("""(\d+(?:[.,]\d+)?)\s*kcal|kcal\s*(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)

    private val ENERGY = listOf("energie", "energy", "calories")

    /** How far a portion's weight may be from the pack's share to be taken for what one piece weighs. */
    private const val PORTION_TOLERANCE = 0.05

    /** The products of a search answer; throws unless it is `data` with the page of products (an empty one is fine). */
    fun listings(body: String): List<StoreListing> {
        val answer = json.parseToJsonElement(body).jsonObject
        val search = (answer["data"] as? JsonObject)?.get("searchProducts") as? JsonObject
            ?: error("Jumbo's answer has no data: ${answer["errors"] ?: body.take(200)}")
        val products = search["products"] as? JsonArray ?: error("Jumbo's answer has no products")
        return products.mapNotNull { (it as? JsonObject)?.let(::listing) }.distinctBy { it.productId }
    }

    /**
     * A product of the search (or of the `product(sku:)` answer) as a comparison lists it, with its values; null without
     * a sku or a title. The price is the regular one in euros (`price.price` is in cents; `promoPrice` was empty for every
     * product recorded, also in a promotion). The promotion is the text of its tags as Jumbo shows them, a product's
     * several joined by " · ". The shelf is the names of its `categories`, root first; none when the answer has no
     * such field, or a level without a name, so that a changed answer leaves the comparison's list whole.
     */
    fun listing(product: JsonObject): StoreListing? {
        val sku = product.text("id") ?: return null
        val title = product.text("title") ?: return null
        val packSize = product.text("subtitle")
        val table = (product["nutritionsTable"] as? JsonObject)?.let(::table)
        val promotion = product["promotions"].array().flatMap { it.objectOrNull()?.get("tags").array() }
            .mapNotNull { it.objectOrNull()?.text("text") }.distinct().joinToString(" · ").ifEmpty { null }
        return StoreListing(
            productId = sku,
            name = title,
            brand = product.text("brand"),
            packSize = packSize,
            priceEur = ((product["price"] as? JsonObject)?.get("price") as? JsonPrimitive)?.doubleOrNull?.let { it / 100 },
            promotion = promotion,
            imageUrl = StoreImages.accept(product.text("image")),
            ean = product.text("ean")?.takeIf { it.isDigits() },
            values = ProductValues(table?.basis, table?.per100 ?: ProductValues.NONE.per100, pieces(packSize, title, table?.portionG)),
            shelf = shelf(product),
        )
    }

    private fun shelf(product: JsonObject): List<String> {
        val names = product["categories"].array().map { it.objectOrNull()?.text("name") }
        return if (null in names) emptyList() else names.filterNotNull()
    }

    /** A table's values per 100 g or 100 ml, and what the header of a portion column says one portion weighs. */
    private class Table(val basis: FoodBasis, val per100: Nutrition, val portionG: Double?)

    /**
     * The table of a product; null when it has no column per 100 g or 100 ml. Tables are text for people and differ from
     * product to product (see `docs/data-sources.md`), so they are read by their words and not their places: the column
     * is the one whose header names 100 g or 100 ml, wherever it stands (an empty or a portion column may come before it);
     * a row is known by its label, trimmed, in any case, Dutch or English; the energy is in the row labelled so and, when
     * the next row has no label, in that too, in kcal before or after its number. A value the table lacks or writes in a
     * form that does not read is null, never 0.
     */
    private fun table(table: JsonObject): Table? {
        val columns = table["columns"].array().map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
        val column = columns.indexOfFirst { PER_100.containsMatchIn(it) && '%' !in it }.takeIf { it > 0 } ?: return null
        val grams = PER_100.find(columns[column])!!.groupValues[1].equals("g", ignoreCase = true)
        val rows = table["rows"].array().map { row -> row.array().map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() } }
        fun label(row: List<String>) = row.firstOrNull().orEmpty().trim().trimEnd(':').trim().lowercase()
        fun cell(row: List<String>) = row.getOrNull(column).orEmpty()
        fun gramsOf(vararg labels: String): Double? =
            rows.firstOrNull { row -> labels.any { label(row).startsWith(it) } }?.let { labelGrams(cell(it).trim()) }
        val energy = rows.indexOfFirst { row -> ENERGY.any { label(row).startsWith(it) } }
        val kcal = if (energy < 0) null else rows.drop(energy).take(2).filterIndexed { i, row -> i == 0 || label(row).isEmpty() }
            .firstNotNullOfOrNull { kcalIn(cell(it)) }
        val per100 = Nutrition(
            kcal = kcal,
            proteinG = gramsOf("eiwit", "protein"),
            fatG = gramsOf("vetten", "fat, total"),
            saturatedFatG = gramsOf("waarvan verzadigde", "fat, saturated"),
            carbsG = gramsOf("koolhydraten", "carbohydrate"),
            sugarG = gramsOf("waarvan suikers", "sugars"),
            fibreG = gramsOf("vezel", "fibre", "fiber", "dietary fi"),
            sodiumMg = gramsOf("zout", "salt")?.let(Salt::sodiumMg),
        )
        // Only a weight in grams can be a piece's; a drink's portion is in ml.
        val portion = columns.withIndex().firstNotNullOfOrNull { (at, header) ->
            if (at == 0 || at == column || '%' in header) null else PORTION.find(header)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        }?.takeIf { it > 0 && grams }
        return Table(if (grams) FoodBasis.PER_100_G else FoodBasis.PER_100_ML, per100, portion)
    }

    private fun kcalIn(cell: String): Double? =
        KCAL.find(cell)?.groupValues?.drop(1)?.first { it.isNotEmpty() }?.replace(',', '.')?.toDoubleOrNull()

    /**
     * The pack and its pieces: the pack size and the title's count (`12 Stuks`) give the weight of a piece as [piecesOf]
     * does. When the table's portion column also names a weight ([portionG]) and it is within 5 % of that share, the
     * portion's weight is the piece's: it is the label's own figure (61.7 g, where 740 g over 12 gives 61.67). When it is
     * further off, the share wins: a portion can be a serving of several pieces ("per portie (58 g)" of two wraps),
     * while the pack over its count is one piece by definition. A portion alone, without a count, makes no piece.
     */
    private fun pieces(packSize: String?, title: String, portionG: Double?): Pieces {
        val pieces = piecesOf(listOfNotNull(packSize), title)
        val share = pieces.piece?.grams
        if (portionG == null || share == null || pieces.count == null) return pieces
        return if (abs(portionG - share) <= share * PORTION_TOLERANCE) pieces.copy(piece = PackSize(grams = portionG)) else pieces
    }

    private fun JsonElement?.array(): List<JsonElement> = (this as? JsonArray).orEmpty()

    private fun JsonElement?.objectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonObject.text(key: String): String? =
        (this[key]?.takeIf { it !is JsonNull } as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
