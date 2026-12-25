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
import dev.tobins.mealplanner.app.shopsGeneration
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
 *
 * It belongs to one login: once that ended it sends nothing more, and what is still answered is not stored, so that it never
 * reaches whoever logs in next.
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

    /**
     * Why the last choice of each could not be saved, for the settings to say. Kept here and not on the screen, as a choice
     * can fail after the screen was left; it is then said when the screen is opened again.
     */
    var storesFailure: String? by mutableStateOf(null)
    var leastSavingFailure: String? by mutableStateOf(null)

    /** The user's latest choice of each while it is not saved yet. */
    private var wanted: Set<Store>? = null
    private var wantedLeast: Double? = null

    private var confirmed = stores
    private var confirmedLeast = leastSaving

    private val generation = storage.shopsGeneration()

    // One request at a time, so an answer never overtakes a later one.
    private val turn = Mutex()

    /** Reads the account's settings, after moving this device's earlier choice there if it is the first. Throws when offline. */
    suspend fun sync() = turn.withLock { confirm(account()) }

    /** What the account has, with this device's choice from before the setting moved there if it is the first. */
    private suspend fun account(): ShopsSetting {
        val there = fetch()
        ensureLoggedIn()
        val moved = if (there.stores == null) deviceChoice()?.let { change(ShopsSetting(it.sortedBy(Store::ordinal))) } else null
        ensureLoggedIn()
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
        return saved(isWanted = { wanted == chosen }, letGo = { wanted = null }) { change(ShopsSetting(chosen.sortedBy(Store::ordinal))) }
    }

    /**
     * Shows [euros] at once as what an extra store must save, and saves it, as [choose] does the stores. A choice sent without
     * stores means every store, so the account's own go with it: asked for now, as this device may not have reached the
     * server yet, or another one may have changed them since.
     */
    suspend fun chooseLeastSaving(euros: Double): String? {
        wantedLeast = euros
        leastSaving = euros
        return saved(isWanted = { wantedLeast == euros }, letGo = { wantedLeast = null }) { change(ShopsSetting(account().stores, euros)) }
    }

    /**
     * Makes a [change] in its turn and shows what the server then has: its answer, else what it last confirmed. A choice that
     * is no longer the one wanted is not sent, as a newer call sends the newer one. However it ends, also when it is
     * cancelled, the choice is let go ([letGo]): kept, it would go on showing in place of what the server says.
     */
    private suspend fun saved(isWanted: () -> Boolean, letGo: () -> Unit, change: suspend () -> ShopsSetting): String? {
        fun end() {
            if (isWanted()) letGo()
            show()
        }
        return try {
            turn.withLock {
                if (!isWanted()) return@withLock null
                val setting = try {
                    change()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    end()
                    val failed = failedFrom(e)
                    if (!failed.timedOut) throw e
                    return@withLock changeFailure(failed) { showSaved() }
                }
                end()
                confirm(setting)
                null
            }
        } catch (e: CancellationException) {
            end()
            throw e
        }
    }

    /** Sends [setting], unless the login ended meanwhile. */
    private suspend fun change(setting: ShopsSetting): ShopsSetting {
        ensureLoggedIn()
        return send(setting)
    }

    /** Ends what runs once the account logged out: the device may be another's by now. */
    private fun ensureLoggedIn() {
        if (storage.shopsGeneration() != generation) throw CancellationException("The account logged out")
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

    /** The server's answer; not taken once the account logged out ([ensureLoggedIn]). */
    private fun confirm(setting: ShopsSetting) {
        ensureLoggedIn()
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
