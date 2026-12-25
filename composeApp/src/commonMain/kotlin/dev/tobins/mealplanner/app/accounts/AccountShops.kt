package dev.tobins.mealplanner.app.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.leastSaving
import dev.tobins.mealplanner.app.markShopsMoved
import dev.tobins.mealplanner.app.saveLeastSaving
import dev.tobins.mealplanner.app.saveShops
import dev.tobins.mealplanner.app.shops
import dev.tobins.mealplanner.app.shopsMoved
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.failedFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Stores I shop at", and from what saving an extra store is worth the trip (issue 786): account settings on the server,
 * since the planner and the shopping list use them too. The device keeps the last values the server confirmed, for the
 * per-store list and the settings without a connection.
 *
 * Before the stores were an account setting they were kept on each device. The first time a device reaches
 * the server after the update, its own choice goes to the account if the account has none yet;
 * from then on the server's value wins, also over what this device chose before. A device that
 * never narrowed the stores sends nothing, so another device's choice can still be the one kept.
 */
class AccountShops(
    private val storage: SettingsStorage,
    private val fetch: suspend () -> ShopsSetting,
    private val send: suspend (ShopsSetting) -> ShopsSetting,
) {
    /** The stores in use as shown: a choice still on its way to the server already counts. */
    var stores: Set<Store> by mutableStateOf(storage.shops())
        private set

    /**
     * Euros an extra store must save to be a stop on the shopping list ([ShopsSetting.leastSaving]), as shown: likewise.
     * Null while the server has not said it, or is one from before the setting: there is nothing to choose then.
     */
    var leastSaving: Double? by mutableStateOf(storage.leastSaving())
        private set

    /** The user's latest choice of each while it is not saved yet. */
    private var wanted: Set<Store>? = null
    private var wantedLeast: Double? = null

    private var confirmed = stores
    private var confirmedLeast = leastSaving

    // One request at a time, so an answer never overtakes a later one.
    private val turn = Mutex()

    /** Reads the account's settings, after moving this device's earlier choice there if it is the first. Throws when offline. */
    suspend fun sync() = turn.withLock { confirm(account()) }

    /** What the account has, with this device's choice from before the setting moved there if it is the first. */
    private suspend fun account(): ShopsSetting {
        val there = fetch()
        val moved = if (there.stores == null) deviceChoice()?.let { send(ShopsSetting(it.sortedBy(Store::ordinal))) } else null
        storage.markShopsMoved()
        return moved ?: there
    }

    /**
     * Shows [chosen] at once and saves it to the account. When saving fails the stores go back
     * to what the server last confirmed and the error is thrown; but when no answer came in time
     * the server may have kept the choice all the same (issue 437), so the account's stores are
     * asked for and shown ([changeFailure]), and the sentence that says so is answered. Null when
     * the choice was saved. The amount an extra store must save is not sent, which leaves it as it is.
     */
    suspend fun choose(chosen: Set<Store>): String? {
        wanted = chosen
        stores = chosen
        return turn.withLock {
            // The user chose again meanwhile; that call sends the newer choice.
            if (wanted != chosen) return@withLock null
            saved(settled = { if (wanted == chosen) wanted = null }) { send(ShopsSetting(chosen.sortedBy(Store::ordinal))) }
        }
    }

    /**
     * Shows [euros] at once as what an extra store must save, and saves it, as [choose] does the stores. A choice sent without
     * stores means every store, so the account's own go with it: asked for now, as this device may not have reached the
     * server yet, or another one may have changed them since.
     */
    suspend fun chooseLeastSaving(euros: Double): String? {
        wantedLeast = euros
        leastSaving = euros
        return turn.withLock {
            if (wantedLeast != euros) return@withLock null
            saved(settled = { if (wantedLeast == euros) wantedLeast = null }) { send(ShopsSetting(account().stores, euros)) }
        }
    }

    /**
     * Makes a [change] and shows what the server then has: its answer, else what it last confirmed. [settled] lets go of the
     * choice, unless a newer one was made meanwhile.
     */
    private suspend fun saved(settled: () -> Unit, change: suspend () -> ShopsSetting): String? {
        val setting = try {
            change()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            settled()
            show()
            val failed = failedFrom(e)
            if (!failed.timedOut) throw e
            return changeFailure(failed) { showSaved() }
        }
        settled()
        confirm(setting)
        return null
    }

    /**
     * Asks for the account's settings after a choice that got no answer in time and shows them; whether they were answered.
     * Straight, as the caller holds the [turn] that [sync] would wait for.
     */
    private suspend fun showSaved(): Boolean = try {
        confirm(fetch())
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** The server's answer. */
    private fun confirm(setting: ShopsSetting) {
        confirmed = setting.storesInUse()
        confirmedLeast = setting.leastSaving
        storage.saveShops(confirmed)
        storage.saveLeastSaving(confirmedLeast)
        show()
    }

    /** Shows what the server confirmed, but for what the user has chosen since. */
    private fun show() {
        stores = wanted ?: confirmed
        leastSaving = wantedLeast ?: confirmedLeast
    }

    /** This device's choice from before the setting moved to the account; null when it chose none or it moved already. */
    private fun deviceChoice(): Set<Store>? =
        storage.shops().takeIf { !storage.shopsMoved() && it != Store.entries.toSet() }
}
