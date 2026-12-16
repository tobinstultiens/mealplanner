package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.MemorySettingsStorage
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.recipes.pasted.RecipeReader
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * "Ask Claude or ChatGPT" (issue 539) without drawing it: what the request holds with each choice of offers (issue 573), and
 * the watch on the clipboard after it left.
 */
@OptIn(ExperimentalTime::class)
class AskAssistantStateTest {
    /**
     * A profile with everything the account has: its weight, height, age, likes and dislikes. Made-up data; none of it but
     * the targets may reach the request.
     */
    private val profile = ProfileState(
        profile = Profile(
            weightKg = 83.7, heightCm = 181.0, ageYears = 41, sex = Sex.MALE, activity = ActivityLevel.MODERATE,
            goalKgPerWeek = 0.35, likes = listOf("Korean"), dislikes = listOf("mushroom"),
        ),
        suggested = DailyTargets(2310, 151, 31),
        targets = DailyTargets(kcal = 2150, proteinG = 165, fibreG = 34, carbsG = 210, fatG = 72),
        maintenanceKcal = 2687,
    )

    private fun offer(store: Store, product: String, deal: String?, saving: Double) = RecipeOffer("x", store, product, deal, saving)

    private val ranked = RankedRecipes(
        "2026-12-14", RecipeOrder.SAVING,
        listOf(
            serving(1, "Chicken traybake", 40.0, 8.0).copy(
                offers = listOf(offer(Store.AH, "Kipdijfilet", "25% korting", 1.9), offer(Store.JUMBO, "Prei", "2 voor 2,00", 0.4)),
            ),
            // The same offer used by a second recipe is listed once.
            serving(2, "Leek soup", 20.0, 9.0).copy(offers = listOf(offer(Store.JUMBO, "Prei", "2 voor 2,00", 0.6), offer(Store.LIDL, "Spinazie", null, 0.3))),
        ),
    )

    private fun weekOffer(store: Store, title: String, deal: String) = Offer(store, title, deal, validFrom = "2026-12-14", validUntil = "2026-12-20")

    /** Every offer at the account's stores, as the server ranked and cut them: three of the 214 of the week. */
    private val allOffers = RankedOffers(
        "2026-12-14",
        listOf(
            weekOffer(Store.AH, "AH Zalmfilet 2 stuks", "1 + 1 gratis"),
            weekOffer(Store.JUMBO, "Zoete aardappel 1 kg", "30% korting"),
            weekOffer(Store.LIDL, "Halloumi 225 g", "25% korting"),
        ),
        total = 214,
    )

    private fun summary(id: Long, servings: Int?) =
        RecipeSummary(id, "Recipe $id", "dinner", emptyList(), servings, RecipeSource.MANUAL, RecipeKind.MEAL, plannable = true)

    /** A server with [profile], [ranked], [allOffers] and four recipes of which most serve 4; it remembers what it was asked. */
    private inner class FakeServer(
        var profileState: ProfileState = profile,
        var failure: Exception? = null,
        var offers: RankedOffers = allOffers,
        var offersFailure: Exception? = null,
    ) : AskAssistantServer {
        val asked = mutableListOf<String>()

        override suspend fun profile(): ProfileState {
            asked += "profile"
            failure?.let { throw it }
            return profileState
        }

        override suspend fun ranked(week: String): RankedRecipes {
            asked += "ranked $week"
            return ranked
        }

        override suspend fun recipes(): List<RecipeSummary> {
            asked += "recipes"
            return listOf(summary(1, 4), summary(2, 2), summary(3, 4), summary(4, null))
        }

        override suspend fun rankedOffers(week: String): RankedOffers {
            asked += "offers $week"
            offersFailure?.let { throw it }
            return offers
        }
    }

    private val now = Instant.parse("2026-12-16T18:00:00Z")

    private fun state(server: AskAssistantServer = FakeServer(), opened: AnswersOpened = AnswersOpened(), storage: SettingsStorage = MemorySettingsStorage()) =
        AskAssistantState(server, "2026-12-14", opened, storage)

