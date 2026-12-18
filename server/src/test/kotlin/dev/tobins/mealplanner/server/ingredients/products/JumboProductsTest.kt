package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.nutrition.Salt
import dev.tobins.mealplanner.server.prices.offers.StoreTurn
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What Jumbo's products hold and how [JumboProductReader] reads them (issue 679; "Jumbo: search and product data" in
 * `docs/data-sources.md`), on the answers recorded on 17 December 2026 under `/products`: every form the nutrition
 * table was found in. No test asks Jumbo.
 */
class JumboProductsTest {
    private fun recording(name: String): String = RecordedSources.recording(name)!!

    private fun search(word: String): Map<String, StoreListing> =
        JumboProductReader.listings(recording("jumbo-search-$word.json")).associateBy { it.productId }

    private fun StoreListing.values() = values!!

    @Test
    fun aWrapOfTheSearchHoldsItsPackPriceBarcodePictureAndValuesPer100Grams() {
        val wrap = search("tortilla-wraps").getValue("778049ZK")

        assertEquals("Jumbo Large Tortilla Naturel 12 Stuks", wrap.name)
        assertEquals("Jumbo", wrap.brand)
        assertEquals("740 g", wrap.packSize)
        assertEquals(1.79, wrap.priceEur)
        assertEquals("8726900010537", wrap.ean)
        assertNotNull(wrap.imageUrl)
        assertTrue(wrap.imageUrl!!.startsWith("https://www.jumbo.com/dam-images/"))
        assertNull(wrap.promotion)
        assertEquals(FoodBasis.PER_100_G, wrap.values().basis)
        assertEquals(Nutrition(294.0, 9.1, 5.0, 1.1, 52.0, 1.5, 2.4, Salt.sodiumMg(0.61)), wrap.values().per100)
    }

    @Test
    fun energyInTwoRowsIsReadInEitherOrderOfItsUnits() {
        val wraps = search("tortilla-wraps")
        val yoghurts = search("griekse-yoghurt")
        val colas = search("coca-cola")

        // kJ over kcal, a second column of a portion beside the first
        assertEquals(294.0, wraps.getValue("778049ZK").values().per100.kcal)
        assertEquals(299.0, wraps.getValue("175412STK").values().per100.kcal)
        // an empty column before the one per 100 g, and a "%ADH" column after it
        assertEquals(63.0, yoghurts.getValue("428922BKR").values().per100.kcal)
        assertEquals(199.0, yoghurts.getValue("561928PAK").values().per100.kcal)
        // "kJ 507" over "kcal 122": the unit before its number
        assertEquals(122.0, yoghurts.getValue("293850EM").values().per100.kcal)
        // "180kJ/" over "42kcal"; "0.3 kCal"
        assertEquals(42.0, colas.getValue("712417PAK").values().per100.kcal)
        assertEquals(0.3, colas.getValue("712419PAK").values().per100.kcal)
    }

    @Test
    fun energyInOneCellIsReadInEitherOrderOfItsUnits() {
        val wraps = search("tortilla-wraps")

        assertEquals(297.0, wraps.getValue("81319ZK").values().per100.kcal) // "1240 kJ/297 kcal"
        assertEquals(99.0, search("griekse-yoghurt").getValue("736026CUP").values().per100.kcal) // "414 kJ / 99 kcal"
        assertEquals(282.0, wraps.getValue("779649ZK").values().per100.kcal) // "kJ 1188 / kcal 282": kcal after its label, in one row
        assertEquals(85.0, wraps.getValue("577152ZK").values().per100.kcal) // "356 kJ/85 kcal"
        assertEquals(51.0, search("magere-kwark").getValue("712760PAK").values().per100.kcal) // "51.00 kcal / 217.00 kj": kcal first
    }

    @Test
    fun energyInKilojoulesOnlyGivesNoKcal() {
        val edited = recording("jumbo-search-tortilla-wraps.json").replace("294.0 kCal", "1.0 kJ")

        assertNull(JumboProductReader.listings(edited).single { it.productId == "778049ZK" }.values().per100.kcal)
    }

    @Test
    fun englishRowNamesAreReadAsTheDutchOnes() {
        val optimel = search("magere-kwark").getValue("712760PAK").values()

        // "Calories/Energy (…)", "Fat, Total (…)", "Fat, Saturated (…)", "Carbohydrate, Available", "Sugars, Tot, …",
        // "Protein, Total; …", "Salt Equivalent"
        assertEquals(FoodBasis.PER_100_G, optimel.basis)
        assertEquals(Nutrition(51.0, 6.6, 0.0, 0.0, 4.1, 3.8, null, Salt.sodiumMg(0.12)), optimel.per100)
    }

