package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * What the background check posts (issue 225): a newer release and the reminder to weigh in (issue 504), by switch, window
 * and what was told already; when the server says a weigh-in is due is its own tests.
 */
@OptIn(ExperimentalTime::class)
class NotificationsTest {
    private val storage = MemorySettingsStorage()
    private val en = Strings.English
    private val update = AppUpdate("0.1.9", "", "", "")

    /** A weigh-in due on the phone's Saturday 21 November: the day has no weighing. */
    private val weighIn = NotificationFacts(date = "2026-11-21", weighInDay = "2026-11-21")

    /** A planner whose device clock shows [time] (`HH:MM`) on [day]; in UTC, the zone every platform knows. */
    private fun at(time: String, day: String = "2026-11-21") = NotificationPlanner(
        storage,
        object : Clock {
            override fun now() = Instant.parse("${day}T$time:00Z")
        },
        TimeZone.UTC,
    )

    /** Posts what is due at [time] on [day] for [newer] and [facts] and says which kinds were told. */
    private fun postAt(time: String, day: String = "2026-11-21", newer: AppUpdate? = update, facts: NotificationFacts? = null): List<NotificationKind> {
        val planner = at(time, day)
        return planner.due(facts, newer, en).onEach(planner::told).map { it.kind }
    }

    @Test
    fun theUpdateIsOnUntilSwitchedOffAndTheWeighInIsOffUntilSwitchedOn() {
        assertEquals(listOf(NotificationKind.UPDATE, NotificationKind.WEIGH_IN), NotificationKind.entries)
        assertEquals(listOf(NotificationKind.UPDATE), NotificationKind.entries.filter(storage::notificationOn))
        storage.saveNotificationOn(NotificationKind.UPDATE, false)
        assertEquals(emptyList(), postAt("09:00"))
    }

    @Test
    fun theWeighInIsDueWhenTheServerSaysSoInItsWindowAndNeverWhenSwitchedOff() {
        assertEquals(emptyList(), at("09:00").due(weighIn, null, en), "off by default")
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        assertEquals(emptyList(), at("07:59").due(weighIn, null, en))
        assertEquals(listOf(NotificationKind.WEIGH_IN), at("08:00").due(weighIn, null, en).map { it.kind })
        assertEquals(listOf(NotificationKind.WEIGH_IN), at("21:59").due(weighIn, null, en).map { it.kind })
        assertEquals(emptyList(), at("22:00").due(weighIn, null, en))
        assertEquals(emptyList(), at("09:00").due(NotificationFacts("2026-11-21"), null, en), "none due")
        assertEquals(emptyList(), at("09:00").due(null, null, en), "no answer from the server")

        storage.saveNotificationOn(NotificationKind.WEIGH_IN, false)
        assertEquals(emptyList(), at("09:00").due(weighIn, null, en))
        assertEquals(emptyList(), postAt("09:00", facts = weighIn, newer = null), "switched off again: never")
    }

    @Test
    fun theServerIsAskedOnlyWhenTheWeighInCouldBePosted() {
        assertFalse(at("09:00").wantsFacts(), "only the update is on, which GitHub tells")
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        assertFalse(at("07:59").wantsFacts())
        assertTrue(at("08:00").wantsFacts())
        assertFalse(at("22:00").wantsFacts())
    }

    @Test
    fun theWeighInIsToldOnceADayOnEveryDayWithoutAWeighing() {
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        assertEquals(listOf(NotificationKind.WEIGH_IN), postAt("09:00", newer = null, facts = weighIn))
        assertEquals(emptyList(), postAt("13:00", newer = null, facts = weighIn), "told today")
        assertEquals(emptyList(), postAt("21:00", newer = null, facts = weighIn), "told today")
        val next = NotificationFacts("2026-11-22", weighInDay = "2026-11-22")
        assertEquals(listOf(NotificationKind.WEIGH_IN), postAt("08:00", "2026-11-22", null, next), "the next day, whatever the days before")
    }

    @Test
    fun aDayWithAWeighingGetsNoWeighInAndTheAppAsksAboutItsOwnDay() {
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        assertEquals(emptyList(), postAt("09:00", newer = null, facts = NotificationFacts("2026-11-21")), "the server named no day: weighed")
        // A phone at UTC+11 (Sydney) at 09:00 on the 22nd, when the server's day (UTC) is still the 21st: the phone's day is what the server
        // is asked about and what is remembered as told.
        val phone = NotificationPlanner(storage, object : Clock {
            override fun now() = Instant.parse("2026-11-21T22:00:00Z")
        }, UtcOffset(hours = 11).asTimeZone())
        assertEquals("2026-11-22", phone.today())
        assertTrue(phone.wantsFacts())
        val serverOnTheDayBefore = NotificationFacts("2026-11-21", weighInDay = "2026-11-22")
        assertEquals(listOf("2026-11-22"), phone.due(serverOnTheDayBefore, null, en).map { it.toldAs })
    }