    /** An answer of a chat assistant: a sentence, the form in a code fence, and a sentence after it. */
    private val answer = """
        Here's a quick traybake that uses the chicken and leek on offer:

        ```
        MEAL PLANNER RECIPE
        Name: Chicken and leek traybake
        Serves: 4
        Time: 45 min

        Ingredients:
        800 g chicken thigh fillet
        2 leek
        500 g baby potatoes

        Steps:
        1. Heat the oven to 200 °C.
        2. Roast everything for 40 minutes.
        ```

        Enjoy! Tell me if you'd like a vegetarian version.
    """.trimIndent()

    @Test
    fun theRequestHoldsTheFormTheServingsTheTargetsAndTheWeeksOffersAndNothingElseOfTheAccount() = runTest {
        val server = FakeServer()
        val state = state(server)
        state.load()
        val request = state.request(Strings.English)!!

        assertEquals(listOf("profile", "ranked 2026-12-14", "offers 2026-12-14", "recipes"), server.asked, "only what it reads; nothing is sent")
        // The form, as the reader reads it, with its labels in English.
        for (line in listOf("```", "MEAL PLANNER RECIPE", "Name: <the dish's name>", "Serves: 4", "Time: <minutes> min", "Ingredients:", "Steps:")) {
            assertTrue(request.lines().contains(line), "the form's line \"$line\" in:\n$request")
        }
        // The servings my recipes usually make, the targets, and the week's offers with their stores, each once.
        assertTrue("- It is for 4 servings." in request)
        assertTrue("2150 kcal, 165 g protein, 34 g fibre, 210 g carbs, 72 g fat" in request)
        assertTrue("  - Albert Heijn: Kipdijfilet (25% korting)" in request)
        assertTrue("  - Jumbo: Prei (2 voor 2,00)" in request)
        assertTrue("  - Lidl: Spinazie" in request)
        assertEquals(1, Regex("Prei").findAll(request).count())
        assertTrue(request.endsWith("What I feel like eating:"), "the person goes on in the chat")

        for (choice in OffersInRequest.entries) {
            state.chooseOffers(choice)
            val asked = state.request(Strings.English)!!
            assertTrue("- It is for 4 servings." in asked && "Serves: 4" in asked && "2150 kcal" in asked, "with $choice:\n$asked")
            // Nothing else of the account: the profile's weight, height, age, goal, likes and dislikes, the suggested
            // targets and the maintenance level, nor a recipe's name.
            for (secret in listOf("83.7", "83,7", "181", "41", "0.35", "Korean", "mushroom", "2310", "151", "2687", "Chicken traybake", "Leek soup", "Recipe 1")) {
                assertFalse(secret in asked, "\"$secret\" is in the request with $choice:\n$asked")
            }
            // No name, e-mail address or server address can be in it: the state is never given any. Every line is a line
            // of the request's texts, a target, an offer or the form.
            val known = Regex("^(?:- |  - (?:Albert Heijn|Jumbo|Lidl): |```|MEAL PLANNER RECIPE|Name: |Serves: |Time: |Ingredients:|Steps:|<amount>|[12]\\. <a step>|Please suggest|What I feel like eating:|$)")
            assertEquals(emptyList(), asked.lines().filterNot { known.containsMatchIn(it) }, "with $choice")
            assertFalse("@" in asked)
            assertFalse("http" in asked)
        }
    }

