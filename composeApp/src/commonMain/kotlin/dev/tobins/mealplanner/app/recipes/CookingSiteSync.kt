package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load

/**
 * What a sync of the cooking site came to: the [message] for the snackbar, and how many recipes are new
 * in the bank, which is when the snackbar offers to open it. [bank] is false on a server from before the
 * bank, where a synced recipe is added at once and the message says "added".
 */
internal class SyncOutcome(val message: String, val newInBank: Int)

/**
 * Syncs (or, [imported], first imports) the cooking site and says what came of it. A sync that got no answer in its four
 * minutes may have been made all the same (issue 437): [showSaved] then asks for what the screen shows, and the message
 * says whether it shows what is saved now.
 */
internal suspend fun syncCookingSite(
    server: CookingSiteServer,
    t: Strings,
    bank: Boolean,
    imported: Boolean = false,
    showSaved: suspend () -> Boolean,
): SyncOutcome =
    when (val result = load { server.syncCookingSite() }) {
        is Load.Ready -> with(result.value) {
            when {
                !bank -> SyncOutcome(t(if (imported) RecipesMsg.IMPORTED else RecipesMsg.SYNCED, added, updated, removed), 0)
                added > 0 -> SyncOutcome(t.plural(RecipesPlural.NEW_IN_BANK, added), added)
                else -> SyncOutcome(t(if (imported) RecipesMsg.IMPORTED_BANK else RecipesMsg.SYNCED_BANK, added, updated, removed), 0)
            }
        }
        is Load.Failed -> SyncOutcome(changeFailure(result, if (imported) RecipesMsg.IMPORT_FAILED else RecipesMsg.SYNC_FAILED, showSaved), 0)
        Load.Loading -> SyncOutcome("", 0)
    }

/**
 * Sets where the account's bank comes from, tells [onStatus] the status that answers, and imports from that site at
 * once ([showSaved] as [syncCookingSite] takes it); null when the account has none to import from.
 */
internal suspend fun saveCookingRepo(
    server: CookingSiteServer,
    t: Strings,
    setting: CookingRepoSetting,
    onStatus: (CookingSyncStatus) -> Unit,
    showSaved: suspend () -> Boolean,
): SyncOutcome? {
    val status = server.setCookingRepo(setting)
    onStatus(status)
    return if (status.shared || status.repoUrl != null) syncCookingSite(server, t, bank = true, imported = true, showSaved) else null
}
