package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.LogUsualInput
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.UsualLogged
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ingredients.scannedFood

/**
 * What the diary's scanner asks of the server (issue 523), so that [ScannerState] is tested with a server that answers what
 * a test says. Like the [ApiClient] calls they stand for, they throw when the call fails.
 */
internal interface ScannerServer {
    /** The account's own food of [barcode] (digits only); its food is null when the account has none. */
    suspend fun scannedFood(barcode: String): ScannedFood

    /** The foods of [input] logged as one group; answers that day and the ids of the entries it created, which "Undo" removes. */
    suspend fun logFoods(input: LogUsualInput): UsualLogged
}

/** The scanner's server: the calls of `DiaryCalls.kt` and `IngredientsCalls.kt` on this client. */
internal fun ApiClient.scannerServer(): ScannerServer {
    val api = this
    return object : ScannerServer {
        override suspend fun scannedFood(barcode: String) = api.scannedFood(barcode)
        override suspend fun logFoods(input: LogUsualInput) = api.logUsual(input)
    }
}
