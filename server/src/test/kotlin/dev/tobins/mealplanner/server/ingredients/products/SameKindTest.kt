package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.Store
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The rule that leaves products of another kind out of a store's list (issue 744, [sameKind]), on the stores' answers of
 * 18 December 2026 for nine words (`ah-search-shelves-*`, `jumbo-search-shelves-*` under `/products`, cut to the products
 * and their shelves) read by the stores' own readers, and on lists made up for the cases those answers do not hold.
 * Without a database: the rule is a function of the list.
 */
class SameKindTest {
    private val words = listOf("tortilla wraps", "wraps", "yoghurt", "skyr", "magere kwark", "kipfilet", "pindakaas", "havermout", "cola zero")

    private fun recording(name: String): String = RecordedSources.recording(name)!!

    private fun ah(word: String) = AhProductReader.listings(recording("ah-search-shelves-${word.replace(' ', '-')}.json"))

    private fun jumbo(word: String) = JumboProductReader.listings(recording("jumbo-search-shelves-${word.replace(' ', '-')}.json"))

    private fun kept(store: Store, word: String, listings: List<StoreListing>) = sameKind(store, word, listings, { it.name }, { it.shelf })

    /** The ids of [listings] the rule leaves out. */
    private fun leftOut(store: Store, word: String, listings: List<StoreListing>): Set<String> =
        listings.map { it.productId }.toSet() - kept(store, word, listings).map { it.productId }.toSet()

    private val salsa = "179008STK"
    private val mealKit = "626918DS"
    private val muesli = "708609DS"

    @Test
    fun onTheNineWordsOnlyJumbosSalsaMealKitAndMuesliAreLeftOut() {
        val jumboOut = mapOf("tortilla wraps" to setOf(salsa, mealKit), "havermout" to setOf(muesli))
        val jumboKept = mutableMapOf<String, Pair<Int, Int>>()
        for (word in words) {
            val ah = ah(word)
            assertEquals(emptySet(), leftOut(Store.AH, word, ah), "AH, $word")
            assertEquals(jumboOut[word].orEmpty(), leftOut(Store.JUMBO, word, jumbo(word)), "Jumbo, $word")
            jumboKept[word] = kept(Store.JUMBO, word, jumbo(word)).size to jumbo(word).size
        }
        assertEquals(22 to 24, jumboKept["tortilla wraps"])
        assertEquals(24 to 24, jumboKept["skyr"])
        assertEquals(24 to 25, jumboKept["havermout"])
        assertEquals(listOf(15, 17, 18, 18, 18, 15, 17, 15, 15), words.map { ah(it).size }, "AH's whole answers, sponsored products among them")
    }

    @Test
    fun underTortillaWrapsTheWrapsAndTortillasOfBothStoresStayInTheirOrder() {
        val jumbo = jumbo("tortilla wraps")
        assertEquals(jumbo.filter { it.productId !in setOf(salsa, mealKit) }, kept(Store.JUMBO, "tortilla wraps", jumbo))
        val ah = ah("tortilla wraps")
        assertEquals(15, kept(Store.AH, "tortilla wraps", ah).size)
        assertEquals(listOf("Pasta, rijst, wereldkeuken", "Taco, tortilla, wrap, burrito"), ah.first().shelf, "AH's main and sub category")
        assertEquals(14, ah.count { it.shelf == ah.first().shelf })
        // AH's vegetable wrap, alone on "Groentewraps", stays by its title and by its shelf's name, each on its own.
        val vegetableWrap = ah.single { it.shelf.last() == "Groentewraps" }
        fun out(changed: StoreListing) = leftOut(Store.AH, "tortilla wraps", ah.map { if (it == vegetableWrap) changed else it })
        val untitled = vegetableWrap.copy(name = "No Fairytales Paprika & chili wraps")
        assertEquals(emptySet(), out(untitled), "its shelf names wraps")
        assertEquals(setOf(vegetableWrap.productId), out(untitled.copy(shelf = listOf("Groente, aardappelen", "Groente"))))
        assertEquals(emptySet(), out(vegetableWrap.copy(shelf = listOf("Groente, aardappelen", "Groente"))), "its title holds both words")
    }

