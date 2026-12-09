package dev.tobins.mealplanner.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** What the Settings card shows of the switch for weighings from Health Connect (issue 506), and when it asks, without drawing it. */
@OptIn(ExperimentalTime::class)
class HealthWeightSettingsTest {
    private class FakeSource(access: HealthAccess) : HealthWeightSource {
        override val access = MutableStateFlow(access)
        var asked = 0

        override fun ask() {
            asked++
        }

        override fun openSettings() = Unit

        override suspend fun weighingsSince(from: Instant) = emptyList<HealthWeighing>()
    }

    private val storage = MemorySettingsStorage()

    @Test
    fun itIsOffUntilSwitchedOn() {
        val settings = HealthWeightSettings(storage, FakeSource(HealthAccess.NotAllowed))

        assertEquals(HealthWeightStatus.Off, settings.status(HealthAccess.NotAllowed))
        assertEquals(HealthWeightStatus.Off, settings.status(HealthAccess.Allowed))
        assertFalse(storage.healthWeightOn())
    }

    @Test
    fun switchingOnWithoutThePermissionAsksForIt() {
        val source = FakeSource(HealthAccess.NotAllowed)

        HealthWeightSettings(storage, source).switchTo(true)

        assertEquals(1, source.asked)
        assertTrue(storage.healthWeightOn())
    }

    @Test
    fun switchingOnWithThePermissionAsksForNothing() {
        val source = FakeSource(HealthAccess.Allowed)
        val settings = HealthWeightSettings(storage, source)

        settings.switchTo(true)

        assertEquals(0, source.asked)
        assertEquals(HealthWeightStatus.On, settings.status(HealthAccess.Allowed))
    }

    @Test
    fun aRefusalLeavesTheSwitchOffWithItsExplanation() {
        val source = FakeSource(HealthAccess.NotAllowed)
        val settings = HealthWeightSettings(storage, source)

        settings.switchTo(true)

        // Health Connect answered no: the access stays as it was.
        assertEquals(HealthWeightStatus.Refused, settings.status(source.access.value))
    }

    @Test
    fun aPermissionTakenBackLaterShowsTheRefusalAndGivingItAgainBringsTheImportBack() {
        val source = FakeSource(HealthAccess.Allowed)
        val settings = HealthWeightSettings(storage, source)
        settings.switchTo(true)

        source.access.value = HealthAccess.NotAllowed
        assertEquals(HealthWeightStatus.Refused, settings.status(source.access.value))

        source.access.value = HealthAccess.Allowed
        assertEquals(HealthWeightStatus.On, settings.status(source.access.value))
    }

    @Test
    fun withoutHealthConnectTheCardSaysSoWhateverTheSwitchWas() {
        val settings = HealthWeightSettings(storage, FakeSource(HealthAccess.Missing))
        assertEquals(HealthWeightStatus.Missing, settings.status(HealthAccess.Missing))

        settings.switchTo(true)

        assertEquals(HealthWeightStatus.Missing, settings.status(HealthAccess.Missing))
    }

    @Test
    fun theSwitchIsKeptOnTheDevice() {
        HealthWeightSettings(storage, FakeSource(HealthAccess.Allowed)).switchTo(true)
        assertTrue(HealthWeightSettings(storage, FakeSource(HealthAccess.Allowed)).wanted)

        HealthWeightSettings(storage, FakeSource(HealthAccess.Allowed)).switchTo(false)
        assertFalse(HealthWeightSettings(storage, FakeSource(HealthAccess.Allowed)).wanted)
    }
}
