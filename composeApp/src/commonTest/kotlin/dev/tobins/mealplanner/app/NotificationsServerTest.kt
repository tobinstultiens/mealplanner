package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.WeighInDue
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.accounts.Login
import dev.tobins.mealplanner.app.tracking.WeightsServer
import dev.tobins.mealplanner.app.accounts.LoginExchange
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.accounts.saveSession
import dev.tobins.mealplanner.app.accounts.session
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** What the background check of the notifications asks of the server and does with the answer, with a server that answers what a test says. */
@OptIn(ExperimentalTime::class)
class NotificationsServerTest {
    private val facts = NotificationFacts(date = "2026-11-21", weighIn = WeighInDue("2026-11-12", 9))
    private val url = "https://meals.example.org"

    /** A server that answers [answer] or throws it, remembers that it was asked and whether it was closed. */
    private class FakeServer(val answer: () -> NotificationFacts) : DueServer {
        var asked = 0
        var closed = false
        override var weights: WeightsServer = object : WeightsServer {
            override suspend fun weights() = error("not used")

            override suspend fun setWeight(date: String, kg: Double) = error("not used")
        }

        override suspend fun due(): NotificationFacts {
            asked++
            return answer()
        }

        override fun close() {
            closed = true
        }
    }

    /** An exchange that renews nothing: the made-up provider is never reached, and a test that asks it fails. */
    private fun TestScope.logins(storage: SettingsStorage) =
        LoginExchange(storage, backgroundScope, Login(storage, HttpClient(MockEngine { error("the provider must not be asked") })))

    private fun storageWith(session: Session?) = MemorySettingsStorage().apply { session?.let { saveSession(it) } }

    @Test
    fun aLoggedOutAppOpensNoServer() = runTest {
        var opened = 0

        val answer = askWhatIsDue(storageWith(null), logins(storageWith(null)), url) { _, _ -> opened++; FakeServer { facts } }

        assertNull(answer)
        assertEquals(0, opened)
    }

    @Test
    fun theAnswerIsWhatTheServerSaysAndTheServerIsClosedAfterwards() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { facts }
        var openedWith: Session? = null

        val answer = askWhatIsDue(storage, logins(storage), url) { session, _ -> openedWith = session; server }