    @Test
    fun theSkyrsJumboFilesUnderKwarkStayAsTheirTitleHoldsTheWord() {
        val jumbo = jumbo("skyr")
        val underKwark = jumbo.filter { it.shelf.getOrNull(2) == "Kwark" }
        assertEquals(setOf("500809CUP", "578261CUP"), underKwark.map { it.productId }.toSet())
        assertEquals(emptySet(), leftOut(Store.JUMBO, "skyr", jumbo))
        val renamed = jumbo.map { if (it in underKwark) it.copy(name = it.name.replace("Skyr", "Kwark")) else it }
        assertEquals(setOf("500809CUP", "578261CUP"), leftOut(Store.JUMBO, "skyr", renamed), "without the word in the title")
    }

    @Test
    fun aListWithoutAShelfHoldingHalfOfItLosesNothing() {
        val ah = ah("yoghurt")
        assertEquals(7, ah.groupingBy { it.shelf }.eachCount().values.max(), "the largest of AH's seven yoghurt shelves holds 7 of 18")
        assertEquals(emptySet(), leftOut(Store.AH, "yoghurt", ah))
        val jumbo = jumbo("kipfilet")
        assertEquals(12, jumbo.groupingBy { it.shelf.take(3) }.eachCount().values.max(), "Jumbo's largest chicken shelf holds 12 of 25")
        assertEquals(emptySet(), leftOut(Store.JUMBO, "kipfilet", jumbo))
        assertEquals(1, jumbo.count { it.name.startsWith("Kips Vega") }, "the vegetarian slice stays")
    }

    @Test
    fun jumbosShelfIsItsPathToTheThirdLevelAndItsWholePathMayNameTheWord() {
        val cola = jumbo("cola zero")
        assertEquals(3, cola.map { it.shelf.last() }.distinct().size, "cans, bottles and small bottles at the fourth level")
        assertEquals(emptySet(), leftOut(Store.JUMBO, "cola zero", cola))
        val split = cola.map { if (it.shelf.last() == "Flesjes cola zero") it.copy(shelf = listOf("Frisdrank", "Overig", "Diversen", "Flesjes")) else it }
        assertEquals(2, split.count { it.shelf.first() == "Frisdrank" })
        assertEquals(emptySet(), leftOut(Store.JUMBO, "cola zero", split), "both titles hold cola and zero")
        val path = listOf("Root", "Aisle", "Shelf")
        val deep = List(10) { StoreListing("a$it", "Alpha $it", shelf = path + "X") } + List(2) { StoreListing("o$it", "Other $it", shelf = path + "Y") }
        assertEquals(emptySet(), leftOut(Store.JUMBO, "gamma", deep), "the fourth level is not counted at Jumbo")
        assertEquals(setOf("o0", "o1"), leftOut(Store.AH, "gamma", deep), "where every level counts it would be")
        val named = jumbo("tortilla wraps").map { if (it.productId == salsa) it.copy(shelf = it.shelf + "Wraps salsa") else it }
        assertEquals(setOf(mealKit), leftOut(Store.JUMBO, "tortilla wraps", named), "a fifth level naming the word keeps it")
    }

    @Test
    fun aProductWithoutAShelfStaysAndAListStoredWithoutShelvesLosesNothing() {
        val jumbo = jumbo("tortilla wraps")
        assertEquals(setOf(mealKit), leftOut(Store.JUMBO, "tortilla wraps", jumbo.map { if (it.productId == salsa) it.copy(shelf = emptyList()) else it }))
        assertEquals(emptySet(), leftOut(Store.JUMBO, "tortilla wraps", jumbo.map { it.copy(shelf = emptyList()) }))
    }