    @Test
    fun eachChoiceOfOffersGivesItsRequestAndItsLineAndNoneHasNoOffersLine() = runTest {
        val state = state()
        assertNull(state.offersLine(Strings.English), "nothing to say before the load")
        state.load()
        fun offerLines() = state.request(Strings.English)!!.lines().filter { it.startsWith("  - ") }

        assertEquals(OffersInRequest.MINE, state.offersChoice, "Foods I use, until another is chosen")
        assertEquals(listOf("  - Albert Heijn: Kipdijfilet (25% korting)", "  - Jumbo: Prei (2 voor 2,00)", "  - Lidl: Spinazie"), offerLines())
        assertEquals("Offers on foods your recipes use, at your stores: 3 this week.", state.offersLine(Strings.English))

        state.chooseOffers(OffersInRequest.ALL)
        assertEquals(
            listOf("  - Albert Heijn: AH Zalmfilet 2 stuks (1 + 1 gratis)", "  - Jumbo: Zoete aardappel 1 kg (30% korting)", "  - Lidl: Halloumi 225 g (25% korting)"),
            offerLines(),
            "every offer at my stores, in the server's order: the biggest saving first",
        )
        assertTrue("- Use some of this week's offers at my stores where they suit the dish:" in state.request(Strings.English)!!)
        assertEquals("Every offer at your stores, the biggest savings first: 3 of 214 this week.", state.offersLine(Strings.English))
        assertEquals("Alle aanbiedingen bij je winkels, de grootste besparing eerst: 3 van 214 deze week.", state.offersLine(Strings.Dutch))

        state.chooseOffers(OffersInRequest.NONE)
        val none = state.request(Strings.English)!!
        assertEquals(emptyList(), offerLines())
        assertFalse("offers" in none, "no line for the offers:\n$none")
        assertFalse("aanbiedingen" in state.request(Strings.Dutch)!!)
        assertEquals("No offers: the request holds your servings and targets only.", state.offersLine(Strings.English))

        state.chooseOffers(OffersInRequest.MINE)
        assertEquals(3, offerLines().size, "back to the foods I use")
    }

    @Test
    fun theLineSaysWhenEveryOfferIsListedAndWhenThereAreNone() = runTest {
        val few = allOffers.copy(total = 3)
        val state = state(FakeServer(offers = few))
        state.load()
        state.chooseOffers(OffersInRequest.ALL)
        assertEquals("Every offer at your stores, the biggest savings first: 3 this week.", state.offersLine(Strings.English))

        val empty = state(FakeServer(offers = RankedOffers("2026-12-14", emptyList(), 0)))
        empty.load()
        empty.chooseOffers(OffersInRequest.ALL)
        assertEquals("No offers at your stores this week.", empty.offersLine(Strings.English))
        assertFalse("offers" in empty.request(Strings.English)!!, "no offers, no line for them")
    }

    @Test
    fun theChoiceOfOffersIsKeptForTheNextTime() = runTest {
        val storage = MemorySettingsStorage()
        val first = state(storage = storage)
        first.load()
        first.chooseOffers(OffersInRequest.ALL)

        val next = state(storage = storage)
        assertEquals(OffersInRequest.ALL, next.offersChoice, "the screen opened again")
        next.load()
        assertTrue("  - Jumbo: Zoete aardappel 1 kg (30% korting)" in next.request(Strings.English)!!)
        next.chooseOffers(OffersInRequest.NONE)
        assertEquals(OffersInRequest.NONE, state(storage = storage).offersChoice)

        // Over a re-created activity too, and a value this version does not know is "Foods I use".
        val saver = AskAssistantState.saver(FakeServer(), "2026-12-14", AnswersOpened(), storage)
        assertEquals(OffersInRequest.NONE, saver.restore(with(saver) { SaverScope { true }.save(next) }!!)!!.offersChoice)
        storage.set("askOffers", "SOME")
        assertEquals(OffersInRequest.MINE, state(storage = storage).offersChoice)
    }

    @Test
    fun theRequestIsInTheAppsLanguageWithTheFormsLabelsInEnglish() = runTest {
        val state = state()
        state.load()
        val request = state.request(Strings.Dutch)!!

        assertTrue(request.startsWith("Stel een recept voor me voor."))
        assertTrue("- Het is voor 4 porties." in request)
        assertTrue("2150 kcal, 165 g eiwit, 34 g vezels, 210 g koolhydraten, 72 g vet" in request)
        assertTrue(request.lines().containsAll(listOf("MEAL PLANNER RECIPE", "Name: <de naam van het gerecht>", "Ingredients:", "Steps:")))
        assertTrue(request.endsWith("Waar ik zin in heb:"))
    }