    @Test
    fun dutchRowNamesWithTrailingSpacesColonsCaseAndFootnoteMarksAreRead() {
        val wraps = search("tortilla-wraps")

        // "Energie ", "Vetten ", " waarvan verzadigde vetzuren" with leading space
        assertEquals(Nutrition(297.0, 8.5, 5.0, 1.0, 53.0, 1.5, null, Salt.sodiumMg(1.4)), wraps.getValue("81319ZK").values().per100)
        // lower case "eiwitten", "vezels"
        assertEquals(7.1, wraps.getValue("175412STK").values().per100.proteinG)
        assertEquals(9.3, wraps.getValue("175412STK").values().per100.fibreG)
        // "Energie:" and "Per: 100ml"; "waarvan suikers*" and "Zout**" have their footnote marks
        assertEquals(10.6, search("coca-cola").getValue("712417PAK").values().per100.carbsG)
        assertEquals(1.7, wraps.getValue("577152ZK").values().per100.fatG)
        assertEquals(Salt.sodiumMg(0.13), search("griekse-yoghurt").getValue("293850EM").values().per100.sodiumMg)
    }

    @Test
    fun thePer100ColumnIsFoundWhereverItStands() {
        val yoghurts = search("griekse-yoghurt")

        // the first column after the label
        assertEquals(FoodBasis.PER_100_G, yoghurts.getValue("736026CUP").values().basis)
        assertEquals(6.4, yoghurts.getValue("428922BKR").values().per100.proteinG) // after an empty column
        assertEquals(9.3, yoghurts.getValue("736026CUP").values().per100.proteinG)
    }

    @Test
    fun aPortionColumnBeforeThePer100ColumnLeavesTheValuesOfThePer100Column() {
        val table = """{"columns":["Voedingswaarden","Per 40 g","Per 100 g"],"rows":[["Energie","500 kJ","1250 kJ"],["","119 kcal","298 kcal"],["Eiwitten","3.6 g","9.0 g"],["Vezels","1.0 g","2.5 g"]]}"""

        val listing = JumboProductReader.listing(Json.parseToJsonElement("""{"id":"X1","title":"Tortilla 8 Stuks","subtitle":"320 g","nutritionsTable":$table}""").jsonObject)!!

        assertEquals(Nutrition(298.0, 9.0, null, null, null, null, 2.5, null), listing.values().per100)
        assertEquals(PackSize(grams = 40.0), listing.values().pieces.piece, "the portion column before it is the piece's weight too")
    }

    @Test
    fun aTableWithoutAFibreRowLeavesFibreUnknownAndNotZero() {
        val wraps = search("tortilla-wraps")
        val yoghurts = search("griekse-yoghurt")
        val without = listOf(
            wraps.getValue("81319ZK"), search("magere-kwark").getValue("712760PAK"),
            yoghurts.getValue("428922BKR"), yoghurts.getValue("736026CUP"),
            search("coca-cola").getValue("712417PAK"), search("coca-cola").getValue("712419PAK"),
        )
        val with = listOf(wraps.getValue("778049ZK"), wraps.getValue("779649ZK"), wraps.getValue("175412STK"), wraps.getValue("577152ZK"), yoghurts.getValue("561928PAK"), yoghurts.getValue("293850EM"), search("magere-kwark").getValue("716153POT"))

        assertTrue(without.all { it.values().per100.fibreG == null && it.values().per100.kcal != null }, "the six with a table and no fibre row")
        assertTrue(with.all { it.values().per100.fibreG != null }, "the seven with a Vezels row")
        assertEquals(6.2, wraps.getValue("779649ZK").values().per100.fibreG)
    }

    @Test
    fun aProductWithoutATableIsListedWithoutValuesButWithItsPack() {
        val highProtein = search("tortilla-wraps").getValue("660969ZK")

        assertEquals("370 g", highProtein.packSize)
        assertEquals(ProductValues(null, ProductValues.NONE.per100, Pieces(PackSize(grams = 370.0), 6, PackSize(grams = 370.0 / 6))), highProtein.values)
    }

    @Test
    fun aTableWithoutAPer100ColumnGivesNoValues() {
        val edited = recording("jumbo-search-tortilla-wraps.json").replace("\"Per 100 g\"", "\"Per portie\"")

        val wrap = JumboProductReader.listings(edited).single { it.productId == "778049ZK" }

        assertNull(wrap.values().basis)
        assertEquals(ProductValues.NONE.per100, wrap.values().per100)
    }

    @Test
    fun aDrinksTableIsPer100Millilitres() {
        val cola = search("coca-cola").getValue("712417PAK")

        assertEquals(FoodBasis.PER_100_ML, cola.values().basis)
        assertEquals(PackSize(ml = 9000.0), cola.values().pieces.pack) // "6 x 1.5 L"
        assertEquals(6, cola.values().pieces.count)
        assertEquals(PackSize(ml = 1500.0), cola.values().pieces.piece)
        assertEquals(FoodBasis.PER_100_ML, search("coca-cola").getValue("712419PAK").values().basis) // "Per 100 ml", an empty column before it
    }

