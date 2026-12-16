package dev.tobins.mealplanner.server.recipes.links

import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.api.RecipeLinkReason
import dev.tobins.mealplanner.server.accounts.AttemptLimit
import io.ktor.http.HttpStatusCode
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant

/**
 * A link that was not read, answered with [status], `{"error": message, "reason": reason}` and, when the account asked too
 * often, `Retry-After`. The sentence is the server's own and the same for every way a page can fail to be fetched, so it
 * tells nothing of the server's network, and holds nothing of the page.
 */
class RecipeLinkRefused(val status: HttpStatusCode, val reason: String, message: String, val retryAfter: Duration? = null) :
    RuntimeException(message) {
    companion object {
        fun off() = RecipeLinkRefused(
            HttpStatusCode.ServiceUnavailable, RecipeLinkReason.OFF, "This server does not read links; paste the recipe's text instead.",
        )
    }
}

/**
 * Reading the recipe of a page a person links to (issue 537): fetched by [fetcher], which reaches only public addresses,
 * and read from the data it publishes ([RecipeData]). Each account may ask [PER_WINDOW] times in any [WINDOW], counted in
 * memory (a restart forgets them, which costs little), so that the server cannot be made to hammer a site; every ask
 * counts, also one that fails.
 */
class RecipeLinks(private val fetcher: PageFetcher, private val now: () -> Instant = Instant::now) {
    private val limit = AttemptLimit(PER_WINDOW, WINDOW)

    /**
     * The recipe of the page at [url], for the account [accountId] (the key of its limit, nothing else). Throws
     * [RecipeLinkRefused] when the account asked too often, the page could not be fetched, or it publishes no recipe.
     */
    suspend fun read(accountId: Long, url: String): LinkedRecipe {
        admit(accountId)
        val page = try {
            fetcher.fetch(url)
        } catch (e: PageNotRead) {
            log.info("A recipe link was not read: {}", e.why)
            throw RecipeLinkRefused(
                HttpStatusCode.UnprocessableEntity, RecipeLinkReason.NOT_READ, "The page could not be read; paste the recipe's text instead.",
            )
        }
        return RecipeData.read(page.html) ?: throw RecipeLinkRefused(
            HttpStatusCode.UnprocessableEntity, RecipeLinkReason.NO_RECIPE, "The page publishes no recipe as data; paste the recipe's text instead.",
        )
    }

    /** Counts an ask of [accountId], or refuses it when the account has had its [PER_WINDOW]. */
    private fun admit(accountId: Long) {
        val at = now()
        val wait = synchronized(limit) {
            limit.wait(accountId.toString(), at).also { if (it == null) limit.take(accountId.toString(), at) }
        }
        if (wait != null) {
            throw RecipeLinkRefused(
                HttpStatusCode.TooManyRequests, RecipeLinkReason.BUSY, "Too many links in a short time; try again later or paste the text.", wait,
            )
        }
    }

    companion object {
        /** A person reading a few recipes in one sitting stays well under it; each ask is at most four requests to a site. */
        const val PER_WINDOW = 10
        val WINDOW: Duration = Duration.ofMinutes(10)

        private val log = LoggerFactory.getLogger(RecipeLinks::class.java)

        /** The real thing, on the network; null when the server's setting (`MEALPLANNER_READ_LINKS`) says links are not read. */
        fun ofSetting(on: Boolean): RecipeLinks? = if (on) RecipeLinks(PageFetcher(OkHttpPages())) else null
    }
}