    @Test
    fun aSwitchedOffWeighInIsNeitherPostedNorRememberedAsTold() {
        assertEquals(emptyList(), postAt("09:00", newer = null, facts = weighIn))
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        assertEquals(listOf(NotificationKind.WEIGH_IN), postAt("09:30", newer = null, facts = weighIn), "turned on the same morning: told then")
    }

    @Test
    fun theWeighInIsWordedInTheAppsLanguageAndOpensProgress() {
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        val english = at("09:00").due(weighIn, null, en).single()
        assertEquals("Time for a weigh-in" to "No weigh-in yet today.", english.title to english.text)
        assertEquals(Route.TabRoute(Tab.PROGRESS), english.opening)
        val dutch = at("09:00").due(weighIn, null, Strings.Dutch).single()
        assertEquals("Tijd om te wegen" to "Vandaag nog niet gewogen.", dutch.title to dutch.text)
    }

    @Test
    fun itWaitsForTheMorningAndNothingComesAtNight() {
        assertEquals(emptyList(), at("07:59").due(null, update, en))
        assertEquals(listOf("0.1.9"), at("08:00").due(null, update, en).map { it.toldAs })
        assertEquals(listOf("0.1.9"), at("21:59").due(null, update, en).map { it.toldAs })
        assertEquals(emptyList(), at("22:00").due(null, update, en))
        assertEquals(emptyList(), at("03:00").due(null, update, en))
    }

    @Test
    fun withoutANewerReleaseNothingIsTold() {
        assertEquals(emptyList(), postAt("09:00", newer = null))
    }

    @Test
    fun eachVersionIsToldOnce() {
        assertEquals(listOf(NotificationKind.UPDATE), postAt("09:00"))
        assertEquals(emptyList(), postAt("13:00"), "told already")
        assertEquals(emptyList(), postAt("09:00", "2026-11-22"), "nor the next day")
        assertEquals(listOf(NotificationKind.UPDATE), postAt("09:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")), "a newer version")
    }

    @Test
    fun theUpdateOpensTheAppAsItIs() {
        assertNull(at("09:00").due(null, update, en).single().opening)
    }

    @Test
    fun theVersionTheOldUpdateCheckToldIsNotToldAgain() {
        at("09:00").toldBefore(NotificationKind.UPDATE, "0.1.9")
        assertEquals(emptyList(), postAt("09:00"), "0.1.9 was told before the upgrade")
        assertEquals(listOf(NotificationKind.UPDATE), postAt("09:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")))
        // Taken over only while nothing was told since: an older version from the old check changes nothing.
        at("09:00").toldBefore(NotificationKind.UPDATE, "0.1.9")
        assertEquals(emptyList(), postAt("10:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")))
    }

    @Test
    fun aSwitchedOffUpdateIsNeitherPostedNorRememberedAsTold() {
        storage.saveNotificationOn(NotificationKind.UPDATE, false)
        assertEquals(emptyList(), postAt("09:00"))
        storage.saveNotificationOn(NotificationKind.UPDATE, true)
        assertEquals(listOf(NotificationKind.UPDATE), postAt("09:30"), "turned on the same morning: told then")
    }

    @Test
    fun theTextSaysTheVersionInTheAppsLanguage() {
        val english = at("09:00").due(null, update, en).single()
        assertEquals("Meal planner 0.1.9 is available" to "Tap to update.", english.title to english.text)
        val dutch = at("09:00").due(null, update, Strings.Dutch).single()
        assertEquals("Meal planner 0.1.9 is beschikbaar" to "Tik om bij te werken.", dutch.title to dutch.text)
    }

    @Test
    fun everyWindowGetsARunWhateverThePhaseOfThePeriodicOne() {
        assertEquals(listOf(8), NotificationWindows.openingHours)
        // Starting at any minute of a day, the chain of runs (each asking for the next) has one just after every opening, on the days after too.
        val start = Instant.parse("2026-11-21T00:00:00Z")
        for (minute in 0 until 24 * 60) {
            var now = start + minute.minutes
            val runs = mutableListOf<Instant>()
            while (now < start + 3.days) {
                now = NotificationWindows.nextRun(now, TimeZone.UTC).second
                runs += now
            }
            for (day in 1..2) {
                for (hour in NotificationWindows.openingHours) {
                    val open = Instant.parse("2026-11-2${1 + day}T${hour.toString().padStart(2, '0')}:00:00Z")
                    assertTrue(runs.any { it >= open && it < open + 1.hours }, "a run just after $open when starting at minute $minute")
                }
            }
        }
    }

    @Test
    fun aRunJustAfterAWindowOpensIsInsideItsWindow() {
        storage.saveNotificationOn(NotificationKind.WEIGH_IN, true)
        for (hour in NotificationWindows.openingHours) {
            val run = NotificationWindows.nextRun(Instant.parse("2026-11-21T${hour.toString().padStart(2, '0')}:00:00Z") - 1.minutes, TimeZone.UTC)
            assertEquals(hour, run.first)
            val planner = at(run.second.toString().substring(11, 16))
            assertTrue(NotificationKind.entries.filter { it.fromHour == hour }.all(planner::wanted), "the window of $hour is open at its run")
        }
    }
}