    @Test
    fun aPieceWeighsWhatThePortionColumnSaysWhenThePackAndTheTitleAgree() {
        val wraps = search("tortilla-wraps")

        // "Per 61.7 g": the label's figure, where 740 g over the 12 of the title gives 61.67 g
        assertEquals(Pieces(PackSize(grams = 740.0), 12, PackSize(grams = 61.7)), wraps.getValue("778049ZK").values().pieces)
        assertEquals(PackSize(grams = 29.0), wraps.getValue("779649ZK").values().pieces.piece) // "per portie (29 g)", 232 g over 8
        assertEquals(Pieces(PackSize(grams = 160.0), 2, PackSize(grams = 80.0)), wraps.getValue("175412STK").values().pieces) // "80 g = 1 Wrap"
    }

    @Test
    fun aPieceWeighsThePackOverItsCountWhenThereIsNoPortionOrItIsNotOnePiece() {
        val wraps = search("tortilla-wraps")

        // no portion column: 320 g over the 8 of "8 Stuk"
        assertEquals(Pieces(PackSize(grams = 320.0), 8, PackSize(grams = 40.0)), wraps.getValue("81319ZK").values().pieces)
        // a portion of two wraps ("per portie (58 g)" on 232 g over 8) is a serving, not a piece: the share wins
        val servings = recording("jumbo-search-tortilla-wraps.json").replace("per portie (29 g)", "per portie (58 g)")
        assertEquals(PackSize(grams = 29.0), JumboProductReader.listings(servings).single { it.productId == "779649ZK" }.values().pieces.piece)
    }

    @Test
    fun aPortionWithoutACountOrAPackMakesNoPiece() {
        val yoghurt = search("griekse-yoghurt").getValue("428922BKR").values() // "Per 150 g", 1 kg, no count in the title

        assertEquals(Pieces(PackSize(grams = 1000.0)), yoghurt.pieces)
        // a multi-pack counts its items: 4 x 150 g
        assertEquals(Pieces(PackSize(grams = 600.0), 4, PackSize(grams = 150.0)), search("griekse-yoghurt").getValue("561928PAK").values().pieces)
    }

    @Test
    fun aPromotionIsTheTextOfItsTagsAndThePriceStaysTheRegularOne() {
        val hak = search("tortilla-wraps").getValue("577152ZK")
        val kwark = search("magere-kwark").getValue("712760PAK")

        assertEquals("Gratis bezorging · Bij 3 stuks", hak.promotion)
        assertEquals("2 voor 3,49", kwark.promotion)
        assertEquals(2.55, kwark.priceEur)
        assertNull(search("tortilla-wraps").getValue("81319ZK").promotion)
    }

    @Test
    fun aMissingPackSizeOrPriceOrBarcodeIsNullAndABarcodeThatIsNoNumberIsDropped() {
        val optimel = search("magere-kwark").getValue("712760PAK")
        assertNull(optimel.packSize)
        assertNull(optimel.values().pieces.pack)

        val odd = JumboProductReader.listing(Json.parseToJsonElement("""{"id":"X","title":"Wrap","ean":"12a","price":null}""").jsonObject)!!
        assertNull(odd.ean)
        assertNull(odd.priceEur)
        assertNull(JumboProductReader.listing(Json.parseToJsonElement("""{"id":"X"}""").jsonObject))
    }

    @Test
    fun aPictureOutsideJumbosPlaceIsNotKept() {
        val edited = recording("jumbo-search-tortilla-wraps.json").replace("https://www.jumbo.com/dam-images/", "https://evil.example/dam-images/")

        assertTrue(JumboProductReader.listings(edited).all { it.imageUrl == null })
    }

    @Test
    fun theProductQueryGivesTheSameListingAsTheSearch() {
        val detail = Json.parseToJsonElement(recording("jumbo-graphql-product-81319ZK.json")).jsonObject["data"]!!.jsonObject["product"]!!.jsonObject

        // the recorded query asked for no picture and no promotions
        assertEquals(search("tortilla-wraps").getValue("81319ZK").copy(imageUrl = null), JumboProductReader.listing(detail))
        assertEquals("7311310331276", JumboProductReader.listing(detail)!!.ean)
    }

