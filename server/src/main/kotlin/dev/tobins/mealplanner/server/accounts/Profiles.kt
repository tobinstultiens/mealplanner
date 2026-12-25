package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.planner.PortionRange
import dev.tobins.mealplanner.targets.TargetCalculator
import java.time.LocalDate
import kotlin.reflect.KProperty1

/** One account's profile, with the targets and the portion range it gives, as every feature reads it; and saving it. */
class Profiles(private val store: ProfileStore, private val today: () -> LocalDate) {
    fun profile(): Profile? = store.profile()

    fun state(): ProfileState = profile().let { profile ->
        ProfileState(
            profile = profile,
            suggested = profile?.let(TargetCalculator::suggest),
            targets = profile?.let(TargetCalculator::targets),
            maintenanceKcal = profile?.let(TargetCalculator::maintenanceKcal),
        )
    }

    /**
     * The day the account's own save of the profile last moved the calorie target in use, which the advice on it needs to
     * tell a new target from one that is not followed. Null when none did since issue 817.
     */
    fun targetSetOn(): LocalDate? = store.targetSetOn()

    /** Makes [kg], the newest weighing, the weight of the profile. The target the formula gives follows it, which is no new one. */
    fun followWeight(kg: Double) {
        profile()?.takeIf { it.weightKg != kg }?.let { write(it.copy(weightKg = kg)) }
    }

    /**
     * Saves [profile] as `PUT /api/profile` sent it, [sent] being the fields its body had. An app from
     * before a field sends a profile without it: the stored value is kept rather than reset to the
     * default, as such an app neither shows the field nor means to change it. So are the portion range
     * (issue 227), the priority and the fibre target (issue 223), and the carbs and fat targets (issue 465).
     * An app that knows such a target sends it as null to have none.
     *
     * This is the account's own save: when it moves the calorie target in use, or is the first one, the day is noted.
     */
    fun save(profile: Profile, sent: Set<String>): ProfileState = store.writing {
        val stored = profile()
        fun <T> kept(field: KProperty1<Profile, T>): T = field.get(if (field.name in sent || stored == null) profile else stored)
        val state = write(
            profile.copy(
                minPortions = kept(Profile::minPortions),
                maxPortions = kept(Profile::maxPortions),
                priority = kept(Profile::priority),
                fibreOverrideG = kept(Profile::fibreOverrideG),
                carbsOverrideG = kept(Profile::carbsOverrideG),
                fatOverrideG = kept(Profile::fatOverrideG),
            ),
        )
        if (stored?.let { TargetCalculator.targets(it).kcal } != state.targets?.kcal) store.saveTargetSetOn(today())
        state
    }

    private fun write(profile: Profile): ProfileState {
        val problems = TargetCalculator.problems(profile) + PortionRange.of(profile).problems()
        require(problems.isEmpty()) { problems.joinToString("; ") }
        store.writing { store.save(profile) }
        return state()
    }
}
