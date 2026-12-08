package dev.tobins.mealplanner.app.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load

/**
 * The account's two shopping-list advice switches in Settings: what they show and what saving one does. A switch shows
 * what was chosen at once and the server's answer once it is in. A save that fails puts back what was shown before and
 * says why in [error]. One that got no answer in time may have been made all the same (issue 437): the server's advice is
 * asked for and shown instead, and [change] answers the sentence that says so.
 */
internal class ShoppingAdviceSetting(
    private val read: suspend () -> ShoppingAdvice,
    private val save: suspend (ShoppingAdvice) -> ShoppingAdvice,
) {
    /** The advice as the switches show it; null until the server has answered, or from a server from before it. */
    var advice: ShoppingAdvice? by mutableStateOf(null)
        private set

    /** Why the last save failed, for the line under the switches; null when it did not. */
    var error: String? by mutableStateOf(null)
        private set

    suspend fun load() {
        advice = (load { read() } as? Load.Ready)?.value
    }

    /**
     * Shows [chosen] and saves it; answers the sentence for a save that got no answer in time, else null. A switch flipped
     * again meanwhile keeps showing that newer choice, whose own save follows.
     */
    suspend fun change(chosen: ShoppingAdvice): String? {
        val before = advice
        advice = chosen
        return when (val result = load { save(chosen) }) {
            is Load.Ready -> {
                error = null
                if (advice == chosen) advice = result.value
                null
            }
            is Load.Failed -> if (result.timedOut) {
                error = null
                // What this save put on the switches; a switch flipped again meanwhile keeps that newer choice.
                var shown = chosen
                var answered = false
                val sentence = changeFailure(result) {
                    val again = load { read() } as? Load.Ready
                    if (again != null && advice == shown) {
                        advice = again.value
                        shown = again.value
                    }
                    answered = answered || again != null
                    again != null
                }
                // Not even the asking was answered: what was shown before comes back, as the page could not be refreshed.
                if (!answered && advice == chosen) advice = before
                sentence
            } else {
                error = failureSentence(result)
                if (advice == chosen) advice = before
                null
            }
            Load.Loading -> null
        }
    }
}
