package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.createIngredient
import dev.tobins.mealplanner.app.ingredients

/**
 * What the comparison of the stores' products asks of the server, so that [CompareState] is tested with a server that
 * answers what a test says. Like the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface CompareServer {
    /** The products [store] sells under [word]. */
    suspend fun compare(word: String, store: Store): ProductComparison

    /** The account's foods, so that a product saved is named as none of them is. */
    suspend fun ingredients(): List<Ingredient>

    suspend fun createIngredient(input: IngredientInput): Ingredient

    /** Keeps [verdict] as the account's on [store]'s product [id]; null takes it back. */
    suspend fun judge(store: Store, id: String, verdict: ProductVerdict?)
}

/** The comparison's server: these calls on this client. */
internal fun ApiClient.compareServer(): CompareServer {
    val api = this
    return object : CompareServer {
        override suspend fun compare(word: String, store: Store) = api.compareProducts(word, store)
        override suspend fun ingredients() = api.ingredients()
        override suspend fun createIngredient(input: IngredientInput) = api.createIngredient(input)
        override suspend fun judge(store: Store, id: String, verdict: ProductVerdict?) = api.judgeProduct(store, id, verdict)
    }
}

/** What the scan in the shop asks of the server (issue 709): what a barcode is, and then what the comparison asks. */
internal interface ScanServer : CompareServer {
    /** What the barcode [digits] is, and the word that finds products like it. */
    suspend fun scan(digits: String): ProductScan
}

/** The scan's server: these calls on this client. */
internal fun ApiClient.scanServer(): ScanServer {
    val api = this
    val compare = compareServer()
    return object : ScanServer, CompareServer by compare {
        override suspend fun scan(digits: String) = api.scanProduct(digits)
    }
}