    /**
     * A list whose products have their shelves in part (another word fetched some of them again since): one left without
     * a shelf may be on the stray's shelf, and none of them may be on the large one, so a product is left out only when it
     * would be wherever they are.
     */
    @Test
    fun aListWithShelvesInPartLeavesOutOnlyWhatTheMissingShelvesCouldNotKeep() {
        val jumbo = jumbo("tortilla wraps")
        val wraps = jumbo.filter { it.productId !in setOf(salsa, mealKit) }.map { it.productId }
        fun without(ids: List<String>) = jumbo.map { if (it.productId in ids) it.copy(shelf = emptyList()) else it }
        assertEquals(setOf(salsa, mealKit), leftOut(Store.JUMBO, "tortilla wraps", without(wraps.take(1))), "a shelf of one, and one unknown, hold at most two")
        assertEquals(emptySet(), leftOut(Store.JUMBO, "tortilla wraps", without(wraps.take(2))), "two unknown could make either a shelf of three")
    }

    /** A product without a shelf counts in the list, so the large shelf must hold half of the whole list, not of the known part. */
    @Test
    fun aProductWithoutAShelfCountsInTheListOfWhichTheLargeShelfHoldsHalf() {
        fun product(id: String, shelf: String?) = StoreListing(id, "Product $id", shelf = listOfNotNull(shelf?.let { "Root" }, shelf))
        val list = List(3) { product("a$it", "A") } + List(2) { product("c$it", "C") } + product("stray", "B") + product("unknown", null)
        assertEquals(emptySet(), leftOut(Store.AH, "gamma", list), "3 of 7 is under half, though 3 of the 6 known is half")
        assertEquals(setOf("stray", "c0", "c1"), leftOut(Store.AH, "gamma", list.map { if (it.productId == "unknown") product("a3", "A") else it }))
    }

    @Test
    fun wordsAreComparedWithoutCaseOrAccentsAndWithoutAFinalSAndShortWordsDoNotCount() {
        val stray = StoreListing("1", "Santa Maria Chunky Salsa", shelf = listOf("Wereld", "Mexicaans", "Salsa"))
        val list = List(4) { StoreListing("w$it", "Tortilla $it", shelf = listOf("Wereld", "Mexicaans", "Wraps en taco's")) } + stray
        fun out(word: String, product: StoreListing = stray) = leftOut(Store.JUMBO, word, list.map { if (it.productId == "1") product else it })

        assertEquals(setOf("1"), out("tortilla wraps"))
        assertEquals(emptySet(), out("tortilla wraps", stray.copy(name = "Santa Maria TORTILLA Wrap Salsa")), "the title holds both, one without its s")
        assertEquals(emptySet(), out("salsa wrap"), "the shelf names salsa")
        assertEquals(emptySet(), out("salsa's"), "salsa, apart from 's")
        assertEquals(emptySet(), out("proteine", stray.copy(shelf = listOf("Wereld", "Mexicaans", "Proteïne"))), "the shelf names it with its accent")
        assertEquals(emptySet(), out("salsa", stray.copy(name = "Santa Maria Chunky SALSA", shelf = listOf("Wereld", "Mexicaans", "Sauzen"))), "the title holds it in capitals")
        assertEquals(setOf("1"), out("tortilla wraps xl"), "xl is not counted, so the salsa still lacks tortilla")
        assertEquals(emptySet(), out("xl"), "a search without a word of three letters loses nothing")
        assertEquals(emptySet(), out("ei"))
    }

    @Test
    fun aStraysShelfMustBeOutnumberedSoASmallListIsNotEmptied() {
        val two = listOf(StoreListing("a", "Alpha", shelf = listOf("A", "B", "C")), StoreListing("b", "Beta", shelf = listOf("A", "B", "D")))
        assertEquals(emptySet(), leftOut(Store.JUMBO, "gamma", two), "two shelves of one: neither is what the list is about")
        val four = two + two.map { it.copy(productId = it.productId + "2") }
        assertEquals(emptySet(), leftOut(Store.JUMBO, "gamma", four), "two shelves of two")
        val three = four.dropLast(1)
        assertEquals(setOf("b"), leftOut(Store.JUMBO, "gamma", three), "a shelf of one beside one of two, two thirds of the list")
    }

