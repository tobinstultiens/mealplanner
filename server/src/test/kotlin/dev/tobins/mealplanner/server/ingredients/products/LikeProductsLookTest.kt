package dev.tobins.mealplanner.server.ingredients.products

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Issue 702, the look at scanning a product and finding ones like it (`docs/data-sources.md`, "Scanning a product and
 * finding ones like it"): the recorded answers of 17 December 2026 under `/products` (`jumbo-ean-*`, `jumbo-like-*`,
 * `jumbo-shelf-*`, `ah-gtin-*`, `ah-like-*`, `ah-shelf-*`) and the table of that section, checked against them. [likeWord]
 * is the recommended rule for the search word; the server issue that follows moves it to main.
 */
class LikeProductsLookTest {
    /** One list of products judged by hand: of the first [of] (at most 15), the ones in [notLike] are not the same kind. */
    private class Judged(val fixture: String, val notLike: Set<String> = emptySet(), val like: Int, val of: Int = 15)

    /** A scanned product (Jumbo's id, its title and brand are in a recorded Jumbo list), the word the rule makes of it, and its lists. */
    private class Row(val kind: String, val jumboId: String, val word: String, val jumboWord: Judged, val ahWord: Judged, val ahShelf: Judged, val jumboShelf: Judged? = null)

    private val rows = listOf(
        Row(
            "wrap", "81319ZK", "tortilla wraps",
            jumboWord = Judged("jumbo-like-tortilla-wraps.json", setOf("179008STK", "626918DS"), like = 13),
            ahWord = Judged("ah-like-tortilla-wraps.json", like = 15),
            ahShelf = Judged("ah-shelf-1618.json", setOf("417521", "140638"), like = 13),
            jumboShelf = Judged("jumbo-shelf-wraps-en-tacos.json", like = 15),
        ),
        Row(
            "Greek yoghurt", "428922BKR", "griekse yoghurt",
            jumboWord = Judged("jumbo-like-griekse-yoghurt.json", like = 15),
            ahWord = Judged("ah-like-griekse-yoghurt.json", like = 15),
            ahShelf = Judged("ah-shelf-9909.json", like = 15),
        ),
        Row(
            "cola zero", "712419PAK", "zero sugar",
            jumboWord = Judged("jumbo-like-zero-sugar.json", colaZeroNotLike(), like = 4),
            ahWord = Judged("ah-like-zero-sugar.json", ahZeroSugarNotLike(), like = 2),
            ahShelf = Judged("ah-shelf-8788.json", like = 15),
        ),
        Row(
            "bread", "779538STK", "waldkorn volkoren brood",
            jumboWord = Judged("jumbo-like-waldkorn-volkoren-brood.json", setOf("779533STK", "779506STK"), like = 13),
            ahWord = Judged("ah-like-waldkorn-volkoren-brood.json", like = 15),
            ahShelf = Judged("ah-shelf-20208.json", like = 13, of = 13),
        ),
        Row(
            "peanut butter", "216438STK", "pindakaas",
            jumboWord = Judged("jumbo-like-pindakaas.json", like = 15),
            ahWord = Judged("ah-like-pindakaas.json", like = 15),
            ahShelf = Judged("ah-shelf-19868.json", like = 15),
        ),
        Row(
            "cheese", "729241ZK", "jong belegen kaas",
            jumboWord = Judged("jumbo-like-jong-belegen-kaas.json", like = 15),
            ahWord = Judged("ah-like-jong-belegen-kaas.json", like = 15),
            ahShelf = Judged("ah-shelf-1926.json", like = 15),
        ),
        Row(
            "breakfast cereal", "187774DS", "havermout",
            jumboWord = Judged("jumbo-like-havermout.json", setOf("708609DS", "148497DS"), like = 13),
            ahWord = Judged("ah-like-havermout.json", ahHavermoutNotLike(), like = 6),
            ahShelf = Judged("ah-shelf-18226.json", like = 15),
        ),
    )

    @Test
    fun `the rule makes the word of the table from each scanned product's name`() {
        for (row in rows) {
            val (title, brand) = jumboProduct(row.jumboId, row.jumboWord.fixture)
            assertEquals(row.word, likeWord(title, brand), "$title ($brand)")
            assertEquals("jumbo-like-${row.word.replace(' ', '-')}.json", row.jumboWord.fixture)
            assertEquals("ah-like-${row.word.replace(' ', '-')}.json", row.ahWord.fixture)
        }
    }

