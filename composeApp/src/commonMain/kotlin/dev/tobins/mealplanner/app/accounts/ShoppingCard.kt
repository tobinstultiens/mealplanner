package dev.tobins.mealplanner.app.accounts

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.prices.OfferExclusionQueue
import dev.tobins.mealplanner.app.shopping.ExtraStoreFrom
import dev.tobins.mealplanner.app.shopping.ShopsInUse
import dev.tobins.mealplanner.app.ui.ErrorBanner
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.launch

/**
 * The Shopping card of Settings: the stores the account shops at, from what saving an extra one is worth the trip (issue 786)
 * and the "Not this ingredient" list. The amount is not shown to someone who shops at one store, who has no extra one, nor
 * when the server does not say it. What cannot be saved goes back to what the server has, with a line under it that says so.
 */
@Composable
internal fun ShoppingCard(shops: AccountShops, snackbar: SnackbarHostState, exclusions: OfferExclusionQueue?) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var storesError by remember { mutableStateOf<String?>(null) }
    var amountError by remember { mutableStateOf<String?>(null) }

    /** Saves with [choose], which answers what to say when no answer came in time: what the server has is shown then, and that is said. */
    fun save(onError: (String?) -> Unit, choose: suspend () -> String?) {
        scope.launch {
            when (val result = load { choose() }) {
                is Load.Ready -> {
                    onError(null)
                    result.value?.let { snackbar.showSnackbar(it) }
                }
                is Load.Failed -> onError(failureSentence(result))
                Load.Loading -> Unit
            }
        }
    }
    SettingsCard(t(AccountsMsg.CARD_SHOPPING)) {
        ShopsInUse(shops.stores, onChange = { chosen -> save({ storesError = it }) { shops.choose(chosen) } }, modifier = Modifier)
        storesError?.let { ErrorBanner(t(AccountsMsg.SHOPS_SAVE_FAILED_TITLE), it) }
        shops.leastSaving?.takeIf { shops.stores.size > 1 }?.let { euros ->
            ExtraStoreFrom(euros, onChange = { chosen -> save({ amountError = it }) { shops.chooseLeastSaving(chosen) } })
            amountError?.let { ErrorBanner(t(AccountsMsg.LEAST_SAVING_SAVE_FAILED_TITLE), it) }
        }
        exclusions?.let { ExcludedOffers(it, snackbar) }
    }
}