    @Test
    fun theServingsAreChosenAndWithoutAProfileOrOffersThoseLinesAreLeftOut() = runTest {
        val state = state(FakeServer(profileState = ProfileState(null, null, null, null)))
        state.load()
        state.stepServings(-1)
        state.stepServings(-1)
        state.stepServings(-1)
        state.stepServings(-1)
        assertEquals(1, state.servings, "not below one")

        val request = state.request(Strings.English)!!
        assertTrue("- It is for 1 serving." in request)
        assertTrue("Serves: 1" in request)
        assertFalse("targets" in request, "no profile, no targets")
        assertFalse("offers" in AssistantRequest.text(Strings.English, 2, null, emptyList()), "no offers, no line for them")
        assertEquals(2, AskAssistantState.usualServings(emptyList()), "two when no recipe says")
    }

    @Test
    fun whatCannotBeLoadedIsAFailureThatIsTriedAgain() = runTest {
        val server = FakeServer(failure = IOException("offline"))
        val state = state(server)
        state.load()
        assertIs<Load.Failed>(state.facts)
        assertNull(state.request(Strings.English))

        server.failure = null
        state.load()
        assertNotNull(state.request(Strings.English))
    }

    @Test
    fun withoutTheListOfAllOffersTheOtherChoicesStillGiveTheirRequestAndAllOffersSaysSoAndLoadsOnTryAgain() = runTest {
        val server = FakeServer(offersFailure = IOException("no such route"))
        val state = state(server)
        state.load()
        assertIs<Load.Ready<*>>(state.facts, "only the list of all offers failed: the screen does not")

        state.chooseOffers(OffersInRequest.MINE)
        assertNotNull(state.request(Strings.English))
        assertFalse(state.allOffersFailed)
        state.chooseOffers(OffersInRequest.NONE)
        assertNotNull(state.request(Strings.English))
        assertFalse(state.allOffersFailed)

        state.chooseOffers(OffersInRequest.ALL)
        assertNull(state.request(Strings.English), "never a request that silently lacks the offers")
        assertTrue(state.allOffersFailed)
        assertEquals(Strings.English(RecipesMsg.ASK_OFFERS_ALL_FAILED), state.offersLine(Strings.English))
        assertEquals(Strings.Dutch(RecipesMsg.ASK_OFFERS_ALL_FAILED), state.offersLine(Strings.Dutch))

        server.offersFailure = null
        state.load()
        assertFalse(state.allOffersFailed)
        assertTrue(state.request(Strings.English)!!.contains("  - "), "the offers are in the request")
    }

    @Test
    fun theTargetsFailingStillFailsTheScreenWhateverTheChoice() = runTest {
        val state = state(FakeServer(failure = IOException("offline"), offersFailure = IOException("no such route")))
        state.chooseOffers(OffersInRequest.NONE)
        state.load()
        assertIs<Load.Failed>(state.facts)
    }

    @Test
    fun theRequestItselfIsNoAnswerThoughItHoldsTheForm() = runTest {
        val state = state()
        state.load()
        val request = state.request(Strings.English)!!
        assertTrue(RecipeReader.read(request).fixedForm, "the reader finds the form in it")
        assertFalse(AskAssistantState.isAnswer(RecipeReader.read(request)))
        assertFalse(AskAssistantState.isAnswer(RecipeReader.read(state.request(Strings.Dutch)!!)))

        state.sent(now)
        assertNull(state.lookAtClipboard(now + 1.minutes) { request }, "the request still on the clipboard after Copy")
        assertTrue(state.watching(now + 1.minutes), "it goes on watching for the answer")
    }

    @Test
    fun afterARequestAReturnWithAnAnswerOnTheClipboardGivesItsRecipeOnceAndEndsTheWatch() = runTest {
        val server = FakeServer()
        val opened = AnswersOpened()
        val state = state(server, opened)
        state.load()
        state.sent(now)

        val recipe = state.lookAtClipboard(now + 10.minutes) { answer }

        assertNotNull(recipe)
        assertEquals("Chicken and leek traybake", recipe.name)
        assertEquals(4, recipe.servings)
        assertEquals(listOf("800 g chicken thigh fillet", "2 leek", "500 g baby potatoes"), recipe.ingredientLines)
        assertFalse(state.watching(now + 10.minutes), "found: the watch ends")
        assertEquals(listOf("profile", "ranked 2026-12-14", "offers 2026-12-14", "recipes"), server.asked, "nothing is saved: the server is asked nothing more")

        // The same text is not opened again, not on the next return of a later request either.
        state.sent(now + 20.minutes)
        var reads = 0
        assertNull(state.lookAtClipboard(now + 21.minutes) { reads++; "\n$answer\n" })
        assertEquals(1, reads)
        assertTrue(answer in opened)
    }

