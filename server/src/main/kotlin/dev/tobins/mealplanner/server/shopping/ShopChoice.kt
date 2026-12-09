package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store

/**
 * The stores one account shops at, which it chooses in the app. Stored ([ShoppingStore]) as a list of store names; an
 * account without one shops everywhere.
 */
class ShopChoice(private val store: ShoppingStore) {
    fun setting(): ShopsSetting = ShopsSetting(stored())

    /** The stores whose offers count for this account's recipes, picks and shopping list. */
    fun inUse(): Set<Store> = setting().storesInUse()

    /** Saves the account's stores; null goes back to every store. An empty list is refused. */
    fun save(setting: ShopsSetting): ShopsSetting {
        val stores = setting.stores
        require(stores == null || stores.isNotEmpty()) { "Choose at least one store" }
        store.writing {
            if (stores == null) {
                store.deleteShopNames()
            } else {
                store.saveShopNames(stores.distinct().sortedBy { it.ordinal }.map { it.name })
            }
        }
        return setting()
    }

    /** Null when never chosen. A name this version doesn't know (a store dropped later) is skipped. */
    private fun stored(): List<Store>? {
        val names = store.shopNames() ?: return null
        return Store.entries.filter { it.name in names }.ifEmpty { null }
    }
}
