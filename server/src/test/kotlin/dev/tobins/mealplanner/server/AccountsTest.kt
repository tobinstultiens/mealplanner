package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.api.ActivityLevel
import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.accounts.assetLinks
import dev.tobins.mealplanner.server.prices.DealVerdicts
import dev.tobins.mealplanner.server.recipes.CookingSync
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.PictureFixtures
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.server.recipes.pickKitchen
import dev.tobins.mealplanner.server.recipes.pickServer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.api.ShoppingProductInput
import java.io.File
import dev.tobins.mealplanner.api.AuthConfig
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.EntryTimeInput
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.ComboName
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.ScannedFood
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.LoginToken
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.OffersState
import dev.tobins.mealplanner.api.PlanPriority
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProductScan
import dev.tobins.mealplanner.api.ProductVerdict
import dev.tobins.mealplanner.api.ProductVerdictInput
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SectionChoice
import dev.tobins.mealplanner.api.Sex
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.VerdictKind
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.api.ProductComparison
import dev.tobins.mealplanner.api.StoreSearchProblem
import dev.tobins.mealplanner.server.ingredients.products.OneNight
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.RecordedSources
import dev.tobins.mealplanner.server.ingredients.products.WordStore
import dev.tobins.mealplanner.server.ingredients.products.BarcodeSource
import dev.tobins.mealplanner.server.ingredients.products.ProductSource
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import dev.tobins.mealplanner.server.prices.history.Verdict
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import dev.tobins.mealplanner.server.shopping.everyOfferCounts
import dev.tobins.mealplanner.shopping.ShopSection
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.tobins.mealplanner.api.RecipeLinkInput
import dev.tobins.mealplanner.server.recipes.links.FakePages
import dev.tobins.mealplanner.server.recipes.putPhoto
import dev.tobins.mealplanner.server.recipes.links.RecipeLinks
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

    /** The server's today for [start]: Monday 16 November 2026, so that the tests do not depend on when they run. */
    private val today: java.time.LocalDate = java.time.LocalDate.parse("2026-11-16")

    /**
     * [group]: only its members may log in (`MEALPLANNER_OIDC_GROUP`); null, as by default, any account. [links]: reading a
     * recipe's link (issue 537), on pages a test writes; null, as by default, links are not read. Gives the database, for a
     * test to look at what is stored.
     */
    private fun ApplicationTestBuilder.start(
        group: String? = null, links: RecipeLinks? = null, productSources: List<ProductSource> = emptyList(), day: () -> java.time.LocalDate = { today },
    ): SqlDriver {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, oidcGroup = group)
        val (driver, db) = openDatabase(config.databaseUrl)
        application {
            module(
                config, db, offerSources = emptyList(), priceSource = null,
                verifier = TestTokens, today = day, links = links, productSources = productSources,
            )
        }
        return driver
    }

    private val recipe = RecipeInput(title = "Alice's stew", servings = 2, ingredients = "400 | g | beef\n1 | onion | large", instructions = "Stew.")

    @Test
    fun accountsCannotSeeOrChangeEachOthersData() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")

        // Alice fills her account.
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        val onion = alice.post("/api/ingredients") { setBody(IngredientInput("Shallot")) }.body<Ingredient>()
        alice.put("/api/profile") { setBody(Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)) }
        alice.put("/api/weights/2026-11-10") { setBody(70.0) }
        val day = alice.post("/api/diary/typed") { setBody(LogTypedInput("2026-11-10", "10:00", TypedEntry("Apple", 80.0, 0.5))) }.body<DiaryDay>()
        val logId = day.groups.single().entries.single().id

        // Bob sees none of it.
        assertEquals(emptyList(), bob.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}/rating") { setBody(RatingInput(1)) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/${stew.id}") { setBody(recipe.copy(title = "Bob's now")) }.status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/ingredients/${onion.id}") { setBody(IngredientInput("Mine")) }.status)
        assertTrue(bob.get("/api/ingredients").body<List<Ingredient>>().none { it.name == "Shallot" })
        assertNull(bob.get("/api/profile").body<ProfileState>().profile)
        assertEquals(emptyList(), bob.get("/api/weights").body<WeightLog>().entries)
        assertEquals(emptyList(), bob.get("/api/diary/2026-11-10").body<DiaryDay>().groups)
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/picks/2026-11-09/${stew.id}") { setBody(PickInput(2)) }.status, "a recipe of another account")
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/diary/entries/$logId").status)

        // ...and Alice's data is untouched.
        assertEquals(listOf("Alice's stew"), alice.get("/api/recipes").body<List<RecipeSummary>>().map { it.title })
        assertNull(alice.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary.rating)
        assertEquals(day, alice.get("/api/diary/2026-11-10").body<DiaryDay>())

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
    }

    /** Issue 800: the advice on the target goes by the account's own diary and weighings: another's never complete them. */
    @Test
    fun theAdviceOnTheTargetReadsNoOtherAccountsDiaryOrWeighings() = testApplication {
        var day = today.minusDays(20)
        start(day = { day })
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val body = Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT, kcalOverride = 1900)
        for (client in listOf(alice, bob)) client.put("/api/profile") { setBody(body) }
        // The targets are old by now, so that no advice waits for them (issue 826).
        day = today
        // Alice logs and Bob weighs: together it would be enough, for each alone it is not.
        for (ago in 1L..12L) alice.post("/api/diary/typed") { setBody(LogTypedInput(today.minusDays(ago).toString(), "12:00", TypedEntry("Food", 1900.0))) }
        for (ago in 0L..14L) bob.put("/api/weights/${today.minusDays(ago)}") { setBody(70.0) }

        val hers = alice.get("/api/weights").body<WeightLog>()
        assertEquals(12, hers.basis?.fullDays)
        assertNull(hers.lossKgPerWeek)
        val his = bob.get("/api/weights").body<WeightLog>()
        assertEquals<Pair<Int, Int?>?>(0 to null, his.basis?.let { it.fullDays to it.eatenKcal })
        assertNotNull(his.lossKgPerWeek)
        assertEquals(listOf(null, null), listOf(hers.suggestion, his.suggestion))

        // His own days are his alone: hers stays as it was.
        for (ago in 1L..12L) bob.post("/api/diary/typed") { setBody(LogTypedInput(today.minusDays(ago).toString(), "12:00", TypedEntry("Food", 1900.0))) }
        assertNotNull(bob.get("/api/weights").body<WeightLog>().suggestion)
        assertEquals(hers, alice.get("/api/weights").body<WeightLog>())
    }

    /** Issue 578: a login of the server's own is one account's, on one device: it reads, changes and ends nothing of another's. */
    @Test
    fun aLoginOfTheServerReadsAndEndsNothingOfAnotherAccount() = testApplication {
        start()
        val aliceLogin = clientFor("alice").post("/api/auth/login").body<LoginToken>().token
        val aliceElsewhere = clientFor("alice").post("/api/auth/login").body<LoginToken>().token
        val bobLogin = clientFor("bob").post("/api/auth/login").body<LoginToken>().token
        val hers = clientFor(aliceLogin)
        val his = clientFor(bobLogin)
        val stew = hers.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        hers.put("/api/weights/2026-11-10") { setBody(70.0) }

        assertEquals("alice", hers.get("/api/me").body<Me>().username)
        assertEquals("bob", his.get("/api/me").body<Me>().username)
        assertEquals(emptyList(), his.get("/api/recipes").body<List<RecipeSummary>>())
        assertEquals(HttpStatusCode.NotFound, his.get("/api/recipes/${stew.id}").status)
        assertEquals(HttpStatusCode.NotFound, his.put("/api/recipes/${stew.id}") { setBody(recipe.copy(title = "Bob's now")) }.status)
        assertEquals(HttpStatusCode.NotFound, his.delete("/api/recipes/${stew.id}").status)
        assertEquals(emptyList(), his.get("/api/weights").body<WeightLog>().entries)

        // His selector with her secret, or hers with his, is no login at all.
        val (herSelector, herSecret) = aliceLogin.removePrefix("mpl.").split('.')
        val (hisSelector, hisSecret) = bobLogin.removePrefix("mpl.").split('.')
        for (mixed in listOf("mpl.$hisSelector.$herSecret", "mpl.$herSelector.$hisSecret")) {
            assertEquals(HttpStatusCode.Unauthorized, clientFor(mixed).get("/api/me").status, mixed)
        }
        // His "Log out" ends his login only; hers on both her devices go on, with her data as it was.
        assertEquals(HttpStatusCode.NoContent, his.delete("/api/auth/login").status)
        assertEquals(HttpStatusCode.Unauthorized, his.get("/api/me").status)
        assertEquals(listOf("Alice's stew"), hers.get("/api/recipes").body<List<RecipeSummary>>().map { it.title })
        assertEquals(1, clientFor(aliceElsewhere).get("/api/weights").body<WeightLog>().entries.size)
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
        assertEquals(aliceDay.copy(addedEntryIds = emptyList()), alice.get("/api/diary/$date").body<DiaryDay>())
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
        // Nor the foods Alice used lately (issue 639), logged or in a recipe of hers.
        alice.post("/api/recipes") { setBody(RecipeInput("Banana bowl", 1, lines = listOf(RecipeLineInput(1.0, "piece", "banana", aliceBanana.id)))) }
        assertEquals(listOf(UsedFood(aliceBanana.id, "Banana")), alice.get("/api/foods/used-lately").body<List<UsedFood>>())
        assertEquals(emptyList(), bob.get("/api/foods/used-lately").body<List<UsedFood>>())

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
        assertEquals(aliceDay.copy(addedEntryIds = emptyList()), alice.get("/api/diary/$date").body<DiaryDay>())
        assertEquals(listOf(RecentFood(aliceBanana.id, "Banana", 1.0, "piece")), alice.get("/api/diary/recent-foods").body<List<RecentFood>>())
        assertEquals(listOf(bobs), bob.get("/api/combos").body<List<Combo>>())
        assertEquals(emptyList(), bob.get("/api/diary/$date").body<DiaryDay>().groups)
    }

    /**
     * Issue 764: the amount a food was logged in last, however long ago, is the account's own. Each account has a banana of
     * the same barcode; Alice logged hers as 2 pieces and then 21 other foods, Bob his as 150 g, Carol hers never. By the
     * list of foods logged (where Log food's search takes it) and by the barcode, each gets its own amount or none, and Bob
     * cannot change Alice's.
     */
    @Test
    fun theAmountAFoodWasLoggedInLastIsTheAccountsOwnHoweverLongAgo() = testApplication {
        start()
        val date = "2026-11-16"
        val barcode = "8710000000005"
        val accounts = listOf("alice", "bob", "carol").associateWith { name ->
            val client = clientFor(name)
            client to client.post("/api/ingredients") { setBody(IngredientInput("Banana", gramsPerPiece = 120.0, barcode = barcode)) }.body<Ingredient>()
        }
        val (alice, aliceBanana) = accounts.getValue("alice")
        val (bob, bobBanana) = accounts.getValue("bob")
        val (carol, carolBanana) = accounts.getValue("carol")
        suspend fun HttpClient.log(time: String, vararg foods: MealFoodInput) = post("/api/diary/foods") { setBody(LogFoodsInput(date, time, foods.toList())) }.body<DiaryDay>()
        suspend fun HttpClient.logged() = get("/api/diary/logged-foods").body<List<RecentFood>>()
        suspend fun HttpClient.scan() = get("/api/diary/barcode/$barcode").body<ScannedFood>()
        val aliceEntry = alice.log("08:00", MealFoodInput(aliceBanana.id, 2.0, "piece")).groups.single().entries.single()
        val others = (1..21).map { alice.post("/api/ingredients") { setBody(IngredientInput("Food $it", gramsPerPiece = 100.0)) }.body<Ingredient>() }
        alice.log("12:00", *others.map { MealFoodInput(it.id, 1.0, "piece") }.toTypedArray())
        bob.log("09:00", MealFoodInput(bobBanana.id, 150.0, "g"))

        // Alice's banana is no longer among her recent foods, but she still gets it in the amount of last time.
        assertEquals(others.reversed().take(20).map { it.id }, alice.get("/api/diary/recent-foods").body<List<RecentFood>>().map { it.ingredientId })
        assertEquals(RecentFood(aliceBanana.id, "Banana", 2.0, "piece"), alice.logged().last())
        assertEquals(22, alice.logged().size)
        assertEquals(Triple(aliceBanana.id, 2.0, "piece"), alice.scan().let { Triple(it.food?.id, it.lastAmount, it.lastUnit) })

        // Bob gets his own, and none of Alice's foods; Carol, who never logged hers, gets none.
        assertEquals(listOf(RecentFood(bobBanana.id, "Banana", 150.0, "g")), bob.logged())
        assertEquals(Triple(bobBanana.id, 150.0, "g"), bob.scan().let { Triple(it.food?.id, it.lastAmount, it.lastUnit) })
        assertEquals(emptyList(), carol.logged())
        assertEquals(Triple(carolBanana.id, null, null), carol.scan().let { Triple(it.food?.id, it.lastAmount, it.lastUnit) })

        // Bob cannot change the amount of Alice's entry, and so not what she starts at.
        assertEquals(HttpStatusCode.NotFound, bob.put("/api/diary/entries/${aliceEntry.id}/food") { setBody(MealFoodInput(bobBanana.id, 5.0, "piece")) }.status)
        assertEquals(RecentFood(aliceBanana.id, "Banana", 2.0, "piece"), alice.logged().last())
        assertEquals(listOf(RecentFood(bobBanana.id, "Banana", 150.0, "g")), bob.logged())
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
     * Issue 538: an account's photo of its recipe is its own. Another account gets nothing by the recipe's id or by the
     * photo's address, and can neither replace nor remove it, nor put one on that recipe; its own photo is its own too.
     */
    @Test
    fun anotherAccountsPhotoCanNeitherBeSeenReplacedNorRemoved() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val stew = alice.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
        val photo = alice.putPhoto(stew.id, PictureFixtures.jpeg(400, 300)).body<RecipeDetail>().summary
        val address = assertNotNull(photo.imageUrl)
        val bytes = alice.get(address).body<ByteArray>()

        assertEquals(HttpStatusCode.NotFound, bob.get(address).status, "by its address")
        assertEquals(HttpStatusCode.NotFound, bob.get("/api/recipes/${stew.id}/image").status, "by the recipe's id")
        assertEquals(HttpStatusCode.NotFound, bob.putPhoto(stew.id, PictureFixtures.jpeg(300, 300)).status)
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/recipes/${stew.id}/photo").status)
        val soup = bob.post("/api/recipes") { setBody(recipe.copy(title = "Bob's soup")) }.body<RecipeDetail>().summary
        val his = bob.putPhoto(soup.id, PictureFixtures.jpeg(200, 200)).body<RecipeDetail>().summary
        assertEquals(HttpStatusCode.NotFound, alice.get(his.imageUrl!!).status, "his is his")

        assertEquals(photo, alice.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary)
        assertTrue(bytes.contentEquals(alice.get(address).body<ByteArray>()), "hers as it was")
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

    /**
     * Issue 782: what an account puts on its list as to buy, though probably at home, is its own. Another account can
     * neither put it there nor undo it, and the same food of its own stays as it was.
     */
    @Test
    fun anotherAccountsFoodToBuyCanNeitherBeAddedNorUndone() = testApplication {
        pickServer()
        val week = PICK_WEEK
        suspend fun HttpClient.list() = get("/api/shopping/$week").body<WeekShopping>()
        fun WeekShopping.toBuy() = groups.flatMap { it.rows }.filterNot { it.atHome }.map { it.name }
        // Each has 2 g of sugar and a spice on the week's list, both probably at home.
        val accounts = listOf("alice", "bob").map { name ->
            val http = pickClient(name)
            val sugar = http.post("/api/ingredients") { setBody(IngredientInput("Sugar")) }.body<Ingredient>()
            http.put("/api/ingredients/${sugar.id}/section") { setBody(SectionChoice("BAKING")) }
            val spice = http.post("/api/ingredients") { setBody(IngredientInput("Ras el hanout", negligible = true)) }.body<Ingredient>()
            http.pick(http.newRecipe("Chai", 1, "2 | g | sugar\n1 | g | ras el hanout").id, 1)
            http to listOf(sugar.id, spice.id)
        }
        val (alice, hers) = accounts[0]
        val (bob, his) = accounts[1]
        val before = alice.list()
        assertEquals(emptyList(), before.toBuy())

        for (id in hers) assertEquals(HttpStatusCode.NotFound, bob.put("/api/shopping/$week/to-buy/$id").status)
        assertEquals(before, alice.list())
        for (id in hers) assertEquals(HttpStatusCode.OK, alice.put("/api/shopping/$week/to-buy/$id").status)
        val added = alice.list()
        assertEquals(setOf("Sugar", "Ras el hanout"), added.toBuy().toSet())
        assertEquals(emptyList(), bob.list().toBuy(), "hers put nothing on his list")

        for (id in hers) assertEquals(HttpStatusCode.NotFound, bob.delete("/api/shopping/$week/to-buy/$id").status)
        for (id in his) assertEquals(HttpStatusCode.OK, bob.delete("/api/shopping/$week/to-buy/$id").status)
        assertEquals(added, alice.list())
    }

    /**
     * Issue 784: that a food is always at home or always to buy is set for the account's own foods alone. Another account
     * neither sees it on its list nor sets, changes or clears it, not even naming the food's id, and the same food of its
     * own goes by the rule still. That it goes with its account is in `MigrationTest`
     * (`aVersionFortyTwoDatabaseKeepsEveryRowAndHasNothingSetForItsFoodsYet`).
     */
    @Test
    fun whatAnotherAccountSetForItsFoodsIsNeitherShownNorChanged() = testApplication {
        pickServer()
        val week = PICK_WEEK
        suspend fun HttpClient.list() = get("/api/shopping/$week").body<WeekShopping>()
        suspend fun HttpClient.set(food: Long, always: ShoppingAlways) = put("/api/shopping/$week/always/$food") { setBody(ShoppingAlwaysInput(always)) }.status
        fun WeekShopping.said() = groups.flatMap { it.rows }.associate { it.name to (it.always to it.atHome) } + seasonings.associate { it.name to (it.always to true) }
        // Each has 300 g of leek, to buy by the rule, and a spice, at home by the rule, on the week's list.
        val accounts = listOf("alice", "bob").map { name ->
            val http = pickClient(name)
            val foods = listOf(IngredientInput("Leek"), IngredientInput("Ras el hanout", negligible = true))
                .map { http.post("/api/ingredients") { setBody(it) }.body<Ingredient>().id }
            http.pick(http.newRecipe("Curry", 1, "300 | g | leek\n1 | g | ras el hanout").id, 1)
            http to foods
        }
        val (alice, hers) = accounts[0]
        val (bob, his) = accounts[1]
        val byTheRule = mapOf("Leek" to (null to false), "Ras el hanout" to (null to true))
        assertEquals(byTheRule, alice.list().said())

        assertEquals(HttpStatusCode.OK, alice.set(hers[0], ShoppingAlways.AT_HOME))
        assertEquals(HttpStatusCode.OK, alice.set(hers[1], ShoppingAlways.BUY))
        val set = alice.list()
        assertEquals(mapOf("Leek" to (ShoppingAlways.AT_HOME to true), "Ras el hanout" to (ShoppingAlways.BUY to false)), set.said())
        assertEquals(byTheRule, bob.list().said(), "what she set is not on his list")

        for (id in hers) {
            for (always in ShoppingAlways.entries) assertEquals(HttpStatusCode.NotFound, bob.set(id, always))
            assertEquals(HttpStatusCode.NotFound, bob.delete("/api/shopping/$week/always/$id").status)
            assertEquals(HttpStatusCode.Unauthorized, client.delete("/api/shopping/$week/always/$id").status)
        }
        assertEquals(set, alice.list())

        // What he sets for his own foods is his alone, and clearing it leaves hers.
        assertEquals(HttpStatusCode.OK, bob.set(his[0], ShoppingAlways.BUY))
        assertEquals(ShoppingAlways.BUY to false, bob.list().said()["Leek"])
        for (id in his) assertEquals(HttpStatusCode.OK, bob.delete("/api/shopping/$week/always/$id").status)
        assertEquals(byTheRule to set, bob.list().said() to alice.list())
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

        assertEquals(listOf(Store.AH), alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }.body<ShopsSetting>().stores)
        // Bob neither sees Alice's choice nor changes it with his own.
        assertNull(bob.get("/api/shops").body<ShopsSetting>().stores, "never chosen: every store")
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL, Store.JUMBO))) }
        assertEquals(listOf(Store.AH), alice.get("/api/shops").body<ShopsSetting>().stores)
        bob.put("/api/shops") { setBody(ShopsSetting(null)) }
        assertEquals(listOf(Store.AH), alice.get("/api/shops").body<ShopsSetting>().stores)
        assertNull(bob.get("/api/shops").body<ShopsSetting>().stores)
    }

    /** From what saving an extra store is a stop is each account's own (issue 786), and decides the groups of its own list only. */
    @Test
    fun eachAccountSaysFromWhatSavingAnExtraStoreIsAStop() = testApplication {
        val week = "2026-11-16"
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        // Offers are shared: chicken a quarter off and salmon at half price, valid whatever day the test runs on.
        val sources = listOf(Triple(Store.JUMBO, "Kipfilet", "25% korting"), Triple(Store.AH, "Zalmfilet", "50% korting")).map { (shop, title, deal) ->
            object : OfferSource {
                override val store = shop
                override suspend fun fetch() = listOf(Offer(shop, "$title 1 kg", deal, packSize = "1 kg", validFrom = "2000-01-01", validUntil = "2999-12-31"))
            }
        }
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = sources, priceSource = null, verifier = TestTokens, today = { today }) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        alice.post("/api/offers/refresh")
        // Each has a kilo of salmon and one of chicken to buy, €10 each: AH saves €5, and Jumbo adds €2.50.
        for (client in listOf(alice, bob)) {
            for (name in listOf("Kipfilet", "Zalmfilet")) client.post("/api/ingredients") { setBody(IngredientInput(name, pricePerKg = 10.0)) }
            val recipe = client.post("/api/recipes") { setBody(RecipeInput("Feast", 1, "1000 | g | kipfilet\n1000 | g | zalmfilet")) }.body<RecipeDetail>().summary
            client.put("/api/picks/$week/${recipe.id}") { setBody(PickInput(1)) }
        }
        suspend fun HttpClient.leastSaving() = get("/api/shops").body<ShopsSetting>().leastSaving
        suspend fun HttpClient.stops() = get("/api/shopping/$week").body<WeekShopping>().groups.map { it.store }

        alice.put("/api/shops") { setBody(ShopsSetting(leastSaving = 2.0)) }

        assertEquals(2.0 to listOf(Store.AH, Store.JUMBO), alice.leastSaving() to alice.stops())
        assertEquals(5.0 to listOf(Store.AH, null), bob.leastSaving() to bob.stops(), "Bob neither sees Alice's amount nor shops by it")
        bob.put("/api/shops") { setBody(ShopsSetting(leastSaving = 50.0)) }
        assertEquals(2.0 to listOf(Store.AH, Store.JUMBO), alice.leastSaving() to alice.stops(), "nor changes it with his own")
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/shops").status)
    }

    @Test
    fun whatIsDueForNotificationsIsTheAccountsOwn() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.facts() = get("/api/notifications").body<NotificationFacts>()

        // Alice: a weigh-in ten days ago.
        alice.put("/api/profile") { setBody(Profile(weightKg = 70.0, heightCm = 170.0, ageYears = 30, sex = Sex.FEMALE, activity = ActivityLevel.LIGHT)) }
        alice.put("/api/weights/${today.minusDays(10)}") { setBody(70.0) }
        val hers = alice.facts()
        assertEquals(10, hers.weighIn?.daysAgo)

        // Bob, with no weight or profile of his own, sees none of it.
        assertEquals(NotificationFacts(today.toString()), bob.facts())
        // The route only reads: nothing Bob sends changes what Alice is told.
        for (status in listOf(bob.post("/api/notifications").status, bob.put("/api/notifications").status, bob.delete("/api/notifications").status)) {
            assertFalse(status.isSuccess(), "$status")
        }
        assertEquals(hers, alice.facts())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/notifications").status)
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
        application { module(config, db, offerSources = listOf(ah), priceSource = null, verifier = TestTokens) }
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
     * "All offers" of the request to a chat assistant (issue 573): the week's offers at the account's own stores, the
     * biggest saving first and cut to the limit; another account's choice of stores reaches it neither way, and the route
     * only reads.
     */
    @Test
    fun theRankedOffersAreThoseOfTheAccountsOwnStores() = testApplication {
        fun offer(store: Store, title: String, deal: String) = Offer(store, title, deal, validFrom = today.toString(), validUntil = today.plusDays(6).toString())
        // More at each store than the limit, the deepest last by title, so that the order is the ranking's.
        fun many(store: Store) = (1..RankedOffers.MAX + 5).map { offer(store, "${store.label} %02d".format(it), "$it% korting") }
        val sources = Store.entries.map { store ->
            object : OfferSource {
                override val store = store
                override suspend fun fetch() = many(store)
            }
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = sources, priceSource = null, verifier = TestTokens, today = { today }) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.ranked() = get("/api/offers/ranked").body<RankedOffers>()
        alice.post("/api/offers/refresh")

        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL, Store.JUMBO))) }

        val hers = alice.ranked()
        assertEquals(setOf(Store.AH), hers.offers.map { it.store }.toSet(), "none of Bob's stores")
        assertEquals(RankedOffers.MAX, hers.offers.size)
        assertEquals(RankedOffers.MAX + 5, hers.total)
        assertEquals((RankedOffers.MAX + 5 downTo 6).map { "$it% korting" }, hers.offers.map { it.deal }, "the biggest saving first, cut to the limit")
        assertEquals(setOf(Store.LIDL, Store.JUMBO), bob.ranked().offers.map { it.store }.toSet(), "none of Alice's")
        assertEquals(2 * (RankedOffers.MAX + 5), bob.ranked().total)

        // What Bob chooses or calls changes nothing of Alice's.
        assertFalse(bob.post("/api/offers/ranked").status.isSuccess())
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        bob.put("/api/shops") { setBody(ShopsSetting(null)) }
        assertEquals(hers, alice.ranked())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/offers/ranked").status)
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
        application { module(config, db, offerSources = listOf(ah), priceSource = null, verifier = TestTokens) }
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
        fun shared() = db.offerQueries.selectOffersValidOn(today.toString()).executeAsList() to db.priceHistoryQueries.selectOfferHistory().executeAsList()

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

    /**
     * A verdict on a compared product (issue 681) is the account's own: the comparison is shared and stored for every
     * account, but each account gets only its own verdicts with it, and neither gives, changes nor takes back another's.
     */
    @Test
    fun anotherAccountsVerdictsOnProductsAreNeitherShownNorChanged() = testApplication {
        val store = object : ProductSource {
            override val store = Store.AH
            override suspend fun list(word: String) = listOf("1", "2").map { StoreListing(it, "Wraps $it", values = ProductValues.NONE) }
            override suspend fun values(listing: StoreListing) = error("The list gives the values")
        }
        start(productSources = listOf(store))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.verdicts() = get("/api/products/compare?q=wraps").body<ProductComparison>().products.map { it.verdict }
        suspend fun HttpClient.give(id: String, verdict: ProductVerdict) = put("/api/products/AH/$id/verdict") { setBody(ProductVerdictInput(verdict)) }.status

        assertEquals(HttpStatusCode.NoContent, alice.give("1", ProductVerdict.NOT_AGAIN))
        assertEquals(listOf(ProductVerdict.NOT_AGAIN, null), alice.verdicts())
        assertEquals(listOf(null, null), bob.verdicts(), "her verdict is not in the shared answer")

        // His verdict on the same product is his own: it neither replaces hers nor shows to her.
        assertEquals(HttpStatusCode.NoContent, bob.give("1", ProductVerdict.GOOD))
        assertEquals(HttpStatusCode.NoContent, bob.give("2", ProductVerdict.FINE))
        assertEquals(listOf(ProductVerdict.NOT_AGAIN, null), alice.verdicts())
        assertEquals(listOf(ProductVerdict.GOOD, ProductVerdict.FINE), bob.verdicts())

        // Taking his back takes nothing of hers.
        assertEquals(HttpStatusCode.NoContent, bob.delete("/api/products/AH/1/verdict").status)
        assertEquals(listOf(ProductVerdict.NOT_AGAIN, null), alice.verdicts())
        assertEquals(listOf(null, ProductVerdict.FINE), bob.verdicts())
        assertEquals(HttpStatusCode.Unauthorized, client.delete("/api/products/AH/1/verdict").status)
        assertEquals(listOf(ProductVerdict.NOT_AGAIN, null), alice.verdicts())
    }

    /**
     * A scanned barcode (issue 708) is answered from what the stores said and the server stored for every account: another
     * account's scan of the same barcode costs the store no call, a verdict on the scanned product is the account's own, and
     * the stored product holds nothing of whoever scanned.
     */
    @Test
    fun aScanIsAnsweredFromWhatAnotherAccountsScanStoredAndItsVerdictIsNotShared() = testApplication {
        val asked = mutableListOf<String>()
        val store = object : BarcodeSource {
            override val store = Store.AH
            override suspend fun list(word: String) = emptyList<StoreListing>()
            override suspend fun listing(barcode: String) = StoreListing("7", "Campina Griekse yoghurt 1 kg", brand = "Campina", ean = barcode).also { asked += barcode }
            override suspend fun values(listing: StoreListing) = ProductValues.NONE
        }
        start(productSources = listOf(store))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.scan() = get("/api/products/scan?barcode=8712800100775").body<ProductScan>()

        assertEquals(listOf(null), alice.scan().products.map { it.verdict })
        assertEquals(HttpStatusCode.NoContent, alice.put("/api/products/AH/7/verdict") { setBody(ProductVerdictInput(ProductVerdict.NOT_AGAIN)) }.status)
        assertEquals(listOf(ProductVerdict.NOT_AGAIN), alice.scan().products.map { it.verdict })

        val seenByBob = bob.scan()
        assertEquals(listOf(null), seenByBob.products.map { it.verdict }, "her verdict is not in the shared answer")
        assertEquals("griekse yoghurt", seenByBob.word)
        assertEquals(listOf("8712800100775"), asked, "his scan was answered from what hers stored")
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/products/scan?barcode=8712800100775").status)
        assertEquals(HttpStatusCode.BadRequest, bob.get("/api/products/scan?barcode=12345").status)
        assertEquals(HttpStatusCode.BadRequest, bob.get("/api/products/scan").status)
        assertEquals(listOf("8712800100775"), asked)
    }

    /**
     * The food a compared or scanned product already is (issue 715) is the account's own: a product Alice saved as a food,
     * as the app saved one from the comparison until Jumbo had a source (AH's with its source `ah:<id>`, Jumbo's with its
     * barcode alone, as an app before issue 720, v0.1.20 and older, still saves it; the source is in the test below), is
     * that food in her later comparisons of any word and in her scans, and in none of Bob's, whose food of the same name is
     * not the product. The comparison and the scan stay shared: what is stored of them is the same before and after.
     */
    @Test
    fun aProductSavedAsAFoodIsThatFoodForItsAccountAlone() = testApplication {
        val ah = object : BarcodeSource {
            override val store = Store.AH
            val wraps = listOf(StoreListing("4711", "AH Protein wraps", values = ProductValues.NONE), StoreListing("4712", "AH Volkoren wraps", values = ProductValues.NONE))
            override suspend fun list(word: String) = wraps
            override suspend fun listing(barcode: String) = wraps.first().copy(ean = barcode).takeIf { barcode == "8710400000017" }
            override suspend fun values(listing: StoreListing) = ProductValues.NONE
        }
        val jumbo = object : BarcodeSource {
            override val store = Store.JUMBO
            val wraps = listOf("123456PAK" to "8718452000017", "654321PAK" to "8718452000024")
                .map { (id, ean) -> StoreListing(id, "Jumbo wraps $id", ean = ean, values = ProductValues.NONE) }
            override suspend fun list(word: String) = wraps
            override suspend fun listing(barcode: String) = wraps.firstOrNull { it.ean == barcode }
            override suspend fun values(listing: StoreListing) = ProductValues.NONE
        }
        val driver = start(productSources = listOf(ah, jumbo))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.foods(word: String) = get("/api/products/compare?q=$word").body<ProductComparison>().products.associate { it.id to it.ingredientId }
        suspend fun HttpClient.scanned(barcode: String) = get("/api/products/scan?barcode=$barcode").body<ProductScan>().products.associate { it.id to it.ingredientId }
        suspend fun HttpClient.everything() = listOf(foods("wraps"), foods("tortilla"), scanned("8710400000017"), scanned("8718452000017"))
        fun shared() = listOf("productSearch", "productSearchHit", "searchedProduct").associateWith { table -> driver.rows(table) }
        val nothing = listOf(
            mapOf("4711" to null, "4712" to null, "123456PAK" to null, "654321PAK" to null),
            mapOf("4711" to null, "4712" to null, "123456PAK" to null, "654321PAK" to null),
            mapOf("4711" to null),
            mapOf("123456PAK" to null),
        )
        assertEquals(nothing, bob.everything())
        val stored = shared()

        // The bodies an app before issue 720 (v0.1.20 and older) sends for a compared product ("Save to my foods", "Use in
        // the recipe"): AH's search gives no barcode, so its food names the product; Jumbo's food has no source, but the
        // product's barcode.
        val label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(300.0, 20.0, null, null, null, null, null, null))
        val pack = listOf(Portion("pack", grams = 240.0))
        val hersFromAh = alice.post("/api/ingredients") { setBody(IngredientInput("AH Protein wraps", label = label.copy(source = "ah:4711"), portions = pack)) }.body<Ingredient>()
        val hersFromJumbo = alice.post("/api/ingredients") { setBody(IngredientInput("Jumbo wraps 123456PAK", label = label, portions = pack, barcode = "8718452000017")) }.body<Ingredient>()
        // His foods of the same names are his words only, made from no product.
        for (name in listOf("AH Protein wraps", "Jumbo wraps 123456PAK")) assertEquals(HttpStatusCode.Created, bob.post("/api/ingredients") { setBody(IngredientInput(name, label = label)) }.status)

        val hers = mapOf("4711" to hersFromAh.id, "4712" to null, "123456PAK" to hersFromJumbo.id, "654321PAK" to null)
        assertEquals(listOf(hers, hers, mapOf("4711" to hersFromAh.id), mapOf("123456PAK" to hersFromJumbo.id)), alice.everything())
        assertEquals(nothing, bob.everything(), "her foods are not in his answers, and his of the same names are not the products")
        assertEquals(stored, shared(), "the shared comparison holds nothing of hers")
    }

    /**
     * A food saved from a Jumbo product that has no barcode (issue 720), with the body the app sends for it now (its source
     * `jumbo:<sku>`), is that product in Alice's later comparison of another word, also once a value of it was changed by
     * hand; it is in none of Bob's, and his food of the same source is his own.
     */
    @Test
    fun aFoodSavedFromAJumboProductWithoutABarcodeIsThatProductForItsAccountAlone() = testApplication {
        val jumbo = object : BarcodeSource {
            override val store = Store.JUMBO
            val wraps = listOf("123456PAK", "654321PAK").map { StoreListing(it, "Jumbo wraps $it", values = ProductValues.NONE) }
            override suspend fun list(word: String) = wraps
            override suspend fun listing(barcode: String): StoreListing? = null
            override suspend fun values(listing: StoreListing) = ProductValues.NONE
        }
        start(productSources = listOf(jumbo))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.foods(word: String) = get("/api/products/compare?q=$word").body<ProductComparison>().products.associate { it.id to it.ingredientId }
        val nothing = mapOf("123456PAK" to null, "654321PAK" to null)
        assertEquals(nothing, alice.foods("wraps"))

        // What `comparedFood` sends for each: no barcode, Jumbo's list gave none; the second's values changed by hand since.
        val label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(300.0, 20.0, null, null, null, null, null, null))
        suspend fun HttpClient.saved(sku: String) =
            post("/api/ingredients") { setBody(IngredientInput("Jumbo wraps $sku", label = label.copy(source = "jumbo:$sku"))) }.body<Ingredient>()
        val first = alice.saved("123456PAK")
        val second = alice.saved("654321PAK")
        val changed = IngredientInput(second.name, label = label.copy(per100 = label.per100.copy(kcal = 310.0), source = "jumbo:654321PAK;changed"))
        assertEquals(HttpStatusCode.OK, alice.put("/api/ingredients/${second.id}") { setBody(changed) }.status)

        val hers = mapOf("123456PAK" to first.id, "654321PAK" to second.id)
        assertEquals(hers, alice.foods("tortilla"), "another word lists the same products")
        assertEquals(nothing, bob.foods("tortilla"), "her foods are not in his answer")
        val his = bob.saved("123456PAK")
        assertEquals(mapOf("123456PAK" to his.id, "654321PAK" to null), bob.foods("wraps"))
        assertEquals(hers, alice.foods("wraps"), "his food of the same product is not hers")
    }

    /**
     * The product an account takes for a food on its shopping list (issue 711) is its own: the products are shared and
     * stored for every account, but another account neither sees the choice on its list nor sets, changes or clears it,
     * not even naming the food's id; its own choice of the same product for its own food changes nothing of the first's.
     * That the choice goes with its account is in `MigrationTest` (`aVersionFortyDatabaseKeepsEveryRowAndHasNoChosenProductsYet`).
     */
    @Test
    fun anotherAccountsChosenProductsAreNeitherShownNorChanged() = testApplication {
        val products = ProductSearchStore(Database(pickServer()))
        products.replaceSearch(Store.AH, "rundvlees", 1_800_000_000, listOf("1", "2"))
        for (id in listOf("1", "2")) products.replaceProduct(Store.AH, StoreListing(id, "Beef $id", packSize = "500 g", priceEur = 5.0), ProductValues.NONE, 1_800_000_000)
        val week = PICK_WEEK
        val alice = pickClient("alice")
        val bob = pickClient("bob")
        val hersFood = alice.pickKitchen().beef
        val hisFood = bob.pickKitchen().beef
        for (http in listOf(alice, bob)) http.pick(http.newRecipe("Stew", 2, "400 | g | Beef").id, 2)
        suspend fun HttpClient.list() = get("/api/shopping/$week").body<WeekShopping>()
        suspend fun HttpClient.product() = list().groups.flatMap { it.rows }.single().product?.id
        suspend fun HttpClient.choose(food: Long, id: String) = put("/api/shopping/$week/product/$food") { setBody(ShoppingProductInput(Store.AH, id)) }.status

        assertEquals(HttpStatusCode.OK, alice.choose(hersFood.id, "1"))
        val hers = alice.list()
        assertEquals("1", alice.product())
        assertNull(bob.product(), "her choice is not on his list")

        // Her food is not his to choose for, change or clear.
        assertEquals(HttpStatusCode.NotFound, bob.choose(hersFood.id, "2"))
        assertEquals(HttpStatusCode.NotFound, bob.delete("/api/shopping/$week/product/${hersFood.id}").status)
        assertEquals(HttpStatusCode.Unauthorized, client.delete("/api/shopping/$week/product/${hersFood.id}").status)
        assertEquals(hers, alice.list())

        // His choice for his own beef is his alone, and clearing it leaves hers.
        assertEquals(HttpStatusCode.OK, bob.choose(hisFood.id, "2"))
        assertEquals("2" to "1", bob.product() to alice.product())
        assertEquals(HttpStatusCode.OK, bob.delete("/api/shopping/$week/product/${hisFood.id}").status)
        assertEquals(null to hers, bob.product() to alice.list())
    }

    @Test
    fun theVerdictsReachTheAppWithTheOffersOfTheirAccountOnly() = testApplication {
        val today = serverToday()
        val samphire = Offer(Store.AH, "AH Zeekraal 100 gram", "1+1 gratis", category = "Groente, aardappelen", validFrom = today.toString(), validUntil = today.plusDays(6).toString())
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(samphire)
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = listOf(ah), priceSource = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.offered() = get("/api/offers").body<OffersState>().offers.single().verdict?.verdict
        // Alice has samphire among her ingredients; Bob has rice, not samphire.
        alice.post("/api/ingredients") { setBody(IngredientInput("Zeekraal")) }
        bob.post("/api/ingredients") { setBody(IngredientInput("Rice")) }
        alice.post("/api/offers/refresh")

        assertEquals(VerdictKind.NOT_ENOUGH_HISTORY, alice.offered())
        // Bob sees the shared offer, but no verdict of hers on it.
        assertNull(bob.offered())
        // What Bob chooses changes nothing of hers; her own stores do.
        bob.put("/api/shops") { setBody(ShopsSetting(listOf(Store.JUMBO))) }
        assertEquals(VerdictKind.NOT_ENOUGH_HISTORY, alice.offered())
        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.LIDL))) }
        assertNull(alice.offered())
        // Another day's offers are not judged: a verdict is about today.
        alice.put("/api/shops") { setBody(ShopsSetting(listOf(Store.AH))) }
        assertNull(alice.get("/api/offers?date=${today.plusDays(1)}").body<OffersState>().offers.single().verdict)
    }

    @Test
    fun linkingATextMovesOnlyTheAccountsOwnTicks() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        val week = "2026-11-16"
        val accounts = listOf("alice", "bob").associateWith { clientFor(it) }
        suspend fun HttpClient.rows() = get("/api/shopping/$week").body<WeekShopping>().groups.flatMap { it.rows }
        // Both picked the stew, whose beef no ingredient is linked to yet, and both bought it (t:beef).
        for (client in accounts.values) {
            val stew = client.post("/api/recipes") { setBody(recipe) }.body<RecipeDetail>().summary
            client.put("/api/picks/$week/${stew.id}") { setBody(PickInput(2)) }
            client.put("/api/shopping/$week") { setBody(ShoppingCheck("t:beef", true)) }
        }
        val alice = accounts.getValue("alice")
        val bob = accounts.getValue("bob")

        // Alice's new ingredient links her text: her tick follows her row; Bob's list and tick are as they were.
        val beef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        val hers = alice.rows()
        assertEquals(true to 400.0, hers.single { it.key == "i${beef.id}" }.let { it.checked to it.boughtGrams })
        assertTrue(hers.none { it.noLongerNeeded })
        val his = bob.rows()
        assertEquals(true to 400.0, his.single { it.key == "t:beef" }.let { it.checked to it.boughtGrams })
        assertTrue(his.none { it.noLongerNeeded })
        assertEquals(listOf("t:beef"), db.shoppingQueries.selectChecks(db.userQueries.selectBySubject("sub-bob").executeAsOne().id, week).executeAsList().map { it.itemKey })
    }

    @Test
    fun whatAnAccountBoughtIsSeenAndChangedByItAlone() = testApplication {
        start()
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        suspend fun HttpClient.rows() = get("/api/shopping/$week").body<WeekShopping>().groups.flatMap { it.rows }
        suspend fun HttpClient.tick(key: String, checked: Boolean = true) = put("/api/shopping/$week") { setBody(ShoppingCheck(key, checked)) }
        // Picks a new recipe of [input] for the week, as the only pick: the one before is taken off.
        suspend fun HttpClient.only(input: RecipeInput) {
            get("/api/picks/$week").body<WeekPicks>().picks.forEach { delete("/api/picks/$week/${it.recipe.recipeId}") }
            val recipe = post("/api/recipes") { setBody(input) }.body<RecipeDetail>().summary
            put("/api/picks/$week/${recipe.id}") { setBody(PickInput(2)) }
        }
        // Alice's beef is an ingredient of her catalogue (key i<id>); the onion is linked in neither
        // account, so both lists have its row under the same key.
        val beef = alice.post("/api/ingredients") { setBody(IngredientInput("Beef")) }.body<Ingredient>()
        for (client in listOf(alice, bob)) client.only(recipe)
        val alicesRows = alice.rows()
        assertTrue("i${beef.id}" in alicesRows.map { it.key })
        assertTrue(alicesRows.map { it.key }.intersect(bob.rows().map { it.key }.toSet()).isNotEmpty())

        // Alice buys everything: her ticks remember it, Bob's list knows nothing of it.
        for (row in alicesRows) alice.tick(row.key)
        assertEquals(400.0, alice.rows().single { it.key == "i${beef.id}" }.boughtGrams)
        assertTrue(bob.rows().none { it.checked || it.boughtGrams != null })

        // Both picks change, so nothing on the lists is needed any more: only Alice bought it.
        for (client in listOf(alice, bob)) client.only(RecipeInput("Salad", 2, "200 | g | lettuce"))
        val bought = alice.rows().filter { it.noLongerNeeded }
        assertEquals(alicesRows.map { it.key }.toSet(), bought.map { it.key }.toSet())
        assertTrue(bob.rows().none { it.noLongerNeeded })

        // Bob ticking and un-ticking her keys touches his own ticks only, and as no row of his list they remember nothing.
        for (row in alicesRows) {
            assertEquals(HttpStatusCode.OK, bob.tick(row.key, checked = false).status)
            assertEquals(HttpStatusCode.OK, bob.tick(row.key).status)
        }
        assertTrue(bob.rows().none { it.noLongerNeeded })
        assertEquals(bought, alice.rows().filter { it.noLongerNeeded })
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
        application { module(config, db, offerSources = listOf(jumbo), priceSource = null, verifier = TestTokens, today = { today }) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        alice.post("/api/offers/refresh")
        suspend fun HttpClient.rows() = get("/api/shopping/$week").body<WeekShopping>().groups.flatMap { it.rows }
        suspend fun HttpClient.tick(key: String, checked: Boolean = true) = put("/api/shopping/$week") { setBody(ShoppingCheck(key, checked)) }
        // Each has a kilo of chicken to buy, at a regular price of their own: €10 for Alice, €20 for Bob.
        val keys = mapOf("alice" to 10.0, "bob" to 20.0).mapValues { (name, price) ->
            val client = if (name == "alice") alice else bob
            val chicken = client.post("/api/ingredients") { setBody(IngredientInput("Kipfilet", pricePerKg = price)) }.body<Ingredient>()
            val recipe = client.post("/api/recipes") { setBody(RecipeInput("Chicken", 1, "1000 | g | kipfilet")) }.body<RecipeDetail>().summary
            client.put("/api/picks/$week/${recipe.id}") { setBody(PickInput(1)) }
            "i${chicken.id}"
        }
        val hers = keys.getValue("alice")
        val his = keys.getValue("bob")
        fun saved(subject: String, key: String) = db.shoppingQueries.selectChecks(db.userQueries.selectBySubject(subject).executeAsOne().id, week)
            .executeAsList().singleOrNull { it.itemKey == key }?.let { it.saving to it.savingStore }

        // Alice's tick keeps what her row saved; Bob's list knows nothing of it.
        alice.tick(hers)
        assertEquals(2.5 to "JUMBO", saved("sub-alice", hers))
        assertEquals(2.5, alice.rows().single { it.key == hers }.boughtSaving)
        assertNull(bob.rows().single { it.key == his }.boughtSaving)
        assertTrue(bob.rows().none { it.key == hers })

        // Bob ticking and un-ticking her key touches only a tick of his own, which keeps nothing: her row isn't on his list.
        bob.tick(hers)
        bob.tick(hers, checked = false)
        bob.tick(hers)
        assertEquals(2.5 to "JUMBO", saved("sub-alice", hers))
        assertEquals(null to null, saved("sub-bob", hers))

        // His own tick keeps his own saving, at his price; hers stays as it was.
        bob.tick(his)
        assertEquals(5.0 to "JUMBO", saved("sub-bob", his))
        assertEquals(2.5 to "JUMBO", saved("sub-alice", hers))
    }

    @Test
    fun ownShoppingItemsStayWithTheirAccount() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null)
        val db = openDatabase(config.databaseUrl).second
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        val week = "2026-11-16"
        suspend fun HttpClient.rows() = get("/api/shopping/$week").body<WeekShopping>().groups.flatMap { it.rows }
        suspend fun HttpClient.add(name: String) = post("/api/shopping/$week/extras") { setBody(ShoppingExtraInput(name)) }

        // Ticking and deleting another account's own item is in anotherAccountsListOfThePicksCanNeitherBeReadNorChanged.
        alice.add("Coffee")

        // An own item of the same name is his alone, and its section comes from his catalogue, not hers.
        val shallot = alice.post("/api/ingredients") { setBody(IngredientInput("Shallot")) }.body<Ingredient>()
        alice.put("/api/ingredients/${shallot.id}/section") { setBody(SectionChoice("FRUIT_VEG")) }
        bob.add("Coffee")
        val bobs = bob.add("Shallot").body<WeekShopping>().groups.flatMap { it.rows }
        assertEquals(listOf("Coffee", "Shallot"), bobs.map { it.name })
        assertTrue(bobs.all { it.category == ShopSection.OTHER.title })
        val alices = alice.add("Shallot").body<WeekShopping>().groups.flatMap { it.rows }
        assertEquals(listOf(ShopSection.FRUIT_VEG.title to "Shallot", ShopSection.OTHER.title to "Coffee"), alices.map { it.category to it.name })
        assertTrue(alices.none { it.key in bobs.map { b -> b.key } })

        // The limit on open items is per account: Bob's full list doesn't stop Alice.
        val bobId = db.userQueries.selectBySubject("sub-bob").executeAsOne().id
        repeat(ShoppingExtraInput.MAX_OPEN - 2) { db.shoppingQueries.insertExtra(bobId, "Item $it", week) }
        assertEquals(HttpStatusCode.Conflict, bob.add("Tea").status)
        assertEquals(HttpStatusCode.Created, alice.add("Tea").status)
        assertEquals(3, alice.rows().size)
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
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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

        // Bob adds the stew out of his rotation and rates it: Alice's stew stays in her bank, unrated.
        bob.put("/api/recipes/${bobs.getValue("Stew")}/added") { setBody(AddedInput(added = true, inRotation = false)) }
        bob.put("/api/recipes/${bobs.getValue("Stew")}/rating") { setBody(RatingInput(5)) }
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
            }
        }
        assertNull(bob.get("/api/recipes/${bobs.getValue("Curry")}").body<RecipeDetail>().summary.rating)
        assertEquals(2, alice.get("/api/recipes/${alices.getValue("Curry")}").body<RecipeDetail>().summary.rating)
    }

    /** `COOKING_REPO_SHARED=0`: the server's site is the owner's alone, as before issue 208. */
    @Test
    fun unsharedTheServersSiteIsOnlyTheOwners() = testApplication {
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = site("Stew"), cookingRepoShared = false)
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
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
        }
        for (added in listOf(true, false)) {
            assertEquals(HttpStatusCode.NotFound, bob.put("/api/recipes/added") { setBody(ManyAddedInput(listOf(bobsStew, stew, curry), added)) }.status)
        }
        assertTrue(bob.get("/api/recipes").body<List<RecipeSummary>>().single().inRotation, "his own unchanged: all or nothing")
        assertEquals(before, alicesState())

        // Alice's own changes leave Bob's recipes alone, also with his recipe's id among hers.
        assertEquals(HttpStatusCode.NotFound, alice.put("/api/recipes/added") { setBody(ManyAddedInput(listOf(stew, bobsStew), added = false)) }.status)
        assertEquals(HttpStatusCode.NotFound, alice.put("/api/recipes/$bobsStew/added") { setBody(AddedInput(added = false)) }.status)
        assertEquals(before, alicesState())
        assertTrue(bob.get("/api/recipes").body<List<RecipeSummary>>().single().added)
        assertEquals(bobsBank, bob.get("/api/recipes/bank").body<List<RecipeSummary>>())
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
     * The stores' products for a word (issue 678) are stored for every account and hold nothing of one, so what is the
     * account's own is how many new words it may make the server fetch: Alice using hers up leaves Bob his, a word she
     * fetched is Bob's without a call, and the store is only ever sent the word.
     */
    @Test
    fun anotherAccountsWordsUseUpNothingOfAnAccountsLimitAndReachTheStoreAsTheWordAlone() = testApplication {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val store = object : ProductSource {
            override val store = Store.AH

            override suspend fun list(word: String): List<StoreListing> {
                asked += word
                return listOf(StoreListing("1", "Wraps", values = ProductValues.NONE))
            }

            override suspend fun values(listing: StoreListing) = error("The list gives the values")
        }
        start(productSources = listOf(store))
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        suspend fun HttpClient.compare(word: String) = get("/api/products/compare?q=$word").body<ProductComparison>().stores.single().problem

        repeat(ProductComparisons.NEW_WORDS_PER_MINUTE) { assertNull(alice.compare("word$it")) }
        assertEquals(StoreSearchProblem.TOO_MANY_SEARCHES, alice.compare("wraps"))
        assertNull(bob.compare("wraps"))
        assertNull(bob.compare("word0"), "Alice's word, stored")
        assertNull(alice.compare("wraps"), "Bob's word, stored, for Alice too")
        assertEquals(List(ProductComparisons.NEW_WORDS_PER_MINUTE) { "word$it" } + "wraps", asked.toList())
    }

    /**
     * The night's fetch ahead (issue 690) reads every account's foods, and what it stores and tells is no account's: the
     * stores get the words alone, each food two accounts use is asked once, the tables of what the stores answered have no
     * account, and the health page has times and counts, never a word. Another account sees a word's products only by
     * asking that word, as it would see them had it asked first.
     */
    @Test
    fun theNightsFetchAheadAsksTheStoresForEveryAccountsFoodsAsWordsAloneAndKeepsNothingOfAnAccount() = testApplication {
        val ah = WordStore(Store.AH)
        val jumbo = RecordedSources()
        val night = OneNight()
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, fetchAhead = true)
        val (driver, db) = openDatabase(config.databaseUrl)
        application {
            module(
                config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens, today = { today },
                productSources = listOf(ah, jumbo.jumbo), night = night.night,
            )
        }
        val alice = clientFor("alice")
        val bob = clientFor("bob")
        // Both cook with chicken; Alice's tacos want avocado, and Bob has wraps on his list.
        for (account in listOf(alice, bob)) account.post("/api/ingredients") { setBody(IngredientInput("Kipfilet")) }
        alice.post("/api/recipes") { setBody(RecipeInput("Tacos", 2, "300 | g | kipfilet\n1 | | avocado", "Fry.")) }
        val tacos = alice.get("/api/recipes").body<List<RecipeSummary>>().single()
        alice.put("/api/picks/$today/${tacos.id}") { setBody(PickInput(2)) }
        bob.post("/api/recipes") { setBody(RecipeInput("Stir fry", 2, "300 | g | kipfilet", "Fry.")) }
        bob.post("/api/shopping/$today/extras") { setBody(ShoppingExtraInput("Wraps")) }

        night.pass()

        assertEquals(listOf("avocado", "kipfilet", "wraps"), ah.asked, "each food once, as its word alone")
        val sent = jumbo.jumboRequests.map { (_, body) -> Json.parseToJsonElement(body).jsonObject.getValue("variables").jsonObject.getValue("input").jsonObject }
        assertEquals(listOf("avocado", "kipfilet", "wraps"), sent.map { it.getValue("searchTerms").jsonPrimitive.content }, "Jumbo the same")
        for ((headers, body) in jumbo.jumboRequests) {
            for (account in listOf("alice", "bob", "Alice", "Bob")) assertFalse(account in body || headers.entries().any { (_, v) -> v.any { account in it } }, body)
        }
        // What the stores answered is stored with no account: not a column of it, not a value.
        for (table in listOf("productSearch", "productSearchHit", "searchedProduct")) {
            val columns = driver.executeQuery(null, "PRAGMA table_info($table)", { row ->
                val names = mutableListOf<String>()
                while (row.next().value) names += row.getString(1)!!
                app.cash.sqldelight.db.QueryResult.Value(names)
            }, 0).value
            assertTrue(columns.none { it.contains("user", ignoreCase = true) || it.contains("account", ignoreCase = true) }, "$table: $columns")
        }
        val health = client.get("/health/fetch-ahead").bodyAsText()
        for (secret in listOf("avocado", "kipfilet", "wraps", "alice", "bob", "Tacos")) assertFalse(secret in health, health)
        assertTrue("\"words\":3" in health, health)
        // Bob sees Alice's avocado's products only by asking for avocado, the word alone, as public store data.
        val asked = ah.asked.size
        val avocado = bob.get("/api/products/compare?q=avocado&stores=AH").body<ProductComparison>()
        assertEquals(listOf("avocado 1", "avocado 2"), avocado.products.map { it.name })
        assertEquals(asked, ah.asked.size, "answered as stored")
        val alicesNew = (0..ProductComparisons.NEW_WORDS_PER_MINUTE).map { alice.get("/api/products/compare?q=new$it&stores=AH").body<ProductComparison>().stores.single().problem }
        assertEquals(List(ProductComparisons.NEW_WORDS_PER_MINUTE) { null } + StoreSearchProblem.TOO_MANY_SEARCHES, alicesNew, "the run used none of Alice's words")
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

    /** Every row of [table], each with its columns as text, in the order SQLite keeps them. */
    private fun SqlDriver.rows(table: String): List<List<String?>> {
        val columns = executeQuery(null, "PRAGMA table_info($table)", { cursor ->
            val names = mutableListOf<String>()
            while (cursor.next().value) names += cursor.getString(1)!!
            QueryResult.Value(names)
        }, 0).value
        return executeQuery(null, "SELECT ${columns.joinToString()} FROM $table ORDER BY rowid", { cursor ->
            val rows = mutableListOf<List<String?>>()
            while (cursor.next().value) rows += columns.indices.map { cursor.getString(it) }
            QueryResult.Value(rows)
        }, 0).value
    }
}
