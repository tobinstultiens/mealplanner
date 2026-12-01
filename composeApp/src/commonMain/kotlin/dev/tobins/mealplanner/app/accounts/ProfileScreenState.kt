package dev.tobins.mealplanner.app.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the profile screen loads, sends and shows while that runs or fails; the composable draws what is here and tells it
 * what the person did. A plain class in the screen's own [scope], as [dev.tobins.mealplanner.app.prices.OffersScreenState]
 * is. The form being typed, and what it was loaded as, stay with the composable: they are what the person is doing, and a
 * re-created activity keeps them.
 *
 * The profile is not kept for the next visit: the screen starts with the spinner each time.
 */
internal class ProfileScreenState(
    private val server: ProfileServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** What the screen shows: the spinner, the profile with its targets, or why there is none. */
    var profile: Load<ProfileState> by mutableStateOf(Load.Loading)
        private set

    /** How often the profile is to be loaded again: when the person asked to retry. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /**
     * Loads the profile behind the spinner. [onLoaded] is given a profile that was loaded before it is shown, so that the
     * form is filled before its fields are, and nothing typed in the first moment is overwritten.
     */
    suspend fun fetch(onLoaded: (ProfileState) -> Unit) {
        profile = Load.Loading
        val result = load { server.profile() }
        if (result is Load.Ready) onLoaded(result.value)
        profile = result
    }

    /**
     * Saves [draft] and shows the profile and targets the server answers; [onSaved] tells the form that what it holds is
     * saved. A failure is said with [say] and keeps what was shown.
     */
    fun save(draft: Profile, onSaved: () -> Unit) {
        scope.launch {
            when (val result = load { server.saveProfile(draft) }) {
                is Load.Ready -> {
                    profile = result
                    onSaved()
                    say(strings()(AccountsMsg.PROFILE_SAVED))
                }
                is Load.Failed -> say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                Load.Loading -> Unit
            }
        }
    }
}
