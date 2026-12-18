package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.server.accounts.Account
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.Logins
import dev.tobins.mealplanner.server.accounts.NoLogin
import dev.tobins.mealplanner.server.accounts.OidcVerifier
import dev.tobins.mealplanner.server.accounts.ServerLoginStore
import dev.tobins.mealplanner.server.accounts.ServerLogins
import dev.tobins.mealplanner.server.accounts.serverLoginRoutes
import dev.tobins.mealplanner.server.accounts.TokenVerifier
import dev.tobins.mealplanner.server.accounts.requireMember
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.PriceScope
import dev.tobins.mealplanner.server.recipes.CookingSync
import dev.tobins.mealplanner.server.recipes.links.RecipeLinks
import dev.tobins.mealplanner.server.recipes.links.recipeLinkRoutes
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.principal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import dev.tobins.mealplanner.server.accounts.accountRoutes
import dev.tobins.mealplanner.server.ingredients.ingredientRoutes
import dev.tobins.mealplanner.server.prices.offerRoutes
import dev.tobins.mealplanner.server.ingredients.productRoutes
import dev.tobins.mealplanner.server.recipes.pickRoutes
import dev.tobins.mealplanner.server.recipes.DeletedRecipes
import dev.tobins.mealplanner.server.recipes.recipeRoutes
import dev.tobins.mealplanner.server.shopping.weekShoppingRoutes
import dev.tobins.mealplanner.server.tracking.RemovedEntries
import dev.tobins.mealplanner.server.tracking.notificationRoutes
import dev.tobins.mealplanner.server.tracking.trackingRoutes
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.minimumSize
import io.ktor.server.plugins.compression.excludeContentType
import io.ktor.http.ContentType
import io.ktor.server.routing.routing
import dev.tobins.mealplanner.server.prices.offers.AhApp
import dev.tobins.mealplanner.server.prices.offers.AhOfferSource
import dev.tobins.mealplanner.server.prices.offers.JumboOfferSource
import dev.tobins.mealplanner.server.prices.offers.LidlOfferSource
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import dev.tobins.mealplanner.server.prices.AhPriceSource
import dev.tobins.mealplanner.server.prices.PriceSource
import dev.tobins.mealplanner.server.ingredients.products.AhProducts
import dev.tobins.mealplanner.server.ingredients.products.BarcodeSource
import dev.tobins.mealplanner.server.ingredients.products.JumboProducts
import dev.tobins.mealplanner.server.ingredients.products.OpenFoodFacts
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.ProductFinder
import dev.tobins.mealplanner.server.ingredients.products.ProductScans
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.ingredients.products.ProductSource
import dev.tobins.mealplanner.server.ingredients.products.ProductsAhead
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.launch
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration.Companion.hours

