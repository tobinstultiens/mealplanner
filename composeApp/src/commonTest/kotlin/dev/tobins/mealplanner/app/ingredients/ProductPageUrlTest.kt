package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.Store
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The address of a compared product's page at its store (issue 777), made from the store and the store's own number. */
class ProductPageUrlTest {
    private fun product(store: Store?, id: String) = ComparedProduct(store = store, id = id, name = "a product", fetchedAt = "2026-12-21T09:00:00Z")

    @Test
    fun anAhProductsPageIsAtAhWithItsWebshopNumber() {
        assertEquals("https://www.ah.nl/producten/product/wi441215", product(Store.AH, "441215").pageUrl)
    }

    @Test
    fun aJumboProductsPageHasWordsBeforeItsSkuForJumboToSendItOn() {
        assertEquals("https://www.jumbo.com/producten/product-770794DS", product(Store.JUMBO, "770794DS").pageUrl)
    }

    @Test
    fun aProductOfAStoreTheAppDoesNotKnowHasNoAddress() {
        assertNull(product(null, "1").pageUrl)
    }
}
