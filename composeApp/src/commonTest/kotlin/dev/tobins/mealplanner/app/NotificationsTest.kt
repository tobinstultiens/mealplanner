package dev.tobins.mealplanner.app

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** What the background check posts (issue 225): a newer release, by its switch, its window and what was told already. */
@OptIn(ExperimentalTime::class)
class NotificationsTest {
    private val storage = MemorySettingsStorage()
    private val en = Strings.English
    private val update = AppUpdate("0.1.9", "", "", "")

    /** A planner whose device clock shows [time] (`HH:MM`) on [day]; in UTC, the zone every platform knows. */
    private fun at(time: String, day: String = "2026-11-21") = NotificationPlanner(
        storage,
        object : Clock {
            override fun now() = Instant.parse("${day}T$time:00Z")
        },
        TimeZone.UTC,
    )

    /** Posts what is due at [time] on [day] for [newer] and says the versions told. */
    private fun postAt(time: String, day: String = "2026-11-21", newer: AppUpdate? = update): List<String> {
        val planner = at(time, day)
        return planner.due(newer, en).onEach(planner::told).map { it.toldAs }
    }

    @Test
    fun theUpdateIsTheOnlyKindAndIsOnUntilSwitchedOff() {
        assertEquals(listOf(NotificationKind.UPDATE), NotificationKind.entries)
        assertTrue(storage.notificationOn(NotificationKind.UPDATE))
        storage.saveNotificationOn(NotificationKind.UPDATE, false)
        assertEquals(emptyList(), postAt("09:00"))
    }

    @Test
    fun itWaitsForTheMorningAndNothingComesAtNight() {
        assertEquals(emptyList(), at("07:59").due(update, en))
        assertEquals(listOf("0.1.9"), at("08:00").due(update, en).map { it.toldAs })
        assertEquals(listOf("0.1.9"), at("21:59").due(update, en).map { it.toldAs })
        assertEquals(emptyList(), at("22:00").due(update, en))
        assertEquals(emptyList(), at("03:00").due(update, en))
    }

    @Test
    fun withoutANewerReleaseNothingIsTold() {
        assertEquals(emptyList(), postAt("09:00", newer = null))
    }

    @Test
    fun eachVersionIsToldOnce() {
        assertEquals(listOf("0.1.9"), postAt("09:00"))
        assertEquals(emptyList(), postAt("13:00"), "told already")
        assertEquals(emptyList(), postAt("09:00", "2026-11-22"), "nor the next day")
        assertEquals(listOf("0.2.0"), postAt("09:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")), "a newer version")
    }

    @Test
    fun theVersionTheOldUpdateCheckToldIsNotToldAgain() {
        at("09:00").toldBefore(NotificationKind.UPDATE, "0.1.9")
        assertEquals(emptyList(), postAt("09:00"), "0.1.9 was told before the upgrade")
        assertEquals(listOf("0.2.0"), postAt("09:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")))
        // Taken over only while nothing was told since: an older version from the old check changes nothing.
        at("09:00").toldBefore(NotificationKind.UPDATE, "0.1.9")
        assertEquals(emptyList(), postAt("10:00", "2026-11-22", AppUpdate("0.2.0", "", "", "")))
    }

    @Test
    fun aSwitchedOffUpdateIsNeitherPostedNorRememberedAsTold() {
        storage.saveNotificationOn(NotificationKind.UPDATE, false)
        assertEquals(emptyList(), postAt("09:00"))
        storage.saveNotificationOn(NotificationKind.UPDATE, true)
        assertEquals(listOf("0.1.9"), postAt("09:30"), "turned on the same morning: told then")
    }

    @Test
    fun theTextSaysTheVersionInTheAppsLanguage() {
        val english = at("09:00").due(update, en).single()
        assertEquals("Meal planner 0.1.9 is available" to "Tap to update.", english.title to english.text)
        val dutch = at("09:00").due(update, Strings.Dutch).single()
        assertEquals("Meal planner 0.1.9 is beschikbaar" to "Tik om bij te werken.", dutch.title to dutch.text)
    }
}
