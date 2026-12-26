package dev.tobins.mealplanner.app

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Me
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.OfferExclusion
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShopsSetting
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.SyncResult
import dev.tobins.mealplanner.api.TargetBasis
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.WeightEntry
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.app.accounts.profileJson
import dev.tobins.mealplanner.app.tracking.diaryUsual
import dev.tobins.mealplanner.app.tracking.diaryWeekRoute
import dev.tobins.mealplanner.app.tracking.logUsual
import dev.tobins.mealplanner.app.tracking.sampleWeek
import dev.tobins.mealplanner.app.ingredients.changeIngredient
import dev.tobins.mealplanner.app.ingredients.comparison
import dev.tobins.mealplanner.app.ingredients.judge
import dev.tobins.mealplanner.app.ingredients.createIngredient
import dev.tobins.mealplanner.app.ingredients.foodsMatching
import dev.tobins.mealplanner.app.ingredients.linkText
import dev.tobins.mealplanner.app.ingredients.unlinkText
import dev.tobins.mealplanner.app.ingredients.ingredients
import dev.tobins.mealplanner.app.ingredients.nevo
import dev.tobins.mealplanner.app.ingredients.productLookup
import dev.tobins.mealplanner.app.ingredients.productScan
import dev.tobins.mealplanner.app.ingredients.productSearch
import dev.tobins.mealplanner.app.prices.changeExclusions
import dev.tobins.mealplanner.app.prices.offerList
import dev.tobins.mealplanner.app.recipes.bank
import dev.tobins.mealplanner.app.recipes.changeRecipes
import dev.tobins.mealplanner.app.recipes.detailJson
import dev.tobins.mealplanner.app.recipes.picksRoute
import dev.tobins.mealplanner.app.recipes.mine
import dev.tobins.mealplanner.app.recipes.recipesJson
import dev.tobins.mealplanner.app.recipes.summary
import dev.tobins.mealplanner.app.shopping.shoppingRoute
import dev.tobins.mealplanner.app.tracking.changeWeights
import dev.tobins.mealplanner.app.tracking.diaryDay
import dev.tobins.mealplanner.app.tracking.diaryChangeRoute
import dev.tobins.mealplanner.app.tracking.diaryFoods
import dev.tobins.mealplanner.app.tracking.logFoodCatalogue
import dev.tobins.mealplanner.app.tracking.logFoodRoute
import dev.tobins.mealplanner.app.tracking.startingCombos
import dev.tobins.mealplanner.app.tracking.diaryEntryRoute
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.plusDays
import dev.tobins.mealplanner.nutrition.Salt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A server on localhost that answers the calls of the screens with fixed sample data, so
 * the pictures of the screenshot tests never change on their own. The week is the one of
 * [TODAY]; [emptyWeek] leaves it without picks, and [emptyRecipes] leaves the account without
 * recipes, for the empty states.
 *
 * The server's threads change what it holds ([changes], [requests], [rows], ...) while a test reads it on its own
 * thread, polling it in `compose.waitUntil` or asserting on it. So every list here is a [CopyOnWriteArrayList] and
 * every map changed in place a `ConcurrentHashMap`: a read that walks one (`filter`, `any`, `in`, `toList`) walks it
 * as it was when the read began, and never throws because a call is recorded meanwhile. What is replaced whole
 * ([weights]) is a read-only value in a `@Volatile` var. A `Collections.synchronizedList` is not
 * enough: it locks each single call but not a walk, and a test that forgot to lock it failed now and then (issue 405).
 * Elements are taken out with `removeIf`, one step for the list, not Kotlin's `removeAll { }`, which moves them one
 * at a time and lets a read see the steps in between.
 */
