package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.ProductVerdictInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.accountId
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder
import dev.tobins.mealplanner.server.ingredients.products.ProductScans
import dev.tobins.mealplanner.server.user
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put

/**
 * Looking a product's label up (issue 354): suggestions for the product's form from AH and Open Food Facts, and for a
 * barcode from Jumbo too (issue 747), which save nothing and read nothing of the account. Behind the login all the same,
 * so that only accounts make the server ask.
 * And the stores' products for a word with their values, to compare them by (issue 678): stored for every account,
 * the account only counting how many new words it asks. `?stores=` leaves a store out, so that an app can ask each store on
 * its own and show the faster one first (issue 679). The answer carries the asking account's verdict on each product
 * (issue 681) and the account's food each already is (issue 715), added here to the shared answer, which is never stored
 * with them. A barcode scanned in the shop is answered the same way (issue 708).
 */
fun Route.productRoutes(finder: ProductFinder, comparisons: ProductComparisons, scans: ProductScans) {
    get("/api/products/search") { call.respond(finder.search(call.request.queryParameters["q"])) }

    get("/api/products/ah/{id}") { call.respond(finder.ahProduct(call.parameters["id"], call.request.queryParameters["packOf"])) }

    // A barcode for a food's form: Jumbo, after AH and Open Food Facts, as the scan in the shop finds it (issue 747), which
    // counts against the account's scans when Jumbo has to be asked.
    get("/api/products/barcode/{code}") {
        val accountId = call.accountId
        call.respond(finder.barcode(call.parameters["code"]) { scans.jumboProduct(accountId, it) })
    }

    get("/api/products/compare") {
        val stores = call.request.queryParameters["stores"]?.let(::storesOf)
        val comparison = comparisons.compare(call.accountId, call.request.queryParameters["q"], stores)
        call.respond(comparison.copy(products = call.accountsOwn(comparison.products)))
    }

    // A barcode scanned in the shop (issue 708): its products, the word for products like it, and what each store said. The
    // account's verdicts and foods are added as for a comparison; what the stores answered is stored for every account.
    get("/api/products/scan") {
        val scan = scans.scan(call.accountId, call.request.queryParameters["barcode"])
        call.respond(scan.copy(products = call.accountsOwn(scan.products)))
    }

    // "Good", "Fine" or "Not again" on a store's product (issue 681), the account's own; DELETE takes it back.
    put("/api/products/{store}/{id}/verdict") {
        call.user.productVerdicts.give(call.store(), call.parameters["id"].orEmpty(), call.receive<ProductVerdictInput>().verdict)
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/api/products/{store}/{id}/verdict") {
        call.user.productVerdicts.takeBack(call.store(), call.parameters["id"].orEmpty())
        call.respond(HttpStatusCode.NoContent)
    }
}

/** [products] with what is the asking account's own of each: its verdict (issue 681) and its food (issue 715). */
private fun ApplicationCall.accountsOwn(products: List<ComparedProduct>): List<ComparedProduct> =
    user.productFoods.marked(user.productVerdicts.marked(products))

/** The store of the path, `AH` or `ah`; a name that is no store is an [IllegalArgumentException] (a 400). */
private fun ApplicationCall.store(): Store = storeNamed(parameters["store"].orEmpty())

/** The stores of `?stores=AH,JUMBO`, in any case; a name that is no store is an [IllegalArgumentException] (a 400). */
private fun storesOf(text: String): List<Store> = text.split(',').map(::storeNamed)

private fun storeNamed(name: String): Store =
    Store.entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } ?: throw IllegalArgumentException("No store is named '$name'")
