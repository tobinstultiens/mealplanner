package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.RecipePhotoReason
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.server.ConflictException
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
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.Color
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A recipe of one's own gets a photo (issue 538): stored reduced, at the address in its summary, replaced, removed, gone with
 * its recipe and back with it after Undo; what is not a JPEG or PNG picture, or is too large, is refused, and an account's
 * photos have a room of their own. That another account gets nothing of them is in `AccountsTest`.
 */
class RecipePhotosTest {
    @Test
    fun aPhotoIsStoredReducedAndServedAtTheAddressInItsSummary() = testApplication {
        val (http) = server()
        val stew = http.newStew()

        val withPhoto = answer(http.putPhoto(stew.id, PictureFixtures.jpeg(2400, 1800)), HttpStatusCode.OK).body<RecipeDetail>().summary

        val address = assertNotNull(withPhoto.imageUrl)
        assertTrue(address.startsWith("/api/recipes/${stew.id}/image?v="), address)
        assertEquals(withPhoto, http.get("/api/recipes").body<List<RecipeSummary>>().single(), "my recipes show it too")
        val served = answer(http.get(address), HttpStatusCode.OK)
        assertEquals(ContentType.Image.JPEG, served.contentType()?.withoutParameters())
        assertEquals("private, max-age=31536000, immutable", served.headers["Cache-Control"])
        val picture = ImageIO.read(served.readRawBytes().inputStream())
        assertEquals(800 to 600, picture.width to picture.height, "reduced to the size of the site's pictures")
        assertTrue(withPhoto.edited, "a change in the app")
    }

    @Test
    fun aPhotoIsReplacedAtANewAddressAndRemovedOnRequest() = testApplication {
        val (http) = server()
        val stew = http.newStew()
        val first = http.putPhoto(stew.id, PictureFixtures.jpeg(400, 300)).body<RecipeDetail>().summary.imageUrl!!
        val firstBytes = http.get(first).readRawBytes()

        val second = http.putPhoto(stew.id, PictureFixtures.png(300, 400)).body<RecipeDetail>().summary.imageUrl!!

        assertNotEquals(first, second, "a new address, as the apps keep a picture by its address")
        val replaced = http.get(second).readRawBytes()
        assertTrue(!replaced.contentEquals(firstBytes))
        assertEquals(300 to 400, ImageIO.read(replaced.inputStream()).let { it.width to it.height })

        val removed = answer(http.delete("/api/recipes/${stew.id}/photo"), HttpStatusCode.OK).body<RecipeDetail>().summary

        assertNull(removed.imageUrl)
        assertNull(answer(http.get(second), HttpStatusCode.NotFound).headers[HttpHeaders.CacheControl], "a picture that is gone is not kept")
        assertEquals(removed, answer(http.delete("/api/recipes/${stew.id}/photo"), HttpStatusCode.OK).body<RecipeDetail>().summary, "nothing left to remove")
    }

    @Test
    fun whatIsNoJpegOrPngPictureIsRefusedAndThePhotoStays() = testApplication {
        val (http) = server()
        val stew = http.newStew()
        val kept = http.putPhoto(stew.id, PictureFixtures.jpeg(400, 300)).body<RecipeDetail>().summary

        val gif = java.io.ByteArrayOutputStream().also { ImageIO.write(java.awt.image.BufferedImage(10, 10, java.awt.image.BufferedImage.TYPE_INT_RGB), "gif", it) }.toByteArray()
        val refused = mapOf(
            "a text" to "<html><script>alert(1)</script></html>".toByteArray(),
            "a GIF" to gif,
            "a PNG that claims too many pixels" to PictureFixtures.pngClaiming(20_000, 20_000),
            "a JPEG cut short" to PictureFixtures.jpeg(400, 300).copyOf(200),
            "nothing" to ByteArray(0),
        )
        for ((what, bytes) in refused) {
            // Sent as a JPEG named like one: the server goes by what the bytes are.
            val answer = answer(http.putPhoto(stew.id, bytes), HttpStatusCode.UnsupportedMediaType)
            assertEquals(RecipePhotoReason.NOT_A_PICTURE, answer.reason(), what)
        }
        assertEquals(kept, http.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary, "the photo it had")
    }

