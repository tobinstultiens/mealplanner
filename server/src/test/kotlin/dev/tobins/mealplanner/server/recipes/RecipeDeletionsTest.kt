package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RatingInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.ToppingInput
import dev.tobins.mealplanner.api.ToppingsInput
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.UserScope
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Identity
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.prices.PriceScope
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Deleting a recipe so that Undo brings it back as it was (issue 535): its lines, rating, toppings and rotation, the week's
 * picks of it with the servings the diary logged of them, and the routine it was; a recipe of the cooking site goes back to
 * the bank and comes back from it. Bringing back is once, within the window, and never over a recipe that is the
 * account's again. That another account can do neither is in `AccountsTest`.
 */
class RecipeDeletionsTest {
    @Test
    fun aDeletedRecipeIsBroughtBackAsItWasWithItsPicksAndTheServingsEatenOfThem() = testApplication {
        pickServer()
        val http = pickClient("alice")
        val kitchen = http.pickKitchen()
        val stew = http.newRecipe("Stew", 4, "400 | g | Beef\n200 | g | Lentils")
        http.put("/api/recipes/${stew.id}/rating") { setBody(RatingInput(4)) }
        http.put("/api/recipes/${stew.id}/toppings") { setBody(ToppingsInput(listOf(ToppingInput(kitchen.lettuce.id, 30.0)))) }
        http.put("/api/routines") { setBody(Routines(snack = stew.id)) }
        http.pick(stew.id, 3)
        http.pick(stew.id, 2, week = "2026-11-23")
        val pick = http.get("/api/picks/$PICK_WEEK").body<WeekPicks>().picks.single()
        val eaten = answer(http.post("/api/diary/picks") { setBody(LogPickInput("2026-11-17", "19:00", pick.id)) }, HttpStatusCode.Created).body<DiaryDay>()
        val before = Triple(http.get("/api/recipes/${stew.id}").body<RecipeDetail>(), http.weeks(), http.get("/api/routines").body<Routines>())
        assertEquals(listOf(3 to 1, 2 to 0), before.second.map { it.servings to it.servingsEaten }, "a serving of this week's pick is eaten")

        val deleted = answer(http.post("/api/recipes/${stew.id}/delete"), HttpStatusCode.OK).body<DeletedRecipe>()

        assertEquals(DeletedRecipe(stew.id, "Stew", toBank = false), deleted)
        answer(http.get("/api/recipes/${stew.id}"), HttpStatusCode.NotFound)
        assertEquals(emptyList(), http.weeks(), "its picks went with it")
        assertEquals(Routines(), http.get("/api/routines").body<Routines>())
        assertEquals(eaten.groups, http.get("/api/diary/2026-11-17").body<DiaryDay>().groups, "the serving eaten stays in the diary")

        val back = answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.OK).body<RecipeDetail>()

