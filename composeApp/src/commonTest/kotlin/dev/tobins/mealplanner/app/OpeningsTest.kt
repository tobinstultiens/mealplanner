package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.app.tracking.Shortcut
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpeningsTest {
    @Test
    fun aShortcutThatStartedTheActivityGoesToTheScreenMadeWithItNotToOneStillCollecting() = runTest {
        val openings = Openings()
        // The launcher cleared the task with the app in front: the old screen still collects while the new one starts.
        val old = mutableListOf<Shortcut>()
        val collecting = launch(start = CoroutineStart.UNDISPATCHED) { openings.shortcutRequests.collect { old += it } }

        openings.openAtStart(Shortcut.SCAN)
        testScheduler.runCurrent()

        assertEquals(emptyList(), old)
        assertEquals(Shortcut.SCAN, openings.takeShortcut())
        assertNull(openings.takeShortcut(), "taken once")
        collecting.cancel()
    }

    @Test
    fun aShortcutPressedWhileTheAppRunsReachesTheScreenCollecting() = runTest {
        val openings = Openings()
        val seen = mutableListOf<Shortcut>()
        val collecting = launch(start = CoroutineStart.UNDISPATCHED) { openings.shortcutRequests.collect { seen += it } }

        openings.open(Shortcut.LOG_FOOD)
        testScheduler.runCurrent()

        assertEquals(listOf(Shortcut.LOG_FOOD), seen)
        collecting.cancel()
    }
}
