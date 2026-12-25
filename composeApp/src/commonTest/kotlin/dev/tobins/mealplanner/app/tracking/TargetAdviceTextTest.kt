package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.TargetWait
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

    /** Gained a little on 2200 kcal a day: 1600 fits, and the card's target is 2100. */
    private val gaining = measured.copy(weeks = 2, eatenKcal = 2200, lossKgPerWeek = -0.05, usedKcal = 2145)
    private val gained = "In the last 2 weeks you ate 2200 kcal a day and gained 0.05 kg a week, so you use about 2150 kcal a day."
    private val aangekomen = "De afgelopen 2 weken at je 2200 kcal per dag en kwam je 0,05 kg per week aan, dus je verbruikt ongeveer 2150 kcal per dag."

    private fun saysInBoth(english: String, dutch: String, log: WeightLog) {
        assertEquals("$gained $english", said(log))
        assertEquals("$aangekomen $dutch", said(log, Strings.Dutch))
    }

    private fun step(suggested: Int, towards: Int, eatenLately: Int? = null) =
        TargetSuggestion(2100, suggested, -0.05, 0.5, fittingKcal = towards, eatenLatelyKcal = eatenLately)

    @Test
    fun aStepSaysWhereItGoesAndThatItIsAsBigAsOneCanBe() = saysInBoth(
        "A step towards about 1600: 1850 kcal instead of 2100, as one change is at most 250 kcal.",
        "Een stap richting ongeveer 1600: 1850 kcal in plaats van 2100, want je doel verandert hooguit 250 kcal per keer.",
        log(gaining, suggestion = step(1850, 1600)),
    )

    @Test
    fun aStepHeldByWhatWasEatenSaysSo() {
        saysInBoth(
            "A step towards about 1600: 1950 kcal instead of 2100, at most 250 below what you ate.",
            "Een stap richting ongeveer 1600: 1950 kcal in plaats van 2100, hooguit 250 onder wat je at.",
            log(gaining, suggestion = step(1950, 1600, eatenLately = 2204)),
        )
        // Over more weeks than two the number above is another one.
        saysInBoth(
            "A step towards about 1600: 2000 kcal instead of 2100, at most 250 below the 2250 a day you ate in the last two weeks.",
            "Een stap richting ongeveer 1600: 2000 kcal in plaats van 2100, hooguit 250 onder de 2250 per dag die je de afgelopen twee weken at.",
            log(gaining, suggestion = step(2000, 1600, eatenLately = 2250)),
        )
    }

    @Test
    fun aTargetTheMinimumStopsPromisesNothingLower() {
        val basis = gaining.copy(minimumKcal = 1500)
        saysInBoth(
            "A step towards 1500 kcal, the lowest the app advises: 1850 instead of 2100, as one change is at most 250 kcal.",
            "Een stap richting 1500 kcal, het laagste dat de app aanraadt: 1850 in plaats van 2100, want je doel verandert hooguit 250 kcal per keer.",
            log(basis, suggestion = step(1850, 1500)),
        )
        saysInBoth(
            "A target of 1500 kcal, the lowest the app advises, fits your goal better than 1700.",
            "Een caloriedoel van 1500 kcal, het laagste dat de app aanraadt, past beter bij wat je wilt bereiken dan 1700.",
            log(basis, suggestion = TargetSuggestion(1700, 1500, -0.05, 0.5)),
        )
        val kept = TargetAdviceText.of(log(basis), 1500, Strings.English)
        assertEquals("$gained The app advises no target below 1500 kcal." to "Keep 1500 kcal for now.", kept.text to kept.keep)
        assertEquals("$aangekomen De app raadt geen doel onder 1500 kcal aan.", TargetAdviceText.of(log(basis), 1500, Strings.Dutch).text)
        assertEquals(gained, TargetAdviceText.of(log(basis), 1450, Strings.English).text, "1500 is not the lowest there is then")
    }

    @Test
    fun waitingForTheDiarySaysSo() = saysInBoth(
        "Your diary does not show the new target yet. Keep 2100 kcal for now.",
        "Je dagboek laat je nieuwe doel nog niet zien. Houd voorlopig 2100 kcal aan.",
        log(gaining.copy(wait = TargetWait.NOT_IN_DIARY_YET)),
    )

    @Test
    fun waitingForWhoAteMoreSaysWhatHelps() = saysInBoth(
        "Getting closer to your target will help more than lowering it. Keep 2100 kcal for now.",
        "Dichter bij je doel eten helpt nu meer dan het verlagen. Houd voorlopig 2100 kcal aan.",
        log(gaining.copy(wait = TargetWait.EATING_MORE)),
    )

    @Test
    fun withoutAProfileItSaysThatOneIsNeeded() {
        val log = WeightLog(emptyList(), actualKgPerWeek = null, suggestion = null, profileMissing = true)
        assertEquals("Fill in your profile below to get advice on your calorie target.", said(log))
        assertEquals("Vul hieronder je profiel in om advies over je caloriedoel te krijgen.", said(log, Strings.Dutch))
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
