// Frozen from v0.1.16 (5384c93e14e02fb6fd2c160348500946dc53643d) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import dev.tobins.mealplanner.released.planner.PortionRange
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

enum class Sex { MALE, FEMALE }

/** How active a typical day is; [factor] multiplies the resting energy use. */
enum class ActivityLevel(val factor: Double) {
    SEDENTARY(1.2),
    LIGHT(1.375),
    MODERATE(1.55),
    ACTIVE(1.725),
}

/**
 * What the planner weighs most when it chooses between recipes that fit the day about equally well.
 * Each raises one part of the planner's score and lowers none: protein and fibre always count at least
 * as much as under [BALANCED], and calorie fit and variety are never changed by it.
 */
enum class PlanPriority { BALANCED, PROTEIN, FIBRE, PRICE }

/** What the daily targets are derived from. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Profile(
    val weightKg: Double,
    val heightCm: Double,
    val ageYears: Int,
    val sex: Sex,
    val activity: ActivityLevel,
    /** Intended weight loss per week; 0 maintains weight. */
    val goalKgPerWeek: Double = DEFAULT_GOAL_KG_PER_WEEK,
    /** Set to use a fixed calorie target instead of the suggested one. */
    val kcalOverride: Int? = null,
    /** Set to use a fixed protein target instead of the suggested one. */
    val proteinOverrideG: Int? = null,
    /** Cuisines, flavours or dishes to lean towards when writing recipes, e.g. "Korean", "spicy". */
    val likes: List<String> = emptyList(),
    /** Ingredients never to plan or use, e.g. "mushroom"; matched as words in ingredient names. */
    val dislikes: List<String> = emptyList(),
    /**
     * The smallest and the largest meal the planner plans, in servings of the recipe, in quarter
     * servings ([PortionRange]). An app from before them saves a profile without them, which keeps
     * the stored range.
     */
    val minPortions: Double = PortionRange.DEFAULT_MIN,
    val maxPortions: Double = PortionRange.DEFAULT_MAX,
    /**
     * What the planner weighs most (issue 223). An app from before it saves a profile without it, which
     * keeps the stored priority. An app that does not know a later value reads it as the default and
     * would save that back, so a new value waits for an app release (README, "API compatibility").
     */
    val priority: PlanPriority = PlanPriority.BALANCED,
    /** Set to use a fixed fibre target instead of the suggested one; kept like [priority] by an older app. */
    val fibreOverrideG: Int? = null,
    /**
     * Grams of carbohydrates and of fat a day, set by hand (issue 465). They have no suggestion: until one is decided the
     * targets have none without these. Kept like [priority] by an app that does not send them; and not sent when null, so
     * that an app whose profile screen does not show them yet saves the body it saved before and keeps them. Taking one
     * away is a `null` sent on purpose, which this type does not write: the screen that shows them decides how.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val carbsOverrideG: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val fatOverrideG: Int? = null,
) {
    companion object {
        /** The weight loss a new profile starts from, which the profile form shows before anything is saved. */
        const val DEFAULT_GOAL_KG_PER_WEEK = 0.5
    }
}

@Serializable
data class DailyTargets(
    val kcal: Int,
    val proteinG: Int,
    /** Grams of fibre a day; null from a server before fibre counted, and then the planner leaves fibre out. */
    val fibreG: Int? = null,
    /** Grams of carbohydrates and of fat a day; null until the profile sets them ([Profile.carbsOverrideG]). */
    val carbsG: Int? = null,
    val fatG: Int? = null,
)

/** Response of `GET /api/profile`. All fields are null until a profile is saved. */
@Serializable
data class ProfileState(
    val profile: Profile?,
    /** Computed from the profile, before overrides. */
    val suggested: DailyTargets?,
    /** What the planner uses: the suggestion with the profile's overrides applied. */
    val targets: DailyTargets?,
    /** Energy use at the current weight, i.e. the calorie level that maintains it. */
    val maintenanceKcal: Int?,
)