    @Test
    fun aPhotoLargerThanTheLimitIsRefusedWhetherItSaysItsLengthOrNot() = testApplication {
        val (http) = server()
        val stew = http.newStew()
        val tooLarge = RecipePhotoReason.MAX_UPLOAD_BYTES + 1

        val said = answer(http.putPhoto(stew.id, ByteArray(tooLarge)), HttpStatusCode.PayloadTooLarge)
        val unsaid = answer(
            http.put("/api/recipes/${stew.id}/photo") {
                setBody(object : OutgoingContent.WriteChannelContent() {
                    override val contentType = ContentType.Image.JPEG
                    override suspend fun writeTo(channel: ByteWriteChannel) {
                        repeat(tooLarge / CHUNK + 1) { channel.writeFully(ByteArray(CHUNK)) }
                    }
                })
            },
            HttpStatusCode.PayloadTooLarge,
        )

        assertEquals(listOf(RecipePhotoReason.TOO_LARGE, RecipePhotoReason.TOO_LARGE), listOf(said.reason(), unsaid.reason()))
        assertNull(http.get("/api/recipes/${stew.id}").body<RecipeDetail>().summary.imageUrl)
    }

    @Test
    fun thePhotoGoesWithItsRecipeAndComesBackWithItsUndo() = testApplication {
        val (http, db) = server()
        val soup = http.newStew("Soup")
        val stew = http.newStew()
        http.putPhoto(soup.id, PictureFixtures.jpeg(400, 300))
        val before = http.putPhoto(stew.id, PictureFixtures.jpeg(300, 300, background = Color.GREEN)).body<RecipeDetail>()
        val bytes = http.get(before.summary.imageUrl!!).readRawBytes()

        answer(http.delete("/api/recipes/${soup.id}"), HttpStatusCode.NoContent)
        answer(http.post("/api/recipes/${stew.id}/delete"), HttpStatusCode.OK)

        assertEquals(0L, db.photoCount(), "both photos left the database with their recipes")
        answer(http.get(before.summary.imageUrl!!), HttpStatusCode.NotFound)

        val back = answer(http.post("/api/recipes/${stew.id}/restore"), HttpStatusCode.OK).body<RecipeDetail>()

        assertEquals(before, back, "with its photo, at its address")
        assertContentEquals(bytes, http.get(back.summary.imageUrl!!).readRawBytes())
        assertEquals(1L, db.photoCount())
    }

    @Test
    fun aRecipeOfTheBankGetsNoPhotoAndOneTakenFromItHasItInPlaceOfTheSitesPicture() = testApplication {
        val (http) = server(site = true)
        val bank = http.get("/api/recipes/bank").body<List<RecipeSummary>>().single()
        val sitePicture = assertNotNull(bank.imageUrl)

        answer(http.putPhoto(bank.id, PictureFixtures.jpeg(400, 300)), HttpStatusCode.Conflict)

        http.put("/api/recipes/${bank.id}/added") { setBody(AddedInput(added = true)) }
        val own = http.putPhoto(bank.id, PictureFixtures.jpeg(400, 300, background = Color.GREEN)).body<RecipeDetail>().summary
        assertNotEquals(sitePicture, own.imageUrl)
        val served = ImageIO.read(http.get(own.imageUrl!!).readRawBytes().inputStream())
        assertTrue(Color(served.getRGB(300, 250)).green > 200, "the account's photo, not the site's")
        answer(http.put("/api/recipes/${bank.id}/added") { setBody(AddedInput(added = false)) }, HttpStatusCode.Conflict)

        http.post("/api/sync/cooking")
        assertEquals(own, http.get("/api/recipes/${bank.id}").body<RecipeDetail>().summary, "the sync leaves it")
        assertNull(http.delete("/api/recipes/${bank.id}/photo").body<RecipeDetail>().summary.imageUrl, "removed: no picture, also not the site's")
    }