/** Runtime settings, read from the environment in [ServerConfig.fromEnv]. */
data class ServerConfig(
    val port: Int,
    /** JDBC URL of the SQLite database. */
    val databaseUrl: String,
    /** Local checkout of the server's cooking site (see [CookingSync]); null when none. */
    val cookingRepo: File?,
    /** Git URL of the server's cooking site, cloned into [cookingRepo]. */
    val cookingRepoUrl: String? = null,
    /** Whether the server's cooking site is the bank of every account without a site of its own, or only the owner's. */
    val cookingRepoShared: Boolean = true,
    /** The least time between two fetches of the server's cooking site, which any account on it can ask for. */
    val cookingFetchInterval: Duration = CookingSync.FETCH_INTERVAL,
    /** The NEVO main csv to import nutrition data from; null leaves the food table as it is. */
    val nevoFile: File? = null,
    /** Fetch store offers in the background. Off unless set, so tests never reach the stores. */
    val fetchOffers: Boolean = false,
    /** The OpenID Connect issuer whose access tokens are accepted (Authelia), e.g. https://authelia.example.nl. */
    val oidcIssuer: String? = null,
    /** This app's client id at the issuer. */
    val oidcClientId: String = "mealplanner",
    /**
     * The group at the issuer whose members may use the server (`MEALPLANNER_OIDC_GROUP`, e.g. `mealplanner`); null:
     * every account the issuer knows, as before the setting. See [requireMember].
     */
    val oidcGroup: String? = null,
    /**
     * How long the server's own login of a device lasts since it was last used (`MEALPLANNER_LOGIN_DAYS`, issue 578): 90
     * days unless set. See [ServerLogins].
     */
    val loginLifetime: Duration = ServerLogins.LIFETIME,
    /**
     * How long the stores' products fetched for a word are answered without asking the store again
     * (`MEALPLANNER_PRODUCT_DAYS`, issue 678): 7 days unless set. See [ProductComparisons].
     */
    val productFreshFor: Duration = ProductComparisons.FRESH_FOR,
    /**
     * How long a product's nutrition values are kept and not fetched again (`MEALPLANNER_PRODUCT_VALUES_DAYS`, issue
     * 688): 90 days unless set. See [ProductComparisons].
     */
    val productValuesFreshFor: Duration = ProductComparisons.VALUES_FRESH_FOR,
    /**
     * Whether the products of the foods the accounts use are fetched ahead at night (`MEALPLANNER_FETCH_AHEAD`, issue 690):
     * on unless set off, and off here, so that a test never reaches a store. See [ProductsAhead].
     */
    val fetchAhead: Boolean = false,
    /** The hour (0 to 23) of the server's zone at which the night's fetch ahead starts (`MEALPLANNER_FETCH_AHEAD_HOUR`): 4 unless set. */
    val fetchAheadHour: Int = ProductsAhead.HOUR,
    /** The most words the night's fetch ahead fetches at each store (`MEALPLANNER_FETCH_AHEAD_WORDS`): 50 unless set. */
    val fetchAheadWords: Int = ProductsAhead.WORDS_PER_NIGHT,
    /** Username that takes over the data from before accounts; unset: the first account to log in. */
    val owner: String? = null,
    /** Where per-account files (cooking repo clones) go. */
    val dataDir: File = File(".runtime"),
    /**
     * Where web-sized copies of recipe pictures go, one folder per account. Belongs with the database:
     * the database says which copies exist, so it must survive (and be backed up) with it.
     */
    val imageDir: File = File(dataDir, "recipe-images"),
    /**
     * SHA-256 fingerprints of the Android app's signing certificates, published in
     * `/.well-known/assetlinks.json` so Android opens the app for the login redirect.
     */
    val androidCertificates: List<String> = emptyList(),
    /**
     * How Open Food Facts can reach whoever runs this server (`MEALPLANNER_OPENFOODFACTS_CONTACT`, an e-mail address or a
     * web page), sent in the `User-Agent` its terms ask for; null: it is never asked, and a barcode is looked up at AH only.
     */
    val openFoodFactsContact: String? = null,
    /**
     * Whether a link pasted in "Paste a recipe" is fetched and read (`MEALPLANNER_READ_LINKS`, issue 537): on unless set off,
     * and off here, so that a test never reaches a site; see [RecipeLinks].
     */
    val readLinks: Boolean = false,
) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            val databaseUrl = env["MEALPLANNER_DB_URL"] ?: "jdbc:sqlite:.runtime/mealplanner.db"
            // The database file's folder; null for an in-memory database.
            val databaseDir = databaseUrl.removePrefix("jdbc:sqlite:").takeIf { !it.startsWith(":") }?.let { File(it).absoluteFile.parentFile }
            val dataDir = env["MEALPLANNER_DATA_DIR"]?.takeIf { it.isNotBlank() }?.let(::File) ?: databaseDir ?: File(".runtime")
            return ServerConfig(
                port = env["PORT"]?.toInt() ?: 8080,
                databaseUrl = databaseUrl,
                cookingRepo = (env["COOKING_REPO_PATH"]?.takeIf { it.isNotBlank() }
                    ?: env["COOKING_REPO_URL"]?.takeIf { it.isNotBlank() }?.let { ".runtime/cooking" })?.let(::File),
                cookingRepoUrl = env["COOKING_REPO_URL"]?.takeIf { it.isNotBlank() },
                cookingRepoShared = env["COOKING_REPO_SHARED"]?.trim()?.lowercase() !in setOf("false", "off", "0"),
                cookingFetchInterval = env["COOKING_REPO_FETCH_INTERVAL_MINUTES"]?.takeIf { it.isNotBlank() }?.let(::minutes)
                    ?: CookingSync.FETCH_INTERVAL,
                nevoFile = env["NEVO_CSV_PATH"]?.takeIf { it.isNotBlank() }?.let(::File),
                fetchOffers = env["MEALPLANNER_FETCH_OFFERS"]?.lowercase() !in setOf("false", "off", "0"),
                oidcIssuer = env["MEALPLANNER_OIDC_ISSUER"]?.takeIf { it.isNotBlank() },
                oidcClientId = env["MEALPLANNER_OIDC_CLIENT_ID"]?.takeIf { it.isNotBlank() } ?: "mealplanner",
                oidcGroup = env["MEALPLANNER_OIDC_GROUP"]?.trim()?.takeIf { it.isNotEmpty() },
                loginLifetime = env["MEALPLANNER_LOGIN_DAYS"]?.takeIf { it.isNotBlank() }?.let(::days) ?: ServerLogins.LIFETIME,
                productFreshFor = env["MEALPLANNER_PRODUCT_DAYS"]?.takeIf { it.isNotBlank() }?.let(::days) ?: ProductComparisons.FRESH_FOR,
                productValuesFreshFor = env["MEALPLANNER_PRODUCT_VALUES_DAYS"]?.takeIf { it.isNotBlank() }?.let(::days) ?: ProductComparisons.VALUES_FRESH_FOR,
                fetchAhead = env["MEALPLANNER_FETCH_AHEAD"]?.trim()?.lowercase() !in setOf("false", "off", "0"),
                fetchAheadHour = env["MEALPLANNER_FETCH_AHEAD_HOUR"]?.takeIf { it.isNotBlank() }?.let(::hour) ?: ProductsAhead.HOUR,
                fetchAheadWords = env["MEALPLANNER_FETCH_AHEAD_WORDS"]?.takeIf { it.isNotBlank() }?.let(::words) ?: ProductsAhead.WORDS_PER_NIGHT,
                owner = env["MEALPLANNER_OWNER"]?.takeIf { it.isNotBlank() },
                androidCertificates = env["MEALPLANNER_ANDROID_CERTS"].orEmpty().split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
                dataDir = dataDir,
                imageDir = env["MEALPLANNER_IMAGE_DIR"]?.takeIf { it.isNotBlank() }?.let(::File)
                    ?: File(databaseDir ?: dataDir, "recipe-images"),
                openFoodFactsContact = env["MEALPLANNER_OPENFOODFACTS_CONTACT"]?.trim()?.takeIf { it.isNotEmpty() },
                readLinks = env["MEALPLANNER_READ_LINKS"]?.trim()?.lowercase() !in setOf("false", "off", "0"),
            )
        }

        /** A whole number of days, 1 or more; anything else stops the start rather than being guessed at. */
        private fun days(text: String): Duration {
            val days = requireNotNull(text.trim().toLongOrNull()?.takeIf { it >= 1 }) { "Not a number of days: '$text'" }
            return Duration.ofDays(days)
        }

        /** An hour of the day, 0 to 23; anything else stops the start rather than being guessed at. */
        private fun hour(text: String): Int = requireNotNull(text.trim().toIntOrNull()?.takeIf { it in 0..23 }) { "Not an hour from 0 to 23: '$text'" }

        /** A whole number of words, 1 or more; anything else stops the start rather than being guessed at. */
        private fun words(text: String): Int = requireNotNull(text.trim().toIntOrNull()?.takeIf { it >= 1 }) { "Not a number of words: '$text'" }

        /** A whole number of minutes, 0 or more; anything else stops the start rather than being guessed at. */
        private fun minutes(text: String): Duration {
            val minutes = requireNotNull(text.trim().toLongOrNull()?.takeIf { it >= 0 }) { "Not a number of minutes: '$text'" }
            return Duration.ofMinutes(minutes)
        }
    }
}

