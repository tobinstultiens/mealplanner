package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.api.AccountRequest
import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.RegistrationRequest
import dev.tobins.mealplanner.api.AddOn
import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.ManyRotationInput
import dev.tobins.mealplanner.api.RotationInput
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.DirectoryHelper
import dev.tobins.mealplanner.server.accounts.FakeDirectory
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.accounts.assetLinks
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.IngredientScope
import dev.tobins.mealplanner.server.ingredients.MealRef
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.ingredients.StockSource
import dev.tobins.mealplanner.server.plan.Batch
import dev.tobins.mealplanner.server.prices.DealVerdicts
import dev.tobins.mealplanner.server.recipes.CookingSync
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.PictureFixtures
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.RecipeStore
import java.io.File
import dev.tobins.mealplanner.api.AuthConfig
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.DayView
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DinnerMove
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.ComboName
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.DinnerSuggestions
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.KeepsChoice
import dev.tobins.mealplanner.api.LogEntry
import dev.tobins.mealplanner.api.LogFoodInput
import dev.tobins.mealplanner.api.LogTextInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.MealAdjustment
import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.MealChoice
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.MealLineChange
import dev.tobins.mealplanner.api.MealLines
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.MealStatus
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.api.Pantry
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.PrepInput
import dev.tobins.mealplanner.api.PrepSlot
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeKeeps
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShoppingAdvice
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingList
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.SparePortion
import dev.tobins.mealplanner.api.SpareMove
import dev.tobins.mealplanner.api.StandardChoice
import dev.tobins.mealplanner.api.StandardInput
import dev.tobins.mealplanner.api.StandardMeals
import dev.tobins.mealplanner.api.StandardSwitch
import dev.tobins.mealplanner.api.ToppingInput
import dev.tobins.mealplanner.api.ToppingsInput
import dev.tobins.mealplanner.api.VerdictKind
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPlan
import dev.tobins.mealplanner.api.WeekPlanning
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.server.prices.history.Verdict
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import dev.tobins.mealplanner.shopping.ShopSection
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.tobins.mealplanner.api.RecipeLinkInput
import dev.tobins.mealplanner.server.recipes.links.FakePages
import dev.tobins.mealplanner.server.recipes.links.RecipeLinks
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every account sees only its own data; offers and prices are the only shared things. */
class AccountsTest {
    private fun ApplicationTestBuilder.clientFor(token: String): HttpClient = createClient {
        install(ContentNegotiation) { json() }
        defaultRequest {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
        }
    }

    /**
     * The server's today for [start]: Monday 16 November 2026 unless a test moves it, so that the tests' preps are made on
     * days still to come and their batches end when the test says, whenever they run.
     */
    private var today: java.time.LocalDate = java.time.LocalDate.parse("2026-11-16")

