package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.TargetWait
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.tracking.TargetAdvice
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the target card says (issue 800): the [text], and after it, in bold, the target to [keep] when there is nothing to
 * change. No more than three sentences together (issue 817).
 */
internal class TargetAdviceText(val text: String, val keep: String? = null, val link: TrackingMsg = TrackingMsg.CHANGE_TARGETS) {
    companion object {
        /** A week's change below this (kg) shows as "stayed the same". It is no more than the rounding of the kcal, so what was eaten and used still agree. */
        private const val SAME_WEIGHT_KG = 0.01

        /**
         * What [log] says about the target, now [kcalTarget]: what was eaten, what the weight did and what the body uses, with the
         * target that fits or how unsure that is, or why it waits; or what is missing to tell, a profile first. A server from before
         * issue 800 sends no [WeightLog.basis], and its advice is said as it was then.
         */
        fun of(log: WeightLog, kcalTarget: Int?, t: Strings): TargetAdviceText {
            if (log.profileMissing) return TargetAdviceText(t(TrackingMsg.ADVICE_NEEDS_PROFILE), link = TrackingMsg.FILL_IN_PROFILE)
            val basis = log.basis ?: return withoutBasis(log, kcalTarget, t)
            val measured = measured(basis, t) ?: return TargetAdviceText(missing(basis, t))
            val toMinimum = log.toMinimum
            val suggestion = log.suggestion
            val keep = kcalTarget?.let { t(TrackingMsg.KEEP_FOR_NOW, it) }
            return when {
                toMinimum != null -> TargetAdviceText("$measured ${t(TrackingMsg.RAISE_TO_MINIMUM, toMinimum.suggestedKcal, toMinimum.currentKcal)}")
                suggestion != null -> TargetAdviceText("$measured ${change(suggestion, basis, t)}")
                basis.unsure -> TargetAdviceText("$measured ${t(TrackingMsg.NOT_SURE_YET, toTen(basis.marginKcal ?: 0))}", keep)
                else -> TargetAdviceText(listOfNotNull(measured, whyKept(basis, kcalTarget, t)).joinToString(" "), keep)
            }
        }

        /** The change that is suggested, and, when it is only a step towards the target that fits, why it is no bigger. */
        private fun change(suggestion: TargetSuggestion, basis: TargetBasis, t: Strings): String {
            val suggested = suggestion.suggestedKcal
            val current = suggestion.currentKcal
            val towards = suggestion.fittingKcal ?: return t(
                if (suggested == basis.minimumKcal) TrackingMsg.TARGET_AT_MINIMUM else TrackingMsg.TARGET_FITS_BETTER,
                suggested, current,
            )
            val step = t(if (towards == basis.minimumKcal) TrackingMsg.STEP_TO_MINIMUM else TrackingMsg.STEP_TOWARDS, towards, suggested, current)
            val lately = suggestion.eatenLatelyKcal?.let(::toTen)
            val why = when (lately) {
                null -> t(TrackingMsg.STEP_AT_MOST, TargetAdvice.MAX_STEP_KCAL)
                // The sentence before names what was eaten, over more weeks maybe: the number is said only when it is another.
                basis.eatenKcal?.let(::toTen) -> t(TrackingMsg.STEP_NEAR_EATEN, TargetAdvice.MAX_STEP_KCAL)
                else -> t(TrackingMsg.STEP_NEAR_EATEN_LATELY, TargetAdvice.MAX_STEP_KCAL, lately)
            }
            return step + why
        }

        /** Why the target stays although the numbers before it may ask for another; null when it simply fits. */
        private fun whyKept(basis: TargetBasis, kcalTarget: Int?, t: Strings): String? = when (basis.wait) {
            TargetWait.NOT_IN_DIARY_YET -> t(TrackingMsg.WAIT_FOR_DIARY)
            TargetWait.EATING_MORE -> t(TrackingMsg.WAIT_EATING_MORE)
            // A target under the minimum is not called the lowest there is.
            null -> basis.minimumKcal?.takeIf { kcalTarget != null && kcalTarget >= it }?.let { t(TrackingMsg.NOTHING_BELOW, it) }
        }

        /** What was eaten, what the weight did and so what the body uses; null while something is missing. */
        private fun measured(basis: TargetBasis, t: Strings): String? {
            val eaten = basis.eatenKcal ?: return null
            val used = basis.usedKcal ?: return null
            val loss = basis.lossKgPerWeek ?: return null
            val weeks = basis.weeks ?: return null
            val message = when {
                abs(loss) < SAME_WEIGHT_KG -> TrackingMsg.MEASURED_SAME
                loss > 0 -> TrackingMsg.MEASURED_LOSS
                else -> TrackingMsg.MEASURED_GAIN
            }
            return t(message, toTen(eaten), rate(loss, t), toTen(used), weeks)
        }

        /** What is still needed: food, weighings or both. */
        private fun missing(basis: TargetBasis, t: Strings): String {
            val food = when {
                !basis.foodMissing -> null
                basis.fullDays >= basis.fullDaysNeeded -> t(TrackingMsg.FOOD_STOPPED)
                else -> t(TrackingMsg.FOOD_MISSING, basis.fullDays, basis.fullDaysNeeded, basis.fullDayKcal)
            }
            val weighings = when {
                !basis.weighingsMissing -> null
                food == null -> t(TrackingMsg.WEIGHINGS_MISSING)
                else -> t(TrackingMsg.WEIGHINGS_MISSING_TOO)
            }
            return listOfNotNull(food, weighings).joinToString(" ")
        }

        private fun withoutBasis(log: WeightLog, kcalTarget: Int?, t: Strings): TargetAdviceText {
            val suggestion = log.suggestion
            return when {
                suggestion != null -> TargetAdviceText(
                    t(
                        if (suggestion.actualKgPerWeek >= 0) TrackingMsg.SUGGESTION_LOSS else TrackingMsg.SUGGESTION_GAIN,
                        formatAmount(suggestion.goalKgPerWeek, t.locale), rate(suggestion.actualKgPerWeek, t), suggestion.currentKcal, suggestion.suggestedKcal,
                    ),
                )
                log.actualKgPerWeek != null -> TargetAdviceText(t(TrackingMsg.ADVICE_ON_GOAL), kcalTarget?.let { t(TrackingMsg.ADVICE_KEEP, it) })
                else -> TargetAdviceText(t(TrackingMsg.ADVICE_LATER))
            }
        }

        /** The kg of a week's change without its sign, to two decimals. */
        private fun rate(kgPerWeek: Double, t: Strings): String = formatAmount((abs(kgPerWeek) * 100).roundToInt() / 100.0, t.locale)

        /** Measured calories to the nearest ten: the single ones are not known. */
        private fun toTen(kcal: Int): Int = (kcal / 10.0).roundToInt() * 10
    }
}
