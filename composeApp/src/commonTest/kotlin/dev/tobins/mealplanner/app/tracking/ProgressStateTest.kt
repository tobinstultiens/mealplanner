package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppError
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.dayLabel
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the progress screen loads, sends and shows while that runs or fails, without drawing it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProgressStateTest {
    private val first = WeightEntry("2026-11-10", 80.0, 80.0)
    private val second = WeightEntry("2026-11-12", 79.0, 79.5)
    private val suggestion = TargetSuggestion(currentKcal = 2000, suggestedKcal = 1850, actualKgPerWeek = 0.2, goalKgPerWeek = 0.5)

    private fun logOf(vararg entries: WeightEntry, suggestion: TargetSuggestion? = null) = WeightLog(entries.toList(), actualKgPerWeek = null, suggestion = suggestion)

    private val person = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT)

    private fun profileState(profile: Profile?) = ProfileState(profile, suggested = null, targets = null, maintenanceKcal = null)

    /** A server that keeps a weight log as the real one does, answers after [latency] ms and remembers what it was asked. */
    private class FakeServer(var log: WeightLog) : ProgressServer {
        val asked = mutableListOf<String>()
        var latency = 100L
        var profile: ProfileState = ProfileState(null, null, null, null)
        val savedProfiles = mutableListOf<Profile>()

        /** The call, by its name, that fails with this; the others go on answering. */
        val failing = mutableMapOf<String, Exception>()
            /** The calls, by name, that are made but answered after the client's limit, which fails them as it does on every platform. */
            val tooLate = mutableSetOf<String>()

        private suspend fun <T> call(name: String, answer: () -> T): T {
            asked += name
            delay(latency)
            failing[name]?.let { throw it }
            return answer().also { if (name in tooLate) throw HttpRequestTimeoutException("http://server/$name", 30_000) }
        }

        override suspend fun weights() = call("weights") { log }
        override suspend fun setWeight(date: String, kg: Double) = call("set $date $kg") {
            val entry = WeightEntry(date, kg, kg)
            log = log.copy(entries = (log.entries.filter { it.date != date } + entry).sortedBy { it.date })
            log
        }
        override suspend fun deleteWeight(date: String) = call("delete $date") {
            log = log.copy(entries = log.entries.filter { it.date != date })
            log
        }
        override suspend fun profile() = call("profile") { profile }
        override suspend fun saveProfile(profile: Profile) = call("save profile") {
            savedProfiles += profile
            ProfileState(profile, null, null, null).also { this.profile = it }
        }
    }

    private class Screen(
        val server: FakeServer,
        val state: ProgressState,
        val said: MutableList<String>,
        val offered: MutableList<String>,
        val memory: ScreenMemory,
    ) {
        /** What the person does with the Undo offered: tap it. */
        var tapsUndo = false
    }

    /** A screen whose [say] shows each sentence for 4 seconds, as a snackbar does, and whose Undo is tapped or not as the test says. */
    private fun TestScope.screen(server: FakeServer, memory: ScreenMemory = ScreenMemory()): Screen {
        val said = mutableListOf<String>()
        val offered = mutableListOf<String>()
        lateinit var screen: Screen
        val state = ProgressState(
            server, this, memory, { Strings.English },
            say = { said += it; delay(4000) },
            offerUndo = { offered += it; delay(1000); screen.tapsUndo },
        )
        screen = Screen(server, state, said, offered, memory)
        return screen
    }

    private fun ProgressState.shown() = (log as Load.Ready).value

    @Test
    fun theLogLoadsAndIsKeptForTheScreenThatComesBack() = runTest {
        val screen = screen(FakeServer(logOf(first, second)))
        assertEquals(Load.Loading, screen.state.log)

        screen.state.refresh()

        assertEquals(logOf(first, second), screen.state.shown())
        assertEquals(listOf("weights"), screen.server.asked)
        // A screen that comes back starts from what was shown, and asks again behind it.
        assertEquals(logOf(first, second), screen(screen.server, screen.memory).state.shown())
    }

    @Test
    fun aLogThatCannotBeLoadedAtAllIsShownAsFailedAndLoadsAgainOnRetry() = runTest {
        val server = FakeServer(logOf(first)).apply { failing["weights"] = AppError("Set up your profile first.") }
        val screen = screen(server)

        screen.state.refresh()
        assertEquals(Load.Failed("Set up your profile first."), screen.state.log)
        assertEquals(0, screen.state.reloads)

        server.failing.clear()
        screen.state.reload()
        screen.state.refresh()

        assertEquals(1, screen.state.reloads)
        assertEquals(logOf(first), screen.state.shown())
    }

    @Test
    fun aFailedRefreshKeepsTheLogShownAndSaysSoBesideIt() = runTest {
        val server = FakeServer(logOf(first))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["weights"] = IOException("Unable to resolve host")

        screen.state.refresh()

        assertEquals(logOf(first), screen.state.shown())
        assertTrue(screen.state.loaded.refreshFailed)
        assertTrue(screen.said.isEmpty(), "the line at the bottom says it, not a snackbar")
    }

    @Test
    fun aWeighInIsSentForItsDayAndTheLogTheServerAnswersIsShown() = runTest {
        val screen = screen(FakeServer(logOf(first)))
        screen.state.refresh()

        screen.state.saveWeight("2026-11-12", 79.0)
        advanceUntilIdle()

        assertEquals(listOf("weights", "set 2026-11-12 79.0"), screen.server.asked)
        assertEquals(listOf(first.date, second.date), screen.state.shown().entries.map { it.date })
        assertTrue(screen.said.isEmpty())
    }

    @Test
    fun aFailedWeighInSaysSoAndKeepsTheLogShown() = runTest {
        val server = FakeServer(logOf(first))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["set 2026-11-12 79.0"] = AppError("That weight is out of range")

        screen.state.saveWeight("2026-11-12", 79.0)
        advanceUntilIdle()

        assertEquals(listOf("That weight is out of range."), screen.said)
        assertEquals(logOf(first), screen.state.shown())
    }

    @Test
    fun aWeighInChangedBeforeTheLogLoadedShowsItsAnswer() = runTest {
        val screen = screen(FakeServer(logOf(first)))

        screen.state.saveWeight("2026-11-12", 79.0)
        advanceUntilIdle()

        assertEquals(listOf(first.date, second.date), screen.state.shown().entries.map { it.date })
    }

    @Test
    fun aRemovedWeighInIsShownGoneAndNamedWithItsDayInAnOfferToPutItBack() = runTest {
        val screen = screen(FakeServer(logOf(first, second)))
        screen.state.refresh()

        screen.state.remove(second)
        advanceUntilIdle()

        assertEquals(listOf("weights", "delete ${second.date}"), screen.server.asked, "not tapped: nothing is put back")
        assertEquals(listOf(first.date), screen.state.shown().entries.map { it.date })
        assertEquals(listOf("Weigh-in of ${dayLabel(second.date, Strings.English.locale)} removed"), screen.offered)
        assertFalse(screen.state.keptProfileWeight)
    }

    @Test
    fun undoPutsTheWeighInBackForItsDayWithItsValue() = runTest {
        val screen = screen(FakeServer(logOf(first, second)))
        screen.state.refresh()
        screen.tapsUndo = true

        screen.state.remove(second)
        advanceUntilIdle()

        assertEquals(listOf("weights", "delete ${second.date}", "set ${second.date} ${second.kg}"), screen.server.asked)
        assertEquals(listOf(first.date, second.date), screen.state.shown().entries.map { it.date })
    }

    @Test
    fun aFailedRemovalSaysSoAndOffersNoUndo() = runTest {
        val server = FakeServer(logOf(first, second))
        val screen = screen(server)
        screen.state.refresh()
        server.failing["delete ${second.date}"] = IOException("Unable to resolve host")

        screen.state.remove(second)
        advanceUntilIdle()

        assertEquals(1, screen.said.size)
        assertTrue(screen.offered.isEmpty())
        assertEquals(listOf(first.date, second.date), screen.state.shown().entries.map { it.date })
        assertFalse(screen.state.keptProfileWeight)
    }

    @Test
    fun removingTheOnlyWeighInSaysTheProfileKeepsItsWeightUntilANewOneIsSaved() = runTest {
        val screen = screen(FakeServer(logOf(first)))
        screen.state.refresh()

        screen.state.remove(first)
        advanceUntilIdle()
        assertTrue(screen.state.keptProfileWeight)
        assertEquals(emptyList(), screen.state.shown().entries)

        screen.state.saveWeight("2026-11-13", 78.0)
        advanceUntilIdle()
        assertFalse(screen.state.keptProfileWeight)
    }

    @Test
    fun undoingTheRemovalOfTheOnlyWeighInTakesTheNoteAway() = runTest {
        val screen = screen(FakeServer(logOf(first)))
        screen.state.refresh()
        screen.tapsUndo = true

        screen.state.remove(first)
        advanceUntilIdle()

        assertFalse(screen.state.keptProfileWeight)
        assertEquals(listOf(first.date), screen.state.shown().entries.map { it.date })
    }

    @Test
    fun acceptingASuggestionSetsTheCalorieTargetOfTheProfileSaysSoAndLoadsAgainAfterTheSentenceIsGone() = runTest {
        val server = FakeServer(logOf(first, second, suggestion = suggestion)).apply { this.profile = profileState(person) }
        val screen = screen(server)
        screen.state.refresh()

        screen.state.accept(suggestion)
        advanceUntilIdle()

        assertEquals(listOf("weights", "profile", "save profile"), server.asked)
        assertEquals(listOf(person.copy(kcalOverride = 1850)), server.savedProfiles)
        assertEquals(listOf("Calorie target is now 1850 kcal"), screen.said)
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun theReloadWaitsForTheSentenceToGo() = runTest {
        val server = FakeServer(logOf(first)).apply { this.profile = profileState(person) }
        val screen = screen(server)

        screen.state.accept(suggestion)
        delay(1000)
        assertEquals(1, screen.said.size)
        assertEquals(0, screen.state.reloads, "the sentence is still shown")
        advanceUntilIdle()
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun aSuggestionThatCannotBeAcceptedSaysSoAndLoadsAgain() = runTest {
        val server = FakeServer(logOf(first)).apply { this.profile = profileState(person); failing["save profile"] = IOException("Unable to resolve host") }
        val screen = screen(server)

        screen.state.accept(suggestion)
        advanceUntilIdle()

        assertEquals(listOf("Could not change the target"), screen.said)
        assertEquals(1, screen.state.reloads)
    }

    @Test
    fun aSuggestionWithoutAProfileSendsNothingAndSaysSo() = runTest {
        val server = FakeServer(logOf(first))
        val screen = screen(server)

        screen.state.accept(suggestion)
        advanceUntilIdle()

        assertEquals(listOf("profile"), server.asked)
        assertEquals(listOf("Could not change the target"), screen.said)
    }

    @Test
    fun aWeighInTheServerSavedWithoutAnAnswerInTimeIsNotSaidToHaveFailedAndTheLogIsAskedForAgain() = runTest {
        val server = FakeServer(logOf())
        val screen = screen(server)
        screen.state.refresh()
        server.asked.clear()
        // The server saves it, but answers after the app's 30 seconds (issue 437).
        server.tooLate += "set 2026-11-18 80.5"

        screen.state.saveWeight("2026-11-18", 80.5)
        advanceUntilIdle()

        assertEquals(listOf("set 2026-11-18 80.5", "weights", "weights"), server.asked)
        assertEquals(listOf(80.5), screen.state.shown().entries.map { it.kg }, "the log as the server has it")
        assertEquals(listOf("No answer from the server. This page shows what is saved now."), screen.said)
    }
}
