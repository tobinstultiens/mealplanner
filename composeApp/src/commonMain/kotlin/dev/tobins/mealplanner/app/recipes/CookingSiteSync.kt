package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load

/**
 * What a sync of the cooking site came to: the [message] for the snackbar, and how many recipes are new
 * in the bank, which is when the snackbar offers to open it. [bank] is false on a server from before the
 * bank, where a synced recipe is added at once and the message says "added".
 */
internal class SyncOutcome(val message: String, val newInBank: Int)

internal suspend fun syncCookingSite(server: CookingSiteServer, t: Strings, bank: Boolean, imported: Boolean = false): SyncOutcome =
    when (val result = load { server.syncCookingSite() }) {
        is Load.Ready -> with(result.value) {
            when {
                !bank -> SyncOutcome(t(if (imported) RecipesMsg.IMPORTED else RecipesMsg.SYNCED, added, updated, removed), 0)
                added > 0 -> SyncOutcome(t.plural(RecipesPlural.NEW_IN_BANK, added), added)
                else -> SyncOutcome(t(if (imported) RecipesMsg.IMPORTED_BANK else RecipesMsg.SYNCED_BANK, added, updated, removed), 0)
            }
        }
        is Load.Failed -> SyncOutcome(failureSentence(result, if (imported) RecipesMsg.IMPORT_FAILED else RecipesMsg.SYNC_FAILED), 0)
        Load.Loading -> SyncOutcome("", 0)
    }

/**
 * Sets where the account's bank comes from, tells [onStatus] the status that answers, and imports from that site at
 * once; null when the account has none to import from.
 */
internal suspend fun saveCookingRepo(server: CookingSiteServer, t: Strings, setting: CookingRepoSetting, onStatus: (CookingSyncStatus) -> Unit): SyncOutcome? {
    val status = server.setCookingRepo(setting)
    onStatus(status)
    return if (status.shared || status.repoUrl != null) syncCookingSite(server, t, bank = true, imported = true) else null
}