fun main() {
    val config = ServerConfig.fromEnv()
    val (_, database) = openDatabase(config.databaseUrl)
    embeddedServer(Netty, port = config.port) { module(config, database) }.start(wait = true)
}

fun Application.module(
    config: ServerConfig,
    database: Database,
    offerSources: List<OfferSource> = defaultOfferSources(),
    priceSource: PriceSource? = defaultPriceSource(),
    verifier: TokenVerifier = config.oidcIssuer?.let { OidcVerifier(it, config.oidcClientId) } ?: NoLogin,
    /** Today as the household sees it, for every account ([UserScope]); a test sets the day, so it does not depend on when it runs. */
    today: () -> LocalDate = ::serverToday,
    /** Where a product's label is looked up (issue 354); a test gives one that answers from recorded answers. */
    products: ProductFinder = defaultProductFinder(config),
    /** Reads the recipe of a linked page (issue 537); null when links are not read. A test gives one on pages it writes. */
    links: RecipeLinks? = RecipeLinks.ofSetting(config.readLinks),
    /** The stores whose products a word is compared across (issue 678); a test gives ones that answer as it says. */
    productSources: List<ProductSource> = defaultProductSources(),
    /** The time, for the server's own logins (issue 578) and the age of stored products (issue 678); a test moves it. */
    now: () -> Instant = Instant::now,
    /** Waits for the next night's fetch ahead of the foods' products (issue 690), at its hour; a test says when. */
    night: suspend () -> Unit = { untilHour(config.fetchAheadHour) },
) {
    if (config.oidcIssuer == null && verifier === NoLogin) log.error("MEALPLANNER_OIDC_ISSUER is not set: nobody can log in")
    if (config.openFoodFactsContact == null) log.info("MEALPLANNER_OPENFOODFACTS_CONTACT is not set: a barcode is looked up at AH and Jumbo only")
    if (links == null) log.info("Links to recipes are not read: the app asks for the recipe's text instead")
    // Shared by every account: nutrition data, store offers and regular prices.
    val foods = NevoFoods(FoodStore(database))
    val priceScope = PriceScope(database, offerSources, priceSource, foods)
    val offers = priceScope.offers
    val prices = priceScope.prices
    // The stores' products compared by their values, stored for every account; fetched in the server's scope (this).
    val productSearches = ProductSearchStore(database)
    val comparisons = ProductComparisons(productSearches, productSources, config.productFreshFor, config.productValuesFreshFor, this, now)
    val scans = ProductScans(productSearches, productSources.filterIsInstance<BarcodeSource>(), products, config.productValuesFreshFor, this, now)
    // The accounts, which belong to none, and logging in.
    val users = AccountStore(database)
    val logins = Logins(users)
    val serverLogins = ServerLogins(ServerLoginStore(database), users, config.loginLifetime, config.oidcGroup, now)
    // Everything else belongs to one account and is reached through its scope. The recipes deleted lately are kept for Undo
    // in one place for the server, as a scope is built for each request; each account reaches only its own. So are the
    // diary's entries removed lately (issue 524).
    val deletedRecipes = DeletedRecipes()
    val removedEntries = RemovedEntries()
    fun scope(accountId: Long) = UserScope(accountId, database, foods, offers, prices, config.imageDir, today, deletedRecipes, removedEntries)
    val serverSite = CookingSync.serverSite(config.cookingRepo, config.cookingRepoUrl, config.dataDir)
    val cooking = CookingSync(users, config.dataDir, serverSite, config.cookingRepoShared, ::scope, config.cookingFetchInterval)
    // The stores' products of the foods the accounts use, fetched at night through the comparison (issue 690).
    val ahead = ProductsAhead(comparisons, productSearches, { foodsInUse(users.all(), ::scope) }, config.fetchAheadWords, now)

    // Cooking sites the server fetches itself: synced a few times a day.
    launch { repeatEvery(CookingSync.EVERY_HOURS.hours, "Cooking site sync") { cooking.syncScheduled() } }
    // The server's own logins no device used for their whole length log in no more: they go.
    launch { repeatEvery(1.hours, "Expiry of logins") { serverLogins.expire() } }
    if (config.fetchOffers) {
        // Stores publish their offers weekly; checking every six hours and fetching
        // what is older than a day keeps up without hammering them. Each job is logged
        // on its own, so that one failing does not skip the other or end the loop.
        launch {
            repeatEvery(6.hours, "Offer round") {
                logged("Offer refresh") { offers.refresh(olderThan = Duration.ofHours(24)) }
                // Regular prices barely move; a weekly lookup (a few minutes of searches) is enough.
                logged("Price lookup") { priceScope.lookup.refresh(olderThan = Duration.ofDays(7)) }
            }
        }
    }
    if (config.fetchAhead) launch { repeatNightly(night, "Fetching products ahead") { ahead.run() } }
    // First start with a dataset configured: import it so nutrition works without a manual step.
    config.nevoFile?.takeIf { it.isFile && foods.dataset().foodCount == 0 }?.let {
        log.info("Imported ${foods.importNevo(it)} foods from ${it.name}")
    }

    // New default ingredients reach every account's catalogue; new accounts get them on first login.
    for (accountId in users.all()) {
        scope(accountId).ingredients.applySeed().takeIf { it > 0 }?.let { log.info("Added $it default ingredients to account $accountId") }
    }
    install(CallLogging)
    // Mostly for the web client: its WebAssembly files shrink to about a third. Recipe pictures are
    // JPEGs, already compressed: gzip would only cost time.
    install(Compression) {
        gzip {
            minimumSize(1024)
            excludeContentType(ContentType.Image.JPEG, ContentType.Image.PNG)
        }
    }
    install(ContentNegotiation) { json() }
    install(StatusPages) { errorMapping() }
    install(Authentication) {
        // Access tokens from Authelia (or another OpenID Connect provider). Any account it knows
        // may log in, or with MEALPLANNER_OIDC_GROUP only its members; the token's subject decides
        // whose data a call sees.
        bearer("api") {
            authenticate { credential ->
                // The server's own login of a device (issue 578): the provider is not asked, and the group was checked when it was made.
                if (ServerLogins.isServerLogin(credential.token)) return@authenticate serverLogins.account(credential.token)
                val identity = verifier.verify(credential.token) ?: return@authenticate null
                requireMember(identity, config.oidcGroup)
                // Access tokens may not carry names; ask once, when the account is new. Only the names are taken from the
                // answer: who it is, the groups and when the token was issued are as the signed token says.
                val known = logins.isKnown(identity)
                val named = if (identity.username == null && !known) {
                    verifier.userinfo(credential.token)?.let { identity.copy(username = it.username, displayName = it.displayName) } ?: identity
                } else {
                    identity
                }
                logins.resolve(named, config.owner) { accountId -> scope(accountId).ingredients.applySeed() }
            }
        }
    }

    attributes.put(ScopeFactory, ::scope)

    routing {
        publicRoutes(config, verifier, offers, priceScope.lookup, ahead)
        authenticate("api") {
            serverLoginRoutes(serverLogins)
            accountRoutes()
            recipeRoutes(cooking)
            recipeLinkRoutes(links)
            pickRoutes()
            ingredientRoutes(config, foods, users, ::scope)
            weekShoppingRoutes()
            trackingRoutes(products)
            notificationRoutes()
            offerRoutes(offers, prices, priceScope.lookup)
            productRoutes(products, comparisons, scans)
        }
    }
}

