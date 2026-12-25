package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store

/**
 * The stores one account shops at, and from what saving an extra one is a stop on its shopping list ([stops]), which it chooses in
 * the app. Stored ([ShoppingStore]) as a list of store names, an account without one shopping everywhere, and an amount.
 */
class ShopChoice(private val store: ShoppingStore) {
    fun setting(): ShopsSetting = ShopsSetting(stored(), leastSaving())

    /** The stores whose offers count for this account's recipes, picks and shopping list. */
    fun inUse(): Set<Store> = setting().storesInUse()

    /** Euros an extra store must save on top of the other stops to be one too ([stops]). */
    fun leastSaving(): Double = store.leastSaving() ?: ShopsSetting.DEFAULT_LEAST_SAVING

    /**
     * Saves the account's stores; null goes back to every store, and an empty list is refused. Saves the amount too when
     * there is one: an app from before issue 786 sends none, which must not take the account's own away. An amount that is
     * no number from 0 to [ShopsSetting.MAX_LEAST_SAVING] is refused, and then nothing is saved.
     */
    fun save(setting: ShopsSetting): ShopsSetting {
        val stores = setting.stores
        require(stores == null || stores.isNotEmpty()) { "Choose at least one store" }
        val least = setting.leastSaving
        require(least == null || least in 0.0..ShopsSetting.MAX_LEAST_SAVING) { "The amount a store must save is from €0 to €${ShopsSetting.MAX_LEAST_SAVING.toInt()}" }
        store.writing {
            if (stores == null) {
                store.deleteShopNames()
            } else {
                store.saveShopNames(stores.distinct().sortedBy { it.ordinal }.map { it.name })
            }
            if (least != null) store.saveLeastSaving(least)
        }
        return setting()
    }

    /** Null when never chosen. A name this version doesn't know (a store dropped later) is skipped. */
    private fun stored(): List<Store>? {
        val names = store.shopNames() ?: return null
        return Store.entries.filter { it.name in names }.ifEmpty { null }
    }
}