    @Test
    fun ahsSearchAndBarcodeRouteGiveTheShelfAndAProductWithoutBothCategoriesHasNone() {
        val scanned = AhProductReader.listing(Json.parseToJsonElement(recording("ah-gtin-7311310331276.json")))!!
        assertEquals(listOf("Pasta, rijst, wereldkeuken", "Taco, tortilla, wrap, burrito"), scanned.shelf)
        val search = recording("ah-search-shelves-tortilla-wraps.json")
        assertEquals(15, AhProductReader.listings(search).count { it.shelf.size == 2 })
        val withoutSub = search.replace(Regex(""", "subCategory": "[^"]*""""), "")
        assertEquals(15, AhProductReader.listings(withoutSub).count { it.shelf.isEmpty() })
    }

    private fun titled(word: String, listings: List<StoreListing>) = titleHoldsWord(word, listings) { it.name }.map { it.productId }

    private fun missing(word: String, listings: List<StoreListing>) = listings.map { it.productId } - titled(word, listings).toSet()

    /** Issue 750, on the stores' real answers: 16 of AH's 18 yoghurts hold the word; the other lists are under 4 of 5 or whole. */
    @Test
    fun underYoghurtAhsTwoProductsWithoutTheWordGoAndTheOtherRealListsStayWhole() {
        val yoghurt = ah("yoghurt")
        assertEquals(18, yoghurt.size)
        assertEquals(setOf("Arla Lactofree magere kwark 4-pack", "Melkunie Breaker zero perzik 4-pack"), yoghurt.filter { it.productId in missing("yoghurt", yoghurt) }.map { it.name }.toSet())
        assertEquals(16, titled("yoghurt", yoghurt).size)
        assertEquals(emptyList(), missing("wraps", jumbo("wraps")), "Jumbo's wraps: 7 of 24 titles hold it")
        assertEquals(24, jumbo("wraps").size)
        assertEquals(emptyList(), missing("skyr", ah("skyr")), "13 of 18")
        assertEquals(emptyList(), missing("havermout", jumbo("havermout")), "12 of 25")
        assertEquals(emptyList(), missing("kipfilet", jumbo("kipfilet")), "19 of 25")
    }

    @Test
    fun aSearchOfTwoWordsIsNotTouchedAndAShortWordDoesNotCount() {
        val yoghurt = ah("yoghurt")
        assertEquals(emptyList(), missing("yoghurt kwark", yoghurt))
        assertEquals(emptyList(), missing("ab", yoghurt), "no word of three letters")
        assertEquals(2, missing("yoghurt a", yoghurt).size, "\"yoghurt a\" is the one word \"yoghurt\"")
    }

    @Test
    fun theTitleIsReadWithoutCaseAndAccentsAndWithoutAFinalSAndTheLimitIsFourOfFive() {
        fun list(vararg titles: String) = titles.mapIndexed { i, t -> StoreListing("p$i", t) }
        val four = arrayOf("FRAICHE pot", "Crème fraîches", "Fraiche", "Fraîche light")
        assertEquals(listOf("p4"), missing("fraîche", list(*four, "Sour cream")))
        assertEquals(listOf("p4"), missing("fraiches", list(*four, "Sour cream")), "the search's own s is optional too")
        assertEquals(emptyList(), missing("fraîche", list(*four.take(3).toTypedArray(), "Sour cream", "Quark")), "3 of 5 is under the limit")
        assertEquals(emptyList(), missing("fraîche", list()))
    }

    /** Issue 776: the reading of names the app is told of. */
    @Test
    fun aNameHoldsEveryWordInTheReadingOfTheOtherRules() {
        assertEquals(true, namesEvery("entrecote", "Runderentrecote"))
        assertEquals(false, namesEvery("entrecote", "Kogelbiefstuk"))
        assertEquals(true, namesEvery("Proteine wraps", "Protéïne wrap"), "no accents, a final s may be missing")
        assertEquals(false, namesEvery("tortilla wraps", "Jumbo Tortilla's"), "one of the two words only")
        assertEquals(true, namesEvery("kip a", "Kipfilet"), "a word under three letters is not counted")
    }
}