/**
 * The foods every account uses ([dev.tobins.mealplanner.server.shopping.FoodsInUse]), each read through the account's own
 * scope and handed on as words alone, for the night's fetch ahead (issue 690). An account whose foods cannot be read is
 * left out, and the log says so without naming it.
 */
private fun Application.foodsInUse(accounts: List<Long>, scope: (Long) -> UserScope): List<String> = accounts.flatMap { accountId ->
    try {
        scope(accountId).shopping.foodsInUse.nightWords()
    } catch (e: Exception) {
        log.warn("The foods of an account could not be read for fetching ahead: ${e.message}")
        emptyList()
    }
}

/** The real stores, sharing one HTTP client. */
fun defaultOfferSources(): List<OfferSource> {
    val http = HttpClient(OkHttp) {
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    }
    return listOf(AhOfferSource(http), JumboOfferSource(http), LidlOfferSource(http))
}

private val ScopeFactory = io.ktor.util.AttributeKey<(Long) -> UserScope>("scopeFactory")
private val CallScope = io.ktor.util.AttributeKey<UserScope>("userScope")

/** The calling account's id; only inside `authenticate`. */
val io.ktor.server.application.ApplicationCall.accountId: Long get() = principal<Account>()!!.id

/** The calling account's stores and the classes with their rules, made once per call. */
val io.ktor.server.application.ApplicationCall.user: UserScope
    get() = attributes.computeIfAbsent(CallScope) { application.attributes[ScopeFactory](accountId) }

/** AH's app API, whose token and turn the regular prices, the label lookup and the comparison share (issue 687). */
private val defaultAh by lazy { AhApp(HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 30_000 } }) }

fun defaultPriceSource(): PriceSource = AhPriceSource(defaultAh)

/** Jumbo's products, one for the server, so that whatever asks Jumbo waits in its one turn. */
private val defaultJumbo by lazy { JumboProducts(HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 30_000 } }) }

/** The stores a word's products are compared across: AH, on the token and turn the prices and the lookup share, and Jumbo. */
fun defaultProductSources(): List<ProductSource> = listOf(AhProducts(defaultAh), defaultJumbo)

/** The product lookup at AH and, with a contact configured, at Open Food Facts; a person waits for it, so not too long. */
fun defaultProductFinder(config: ServerConfig): ProductFinder = ProductFinder(
    AhProducts(defaultAh),
    config.openFoodFactsContact?.let { OpenFoodFacts(HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 15_000 } }, it) },
)
