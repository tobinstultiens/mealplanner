package dev.tobins.mealplanner.app.accounts

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.prices.OfferExclusionQueue
import dev.tobins.mealplanner.app.shopping.ExtraStoreFrom
import dev.tobins.mealplanner.app.shopping.ShopsInUse
import dev.tobins.mealplanner.app.ui.ErrorBanner
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.rememberChangeQueue
import kotlinx.coroutines.launch

/**
 * The Shopping card of Settings: the stores the account shops at, from what saving an extra one is worth the trip (issue 786)
 * and the "Not this ingredient" list. The amount is not shown to someone who shops at one store, who has no extra one, nor
 * when the server does not say it. What cannot be saved goes back to what the server has, with a line under it that says so.
 *
 * A choice is saved in the app's queue ([rememberChangeQueue]), so also when the person leaves at once; one that fails after
 * that is said when they come back. The card asks for the account's settings as it opens, as another device or an answer
 * that never came may have changed them.
 */
@Composable
internal fun ShoppingCard(shops: AccountShops, snackbar: SnackbarHostState, exclusions: OfferExclusionQueue?) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val changes = rememberChangeQueue(SHOPS_CHANGES)
    LaunchedEffect(shops) { load { changes.afterThoseMade { shops.sync() } } }
    DisposableEffect(shops) {
        onDispose {
            shops.storesFailure = null
            shops.leastSavingFailure = null
        }
    }

    /** Saves with [choose], which answers what to say when no answer came in time: what the server has is shown then, and that is said. */
    fun save(onFailure: (String?) -> Unit, choose: suspend () -> String?) {
        changes.alongside {
            when (val result = load { choose() }) {
                is Load.Ready -> {
                    onFailure(null)
                    // In the screen's scope: once it is left there is nowhere to say it, and the change must not wait for that.
                    result.value?.let { said -> scope.launch { snackbar.showSnackbar(said) } }
                }
                is Load.Failed -> onFailure(failureSentence(result))
                Load.Loading -> Unit
            }
        }
    }
    SettingsCard(t(AccountsMsg.CARD_SHOPPING)) {
        ShopsInUse(shops.stores, onChange = { chosen -> save({ shops.storesFailure = it }) { shops.choose(chosen) } }, modifier = Modifier)
        shops.storesFailure?.let { ErrorBanner(t(AccountsMsg.SHOPS_SAVE_FAILED_TITLE), it) }
        shops.leastSaving?.takeIf { shops.stores.size > 1 }?.let { euros ->
            ExtraStoreFrom(euros, onChange = { chosen -> save({ shops.leastSavingFailure = it }) { shops.chooseLeastSaving(chosen) } })
            shops.leastSavingFailure?.let { ErrorBanner(t(AccountsMsg.LEAST_SAVING_SAVE_FAILED_TITLE), it) }
        }
        exclusions?.let { ExcludedOffers(it, snackbar) }
    }
}

/** The key of the changes of [AccountShops] in the app's queues ([ChangeQueues][dev.tobins.mealplanner.app.ui.ChangeQueues]). */
internal const val SHOPS_CHANGES = "shops"
