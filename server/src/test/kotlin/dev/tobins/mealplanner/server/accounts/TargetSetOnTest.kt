package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.targets.TargetCalculator
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Which saves of the profile make the calorie target a new one, for the advice on it (issue 817). */
class TargetSetOnTest {
    private val person = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5)
    private val first = LocalDate.parse("2026-11-01")
    private val later = LocalDate.parse("2026-11-18")
    private var today = first

    private val profiles = openDatabase("jdbc:sqlite::memory:").second.let { db ->
        db.userQueries.insertUser("alice", null, null, "2026-11-01T00:00:00Z")
        Profiles(ProfileStore(db, 1)) { today }
    }

    private fun save(profile: Profile) = profiles.save(profile, setOf("kcalOverride"))

    /** Saves [before] on the first day and [after] later, and says whether that made the target new. */
    private fun assertNew(before: Profile, after: Profile) {
        today = first
        save(before)
        today = later
        assertNotEquals(TargetCalculator.targets(before).kcal, TargetCalculator.targets(after).kcal, "the target moves")
        save(after)
        assertEquals(later, profiles.targetSetOn(), "$before to $after")
    }

    @Test
    fun theFirstProfileSetsATarget() {
        assertNull(profiles.targetSetOn())
        save(person)
        assertEquals(first, profiles.targetSetOn())
    }

    /** Each way the account's own save moves the target, down and up. */
    @Test
    fun aSaveThatMovesTheTargetMakesItNew() {
        val changes = listOf(
            person.copy(goalKgPerWeek = 0.75),
            person.copy(activity = ActivityLevel.SEDENTARY),
            person.copy(heightCm = 170.0),
            person.copy(ageYears = 50),
            person.copy(sex = Sex.FEMALE),
            person.copy(weightKg = 70.0),
            person.copy(kcalOverride = 2000),
        )
        for (changed in changes) {
            assertNew(person, changed)
            assertNew(changed, person)
        }
        assertNew(person.copy(kcalOverride = 2000), person.copy(kcalOverride = 2100))
    }

    @Test
    fun aSaveThatLeavesTheTargetDoesNot() {
        save(person.copy(kcalOverride = 2000))
        today = later
        save(person.copy(kcalOverride = 2000, goalKgPerWeek = 0.25, likes = listOf("Korean")))
        assertEquals(first, profiles.targetSetOn())
    }

    @Test
    fun aWeighingThatMovesTheFormulasTargetDoesNot() {
        save(person)
        today = later
        profiles.followWeight(74.0)
        assertEquals(74.0, profiles.profile()?.weightKg)
        assertEquals(first, profiles.targetSetOn())
    }
}
