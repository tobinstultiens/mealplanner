package dev.tobins.mealplanner.app.ingredients

import androidx.compose.ui.platform.UriHandler
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.PackSize
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.ProductVerdictInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StoreSearch
import dev.tobins.mealplanner.app.FakeBackend

/*
 * The comparison's part of [FakeBackend] (issue 680): the products of both stores for any word, made up as the design's are,
 * with one product without values, one without the weight of a piece, one without its fibre, one with a long Dutch name, a salsa with very few calories and one on offer with a long promotion text.
 */

private fun values(kcal: Double, protein: Double, fibre: Double?, carbs: Double, fat: Double) =
    Nutrition(kcal, protein, fat, null, carbs, null, fibre, null)

private const val FETCHED = "2026-11-18T09:00:00Z"

/** AH's products of the sample word, in AH's order. */
internal val sampleAh: List<ComparedProduct> = listOf(
    ComparedProduct(
        Store.AH, "441210", "AH Tortilla wraps naturel", "AH", "8 stuks", 1.19, basis = FoodBasis.PER_100_G,
        per100 = values(305.0, 8.1, 2.6, 52.0, 6.5), pack = PackSize(grams = 496.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.AH, "441215", "AH Protein wraps", "AH", "6 stuks", 2.49, basis = FoodBasis.PER_100_G,
        per100 = values(262.0, 21.0, 9.5, 24.0, 7.5), pack = PackSize(grams = 240.0), pieces = 6, piece = PackSize(grams = 40.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.AH, "441220", "AH Volkoren tortilla's", "AH", "8 stuks", 1.49, basis = FoodBasis.PER_100_G,
        per100 = values(288.0, 9.0, 6.4, 46.0, 6.2), pack = PackSize(grams = 496.0), pieces = 8, piece = PackSize(grams = 62.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.AH, "441230", "AH Maïs tortilla's", "AH", "12 stuks", 1.59,
        pack = PackSize(grams = 300.0), pieces = 12, piece = PackSize(grams = 25.0), fetchedAt = FETCHED,
    ),
    // Not a wrap at all: very few calories, so that it scores above most wraps for its calories (issue 734's known side effect).
    ComparedProduct(
        Store.AH, "441240", "AH Verse tomatensalsa", "AH", "300 g", 1.89, basis = FoodBasis.PER_100_G,
        per100 = values(37.0, 1.6, 1.0, 6.0, 0.3), pack = PackSize(grams = 300.0), fetchedAt = FETCHED,
    ),
)

/** Jumbo's products of the sample word, in Jumbo's order, each with its barcode. */
internal val sampleJumbo: List<ComparedProduct> = listOf(
    ComparedProduct(
        Store.JUMBO, "81319ZK", "Santa Maria Tortillawraps Volkorenmeel Original Medium 8 Stuks", "Santa Maria", "8 stuks, 320 g", 2.19,
        ean = "7311311015826", basis = FoodBasis.PER_100_G, per100 = values(291.0, 8.9, null, 48.0, 6.6),
        pack = PackSize(grams = 320.0), pieces = 8, piece = PackSize(grams = 40.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.JUMBO, "778049ZK", "Jumbo Low carb wraps 4 stuks", "Jumbo", "4 stuks", 2.29, ean = "8718452012345",
        basis = FoodBasis.PER_100_G, per100 = values(214.0, 14.0, 21.0, 9.0, 8.0),
        pack = PackSize(grams = 160.0), pieces = 4, piece = PackSize(grams = 40.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.JUMBO, "778050ZK", "Jumbo Tortilla wraps naturel 6 stuks", "Jumbo", "6 stuks", 1.09, ean = "8718452012352",
        basis = FoodBasis.PER_100_G, per100 = values(312.0, 7.9, 2.4, 53.0, 7.0),
        pack = PackSize(grams = 372.0), pieces = 6, piece = PackSize(grams = 62.0), fetchedAt = FETCHED,
        promotion = "2e halve prijs bij aankoop van 2 verpakkingen",
    ),
)

/** The drinks of the word "yoghurt drink" (issue 739), measured in millilitres: a 1.5 L pack and one of 500 ml, AH's and Jumbo's. */
internal val sampleDrinks: List<ComparedProduct> = listOf(
    ComparedProduct(
        Store.AH, "510010", "AH Griekse yoghurtdrink", "AH", "1,5 l", 2.39, basis = FoodBasis.PER_100_ML,
        per100 = values(47.0, 9.0, 0.0, 4.0, 0.2), pack = PackSize(ml = 1500.0), fetchedAt = FETCHED,
    ),
    ComparedProduct(
        Store.JUMBO, "510011ZK", "Jumbo Proteine yoghurtdrink", "Jumbo", "500 ml", 1.29, basis = FoodBasis.PER_100_ML,
        per100 = values(60.0, 10.0, 0.0, 5.0, 0.5), pack = PackSize(ml = 500.0), fetchedAt = FETCHED,
    ),
)

/**
 * `GET /api/products/compare?q=&stores=`: the sample products of the stores asked (both without `stores`) for any word, each
 * with the account's verdict of [FakeBackend.productVerdicts] and the account's food it already is ([foodOf]); for "nothing
 * at all", none.
 */
internal fun FakeBackend.comparison(query: Map<String, String>): ProductComparison {
    val word = query.getValue("q").trim().lowercase()
    val stores = query["stores"]?.split(',')?.map { Store.valueOf(it.trim().uppercase()) } ?: listOf(Store.AH, Store.JUMBO)
    val products = when (word) {
        "nothing at all" -> emptyList()
        "yoghurt drink" -> sampleDrinks.filter { it.store in stores }
        else -> stores.flatMap { if (it == Store.AH) sampleAh else sampleJumbo }
    }
    // As the server tells (issue 776), for the one word whose picture shows it: the wraps, without the tortilla's and the salsa.
    val named = { product: ComparedProduct -> if (word == "wraps") "wrap" in product.name.lowercase() else null }
    val marked = products.map { it.copy(verdict = productVerdicts["${it.store}:${it.id}"], ingredientId = foodOf(it), namesSearch = named(it)) }
    return ProductComparison(word, marked, stores.map { StoreSearch(it, FETCHED) })
}

/** The barcode of Jumbo's plain wraps (issue 709): five of the sample products beat it on the best mix, two do not. */
internal const val SCANNED_WRAPS = "8718452012352"

/** The barcode of Jumbo's low carb wraps: none of the sample products beats it on the best mix. */
internal const val SCANNED_LOW_CARB = "8718452012345"

/**
 * `GET /api/products/scan?barcode=` (issue 709): the sample product of the barcode with the word "tortilla wraps", each with
 * the account's verdict and own food as the comparison has them; any other barcode is known to nobody, with both stores asked.
 */
internal fun FakeBackend.productScan(query: Map<String, String>): ProductScan {
    val barcode = query.getValue("barcode")
    val product = (sampleAh + sampleJumbo).firstOrNull { it.ean == barcode }
        ?.let { it.copy(verdict = productVerdicts["${it.store}:${it.id}"], ingredientId = foodOf(it)) }
    return ProductScan(barcode, listOfNotNull(product), "tortilla wraps".takeIf { product != null }, listOf(StoreSearch(Store.AH, FETCHED), StoreSearch(Store.JUMBO, FETCHED)))
}

/**
 * The account's food [product] already is, as the server finds it (issue 715): the first of the catalogue whose label came
 * from the product (changed by hand or not) or the one saved with its barcode ([FakeBackend.barcodes]), the first made of
 * the two; null for none.
 */
private fun FakeBackend.foodOf(product: ComparedProduct): Long? {
    val source = LabelSource.ofProduct(product.store, product.id)
    val bySource = catalogue.firstOrNull { food -> source != null && LabelSource.parse(food.label?.source)?.copy(changedByHand = false) == source }
    return listOfNotNull(bySource?.id, product.ean?.let { barcodes[it]?.food?.id }).minOrNull()
}

/** `PUT /api/products/{store}/{id}/verdict` keeps the verdict sent in [FakeBackend.productVerdicts]; `DELETE` takes it back. */
internal fun FakeBackend.judge(method: String, store: String, id: String, sent: String): String {
    val key = "$store:$id"
    if (method == "DELETE") productVerdicts.remove(key) else productVerdicts[key] = json.decodeFromString<ProductVerdictInput>(sent).verdict
    return ""
}

/** The addresses a screen asked to open, in place of a browser. */
class RecordingUris(private val opened: MutableList<String>) : UriHandler {
    override fun openUri(uri: String) {
        opened += uri
    }
}
