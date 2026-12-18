package dev.tobins.mealplanner.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every test that draws makes its rule with `androidx.compose.ui.test.junit4.v2` (issue 732). The older rules of `junit4`
 * run the screen's coroutines and the Recomposer on an `UnconfinedTestDispatcher`, so an answer of the fake server goes on in
 * Ktor's thread and the Recomposer hands its change to the compositions it knows at that moment; one that is being composed
 * for the first time (a Scaffold's body, a lazy list's row) misses it and shows what was there before, for good. The app
 * runs both on the main thread, as `v2` does. The check reads the tests' source, so a new test class cannot be left out.
 */
class ComposeTestRulesTest {
    private val testFolder = File("src/androidHostTest/kotlin")

    private val olderRule = Regex("""^import androidx\.compose\.ui\.test\.junit4\.(createAndroidComposeRule|createComposeRule|createEmptyComposeRule)$""")

    @Test
    fun everyTestMakesItsRuleWithV2() {
        val found = testFolder.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { olderRule.matches(it.trim()) }.map { "${file.name}: ${it.trim()}" } }
            .toList()
        assertEquals(emptyList(), found, "These tests make their rule with the older junit4 API; import it from androidx.compose.ui.test.junit4.v2")
    }
}
