package dev.tobins.mealplanner.server.ingredients.products

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What a product of Jumbo's website holds (issue 675, see "Jumbo: search and product data" in `docs/data-sources.md`),
 * read from answers recorded on 17 December 2026 under `/products`. The reader below lives in the tests only: nothing in
 * the running server asks Jumbo's search yet. It shows the next issue the shape and the ways the nutrition table varies.
 */
class JumboProductsTest {
    private val per100 = Regex("""\b100\s*(g|ml)\b""", RegexOption.IGNORE_CASE)

    private val number = Regex("""\d+(?:[.,]\d+)?""")

    /** One product of the search answer (or of the `product(sku:)` answer), as much of it as a comparison needs. */
    private data class JumboProduct(
        val sku: String,
        val title: String,
        val brand: String?,
        val packSize: String?,
        val priceCents: Int,
        val promotions: List<String>,
        val image: String?,
        val pieces: Int?,
        val table: Table?,
    )

    /** The values per 100 g or 100 ml and, when the table has a column for it, the weight of one portion in grams. */
    private data class Table(
        val unit: String,
        val kcal: Double?,
        val protein: Double?,
        val fibre: Double?,
        val carbs: Double?,
        val fat: Double?,
        val portionGrams: Double?,
    )

    private fun recording(name: String): JsonElement =
        Json.parseToJsonElement(JumboProductsTest::class.java.getResource("/products/$name")!!.readText())

    private fun search(name: String): List<JumboProduct> =
        recording(name).jsonObject["data"]!!.jsonObject["searchProducts"]!!.jsonObject["products"]!!.jsonArray
            .map { read(it.jsonObject) }

    private fun JsonElement?.text(): String? = this?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull

    private fun JsonObject.text(key: String): String? = this[key].text()

    private fun read(p: JsonObject): JumboProduct = JumboProduct(
        sku = p.text("id")!!,
        title = p.text("title")!!,
        brand = p.text("brand"),
        packSize = p.text("subtitle"),
        priceCents = p["price"]!!.jsonObject["price"]!!.jsonPrimitive.int,
        promotions = p["promotions"]?.jsonArray.orEmpty().flatMap { promo ->
            promo.jsonObject["tags"]!!.jsonArray.map { it.jsonObject.text("text")!! }
        },
        image = p.text("image"),
        pieces = Regex("""(\d+)\s*(?:stuks|st)\b""", RegexOption.IGNORE_CASE).find(p.text("title")!!)?.groupValues?.get(1)?.toInt(),
        table = p["nutritionsTable"]?.takeIf { it !is JsonNull }?.jsonObject?.let(::readTable),
    )

