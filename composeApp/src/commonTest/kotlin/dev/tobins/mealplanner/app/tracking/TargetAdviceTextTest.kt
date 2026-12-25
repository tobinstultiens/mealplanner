package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.TargetWait
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.tracking.TargetAdvice
import dev.tobins.mealplanner.tracking.Weighing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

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
    }

    /** Over four weeks the number in the first sentence is of other days than the last two weeks', which are named apart. */
    @Test
    fun aStepOverMoreWeeksNamesWhatWasEatenLately() {
        val log = log(gaining.copy(weeks = 4), suggestion = step(2000, 1600, eatenLately = 2250))
        assertEquals(
            "${gained.replace("2 weeks", "4 weeks")} A step towards about 1600: 2000 kcal instead of 2100, at most 250 below the 2250 a day you ate in the last two weeks.",
            said(log),
        )
        assertEquals(
            "${aangekomen.replace("2 weken", "4 weken")} Een stap richting ongeveer 1600: 2000 kcal in plaats van 2100, hooguit 250 onder de 2250 per dag die je de afgelopen twee weken at.",
            said(log, Strings.Dutch),
        )
    }

    /** Days not logged are guessed, and the step goes by the same figure as the card shows, so there is one number. */
    @Test
    fun aStepOverTwoWeeksWithDaysNotLoggedNamesOneAmount() {
        val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5, kcalOverride = 2150)
        val today = 100L
        val eaten = (86L..92L).associateWith { 2400.0 } + (97L..99L).associateWith { 2000.0 }
        val advice = TargetAdvice.of(profile, eaten, (86L..100L).map { Weighing(it, 90.0) }, today)
        val suggestion = assertNotNull(advice.suggestion)
        assertEquals(advice.basis.eatenKcal, suggestion.eatenLatelyKcal)
        val text = TargetAdviceText.of(WeightLog(emptyList(), null, suggestion, basis = advice.basis), 2150, Strings.English).text
        val ate = assertNotNull(Regex("you ate (\\d+) kcal").find(text)).groupValues[1].toInt()
        assertTrue(text.endsWith(", at most 250 below what you ate."), text)
        assertTrue(suggestion.suggestedKcal >= ate - 250, text)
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

    /** An own target of 1200, under the 1500 advised at least: going there is more than one change, so it is not called one. */
    @Test
    fun aTargetUnderTheMinimumIsSentToTheLowestAdvised() {
        val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5, kcalOverride = 1200)
        val today = 100L
        fun card(eaten: Double, t: Strings): String {
            val advice = TargetAdvice.of(profile, (72L..99L).associateWith { eaten }, (72L..100L).map { Weighing(it, 90.0) }, today)
            return TargetAdviceText.of(WeightLog(emptyList(), null, advice.suggestion, basis = advice.basis), 1200, t).text
        }
        // What was eaten kept the weight, so 1500 fits with 1800 eaten and 2000 with 2550.
        for (eaten in listOf(1800.0, 2550.0)) {
            val english = card(eaten, Strings.English)
            val dutch = card(eaten, Strings.Dutch)
            assertTrue(english.endsWith(" A target of 1500 kcal, the lowest the app advises, fits your goal better than 1200."), english)
            assertTrue(dutch.endsWith(" Een caloriedoel van 1500 kcal, het laagste dat de app aanraadt, past beter bij wat je wilt bereiken dan 1200."), dutch)
        }
    }

    @Test
    fun waitingForTheDiarySaysSo() = saysInBoth(
        "Your diary does not show the new target yet. Keep 2100 kcal for now.",
        "Je dagboek laat je nieuwe doel nog niet zien. Houd voorlopig 2100 kcal aan.",
        log(gaining.copy(wait = TargetWait.NOT_IN_DIARY_YET)),
    )

    /** The case of issue 826: the step from 2170 to 1950 is accepted, and the card says to keep it, not to take the next one. */
    @Test
    fun anAcceptedStepIsKeptForNow() {
        val profile = Profile(90.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, goalKgPerWeek = 0.5, kcalOverride = 1950)
        val today = 100L
        val advice = TargetAdvice.of(profile, (86L..99L).associateWith { 2100.0 }, (86L..100L).map { Weighing(it, 90.0) }, today, targetSetOn = today)
        val card = TargetAdviceText.of(WeightLog(emptyList(), null, advice.suggestion, basis = advice.basis), 1950, Strings.English)
        assertEquals(
            "In the last 2 weeks you ate 2100 kcal a day and your weight stayed the same, so you use about 2100 kcal a day. " +
                "Your diary does not show the new target yet." to "Keep 1950 kcal for now.",
            card.text to card.keep,
        )
    }

    @Test
    fun waitingForWhoAteMoreSaysWhatHelps() = saysInBoth(
        "You ate more than your target; getting closer to it will help more than lowering it. Keep 2100 kcal for now.",
        "Je at meer dan je doel; er dichterbij komen helpt meer dan het verlagen. Houd voorlopig 2100 kcal aan.",
        log(gaining.copy(wait = TargetWait.EATING_MORE)),
    )

    @Test
    fun withoutAProfileItSaysThatOneIsNeeded() {
        val log = WeightLog(emptyList(), actualKgPerWeek = null, suggestion = null, profileMissing = true)
        assertEquals("Fill in your profile below to get advice on your calorie target.", said(log))
        assertEquals("Vul hieronder je profiel in om advies over je caloriedoel te krijgen.", said(log, Strings.Dutch))
        val link = TargetAdviceText.of(log, null, Strings.English).link
        assertEquals("Fill in your profile" to "Vul je profiel in", Strings.English(link) to Strings.Dutch(link))
        assertEquals(TrackingMsg.CHANGE_TARGETS, TargetAdviceText.of(log(measured), 2100, Strings.English).link)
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
