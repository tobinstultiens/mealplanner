package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.Strings
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the target card says (issue 800): what the advice rests on, or what is missing. */
class TargetAdviceTextTest {
    private val measured = TargetBasis(fullDays = 12, fullDaysNeeded = 10, fullDayKcal = 1297, weeks = 4, eatenKcal = 2084, lossKgPerWeek = 0.2, usedKcal = 2304)

    private fun log(basis: TargetBasis?, loss: Double? = 0.2, suggestion: TargetSuggestion? = null, actual: Double? = null) =
        WeightLog(emptyList(), actualKgPerWeek = actual, suggestion = suggestion, lossKgPerWeek = loss, basis = basis)

    private fun said(log: WeightLog, t: Strings = Strings.English) = TargetAdviceText.of(log, 2100, t).let { listOfNotNull(it.text, it.keep).joinToString(" ") }

    @Test
    fun aSuggestionSaysWhatItRestsOn() {
        val log = log(measured, suggestion = TargetSuggestion(2100, 1850, 0.2, 0.5))
        assertEquals(
            "In the last 4 weeks you ate 2080 kcal a day and lost 0.2 kg a week, so you use about 2300 kcal a day. A target of 1850 kcal fits your goal better than 2100.",
            said(log),
        )
        assertEquals(
            "De afgelopen 4 weken at je 2080 kcal per dag en viel je 0,2 kg per week af, dus je verbruikt ongeveer 2300 kcal per dag. " +
                "Een caloriedoel van 1850 kcal past beter bij wat je wilt bereiken dan 2100.",
            said(log, Strings.Dutch),
        )
    }

    @Test
    fun aTargetThatFitsIsKept() {
        assertEquals(
            "In the last 4 weeks you ate 2080 kcal a day and gained 0.2 kg a week, so you use about 1860 kcal a day. Keep 2100 kcal for now.",
            said(log(measured.copy(lossKgPerWeek = -0.2, usedKcal = 1864))),
        )
        assertEquals(
            "In the last 3 weeks you ate 2080 kcal a day and your weight stayed the same, so you use about 2080 kcal a day. Keep 2100 kcal for now.",
            said(log(measured.copy(weeks = 3, lossKgPerWeek = -0.004, usedKcal = 2080))),
        )
    }

    @Test
    fun aMeasurementThatIsNotSureEnoughSaysHowFarOffItCanBe() {
        val log = log(measured.copy(marginKcal = 452, unsure = true))
        assertEquals(
            "In the last 4 weeks you ate 2080 kcal a day and lost 0.2 kg a week, so you use about 2300 kcal a day. " +
                "That can be 450 kcal off, which is not sure enough to change your target. Keep 2100 kcal for now.",
            said(log),
        )
        assertEquals(
            "De afgelopen 4 weken at je 2080 kcal per dag en viel je 0,2 kg per week af, dus je verbruikt ongeveer 2300 kcal per dag. " +
                "Dat kan er 450 kcal naast zitten: niet zeker genoeg om je doel te veranderen. Houd voorlopig 2100 kcal aan.",
            said(log, Strings.Dutch),
        )
    }

    @Test
    fun whatIsMissingIsSaid() {
        val few = TargetBasis(fullDays = 6, fullDaysNeeded = 10, fullDayKcal = 1297, foodMissing = true)
        val days = "6 of the 10 full days needed for advice are logged in the last two weeks. A day counts from 1297 kcal, once it is over."
        assertEquals(days, said(log(few)))
        assertEquals("$days Also weigh yourself at least every other day.", said(log(few.copy(weighingsMissing = true), loss = null)))
        assertEquals(
            "To get advice on your target, weigh yourself at least every other day for two weeks.",
            said(log(measured.copy(weighingsMissing = true, weeks = null, eatenKcal = null, lossKgPerWeek = null, usedKcal = null), loss = null)),
        )
        assertEquals(
            "You logged no full day in the last three days. Log your food again to get advice on your target.",
            said(log(measured.copy(foodMissing = true, weeks = null, eatenKcal = null, lossKgPerWeek = null, usedKcal = null))),
        )
    }

    /** A server from before issue 800 sends neither the basis nor the newer rate. */
    @Test
    fun anOlderServersAdviceIsSaidAsItWas() {
        assertEquals("The trend matches your goal. Keep 2100 kcal.", said(log(null, loss = null, actual = 0.5)))
        assertEquals("The advice on your target appears after two weeks of logging your food and weighing yourself.", said(log(null, loss = null)))
        assertEquals(
            "Your goal is 0.5 kg a week, and the trend shows a loss of 0.2 kg a week. Changing the target from 2100 to 1850 kcal should close the gap.",
            said(log(null, loss = null, suggestion = TargetSuggestion(2100, 1850, 0.2, 0.5), actual = 0.2)),
        )
    }
}
