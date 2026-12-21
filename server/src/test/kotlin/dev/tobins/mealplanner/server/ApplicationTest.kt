package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.DataHealth
import dev.tobins.mealplanner.Health
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.PriceScope
import dev.tobins.mealplanner.server.prices.PriceSource
import dev.tobins.mealplanner.server.prices.StoreProduct
import java.time.Duration
import java.time.Instant
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.SyncResult
import dev.tobins.mealplanner.api.CookingSyncStatus
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation as ServerContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.slf4j.LoggerFactory

class ApplicationTest {
    private fun config(cookingRepo: File?, nevoFile: File?) = ServerConfig(
        port = 0,
        databaseUrl = "jdbc:sqlite::memory:",
        cookingRepo = cookingRepo,
        nevoFile = nevoFile,
    )

    /** Starts the app on a fresh in-memory database and returns a client that sends the API token. */
    private fun ApplicationTestBuilder.start(cookingRepo: File? = null, nevoFile: File? = null): HttpClient {
        val config = config(cookingRepo, nevoFile)
        application { module(config, openDatabase(config.databaseUrl).second, verifier = TestTokens) }
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest { bearerAuth("test-token") }
        }
    }

    private fun cookingRepo(vararg files: Pair<String, String>): File {
        val dir = createTempDirectory("cooking").toFile()
        for ((path, text) in files) File(dir, "content/$path").apply { parentFile.mkdirs() }.writeText(text)
        return dir
    }

    private val gyudon = """
        ---
        title: Gyudon
        tags: [Beef, Japanese]
        ---
        ```ingredients
        servings: 2
        400 | g | beef
        1 | onion | large
        ```
        Steps:
        - Simmer.
    """.trimIndent()

    @Test
    fun healthIsPublic() = testApplication {
        start()
        val response = client.get("/health")
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun healthReportsVersion() = testApplication {
        assertEquals(Health("ok", BuildInfo.version, BuildInfo.commit), start().get("/health").body<Health>())
    }

    @Test
    fun healthCarriesTheCommitTheBuildWasMadeFrom() = testApplication {
        // The commit is "dev" outside CI; in CI it is GITHUB_SHA, which the build wrote into the jar.
        val expected = System.getenv("GITHUB_SHA") ?: "dev"
        assertEquals(expected, start().get("/health").body<Health>().commit)
    }

    /** Starts the app with offer fetching [fetchOffers] and no stores to fetch from; [seed] fills the database first. */
    private fun ApplicationTestBuilder.startFetching(fetchOffers: Boolean, seed: (Database) -> Unit = {}): HttpClient {
        val config = config(null, null).copy(fetchOffers = fetchOffers)
        val database = openDatabase(config.databaseUrl).second.also(seed)
        application { module(config, database, offerSources = emptyList(), priceSource = null, verifier = TestTokens) }
        return createClient { install(ContentNegotiation) { json() } }
    }

    /** An offer source row as left by a fetch [hoursAgo] hours ago, optionally with a failed fetch since. */
    private fun Database.fetchedHoursAgo(store: Store, hoursAgo: Long, error: String? = null) {
        offerQueries.ensureSource(store.name)
        offerQueries.recordSuccess(Instant.now().minus(Duration.ofHours(hoursAgo)).toString(), store.name)
        error?.let { offerQueries.recordFailure(it, store.name) }
    }

    @Test
    fun dataIsFreshWithoutBeingLoggedIn() = testApplication {
        val http = startFetching(fetchOffers = true) { it.fetchedHoursAgo(Store.AH, hoursAgo = 3) }
        val response = http.get("/health/data")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(DataHealth("ok"), response.body<DataHealth>())
    }

    @Test
    fun dataIsFreshBeforeAnyFetchRecorded() = testApplication {
        assertEquals(HttpStatusCode.OK, startFetching(fetchOffers = true).get("/health/data").status)
    }

    @Test
    fun dataIsStaleWhenAStoreWasLastFetchedThreeDaysAgo() = testApplication {
        val http = startFetching(fetchOffers = true) {
            it.fetchedHoursAgo(Store.AH, hoursAgo = 3)
            it.fetchedHoursAgo(Store.JUMBO, hoursAgo = 72, error = "Jumbo returned no offers; kept the stored ones")
        }
        val response = http.get("/health/data")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        val body = response.body<DataHealth>()
        assertEquals("stale", body.status)
        assertEquals(1, body.problems.size)
        assertTrue("Jumbo" in body.problems.single() && "Jumbo returned no offers" in body.problems.single(), body.problems.single())
    }

    @Test
    fun dataIsStaleWhenAStoreNeverSucceededAndKeepsFailing() = testApplication {
        val http = startFetching(fetchOffers = true) {
            it.offerQueries.ensureSource(Store.LIDL.name)
            it.offerQueries.recordFailure("boom", Store.LIDL.name)
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, http.get("/health/data").status)
    }

    @Test
    fun dataShowsOnlyTheFirstLineOfAStoresErrorCutShort() = testApplication {
        val http = startFetching(fetchOffers = true) {
            it.fetchedHoursAgo(Store.AH, hoursAgo = 72, error = "Unexpected token " + "x".repeat(500) + "\nat SELECT secret FROM offer")
        }
        val text = http.get("/health/data").body<DataHealth>().problems.single()
        assertFalse("SELECT" in text, text)
        assertTrue(text.length < 400, text)
    }

    @Test
    fun dataIsStaleWhenTheLidlGuardWarns() = testApplication {
        val http = startFetching(fetchOffers = true) {
            it.fetchedHoursAgo(Store.LIDL, hoursAgo = 3)
            it.offerQueries.insertOffer(Store.LIDL.name, "Old", null, 1.0, null, null, null, "2020-01-01", "2020-01-07", null, null)
        }
        val response = http.get("/health/data")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue("Lidl offers have ended" in response.body<DataHealth>().problems.single())
    }

    @Test
    fun dataIsFreshWhenOfferFetchingIsOff() = testApplication {
        val http = startFetching(fetchOffers = false) { it.fetchedHoursAgo(Store.AH, hoursAgo = 72) }
        assertEquals(HttpStatusCode.OK, http.get("/health/data").status)
    }

    @Test
    fun pricesLookedUpThreeWeeksAgoAreAProblem() {
        val db = openDatabase("jdbc:sqlite::memory:").second
        val lookup = object : PriceSource {
            override val store = Store.AH
            override suspend fun search(term: String) = emptyList<StoreProduct>()
        }
        val prices = PriceScope(db, emptyList(), lookup, NevoFoods(FoodStore(db))).lookup
        val now = Instant.now()
        assertEquals(null, prices.problem(now), "nothing looked up yet")
        db.foodQueries.upsertMeta("pricesFetchedAt", now.minus(Duration.ofDays(13)).toString())
        assertEquals(null, prices.problem(now))
        db.foodQueries.upsertMeta("pricesFetchedAt", now.minus(Duration.ofDays(21)).toString())
        assertTrue(prices.problem(now)!!.contains("regular prices"))
        assertEquals(null, PriceScope(db, emptyList(), null, NevoFoods(FoodStore(db))).lookup.problem(now), "no lookup configured")
    }

    @Test
    fun apiRejectsMissingOrWrongToken() = testApplication {
        start()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/recipes").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/recipes") { bearerAuth("nope") }.status)
    }

    /**
     * Issue 479 removed the routes of the plan with days, the pantry, meal prep, registration and recipe generation: one of
     * each family answers 404, also to a login, as any route the server does not have. Registration's were public, so
     * they answer 404 without one as well.
     */
    @Test
    fun aRouteOfAFeatureThatWasRemovedIsNotThere() = testApplication {
        val http = start()
        val removed = listOf(
            http.get("/api/plans/2026-12-14"),
            http.get("/api/pantry"),
            http.get("/api/preps/spare/2026-12-15"),
            http.get("/api/registration"),
            http.post("/api/recipes/generate"),
        )
        assertEquals(List(removed.size) { HttpStatusCode.NotFound }, removed.map { it.status })
        assertEquals(HttpStatusCode.NotFound, client.post("/api/registration").status, "without a login")
    }

    /**
     * Issue 772 removed the routes of the log from before the diary and the two that set the rotation, which no app from
     * v0.1.16 on calls: each answers 404 to a login, also for an entry, a food and a recipe the account has, which stay as
     * they were.
     */
    @Test
    fun theOldLogsRoutesAndTheRotationsAreNotThere() = testApplication {
        val http = start()
        suspend fun send(method: HttpMethod, path: String, body: String? = null) = http.request(path) {
            this.method = method
            body?.let { contentType(ContentType.Application.Json); setBody(it) }
        }
        val date = "2026-11-17"
        val rice = send(HttpMethod.Post, "/api/ingredients", """{"name":"Rice"}""").body<Ingredient>().id
        val stew = send(HttpMethod.Post, "/api/recipes", """{"title":"Stew","servings":2,"ingredients":"200 | g | rice"}""").body<RecipeDetail>().summary.id
        val day = send(HttpMethod.Post, "/api/diary/typed", """{"date":"$date","time":"10:00","entry":{"description":"Apple","kcal":80.0}}""").body<DiaryDay>()
        val entry = day.groups.single().entries.single().id
        val typed = """{"date":"$date","description":"Pear","kcal":60.0,"proteinG":0.5}"""
        val food = """{"date":"$date","ingredientId":$rice,"amount":50.0,"unit":"g"}"""

        val removed = listOf(
            send(HttpMethod.Get, "/api/days/$date"),
            send(HttpMethod.Post, "/api/log", typed),
            send(HttpMethod.Post, "/api/log/foods", food),
            send(HttpMethod.Put, "/api/log/$entry", typed),
            send(HttpMethod.Put, "/api/log/$entry/food", food),
            send(HttpMethod.Delete, "/api/log/$entry"),
            send(HttpMethod.Put, "/api/recipes/rotation", """{"ids":[$stew],"inRotation":false}"""),
            send(HttpMethod.Put, "/api/recipes/$stew/rotation", """{"inRotation":false}"""),
        )
        assertEquals(List(8) { HttpStatusCode.NotFound }, removed.map { it.status })
        assertEquals(day, send(HttpMethod.Get, "/api/diary/$date").body<DiaryDay>(), "the day as it was")
        assertTrue(send(HttpMethod.Get, "/api/recipes/$stew").body<RecipeDetail>().summary.inRotation, "the stew still in the rotation")
    }

    @Test
    fun syncImportsRecipesAndServesThem() = testApplication {
        val repo = cookingRepo(
            "rice-bowls/gyudon.md" to gyudon,
            "rice-bowls/_index.md" to "{{<toc-tree>}}",
            "sauces/salsa.md" to "---\ntitle: Salsa\n---\nBlend it.",
        )
        val http = start(repo)
        assertEquals(null, http.get("/api/sync/cooking").body<CookingSyncStatus>().syncedAt)

        val sync = http.post("/api/sync/cooking").body<SyncResult>()
        assertEquals(SyncResult(added = 2, updated = 0, unchanged = 0, removed = 0, problems = emptyMap()), sync)
        val status = http.get("/api/sync/cooking").body<CookingSyncStatus>()
        assertTrue(status.syncedAt != null, "the sync is recorded")
        assertEquals(null, status.error)
        assertEquals(null, status.everyHours, "a local checkout is not synced on a schedule")

        // In the bank, until the account adds them.
        assertEquals(emptyList(), http.get("/api/recipes").body<List<RecipeSummary>>())
        val list = http.get("/api/recipes/bank").body<List<RecipeSummary>>()
        assertEquals(listOf("Gyudon", "Salsa"), list.map { it.title })
        assertTrue(list.none { it.added || it.inRotation })
        val (gyudonSummary, salsa) = list
        assertTrue(gyudonSummary.plannable)
        assertEquals(RecipeKind.MEAL, gyudonSummary.kind)
        assertEquals(listOf("Beef", "Japanese"), gyudonSummary.tags)
        assertFalse(salsa.plannable, "no ingredients block")
        assertEquals(RecipeKind.COMPONENT, salsa.kind)

        val detail = http.get("/api/recipes/${gyudonSummary.id}").body<RecipeDetail>()
        assertEquals(listOf("beef", "large"), detail.ingredients.map { it.line.item })
        assertEquals(400.0, detail.ingredients[0].line.baseAmount)
        assertTrue(detail.instructions.startsWith("Steps:"))
    }

    @Test
    fun resyncUpdatesChangedFilesAndRemovesMissingOnes() = testApplication {
        val repo = cookingRepo("rice-bowls/gyudon.md" to gyudon, "sauces/salsa.md" to "Blend it.")
        val http = start(repo)
        http.post("/api/sync/cooking")
        val idBefore = http.get("/api/recipes/bank").body<List<RecipeSummary>>().first { it.title == "Gyudon" }.id

        assertEquals(2, http.post("/api/sync/cooking").body<SyncResult>().unchanged)

        File(repo, "content/rice-bowls/gyudon.md").writeText(gyudon.replace("400 | g | beef", "500 | g | beef"))
        File(repo, "content/sauces/salsa.md").delete()
        val sync = http.post("/api/sync/cooking").body<SyncResult>()
        assertEquals(SyncResult(added = 0, updated = 1, unchanged = 0, removed = 1, problems = emptyMap()), sync)

        // A bank recipe whose file is gone is gone from the bank.
        val list = http.get("/api/recipes/bank").body<List<RecipeSummary>>()
        assertEquals(listOf("Gyudon"), list.map { it.title })
        assertEquals(idBefore, list.single().id, "a changed file keeps its recipe id")
        val detail = http.get("/api/recipes/$idBefore").body<RecipeDetail>()
        assertEquals(listOf(500.0, 1.0), detail.ingredients.map { it.line.amount })
    }

    @Test
    fun syncWithoutCheckoutIsUnavailableAndUnknownRecipeIs404() = testApplication {
        val http = start(cookingRepo = null)
        assertEquals(HttpStatusCode.ServiceUnavailable, http.post("/api/sync/cooking").status)
        assertEquals(HttpStatusCode.NotFound, http.get("/api/recipes/999").status)
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/recipes/abc").status)
    }

    @Test
    fun badInputIsAnswered400WithItsMessageAndLoggedAsAWarning() = testApplication {
        val http = start(cookingRepo = null)
        val log = LoggerFactory.getLogger("io.ktor.test") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        log.addAppender(appender)
        try {
            val answer = http.get("/api/recipes/abc")
            assertEquals(HttpStatusCode.BadRequest, answer.status)
            assertEquals("""{"error":"Recipe id must be a number"}""", answer.bodyAsText())
            val warning = appender.list.single { it.level == Level.WARN }.formattedMessage
            assertTrue("/api/recipes/abc" in warning && "Recipe id must be a number" in warning, warning)
        } finally {
            log.detachAppender(appender)
        }
    }

    /** Issue 263: an app that leaves a screen while it loads cancels the call; that is no server error. */
    @Test
    fun aCancelledCallIsNotLoggedAsAFailedRequest() = testApplication {
        // Unhandled exceptions are answered and logged by the engine, as Netty's does, rather than thrown into the test.
        environment { config = MapApplicationConfig("ktor.test.throwOnException" to "false") }
        install(ServerContentNegotiation) { json() }
        install(StatusPages) { errorMapping() }
        routing {
            get("/cancelled") { throw CancellationException("Response was cancelled") }
            get("/broken") { error("a bug") }
        }
        val log = LoggerFactory.getLogger("io.ktor.test") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        log.addAppender(appender)
        try {
            client.get("/cancelled")
            assertEquals(emptyList(), appender.list.filter { it.level == Level.ERROR }.map { it.formattedMessage })
            // A real failure still is one.
            assertEquals(HttpStatusCode.InternalServerError, client.get("/broken").status)
            assertTrue(appender.list.single { it.level == Level.ERROR }.formattedMessage.contains("/broken"))
        } finally {
            log.detachAppender(appender)
        }
    }

    private val nevoSample = listOf(
        "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
        "NEVO-Online 2025 9.0|Vlees en gevogelte|Meat and poultry|1634|Kipfilet rauw|Chicken fillet raw||per 100g|109|23,3|1,8|0,5|0|0|0|52",
        "NEVO-Online 2025 9.0|Vlees en gevogelte|Meat and poultry|2341|Kipfilet gepaneerd rauw|Chicken fillet breaded raw||per 100g|131|21,5|2,3|0,6|5,6|0,4|0,6|",
        "NEVO-Online 2025 9.0|Melk en melkproducten|Milk and milk products|279|Melk halfvolle|Milk semi-skimmed||per 100ml|47|3,5|1,5|1|4,7|4,7|0|43",
        "NEVO-Online 2025 9.0|Melk en melkproducten|Milk and milk products|305|Kwark magere|Quark low fat|Magere kwark|per 100g|51|8,4|0|0|3,8|3,8|0|40",
        "NEVO-Online 2025 9.0|Vlees en gevogelte|Meat and poultry|1402|Runderentrecote rauw|Beef prime rib raw||per 100g|150|20,0|8,0|3,5|0|0|0|50",
        "NEVO-Online 2025 9.0|Melk en melkproducten|Milk and milk products|1999|Crème fraîche|Cream fraiche||per 100g|300|2,0|30,0|20,0|3|3|0|30",
    ).joinToString("\r\n")

    private fun nevoFile(): File = kotlin.io.path.createTempFile("nevo", ".csv").toFile().apply { writeText(nevoSample) }

    @Test
    fun nevoIsImportedOnFirstStartAndSearchable() = testApplication {
        val http = start(nevoFile = nevoFile())

        val dataset = http.get("/api/foods/dataset").body<FoodDataset>()
        assertEquals(FoodDataset(6, "NEVO-online version 2025/9.0, RIVM, Bilthoven"), dataset)

        val chicken = http.get("/api/foods?q=chicken fillet").body<List<Food>>()
        assertEquals(listOf(1634, 2341), chicken.map { it.nevoCode }, "shorter name ranks first")
        assertEquals(23.3, chicken[0].per100.proteinG)
        assertEquals(109.0, chicken[0].per100.kcal)
        assertEquals(null, chicken[1].per100.sodiumMg, "an empty cell is unknown, not zero")

        assertEquals(FoodBasis.PER_100_G, chicken[0].basis)
        assertEquals(FoodBasis.PER_100_ML, http.get("/api/foods?q=milk").body<List<Food>>().single().basis)

        assertEquals(listOf(305), http.get("/api/foods?q=KWARK").body<List<Food>>().map { it.nevoCode })
        assertEquals(listOf(305), http.get("/api/foods?q=magere kwark").body<List<Food>>().map { it.nevoCode })
        assertEquals(emptyList(), http.get("/api/foods?q=tofu").body<List<Food>>())
        assertEquals(HttpStatusCode.BadRequest, http.get("/api/foods").status)
    }

    @Test
    fun foodSearchTakesNoNoticeOfAccents() = testApplication {
        val http = start(nevoFile = nevoFile())
        suspend fun codes(q: String) = http.get("/api/foods") { parameter("q", q) }.body<List<Food>>().map { it.nevoCode }

        assertEquals(listOf(1402), codes("entrecote"))
        assertEquals(codes("entrecote"), codes("entrecôte"), "an accent typed that the name lacks")
        assertEquals(listOf(1402), codes("prime rib"), "found by its English name")
        assertEquals(listOf(1999), codes("creme fraiche"), "no accents typed for a name that has them")
        assertEquals(listOf(1999), codes("CRÈME fraîche"))
    }

    @Test
    fun foodImportWithoutFileIsUnavailable() = testApplication {
        val http = start()
        assertEquals(FoodDataset(0, null), http.get("/api/foods/dataset").body<FoodDataset>())
        assertEquals(HttpStatusCode.ServiceUnavailable, http.post("/api/foods/import").status)
    }
}
