package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.pricing.PackSize
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ingredients.Catalogue
import dev.tobins.mealplanner.server.ingredients.products.ProductVerdicts
import java.time.Instant

/**
 * The products the account takes for its foods on the shopping list (issue 711): one per food, a store's product as the
 * comparison of products stored it, kept for every week the food is on the list until it is changed or cleared. The
 * stored products are shared and refreshed whenever a word that lists them is fetched; a choice only names one, and
 * keeps a copy of what its row shows of it, so that the row still names it, with its last price and from when, once the
 * stored products no longer hold it. Nothing of the account goes into the stored products, and a choice does not keep
 * one there.
 */
class ChosenProducts(private val store: ShoppingStore, private val ingredients: Catalogue) {
    /**
     * Keeps [input]'s product for food [ingredientId], in place of one chosen before, with a copy of what the stored
     * products say of it now. A food that is not the account's is a 404, and so is a product the stored products do not
     * hold (one no comparison listed, or one gone since): only what the server stored can be chosen, so that the row's
     * price is one a store gave. An empty or overlong number is a 400.
     */
    fun choose(ingredientId: Long, input: ShoppingProductInput) {
        val id = input.id.trim()
        require(id.isNotEmpty()) { "A product's number is empty" }
        require(id.length <= ProductVerdicts.MAX_ID) { "A product's number is at most ${ProductVerdicts.MAX_ID} characters" }
        store.writing {
            food(ingredientId)
            val copy = store.storedProduct(input.store.name, id) ?: throw NotFoundException("No stored product $id at ${input.store}")
            store.putChosenProduct(ingredientId, input.store.name, id, copy)
        }
    }

    /** Clears the product chosen for food [ingredientId]; one without a choice changes nothing, and a food that is not the account's is a 404. */
    fun clear(ingredientId: Long) {
        store.writing {
            food(ingredientId)
            store.deleteChosenProduct(ingredientId)
        }
    }

    /**
     * The chosen products by food id, each as the stored products have it now, or as its copy has it when they no longer
     * hold it. A copy behind the stored product is brought up to date first, so that it holds the last price the list
     * showed. A choice of a store this server does not know (a later server's) counts as none.
     */
    fun byFood(): Map<Long, ChosenProduct> {
        val rows = store.chosenProducts()
        val behind = rows.filter { it.stored != null && it.stored != it.copy }
        if (behind.isNotEmpty()) {
            store.writing { behind.forEach { store.updateChosenCopy(it.ingredientId, it.store, it.productId, it.stored!!) } }
        }
        return rows.mapNotNull { row ->
            val shop = Store.entries.firstOrNull { it.name == row.store } ?: return@mapNotNull null
            row.ingredientId to ChosenProduct(shop, row.productId, row.stored ?: row.copy, stored = row.stored != null, row.promotion)
        }.toMap()
    }

    private fun food(ingredientId: Long): Ingredient = ingredients.find(ingredientId) ?: throw NotFoundException("No ingredient with id $ingredientId")
}

/** A food's chosen product: [store]'s [productId] as the row shows it ([shown]), [stored] while the stored products hold it, with their [promotion]. */
class ChosenProduct(val store: Store, val productId: String, val shown: ProductCopy, val stored: Boolean, val promotion: String?) {
    /**
     * The product on the row of [need], with what the row costs at it: the packs its amount needs, as the price lookup
     * reads a product's pack ([packGrams]) and as an offer's packs to buy are counted ([PackSize.toBuy]): the weight by
     * the pack's weight, else the pieces by the pack's pieces (only for a row whose every amount counts whole ones of the
     * food or containers, [ShoppingNeed.countsPacks]: a clove or a slice is no piece of a pack), rounded up to whole packs. Where neither compares the row costs one pack, and [ShoppingProduct.packs] is null to
     * say that it is not known.
     */
    fun on(need: ShoppingNeed): ShoppingProduct {
        val byWeight = packGrams(need.ingredient)?.let { pack -> need.totalGrams?.let { PackSize.packsFor(it / pack) } }
        val pieces = need.pieces.takeIf { need.countsPacks }
        val packs = byWeight ?: packPieces()?.let { pack -> pieces?.let { PackSize.packsFor(it / pack) } }
        return ShoppingProduct(
            store = store,
            id = productId,
            name = shown.name,
            packSize = shown.packSize,
            packPrice = shown.priceEur,
            priceKnownAt = Instant.ofEpochSecond(shown.priceAt).toString(),
            stored = stored,
            packs = packs,
            price = shown.priceEur?.let { it * (packs ?: 1) },
            promotion = promotion,
            imageUrl = shown.imageUrl,
        )
    }

    /**
     * The pack's weight in grams: as the store gave it, else its volume at the food's density (1 g/ml without one, as
     * [PackSize.grams] takes it), else read from the store's text, pieces by the food's weight of one. Null when unknown.
     */
    internal fun packGrams(ingredient: Ingredient?): Double? =
        (shown.packGrams ?: shown.packMl?.let { it * (ingredient?.gramsPerMl ?: 1.0) } ?: PackSize.grams(shown.packSize, ingredient?.gramsPerPiece, ingredient?.gramsPerMl))
            ?.takeIf { it > 0 }

    /** The pieces in the pack, as the store gave them or as its text counts them; null when unknown. */
    private fun packPieces(): Int? = (shown.pieces?.toInt() ?: PackSize.pieces(shown.packSize))?.takeIf { it > 0 }
}