    @Test
    fun `the rule drops brand, pack size, counts and size words and keeps the words that say what it is`() {
        assertEquals("tortilla wraps", likeWord("Santa Maria Tortilla Wraps Medium 8 Stuks 320 g", "Santa Maria"))
        assertEquals("griekse yoghurt", likeWord("Campina Griekse Stijl Yoghurt 2% Vet 1 kg", "Campina"))
        assertEquals("jong belegen kaas", likeWord("Beemster Jong Belegen Kaas 6 Plakken 0,150 kg", "Beemster"))
        assertEquals("tortilla wraps", likeWord("Santa Maria Tortilla wraps original 8x medium", "Santa Maria"), "AH writes the count as 8x")
        assertEquals("yoghurt griekse", likeWord("Campina Yoghurt Griekse stijl 2% 2-pack", "Campina"), "AH puts the words in another order")
        assertEquals("pindakaas", likeWord("Calvé Pindakaas Regular 350 g", "Calvé"))
        assertEquals("havermout", likeWord("Quaker Havermout 600 gr", "Quaker"))
        assertEquals("coca-cola", likeWord("Coca-Cola 1,5 L", "Coca-Cola"), "the brand stays when nothing else is left")
    }

    @Test
    fun `the hand-judged counts of the table hold on the recorded lists`() {
        for (row in rows) {
            for (judged in listOfNotNull(row.jumboWord, row.ahWord, row.ahShelf, row.jumboShelf)) {
                val ids = firstIds(judged.fixture)
                assertEquals(judged.of, ids.size, judged.fixture)
                assertTrue(ids.containsAll(judged.notLike), "${judged.fixture}: a product judged is not among the first ${judged.of}")
                assertEquals(judged.like, ids.size - judged.notLike.size, "${row.kind}: ${judged.fixture}")
            }
        }
    }

    @Test
    fun `Jumbo answers a barcode as a search word with exactly that product, filed under one of its top groups`() {
        for ((ean, group) in mapOf("8726900010537" to "Wereldkeukens, kruiden, pasta en rijst", "8712800100775" to "Zuivel, boter en eieren")) {
            val search = jumboSearch("jumbo-ean-$ean.json")
            assertEquals(1, search["count"]!!.jsonPrimitive.content.toInt())
            assertEquals(ean, search["products"]!!.jsonArray.single().jsonObject["ean"]!!.jsonPrimitive.content)
            assertEquals(listOf(group), facetNames(search, "category"))
        }
    }

    @Test
    fun `a barcode in Jumbo's answer gives no deeper category, only the shelves can be walked down`() {
        val inGroup = jumboSearch("jumbo-ean-8726900010537-in-category.json")
        assertEquals(emptyList(), inGroup["categoryTiles"]!!.jsonArray.toList())
        val tiles = listOf("jumbo-shelf-wereldkeukens.json", "jumbo-shelf-mexicaanse-keuken.json", "jumbo-shelf-wraps-en-tacos.json")
            .map { names(jumboSearch(it)["categoryTiles"]!!.jsonArray) }
        assertTrue("Mexicaanse keuken" in tiles[0])
        assertTrue("Wraps en taco's" in tiles[1])
        assertEquals(listOf("Wraps", "Taco's"), tiles[2])
    }

    @Test
    fun `AH's barcode route names the shelf of a product and the word's filter has that shelf's id`() {
        val scanned = mapOf(
            "7311310331276" to Triple("Pasta, rijst, wereldkeuken", "Taco, tortilla, wrap, burrito", "tortilla-wraps"),
            "8712800100775" to Triple("Zuivel, eieren", "Griekse yoghurt", "griekse-yoghurt"),
            "5000112646719" to Triple("Frisdrank, sappen, water", "Cola zero, suikervrij, light", "zero-sugar"),
        )
        for ((barcode, expected) in scanned) {
            val product = json(recording("ah-gtin-$barcode.json")).jsonObject
            assertEquals(expected.first, product["mainCategory"]!!.jsonPrimitive.content)
            assertEquals(expected.second, product["subCategory"]!!.jsonPrimitive.content)
            val shelf = ahTaxonomy("ah-like-${expected.third}.json").single { it.label == expected.second }
            assertNotNull(recording("ah-shelf-${shelf.id}.json"), "the shelf ${shelf.id} of ${expected.second} is recorded")
        }
    }

    @Test
    fun `narrowing AH's search to a shelf with its id keeps the search's count and costs one call like any search`() {
        val word = json(recording("ah-like-tortilla-wraps.json")).jsonObject
        val narrowed = json(recording("ah-like-tortilla-wraps-in-shelf-1618.json")).jsonObject
        val shelfCount = ahTaxonomy("ah-like-tortilla-wraps.json").single { it.id == "1618" }.count
        assertEquals(shelfCount, narrowed["page"]!!.jsonObject["totalElements"]!!.jsonPrimitive.content.toInt())
        assertTrue(narrowed["page"]!!.jsonObject["totalElements"]!!.jsonPrimitive.content.toInt() < word["page"]!!.jsonObject["totalElements"]!!.jsonPrimitive.content.toInt())
        assertEquals(setOf("Taco, tortilla, wrap, burrito"), narrowed["products"]!!.jsonArray.map { it.jsonObject["subCategory"]!!.jsonPrimitive.content }.toSet())
    }