    /** Issue 744: the shelf is the path of `categories`, root first; an answer without it is read as before, with none. */
    @Test
    fun aProductsShelfIsItsCategoryPathAndAnAnswerWithoutItGivesNone() {
        val salsa = JumboProductReader.listings(recording("jumbo-search-shelves-tortilla-wraps.json")).single { it.productId == "179008STK" }
        assertEquals(listOf("Wereldkeukens, kruiden, pasta en rijst", "Mexicaanse keuken", "Salsa, sauzen en pepers", "Salsa en sauzen"), salsa.shelf)

        val without = recording("jumbo-search-tortilla-wraps.json")
        assertTrue("categories" !in without, "recorded on 17 December 2026, before the field was asked")
        assertEquals(6, JumboProductReader.listings(without).count { it.shelf.isEmpty() })
        val withNull = without.replace("\"title\":", "\"categories\": null, \"title\":")
        assertEquals(6, JumboProductReader.listings(withNull).count { it.shelf.isEmpty() })
        val unnamed = without.replace("\"title\":", "\"categories\": [{\"name\": \"Wereldkeukens\"}, {\"name\": null}], \"title\":")
        assertEquals(6, JumboProductReader.listings(unnamed).count { it.shelf.isEmpty() }, "a level without a name gives no shelf at all")
        assertTrue("categories { name }" in JumboProducts.SEARCH_QUERY)
    }

    @Test
    fun anAnswerThatIsNoSearchWithDataIsNotUnderstood() {
        for (body in listOf(
            """{"errors":[{"message":"No client headers provided"}]}""",
            """{"data":null}""",
            """{"data":{"searchProducts":null}}""",
            """{"data":{"searchProducts":{"start":0}}}""",
            "<html>",
        )) {
            assertFailsWith<Exception>(body) { JumboProductReader.listings(body) }
        }
        assertEquals(emptyList(), JumboProductReader.listings("""{"data":{"searchProducts":{"products":[]}}}"""))
    }

    @Test
    fun theCallSendsTheWordAndTheSiteHeadersAndNothingElse() = runBlocking {
        val recorded = RecordedSources()

        val listed = recorded.jumbo.list("tortilla wraps")

        assertEquals(6, listed.size)
        assertEquals(listOf("www.jumbo.com /api/graphql"), recorded.requests)
        val (headers, body) = recorded.jumboRequests.single()
        assertEquals("JUMBO_WEB", headers["apollographql-client-name"])
        assertEquals(JumboProducts.CLIENT_VERSION, headers["apollographql-client-version"])
        val names = headers.names().map { it.lowercase() }.toSet()
        assertTrue(names.all { it in setOf("content-type", "user-agent", "apollographql-client-name", "apollographql-client-version", "accept", "content-length") }, "no account, no contact: $names")
        assertTrue(headers["User-Agent"]!!.startsWith("Mozilla/5.0"))
        assertTrue("jumbo" !in headers["User-Agent"]!!.lowercase() && "mealplanner" !in body.lowercase())
        val sent = Json.parseToJsonElement(body).jsonObject
        assertEquals(setOf("operationName", "query", "variables"), sent.keys)
        assertEquals("""{"input":{"searchType":"keyword","searchTerms":"tortilla wraps","offSet":0}}""", sent.getValue("variables").toString(), "the first page only")
    }

    @Test
    fun anAnswerThatIsNotA200WithDataIsDidNotAnswer() = runBlocking {
        val recorded = RecordedSources()
        recorded.jumboStatus = HttpStatusCode.TooManyRequests
        assertFailsWith<IllegalStateException> { recorded.jumbo.list("tortilla wraps") }
        recorded.jumboStatus = HttpStatusCode.NoContent
        assertFailsWith<IllegalStateException> { recorded.jumbo.list("tortilla wraps") }
        recorded.jumboStatus = null
        recorded.jumboEdit = { """{"errors":[{"message":"No client headers provided"}]}""" }
        assertFailsWith<IllegalStateException> { recorded.jumbo.list("tortilla wraps") }
    }

    @Test
    fun jumboIsAskedWithAPauseOfAtLeastASecondAfterEachCall() {
        assertTrue(JumboProducts.PAUSE >= java.time.Duration.ofSeconds(1))
        assertEquals(JumboProducts.PAUSE, JumboProducts(io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine { error("not asked") })).pause)
    }

    /**
     * Jumbo's one turn (issue 687) holds whoever asks: a comparison's search and a background run's (as the fetch ahead
     * of issue 690 will make) never overlap, and the second starts a second after the first ended. On the test's clock.
     */
    @Test
    fun jumbosCallsWaitTheirTurnWhoeverAsks() = runTest {
        val calls = mutableListOf<Pair<Long, Long>>()
        val config = MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler {
                val start = currentTime
                delay(300)
                calls += start to currentTime
                respond(recording("jumbo-search-tortilla-wraps.json"), headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val jumbo = JumboProducts(HttpClient(MockEngine(config)), clock = testScheduler.timeSource)

        val run = launch(StoreTurn.Background) { jumbo.list("tortilla wraps") }
        val person = async { jumbo.list("tortilla wraps") }
        run.join()

        assertTrue(person.await().isNotEmpty())
        assertEquals(listOf(0L to 300L, 1_300L to 1_600L), calls.sortedBy { it.first })
    }
}
