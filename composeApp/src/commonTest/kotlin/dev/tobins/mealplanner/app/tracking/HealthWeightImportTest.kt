package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.HealthAccess
import dev.tobins.mealplanner.app.HealthBackground
import dev.tobins.mealplanner.app.HealthWeighing
import dev.tobins.mealplanner.app.HealthWeightSettings
import dev.tobins.mealplanner.app.HealthWeightSource
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.healthWeightDaysDone
import dev.tobins.mealplanner.app.logOut
import dev.tobins.mealplanner.app.saveHealthWeightOn
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The rules of the import of Health Connect's weighings (issue 506), with a reader and a server that are faked. */
@OptIn(ExperimentalTime::class)
class HealthWeightImportTest {
    /** Health Connect: what it holds, what it was asked for and what the app asked of it. */
    private class FakeSource(access: HealthAccess = HealthAccess.Allowed) : HealthWeightSource {
        override val access = MutableStateFlow(access)
        override val background = MutableStateFlow(HealthBackground.Given)
        val holds = mutableListOf<HealthWeighing>()
        val reads = mutableListOf<Instant>()
        var failing = false

        override fun ask() = Unit

        override fun openSettings() = Unit

        override suspend fun weighingsSince(from: Instant): List<HealthWeighing> {
            reads += from
            if (failing) throw IllegalStateException("Health Connect does not answer")
            return holds.filter { it.at >= from }
        }
    }

    /** The weight log as the real server keeps it: one weighing a day, and what it was sent. */
    private class FakeServer : WeightsServer {
        var entries = emptyList<WeightEntry>()
        val sent = mutableListOf<Pair<String, Double>>()
        var failFor: String? = null

        private fun log() = WeightLog(entries, actualKgPerWeek = null, suggestion = null)

        override suspend fun weights() = log()

        override suspend fun setWeight(date: String, kg: Double): WeightLog {
            if (date == failFor) throw HttpRequestTimeoutException("http://server/api/weights/$date", 30_000)
            sent += date to kg
            entries = (entries.filter { it.date != date } + WeightEntry(date, kg, kg)).sortedBy { it.date }
            return log()
        }

        /** The person removes a weighing in the app. */
        fun remove(date: String) {
            entries = entries.filter { it.date != date }
        }
    }

    private val storage = MemorySettingsStorage().also { it.saveHealthWeightOn(true) }
    private val source = FakeSource()
    private val server = FakeServer()

    /** Wednesday 18 November 2026, 09:00 in UTC. */
    private var now = Instant.parse("2026-11-18T09:00:00Z")

    private fun import(zone: TimeZone = TimeZone.UTC, from: FakeSource = source) = HealthWeightImport(
        HealthWeightSettings(storage, from),
        server,
        object : Clock {
            override fun now() = now
        },
        { zone },
    )

    private fun weighed(at: String, kg: Double) {
        source.holds += HealthWeighing(Instant.parse(at), kg)
    }

    private fun typed(date: String, kg: Double) = WeightEntry(date, kg, kg)

    @Test
    fun aWeighingHealthConnectHoldsFillsADayThatHasNone() = runTest {
        weighed("2026-11-17T07:30:00Z", 81.4)

        assertEquals(1, import().run())

        assertEquals(listOf("2026-11-17" to 81.4), server.sent)
    }

    @Test
    fun aDayThatHasAWeighingIsLeftAlone() = runTest {
        server.entries = listOf(typed("2026-11-17", 80.0))
        weighed("2026-11-17T07:30:00Z", 81.4)
        weighed("2026-11-16T07:30:00Z", 82.0)

        assertEquals(1, import().run())

        assertEquals(listOf("2026-11-16" to 82.0), server.sent)
        assertEquals(80.0, server.entries.single { it.date == "2026-11-17" }.kg)
    }

    @Test
    fun ofSeveralWeighingsOnADayTheFirstCounts() = runTest {
        // Listed out of order: the first of the day is the earliest, not the first Health Connect names.
        weighed("2026-11-17T20:10:00Z", 82.0)
        weighed("2026-11-17T06:45:00Z", 81.0)
        weighed("2026-11-17T12:00:00Z", 81.5)

        import().run()

        assertEquals(listOf("2026-11-17" to 81.0), server.sent)
    }

    @Test
    fun theFirstImportReachesBack30Days() = runTest {
        weighed("2026-10-19T08:00:00Z", 83.0)
        weighed("2026-10-18T08:00:00Z", 84.0)

        import().run()

        // 30 days before Wednesday 18 November is Monday 19 October, from the start of that day.
        assertEquals(listOf(Instant.parse("2026-10-19T00:00:00Z")), source.reads)
        assertEquals(listOf("2026-10-19" to 83.0), server.sent)
    }

    @Test
    fun aWeighingRemovedInTheAppDoesNotComeBack() = runTest {
        weighed("2026-11-16T07:00:00Z", 82.0)
        weighed("2026-11-17T07:00:00Z", 81.0)
        import().run()
        server.remove("2026-11-17")
        server.sent.clear()
        now = Instant.parse("2026-11-18T18:00:00Z")

        assertEquals(0, import().run())

        assertEquals(emptyList(), server.sent)
        assertEquals(listOf("2026-11-16"), server.entries.map { it.date })
    }