    @Test
    fun withoutARequestTheClipboardIsNotRead() = runTest {
        val state = state()
        state.load()
        var reads = 0
        assertNull(state.lookAtClipboard(now) { reads++; answer })
        assertEquals(0, reads, "nothing shared or copied: the clipboard is not looked at")
        assertFalse(state.watching(now))
    }

    @Test
    fun theWatchEndsAnHourAfterTheLastShareOrCopy() = runTest {
        val state = state()
        state.sent(now)
        assertTrue(state.watching(now + 59.minutes))
        var reads = 0
        assertNull(state.lookAtClipboard(now + 60.minutes) { reads++; answer })
        assertEquals(0, reads)

        state.sent(now + 60.minutes)
        assertTrue(state.watching(now + 100.minutes), "a share or copy again starts it again")
    }

    @Test
    fun aClipboardWithoutTheFormOrWithNothingReadableDoesNothing() = runTest {
        val state = state()
        state.sent(now)
        val plainRecipe = "Rice\nServes 2\n200 g rice\nBoil it."
        assertNull(state.lookAtClipboard(now + 1.minutes) { plainRecipe }, "a recipe not in the form is for Paste a recipe")
        assertNull(state.lookAtClipboard(now + 2.minutes) { "hunter2" })
        assertNull(state.lookAtClipboard(now + 3.minutes) { null }, "a clipboard that cannot be read says nothing")
        assertNull(state.lookAtClipboard(now + 4.minutes) { "MEAL PLANNER RECIPE\nName: Nothing\nSteps:\n1. Wait." }, "a form without ingredients")
        assertTrue(state.watching(now + 4.minutes), "it goes on watching")
    }

    @Test
    fun theServingsAndTheWatchAreKeptOverARecreatedActivityAndTheAnswersOpenedToo() = runTest {
        val opened = AnswersOpened()
        val state = state(opened = opened)
        state.load()
        state.stepServings(1)
        state.sent(now)
        val saver = AskAssistantState.saver(FakeServer(), "2026-12-14", opened, MemorySettingsStorage())
        val back = saver.restore(with(saver) { SaverScope { true }.save(state) }!!)!!
        assertEquals(5, back.servings)
        assertTrue(back.watching(now + 5.minutes))

        opened += answer
        val restored = AnswersOpened.Saver.restore(with(AnswersOpened.Saver) { SaverScope { true }.save(opened) }!!)!!
        assertTrue(answer in restored)
        assertFalse(answer.reversed() in restored, "kept as a hash, compared as the text")
    }

    /** Issue 576: Share opened and closed without a choice never calls `sent`; the return then reads nothing. */
    @Test
    fun aShareSheetClosedWithoutAChoiceArmsNothing() = runTest {
        val state = state()
        state.load()
        var reads = 0
        assertNull(state.lookAtClipboard(now + 1.minutes) { reads++; answer })
        assertEquals(0, reads, "the clipboard is not read, so the phone shows no notice")
        assertFalse(state.watching(now + 1.minutes))
    }

    /** Issue 576: Share with an app chosen ([AskAssistantState.sent]), then back in the app: one read, and the answer is found. */
    @Test
    fun aShareWithAnAppChosenIsLookedAtOnceOnTheReturn() = runTest {
        val state = state()
        state.load()
        state.sent(now)
        var reads = 0
        assertNull(state.lookAtClipboard(now + 1.minutes) { reads++; "not an answer yet" })
        assertEquals(1, reads)
        assertNotNull(state.lookAtClipboard(now + 2.minutes) { reads++; answer })
        assertEquals(2, reads)
    }
}
