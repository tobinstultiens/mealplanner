package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.failureSentence
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the profile screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileScreenStateTest {
    private val person = Profile(70.0, 175.0, 40, Sex.FEMALE, ActivityLevel.MODERATE)
    private val changed = person.copy(weightKg = 68.5, goalKgPerWeek = 0.25)

    private fun stateOf(profile: Profile?) = ProfileState(profile, suggested = null, targets = null, maintenanceKcal = 2100)

    /** A server that keeps one profile as the real one does, answers after 100 ms and remembers each call by its name. */
    private class FakeServer(var profile: Profile?) : ProfileServer {
        val asked = mutableListOf<String>()
        val failing = mutableMapOf<String, Exception>()
        val saved = mutableListOf<Profile>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(100)
            failing[name]?.let { throw it }
            return answer()
        }

        override suspend fun profile() = call("profile") { ProfileState(profile, null, null, 2100) }
        override suspend fun saveProfile(profile: Profile) = call("save") {
            saved += profile
            this.profile = profile
            ProfileState(profile, null, null, 2000)
        }
    }

    private class Screen(val state: ProfileScreenState, val said: MutableList<String>)

    /** A screen whose [say] shows each sentence for 4 seconds, as a snackbar does. */
    private fun TestScope.screen(server: FakeServer): Screen {
        val said = mutableListOf<String>()
        return Screen(ProfileScreenState(server, this, { Strings.English }) { said += it; delay(4000) }, said)
    }

    private val Screen.shown get() = (state.profile as Load.Ready).value

    @Test
    fun theProfileLoadsBehindTheSpinnerAndTheFormIsFilledBeforeItIsShown() = runTest {
        val server = FakeServer(person)
        val screen = screen(server)
        assertEquals(Load.Loading, screen.state.profile)
        var shownWhenFilled: Load<ProfileState>? = null
        var filledWith: ProfileState? = null

        screen.state.fetch { filledWith = it; shownWhenFilled = screen.state.profile }

        assertEquals(stateOf(person), screen.shown)
        assertEquals(stateOf(person), filledWith)
        assertEquals(Load.Loading, shownWhenFilled, "the form is filled while the spinner still shows")
        assertEquals(listOf("profile"), server.asked)
    }

    @Test
    fun anAccountWithoutAProfileLoadsAnEmptyOne() = runTest {
        val screen = screen(FakeServer(null))
        var filledWith: ProfileState? = null

        screen.state.fetch { filledWith = it }

        assertEquals(stateOf(null), filledWith)
        assertEquals(stateOf(null), screen.shown)
    }

    @Test
    fun aProfileThatCannotBeLoadedIsShownAsFailedFillsNothingAndLoadsAgainOnRetry() = runTest {
        val server = FakeServer(person).apply { failing["profile"] = AppError("Not now") }
        val screen = screen(server)
        var fills = 0

        screen.state.fetch { fills++ }
        assertEquals(Load.Failed("Not now"), screen.state.profile)
        assertEquals(0, fills)

        server.failing.clear()
        screen.state.reload()
        screen.state.fetch { fills++ }

        assertEquals(1, screen.state.reloads)
        assertEquals(1, fills)
        assertEquals(stateOf(person), screen.shown)
    }

    @Test
    fun loadingAgainShowsTheSpinnerAgainUntilTheAnswerComes() = runTest {
        val server = FakeServer(person)
        val screen = screen(server)
        screen.state.fetch { }

        launch { screen.state.fetch { } }
        runCurrent()
        assertEquals(Load.Loading, screen.state.profile)
        advanceUntilIdle()

        assertEquals(stateOf(person), screen.shown)
        assertEquals(listOf("profile", "profile"), server.asked)
    }

    @Test
    fun savingSendsTheProfileShowsTheTargetsTheServerAnswersAndTellsTheFormItIsSaved() = runTest {
        val server = FakeServer(person)
        val screen = screen(server)
        screen.state.fetch { }
        var saved = 0

        screen.state.save(changed) { saved++ }
        advanceUntilIdle()

        assertEquals(listOf(changed), server.saved)
        assertEquals(ProfileState(changed, null, null, 2000), screen.shown)
        assertEquals(1, saved)
        assertEquals(listOf("Profile saved"), screen.said)
    }

    @Test
    fun savingLeavesTheStoredValuesOfWhatTheScreenNoLongerShowsAsTheyWere() = runTest {
        // What only the planner and the recipe generator read is off the screen (issue 478); the form sends their defaults.
        val stored = person.copy(likes = listOf("Korean"), dislikes = listOf("mushroom"), minPortions = 0.5, maxPortions = 2.0, priority = PlanPriority.PRICE)
        val server = FakeServer(stored)
        val screen = screen(server)
        screen.state.fetch { }

        screen.state.save(changed) { }
        advanceUntilIdle()

        val sent = server.saved.single()
        assertEquals(changed.weightKg to changed.goalKgPerWeek, sent.weightKg to sent.goalKgPerWeek, "what the form shows is saved")
        assertEquals(
            listOf(listOf("Korean"), listOf("mushroom")) to Triple(0.5, 2.0, PlanPriority.PRICE),
            listOf(sent.likes, sent.dislikes) to Triple(sent.minPortions, sent.maxPortions, sent.priority),
        )
    }

    @Test
    fun aFailedSaveSaysSoKeepsWhatWasShownAndLeavesTheFormUnsaved() = runTest {
        val server = FakeServer(person).apply { failing["save"] = AppError("That weight is out of range") }
        val screen = screen(server)
        screen.state.fetch { }
        var saved = 0

        screen.state.save(changed) { saved++ }
        advanceUntilIdle()

        assertEquals(listOf(failureSentence(Load.Failed("That weight is out of range"), CommonMsg.SAVE_FAILED)), screen.said)
        assertEquals(stateOf(person), screen.shown)
        assertEquals(0, saved)
        assertTrue(server.saved.isEmpty())
    }

    @Test
    fun aSaveWithoutAnAnswerInTimeSaysItMayHaveBeenSaved() = runTest {
        // No answer within the app's 30 seconds: the server may have saved it all the same (issue 437).
        val server = FakeServer(person).apply { failing["save"] = HttpRequestTimeoutException("http://server/api/profile", 30_000) }
        val screen = screen(server)
        screen.state.fetch { }

        screen.state.save(changed) { }
        advanceUntilIdle()

        assertEquals(listOf("No answer from the server. It may have been saved all the same."), screen.said)
    }

    @Test
    fun aSaveThatCouldNotConnectIsSaidAsNotReachedNotAsMaybeSaved() = runTest {
        val server = FakeServer(person).apply { failing["save"] = ConnectTimeoutException("Connect timeout has expired", null) }
        val screen = screen(server)
        screen.state.fetch { }

        screen.state.save(changed) { }
        advanceUntilIdle()

        assertEquals(listOf("Could not save: the server could not be reached."), screen.said)
    }
}