        assertEquals(before.first, back, "its lines, rating, toppings and rotation as they were")
        assertEquals(before, Triple(http.get("/api/recipes/${stew.id}").body<RecipeDetail>(), http.weeks(), http.get("/api/routines").body<Routines>()))
        answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.NotFound)
    }

    @Test
    fun aRecipeIsBroughtBackOnceAndOnlyWithinTheWindow() {
        var now = Instant.parse("2026-11-16T18:00:00Z")
        val alice = scope(DeletedRecipes(Duration.ofMinutes(5)) { now })
        val soup = alice.recipes.edits.create(RecipeInput("Soup", 2, "300 | g | beef", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id
        val stew = alice.recipes.edits.create(RecipeInput("Stew", 2, "300 | g | beef", "Cook.", mealSlots = listOf(MealSlot.DINNER))).summary.id

        alice.recipes.deletions.delete(soup)
        now += Duration.ofMinutes(4)
        alice.recipes.deletions.delete(stew)
        assertEquals("Soup", alice.recipes.deletions.restore(soup).summary.title, "four minutes on")
        assertFailsWith<NotFoundException>("once") { alice.recipes.deletions.restore(soup) }
        now += Duration.ofMinutes(5).plusSeconds(1)

        assertFailsWith<NotFoundException>("five minutes and a second on") { alice.recipes.deletions.restore(stew) }
        assertNull(alice.recipes.view.find(stew))
        assertFailsWith<NotFoundException>("a recipe never deleted") { alice.recipes.deletions.restore(soup + 100) }
    }

    @Test
    fun aRecipeFromTheBankGoesBackToTheBankAndUndoMakesItMineAgainAsItWas() = testApplication {
        val http = siteServer()
        val stew = http.add("Stew", inRotation = false)
        http.put("/api/recipes/${stew.id}/rating") { setBody(RatingInput(5)) }
        val before = http.get("/api/recipes/${stew.id}").body<RecipeDetail>()

        val deleted = answer(http.post("/api/recipes/${stew.id}/delete"), HttpStatusCode.OK).body<DeletedRecipe>()

        assertEquals(DeletedRecipe(stew.id, "Stew", toBank = true), deleted)
        assertEquals(emptyList(), http.mine())
        val inBank = http.bank().single { it.title == "Stew" }
        assertEquals(listOf(stew.id, false, 5), listOf(inBank.id, inBank.added, inBank.rating), "the same recipe, in the bank, as putting it back leaves it")

        assertEquals(before, answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.OK).body<RecipeDetail>())
        assertEquals(listOf("Stew"), http.mine().map { it.title })
        assertTrue(http.bank().none { it.title == "Stew" })
    }

    @Test
    fun aRecipeChangedInTheAppComesBackInPlaceOfTheFileTheSyncPutInTheBankMeanwhile() = testApplication {
        val http = siteServer()
        val curry = http.add("Curry")
        val changed = http.put("/api/recipes/${curry.id}") { setBody(RecipeInput("My curry", 2, "600 | g | beef", "Slowly.")) }.body<RecipeDetail>()

        assertEquals(false, http.post("/api/recipes/${curry.id}/delete").body<DeletedRecipe>().toBank, "changed: no longer the site's")
        assertTrue(http.bank().none { it.title == "Curry" }, "the site's file is not in the bank until the next sync")
        http.post("/api/sync/cooking")
        assertTrue(http.bank().any { it.title == "Curry" && it.id != curry.id }, "the sync put the site's file in the bank")

        assertEquals(changed, answer(http.post("/api/recipes/${curry.id}/restore"), HttpStatusCode.OK).body<RecipeDetail>())
        assertEquals(listOf("My curry"), http.mine().map { it.title })
        assertTrue(http.bank().none { it.title == "Curry" }, "the file is the recipe brought back, as before it was deleted")
    }

    @Test
    fun aRecipeAddedFromTheBankAgainIsNotOverwrittenAndCanBeBroughtBackOnceItIsBackInTheBank() = testApplication {
        val http = siteServer()
        val stew = http.add("Stew")
        http.post("/api/recipes/${stew.id}/delete")
        http.add("Stew")

        answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.Conflict)
        assertEquals(listOf("Stew"), http.mine().map { it.title })

        http.put("/api/recipes/${stew.id}/added") { setBody(AddedInput(added = false)) }
        answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.OK)
        assertEquals(listOf("Stew"), http.mine().map { it.title }, "what was kept stays for the rest of the window")
    }

    @Test
    fun aRecipeDeletedForGoodIsNeitherDeletedAgainNorBroughtBack() {
        val alice = scope(DeletedRecipes())
        val soup = alice.recipes.edits.create(RecipeInput("Soup", 2, "300 | g | beef", "Cook.")).summary.id
        alice.recipes.mine.delete(soup)

        assertFailsWith<NotFoundException>("deleted for good by the released app's route") { alice.recipes.deletions.delete(soup) }
        assertFailsWith<NotFoundException> { alice.recipes.deletions.restore(soup) }
    }

    /** Alice's scope on a database of her own, with beef, keeping her deleted recipes in [deleted]. */
    private fun scope(deleted: DeletedRecipes): UserScope {
        val db = openDatabase("jdbc:sqlite::memory:").second
        val foods = NevoFoods(FoodStore(db))
        val prices = PriceScope(db, emptyList(), null, foods)
        return UserScope(
            Logins(AccountStore(db)).resolve(Identity("alice", "alice")).id, db, foods, prices.offers, prices.prices, null,
            createTempDirectory("pictures").toFile(), deletedRecipes = deleted,
        ).also { it.ingredients.create(IngredientInput("Beef")) }
    }

    private suspend fun HttpClient.weeks() =
        listOf(PICK_WEEK, "2026-11-23").flatMap { get("/api/picks/$it").body<WeekPicks>().picks }

    /** A server whose cooking site has a stew and a curry, synced, and a client of its account. */
    private suspend fun ApplicationTestBuilder.siteServer(): HttpClient {
        val repo = createTempDirectory("cooking").toFile()
        for ((path, title) in listOf("recipes/stew.md" to "Stew", "recipes/curry.md" to "Curry")) {
            File(repo, "content/$path").apply { parentFile.mkdirs() }.writeText("---\ntitle: $title\n---\n```ingredients\nservings: 4\n1200 | g | beef\n```\nBrown it.")
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = repo)
        application { module(config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, generator = null, verifier = TestTokens) }
        val http = createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
        http.post("/api/sync/cooking")
        return http
    }

    private suspend fun HttpClient.mine() = get("/api/recipes").body<List<RecipeSummary>>()

    private suspend fun HttpClient.bank() = get("/api/recipes/bank").body<List<RecipeSummary>>()

    /** Adds the bank's recipe [title] to my recipes; it as it is then. */
    private suspend fun HttpClient.add(title: String, inRotation: Boolean = true): RecipeSummary {
        val id = (mine() + bank()).single { it.title == title }.id
        return answer(put("/api/recipes/$id/added") { setBody(AddedInput(added = true, inRotation = inRotation)) }, HttpStatusCode.OK).body<RecipeDetail>().summary
    }
}