    @Test
    fun aTypedWeighingRemovedLaterDoesNotLetHealthConnectFillItEither() = runTest {
        server.entries = listOf(typed("2026-11-17", 80.0))
        weighed("2026-11-17T07:30:00Z", 81.4)
        import().run()
        server.remove("2026-11-17")

        import().run()

        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun aWeighingHandedOverLaterStillComesIn() = runTest {
        weighed("2026-11-16T07:00:00Z", 82.0)
        import().run()
        server.sent.clear()
        // The scale's app syncs this morning's weighing hours after it was taken, and one of yesterday's a day late.
        now = Instant.parse("2026-11-18T14:00:00Z")
        weighed("2026-11-18T07:15:00Z", 81.0)
        weighed("2026-11-17T07:15:00Z", 81.6)

        assertEquals(2, import().run())

        assertEquals(listOf("2026-11-17" to 81.6, "2026-11-18" to 81.0), server.sent)
    }

    @Test
    fun aDayIsBroughtInOnce() = runTest {
        weighed("2026-11-17T07:30:00Z", 81.4)
        import().run()
        server.sent.clear()

        assertEquals(0, import().run())

        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun anImportThatFailedHalfWayKeepsWhatWasBroughtInAndTriesTheRestAgain() = runTest {
        weighed("2026-11-15T07:00:00Z", 82.0)
        weighed("2026-11-16T07:00:00Z", 81.5)
        weighed("2026-11-17T07:00:00Z", 81.0)
        server.failFor = "2026-11-16"

        assertEquals(1, import().run())
        assertEquals(listOf("2026-11-15"), storage.healthWeightDaysDone().toList())

        server.failFor = null
        assertEquals(2, import().run())
        assertEquals(listOf("2026-11-15" to 82.0, "2026-11-16" to 81.5, "2026-11-17" to 81.0), server.sent)
    }

    @Test
    fun aDayTheServerDidNotAcceptIsNotDoneAndIsTriedAtTheNextRun() = runTest {
        weighed("2026-11-17T07:30:00Z", 81.4)
        server.failFor = "2026-11-17"

        assertEquals(0, import().run())
        assertEquals(emptySet(), storage.healthWeightDaysDone())

        server.failFor = null
        assertEquals(1, import().run())
        assertEquals(listOf("2026-11-17" to 81.4), server.sent)
    }

    @Test
    fun healthConnectNotAnsweringChangesNothingAndIsTriedAgain() = runTest {
        weighed("2026-11-17T07:30:00Z", 81.4)
        source.failing = true
        assertEquals(0, import().run())

        source.failing = false
        assertEquals(1, import().run())
    }

    @Test
    fun theDaysAreTheDevicesOwn() = runTest {
        // 23:30 UTC on the 17th is already the 18th at +02:00.
        weighed("2026-11-17T23:30:00Z", 81.4)

        import(UtcOffset(hours = 2).asTimeZone()).run()

        assertEquals(listOf("2026-11-18" to 81.4), server.sent)
        assertEquals(listOf(Instant.parse("2026-10-18T22:00:00Z")), source.reads)
    }

    @Test
    fun aWeightIsSentToOneDecimalAndOnlyIfItCouldBeAWeighing() = runTest {
        weighed("2026-11-15T07:00:00Z", 81.26)
        weighed("2026-11-16T07:00:00Z", 3.4)
        weighed("2026-11-17T07:00:00Z", 81.0)
        weighed("2026-11-19T07:00:00Z", 80.0)

        import().run()

        // The 16th has nothing a person could weigh; the 19th is tomorrow.
        assertEquals(listOf("2026-11-15" to 81.3, "2026-11-17" to 81.0), server.sent)
    }

    @Test
    fun theDaysDoneBeforeTheWindowAreForgotten() = runTest {
        weighed("2026-11-17T07:00:00Z", 81.0)
        import().run()
        now = Instant.parse("2026-12-30T09:00:00Z")

        import().run()

        assertEquals(emptyList(), storage.healthWeightDaysDone().toList())
    }

    @Test
    fun loggingOutForgetsTheDaysDone() = runTest {
        weighed("2026-11-17T07:00:00Z", 81.0)
        import().run()
        assertTrue(storage.healthWeightDaysDone().isNotEmpty())

        storage.logOut()

        assertEquals(emptySet(), storage.healthWeightDaysDone())
    }

    @Test
    fun withTheSwitchOffNothingIsReadAndNothingIsSent() = runTest {
        weighed("2026-11-17T07:30:00Z", 81.4)
        storage.saveHealthWeightOn(false)

        assertEquals(0, import().run())

        assertEquals(emptyList(), source.reads)
        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun withTheSwitchOnAndThePermissionRefusedNothingIsReadAndNothingIsSent() = runTest {
        val refused = FakeSource(HealthAccess.NotAllowed)
        refused.holds += HealthWeighing(Instant.parse("2026-11-17T07:30:00Z"), 81.4)

        assertEquals(0, import(from = refused).run())

        assertEquals(emptyList(), refused.reads)
        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun whereThereIsNoHealthConnectNothingIsReadAndNothingIsSent() = runTest {
        val missing = FakeSource(HealthAccess.Missing)

        assertEquals(0, import(from = missing).run())

        assertEquals(emptyList(), missing.reads)
        assertEquals(emptyList(), server.sent)
    }

    @Test
    fun theImportFollowsThePermissionWhenItIsGivenLater() = runTest {
        val later = FakeSource(HealthAccess.NotAllowed)
        later.holds += HealthWeighing(Instant.parse("2026-11-17T07:30:00Z"), 81.4)
        assertEquals(0, import(from = later).run())

        later.access.value = HealthAccess.Allowed

        assertEquals(1, import(from = later).run())
    }
}