    @Test
    fun `a brand that is the kind of product finds only its own products`() {
        val titles = jumboSearch("jumbo-like-coca-cola.json")["products"]!!.jsonArray
        assertEquals(setOf("Coca-Cola"), titles.map { it.jsonObject["brand"]!!.jsonPrimitive.content }.toSet())
    }

    private fun colaZeroNotLike(): Set<String> =
        firstIds("jumbo-like-zero-sugar.json").toSet() - setOf("712419PAK", "740281PAK", "533214PAK", "543426BLK")

    private fun ahZeroSugarNotLike(): Set<String> = firstIds("ah-like-zero-sugar.json").toSet() - setOf("573408", "572502")

    /** Trek's bars and Melkunie's porridge drink are not oats. */
    private fun ahHavermoutNotLike(): Set<String> = firstIds("ah-like-havermout.json").filter { it.startsWith("6079") || it == "609692" }.toSet()

    private class Option(val id: String, val label: String, val count: Int)

    private fun ahTaxonomy(fixture: String): List<Option> =
        json(recording(fixture)).jsonObject["filters"]!!.jsonArray.map { it.jsonObject }.single { it["id"]!!.jsonPrimitive.content == "taxonomy" }["options"]!!.jsonArray.map {
            Option(it.jsonObject["id"]!!.jsonPrimitive.content, it.jsonObject["label"]!!.jsonPrimitive.content, it.jsonObject["count"]!!.jsonPrimitive.content.toInt())
        }

    private fun jumboSearch(fixture: String): JsonObject = json(recording(fixture)).jsonObject["data"]!!.jsonObject["searchProducts"]!!.jsonObject

    private fun facetNames(search: JsonObject, key: String): List<String> =
        search["facets"]!!.jsonArray.map { it.jsonObject }.single { it["key"]!!.jsonPrimitive.content == key }["values"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }

    private fun names(tiles: JsonArray): List<String> = tiles.map { it.jsonObject["name"]!!.jsonPrimitive.content }

    /** The ids of the first fifteen products of a recorded list, Jumbo's (`data.searchProducts`) or AH's (`products`). */
    private fun firstIds(fixture: String): List<String> {
        val root = json(recording(fixture)).jsonObject
        val jumbo = root["data"]?.jsonObject?.get("searchProducts")?.jsonObject?.get("products")?.jsonArray
        return if (jumbo != null) jumbo.take(15).map { it.jsonObject["id"]!!.jsonPrimitive.content }
        else root["products"]!!.jsonArray.take(15).map { it.jsonObject["webshopId"]!!.jsonPrimitive.content }
    }

    private fun jumboProduct(id: String, fixture: String): Pair<String, String> {
        val product = jumboSearch(fixture)["products"]!!.jsonArray.map { it.jsonObject }.single { it["id"]!!.jsonPrimitive.content == id }
        return product["title"]!!.jsonPrimitive.content to product["brand"]!!.jsonPrimitive.content
    }

    private fun recording(name: String): String = assertNotNull(RecordedSources.recording(name), "no recording $name")

    private fun json(text: String) = Json.parseToJsonElement(text)
}

/**
 * The words of a scanned product's name that say what it is, as the search word for "products like it": in lower case, the
 * brand at the start dropped (it is kept when nothing else is left), pack sizes (`320 g`, `0,150 kg`, `6 x 1,5 L`), counts
 * (`8 Stuks`, `6 Plakken`), fat and age figures (`2%`, `48+`) and the words that only size or dress a pack (`medium`,
 * `large`, `original`, `stijl`, `vet`, ...) dropped, the first three words that remain.
 */
internal fun likeWord(title: String, brand: String): String {
    val text = title.lowercase().replace(" - ", " ")
        .replace(PACK, " ").replace(FIGURE, " ").replace(".", " ")
    val withoutBrand = text.trim().removePrefix(brand.lowercase()).trim()
    val words = (withoutBrand.ifEmpty { text }).split(Regex("""\s+""")).filter { it.isNotEmpty() && it !in FILLER }
    return words.take(3).joinToString(" ")
}

private val PACK = Regex("""\d+(?:[.,]\d+)?(?:\s*x\s*\d+(?:[.,]\d+)?)?\s*(?:g|gr|gram|kg|ml|cl|l|liter|stuks|stuk|st|plakken|x|-?\s*p(?:ack|ck|k))\b""")
private val FIGURE = Regex("""\d+(?:[.,]\d+)?\s*[%+]""")
private val FILLER = setOf("mini", "medium", "large", "xl", "original", "regular", "stijl", "vet", "heel", "half", "voordeelverpakking", "ca")