class FakeBackend(
    internal val emptyWeek: Boolean = false,
    internal val emptyRecipes: Boolean = false,
    /** A server from before the recipe bank: no bank route, and recipes without the flags of mine and the rotation. */
    internal val olderServer: Boolean = false,
    /**
     * Writing recipes (issue 342): a catalogue whose ingredients have NEVO foods, foods to search that the account does not
     * have yet, links of Dutch texts, and the chicken thighs as a recipe taken from the cooking site with groups. Recipes
     * saved and lines looked up are read as the server reads them, with the shared code it uses.
     */
    internal val writing: Boolean = false,
    /**
     * The diary of three groups (issue 466): on today and the two days before, breakfast at 07:30, lunch at 12:30 and a snack
     * at 15:30, with carbs and fat targets; without it every day of the diary is empty. Changes to an entry are kept.
     */
    internal val diary: Boolean = false,
    /** The log-food screen's lists (issue 468): the foods of the design in the catalogue, six recent foods, three combos and three recipes. */
    internal val logFood: Boolean = false,
) : AutoCloseable {
    /** Every call that changed something, as `PUT /api/recipes/7/rating {"rating":4}`, for a test to read. */
    val changes: MutableList<String> = CopyOnWriteArrayList()

    /** The texts linked to an ingredient by `PUT /api/mappings`, over the fixed links of [links]. */
    internal val linkedTexts: MutableMap<String, Long> = java.util.concurrent.ConcurrentHashMap()

    /** What the shopping list of the picks has since the server started (issue 476): the rows ticked (the chicken's is), the own items and the suggestions put on the list. */
    internal val shoppingChecked: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply { add("i1") }
    internal val ownItems: MutableList<ShoppingRow> = CopyOnWriteArrayList()
    internal val stockedUp: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    /**
     * Whether the picks need pinches too, which are probably at home (issue 782): sugar, soy sauce, black pepper and a seasoning.
     * With [onlyPinches] they need nothing else. [toBuy] has the ones put on the list, by ingredient id.
     */
    internal var pinches = false
    internal var onlyPinches = false

    /** The picks need what nobody asks for in grams (issue 793) instead: a tin, a drink, cloves and millilitres of milk. */
    internal var buyingWords = false

    /** The picks need more than was bought of most rows (issue 816) instead; [restBought] has the ones whose rest is ticked off. */
    internal var grownNeeds = false
    internal val restBought: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The rows un-ticked since the server started, for those that start ticked. */
    internal val shoppingUnticked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The picks need [unlinkedRow] too: a line linked to no food (issue 795), which is the food's once its text is linked. */
    internal var unlinkedLine = false
    internal val toBuy: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** The stores that are a stop (issue 786): a row on offer at another one is under "Any store" and names its offer there. */
    internal var stops: Set<dev.tobins.mealplanner.api.Store> = dev.tobins.mealplanner.api.Store.entries.toSet()

    /** Whether the list says what its rows cost (issue 787); without, it is as from a server before that. */
    internal var prices = false

    /** What is set for foods for every week (issue 784), by ingredient id. */
    internal val shoppingAlways: MutableMap<Long, dev.tobins.mealplanner.api.ShoppingAlways> = ConcurrentHashMap()

    /** The products taken for the foods on the shopping list (issue 683), by ingredient id; a test may set them before the list loads. */
    internal val shoppingProducts: MutableMap<Long, dev.tobins.mealplanner.api.ShoppingProduct> = ConcurrentHashMap()

    /** Every call the server got, as `GET /api/recipes/bank`, for a test to tell that something was asked (or not). */
    val requests: MutableList<String> = CopyOnWriteArrayList()

    /**
     * The calls of [requests] once their answer is sent: what the server sends from then on is no longer in it, so a test
     * can change the data after an answer and know that only a later call can tell. The app may not have read it yet.
     */
    val answered: MutableList<String> = CopyOnWriteArrayList()

    /**
     * While set, every change of a recipe waits for it to open (a minute at most) before it is read and
     * answered, and every request after it waits behind it: the server handles one request at a time, so this is a server
     * that stopped (SIGSTOP), as the emulator checks do it. A wait longer than the client's own time-out makes the app give
     * up on the change while the server still makes it once it goes on.
     */
    @Volatile
    var changesHeld: java.util.concurrent.CountDownLatch? = null

    /**
     * While set, a recipe asked for (`GET /api/recipes/{id}`) is read at once but its answer is sent only once it opens, on a
     * thread of its own: an answer held up on its way back while the calls after it are answered (issue 439).
     */
    @Volatile
    var recipeAnswer: java.util.concurrent.CountDownLatch? = null

    /**
     * While set, the recipe bank (`GET /api/recipes/bank`) is read at once but its answer is sent only once it opens, on a
     * thread of its own: the Recipes tab gets its list first and the bank's answer later (issue 496).
     */
    @Volatile
    var bankAnswer: java.util.concurrent.CountDownLatch? = null

    /**
     * While set, AH's part of the comparison (`GET /api/products/compare?stores=AH`) is read at once but its answer is sent only
     * once it opens, on a thread of its own: Jumbo answers first, as a new word costs AH ten to fifteen seconds (issue 680).
     */
    @Volatile
    var ahComparisonAnswer: java.util.concurrent.CountDownLatch? = null

    /** The account's verdicts on the compared products (issue 681), by product key (`AH:441215`); a test may set them before the screen loads. */
    internal val productVerdicts = java.util.concurrent.ConcurrentHashMap<String, dev.tobins.mealplanner.api.ProductVerdict>()

    internal val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val frozen = changesHeld
            val path = exchange.requestURI.path
            // Waits on the server's only thread, so that the requests after it wait too.
            if (frozen != null && exchange.requestMethod != "GET" && path.startsWith("/api/recipes/")) {
                frozen.await(1, java.util.concurrent.TimeUnit.MINUTES)
            }
            val recipe = recipeAnswer?.takeIf { exchange.requestMethod == "GET" && path.matches(Regex("/api/recipes/\\d+")) }
            val bank = bankAnswer?.takeIf { exchange.requestMethod == "GET" && path == "/api/recipes/bank" }
            val ah = ahComparisonAnswer?.takeIf { path == "/api/products/compare" && queryOf(exchange.requestURI.rawQuery)["stores"] == "AH" }
            exchange.respond(heldUntil = recipe ?: bank ?: ah)
        }
        start()
    }

    internal val json = Json { encodeDefaults = true }

    val settings = ServerSettings("http://127.0.0.1:${server.address.port}")

    override fun close() = server.stop(0)

    /** Answers the call; with [heldUntil], what it answers is read now and sent once that opens, on a thread of its own. */
    private fun HttpExchange.respond(heldUntil: java.util.concurrent.CountDownLatch? = null) {
        // A session the server no longer accepts, as after its access token ran out.
        if (requestHeaders.getFirst("Authorization") == "Bearer $REFUSED_TOKEN") {
            sendResponseHeaders(401, -1)
            close()
            return
        }
        // A login the server refuses on every request, as one with MEALPLANNER_OIDC_GROUP answers an account outside it.
        val outside = when (requestHeaders.getFirst("Authorization")) {
            "Bearer $NOT_IN_GROUP_TOKEN" -> """{"error":"This account may not use the meal planner yet. Ask the person who runs this server.","reason":"not_in_group"}"""
            else -> null
        }
        if (outside != null) {
            val bytes = outside.toByteArray()
            responseHeaders.add("Content-Type", "application/json")
            sendResponseHeaders(403, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
            return
        }
        val sent = requestBody.readBytes().decodeToString()
        requests += "$requestMethod ${requestURI.path}"
        var status = 200
        val body = try {
            route(requestMethod, requestURI.path, sent, queryOf(requestURI.rawQuery))
        } catch (e: Refusal) {
            status = e.status
            val reason = e.reason?.let { ""","reason":${json.encodeToString(it)}""" } ?: ""
            """{"error":${json.encodeToString(e.message)}$reason}"""
        } catch (e: Exception) {
            null
        }
        if (heldUntil == null) {
            send(status, body)
        } else {
            thread { heldUntil.await(10, java.util.concurrent.TimeUnit.SECONDS); send(status, body) }
        }
    }

    /** Sends [body] with [status], or 404 for none, and notes the call as [answered]. */
    private fun HttpExchange.send(status: Int, body: String?) {
        if (body == null) {
            sendResponseHeaders(404, -1)
        } else {
            val bytes = body.toByteArray()
            responseHeaders.add("Content-Type", "application/json")
            sendResponseHeaders(status, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
        }
        close()
        answered += "$requestMethod ${requestURI.path}"
    }

    /** What the server answers with an error and its sentence, as `{"error": "..."}`, with the [reason] when there is one. */
    internal class Refusal(val status: Int, message: String, val reason: String? = null) : Exception(message)

    /** The parameters of a query string, `count=6&seen=1%2C2`, decoded. */
    internal fun queryOf(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { '=' in it }
        .associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    internal fun route(method: String, path: String, sent: String, query: Map<String, String> = emptyMap()): String? {
        val parts = path.trim('/').split('/')
        // The log-food screen asks for the same ranked recipes as the Recipes tab: its own answer goes first, when it is the screen shown.
        if (logFood) logFoodRoute(method, path, sent)?.let { return it }
        picksRoute(method, parts, query, sent)?.let { return it }
        if (parts.getOrNull(1) == "recipes" && method != "GET") return changeRecipes(method, parts, sent)
        if (parts.getOrNull(1) == "shopping") return shoppingRoute(method, parts, sent)
        diaryChangeRoute(method, parts, sent)?.let { return it }
        if (parts.getOrNull(1) == "diary" && parts.getOrNull(2) == "entries") return diaryEntryRoute(method, path, parts, sent)
        if (parts.getOrNull(1) == "diary" && parts.getOrNull(2) == "usual") {
            return if (method == "POST") logUsual(sent) else json.encodeToString(diaryUsual(query.getValue("time")))
        }
        // The account's own food of a barcode (issue 523), from [barcodes]; none for any other.
        if (parts.getOrNull(1) == "diary" && parts.getOrNull(2) == "barcode") {
            return json.encodeToString(barcodes[parts[3]] ?: dev.tobins.mealplanner.api.ScannedFood())
        }
        if (parts.getOrNull(1) == "diary" && parts.getOrNull(2) == "week") return diaryWeekRoute(parts[3])
        return when {
            path == "/api/me" -> json.encodeToString(Me("anna", "Anna"))
            path == "/api/foods/used-lately" -> json.encodeToString(usedLately)
            path == "/api/foods/dataset" -> json.encodeToString(FoodDataset(2328, "NEVO online version 2025/9.0, RIVM, Bilthoven"))
            path == "/api/recipes" -> recipesJson(if (emptyRecipes) emptyList() else mine())
            // A server from before the bank reads `bank` as a recipe id.
            path == "/api/recipes/bank" -> if (olderServer) throw Refusal(400, "Recipe id must be a number") else recipesJson(bank())
            parts.size == 3 && parts[1] == "recipes" -> detailJson(parts[2].toLong())
            path == "/api/profile" -> profileJson(method, sent)
            // A sync that found three new recipes (in the bank on a server that has one) and changed one.
            method == "PUT" && path == "/api/sync/cooking/repo" -> json.encodeToString(
                CookingSyncStatus(
                    "2026-11-18T10:00:00Z", "d4e5f6a", null, 12, repoUrl = "https://example.com/mine.git",
                    serverSite = true, serverRepoUrl = "https://example.com/cooking.git",
                ),
            )
            method == "POST" && path == "/api/sync/cooking" -> json.encodeToString(SyncResult(added = 3, updated = 1, unchanged = 6, removed = 0, problems = emptyMap()))
            // The account reads the server's cooking site.
            path == "/api/sync/cooking" -> json.encodeToString(
                CookingSyncStatus(
                    "2026-11-17T20:00:00Z", "a1b2c3d", null, 6, repoUrl = "https://example.com/cooking.git",
                    shared = true, serverSite = true, serverRepoUrl = "https://example.com/cooking.git",
                ),
            )
            parts.size == 3 && parts[1] == "diary" -> json.encodeToString(diaryDay(parts[2]))
            path == "/api/offers/exclusions" -> changeExclusions(method, sent, query)
            (method == "PUT" || method == "DELETE") && path.startsWith("/api/weights/") -> changeWeights(method, path.substringAfterLast('/'), sent)
            path == "/api/weights" -> json.encodeToString(weights)
            method == "POST" && path == "/api/ingredients" -> json.encodeToString(createIngredient(sent))
            method == "PUT" && path == "/api/mappings" -> json.encodeToString(linkText(sent))
            method == "DELETE" && path == "/api/mappings" -> unlinkText(query.getValue("text"))
            method == "PUT" && parts.size == 3 && parts[1] == "ingredients" -> json.encodeToString(changeIngredient(parts[2].toLong(), sent))
            path == "/api/ingredients" -> json.encodeToString(
                (if (writing || unlinkedLine) catalogue else ingredients).let { own -> own + (if (diary) diaryFoods.filter { food -> own.none { it.id == food.id } } else emptyList()) },
            )
            path == "/api/foods" -> json.encodeToString(foodsMatching(query.getValue("q")))
            path == "/api/products/search" -> json.encodeToString(productSearch(query.getValue("q")))
            path == "/api/products/compare" -> json.encodeToString(comparison(query))
            path == "/api/products/scan" -> json.encodeToString(productScan(query))
            parts.getOrNull(1) == "products" && parts.getOrNull(4) == "verdict" -> judge(method, parts[2], parts[3], sent)
            parts.getOrNull(1) == "products" && parts.size == 4 -> json.encodeToString(productLookup(parts[2], parts[3]))
            // Never chosen: every store, as for an account that never opened the per-store list.
            path == "/api/shops" -> json.encodeToString(ShopsSetting())
            else -> null
        }
    }

    internal val targets = DailyTargets(2100, 130, 30)

    /** The profile the server holds; null for an account that has not saved one. A test may set it before the screen loads. */
    @Volatile
    var profile: Profile? = null

    /**
     * With [writing], the catalogue a recipe is written from (issue 342): each ingredient with its NEVO food, a weight per
     * piece where one is counted in pieces, the oil's density; salt left out of the nutrition. Ingredients made from a
     * food picked in the editor are added.
     */
    internal val catalogue: MutableList<Ingredient> = CopyOnWriteArrayList(
        listOf(
            Ingredient(1, "Chicken thigh fillet", nevo(1, "Chicken thigh fillet raw", "Kipdijfilet rauw", 180.0, 18.0), 110.0, null, null, null, false),
            Ingredient(3, "Greek yoghurt", nevo(3, "Yoghurt Greek", "Yoghurt Grieks", 120.0, 4.5), null, null, null, null, false),
            Ingredient(5, "Olive oil", nevo(5, "Olive oil", "Olijfolie", 884.0, 0.0), null, 0.91, null, null, isStaple = true),
            Ingredient(7, "Salt", null, null, null, null, null, isStaple = true, negligible = true),
            Ingredient(8, "Spinach", nevo(8, "Spinach raw", "Spinazie rauw", 23.0, 2.9), null, null, null, null, false),
            Ingredient(10, "Coconut milk", nevo(10, "Coconut milk", "Kokosmelk", 197.0, 1.8, FoodBasis.PER_100_ML), null, null, null, null, false),
            Ingredient(11, "Lemon", nevo(11, "Lemon", "Citroen", 29.0, 1.1), 100.0, null, null, null, false),
            Ingredient(12, "Egg", nevo(12, "Egg chicken raw", "Kippenei rauw", 143.0, 12.6), 60.0, null, null, null, false),
        ),
    )

    /** Whether the list of all offers (`GET /api/offers/ranked`) fails, as on a server that does not have the route yet. */
    @Volatile
    internal var rankedOffersDown: Boolean = false

    /**
     * The foods the account used lately (`GET /api/foods/used-lately`, issue 639): while [writing], the chicken, the coconut
     * milk, the spinach and the lemon, as the design lists them; a test may set its own.
     */
    @Volatile
    internal var usedLately: List<dev.tobins.mealplanner.api.UsedFood> =
        if (writing) listOf(1L, 10L, 8L, 11L).map { id -> dev.tobins.mealplanner.api.UsedFood(id, catalogue.single { it.id == id }.name) } else emptyList()

    /** What the account usually eats around the hour `GET /api/diary/usual` is asked for (issue 522); none unless a test says. */
    @Volatile
    internal var usual: List<dev.tobins.mealplanner.api.UsualFood> = emptyList()

    /** The protein bar of the diary's snack: the values of its label and a portion "bar" of 45 g. */
    internal val proteinBar = Ingredient(
        40, "Protein bar chocolate", null, null, null, null, null, false,
        label = LabelNutrition(FoodBasis.PER_100_G, Nutrition(380.0, 31.0, 14.0, 6.5, 32.0, 3.2, 6.0, Salt.sodiumMg(0.48))),
        portions = listOf(Portion("bar", grams = 45.0)),
    )

    /**
     * The account's own foods by barcode, for the scanner (issue 523): the diary's protein bar, logged 6 times, last as one
     * bar. A test may add its own.
     */
    internal val barcodes: MutableMap<String, dev.tobins.mealplanner.api.ScannedFood> = java.util.concurrent.ConcurrentHashMap(
        mapOf(SCANNED_BAR to dev.tobins.mealplanner.api.ScannedFood(proteinBar, timesLogged = 6, lastAmount = 1.0, lastUnit = "bar")),
    )

    init {
        if (logFood) catalogue += logFoodCatalogue()
        // The protein bar of the diary's snack is the account's own food, which its entry offers to edit (issue 501).
        if (diary && writing) catalogue += proteinBar
    }

    /** The account's combos (issue 468); one made on the log-food screen stays. */
    internal val combos: MutableList<Combo> = CopyOnWriteArrayList(startingCombos())

    /** What each removal of the diary took, by the key it answered, until "Undo" brings it back (issue 524). */
    internal val removedForUndo: MutableMap<String, List<DiaryEntry>> = java.util.concurrent.ConcurrentHashMap()

    /** Every day of the diary, by date, once it is asked for; see [diaryEntriesOf]. */
    internal val diaryEntries: MutableMap<String, List<DiaryEntry>> = java.util.concurrent.ConcurrentHashMap()

    /** The name of the group at a time of a day, as `2026-11-18 15:30`, for what was logged from a combo or a recipe (issue 468). */
    internal val groupNames: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

    /** The id the next entry logged gets: above every fixture's. */
    internal val nextLogId = java.util.concurrent.atomic.AtomicLong(1_000_000)

    /** NEVO's foods as `/api/foods` searches them: those of the catalogue, and four the account does not have. */
    internal val foods = catalogue.mapNotNull { it.food } + listOf(
        nevo(500, "Rice white raw", "Rijst wit rauw", 350.0, 7.0),
        nevo(501, "Lentils red raw", "Linzen rood rauw", 336.0, 24.0),
        nevo(502, "Coriander fresh", "Koriander vers", 23.0, 2.1),
        nevo(503, "Chickpeas canned", "Kikkererwten uit blik", 120.0, 7.0),
    )

    /** While false, the product lookup (issue 354) answers as the server does when AH does not answer. */
    @Volatile
    var productSourceAnswers: Boolean = true

    /**
     * Every recipe the account has: the first seven are mine, the rest wait in the bank. Of mine, the tuna salad
     * and the shakshuka are out of the rotation (the shakshuka's file has left the cooking site), the lentil soup
     * is in it with a ingredient not linked yet, and the peanut sauce is a sauce, not a meal.
     */
    internal val rows = CopyOnWriteArrayList(
        listOf(
            // Two recipes have a photo, like the real ones where a few do; the others show how the screens look without.
            summary(1, "Overnight oats with blueberries", "Breakfast", 460.0, 24.0, 4, listOf("quick", "vegetarian"), photo = true),
            summary(2, "Chickpea salad with feta and roasted peppers", "Lunch", 640.0, 42.0, 5, listOf("vegetarian")),
            summary(3, "Tuna pasta salad", "Lunch", 610.0, 38.0, null, inRotation = false),
            summary(4, "Slow-cooked chicken thighs with coconut, lemon and spinach", "Dinner", 810.0, 55.0, 5, listOf("meal prep", "gluten free"), photo = true, minutes = 45),
            summary(5, "Lentil soup", "Dinner", 520.0, 31.0, 3, uncounted = listOf("red lentils")),
            summary(6, "Shakshuka", "Dinner", 560.0, 29.0, 4, listOf("vegetarian", "eggs"), inRotation = false, removedFromSite = true),
            summary(7, "Peanut sauce", "", 180.0, 6.0, null, source = RecipeSource.MANUAL, kind = RecipeKind.COMPONENT),
            summary(8, "Miso aubergine with sesame rice", "Dinner", 590.0, 18.0, null, listOf("vegan"), added = false, inRotation = false),
            summary(9, "Greek yoghurt pancakes", "Breakfast", 430.0, 28.0, null, listOf("quick", "vegetarian"), photo = true, added = false, inRotation = false),
            summary(10, "Harissa chickpea stew", "Dinner", 540.0, 22.0, null, listOf("vegan", "spicy"), added = false, inRotation = false, uncounted = listOf("harissa", "preserved lemon")),
            summary(11, "Soba noodle salad", "Lunch", 480.0, 20.0, null, listOf("vegan"), added = false, inRotation = false),
            summary(12, "Banana oat cookies", "Snack", 210.0, 5.0, null, listOf("vegan"), added = false, inRotation = false),
        ),
    )

    /** The recipes saved by the editor while [writing], by id. */
    internal val saved = java.util.concurrent.ConcurrentHashMap<Long, RecipeDetail>()

    /** The recipes deleted from their page (`POST /api/recipes/{id}/delete`), as they were, which "Undo" brings back. */
    internal val deleted = java.util.concurrent.ConcurrentHashMap<Long, RecipeSummary>()

    /** The recipes picked for any week (issue 472), each with its servings, in the order picked; the servings eaten of a pick by recipe id. */
    internal val pickedRecipes: MutableList<Pair<Long, Int>> = CopyOnWriteArrayList()
    internal val eatenOfPick = java.util.concurrent.ConcurrentHashMap<Long, Int>()

    /** The rankings asked for, as `SAVING AH,LIDL`: the order and the stores of each call. */
    internal val rankingsAsked: MutableList<String> = CopyOnWriteArrayList()

    /** The servings of recipes logged in the diary, which count towards the day. */
    internal val servingsLogged: MutableList<dev.tobins.mealplanner.api.RecipeServing> = CopyOnWriteArrayList()

    /**
     * The account's "Not this ingredient" list (issue 316), the newest first: at first the two [madeBefore], for the list in
     * Settings. Like the server it answers each change with the list; unlike it, the offers and the shopping list stay as they
     * are, so what a screen shows of a change is the app's own doing.
     */
    val exclusions: MutableList<OfferExclusion> = CopyOnWriteArrayList(madeBefore)

    /** The names of the ingredients an exclusion can be of: those of the offers and of the two made before. */
    internal val excludable by lazy {
        (offerList.mapNotNull { offer -> offer.ingredientId?.let { it to offer.ingredientName.orEmpty() } } + madeBefore.map { it.ingredientId to it.ingredientName }).toMap()
    }

    /** The weight log the server holds; a test may set it before the screen loads. */
    @Volatile
    var weights = WeightLog(
        entries = (0..9).map { WeightEntry(plusDays("2026-11-09", it), 82.4 - it * 0.08 + (it % 3) * 0.15, 82.4 - it * 0.09) },
        actualKgPerWeek = 0.2,
        suggestion = TargetSuggestion(2100, 1850, 0.2, 0.5, fittingKcal = 1750),
        lossKgPerWeek = 0.2,
        basis = TargetBasis(fullDays = 12, fullDaysNeeded = 10, fullDayKcal = 1240, weeks = 4, eatenKcal = 2084, lossKgPerWeek = 0.2, usedKcal = 2304, marginKcal = 160),
    )

    /** The days of the week the fake diary has entries on, from Monday: their totals; the days after them have none. */
    @Volatile
    var diaryWeekLogged: List<DiaryTotals> = sampleWeek

    companion object {
        /** The day all pictures are taken on: a Wednesday. */
        const val TODAY = "2026-11-18"

        /** The barcode of the diary's protein bar, which the account has (see [barcodes]). */
        const val SCANNED_BAR = "8710000123456"
        val WEEK_START = mondayOf(TODAY)

        /** Made-up barcodes of the product lookup ([productLookup]): AH has it without a table. */
        const val AH_WITHOUT_TABLE = "8720000000001"

        /** Open Food Facts has it, with values per portion only. */
        const val OFF_WITHOUT_VALUES = "4000000000006"

        /** Open Food Facts has its values, without saying per 100 g or per 100 ml. */
        const val OFF_WITHOUT_BASIS = "5000000000001"

        /** A barcode that no food of the account and no store knows, and that Open Food Facts was not asked about: the server has no contact for it. */
        const val OFF_NOT_SET_UP = "8712345678920"

        /** AH has it as a protein bar of 55 g, its fibre given in a form that cannot be read. */
        const val FIBRE_UNREAD = "8712345678906"

        /** Jumbo has it as its mini wraps, 8 in 232 g: a piece of 29 g (issue 755). */
        const val PACK_OF_PIECES = "8726900008244"

        /** An access token every call answers 401 to. */
        const val REFUSED_TOKEN = "refused-token"

        /** An access token of an account outside the server's group: every call answers 403 `not_in_group` to it. */
        const val NOT_IN_GROUP_TOKEN = "not-in-group-token"

        /** Two "Not this ingredient" made on another device before the screens open (issue 316), the newest first. */
        private val madeBefore = listOf(
            OfferExclusion(Store.JUMBO, "Hela curry", "hela curry", 10, "Curry powder", "2026-11-17T18:02:11Z"),
            OfferExclusion(Store.AH, "AH Excellent hertenbiefstuk", "ah excellent hertenbiefstuk", 11, "Beef steak", "2026-11-16T09:40:00Z"),
        )
    }
}