        assertEquals(facts, answer)
        assertEquals(Session("access", "refresh", Long.MAX_VALUE), openedWith, "the stored login is the one asked with")
        assertEquals(1, server.asked)
        assertTrue(server.closed)
    }

    @Test
    fun noAnswerTellsNothingAndTheServerIsClosedAllTheSame() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { throw IOException("Unable to resolve host") }

        assertNull(askWhatIsDue(storage, logins(storage), url) { _, _ -> server })

        assertTrue(server.closed)
        assertEquals(Session("access", "refresh", Long.MAX_VALUE), storage.session(), "a failure ends no session")
    }

    @Test
    fun aCancelledCheckIsNotSwallowedAndTheServerIsClosed() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> { askWhatIsDue(storage, logins(storage), url) { _, _ -> server } }

        assertTrue(server.closed)
    }

    @Test
    fun anAnswerForASessionThatChangedWhileAskingIsDropped() = runTest {
        val storage = storageWith(Session("access", "refresh", Long.MAX_VALUE))
        val server = FakeServer { facts.also { storage.saveSession(Session("someone-else", "theirs", Long.MAX_VALUE)) } }

        assertNull(askWhatIsDue(storage, logins(storage), url) { _, _ -> server })

        assertTrue(server.closed)
    }

    // --- Health Connect's weighings, brought in before the check asks (issue 513)

    /** The app's weight log, and the server's answer to what is due: the reminder's day, unless that day has a weighing. */
    private class LogServer(val today: String) : DueServer {
        val logged = mutableListOf<String>()
        var closed = false
        override val weights = object : WeightsServer {
            override suspend fun weights() = WeightLog(logged.map { WeightEntry(it, 80.0, 80.0) }, actualKgPerWeek = null, suggestion = null)

            override suspend fun setWeight(date: String, kg: Double): WeightLog {
                logged += date
                return weights()
            }
        }

        override suspend fun due() = NotificationFacts(today, weighInDay = today.takeIf { it !in logged })

        override fun close() {
            closed = true
        }
    }

    /** Health Connect holding a weighing taken this morning (UTC), allowed to be read in the background as [background] says. */
    private fun healthConnect(background: HealthBackground, access: HealthAccess = HealthAccess.Allowed): HealthWeightSettings {
        val storage = MemorySettingsStorage().also { it.saveHealthWeightOn(true) }
        return HealthWeightSettings(
            storage,
            object : HealthWeightSource {
                override val access = MutableStateFlow(access)
                override val background = MutableStateFlow(background)

                override fun ask() = Unit

                override fun openSettings() = Unit

                override suspend fun weighingsSince(from: Instant) = listOf(HealthWeighing(Instant.parse("2026-11-21T06:30:00Z"), 81.2))
            },
        )
    }

    /** The reminders posted at 09:00 on 21 November (UTC) for [facts], with the switch on. */
    private fun posted(storage: SettingsStorage, facts: NotificationFacts?): List<NotificationKind> {
        val planner = NotificationPlanner(storage, object : Clock {
            override fun now() = Instant.parse("2026-11-21T09:00:00Z")
        }, TimeZone.UTC)
        return planner.due(facts, null, Strings.English).map { it.kind }
    }

    private fun TestScope.ask(health: HealthWeightSettings, server: LogServer): suspend () -> NotificationFacts? {
        val storage = storageWith(Session("a", "r", Long.MAX_VALUE))
        val logins = logins(storage)
        return { askWhatIsDue(storage, logins, url, importInBackground(health)) { _, _ -> server } }
    }

    @Test
    fun aWeighingOfTodayHealthConnectHoldsMeansNoReminderEvenThoughTheAppWasNotOpened() = runTest {
        val server = LogServer("2026-11-21")
        val facts = ask(healthConnect(HealthBackground.Given), server)()

        assertEquals(listOf("2026-11-21"), server.logged, "brought in before the server was asked")
        assertNull(facts?.weighInDay)
        assertEquals(emptyList(), posted(weighInOn(), facts))
        assertTrue(server.closed)
    }

    @Test
    fun withoutThePermissionToReadInTheBackgroundTheCheckPostsAsItWouldWithoutHealthConnect() = runTest {
        for (background in listOf(HealthBackground.NotGiven, HealthBackground.NotOffered)) {
            val server = LogServer("2026-11-21")
            val facts = ask(healthConnect(background), server)()

            assertEquals(emptyList(), server.logged, "nothing was read")
            assertEquals(listOf(NotificationKind.WEIGH_IN), posted(weighInOn(), facts), "$background")
        }
        val refusedWeight = LogServer("2026-11-21")
        assertEquals(listOf(NotificationKind.WEIGH_IN), posted(weighInOn(), ask(healthConnect(HealthBackground.Given, HealthAccess.NotAllowed), refusedWeight)()))
        assertEquals(emptyList(), refusedWeight.logged)
    }

    @Test
    fun aHealthConnectThatCannotBeReadDoesNotStopTheCheck() = runTest {
        val server = LogServer("2026-11-21")
        val broken = healthConnect(HealthBackground.Given, HealthAccess.Allowed)
        val failing = HealthWeightSettings(broken.storage, object : HealthWeightSource by broken.source {
            override suspend fun weighingsSince(from: Instant): List<HealthWeighing> = throw IllegalStateException("not permitted")
        })

        assertEquals(listOf(NotificationKind.WEIGH_IN), posted(weighInOn(), ask(failing, server)()))
    }

    @Test
    fun healthConnectIsNotMadeReadyWhileNoReminderIsWanted() = runTest {
        val storage = storageWith(Session("a", "r", Long.MAX_VALUE))
        val planner = NotificationPlanner(storage, object : Clock {
            override fun now() = Instant.parse("2026-11-21T09:00:00Z")
        }, TimeZone.UTC)
        val engine = MockEngine { respond("""{"date":"2026-11-21"}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) }
        var made = 0
        val health: suspend () -> HealthWeightSettings? = { made++; healthConnect(HealthBackground.Given) }

        assertNull(askWhatIsDueIfWanted(planner, storage, logins(storage), ServerSettings(url), engine, health))
        assertEquals(0, made, "the reminder is off: Health Connect is not asked")

        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        askWhatIsDueIfWanted(planner, storage, logins(storage), ServerSettings(url), engine, health)
        assertEquals(1, made, "the reminder is on: brought in before the server is asked")
    }

    private fun weighInOn() = MemorySettingsStorage().also { it.saveNotificationOn(NotificationKind.WEIGH_IN, true) }
}