    /**
     * The column whose header names 100 g or 100 ml holds the values; a header such as "per 100 g:" or "Per: 100ml" is
     * matched by its "100 g". The energy is in the row "Energie" and the row after it (kJ and kcal on two lines, or on
     * one: "1240 kJ/297 kcal", "kJ 1188 / kcal 282"), so the kcal is searched in both.
     */
    private fun readTable(table: JsonObject): Table? {
        val columns = table["columns"]!!.jsonArray.map { it.text() }
        val column = columns.indexOfFirst { it != null && per100.containsMatchIn(it) }.takeIf { it >= 0 } ?: return null
        val rows = table["rows"]!!.jsonArray.map { row -> row.jsonArray.map { it.text() } }
        fun cell(row: List<String?>, at: Int) = row.getOrNull(at).orEmpty()
        fun value(vararg labels: String): Double? =
            rows.firstOrNull { row -> labels.any { cell(row, 0).trim().trimEnd(':').lowercase().startsWith(it) } }
                ?.let { number.find(cell(it, column))?.value?.replace(',', '.')?.toDouble() }
        val energyAt = rows.indexOfFirst { cell(it, 0).trim().trimEnd(':').lowercase() == "energie" || cell(it, 0).startsWith("Calories") }
        val kcal = rows.drop(energyAt).take(2).firstNotNullOfOrNull { row ->
            Regex("""(\d+(?:[.,]\d+)?)\s*kcal|kcal\s*(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(cell(row, column))
                ?.groupValues?.drop(1)?.first { it.isNotEmpty() }?.replace(',', '.')?.toDouble()
        }
        val portion = columns.drop(column + 1).firstNotNullOfOrNull { Regex("""(\d+(?:[.,]\d+)?)\s*g\b""").find(it.orEmpty())?.groupValues?.get(1) }
        return Table(
            unit = per100.find(columns[column]!!)!!.groupValues[1].lowercase(),
            kcal = kcal,
            protein = value("eiwitten", "protein"),
            fibre = value("vezels"),
            carbs = value("koolhydraten", "carbohydrate"),
            fat = value("vetten", "fat, total"),
            portionGrams = portion?.replace(',', '.')?.toDouble(),
        )
    }

    @Test
    fun aWrapOfTheSearchHoldsItsPackPriceAndValuesPer100Grams() {
        val wrap = search("jumbo-search-tortilla-wraps.json").first()

        assertEquals("778049ZK", wrap.sku)
        assertEquals("Jumbo Large Tortilla Naturel 12 Stuks", wrap.title)
        assertEquals("Jumbo", wrap.brand)
        assertEquals("740 g", wrap.packSize)
        assertEquals(179, wrap.priceCents)
        assertEquals(12, wrap.pieces)
        assertNotNull(wrap.image)
        assertEquals(Table("g", kcal = 294.0, protein = 9.1, fibre = 2.4, carbs = 52.0, fat = 5.0, portionGrams = 61.7), wrap.table)
    }

    @Test
    fun theWeightOfOneWrapIsInTheTableWhenThereIsAPortionColumn() {
        val wraps = search("jumbo-search-tortilla-wraps.json").associateBy { it.sku }

        assertEquals(29.0, wraps.getValue("779649ZK").table!!.portionGrams) // "per portie (29 g)"
        assertEquals(80.0, wraps.getValue("175412STK").table!!.portionGrams) // "80 g = 1 Wrap"
        assertEquals(6.2, wraps.getValue("779649ZK").table!!.fibre)
        assertEquals(282.0, wraps.getValue("779649ZK").table!!.kcal) // "kJ 1188 / kcal 282"
        assertEquals(299.0, wraps.getValue("175412STK").table!!.kcal)
    }

    @Test
    fun aTableWithOnlyPer100GramsHasNoPortionAndOneWithoutFibreLeavesItEmpty() {
        val wraps = search("jumbo-search-tortilla-wraps.json").associateBy { it.sku }

        val santaMaria = wraps.getValue("81319ZK").table!!
        assertEquals(297.0, santaMaria.kcal) // "1240 kJ/297 kcal" in one cell
        assertEquals(8.5, santaMaria.protein)
        assertNull(santaMaria.fibre)
        assertNull(santaMaria.portionGrams)
        assertEquals(8, wraps.getValue("81319ZK").pieces)
    }

    @Test
    fun aProductWithoutATableIsInTheAnswerWithNull() {
        val highProtein = search("jumbo-search-tortilla-wraps.json").single { it.sku == "660969ZK" }

        assertNull(highProtein.table)
        assertEquals("370 g", highProtein.packSize)
    }

    @Test
    fun aPromotionIsATagTextAndThePromoPriceStaysEmpty() {
        val hak = search("jumbo-search-tortilla-wraps.json").single { it.sku == "577152ZK" }
        val kwark = search("jumbo-search-magere-kwark.json").first()

        assertEquals(listOf("Gratis bezorging", "Bij 3 stuks"), hak.promotions)
        assertEquals(listOf("2 voor 3,49"), kwark.promotions)
        assertEquals(255, kwark.priceCents)
        val price = recording("jumbo-search-magere-kwark.json").jsonObject["data"]!!.jsonObject["searchProducts"]!!
            .jsonObject["products"]!!.jsonArray.first().jsonObject["price"]!!.jsonObject
        assertEquals(JsonNull, price["promoPrice"])
    }

    @Test
    fun theYoghurtsTablesReadWhateverColumnsTheyHave() {
        val yoghurts = search("jumbo-search-griekse-yoghurt.json").associateBy { it.sku }

        // an empty second column and a "%ADH" column beside the 100 g column
        val campina = yoghurts.getValue("428922BKR").table!!
        assertEquals(63.0, campina.kcal)
        assertEquals(6.4, campina.protein)
        assertEquals(150.0, campina.portionGrams)
        // one cell "414 kJ / 99 kcal", "per 100 g" in lower case
        assertEquals(99.0, yoghurts.getValue("736026CUP").table!!.kcal)
        assertEquals(9.3, yoghurts.getValue("736026CUP").table!!.protein)
        // "kJ 507" over "kcal 122"
        assertEquals(122.0, yoghurts.getValue("293850EM").table!!.kcal)
        assertEquals("4 x 150 g", yoghurts.getValue("561928PAK").packSize)
        assertEquals(199.0, yoghurts.getValue("561928PAK").table!!.kcal)
    }

    @Test
    fun aKwarkTableCanUseEnglishLabelsAndANullPackSize() {
        val optimel = search("jumbo-search-magere-kwark.json").first().also { assertNull(it.packSize) }

        // "Calories/Energy (…)" with "51.00 kcal / 217.00 kj", "Protein, Total; …"
        assertEquals(51.0, optimel.table!!.kcal)
        assertEquals(6.6, optimel.table!!.protein)
        assertEquals(4.1, optimel.table!!.carbs)
        assertNull(optimel.table!!.fibre)
    }

    @Test
    fun aDrinksTableIsPer100Millilitres() {
        val colas = search("jumbo-search-coca-cola.json")

        assertEquals("ml", colas.first().table!!.unit)
        assertEquals(42.0, colas.first().table!!.kcal) // "180kJ/" over "42kcal"
        assertEquals("6 x 1.5 L", colas.first().packSize)
        assertEquals(0.3, colas[1].table!!.kcal) // Zero: "0.3 kCal"
    }

    @Test
    fun theProductQueryGivesTheSameTableAsTheSearch() {
        val detail = recording("jumbo-graphql-product-81319ZK.json").jsonObject["data"]!!.jsonObject["product"]!!.jsonObject
        val fromSearch = search("jumbo-search-tortilla-wraps.json").single { it.sku == "81319ZK" }

        // the recorded query asked for no picture and no promotions
        assertEquals(fromSearch.copy(image = null), read(JsonObject(detail + ("promotions" to JsonArray(emptyList())))))
        assertEquals("7311310331276", detail.text("ean"))
    }
}
