package dev.tobins.mealplanner.app.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.AccountRequest
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the owner's Requests card loads, sends and shows while that runs or fails; the card draws what is here and tells it
 * what the person did. A plain class in the screen's own [scope], as [dev.tobins.mealplanner.app.prices.OffersScreenState]
 * is. What it asks of the server is [decisions]; the dialog that asks before a rejection stays with the card.
 *
 * One decision at a time: while one runs ([deciding]) the buttons wait. A decision's answer is the list of requests still
 * waiting; one that failed because the request went meanwhile (see [decisionFailure]) asks for the list again.
 */
internal class AccountRequestsState(
    private val decisions: AccountDecisions,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** What the card shows: the spinner, the requests that wait, or why they could not be asked for. */
    var requests: Load<List<AccountRequest>> by mutableStateOf(Load.Loading)
        private set

    /** The user name being decided on: its buttons wait meanwhile. */
    var deciding: String? by mutableStateOf(null)
        private set

    /** Why the last decision failed, until the next one is made. */
    var error: String? by mutableStateOf(null)
        private set

    /** Asks for the requests that wait, keeping the list shown while it is asked for again. */
    suspend fun refresh() {
        requests = load { decisions.waiting() }
    }

    /** Asks for the requests again after a decision without an answer; whether they were answered. A failure keeps the list shown. */
    private suspend fun showSaved(): Boolean {
        val again = load { decisions.waiting() } as? Load.Ready ?: return false
        requests = again
        return true
    }

    /** Shows the spinner and asks for the requests again: the retry of an error. */
    fun retry() {
        scope.launch {
            requests = Load.Loading
            refresh()
        }
    }

    /** Approves [request]'s account and says so. */
    fun approve(request: AccountRequest) = decide(request, decisions.approve, AccountsMsg.REQUEST_APPROVED)

    /** Rejects [request], which deletes the account made for it, and says so. */
    fun reject(request: AccountRequest) = decide(request, decisions.reject, AccountsMsg.REQUEST_REJECTED)

    private fun decide(request: AccountRequest, change: suspend (String) -> List<AccountRequest>, done: Msg) {
        deciding = request.username
        error = null
        scope.launch {
            when (val result = load { change(request.username) }) {
                is Load.Ready -> {
                    requests = result
                    launch { say(strings()(done, request.displayName)) }
                }
                // No answer in time: it may have been decided all the same (issue 437), so the list is asked for again.
                is Load.Failed -> if (result.timedOut) {
                    val sentence = changeFailure(result) { showSaved() }
                    launch { say(sentence) }
                } else {
                    val (why, gone) = decisionFailure(result, strings())
                    error = why
                    if (gone) refresh()
                }
                Load.Loading -> Unit
            }
            deciding = null
        }
    }
}