    /**
     * [group]: only its members may log in (`MEALPLANNER_OIDC_GROUP`); null, as by default, any account. [directory]: the
     * registration helper, with registration switched on (issue 314); null, as by default, none. [links]: reading a
     * recipe's link (issue 537), on pages a test writes; null, as by default, links are not read.
     */
    private fun ApplicationTestBuilder.start(group: String? = null, directory: DirectoryHelper? = null, links: RecipeLinks? = null) {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, oidcGroup = group, registration = directory != null)
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null,
                verifier = TestTokens, today = { today }, directory = directory, links = links,
            )
        }
    }

    private val recipe = RecipeInput(title = "Alice's stew", servings = 2, ingredients = "400 | g | beef\n1 | onion | large", instructions = "Stew.")

    /** The requests for an account (issue 314) are the owner's alone: account 1, the first to log in here. */
    @Test
    fun onlyTheOwnerSeesAndDecidesOnRequestsForAnAccount() = testApplication {
        val directory = FakeDirectory()
        start(group = "mealplanner", directory = directory)
        val owner = clientFor("alice~mealplanner")
        val bob = clientFor("bob~mealplanner")
        assertTrue(owner.get("/api/me").body<Me>().approvesRequests)
        assertEquals(HttpStatusCode.Created, owner.post("/api/registration") { setBody(RegistrationRequest("zoe", "Zoe", "zoe@example.org", "a good long password")) }.status)
        assertEquals(HttpStatusCode.Created, bob.post("/api/registration") { setBody(RegistrationRequest("max", "Max", "max@example.org", "a good long password")) }.status)

        assertFalse(bob.get("/api/me").body<Me>().approvesRequests)
        for (response in listOf(bob.get("/api/registrations"), bob.post("/api/registrations/zoe/approve"), bob.post("/api/registrations/max/reject"))) {
            assertEquals(HttpStatusCode.Forbidden, response.status)
            val text = response.bodyAsText()
            assertTrue("not_owner" in text && "zoe" !in text && "max" !in text, text)
        }
        assertEquals(emptyList(), bob.get("/api/notifications").body<NotificationFacts>().accountRequests)
        assertEquals(listOf("register zoe", "register max"), directory.calls, "nothing decided")
        assertEquals(listOf("zoe", "max"), owner.get("/api/registrations").body<List<AccountRequest>>().map { it.username })
        assertEquals(listOf("zoe", "max"), owner.get("/api/notifications").body<NotificationFacts>().accountRequests)
    }

    @Test
    fun accountsCannotSeeOrChangeEachOthersData() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")

        // Alice fills her account.
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        val onion = alice.post("/api/ingredients") { setBody(IngredientInput("Shallot")) }.body<Ingredient>()
        alice.put("/api/pantry/on-hand/${onion.id}")
        alice.put("/api/profile") { setBody(Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)) }
        alice.put("/api/weights/2026-11-10") { setBody(70.0) }
        val day = alice.post("/api/log") { setBody(LogEntry(0, "2026-11-10", "Apple", 80.0, 0.5)) }.body<DayView>()
        val logId = day.extras.single().id

        // Bob sees none of it.
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/rating") { setBody(RatingInput(1)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}") { setBody(recipe.copy(title = "Bob's now")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${onion.id}") { setBody(IngredientInput("Mine")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/pantry/staples/${onion.id}").status)
        assertTrue(bob.get("/api/ingredients").body<List<Ingredient>>().none { it.name == "Shallot" })
        assertEquals(emptyList(), bob.get("/api/pantry").body<Pantry>().onHand)
        assertNull(bob.get("/api/profile").body<ProfileState>().profile)
        assertEquals(emptyList(), bob.get("/api/weights").body<WeightLog>().entries)
        assertEquals(emptyList(), bob.get("/api/days/2026-11-10").body<DayView>().extras)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/2026-11-09/meals/4/dinner") { setBody(MealChoice(stew.id)) }.status, "a recipe of another account")
        bob.delete("/api/log/$logId")
        assertEquals(HttpStatusCode.Conflict, bob.post("/api/plans/2026-11-09/generate").status, "no profile of his own yet")

        // ...and Alice's data is untouched.
        assertEquals(listOf("Alice's stew"), alice.get("/api/recipes").body<List<RecipeSummary>>().map { it.title })
        assertNull(alice.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary.rating)
        assertEquals(1, alice.get("/api/days/2026-11-10").body<DayView>().extras.size)
        assertEquals(listOf("Shallot"), alice.get("/api/pantry").body<Pantry>().onHand.map { it.name })

        // Shop sections set by hand are per account: Bob can neither see nor change Alice's, and
        // his ingredient of the same name keeps its automatic section.
        val placed = alice.put("/api/ingredients/${onion.id}/section") { setBody(SectionChoice("FRUIT_VEG")) }.body<IngredientSection>()
        assertTrue(placed.byHand)
        assertTrue(bob.get("/api/ingredients/sections").body<List<IngredientSection>>().none { it.ingredientId == onion.id })
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${onion.id}/section") { setBody(SectionChoice("FROZEN")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${onion.id}/section") { setBody(SectionChoice(null)) }.status)
        val bobsShallot = bob.post("/api/ingredients") { setBody(IngredientInput("Shallot")) }.body<Ingredient>()
        val bobsSection = bob.get("/api/ingredients/sections").body<List<IngredientSection>>().single { it.ingredientId == bobsShallot.id }
        assertEquals("OTHER", bobsSection.section)
        assertFalse(bobsSection.byHand)
        val alicesSection = alice.get("/api/ingredients/sections").body<List<IngredientSection>>().single { it.ingredientId == onion.id }
        assertEquals("FRUIT_VEG", alicesSection.section)
        assertEquals(HttpStatusCode.BadRequest, alice.put("/api/ingredients/${onion.id}/section") { setBody(SectionChoice("AISLE_42")) }.status)

        // Plans are per account too (without NEVO data here, Alice's plan stays empty, but it is hers).
        assertEquals(HttpStatusCode.OK, alice.post("/api/plans/2026-11-09/generate").status)
        bob.put("/api/profile") { setBody(Profile(weightKg = 80.0, heightCm = 180.0, ageYears = 30, sex = Sex.MALE, activity = ActivityLevel.LIGHT)) }
        assertTrue(bob.get("/api/plans/2026-11-09").body<WeekPlan>().days.all { it.meals.isEmpty() })
    }

    @Test
    fun eachAccountKeepsItsOwnPortionRange() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val body = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        suspend fun HttpClient.range() = get("/api/profile").body<ProfileState>().profile?.let { it.minPortions to it.maxPortions }

        alice.put("/api/profile") { setBody(body.copy(minPortions = 1.0, maxPortions = 2.0)) }
        assertNull(bob.range(), "Bob sees no profile, so no range of Alice's")
        // Bob's own range, and a save without one as an older app sends it, leave Alice's as it is.
        bob.put("/api/profile") { setBody(body.copy(minPortions = 0.5, maxPortions = 1.0)) }
        bob.put("/api/profile") { setBody("""{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT"}""") }
        assertEquals(0.5 to 1.0, bob.range())
        assertEquals(1.0 to 2.0, alice.range())
    }

    /** Issue 226: what was in a meal is the account's own, and so is what adjusting an eaten one takes from the stock. */
    @Test
    fun anotherAccountsMealCanNeitherBeReadNorAdjusted() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        val lines = "/api/plans/$week/meals/0/DINNER/lines"
        // Each has a stew of their own and an egg of their own, 600 g of eggs in stock.
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client.put("/api/profile") { setBody(Profile(80.0, 175.0, 40, Sex.FEMALE, ActivityLevel.LIGHT)) }
            client.post("/api/ingredients") { setBody(IngredientInput("Beef")) }
            val egg = client.post("/api/ingredients") { setBody(IngredientInput("Egg", gramsPerPiece = 60.0)) }.body<Ingredient>()
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            val id = db.userQueries.selectBySubject("sub-$name").executeAsOne().id
            IngredientScope(db, NevoFoods(FoodStore(db)), id).stock.putOnHandFrom(egg.id, java.time.LocalDate.parse(week), grams = 600.0, source = StockSource.STOCK_UP)
            Triple(client, id, stew to egg)
        }
        val (alice, aliceId, aliceMeal) = accounts.getValue("alice")
        val (bob, bobId, bobMeal) = accounts.getValue("bob")
        fun eggsLeft(id: Long, egg: Ingredient) = db.pantryQueries.selectStock(id, week, listOf(egg.id)).executeAsOne().grams
        db.planQueries.upsertMeal(aliceId, week, 0, "DINNER", aliceMeal.first.id, aliceMeal.first.title, 2.0, 800.0, 40.0, 0, 0, "EATEN")
        val adjusted = alice.put(lines) { setBody(MealAdjustment(listOf(MealLineChange(aliceMeal.second.id, 120.0)))) }.body<MealLines>()
        assertTrue(adjusted.adjusted)
        assertEquals(480.0, eggsLeft(aliceId, aliceMeal.second), "two of Alice's eggs, said after eating")

        // Bob has no meal there: Alice's is a 404 to read and to change.
        assertEquals(HttpStatusCode.NotFound, bob.get(lines).status)
        assertEquals(HttpStatusCode.NotFound, bob.put(lines) { setBody(MealAdjustment(emptyList())) }.status)
        // With a meal of his own in the same slot he sees only his; Alice's egg is not an ingredient of his.
        db.planQueries.upsertMeal(bobId, week, 0, "DINNER", bobMeal.first.id, bobMeal.first.title, 2.0, 800.0, 40.0, 0, 0, "EATEN")
        assertFalse(bob.get(lines).body<MealLines>().adjusted)
        assertEquals(HttpStatusCode.NotFound, bob.put(lines) { setBody(MealAdjustment(listOf(MealLineChange(aliceMeal.second.id, 60.0)))) }.status)
        assertFalse(bob.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().adjusted)
        // His own egg and his reset touch his meal and his stock only.
        bob.put(lines) { setBody(MealAdjustment(listOf(MealLineChange(bobMeal.second.id, 60.0)))) }
        assertEquals(540.0, eggsLeft(bobId, bobMeal.second))
        bob.put(lines) { setBody(MealAdjustment(emptyList())) }
        assertEquals(600.0, eggsLeft(bobId, bobMeal.second))

        assertEquals(adjusted, alice.get(lines).body<MealLines>())
        assertTrue(alice.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().adjusted)
        assertEquals(480.0, eggsLeft(aliceId, aliceMeal.second))
    }

    /**
     * Issue 358: the foods of a slot are the account's own. Another account's ingredient cannot be planned (404, as for a
     * recipe line), another account's foods cannot be changed or taken out through a slot of one's own, and the recipe
     * that holds them is not there for another account.
     */
    @Test
    fun anotherAccountsFoodsCanNeitherBePlannedNorChanged() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        val foods = "/api/plans/$week/meals/0/SNACK/foods"
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client.put("/api/profile") { setBody(Profile(80.0, 175.0, 40, Sex.FEMALE, ActivityLevel.LIGHT)) }
            client to client.post("/api/ingredients") { setBody(IngredientInput("Banana", gramsPerPiece = 120.0)) }.body<Ingredient>()
        }
        val (alice, aliceBanana) = accounts.getValue("alice")
        val (bob, bobBanana) = accounts.getValue("bob")
        assertEquals(HttpStatusCode.OK, alice.post(foods) { setBody(MealFoodInput(aliceBanana.id, 2.0, "piece")) }.status)
        val aliceSnack = alice.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single()
        val aliceFood = aliceSnack.foods.single()

        // Bob cannot plan Alice's banana, in an empty slot nor next to his own.
        assertEquals(HttpStatusCode.NotFound, bob.post(foods) { setBody(MealFoodInput(aliceBanana.id, 1.0, "piece")) }.status)
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days[0].meals.isEmpty())
        assertEquals(HttpStatusCode.OK, bob.post(foods) { setBody(MealFoodInput(bobBanana.id, 1.0, "piece")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.post(foods) { setBody(MealFoodInput(aliceBanana.id, 1.0, "piece")) }.status)
        // Nor change or take out Alice's food through his own slot, nor replace his with her banana.
        val bobFood = bob.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().foods.single()
        assertEquals(HttpStatusCode.NotFound, bob.put("$foods/${aliceFood.id}") { setBody(MealFoodInput(bobBanana.id, 3.0, "piece")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("$foods/${aliceFood.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("$foods/${bobFood.id}") { setBody(MealFoodInput(aliceBanana.id, 1.0, "piece")) }.status)
        // Nor read or change the recipe that holds Alice's foods.
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${aliceSnack.recipeId}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/meals/1/SNACK") { setBody(MealChoice(aliceSnack.recipeId)) }.status)

        // Alice's snack is as she made it, and Bob's his own.
        assertEquals(listOf(aliceFood), alice.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().foods)
        assertEquals(listOf(bobBanana.id to 1.0), bob.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().foods.map { it.ingredientId to it.amount })
        // Bob taking out his last food leaves Alice's slot and its recipe alone.
        assertEquals(HttpStatusCode.OK, bob.delete("$foods/${bobFood.id}").status)
        assertEquals(listOf(aliceFood), alice.get("/api/plans/$week").body<WeekPlan>().days[0].meals.single().foods)
        assertEquals(HttpStatusCode.OK, alice.get("/api/recipes/${aliceSnack.recipeId}").status)
    }

    /** Issue 362: a food is logged as eaten from the account's own catalogue only, and an entry is changed by its account alone. */
    @Test
    fun anotherAccountsFoodCanNeitherBeLoggedNorItsEntryChanged() = testApplication {
        start()
        val date = "2026-11-16"
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client to client.post("/api/ingredients") { setBody(IngredientInput("Banana", gramsPerPiece = 120.0)) }.body<Ingredient>()
        }
        val (alice, aliceBanana) = accounts.getValue("alice")
        val (bob, bobBanana) = accounts.getValue("bob")
        val aliceEntry = alice.post("/api/log/foods") { setBody(LogFoodInput(date, aliceBanana.id, 2.0, "piece")) }.body<DayView>().extras.single()

        // Bob cannot log Alice's banana, nor turn his own entry into it.
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/log/foods") { setBody(LogFoodInput(date, aliceBanana.id, 1.0, "piece")) }.status)
        assertEquals(emptyList(), bob.get("/api/days/$date").body<DayView>().extras)
        val bobEntry = bob.post("/api/log/foods") { setBody(LogFoodInput(date, bobBanana.id, 1.0, "piece")) }.body<DayView>().extras.single()
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/log/${bobEntry.id}/food") { setBody(MealFoodInput(aliceBanana.id, 1.0, "piece")) }.status)
        // Nor change, type over or remove Alice's entry.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/log/${aliceEntry.id}/food") { setBody(MealFoodInput(bobBanana.id, 3.0, "piece")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/log/${aliceEntry.id}") { setBody(LogTextInput("Mine now", 1.0, 0.0)) }.status)
        bob.delete("/api/log/${aliceEntry.id}")

        // Alice's day is as she logged it, and Bob's his own.
        assertEquals(listOf(aliceEntry), alice.get("/api/days/$date").body<DayView>().extras)
        assertEquals(listOf(bobEntry), bob.get("/api/days/$date").body<DayView>().extras)
        assertEquals(bobBanana.id, bobEntry.food?.ingredientId)
    }

    /**
     * Issue 465: the diary is the account's own. Another account neither reads its entries, groups or carbs and fat targets,
     * nor logs into them, nor changes an entry's time, food or numbers, nor removes one.
     */
    @Test
    fun anotherAccountsDiaryCanNeitherBeReadNorChanged() = testApplication {
        start()
        val date = "2026-11-16"
        val profile = Profile(80.0, 180.0, 30, Sex.MALE, ActivityLevel.LIGHT, carbsOverrideG = 220, fatOverrideG = 65)
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client.put("/api/profile") { setBody(if (name == "alice") profile else profile.copy(carbsOverrideG = null, fatOverrideG = null)) }
            client to client.post("/api/ingredients") { setBody(IngredientInput("Banana", gramsPerPiece = 120.0)) }.body<Ingredient>()
        }
        val (alice, aliceBanana) = accounts.getValue("alice")
        val (bob, bobBanana) = accounts.getValue("bob")
        val aliceDay = alice.post("/api/diary/foods") { setBody(LogFoodsInput(date, "12:00", listOf(MealFoodInput(aliceBanana.id, 1.0, "piece")))) }.body<DiaryDay>()
        val aliceEntry = aliceDay.groups.single().entries.single()

        // Bob sees none of it, and cannot log Alice's banana.
        val bobsEmpty = bob.get("/api/diary/$date").body<DiaryDay>()
        assertEquals(emptyList(), bobsEmpty.groups)
        assertEquals(null to null, bobsEmpty.targets?.let { it.carbsG to it.fatG })
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/diary/foods") { setBody(LogFoodsInput(date, "12:00", listOf(MealFoodInput(aliceBanana.id, 1.0, "piece")))) }.status)
        val bobEntry = bob.post("/api/diary/foods") { setBody(LogFoodsInput(date, "12:00", listOf(MealFoodInput(bobBanana.id, 1.0, "piece")))) }
            .body<DiaryDay>().groups.single().entries.single()

        // Nor change Alice's entry's time, food or numbers, nor remove it.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/diary/entries/${aliceEntry.id}/time") { setBody(EntryTimeInput("07:00")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/diary/entries/${aliceEntry.id}/food") { setBody(MealFoodInput(bobBanana.id, 3.0, "piece")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/diary/entries/${aliceEntry.id}/typed") { setBody(TypedEntry("Mine now", 1.0)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/diary/entries/${aliceEntry.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/diary/entries/${bobEntry.id}/food") { setBody(MealFoodInput(aliceBanana.id, 1.0, "piece")) }.status)

        // Alice's day is as she logged it, and Bob's his own.
        assertEquals(aliceDay, alice.get("/api/diary/$date").body<DiaryDay>())
        assertEquals(220 to 65, aliceDay.targets?.let { it.carbsG to it.fatG })
        assertEquals(listOf(bobEntry.id), bob.get("/api/diary/$date").body<DiaryDay>().groups.flatMap { g -> g.entries.map { it.id } })
    }

    /**
     * Issue 467: combos and the foods logged lately are the account's own. Another account neither lists them, nor logs,
     * renames, changes or deletes a combo, nor makes one of the other's food or of a group of the other's day.
     */
    @Test
    fun anotherAccountsCombosAndRecentFoodsCanNeitherBeReadNorChanged() = testApplication {
        start()
        val date = "2026-11-16"
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client to client.post("/api/ingredients") { setBody(IngredientInput("Banana", gramsPerPiece = 120.0)) }.body<Ingredient>()
        }
        val (alice, aliceBanana) = accounts.getValue("alice")
        val (bob, bobBanana) = accounts.getValue("bob")
        val snack = alice.post("/api/combos") { setBody(ComboInput("Snack", listOf(MealFoodInput(aliceBanana.id, 1.0, "piece")))) }.body<Combo>()
        val aliceDay = alice.post("/api/diary/combos") { setBody(LogComboInput(date, "10:00", snack.id)) }.body<DiaryDay>()
        val aliceGroup = aliceDay.groups.single()

        // Bob sees none of it.
        assertEquals(emptyList(), bob.get("/api/combos").body<List<Combo>>())
        assertEquals(emptyList(), bob.get("/api/diary/recent-foods").body<List<RecentFood>>())

        // Nor logs, renames, changes or deletes Alice's combo, nor makes one of her banana or her group.
        val bobsFood = listOf(MealFoodInput(bobBanana.id, 1.0, "piece"))
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/diary/combos") { setBody(LogComboInput(date, "10:00", snack.id)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/combos/${snack.id}/name") { setBody(ComboName("Mine now")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/combos/${snack.id}") { setBody(ComboInput("Mine now", bobsFood)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/combos/${snack.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/combos") { setBody(ComboInput("Hers", listOf(MealFoodInput(aliceBanana.id, 1.0, "piece")))) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/combos/from-group") { setBody(ComboFromGroupInput(aliceGroup.id, "Hers")) }.status)
        val bobs = bob.post("/api/combos") { setBody(ComboInput("Bob's snack", bobsFood)) }.body<Combo>()
        assertEquals(
            HttpStatusCode.NotFound,
            bob.put("/api/combos/${bobs.id}") { setBody(ComboInput("Bob's snack", listOf(MealFoodInput(aliceBanana.id, 1.0, "piece")))) }.status,
        )
        assertEquals(HttpStatusCode.NotFound, alice.post("/api/diary/combos") { setBody(LogComboInput(date, "11:00", bobs.id)) }.status)

        // Alice's combo, day and recent foods are as she made them, and Bob's his own.
        assertEquals(listOf(snack), alice.get("/api/combos").body<List<Combo>>())
        assertEquals(aliceDay, alice.get("/api/diary/$date").body<DiaryDay>())
        assertEquals(listOf(RecentFood(aliceBanana.id, "Banana", 1.0, "piece")), alice.get("/api/diary/recent-foods").body<List<RecentFood>>())
        assertEquals(listOf(bobs), bob.get("/api/combos").body<List<Combo>>())
        assertEquals(emptyList(), bob.get("/api/diary/$date").body<DiaryDay>().groups)
    }

    /**
     * Issue 471: the week's picks are the account's own. Another account neither lists them, nor picks, changes or unpicks
     * one of the other's recipes, nor logs a serving of the other's pick or recipe as eaten; its ranking has its recipes alone.
     */
    @Test
    fun anotherAccountsPicksCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        val date = "2026-11-17"
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client to client.post("/api/recipes") { setBody(recipe.copy(title = "Stew of $name")) }.body<RecipeDetail>().summary
        }
        val (alice, aliceStew) = accounts.getValue("alice")
        val (bob, bobStew) = accounts.getValue("bob")
        val alicePicks = alice.put("/api/picks/$week/${aliceStew.id}") { setBody(PickInput(2)) }.body<WeekPicks>()
        val alicePick = alicePicks.picks.single()

        // Bob sees none of it.
        assertEquals(emptyList(), bob.get("/api/picks/$week").body<WeekPicks>().picks)
        assertEquals(listOf(bobStew.id), bob.get("/api/recipes/ranked").body<RankedRecipes>().recipes.map { it.recipeId })

        // Nor picks, changes or unpicks Alice's recipe, nor logs a serving of her pick or her recipe.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/picks/$week/${aliceStew.id}") { setBody(PickInput(5)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/picks/$week/${aliceStew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/diary/picks") { setBody(LogPickInput(date, "19:00", alicePick.id)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/diary/recipes") { setBody(LogRecipeInput(date, "19:00", aliceStew.id)) }.status)
        // His own pick, of his own recipe, is his alone too.
        val bobPick = bob.put("/api/picks/$week/${bobStew.id}") { setBody(PickInput(1)) }.body<WeekPicks>().picks.single()
        assertEquals(HttpStatusCode.NotFound, alice.post("/api/diary/picks") { setBody(LogPickInput(date, "19:00", bobPick.id)) }.status)
        assertEquals(HttpStatusCode.NotFound, alice.delete("/api/picks/$week/${bobStew.id}").status)

        // Alice's picks and day are as she made them, and Bob's his own.
        assertEquals(alicePicks, alice.get("/api/picks/$week").body<WeekPicks>())
        assertEquals(emptyList(), alice.get("/api/diary/$date").body<DiaryDay>().groups)
        assertEquals(listOf(bobPick.id to 1), bob.get("/api/picks/$week").body<WeekPicks>().picks.map { it.id to it.servingsLeft })
        assertEquals(emptyList(), bob.get("/api/diary/$date").body<DiaryDay>().groups)
        assertEquals(listOf(aliceStew.id), alice.get("/api/recipes/ranked").body<RankedRecipes>().recipes.map { it.recipeId })
    }

    /**
     * Issue 535: another account's recipe can be neither copied, nor deleted with Undo, nor brought back once its account
     * deleted it; that account alone brings it back, picks included, and a copy is made only of one's own recipe, for oneself.
     */
    @Test
    fun anotherAccountsRecipeCanNeitherBeCopiedDeletedNorBroughtBack() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        alice.put("/api/picks/2026-11-16/${stew.id}") { setBody(PickInput(2)) }
        val picks = alice.get("/api/picks/2026-11-16").body<WeekPicks>()

        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes/${stew.id}/copy").status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes/${stew.id}/delete").status)
        assertEquals(listOf("Alice's stew"), alice.get("/api/recipes").body<List<RecipeSummary>>().map { it.title }, "neither copied nor deleted")

        assertEquals(HttpStatusCode.OK, alice.post("/api/recipes/${stew.id}/delete").status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes/${stew.id}/restore").status, "hers to bring back")
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}").status)

        assertEquals(stew.id, alice.post("/api/recipes/${stew.id}/restore").body<RecipeDetail>().summary.id, "his try took nothing from her")
        assertEquals(picks, alice.get("/api/picks/2026-11-16").body<WeekPicks>())
        val copy = alice.post("/api/recipes/${stew.id}/copy")
        assertEquals(HttpStatusCode.Created, copy.status)
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${copy.body<RecipeDetail>().summary.id}").status, "her copy is hers")
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
    }

    /**
     * Issue 474: the list of the week's picks is the account's own. Another account does not see its rows or own items, and
     * ticking the same keys, ticking again or deleting and ticking the other's own item changes only its own list.
     */
    @Test
    fun anotherAccountsListOfThePicksCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        suspend fun HttpClient.list() = get("/api/shopping/$week").body<WeekShopping>()
        suspend fun HttpClient.tick(key: String, checked: Boolean) = put("/api/shopping/$week") { setBody(ShoppingCheck(key, checked)) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        alice.put("/api/picks/$week/${stew.id}") { setBody(PickInput(2)) }
        val coffee = alice.post("/api/shopping/$week/extras") { setBody(ShoppingExtraInput("Coffee")) }.body<WeekShopping>()
            .groups.flatMap { it.rows }.single { it.name == "Coffee" }
        val rows = alice.list().groups.flatMap { it.rows }
        // The beef is linked to no ingredient, so its key (t:beef) would be the same in Bob's list.
        val beef = rows.single { it.name == "Beef" }.key
        assertEquals("t:beef", beef)
        alice.tick(beef, true)
        val hers = alice.list()

        // Bob sees none of it.
        assertEquals(emptyList(), bob.list().groups)

        // Her tick is not his to tick again; her own item not his to tick or delete. Un-ticking and ticking the same key
        // change his own ticks, which name no row of his list.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/shopping/$week/again") { setBody(ShoppingRowKey(beef)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.tick(coffee.key, true).status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/shopping/$week/extras/${coffee.key.removePrefix("x:")}").status)
        assertEquals(HttpStatusCode.OK, bob.tick(beef, false).status)
        assertEquals(HttpStatusCode.OK, bob.tick(beef, true).status)
        assertEquals(emptyList(), bob.list().groups)
        assertEquals(hers, alice.list())

        // Her un-tick leaves his tick, which his own pick of the same stew shows; hers is un-ticked.
        alice.tick(beef, false)
        val his = bob.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        bob.put("/api/picks/$week/${his.id}") { setBody(PickInput(2)) }
        assertEquals(listOf(beef), bob.list().groups.flatMap { it.rows }.filter { it.checked }.map { it.key })
        assertTrue(alice.list().groups.flatMap { it.rows }.none { it.checked })
    }

    /**
     * Issue 475: what an account eats often, and its suggestions to stock up, are its own. Another account's log counts
     * nothing for it, and it neither sees the other's suggestions nor puts one on its list or dismisses it.
     */
    @Test
    fun anotherAccountsLogAndSuggestionsToStockUpCanNeitherBeReadNorChanged() = testApplication {
        pickServer()
        val week = PICK_WEEK
        val accounts = listOf("alice", "bob").associateWith { name -> pickClient(name).let { it to it.pickKitchen() } }
        val (alice, aliceKitchen) = accounts.getValue("alice")
        val (bob, bobKitchen) = accounts.getValue("bob")
        suspend fun HttpClient.list() = get("/api/shopping/$week").body<WeekShopping>()
        suspend fun HttpClient.logOn(days: IntRange, id: Long) = days.forEach { back ->
            val date = java.time.LocalDate.parse(week).minusDays(back.toLong()).toString()
            assertEquals(HttpStatusCode.Created, post("/api/diary/foods") { setBody(LogFoodsInput(date, "12:00", listOf(MealFoodInput(id, 100.0, "g")))) }.status)
        }
        // Alice eats chicken on 8 days, Bob on 4 of the same days: hers do not make his often.
        alice.logOn(0..7, aliceKitchen.chicken.id)
        bob.logOn(0..3, bobKitchen.chicken.id)
        val hers = alice.list()
        assertEquals(listOf(aliceKitchen.chicken.id to 8), hers.stockUp.map { it.ingredientId to it.days })
        assertEquals(emptyList(), bob.list().stockUp)

        // Bob can neither put her suggestion on his list nor dismiss it.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/shopping/$week/stock-up/${aliceKitchen.chicken.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/shopping/$week/stock-up/${aliceKitchen.chicken.id}").status)
        assertEquals(hers, alice.list())
        assertEquals(WeekShopping(week, emptyList()), bob.list())

        // His own, once often, is his alone: her dismissing hers and his putting his on his list change only their own.
        bob.logOn(4..7, bobKitchen.chicken.id)
        assertEquals(listOf(bobKitchen.chicken.id to 8), bob.list().stockUp.map { it.ingredientId to it.days })
        assertEquals(HttpStatusCode.OK, alice.delete("/api/shopping/$week/stock-up/${aliceKitchen.chicken.id}").status)
        assertEquals(listOf(bobKitchen.chicken.id), bob.list().stockUp.map { it.ingredientId })
        assertEquals(HttpStatusCode.OK, bob.put("/api/shopping/$week/stock-up/${bobKitchen.chicken.id}").status)
        assertEquals(listOf("Chicken"), bob.list().groups.flatMap { g -> g.rows.map { it.name } })
        assertEquals(emptyList(), alice.list().groups)
        assertEquals(emptyList(), alice.list().stockUp)
    }

    /** Issue 226: a recipe's toppings and its quick add-ons are the account's own. */
    @Test
    fun anotherAccountsToppingsAndAddOnsCanNeitherBeReadNorChanged() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        // Each has a stew and an egg; Alice's stew has the egg as a topping and a meal that had cheese added.
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            val egg = client.post("/api/ingredients") { setBody(IngredientInput("Egg", gramsPerPiece = 60.0)) }.body<Ingredient>()
            val cheese = client.post("/api/ingredients") { setBody(IngredientInput("Cheese")) }.body<Ingredient>()
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            Triple(client, db.userQueries.selectBySubject("sub-$name").executeAsOne().id, Triple(stew, egg, cheese))
        }
        val (alice, aliceId, aliceKitchen) = accounts.getValue("alice")
        val (bob, _, bobKitchen) = accounts.getValue("bob")
        val (stew, egg, cheese) = aliceKitchen
        assertEquals(HttpStatusCode.OK, alice.put("/api/recipes/${stew.id}/toppings") { setBody(ToppingsInput(listOf(ToppingInput(egg.id, 60.0)))) }.status)
        db.planQueries.upsertMeal(aliceId, week, 0, "DINNER", stew.id, stew.title, 1.0, 800.0, 40.0, 0, 0, "PLANNED")
        alice.put("/api/plans/$week/meals/0/DINNER/lines") { setBody(MealAdjustment(listOf(MealLineChange(cheese.id, 30.0)))) }
        val alicesAddOns = alice.get("/api/recipes/${stew.id}/add-ons").body<List<AddOn>>()
        assertEquals(listOf("Egg", "Cheese"), alicesAddOns.map { it.name })

        // Alice's recipe is a 404 to Bob, for its add-ons and its toppings alike.
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}/add-ons").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/toppings") { setBody(ToppingsInput(listOf(ToppingInput(bobKitchen.second.id, 60.0)))) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/toppings") { setBody(ToppingsInput(emptyList())) }.status)
        // On his own recipe, Alice's egg is no ingredient of his; his add-ons have nothing of Alice's meals.
        val bobsStew = bobKitchen.first
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${bobsStew.id}/toppings") { setBody(ToppingsInput(listOf(ToppingInput(egg.id, 60.0)))) }.status)
        assertEquals(emptyList(), bob.get("/api/recipes/${bobsStew.id}/add-ons").body<List<AddOn>>())
        assertEquals(emptyList(), bob.get("/api/recipes/${bobsStew.id}").body<RecipeDetail>().toppings)
        // His own topping is his only.
        bob.put("/api/recipes/${bobsStew.id}/toppings") { setBody(ToppingsInput(listOf(ToppingInput(bobKitchen.third.id, 20.0)))) }
        assertEquals(listOf("Cheese"), bob.get("/api/recipes/${bobsStew.id}/add-ons").body<List<AddOn>>().map { it.name })

        assertEquals(alicesAddOns, alice.get("/api/recipes/${stew.id}/add-ons").body<List<AddOn>>())
        assertEquals(listOf(egg.id to 60.0), alice.get("/api/recipes/${stew.id}").body<RecipeDetail>().toppings.map { it.ingredientId to it.grams })
    }

    /**
     * A recipe line saved with its ingredient (issue 340) has one of the account's own: another account's is refused in a
     * new recipe and in a changed one, and nothing is saved; a recipe whose lines have Alice's ingredients is Alice's alone.
     */
    @Test
    fun aLineCannotBeSavedWithAnotherAccountsIngredient() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val alicesBeef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        val bobsBeef = bob.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        fun stew(beef: Ingredient) = RecipeInput("Stew", 2, lines = listOf(RecipeLineInput(400.0, "g", "stewing meat", beef.id)))
        val alicesStew = alice.post("/api/recipes") { setBody(stew(alicesBeef)) }.body<RecipeDetail>()

        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes") { setBody(stew(alicesBeef)) }.status)
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        val bobsStew = bob.post("/api/recipes") { setBody(stew(bobsBeef)) }.body<RecipeDetail>()
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${bobsStew.summary.id}") { setBody(stew(alicesBeef)) }.status)
        assertEquals(bobsStew, bob.get("/api/recipes/${bobsStew.summary.id}").body<RecipeDetail>(), "his stew as it was, with his beef")

        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${alicesStew.summary.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${alicesStew.summary.id}") { setBody(stew(bobsBeef)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/recipes/${alicesStew.summary.id}").status)
        assertEquals(alicesStew, alice.get("/api/recipes/${alicesStew.summary.id}").body<RecipeDetail>())
        assertEquals(listOf(alicesBeef.id), alicesStew.ingredients.map { it.ingredientId })
    }

    /**
     * A product's own values and portions (issue 351) are its account's: Bob sees none of them, cannot change them (404, as
     * for an ingredient that does not exist), and a line of his in a portion of hers is refused; his own ingredient of the
     * same name has portions of its own.
     */
    @Test
    fun aProductsValuesAndPortionsAreItsAccountsAlone() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(400.0, 30.0, null, null, null, null, null, null))
        val hers = IngredientInput("Protein bar", label = label, portions = listOf(Portion("bar", grams = 45.0)))
        val bar = alice.post("/api/ingredients") { setBody(hers) }.body<Ingredient>()
        val snack = alice.post("/api/recipes") { setBody(RecipeInput("Snack", 1, lines = listOf(RecipeLineInput(2.0, "bar", "Protein bar", bar.id)))) }.body<RecipeDetail>()

        assertTrue(bob.get("/api/ingredients").body<List<Ingredient>>().none { it.label != null || it.portions.isNotEmpty() })
        val changed = IngredientInput("Protein bar", label = label.copy(per100 = label.per100.copy(kcal = 1.0)), portions = listOf(Portion("bar", grams = 1.0)))
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${bar.id}") { setBody(changed) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${bar.id}") { setBody(IngredientInput("Protein bar", portions = emptyList())) }.status)
        val lines = listOf(RecipeLineInput(2.0, "bar", "Protein bar", bar.id))
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes") { setBody(RecipeInput("Snack", 1, lines = lines)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/recipes/lines") { setBody(lines) }.status)

        val his = bob.post("/api/ingredients") { setBody(IngredientInput("Protein bar", portions = listOf(Portion("bar", grams = 60.0)))) }.body<Ingredient>()
        val hisSnack = bob.post("/api/recipes") { setBody(RecipeInput("Snack", 1, lines = listOf(RecipeLineInput(2.0, "bar", "Protein bar", his.id)))) }.body<RecipeDetail>()
        assertEquals(120.0, hisSnack.ingredients.single().grams)
        bob.put("/api/ingredients/${his.id}") { setBody(IngredientInput("Protein bar", portions = emptyList())) }

        val hersNow = alice.get("/api/ingredients").body<List<Ingredient>>().single { it.id == bar.id }
        assertEquals(Triple(label, listOf(Portion("bar", grams = 45.0)), emptyList<String>()), Triple(hersNow.label, hersNow.portions, hersNow.removedPortions))
        assertEquals(snack, alice.get("/api/recipes/${snack.summary.id}").body<RecipeDetail>(), "her snack counts as it did")
        assertEquals(90.0, snack.ingredients.single().grams)
    }

    /** The unit an ingredient was last saved in (issue 346) is the account's own: Bob saving the same food in another unit changes nothing for Alice. */
    @Test
    fun theUnitLastSavedForAnIngredientIsEachAccountsOwn() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val alicesBeef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        val bobsBeef = bob.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        suspend fun HttpClient.lastUnit() = get("/api/ingredients").body<List<Ingredient>>().single { it.name == "Beef" }.lastUnit
        alice.post("/api/recipes") { setBody(RecipeInput("Stew", 2, lines = listOf(RecipeLineInput(400.0, "g", "beef", alicesBeef.id)))) }

        bob.post("/api/recipes") { setBody(RecipeInput("Roast", 2, lines = listOf(RecipeLineInput(2.0, "piece", "beef", bobsBeef.id)))) }
        assertEquals("g", alice.lastUnit())
        assertEquals("piece", bob.lastUnit())
    }

    /**
     * Lines read as a save would read them (`POST /api/recipes/lines`, issue 342) are read with the asking account's
     * catalogue and links of texts alone: Bob's text that Alice linked means nothing to him, and Alice's ingredient on a
     * line of his is refused as one that does not exist. Nothing is saved for either.
     */
    @Test
    fun linesAreLookedUpInTheAskingAccountsCatalogueAlone() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val alicesBeef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        alice.put("/api/mappings") { setBody(MappingRequest("rundvlees", ingredientId = alicesBeef.id)) }
        val pasted = listOf(RecipeLineInput(400.0, "g", "rundvlees"))

        assertEquals(listOf(alicesBeef.id), alice.post("/api/recipes/lines") { setBody(pasted) }.body<List<MappedLine>>().map { it.ingredientId })
        assertEquals(listOf(null), bob.post("/api/recipes/lines") { setBody(pasted) }.body<List<MappedLine>>().map { it.ingredientId })
        val withHers = bob.post("/api/recipes/lines") { setBody(listOf(RecipeLineInput(400.0, "g", "beef", alicesBeef.id))) }
        assertEquals(HttpStatusCode.NotFound, withHers.status)
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(emptyList(), alice.get("/api/recipes").body<List<RecipeSummary>>())

        // Bob taking his link of the text away takes nothing of hers (issue 424).
        val bobsBeef = bob.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        bob.put("/api/mappings") { setBody(MappingRequest("rundvlees", ingredientId = bobsBeef.id)) }
        assertEquals(HttpStatusCode.NoContent, bob.delete("/api/mappings?text=rundvlees").status)
        assertEquals(listOf(null), bob.post("/api/recipes/lines") { setBody(pasted) }.body<List<MappedLine>>().map { it.ingredientId })
        assertEquals(listOf(alicesBeef.id), alice.post("/api/recipes/lines") { setBody(pasted) }.body<List<MappedLine>>().map { it.ingredientId })
    }

    @Test
    fun anotherAccountsPrepsAndKeepsCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        // Each has a stew that keeps; Alice preps hers from Tuesday to Thursday and skips Wednesday's.
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        val bobsStew = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's stew")) }.body<RecipeDetail>().summary
        alice.put("/api/recipes/${stew.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        bob.put("/api/recipes/${bobsStew.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        val meals = listOf(PrepSlot("2026-11-17", MealSlot.DINNER), PrepSlot("2026-11-18", MealSlot.LUNCH), PrepSlot("2026-11-19", MealSlot.DINNER))
        val plan = alice.post("/api/plans/$week/preps") { setBody(PrepInput(stew.id, "2026-11-17", meals = meals)) }.body<WeekPlan>()
        val prep = plan.days.flatMap { it.meals }.mapNotNull { it.prep }.first()
        alice.put("/api/plans/$week/meals/2/LUNCH/status") { setBody(MealStatus.SKIPPED) }
        val alicesWeek = alice.get("/api/plans/$week").body<WeekPlan>()
        val alicesSpare = alice.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>()
        assertEquals(1, alicesSpare.size)

        // Bob can neither set the keeps of Alice's stew nor prep it, and sees nothing of her prep.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/keeps") { setBody(RecipeKeeps(days = 7)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/preps") { setBody(PrepInput(stew.id, "2026-11-17", meals = meals)) }.status)
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days.all { it.meals.isEmpty() })
        assertEquals(emptyList(), bob.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>())
        // Nor remove it or eat its spare share: her prep is a 404 to him, also with a prep of his own.
        bob.post("/api/plans/$week/preps") { setBody(PrepInput(bobsStew.id, "2026-11-17", meals = meals)) }
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/plans/$week/preps/${prep.id}").status)
        val move = SpareMove(PrepSlot("2026-11-18", MealSlot.LUNCH), PrepSlot("2026-11-20", MealSlot.LUNCH))
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/preps/${prep.id}/spare") { setBody(move) }.status)
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days.flatMap { it.meals }.all { it.recipeId == bobsStew.id && it.prep!!.id != prep.id })

        assertEquals(alicesWeek, alice.get("/api/plans/$week").body<WeekPlan>())
        assertEquals(alicesSpare, alice.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>())
        assertEquals(3, alice.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary.keepsDays)
    }

    @Test
    fun anotherAccountsStandardMealsCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        // Each has beef of their own and a stew for dinner; Alice makes hers a standard meal, which makes her beef a staple, and eats it on Tuesday.
        val bobsBeef = listOf(alice, bob).map { it.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>() }.last()
        val stew = alice.post("/api/recipes") { setBody(recipe.copy(mealSlots = listOf(MealSlot.DINNER))) }.body<RecipeDetail>().summary
        val bobsStew = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's stew", mealSlots = listOf(MealSlot.DINNER))) }.body<RecipeDetail>().summary
        assertEquals(listOf("Beef"), alice.put("/api/recipes/${stew.id}/standard") { setBody(StandardInput(true)) }.body<StandardSwitch>().addedStaples)
        assertTrue(alice.put("/api/plans/$week/meals/1/DINNER/standard") { setBody(StandardChoice(stew.id, eaten = true)) }.status.isSuccess())
        val alicesWeek = alice.get("/api/plans/$week").body<WeekPlan>()
        val alicesPantry = alice.get("/api/pantry").body<Pantry>()

        // Bob reads none of her standard meals, and can neither mark, unmark nor choose hers: each a 404.
        assertEquals(emptyList(), bob.get("/api/plans/$week/standard-meals").body<StandardMeals>().meals)
        for (standard in listOf(true, false)) {
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/standard") { setBody(StandardInput(standard)) }.status)
        }
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/meals/2/DINNER/standard") { setBody(StandardChoice(stew.id)) }.status)
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days.all { it.meals.isEmpty() })
        assertEquals(emptyList(), bob.get("/api/pantry").body<Pantry>().staples, "her marking made none of his staples")

        // His own marking makes his beef a staple, not hers, and his stew is no standard meal of hers to choose.
        assertEquals(listOf("Beef"), bob.put("/api/recipes/${bobsStew.id}/standard") { setBody(StandardInput(true)) }.body<StandardSwitch>().addedStaples)
        assertEquals(listOf(bobsBeef.id), bob.get("/api/pantry").body<Pantry>().staples.map { it.id })
        assertEquals(HttpStatusCode.NotFound, alice.put("/api/plans/$week/meals/2/DINNER/standard") { setBody(StandardChoice(bobsStew.id)) }.status)
        assertEquals(alicesWeek, alice.get("/api/plans/$week").body<WeekPlan>())
        assertEquals(alicesPantry, alice.get("/api/pantry").body<Pantry>())
        assertEquals(setOf(stew.id), alice.get("/api/plans/$week/standard-meals").body<StandardMeals>().meals.mapTo(HashSet()) { it.recipeId })
    }

    @Test
    fun anotherAccountsPlanningCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        val (stew, soup) = listOf("Alice's stew", "Alice's soup").map { title ->
            alice.post("/api/recipes") { setBody(recipe.copy(title = title, mealSlots = listOf(MealSlot.DINNER))) }.body<RecipeDetail>().summary
        }
        bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's stew", mealSlots = listOf(MealSlot.DINNER))) }
        // Alice chooses her stew for the week's dinners and hides her soup.
        alice.put("/api/plans/$week/planning/picks/${stew.id}")
        val alicesPlanning = alice.put("/api/plans/$week/planning/not-this-week/${soup.id}").body<WeekPlanning>()
        assertEquals(listOf(stew.id) to listOf(soup.id), alicesPlanning.picks.map { it.recipeId } to alicesPlanning.notThisWeek.map { it.recipeId })

        // Bob reads none of it, finds none of her recipes, and can neither choose nor hide hers (404); taking hers out changes nothing.
        val bobsPlanning = bob.get("/api/plans/$week/planning").body<WeekPlanning>()
        assertEquals(emptyList(), bobsPlanning.picks)
        assertEquals(emptyList(), bobsPlanning.notThisWeek)
        assertEquals(0, bob.get("/api/plans/$week").body<WeekPlan>().dinnersChosen)
        assertEquals(listOf("Bob's stew"), bob.get("/api/plans/$week/planning/suggestions?q=").body<DinnerSuggestions>().suggestions.map { it.title })
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/planning/picks/${soup.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/planning/not-this-week/${stew.id}").status)
        assertTrue(bob.delete("/api/plans/$week/planning/picks/${stew.id}").status.isSuccess())
        assertTrue(bob.delete("/api/plans/$week/planning/not-this-week/${soup.id}").status.isSuccess())
        // His "Done" plans his week with his own recipe, and leaves hers as they were.
        val bobsWeek = bob.post("/api/plans/$week/planning/done").body<WeekPlan>()
        assertTrue(bobsWeek.days.flatMap { it.meals }.none { it.recipeId == stew.id || it.recipeId == soup.id })
        assertEquals(alicesPlanning, alice.get("/api/plans/$week/planning").body<WeekPlanning>())
        assertEquals(1, alice.get("/api/plans/$week").body<WeekPlan>().dinnersChosen)

        // Her "Done" puts her stew on a day; Bob can't move her dinner: his week has none there (his stew has no nutrition to plan with).
        val alicesWeek = alice.post("/api/plans/$week/planning/done").body<WeekPlan>()
        val dinner = alicesWeek.days.flatMap { it.meals }.single { it.recipeId == stew.id && it.slot == MealSlot.DINNER }
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/meals/${dinner.day}/DINNER/move") { setBody(DinnerMove((dinner.day + 1) % 7)) }.status)
        assertEquals(alicesWeek, alice.get("/api/plans/$week").body<WeekPlan>())
    }

    @Test
    fun anotherAccountsSidesCanNeitherBeReadNorChanged() = testApplication {
        start()
        val week = "2026-11-16"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        // Alice has a bowl on Tuesday's dinner and Wednesday's lunch, each with half a serving of her salad next to it; she skips Wednesday's.
        val salad = alice.post("/api/recipes") { setBody(recipe.copy(title = "Alice's salad")) }.body<RecipeDetail>().summary
        val bowl = alice.post("/api/recipes") { setBody(recipe.copy(title = "Alice's bowl")) }.body<RecipeDetail>().summary
        alice.put("/api/recipes/${salad.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        for (meal in listOf("1/DINNER", "2/LUNCH")) alice.put("/api/plans/$week/meals/$meal") { setBody(MealChoice(bowl.id)) }
        val meals = listOf(PrepSlot("2026-11-17", MealSlot.DINNER), PrepSlot("2026-11-18", MealSlot.LUNCH))
        val plan = alice.post("/api/plans/$week/preps") { setBody(PrepInput(salad.id, "2026-11-17", meals = meals, side = 0.5)) }.body<WeekPlan>()
        val prep = plan.days.flatMap { it.meals }.mapNotNull { it.side?.prep }.first()
        alice.put("/api/plans/$week/meals/2/LUNCH/status") { setBody(MealStatus.SKIPPED) }
        val alicesWeek = alice.get("/api/plans/$week").body<WeekPlan>()
        val alicesSpare = alice.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>()
        assertEquals(listOf(true), alicesSpare.map { it.side })

        // Bob sees none of her sides, can't take her salad as one, nor remove one of hers, her prep or eat her spare side.
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days.all { it.meals.isEmpty() })
        assertEquals(emptyList(), bob.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>())
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/preps") { setBody(PrepInput(salad.id, "2026-11-17", meals = meals, side = 0.5)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/plans/$week/meals/1/DINNER/side").status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/plans/$week/preps/${prep.id}").status)
        val move = SpareMove(PrepSlot("2026-11-18", MealSlot.LUNCH), PrepSlot("2026-11-18", MealSlot.DINNER))
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/preps/${prep.id}/spare") { setBody(move) }.status)
        // Sides of his own next to his own meals in the same slots leave hers as they are.
        val bobsSalad = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's salad")) }.body<RecipeDetail>().summary
        bob.put("/api/recipes/${bobsSalad.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        // His mains are a bowl of his own: a side is never the recipe of the main it goes with (issue 263).
        val bobsBowl = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's bowl")) }.body<RecipeDetail>().summary
        for (meal in listOf("1/DINNER", "2/LUNCH")) bob.put("/api/plans/$week/meals/$meal") { setBody(MealChoice(bobsBowl.id)) }
        val bobs = bob.post("/api/plans/$week/preps") { setBody(PrepInput(bobsSalad.id, "2026-11-17", meals = meals, side = 0.25)) }.body<WeekPlan>()
        assertTrue(bobs.days.flatMap { it.meals }.mapNotNull { it.side }.all { it.recipeId == bobsSalad.id && it.prep.id != prep.id })
        bob.put("/api/plans/$week/meals/2/LUNCH/status") { setBody(MealStatus.EATEN) }

        assertEquals(alicesWeek, alice.get("/api/plans/$week").body<WeekPlan>())
        assertEquals(alicesSpare, alice.get("/api/preps/spare/2026-11-18").body<List<SparePortion>>())
    }

    @Test
    fun anotherAccountsBatchOfMealsAndSidesCanNeitherGrowNorBeRead() = testApplication {
        start()
        val week = "2026-11-16"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        // Issue 269: Alice's salad is her Tuesday dinner and half a serving next to her bowl on Wednesday's lunch; she has a bowl on Thursday too.
        val salad = alice.post("/api/recipes") { setBody(recipe.copy(title = "Alice's salad")) }.body<RecipeDetail>().summary
        val bowl = alice.post("/api/recipes") { setBody(recipe.copy(title = "Alice's bowl")) }.body<RecipeDetail>().summary
        alice.put("/api/recipes/${salad.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        for (meal in listOf("2/LUNCH", "3/DINNER")) alice.put("/api/plans/$week/meals/$meal") { setBody(MealChoice(bowl.id)) }
        val shares = listOf(PrepSlot("2026-11-17", MealSlot.DINNER), PrepSlot("2026-11-18", MealSlot.LUNCH, side = 0.5))
        val plan = alice.post("/api/plans/$week/preps") { setBody(PrepInput(salad.id, "2026-11-17", meals = shares)) }.body<WeekPlan>()
        val id = plan.days[1].meals.single { it.slot == MealSlot.DINNER }.prep!!.id
        val alicesWeek = alice.get("/api/plans/$week").body<WeekPlan>()
        val thursday = PrepSlot("2026-11-19", MealSlot.DINNER, side = 0.5)

        // Bob, with a bowl of his own on Thursday, can't add a side of her batch next to it, and doesn't see her batch.
        val bobsBowl = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's bowl")) }.body<RecipeDetail>().summary
        for (meal in listOf("2/LUNCH", "3/DINNER")) bob.put("/api/plans/$week/meals/$meal") { setBody(MealChoice(bobsBowl.id)) }
        assertEquals(HttpStatusCode.NotFound, bob.post("/api/plans/$week/preps/$id/sides") { setBody(thursday) }.status)
        assertTrue(bob.get("/api/plans/$week").body<WeekPlan>().days.flatMap { it.meals }.all { it.prep == null && it.side == null })
        assertEquals(listOf(id), alicesWeek.batchesToMake.map { it.prep.id }, "her batch is hers to grow (issue 263)")
        assertEquals(emptyList(), bob.get("/api/plans/$week").body<WeekPlan>().batchesToMake, "and not offered to him")
        // His own batch of meals and sides in the same slots, grown by a side on Thursday, leaves hers as it is; she can't grow his.
        val bobsSalad = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's salad")) }.body<RecipeDetail>().summary
        bob.put("/api/recipes/${bobsSalad.id}/keeps") { setBody(RecipeKeeps(days = 3)) }
        val bobs = bob.post("/api/plans/$week/preps") { setBody(PrepInput(bobsSalad.id, "2026-11-17", meals = shares)) }.body<WeekPlan>()
        val bobsId = bobs.days[1].meals.single { it.slot == MealSlot.DINNER }.prep!!.id
        val grown = bob.post("/api/plans/$week/preps/$bobsId/sides") { setBody(thursday) }.body<WeekPlan>()
        assertEquals(listOf(false, true, true), grown.days[3].meals.single { it.slot == MealSlot.DINNER }.side!!.prep.meals.map { it.side })
        assertEquals(HttpStatusCode.NotFound, alice.post("/api/plans/$week/preps/$bobsId/sides") { setBody(thursday) }.status)
        assertEquals(listOf(bobsId), bob.get("/api/plans/$week").body<WeekPlan>().batchesToMake.map { it.prep.id })

        assertEquals(alicesWeek, alice.get("/api/plans/$week").body<WeekPlan>())
    }

    @Test
    fun eachAccountKeepsItsOwnPriorityAndFibreTarget() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val body = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        suspend fun HttpClient.choice() = get("/api/profile").body<ProfileState>().let { it.profile?.priority to it.targets?.fibreG }

        alice.put("/api/profile") { setBody(body.copy(priority = PlanPriority.FIBRE, fibreOverrideG = 45)) }
        assertEquals(null to null, bob.choice(), "Bob sees no profile, so neither Alice's priority nor her fibre target")
        // Bob's own choice, and a save without one as an older app sends it, leave Alice's as it is.
        bob.put("/api/profile") { setBody(body.copy(priority = PlanPriority.PRICE, fibreOverrideG = 20)) }
        bob.put("/api/profile") { setBody("""{"weightKg":80.0,"heightCm":180.0,"ageYears":30,"sex":"MALE","activity":"LIGHT"}""") }
        assertEquals(PlanPriority.PRICE to 20, bob.choice())
        assertEquals(PlanPriority.FIBRE to 45, alice.choice())
    }

    @Test
    fun eachAccountChoosesItsOwnStores() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")

        assertEquals(ShopsSetting(listOf(Store.AH)), alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }.body<ShopsSetting>())
        // Bob neither sees Alice's choice nor changes it with his own.
        assertNull(bob.get("/api/shops").body<ShopsSetting>().stores, "never chosen: every store")
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL, Store.JUMBO))) }
        assertEquals(listOf(Store.AH), alice.get("/api/shops").body<ShopsSetting>().stores)
        bob.put("/api/shops") { setBody(ShopsSetting(null)) }
        assertEquals(listOf(Store.AH), alice.get("/api/shops").body<ShopsSetting>().stores)
        assertNull(bob.get("/api/shops").body<ShopsSetting>().stores)
    }

    @Test
    fun whatIsDueForNotificationsIsTheAccountsOwn() = testApplication {
        val today = serverToday()
        val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        // Ends today, so it is no offer of next week whatever day the test runs on.
        val samphire = Offer(Store.AH, "AH Zeekraal 100 gram", "1+1 gratis", validFrom = today.toString(), validUntil = today.toString())
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(samphire)
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = listOf(ah), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.facts() = get("/api/notifications").body<NotificationFacts>()

        // Alice: an offer ending today for her dinner of today, still to eat, and a weigh-in ten days ago.
        alice.put("/api/profile") { setBody(Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)) }
        alice.put("/api/weights/${today.minusDays(10)}") { setBody(70.0) }
        alice.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }
        alice.post("/api/offers/refresh")
        val dinner = alice.post("/api/recipes") { setBody(RecipeInput("Samphire", 1, "100 | g | zeekraal")) }.body<RecipeDetail>().summary
        val day = (today.toEpochDay() - monday.toEpochDay()).toInt()
        db.planQueries.upsertMeal(db.userQueries.selectBySubject("sub-alice").executeAsOne().id, monday.toString(), day.toLong(), "DINNER", dinner.id, dinner.title, 1.0, 300.0, 10.0, 0, 0, "PLANNED")
        val hers = alice.facts()
        assertEquals(listOf("Zeekraal"), hers.offersEnding.map { it.name })
        assertEquals(10, hers.weighIn?.daysAgo)
        assertEquals(dinner.id, hers.dinner?.recipeId)
        assertEquals(1, hers.mealsToMark)

        // Bob, with an ingredient of the same name but no plan, weight or profile of his own, sees none of it.
        bob.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }
        assertEquals(NotificationFacts(today.toString()), bob.facts())
        // The route only reads: nothing Bob sends changes what Alice is told.
        for (status in listOf(bob.post("/api/notifications").status, bob.put("/api/notifications").status, bob.delete("/api/notifications").status)) {
            assertFalse(status.isSuccess(), "$status")
        }
        assertEquals(hers, alice.facts())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/notifications").status)
    }

    @Test
    fun aBatchPastItsLastDayIsToldOnlyToItsOwnAccount() = testApplication {
        start()
        // Made on Tuesday and kept two days: its last day is Thursday, so it is told on Friday.
        val madeOn = java.time.LocalDate.parse("2026-11-17")
        val friday = madeOn.plusDays(3)
        fun mealPath(date: java.time.LocalDate) =
            "/api/plans/${Batch.mondayOf(date)}/meals/${date.toEpochDay() - Batch.mondayOf(date).toEpochDay()}/DINNER"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        suspend fun HttpClient.facts() = get("/api/notifications").body<NotificationFacts>()
        // Alice's stew, made three days ago and kept two: the first dinner eaten, the second skipped, the third never marked.
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        alice.put("/api/recipes/${stew.id}/keeps") { setBody(RecipeKeeps(days = 2)) }
        val dates = (0L..2L).map { madeOn.plusDays(it) }
        today = madeOn
        val made = alice.post("/api/plans/${Batch.mondayOf(madeOn)}/preps") {
            setBody(PrepInput(stew.id, madeOn.toString(), meals = dates.map { PrepSlot(it.toString(), MealSlot.DINNER) }))
        }
        assertEquals(HttpStatusCode.OK, made.status, made.bodyAsText())
        alice.put("${mealPath(dates[0])}/status") { setBody(MealStatus.EATEN) }
        alice.put("${mealPath(dates[1])}/status") { setBody(MealStatus.SKIPPED) }
        today = friday
        assertEquals(friday.toString(), alice.facts().date, "the server's day is the test's")
        val hers = alice.facts().prepsPastLastDay
        assertEquals(listOf(Triple(stew.id, 1, 1)), hers.map { Triple(it.recipeId, it.left, it.unmarked) })

        // Bob is told nothing of it and can neither mark her meals (his own slot has none) nor remove her batch.
        assertEquals(emptyList(), bob.facts().prepsPastLastDay)
        assertEquals(HttpStatusCode.NotFound, bob.put("${mealPath(dates[2])}/status") { setBody(MealStatus.EATEN) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("${mealPath(dates[2])}/lock").status)
        assertEquals(hers, alice.facts().prepsPastLastDay)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/plans/${Batch.mondayOf(madeOn)}/preps/${hers.single().prepId}").status)
        // His own batch in the same dinners, eaten completely, leaves hers as it is and tells him nothing.
        val bobsStew = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's stew")) }.body<RecipeDetail>().summary
        bob.put("/api/recipes/${bobsStew.id}/keeps") { setBody(RecipeKeeps(days = 2)) }
        today = madeOn
        val his = bob.post("/api/plans/${Batch.mondayOf(madeOn)}/preps") { setBody(PrepInput(bobsStew.id, madeOn.toString(), meals = dates.map { PrepSlot(it.toString(), MealSlot.DINNER) })) }
        assertEquals(HttpStatusCode.OK, his.status, his.bodyAsText())
        for (date in dates) assertEquals(HttpStatusCode.OK, bob.put("${mealPath(date)}/status") { setBody(MealStatus.EATEN) }.status)
        today = friday
        assertEquals(emptyList(), bob.facts().prepsPastLastDay)
        assertEquals(hers, alice.facts().prepsPastLastDay)
    }

    /**
     * Issue 263: what was at home for a week's shortfalls counts the stock a batch took for its meals of the next week, by
     * the batch's own account. Bob's batch in the same slots, eaten across the same two weeks, leaves Alice's as they were.
     */
    @Test
    fun aBatchAcrossTwoWeeksCountsOnlyTowardsItsOwnAccountsShortfalls() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens, today = { today }) }
        val week = "2026-11-16"
        fun path(date: String) = java.time.LocalDate.parse(date).let { d -> "/api/plans/${Batch.mondayOf(d)}/meals/${d.toEpochDay() - Batch.mondayOf(d).toEpochDay()}/DINNER" }
        val lunchOfMonday = "/api/plans/2026-11-23/meals/0/LUNCH"
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        // Each has a stew (200 g of beef a serving) that keeps five days, a batch of it made on Thursday and eaten then and
        // on Monday after, Friday's stew with [extra] grams of beef added, and Saturday's still to cook; beef enough for
        // all as planned. Bob makes his batch by eating Monday's lunch.
        suspend fun cook(name: String, extra: Double, eatFirst: String): HttpClient {
            val client = clientFor(name)
            client.put("/api/profile") { setBody(profile) }
            val beef = client.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            client.put("/api/recipes/${stew.id}/keeps") { setBody(RecipeKeeps(days = 5)) }
            val made = client.post("/api/plans/$week/preps") {
                setBody(PrepInput(stew.id, "2026-11-19", meals = listOf(PrepSlot("2026-11-19", MealSlot.DINNER), PrepSlot("2026-11-23", MealSlot.LUNCH))))
            }.body<WeekPlan>()
            for (date in listOf("2026-11-20", "2026-11-21")) client.put(path(date)) { setBody(MealChoice(stew.id)) }
            val planned = client.get("/api/plans/$week").body<WeekPlan>().days.flatMap { it.meals }
            val servings = made.days.flatMap { it.meals }.first { it.prep != null }.prep!!.portions + planned.filter { it.prep == null }.sumOf { it.portions }
            val id = db.userQueries.selectBySubject("sub-$name").executeAsOne().id
            IngredientScope(db, NevoFoods(FoodStore(db)), id).stock.putOnHandFrom(beef.id, java.time.LocalDate.parse(week), grams = 200.0 * servings, source = StockSource.STOCK_UP)
            client.put("$eatFirst/status") { setBody(MealStatus.EATEN) }
            val friday = planned.single { it.day == 4 }
            client.put("${path("2026-11-20")}/lines") { setBody(MealAdjustment(listOf(MealLineChange(beef.id, 200.0 * friday.portions + extra)))) }
            client.put("${path("2026-11-20")}/status") { setBody(MealStatus.EATEN) }
            return client
        }
        suspend fun HttpClient.shortfalls() = get("${path("2026-11-20")}/lines").body<MealLines>().shortfalls.map { it.day to it.grams }

        val alice = cook("alice", extra = 100.0, eatFirst = path("2026-11-19"))
        assertEquals(listOf(5 to 100.0), alice.shortfalls(), "Saturday is short of what Friday added, and no more")
        val bob = cook("bob", extra = 50.0, eatFirst = lunchOfMonday)
        assertEquals(listOf(5 to 50.0), bob.shortfalls())
        assertEquals(listOf(5 to 100.0), alice.shortfalls())
    }

    /** Issue 263: which list bought the batch a week eats from is told only to the batch's own account. */
    @Test
    fun whereABatchWasBoughtIsToldOnlyToItsOwnAccount() = testApplication {
        start()
        val profile = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)
        val (alice, bob) = listOf("alice", "bob").map { name -> clientFor(name).also { it.put("/api/profile") { setBody(profile) } } }
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        alice.put("/api/recipes/${stew.id}/keeps") { setBody(RecipeKeeps(days = 2)) }
        val made = alice.post("/api/plans/2026-11-16/preps") {
            setBody(PrepInput(stew.id, "2026-11-22", meals = listOf(PrepSlot("2026-11-22", MealSlot.DINNER), PrepSlot("2026-11-23", MealSlot.DINNER))))
        }
        assertEquals(HttpStatusCode.OK, made.status, made.bodyAsText())
        suspend fun HttpClient.boughtIn() = get("/api/plans/2026-11-23/shopping").body<ShoppingList>().preppedBoughtIn

        assertEquals("2026-11-16", alice.boughtIn())
        assertNull(bob.boughtIn(), "Bob's week has none of Alice's meals")
    }

    @Test
    fun theVerdictsOnOffersGoByTheAccountsOwnIngredientsAndStores() = testApplication {
        val today = serverToday()
        val samphire = Offer(Store.AH, "AH Zeekraal 100 gram", "1+1 gratis", category = "Groente, aardappelen", validFrom = today.toString(), validUntil = today.plusDays(6).toString())
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(samphire)
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = listOf(ah), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.verdicts() = get("/api/offers/verdicts").body<DealVerdicts>().verdicts.map { it.ingredient to it.verdict }

        alice.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }
        alice.post("/api/offers/refresh")
        assertEquals(listOf("Zeekraal"), db.priceHistoryQueries.selectOfferHistory().executeAsList().map { it.ingredient }, "the shared history names her ingredient")

        assertEquals(listOf("Zeekraal" to Verdict.NOT_ENOUGH_HISTORY), alice.verdicts())
        // Bob has nothing like it in his catalogue: nothing of hers reaches him through the history.
        assertEquals(emptyList(), bob.verdicts())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/offers/verdicts").status)
        // The route only reads; what Bob chooses or calls changes nothing of Alice's.
        assertFalse(bob.post("/api/offers/verdicts").status.isSuccess())
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }
        assertEquals(listOf("Zeekraal" to Verdict.NOT_ENOUGH_HISTORY), alice.verdicts())
        // Her own choice of stores is what limits hers.
        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL))) }
        assertEquals(emptyList(), alice.verdicts())
    }

    /**
     * "Not this ingredient" (issue 316): an exclusion is the account's own. Another account's offers, verdicts and
     * exclusions stay as they were; it can neither exclude with the account's ingredient nor take its exclusion back;
     * and the shared offers and price history are not touched, now or at the next refresh.
     */
    @Test
    fun anExclusionChangesNothingForAnotherAccountNorTheSharedOffersAndHistory() = testApplication {
        val today = serverToday()
        val samphire = Offer(Store.AH, "AH Zeekraal 100 gram", "1+1 gratis", category = "Groente, aardappelen", validFrom = today.toString(), validUntil = today.plusDays(6).toString())
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(samphire)
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = listOf(ah), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.matched() = get("/api/offers").body<OffersState>().offers.map { it.ingredientName }
        suspend fun HttpClient.verdicts() = get("/api/offers/verdicts").body<DealVerdicts>().verdicts.map { it.ingredient }
        suspend fun HttpClient.exclusions() = get("/api/offers/exclusions").body<OfferExclusions>().exclusions.map { it.ingredientId }
        suspend fun HttpClient.takeBack(request: OfferExclusionRequest) = delete("/api/offers/exclusions") {
            url.parameters.append("store", request.store.name)
            url.parameters.append("title", request.title)
            url.parameters.append("ingredientId", request.ingredientId.toString())
        }
        fun shared() = db.planQueries.selectOffersValidOn(today.toString()).executeAsList() to db.priceHistoryQueries.selectOfferHistory().executeAsList()

        val hers = alice.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }.body<Ingredient>()
        val his = bob.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }.body<Ingredient>()
        alice.post("/api/offers/refresh")
        val before = shared()
        val herExclusion = OfferExclusionRequest(Store.AH, samphire.title, hers.id)

        // Bob can't exclude with her ingredient: a 404, as for one that does not exist.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/offers/exclusions") { setBody(herExclusion) }.status)
        assertEquals(listOf("Zeekraal") to listOf("Zeekraal"), alice.matched() to alice.verdicts())
        assertEquals(HttpStatusCode.OK, alice.put("/api/offers/exclusions") { setBody(herExclusion) }.status)

        assertEquals(listOf<String?>(null) to emptyList<String>(), alice.matched() to alice.verdicts())
        assertEquals(listOf("Zeekraal") to listOf("Zeekraal"), bob.matched() to bob.verdicts())
        assertEquals(emptyList(), bob.exclusions())
        // Taking hers back is no request of his: it answers his own list and leaves hers.
        assertEquals(HttpStatusCode.OK, bob.takeBack(herExclusion).status)
        assertEquals(listOf(hers.id), alice.exclusions())
        // His own exclusion of the offer is his, and hers taken back is hers.
        bob.put("/api/offers/exclusions") { setBody(herExclusion.copy(ingredientId = his.id)) }
        alice.takeBack(herExclusion)
        assertEquals(listOf("Zeekraal") to listOf<String?>(null), alice.matched() to bob.matched())
        assertEquals(listOf(his.id), bob.exclusions())

        assertEquals(before, shared(), "the shared offers and history as they were")
        alice.post("/api/offers/refresh")
        assertEquals(listOf("Zeekraal"), db.priceHistoryQueries.selectOfferHistory().executeAsList().map { it.ingredient }, "recorded with every account's names, as before")
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/offers/exclusions").status)
    }

    @Test
    fun theVerdictsReachTheAppWithTheOffersAndTheListOfTheirAccountOnly() = testApplication {
        val today = serverToday()
        val week = today.with(java.time.DayOfWeek.MONDAY).toString()
        val samphire = Offer(Store.AH, "AH Zeekraal 100 gram", "1+1 gratis", category = "Groente, aardappelen", validFrom = today.toString(), validUntil = today.plusDays(6).toString())
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(samphire)
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = listOf(ah), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.offered() = get("/api/offers").body<OffersState>().offers.single().verdict?.verdict
        suspend fun HttpClient.listed() = get("/api/plans/$week/shopping").body<ShoppingList>().items.flatMap { it.offers }.map { it.verdict?.verdict }
        // Alice cooks with samphire this week; Bob plans a meal of his own, without it.
        for (name in listOf("alice", "bob")) {
            val client = if (name == "alice") alice else bob
            val line = if (name == "alice") "100 | g | zeekraal" else "100 | g | rice"
            client.post("/api/ingredients") { setBody(IngredientInput(if (name == "alice") "Zeekraal" else "Rice")) }
            val recipe = client.post("/api/recipes") { setBody(RecipeInput("Dinner", 1, line)) }.body<RecipeDetail>().summary
            db.planQueries.upsertMeal(db.userQueries.selectBySubject("sub-$name").executeAsOne().id, week, 0, "DINNER", recipe.id, recipe.title, 1.0, 100.0, 5.0, 0, 0, "PLANNED")
        }
        alice.post("/api/offers/refresh")

        assertEquals(VerdictKind.NOT_ENOUGH_HISTORY, alice.offered())
        assertEquals(listOf(VerdictKind.NOT_ENOUGH_HISTORY), alice.listed())
        // Bob sees the shared offer, but no verdict of hers on it, and nothing of her list.
        assertNull(bob.offered())
        assertEquals(emptyList(), bob.listed())
        // A tick's answer carries the verdicts too, as the app shows the list it brings.
        val key = alice.get("/api/plans/$week/shopping").body<ShoppingList>().items.single().key
        val ticked = alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, true)) }.body<ShoppingList>()
        assertEquals(listOf(VerdictKind.NOT_ENOUGH_HISTORY), ticked.items.flatMap { it.offers }.map { it.verdict?.verdict })
        // What Bob chooses changes nothing of hers; her own stores do.
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }
        assertEquals(VerdictKind.NOT_ENOUGH_HISTORY, alice.offered())
        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL))) }
        assertNull(alice.offered())
        assertEquals(listOf<VerdictKind?>(null), alice.listed())
        // Another day's offers are not judged: a verdict is about today.
        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        assertNull(alice.get("/api/offers?date=${today.plusDays(1)}").body<OffersState>().offers.single().verdict)
    }

    @Test
    fun buyingAheadAndStockingUpStayWithTheirAccount() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        val chicken = alice.post("/api/ingredients") { setBody(IngredientInput("Chicken thigh")) }.body<Ingredient>()

        // Bob can't tick Alice's ingredient onto anyone's pantry, nor say whether it keeps.
        for (key in listOf("ahead:i${chicken.id}", "stock:i${chicken.id}")) {
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, true)) }.status)
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, false)) }.status)
        }
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${chicken.id}/keeps") { setBody(KeepsChoice(false)) }.status)
        assertEquals(emptyList(), alice.get("/api/pantry").body<Pantry>().onHand)
        assertFalse(alice.get("/api/ingredients/sections").body<List<IngredientSection>>().single { it.ingredientId == chicken.id }.keepsByHand)

        // Alice's tick puts it in her pantry only; her correction is hers.
        alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck("ahead:i${chicken.id}", true)) }
        assertEquals(listOf("Chicken thigh"), alice.get("/api/pantry").body<Pantry>().onHand.map { it.name })
        assertEquals(emptyList(), bob.get("/api/pantry").body<Pantry>().onHand)
        alice.put("/api/ingredients/${chicken.id}/keeps") { setBody(KeepsChoice(true)) }
        assertTrue(bob.get("/api/ingredients/sections").body<List<IngredientSection>>().none { it.ingredientId == chicken.id })

        // Bob can't make her tick one set by hand: un-ticking still takes it back.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/pantry/on-hand/${chicken.id}").status)
        alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck("ahead:i${chicken.id}", false)) }
        assertEquals(emptyList(), alice.get("/api/pantry").body<Pantry>().onHand)

        // The switch and a dismissed group are per account.
        alice.put("/api/shopping-advice") { setBody(ShoppingAdvice(buyAhead = false, stockUp = false)) }
        assertEquals(ShoppingAdvice(), bob.get("/api/shopping-advice").body<ShoppingAdvice>())
        bob.put("/api/plans/$week/shopping/dismissed/buy-ahead")
        assertFalse(alice.get("/api/plans/$week/shopping").body<ShoppingList>().buyAheadDismissed)
        assertTrue(bob.get("/api/plans/$week/shopping").body<ShoppingList>().buyAheadDismissed)
        assertEquals(ShoppingAdvice(buyAhead = false, stockUp = false), alice.get("/api/shopping-advice").body<ShoppingAdvice>())
    }

    @Test
    fun shoppingListTicksStayWithTheirAccount() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        // Without NEVO data the planner plans nothing, so each account's stew is put in its plan directly.
        for ((client, subject) in listOf(alice to "sub-alice", bob to "sub-bob")) {
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            val userId = db.userQueries.selectBySubject(subject).executeAsOne().id
            db.planQueries.upsertMeal(userId, week, 0, "DINNER", stew.id, stew.title, 2.0, 1000.0, 50.0, 0, 0, "PLANNED")
        }
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        val alicesItems = alice.list().items
        assertTrue(alicesItems.isNotEmpty())
        // Lines with no ingredient linked have the same keys in both lists ("t:beef").
        assertEquals(alicesItems.map { it.key }, bob.list().items.map { it.key })

        // Alice's ticks are hers: Bob's list of the same stew stays as it was.
        for (item in alicesItems) alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(item.key, true)) }
        assertTrue(alice.list().items.all { it.checked })
        assertTrue(bob.list().items.isNotEmpty())
        assertTrue(bob.list().items.none { it.checked })

        // Bob un-ticking her keys, or ticking them, changes only his own list.
        for (item in alicesItems) {
            assertEquals(HttpStatusCode.OK, bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(item.key, false)) }.status)
        }
        assertTrue(alice.list().items.all { it.checked })
        val first = alicesItems.first().key
        alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(first, false)) }
        bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(first, true)) }
        assertFalse(alice.list().items.single { it.key == first }.checked)
    }

    @Test
    fun linkingATextMovesOnlyTheAccountsOwnTicks() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        val accounts = listOf("alice", "bob").associateWith { clientFor(it) }
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        // Both have the stew, whose beef no ingredient is linked to yet, and both bought it (t:beef).
        for ((name, client) in accounts) {
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            db.planQueries.upsertMeal(db.userQueries.selectBySubject("sub-$name").executeAsOne().id, week, 0, "DINNER", stew.id, stew.title, 2.0, 1000.0, 50.0, 0, 0, "PLANNED")
            client.put("/api/plans/$week/shopping") { setBody(ShoppingCheck("t:beef", true)) }
        }
        val alice = accounts.getValue("alice")
        val bob = accounts.getValue("bob")

        // Alice's new ingredient links her text: her tick follows her row; Bob's list and tick are as they were.
        val beef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        val hers = alice.list()
        assertEquals(true to 400.0, hers.items.single { it.key == "i${beef.id}" }.let { it.checked to it.boughtGrams })
        assertEquals(emptyList(), hers.noLongerNeeded)
        val his = bob.list()
        assertEquals(true to 400.0, his.items.single { it.key == "t:beef" }.let { it.checked to it.boughtGrams })
        assertEquals(emptyList(), his.noLongerNeeded)
        assertEquals(listOf("t:beef"), db.shoppingQueries.selectChecks(db.userQueries.selectBySubject("sub-bob").executeAsOne().id, week).executeAsList().map { it.itemKey })
    }

    @Test
    fun whatAnAccountBoughtIsSeenAndChangedByItAlone() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        val accounts = listOf(alice to "sub-alice", bob to "sub-bob")
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        suspend fun HttpClient.tick(key: String, checked: Boolean = true) = put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, checked)) }
        // Without NEVO data the planner plans nothing, so each account's dinner is put in its plan directly.
        suspend fun HttpClient.dine(subject: String, input: RecipeInput) {
            val recipe = post("/api/recipes") { setBody(input) }.body<RecipeDetail>().summary
            val userId = db.userQueries.selectBySubject(subject).executeAsOne().id
            db.planQueries.upsertMeal(userId, week, 0, "DINNER", recipe.id, recipe.title, 2.0, 1000.0, 50.0, 0, 0, "PLANNED")
        }
        // Alice's beef is an ingredient of her catalogue (key i<id>); the onion is linked in neither
        // account, so both lists have its row under the same key.
        val beef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        for ((client, subject) in accounts) client.dine(subject, recipe)
        val alicesItems = alice.list().items
        assertTrue("i${beef.id}" in alicesItems.map { it.key })
        assertTrue(alicesItems.map { it.key }.intersect(bob.list().items.map { it.key }.toSet()).isNotEmpty())

        // Alice buys everything: her ticks remember it, Bob's list knows nothing of it.
        for (item in alicesItems) alice.tick(item.key)
        assertEquals(400.0, alice.list().items.single { it.key == "i${beef.id}" }.boughtGrams)
        assertTrue(bob.list().items.none { it.checked || it.boughtGrams != null })

        // Both plans change, so nothing on the lists is needed any more: only Alice bought it.
        for ((client, subject) in accounts) client.dine(subject, RecipeInput("Salad", 2, "200 | g | lettuce"))
        val bought = alice.list().noLongerNeeded
        assertEquals(alicesItems.map { it.key }.toSet(), bought.map { it.key }.toSet())
        assertEquals(emptyList(), bob.list().noLongerNeeded)

        // Bob ticking and un-ticking her keys touches his own ticks only, and as no row of his list they remember nothing.
        for (item in alicesItems) {
            assertEquals(HttpStatusCode.OK, bob.tick(item.key, checked = false).status)
            assertEquals(HttpStatusCode.OK, bob.tick(item.key).status)
        }
        assertEquals(emptyList(), bob.list().noLongerNeeded)
        assertEquals(bought, alice.list().noLongerNeeded)
    }

    @Test
    fun onlyTheAccountThatBoughtItUsesItUpOrTicksItAgain() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        suspend fun HttpClient.tick(key: String) = put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, true)) }
        suspend fun HttpClient.again(key: String) = put("/api/plans/$week/shopping/again") { setBody(ShoppingRowKey(key)) }
        suspend fun HttpClient.useUp(key: String) = post("/api/plans/$week/shopping/use-up") { setBody(ShoppingRowKey(key)) }
        suspend fun HttpClient.dine(subject: String, input: RecipeInput) {
            val recipe = post("/api/recipes") { setBody(input) }.body<RecipeDetail>().summary
            val userId = db.userQueries.selectBySubject(subject).executeAsOne().id
            db.planQueries.upsertMeal(userId, week, 0, "DINNER", recipe.id, recipe.title, 2.0, 1000.0, 50.0, 0, 0, "PLANNED")
        }
        // Alice's beef is hers (i<id>); the onion is linked in neither account, so both lists have its row under one key.
        val beef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        val beefKey = "i${beef.id}"
        alice.dine("sub-alice", recipe)
        bob.dine("sub-bob", recipe)
        val onion = alice.list().items.first { it.key.startsWith("t:") }.key
        alice.tick(onion)

        // Bob has no tick of the onion, so he can't tick hers again; his own tick of it stays apart.
        assertEquals(HttpStatusCode.NotFound, bob.again(onion).status)
        assertEquals(HttpStatusCode.NotFound, bob.again(beefKey).status)
        assertTrue(alice.list().items.single { it.key == onion }.checked)
        bob.tick(onion)
        assertEquals(HttpStatusCode.OK, bob.again(onion).status)
        assertTrue(alice.list().items.single { it.key == onion }.checked)

        // Alice bought the beef, then her plan changed: only she can use it up.
        alice.tick(beefKey)
        alice.dine("sub-alice", RecipeInput("Salad", 2, "200 | g | lettuce"))
        assertEquals(listOf(beefKey), alice.list().noLongerNeeded.filter { it.key == beefKey }.map { it.key })
        assertEquals(HttpStatusCode.NotFound, bob.useUp(beefKey).status)
        // Not even after ticking her key himself: his tick is no bought item of his list.
        bob.tick(beefKey)
        assertEquals(HttpStatusCode.NotFound, bob.useUp(beefKey).status)
        assertEquals(emptyList(), alice.get("/api/pantry").body<Pantry>().onHand)
        assertEquals(emptyList(), bob.get("/api/pantry").body<Pantry>().onHand)
        assertTrue(alice.list().noLongerNeeded.any { it.key == beefKey })

        // Alice's use-up stocks her pantry with what she bought, and only hers.
        assertTrue(alice.useUp(beefKey).body<ShoppingList>().noLongerNeeded.none { it.key == beefKey })
        assertEquals(mapOf(beef.id to 400.0), alice.get("/api/pantry").body<Pantry>().onHandGrams)
        assertTrue(bob.get("/api/pantry").body<Pantry>().onHandGrams.isEmpty())
        assertEquals(emptyList(), bob.get("/api/pantry").body<Pantry>().onHand)
    }

    @Test
    fun whatABoughtRowSavedIsSeenAndChangedByItsAccountAlone() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        // Offers are shared: chicken at a quarter off, valid whatever day the test runs on.
        val jumbo = object : OfferSource {
            override val store = Store.JUMBO
            override suspend fun fetch() = listOf(Offer(Store.JUMBO, "Jumbo Kipfilet 1 kg", "25% korting", packSize = "1 kg", validFrom = "2000-01-01", validUntil = "2999-12-31"))
        }
        application { module(config, db, offerSources = listOf(jumbo), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        alice.post("/api/offers/refresh")
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        suspend fun HttpClient.tick(key: String, checked: Boolean = true) = put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, checked)) }
        // Each has a kilo of chicken to buy, at a regular price of their own: €10 for Alice, €20 for Bob.
        val keys = mapOf("alice" to 10.0, "bob" to 20.0).mapValues { (name, price) ->
            val client = if (name == "alice") alice else bob
            val chicken = client.post("/api/ingredients") { setBody(IngredientInput("Kipfilet", pricePerKg = price)) }.body<Ingredient>()
            val recipe = client.post("/api/recipes") { setBody(RecipeInput("Chicken", 1, "1000 | g | kipfilet")) }.body<RecipeDetail>().summary
            db.planQueries.upsertMeal(db.userQueries.selectBySubject("sub-$name").executeAsOne().id, week, 0, "DINNER", recipe.id, recipe.title, 1.0, 1000.0, 50.0, 0, 0, "PLANNED")
            "i${chicken.id}"
        }
        val hers = keys.getValue("alice")
        val his = keys.getValue("bob")
        suspend fun HttpClient.saved(key: String) = list().items.single { it.key == key }.let { it.boughtSaving to it.boughtOfferStore }

        // Alice's tick keeps what her row saved; Bob's list knows nothing of it.
        alice.tick(hers)
        assertEquals(2.5 to Store.JUMBO, alice.saved(hers))
        assertEquals(null to null, bob.saved(his))
        assertTrue(bob.list().items.none { it.key == hers })

        // Bob ticking and un-ticking her key touches only a tick of his own, which keeps nothing: her row isn't on his list.
        bob.tick(hers)
        bob.tick(hers, checked = false)
        bob.tick(hers)
        assertEquals(2.5 to Store.JUMBO, alice.saved(hers))
        val bobId = db.userQueries.selectBySubject("sub-bob").executeAsOne().id
        assertEquals(listOf(Triple(hers, null, null)), db.shoppingQueries.selectChecks(bobId, week).executeAsList().map { Triple(it.itemKey, it.saving, it.savingStore) })

        // His own tick keeps his own saving, at his price; hers stays as it was.
        bob.tick(his)
        assertEquals(5.0 to Store.JUMBO, bob.saved(his))
        assertEquals(2.5 to Store.JUMBO, alice.saved(hers))
    }

    @Test
    fun ownShoppingItemsStayWithTheirAccount() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        suspend fun HttpClient.list() = get("/api/plans/$week/shopping").body<ShoppingList>()
        suspend fun HttpClient.add(name: String) = post("/api/plans/$week/shopping/extras") { setBody(ShoppingExtraInput(name)) }
        val coffee = alice.add("Coffee").body<ShoppingList>().items.single()
        val id = coffee.key.removePrefix("x:")

        // Bob doesn't see it, and can neither tick it off, un-tick it nor delete it.
        assertEquals(emptyList(), bob.list().items)
        alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(coffee.key, true)) }
        for (checked in listOf(true, false)) {
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(coffee.key, checked)) }.status)
        }
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/plans/$week/shopping/extras/$id").status)
        assertEquals(listOf("Coffee" to true), alice.list().items.map { it.name to it.checked })
        alice.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(coffee.key, false)) }
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/shopping") { setBody(ShoppingCheck(coffee.key, true)) }.status)
        assertEquals(listOf("Coffee" to false), alice.list().items.map { it.name to it.checked })
        assertEquals(emptyList(), bob.list().items)

        // An own item of the same name is his alone, and its section comes from his catalogue, not hers.
        val shallot = alice.post("/api/ingredients") { setBody(IngredientInput("Shallot")) }.body<Ingredient>()
        alice.put("/api/ingredients/${shallot.id}/section") { setBody(SectionChoice("FRUIT_VEG")) }
        bob.add("Coffee")
        val bobs = bob.add("Shallot").body<ShoppingList>().items
        assertEquals(listOf("Coffee", "Shallot"), bobs.map { it.name })
        assertTrue(bobs.all { it.category == ShopSection.OTHER.title })
        val alices = alice.add("Shallot").body<ShoppingList>().items
        assertEquals(listOf(ShopSection.FRUIT_VEG.title to "Shallot", ShopSection.OTHER.title to "Coffee"), alices.map { it.category to it.name })
        assertTrue(alices.none { it.key in bobs.map { b -> b.key } })

        // The limit on open items is per account: Bob's full list doesn't stop Alice.
        val bobId = db.userQueries.selectBySubject("sub-bob").executeAsOne().id
        repeat(ShoppingExtraInput.MAX_OPEN - 2) { db.shoppingQueries.insertExtra(bobId, "Item $it", week) }
        assertEquals(HttpStatusCode.Conflict, bob.add("Tea").status)
        assertEquals(HttpStatusCode.Created, alice.add("Tea").status)
        assertEquals(3, alice.list().items.size)
    }

    @Test
    fun eatingAMealUsesUpOnlyTheAccountsOwnStock() {
        val db = openDatabase("jdbc:sqlite::memory:").second
        val foods = NevoFoods(FoodStore(db))
        val users = Logins(AccountStore(db))
        val aliceId = users.resolve(Identity("sub-alice", "alice")).id
        val bobId = users.resolve(Identity("sub-bob", "bob")).id
        val alice = IngredientScope(db, foods, aliceId).stock
        val bob = IngredientScope(db, foods, bobId).stock
        val week = java.time.LocalDate.parse("2026-11-23")
        // Both have a dinner on Monday: the same place in the plan, so the same key for what it took.
        val dinner = MealRef(week, 0, MealSlot.DINNER)
        for (id in listOf(aliceId, bobId)) {
            db.planQueries.upsertMeal(id, week.toString(), 0, "DINNER", 1, "Stew", 2.0, 800.0, 40.0, 0, 0, "EATEN")
        }
        val chicken = IngredientScope(db, foods, aliceId).catalogue.create(IngredientInput("Chicken thigh"))
        alice.putOnHandFrom(chicken.id, week, grams = 1000.0, source = StockSource.STOCK_UP)
        fun left() = db.pantryQueries.selectStock(aliceId, week.toString(), listOf(chicken.id)).executeAsOneOrNull()?.grams

        // Bob naming Alice's ingredient as one his meal used takes nothing from her pantry, nor does
        // his marking it on hand by hand make her tick one set by hand.
        bob.useUp(dinner, mapOf(chicken.id to 400.0))
        assertFailsWith<NotFoundException> { bob.setOnHand(chicken.id, true) }
        assertEquals(1000.0, left())
        alice.useUp(dinner, mapOf(chicken.id to 400.0))
        assertEquals(600.0, left())

        // Un-eating his dinner gives nothing of hers back and leaves what hers took to give back;
        // he can't take her stock off either, by hand or by un-ticking.
        bob.giveBack(dinner)
        assertFailsWith<NotFoundException> { bob.setOnHand(chicken.id, false) }
        assertFailsWith<NotFoundException> { bob.takeBackOnHand(chicken.id, week, StockSource.STOCK_UP) }
        assertEquals(600.0, left())
        alice.giveBack(dinner)
        assertEquals(1000.0, left())
    }

    @Test
    fun theStatementsThatChangeThePantryNameTheAccount() {
        val db = openDatabase("jdbc:sqlite::memory:").second
        val users = Logins(AccountStore(db))
        val aliceId = users.resolve(Identity("sub-alice", "alice")).id
        val bobId = users.resolve(Identity("sub-bob", "bob")).id
        val alice = IngredientScope(db, NevoFoods(FoodStore(db)), aliceId).stock
        val week = "2026-11-23"
        val chicken = IngredientScope(db, NevoFoods(FoodStore(db)), aliceId).catalogue.create(IngredientInput("Chicken thigh")).id
        val rice = IngredientScope(db, NevoFoods(FoodStore(db)), aliceId).catalogue.create(IngredientInput("Rice")).id
        alice.putOnHandFrom(chicken, java.time.LocalDate.parse(week), grams = 1000.0, source = StockSource.STOCK_UP)
        alice.setOnHand(rice, true)
        val p = db.pantryQueries
        fun pantry() = p.selectStock(aliceId, week, listOf(chicken, rice)).executeAsList() to p.selectOnHandByHand(aliceId).executeAsList()
        val before = pantry()

        // Called with Bob's account and Alice's ingredients, as a caller that forgot its own check would.
        val source = StockSource.STOCK_UP.name
        assertEquals(0L, p.insertOnHand(chicken, "2026-11-15T00:00:00Z", bobId).value)
        assertEquals(0L, p.insertStock(week, StockSource.USE_UP.name, "2026-11-15T00:00:00Z", 500.0, chicken, bobId).value)
        assertEquals(0L, p.addToStock(500.0, chicken, week, source, bobId).value)
        assertEquals(0L, p.setStockGrams(1.0, chicken, week, source, bobId).value)
        assertEquals(0L, p.deleteStock(chicken, week, source, bobId).value)
        assertEquals(0L, p.deleteStockOf(chicken, bobId).value)
        assertEquals(0L, p.deleteOnHand(rice, bobId).value)
        assertEquals(before, pantry())
        assertEquals(emptyList(), p.selectOnHand(bobId).executeAsList())
        assertEquals(emptyList(), p.selectStockOfAccount(bobId).executeAsList())
        assertEquals(emptyList(), p.selectOnHandByHand(bobId).executeAsList())
    }

    @Test
    fun eatingAndUnEatingTouchOnlyTheAccountsOwnStock() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        // Each has a stew of their own on Monday (400 g of beef for 2 servings) and 1 kg of beef bought for it.
        val accounts = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client.put("/api/profile") { setBody(Profile(80.0, 175.0, 40, Sex.FEMALE, ActivityLevel.LIGHT)) }
            val beef = client.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            val id = db.userQueries.selectBySubject("sub-$name").executeAsOne().id
            db.planQueries.upsertMeal(id, week, 0, "DINNER", stew.id, stew.title, 2.0, 800.0, 40.0, 0, 0, "PLANNED")
            IngredientScope(db, NevoFoods(FoodStore(db)), id).stock.putOnHandFrom(beef.id, java.time.LocalDate.parse(week), grams = 1000.0, source = StockSource.STOCK_UP)
            Triple(client, id, beef.id)
        }
        fun left(name: String): Double? {
            val (_, id, beef) = accounts.getValue(name)
            return db.pantryQueries.selectStock(id, week, listOf(beef)).executeAsOneOrNull()?.grams
        }
        suspend fun mark(name: String, status: MealStatus) =
            assertEquals(HttpStatusCode.OK, accounts.getValue(name).first.put("/api/plans/$week/meals/0/dinner/status") { setBody(status) }.status)

        // What each is shown of the stock, on the list's row and in the pantry: their own amount, and nothing of the other's.
        suspend fun shown(name: String): Pair<Double?, Map<Long, Double>> {
            val client = accounts.getValue(name).first
            val row = client.get("/api/plans/$week/shopping").body<ShoppingList>().items.single { it.name == "Beef" }
            return row.onHandGrams to client.get("/api/pantry").body<Pantry>().onHandGrams
        }
        val (bob, _, bobsBeef) = accounts.getValue("bob")
        val alicesBeef = accounts.getValue("alice").third

        mark("bob", MealStatus.EATEN)
        assertEquals(600.0, left("bob"))
        assertEquals(1000.0, left("alice"), "Bob's dinner is eaten from his beef only")
        assertEquals(600.0 to mapOf(bobsBeef to 600.0), shown("bob"))
        assertEquals(1000.0 to mapOf(alicesBeef to 1000.0), shown("alice"))

        // A late tick of Bob's naming Alice's beef, with an amount, is refused and changes nothing of hers.
        val late = ShoppingCheck("stock:i$alicesBeef", true, grams = 300.0)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/plans/$week/shopping") { setBody(late) }.status)
        assertEquals(1000.0, left("alice"))
        mark("alice", MealStatus.EATEN)
        mark("bob", MealStatus.SKIPPED)
        assertEquals(1000.0, left("bob"))
        assertEquals(600.0, left("alice"), "un-eating Bob's dinner gives back only what his took")
        mark("alice", MealStatus.PLANNED)
        assertEquals(1000.0, left("alice"))
    }

    @Test
    fun unTickingTakesBackOnlyTheAccountsOwnEntryOfItsStock() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        suspend fun HttpClient.tick(key: String, checked: Boolean = true, grams: Double? = null) =
            put("/api/plans/$week/shopping") { setBody(ShoppingCheck(key, checked, grams)) }
        suspend fun HttpClient.grams() = get("/api/pantry").body<Pantry>().onHandGrams
        fun ticks(subject: String) =
            db.shoppingQueries.selectChecks(db.userQueries.selectBySubject(subject).executeAsOne().id, week).executeAsList().map { it.itemKey }.toSet()

        // Each buys beef three ways: 400 g for a stew the plan then dropped (used up), 500 g stocked up, 300 g bought ahead.
        val beefOf = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            val userId = { db.userQueries.selectBySubject("sub-$name").executeAsOne().id }
            val beef = client.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>().id
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            val salad = client.post("/api/recipes") { setBody(RecipeInput("Salad", 2, "200 | g | lettuce")) }.body<RecipeDetail>().summary
            db.planQueries.upsertMeal(userId(), week, 0, "DINNER", stew.id, stew.title, 2.0, 1000.0, 50.0, 0, 0, "PLANNED")
            client.tick("i$beef")
            db.planQueries.upsertMeal(userId(), week, 0, "DINNER", salad.id, salad.title, 2.0, 300.0, 5.0, 0, 0, "PLANNED")
            assertEquals(HttpStatusCode.OK, client.post("/api/plans/$week/shopping/use-up") { setBody(ShoppingRowKey("i$beef")) }.status)
            client.tick("stock:i$beef", grams = 500.0)
            client.tick("ahead:i$beef", grams = 300.0)
            assertEquals(mapOf(beef to 1200.0), client.grams())
            beef
        }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val alicesBeef = beefOf.getValue("alice")
        val bobsBeef = beefOf.getValue("bob")
        val bobsTicks = ticks("sub-bob")

        // Bob can't take back what Alice's ticks put in her pantry.
        for (key in listOf("stock:i$alicesBeef", "ahead:i$alicesBeef")) {
            assertEquals(HttpStatusCode.NotFound, bob.tick(key, checked = false).status)
        }
        assertEquals(mapOf(alicesBeef to 1200.0), alice.grams())
        assertEquals(setOf("stock:i$alicesBeef", "ahead:i$alicesBeef"), ticks("sub-alice"))

        // Alice un-ticks both: what she used up stays, and Bob's stock and ticks are as they were.
        alice.tick("stock:i$alicesBeef", checked = false)
        alice.tick("ahead:i$alicesBeef", checked = false)
        assertEquals(mapOf(alicesBeef to 400.0), alice.grams())
        assertEquals(mapOf(bobsBeef to 1200.0), bob.grams())
        assertEquals(bobsTicks, ticks("sub-bob"))
        assertEquals(setOf("stock:i$bobsBeef", "ahead:i$bobsBeef"), bobsTicks)
    }

    @Test
    fun whatIsStillToBuyGoesByTheAccountsOwnMealsAndStock() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val week = "2026-11-16"
        // Each has the same two stews this week (400 g of beef each); only Alice has 500 g of beef at home.
        val clients = listOf("alice", "bob").associateWith { name ->
            val client = clientFor(name)
            client.put("/api/profile") { setBody(Profile(80.0, 175.0, 40, Sex.FEMALE, ActivityLevel.LIGHT)) }
            val beef = client.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            val id = db.userQueries.selectBySubject("sub-$name").executeAsOne().id
            for (day in 0L..1L) db.planQueries.upsertMeal(id, week, day, "DINNER", stew.id, stew.title, 2.0, 800.0, 40.0, 0, 0, "PLANNED")
            if (name == "alice") IngredientScope(db, NevoFoods(FoodStore(db)), id).stock.putOnHandFrom(beef.id, java.time.LocalDate.parse(week), grams = 500.0, source = StockSource.STOCK_UP)
            client
        }
        // What each is told the meals to come need, and what is at home: their own amounts only.
        suspend fun shown(name: String) =
            clients.getValue(name).get("/api/plans/$week/shopping").body<ShoppingList>().items.single { it.name == "Beef" }
                .let { it.toComeGrams to it.onHandGrams }
        suspend fun eat(name: String, day: Int) = assertEquals(
            HttpStatusCode.OK,
            clients.getValue(name).put("/api/plans/$week/meals/$day/dinner/status") { setBody(MealStatus.EATEN) }.status,
        )
        assertEquals(800.0 to 500.0, shown("alice"))
        assertEquals(800.0 to null, shown("bob"))

        // Alice's Monday stew eaten from her beef: 400 g to come for her, and Bob's list is as it was.
        eat("alice", 0)
        assertEquals(400.0 to 100.0, shown("alice"))
        assertEquals(800.0 to null, shown("bob"), "Alice's meal is not his")
        // Bob eats both of his, without any stock: nothing to come for him, nothing changes for her.
        eat("bob", 0)
        eat("bob", 1)
        assertEquals(0.0 to null, shown("bob"))
        assertEquals(400.0 to 100.0, shown("alice"))
    }

    @Test
    fun withTheGroupCheckMembersStayApartAndOutsidersReachNothing() = testApplication {
        start(group = "mealplanner")
        val alice = clientFor("alice~mealplanner")
        val bob = clientFor("bob~family~mealplanner")
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary

        // Bob is a member too, and still sees none of Alice's.
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/recipes/${stew.id}").status)

        // Eve has an account at the provider, outside the group: refused before any account is looked up, so the id
        // of Alice's recipe gets her nothing either way, and her login is not made into an account.
        for (eve in listOf(clientFor("eve~family"), clientFor("eve"))) {
            assertEquals(HttpStatusCode.Forbidden, eve.get("/api/recipes/${stew.id}").status)
            assertEquals(HttpStatusCode.Forbidden, eve.put("/api/recipes/${stew.id}") { setBody(recipe.copy(title = "Eve's now")) }.status)
            assertEquals(HttpStatusCode.Forbidden, eve.put("/api/recipes/${stew.id}/rating") { setBody(RatingInput(1)) }.status)
            assertEquals(HttpStatusCode.Forbidden, eve.delete("/api/recipes/${stew.id}").status)
        }
        val alices = alice.get("/api/recipes/${stew.id}").body<RecipeDetail>()
        assertEquals("Alice's stew", alices.summary.title)
        assertNull(alices.summary.rating)
        assertEquals(Me("alice", "Alice"), alice.get("/api/me").body<Me>())
        assertEquals(Me("bob", "Bob"), bob.get("/api/me").body<Me>())
    }

    @Test
    fun accountNamesAndLoginConfig() = testApplication {
        start()
        assertEquals(Me("alice", "Alice"), clientFor("alice").get("/api/me").body<Me>())
        // Public: clients need it before they can log in.
        val config = createClient { install(ContentNegotiation) { json() } }.get("/api/auth/config").body<AuthConfig>()
        assertEquals("mealplanner", config.clientId)
        assertTrue("offline_access" in config.scopes)
        assertEquals(HttpStatusCode.Unauthorized, clientFor("nope").get("/api/me").status)

        // The Android login redirect goes on into the app with the code and state: a redirect for
        // Android browsers, a page with a link for others.
        val intent = "intent://login?code=abc&state=x%2By#Intent;scheme=dev.tobins.mealplanner;package=dev.tobins.mealplanner;end"
        val plain = createClient { followRedirects = false }
        val android = plain.get("/app/login?code=abc&state=x%2By") { headers.append("User-Agent", "Mozilla/5.0 (Linux; Android 16) Chrome/157") }
        assertEquals(HttpStatusCode.Found, android.status)
        assertEquals(intent, android.headers["Location"])
        val page = plain.get("/app/login?code=abc&state=x%2By").bodyAsText()
        assertTrue(intent.replace("&", "&amp;") in page, page)
    }

    @Test
    fun assetLinksVouchForTheApp() {
        assertEquals("[]", assetLinks(emptyList()))
        val links = assetLinks(listOf("ab:cd"))
        assertTrue(""""package_name":"dev.tobins.mealplanner"""" in links && """"AB:CD"""" in links, links)
    }

    @Test
    fun eachAccountSetsItsOwnCookingRepo() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        assertNull(bob.get("/api/sync/cooking").body<CookingSyncStatus>().repoUrl, "no site on this server, none of his own")
        assertEquals(HttpStatusCode.BadRequest, bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting("not a url")) }.status)

        val status = bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting("https://example.org/bob/cooking.git")) }.body<CookingSyncStatus>()
        assertEquals("https://example.org/bob/cooking.git", status.repoUrl)
        assertEquals(CookingSync.EVERY_HOURS, status.everyHours)
        assertNull(alice.get("/api/sync/cooking").body<CookingSyncStatus>().repoUrl, "alice has none")
        assertNull(bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting(null)) }.body<CookingSyncStatus>().repoUrl)
    }

    @Test
    fun recipePicturesStayWithTheirAccount() = testApplication {
        val site = PictureFixtures.site(
            "content/recipes/pizza/index.md" to PictureFixtures.page("Pizza", "image: pizza.jpg"),
            "content/recipes/pizza/pizza.jpg" to PictureFixtures.jpeg(40, 30),
        )
        // The server's site is the bank of both: Alice, the owner, who logs in first, and Bob.
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site, imageDir = createTempDirectory("images").toFile())
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        assertEquals(HttpStatusCode.OK, alice.post("/api/sync/cooking").status)
        alice.addWholeBank()
        val pizza = alice.get("/api/recipes").body<List<RecipeSummary>>().single()
        val url = pizza.imageUrl!!
        assertEquals(HttpStatusCode.OK, alice.get(url).status)

        // Bob sees the picture of the pizza in his own bank, a copy of his own at a URL of his own...
        val bobsPizza = bob.get("/api/recipes/bank").body<List<RecipeSummary>>().single()
        assertNotEquals(pizza.id, bobsPizza.id)
        val bobsUrl = bobsPizza.imageUrl!!
        assertEquals(HttpStatusCode.OK, bob.get(bobsUrl).status)
        // ...and gets nothing of Alice's, by the picture's URL or by the recipe's id, nor she of his.
        assertEquals(HttpStatusCode.NotFound, bob.get(url).status)
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${pizza.id}/image").status)
        assertEquals(HttpStatusCode.NotFound, alice.get(bobsUrl).status)
        // Syncing, setting a site of his own and going back to the server's touch only his account.
        assertEquals(HttpStatusCode.OK, bob.post("/api/sync/cooking").status)
        bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting("https://example.org/bob/cooking.git")) }
        assertEquals(emptyList(), bob.get("/api/recipes/bank").body<List<RecipeSummary>>(), "the server's bank-only recipes left with its site")
        assertEquals(HttpStatusCode.NotFound, bob.get(bobsUrl).status)
        bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting(null)) }
        assertEquals(HttpStatusCode.OK, bob.get(bob.get("/api/recipes/bank").body<List<RecipeSummary>>().single().imageUrl!!).status, "back on the server's site")
        assertEquals(url, alice.get("/api/recipes").body<List<RecipeSummary>>().single().imageUrl)
        assertEquals(HttpStatusCode.OK, alice.get(url).status)

        // Alice moving to another site of her own keeps the picture of the pizza she took (issue 340); Bob's bank keeps his.
        alice.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting("https://example.org/alice/cooking.git")) }
        assertEquals(url, alice.get("/api/recipes").body<List<RecipeSummary>>().single().imageUrl)
        assertEquals(HttpStatusCode.OK, alice.get(url).status)
        assertTrue(bob.get("/api/recipes/bank").body<List<RecipeSummary>>().single().imageUrl != null)
        // Bob moving the same way loses the pizza only he never took, and gets nothing of Alice's.
        bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting("https://example.org/bob/cooking.git")) }
        assertEquals(HttpStatusCode.NotFound, bob.get(bobsUrl).status)
        assertEquals(HttpStatusCode.NotFound, bob.get(url).status)
        assertEquals(HttpStatusCode.OK, alice.get(url).status)
    }

    /** A cooking site's pages, each a recipe of 400 g of a [meat] that no catalogue links. */
    private fun site(vararg titles: String, meat: String = "mystery meat"): File = createTempDirectory("cooking").toFile().also { site ->
        for (title in titles) {
            File(site, "content/recipes/${title.lowercase()}.md").apply { parentFile.mkdirs() }
                .writeText("---\ntitle: $title\n---\n```ingredients\nservings: 2\n400 | g | $meat\n```")
        }
    }

    /**
     * The server's cooking site is the bank of every account (issue 208), as rows of each account's own: Bob's first
     * look at the bank finds it without a sync, and adding, rating and the rotation in one account leave the other's alone.
     */
    @Test
    fun theServersSiteIsEveryAccountsBankAsItsOwnRecipes() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site("Stew", "Curry"))
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        alice.post("/api/sync/cooking")
        val alices = alice.get("/api/recipes/bank").body<List<RecipeSummary>>().associate { it.title to it.id }

        // Bob, who never synced, finds the server's recipes in his bank, and none of them in his recipes.
        val status = bob.get("/api/sync/cooking").body<CookingSyncStatus>()
        assertTrue(status.shared && status.serverSite, "$status")
        val bobs = bob.get("/api/recipes/bank").body<List<RecipeSummary>>().associate { it.title to it.id }
        assertEquals(setOf("Curry", "Stew"), bobs.keys)
        assertTrue(bobs.values.none { it in alices.values }, "rows of his own: $bobs, Alice's $alices")
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertNotNull(bob.get("/api/sync/cooking").body<CookingSyncStatus>().syncedAt, "the first look imported")

        // Bob adds the stew, rates it and takes it out of his rotation: Alice's stew stays in her bank, unrated.
        bob.put("/api/recipes/${bobs.getValue("Stew")}/added") { setBody(AddedInput(added = true)) }
        bob.put("/api/recipes/${bobs.getValue("Stew")}/rating") { setBody(RatingInput(5)) }
        bob.put("/api/recipes/${bobs.getValue("Stew")}/rotation") { setBody(RotationInput(false)) }
        assertEquals(emptyList(), alice.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(setOf("Curry", "Stew"), alice.get("/api/recipes/bank").body<List<RecipeSummary>>().map { it.title }.toSet())
        assertNull(alice.get("/api/recipes/${alices.getValue("Stew")}").body<RecipeDetail>().summary.rating)

        // Alice adds both, in her rotation, and rates the curry: Bob's stay as he left them.
        alice.addWholeBank()
        alice.put("/api/recipes/${alices.getValue("Curry")}/rating") { setBody(RatingInput(2)) }
        val bobsStew = bob.get("/api/recipes").body<List<RecipeSummary>>().single()
        assertEquals(listOf("Stew", "5", "false"), listOf(bobsStew.title, "${bobsStew.rating}", "${bobsStew.inRotation}"))
        assertEquals(listOf("Curry"), bob.get("/api/recipes/bank").body<List<RecipeSummary>>().map { it.title })
        assertNull(bob.get("/api/recipes/${bobs.getValue("Curry")}").body<RecipeDetail>().summary.rating)
        assertTrue(alice.get("/api/recipes").body<List<RecipeSummary>>().all { it.inRotation })

        // Neither reads nor changes the other's recipes by id.
        for ((reader, ids) in listOf(bob to alices.values, alice to bobs.values)) {
            for (id in ids) {
                assertEquals(HttpStatusCode.NotFound, reader.get("/api/recipes/$id").status)
                assertEquals(HttpStatusCode.NotFound, reader.get("/api/recipes/$id/image").status)
                assertEquals(HttpStatusCode.NotFound, reader.put("/api/recipes/$id/rating") { setBody(RatingInput(1)) }.status)
                assertEquals(HttpStatusCode.NotFound, reader.put("/api/recipes/$id/added") { setBody(AddedInput(added = true)) }.status)
                assertEquals(HttpStatusCode.NotFound, reader.put("/api/recipes/$id/rotation") { setBody(RotationInput(true)) }.status)
            }
        }
        assertNull(bob.get("/api/recipes/${bobs.getValue("Curry")}").body<RecipeDetail>().summary.rating)
        assertEquals(2, alice.get("/api/recipes/${alices.getValue("Curry")}").body<RecipeDetail>().summary.rating)
    }

    /** `COOKING_REPO_SHARED=0`: the server's site is the owner's alone, as before issue 208. */
    @Test
    fun unsharedTheServersSiteIsOnlyTheOwners() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site("Stew"), cookingRepoShared = false)
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        assertEquals(listOf("Stew"), alice.get("/api/recipes/bank").body<List<RecipeSummary>>().map { it.title }, "the owner's first look imports too")
        assertTrue(alice.get("/api/sync/cooking").body<CookingSyncStatus>().shared)

        assertEquals(emptyList(), bob.get("/api/recipes/bank").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.ServiceUnavailable, bob.post("/api/sync/cooking").status)
        bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting(null)) }
        assertEquals(emptyList(), bob.get("/api/recipes/bank").body<List<RecipeSummary>>(), "not his to choose")
        val status = bob.get("/api/sync/cooking").body<CookingSyncStatus>()
        assertEquals(listOf(false, false), listOf(status.shared, status.serverSite))
        assertNull(status.serverRepoUrl)
    }

    /** An account may have no bank at all: what it took stays its own, as it was (issue 340), the rest leaves its bank. */
    @Test
    fun anAccountCanChooseNoSite() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site("Stew", "Curry"))
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        alice.get("/api/recipes/bank")
        val stew = bob.get("/api/recipes/bank").body<List<RecipeSummary>>().single { it.title == "Stew" }
        bob.put("/api/recipes/${stew.id}/added") { setBody(AddedInput(added = true)) }

        val none = bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting(null, noSite = true)) }.body<CookingSyncStatus>()
        assertEquals(listOf(false, true), listOf(none.shared, none.serverSite))
        assertNull(none.repoUrl)
        assertEquals(emptyList(), bob.get("/api/recipes/bank").body<List<RecipeSummary>>())
        assertEquals(listOf("Stew" to false), bob.get("/api/recipes").body<List<RecipeSummary>>().map { it.title to it.removedFromSite })
        assertEquals(HttpStatusCode.ServiceUnavailable, bob.post("/api/sync/cooking").status)
        assertEquals(2, alice.get("/api/recipes/bank").body<List<RecipeSummary>>().size, "Alice's bank is hers")

        // Back to the server's site: the curry is in the bank again, and the stew, taken, is not.
        assertTrue(bob.put("/api/sync/cooking/repo") { setBody(CookingRepoSetting(null)) }.body<CookingSyncStatus>().shared)
        assertEquals(listOf("Curry"), bob.get("/api/recipes/bank").body<List<RecipeSummary>>().map { it.title })
        assertEquals(listOf("Stew" to false), bob.get("/api/recipes").body<List<RecipeSummary>>().map { it.title to it.removedFromSite })
    }

    /** The server's address may hold a token; only the owner, who configured it, sees it. */
    @Test
    fun onlyTheOwnerSeesTheServersSiteWithItsCredentials() = testApplication {
        val url = "http://reader:s3cret@127.0.0.1:1/cooking.git"
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = createTempDirectory("clone").toFile(), cookingRepoUrl = url,
            dataDir = createTempDirectory("data").toFile(),
        )
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        assertEquals(url, alice.get("/api/sync/cooking").body<CookingSyncStatus>().repoUrl, "the owner's, as before")
        // Nothing listens there: the fetch fails, and its message is kept for Bob too.
        assertFalse(bob.post("/api/sync/cooking").status.isSuccess())
        val text = bob.get("/api/sync/cooking").bodyAsText()
        val status = Json { ignoreUnknownKeys = true }.decodeFromString<CookingSyncStatus>(text)
        assertEquals("http://127.0.0.1:1/cooking.git", status.repoUrl)
        assertEquals("http://127.0.0.1:1/cooking.git", status.serverRepoUrl)
        assertNotNull(status.error)
        assertFalse("s3cret" in text || "reader" in text, text)
        assertEquals(listOf("http://127.0.0.1:1/x and git@host:y"), listOf(CookingSync.withoutCredentials("http://a:b@127.0.0.1:1/x and git@host:y")))
    }

    /** The bank, adding and the rotation (issue 205): no route reads or changes another account's recipe. */
    @Test
    fun theBankAndTheRotationStayWithTheirAccount() = testApplication {
        // The server's site is the bank of both: Alice, the owner, who logs in first, and Bob.
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site("Stew", "Curry"))
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        alice.post("/api/sync/cooking")
        val bank = alice.get("/api/recipes/bank").body<List<RecipeSummary>>().associate { it.title to it.id }
        val (stew, curry) = listOf(bank.getValue("Stew"), bank.getValue("Curry"))
        alice.put("/api/recipes/$stew/added") { setBody(AddedInput(added = true)) }
        suspend fun alicesState() = listOf(alice.get("/api/recipes").body<List<RecipeSummary>>(), alice.get("/api/recipes/bank").body<List<RecipeSummary>>())
        val before = alicesState()
        val bobsStew = bob.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary.id

        // Bob reads none of Alice's: not her bank (his has the same recipes, as rows of his own), not her recipes,
        // not her texts to link.
        val bobsBank = bob.get("/api/recipes/bank").body<List<RecipeSummary>>()
        assertEquals(setOf("Stew", "Curry"), bobsBank.map { it.title }.toSet())
        assertTrue(bobsBank.none { it.id == stew || it.id == curry })
        assertEquals(listOf(bobsStew), bob.get("/api/recipes").body<List<RecipeSummary>>().map { it.id })
        assertTrue(bob.get("/api/mappings/unmapped").body<List<UnmappedText>>().none { it.text == "mystery meat" })
        assertTrue(alice.get("/api/mappings/unmapped").body<List<UnmappedText>>().any { it.text == "mystery meat" }, "Alice's added stew has it")

        // ...and changes none of them, one at a time or many at once: each a 404, and nothing of his own changes either.
        for (id in listOf(stew, curry)) {
            assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/$id").status)
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/$id/added") { setBody(AddedInput(added = true)) }.status)
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/$id/added") { setBody(AddedInput(added = false)) }.status)
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/$id/rotation") { setBody(RotationInput(false)) }.status)
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/routines") { setBody(Routines(breakfast = id)) }.status)
        }
        for (added in listOf(true, false)) {
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/added") { setBody(ManyAddedInput(listOf(bobsStew, stew, curry), added)) }.status)
        }
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/rotation") { setBody(ManyRotationInput(listOf(bobsStew, stew), inRotation = false)) }.status)
        assertTrue(bob.get("/api/recipes").body<List<RecipeSummary>>().single().inRotation, "his own unchanged: all or nothing")
        assertEquals(before, alicesState())

        // Alice's own changes leave Bob's recipes alone, also with his recipe's id among hers.
        assertEquals(HttpStatusCode.NotFound, alice.put("/api/recipes/rotation") { setBody(ManyRotationInput(listOf(stew, bobsStew), inRotation = false)) }.status)
        assertEquals(HttpStatusCode.NotFound, alice.put("/api/recipes/$bobsStew/added") { setBody(AddedInput(added = false)) }.status)
        assertEquals(before, alicesState())
        assertTrue(bob.get("/api/recipes").body<List<RecipeSummary>>().single().added)
        assertEquals(bobsBank, bob.get("/api/recipes/bank").body<List<RecipeSummary>>())
    }

    /**
     * A routine whose recipe is gone is read and saved without it (issue 422); gone is the account's own recipes only.
     * Routines of Bob's that name a recipe id of Alice's, as a pin of his deleted recipe whose id the database gave her
     * next recipe, neither show it to him nor pin it, and leave her recipe as it was.
     */
    @Test
    fun routinesNamingAnotherAccountsRecipeNeitherShowNorPinIt() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary.id
        alice.put("/api/recipes/$stew/rotation") { setBody(RotationInput(false)) }
        bob.get("/api/routines")
        val bobId = db.userQueries.selectBySubject("sub-bob").executeAsOne().id
        RecipeStore(db, bobId).saveRoutines(Routines(breakfast = stew))
        val alicesStew = alice.get("/api/recipes/$stew").body<RecipeDetail>()

        assertEquals(Routines(), bob.get("/api/routines").body<Routines>(), "Bob reads no routine of Alice's recipe")
        val saved = bob.put("/api/routines") { setBody(Routines(breakfast = stew)) }
        assertEquals(HttpStatusCode.OK, saved.status, "his routines as an app read them before save")
        assertEquals(Routines(), saved.body<Routines>(), "without her recipe")
        assertEquals(Routines(), RecipeStore(db, bobId).routines(), "nor is it stored for him")
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/routines") { setBody(Routines(breakfast = stew)) }.status, "pinning it now is refused")
        assertEquals(alicesStew, alice.get("/api/recipes/$stew").body<RecipeDetail>(), "her stew stays out of her rotation")
        assertEquals(Routines(), alice.get("/api/routines").body<Routines>())
    }

    @Test
    fun theOwnerTakesOverTheDataFromBeforeAccounts() {
        val db = openDatabase("jdbc:sqlite::memory:").second
        db.userQueries.insertUser(null, null, null, "2026-11-01T00:00:00Z") // what migration 3 leaves

        val users = Logins(AccountStore(db))
        val bob = users.resolve(Identity("sub-bob", "bob"), owner = "alice")
        val alice = users.resolve(Identity("sub-alice", "alice"), owner = "alice")
        assertEquals(1L, alice.id, "alice claims the old data")
        assertNotEquals(1L, bob.id)
        assertEquals(alice.id, users.resolve(Identity("sub-alice"), owner = "alice").id, "and keeps it")

        // Without an owner set, the first login takes it.
        val other = openDatabase("jdbc:sqlite::memory:").second
        other.userQueries.insertUser(null, null, null, "2026-11-01T00:00:00Z")
        assertEquals(1L, Logins(AccountStore(other)).resolve(Identity("sub-carol", "carol")).id)
    }

    /**
     * Reading a link (issue 537) saves nothing, so what is the account's own is how many links it may ask for: Alice using
     * hers up leaves Bob his, and what she read is in neither account's recipes.
     */
    @Test
    fun anotherAccountsLinksUseUpNothingOfAnAccountsLimit() = testApplication {
        val net = FakePages()
        net.name("recipes.example.org", "93.184.215.14")
        net.html("https://recipes.example.org/stew", """<script type="application/ld+json">{"@type": "Recipe", "name": "Stew", "recipeIngredient": ["400 g beef"]}</script>""")
        start(links = RecipeLinks(net.fetcher()))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.read() = post("/api/recipes/link") { setBody(RecipeLinkInput("https://recipes.example.org/stew")) }.status

        repeat(RecipeLinks.PER_WINDOW) { assertEquals(HttpStatusCode.OK, alice.read()) }
        assertEquals(HttpStatusCode.TooManyRequests, alice.read())
        assertEquals(HttpStatusCode.OK, bob.read())
        assertEquals(emptyList(), alice.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
    }
}
