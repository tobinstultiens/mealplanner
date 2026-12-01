package dev.tobins.mealplanner.app.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The outcome of "Test connection": [text] is the server version, or the error. */
internal class ConnectionResult(val ok: Boolean, val text: String)

/**
 * What the settings' "Test connection" does and shows: asks the server at the address typed whether it answers, with a
 * client of its own that is closed afterwards, and says its version or why it could not be reached. A plain class in the
 * screen's own [scope]; the address typed stays with the composable. [open] makes the server to ask, so that a test gives
 * it one that answers what the test says.
 */
internal class ConnectionCheck(
    private val open: (ServerSettings) -> ConnectionServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
) {
    /** What the last test found; null before one, and after the address was changed. */
    var result: ConnectionResult? by mutableStateOf(null)
        private set

    /** Whether a test is under way (its button waits meanwhile). */
    var testing: Boolean by mutableStateOf(false)
        private set

    /** Forgets what the last test found: the address it was about is no longer the one typed. */
    fun forget() {
        result = null
    }

    /** Asks the server at [address] for its health and shows its version, or the reason it could not be reached. */
    fun test(address: ServerSettings) {
        testing = true
        scope.launch {
            val server = open(address)
            try {
                result = when (val health = load { server.health() }) {
                    is Load.Failed -> ConnectionResult(false, failureSentence(health))
                    is Load.Ready -> ConnectionResult(true, strings()(AccountsMsg.CONNECTED, health.value.version))
                    Load.Loading -> null
                }
            } finally {
                server.close()
                testing = false
            }
        }
    }
}
