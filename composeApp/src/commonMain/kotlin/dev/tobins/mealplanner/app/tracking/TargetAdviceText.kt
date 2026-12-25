package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.formatAmount
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the target card says (issue 800): the [text], and after it, in bold, the target to [keep] when there is nothing to change. */
internal class TargetAdviceText(val text: String, val keep: String? = null) {
    companion object {
        /** A week's change below this (kg) shows as "stayed the same". It is no more than the rounding of the kcal, so what was eaten and used still agree. */
        private const val SAME_WEIGHT_KG = 0.01

        /**
         * What [log] says about the target, now [kcalTarget]: what was eaten, what the weight did and what the body uses, with the
         * target that fits or how unsure that is; or what is missing to tell. A server from before issue 800 sends no [WeightLog.basis], and
         * its advice is said as it was then.
         */
        fun of(log: WeightLog, kcalTarget: Int?, t: Strings): TargetAdviceText {
            val basis = log.basis ?: return withoutBasis(log, kcalTarget, t)
            val measured = measured(basis, t) ?: return TargetAdviceText(missing(basis, t))
            val suggestion = log.suggestion
            val keep = kcalTarget?.let { t(TrackingMsg.KEEP_FOR_NOW, it) }
            return when {
                suggestion != null -> TargetAdviceText("$measured ${t(TrackingMsg.TARGET_FITS_BETTER, suggestion.suggestedKcal, suggestion.currentKcal)}")
                basis.unsure -> TargetAdviceText("$measured ${t(TrackingMsg.NOT_SURE_YET, toTen(basis.marginKcal ?: 0))}", keep)
                else -> TargetAdviceText(measured, keep)
            }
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