    @Test
    fun anAccountsPhotosHaveARoomOfTheirOwn() {
        val db = openDatabase("jdbc:sqlite::memory:").second
        val foods = NevoFoods(FoodStore(db))
        val prices = PriceScope(db, emptyList(), null, foods)
        fun scope(name: String) = UserScope(
            Logins(AccountStore(db)).resolve(Identity(name, name)).id, db, foods, prices.offers, prices.prices, createTempDirectory("pictures").toFile(),
        )
        val alice = scope("alice")
        val bob = scope("bob")
        fun stew(of: UserScope) = of.recipes.edits.create(RecipeInput("Stew", 2, "400 | g | beef", "Cook.")).summary.id
        val photo = PictureFixtures.jpeg(400, 300)
        val size = WebPicture.ofUpload(photo).size.toLong()
        fun photos(of: UserScope) = with(of.recipes) { RecipePhotos(store, mine, view, roomBytes = 2 * size) }
        val (first, second, third) = List(3) { stew(alice) }

        photos(alice).set(first, photo)
        photos(alice).set(second, photo)
        val full = assertFailsWith<PhotoRefused> { photos(alice).set(third, photo) }

        assertEquals(RecipePhotoReason.FULL to HttpStatusCode.Conflict, full.reason to full.status)
        photos(alice).set(second, photo)
        assertNotNull(photos(bob).set(stew(bob), photo).summary.imageUrl, "another account's room is its own")
        photos(alice).remove(first)
        assertNotNull(photos(alice).set(third, photo).summary.imageUrl, "room again once one went")
        assertFailsWith<ConflictException> { alice.recipes.mine.setAdded(third, AddedInput(added = false)) }
    }

    private suspend fun HttpClient.newStew(title: String = "Stew"): RecipeSummary =
        answer(post("/api/recipes") { setBody(RecipeInput(title, 2, "400 | g | beef", "Cook.")) }, HttpStatusCode.Created).body<RecipeDetail>().summary

    private suspend fun HttpResponse.reason(): String? = Json.parseToJsonElement(bodyAsText()).jsonObject["reason"]?.jsonPrimitive?.content

    /** How many photos the database holds, of any account and also any that no recipe has. */
    private fun SqlDriver.photoCount(): Long =
        executeQuery(null, "SELECT count(*) FROM recipePhoto", { QueryResult.Value(if (it.next().value) it.getLong(0) else null) }, 0).value!!

    /** A server with a client of Alice, and its database; with [site], a cooking site of one recipe with a picture, synced. */
    private suspend fun ApplicationTestBuilder.server(site: Boolean = false): Pair<HttpClient, SqlDriver> {
        val repo = if (site) {
            PictureFixtures.site(
                "content/recipes/stew/index.md" to PictureFixtures.page("Stew", "image: stew.jpg"),
                "content/recipes/stew/stew.jpg" to PictureFixtures.jpeg(400, 300),
            )
        } else {
            null
        }
        val config = ServerConfig(port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = repo, imageDir = createTempDirectory("pictures").toFile())
        val (driver, db) = openDatabase(config.databaseUrl)
        application { module(config, db, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        val http = createClient {
            install(ContentNegotiation) { json() }
            defaultRequest {
                bearerAuth("alice")
                contentType(ContentType.Application.Json)
            }
        }
        if (site) http.post("/api/sync/cooking")
        return http to driver
    }

    private companion object {
        const val CHUNK = 64 * 1024
    }
}

/** Sends [bytes] as the photo of recipe [id], said to be a JPEG whatever they are. */
internal suspend fun HttpClient.putPhoto(id: Long, bytes: ByteArray): HttpResponse =
    put("/api/recipes/$id/photo") { setBody(ByteArrayContent(bytes, ContentType.Image.JPEG)) }
