package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.DailyTargets
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import dev.tobins.mealplanner.recipes.pasted.RecipeReader
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * The screen of "Ask Claude or ChatGPT" (issue 539), without drawing it: what the request is made of, the [servings] it
 * asks for, and the watch on the clipboard after the request left the app.
 *
 * It loads the targets per day, the week's offers at the account's stores (those my recipes use, and all of them the biggest
 * saving first), and the servings my recipes usually make ([RequestFacts]); the request is [AssistantRequest.text] of those
 * with the [offersChoice] (issue 573), nothing else of the account. Both lists of offers are loaded at once, so that a
 * change of the choice changes the request at once; the choice is kept in [storage] for the next time.
 *
 * The watch: [sent] starts it when the request was shared or copied. While it runs ([watching], until [WATCH] after the
 * last share or copy), [lookAtClipboard] reads the clipboard once each time the app comes back to the front, and a text with
 * a recipe in the fixed form ends it and is handed back to open in the editor. The watch ends with the screen too: closing
 * it is leaving the flow. A text is opened once ([AnswersOpened], which outlives the screen); the request itself, still on
 * the clipboard after "Copy the request", is no answer: its form has placeholders in `<>` where an answer has a recipe.
 */
internal class AskAssistantState(
    private val server: AskAssistantServer,
    private val week: String,
    private val opened: AnswersOpened,
    private val storage: SettingsStorage,
    servings: Int? = null,
    sentAt: Long? = null,
) {
    /** The servings the request asks for: those my recipes usually make until the person steps them; null before the load. */
    var servings: Int? by mutableStateOf(servings)
        private set

    /** What the request is made of, once loaded. */
    var facts: Load<RequestFacts> by mutableStateOf(Load.Loading)
        private set

    /** Which of the week's offers the request lists: the one chosen last time on this device, "Foods I use" until then. */
    var offersChoice: OffersInRequest by mutableStateOf(storage.offersInRequest())
        private set

    /** When the request was last shared or copied, in milliseconds since 1970; null when the watch is not on. */
    var sentAt: Long? by mutableStateOf(sentAt)
        private set

    /** How often the load is asked for again, as Try again does: a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads what the request is made of; a failure is shown with Try again. */
    suspend fun load() {
        facts = Load.Loading
        val loaded = load {
            val targets = server.profile().targets
            val mine = AssistantRequest.offersOf(server.ranked(week))
            // Only "All offers" needs this one: without it the other choices still give their request.
            val all = load { server.rankedOffers(week) }
            val every = (all as? Load.Ready)?.value
            RequestFacts(targets, mine, every?.let(AssistantRequest::offersOf), every?.total ?: 0, usualServings(server.recipes()))
        }
        if (loaded is Load.Ready && servings == null) servings = loaded.value.usualServings
        facts = loaded
    }

    fun reload() {
        reloads++
    }

    /** One serving more or fewer ([by] +1 or -1), from 1 to [MAX_SERVINGS]. */
    fun stepServings(by: Int) {
        servings = ((servings ?: DEFAULT_SERVINGS) + by).coerceIn(1, MAX_SERVINGS)
    }

    /** Lists the offers of [choice] in the request from now on, here and the next time the screen opens. */
    fun chooseOffers(choice: OffersInRequest) {
        offersChoice = choice
        storage.saveOffersInRequest(choice)
    }

    /**
     * The request in the app's language, as it is shown, shared and copied; null until it is loaded, and for "All offers"
     * while the list of all offers could not be loaded ([allOffersFailed]): a request that silently lacks them is never shown.
     */
    fun request(strings: Strings): String? = (facts as? Load.Ready)?.value?.let { facts ->
        facts.offers(offersChoice)?.let { AssistantRequest.text(strings, servings ?: facts.usualServings, facts.targets, it) }
    }

    /** Whether "All offers" is chosen and the list of all offers could not be loaded: Try again asks for it again. */
    val allOffersFailed: Boolean
        get() = (facts as? Load.Ready)?.value?.offers(offersChoice) == null && facts is Load.Ready

    /** The line under the choice: what the chosen offers are and how many the request lists; null until it is loaded. */
    fun offersLine(t: Strings): String? = (facts as? Load.Ready)?.value?.let { facts ->
        val listed = facts.offers(offersChoice)?.size ?: return@let t(RecipesMsg.ASK_OFFERS_ALL_FAILED)
        when (offersChoice) {
            OffersInRequest.MINE -> if (listed == 0) t(RecipesMsg.ASK_OFFERS_MINE_NONE) else t(RecipesMsg.ASK_OFFERS_MINE_LINE, listed)
            OffersInRequest.ALL -> when (listed) {
                0 -> t(RecipesMsg.ASK_OFFERS_ALL_NONE)
                facts.allInWeek -> t(RecipesMsg.ASK_OFFERS_ALL_EVERY, listed)
                else -> t(RecipesMsg.ASK_OFFERS_ALL_LINE, listed, facts.allInWeek)
            }
            OffersInRequest.NONE -> t(RecipesMsg.ASK_OFFERS_NONE_LINE)
        }
    }

    /** The request was shared or copied [now]: the watch on the clipboard starts, or starts again. */
    fun sent(now: Instant) {
        sentAt = now.toEpochMilliseconds()
    }

    /** Whether the app looks at the clipboard when it comes back to the front [now]. */
    fun watching(now: Instant): Boolean {
        val since = sentAt ?: return false
        return now.toEpochMilliseconds() - since in 0 until WATCH.inWholeMilliseconds
    }

    /**
     * What the app does on coming back to the front [now]: while [watching], reads the clipboard once with [read] and gives
     * the recipe it holds in the fixed form, which ends the watch; null, having read nothing, when not watching, and null
     * for a clipboard without such a recipe, one opened before, or the request itself.
     */
    suspend fun lookAtClipboard(now: Instant, read: suspend () -> String?): PastedRecipe? {
        if (!watching(now)) return null
        val text = read() ?: return null
        if (text in opened) return null
        val recipe = RecipeReader.read(text).takeIf(::isAnswer) ?: return null
        opened += text
        sentAt = null
        return recipe
    }

    companion object {
        /** How long after the last share or copy the app looks at the clipboard on coming back: long enough for a chat. */
        val WATCH = 1.hours

        /** The servings of a request when my recipes say none. */
        const val DEFAULT_SERVINGS = 2

        /**
         * Keeps the servings chosen and the watch over a re-created activity; what was loaded is loaded again, and the
         * choice of offers is read from [storage] again.
         */
        fun saver(server: AskAssistantServer, week: String, opened: AnswersOpened, storage: SettingsStorage): Saver<AskAssistantState, List<Long>> = Saver(
            save = { listOf(it.servings?.toLong() ?: -1L, it.sentAt ?: -1L) },
            restore = { AskAssistantState(server, week, opened, storage, it[0].takeIf { s -> s > 0 }?.toInt(), it[1].takeIf { t -> t >= 0 }) },
        )

        /** The servings most of [recipes] make (the fewer on a tie), or [DEFAULT_SERVINGS] when none says. */
        internal fun usualServings(recipes: List<RecipeSummary>): Int =
            recipes.mapNotNull { it.servings?.takeIf { s -> s in 1..MAX_SERVINGS } }
                .groupingBy { it }.eachCount()
                .maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })?.key
                ?: DEFAULT_SERVINGS

        /**
         * Whether [recipe] is an answer to open: read from the fixed form, with an ingredient, and not the form of the
         * request, whose name and lines are placeholders such as `<the dish's name>`.
         */
        internal fun isAnswer(recipe: PastedRecipe): Boolean {
            fun placeholder(text: String) = text.trim().let { it.startsWith("<") && it.endsWith(">") }
            return recipe.fixedForm &&
                recipe.ingredientLines.any { !it.startsWith("#") } &&
                !placeholder(recipe.name) &&
                recipe.ingredientLines.none(::placeholder)
        }
    }
}

/**
 * What the request is made of, from the app: the [targets] per day (null without a profile); the week's offers at the
 * account's stores that my recipes use ([mine]) and the first of all of them ([all], null when they could not be loaded) of
 * the [allInWeek] there are; and the servings my recipes usually make.
 */
internal data class RequestFacts(
    val targets: DailyTargets?,
    val mine: List<OfferLine>,
    val all: List<OfferLine>?,
    val allInWeek: Int,
    val usualServings: Int,
) {
    /** The offers the request lists with [choice]; null for "All offers" that could not be loaded. */
    fun offers(choice: OffersInRequest): List<OfferLine>? = when (choice) {
        OffersInRequest.MINE -> mine
        OffersInRequest.ALL -> all
        OffersInRequest.NONE -> emptyList()
    }
}

/**
 * Which of the week's offers at the account's stores the request lists (issue 573): those on foods my recipes use, all of
 * them the biggest saving first, or none. What someone wants from the answer decides it, so it is theirs to choose each time.
 */
internal enum class OffersInRequest { MINE, ALL, NONE }

/** An offer as the request lists it: the [store], and the [product] and its [deal] as the store words them. */
internal data class OfferLine(val store: Store, val product: String, val deal: String?)

private const val OFFERS_KEY = "askOffers"

/** The offers the request listed when the screen was last used on this device; "Foods I use" until then. */
internal fun SettingsStorage.offersInRequest(): OffersInRequest =
    get(OFFERS_KEY)?.let { stored -> OffersInRequest.entries.firstOrNull { it.name == stored } } ?: OffersInRequest.MINE

internal fun SettingsStorage.saveOffersInRequest(choice: OffersInRequest) = set(OFFERS_KEY, choice.name)

/**
 * The texts opened from the clipboard, as a hash of each and not the text: the same copied answer opens once, not again on
 * the next return or the next request. Kept in memory and over a re-created activity, never on the server; the last few only.
 */
internal class AnswersOpened(hashes: List<Int> = emptyList()) {
    private val hashes = ArrayDeque(hashes)

    operator fun contains(text: String): Boolean = hashOf(text) in hashes

    operator fun plusAssign(text: String) {
        hashes.addLast(hashOf(text))
        while (hashes.size > KEPT) hashes.removeFirst()
    }

    private fun hashOf(text: String): Int = text.trim().hashCode()

    companion object {
        private const val KEPT = 20

        val Saver: Saver<AnswersOpened, List<Int>> = Saver(save = { it.hashes.toList() }, restore = { AnswersOpened(it) })
    }
}

/**
 * The request a chat assistant is asked (issue 539): what is asked, in the app's language, with the servings, the targets
 * per day and the week's offers at the account's stores, and the fixed form of `docs/design/recipes-ux/README.md` the answer
 * must have. The form's labels stay in English in every language, because [RecipeReader] reads those. It ends with the
 * line under which the person says in the chat what they feel like eating.
 */
internal object AssistantRequest {
    /** The most offers "Foods I use" lists, those that save the most first: a chat message, not the week's leaflet. */
    const val MAX_OFFERS = 15

    fun text(t: Strings, servings: Int, targets: DailyTargets?, offers: List<OfferLine>): String = buildString {
        appendLine(t(RecipesMsg.ASK_OPENING))
        appendLine()
        appendLine(t.plural(RecipesPlural.ASK_SERVINGS, servings))
        targets?.let { appendLine(t(RecipesMsg.ASK_TARGETS, targetsText(t, it))) }
        if (offers.isNotEmpty()) {
            appendLine(t(RecipesMsg.ASK_OFFERS))
            offers.forEach { offer -> appendLine("  - ${offer.store.label}: ${offer.product}" + (offer.deal?.let { " ($it)" } ?: "")) }
        }
        appendLine(t(RecipesMsg.ASK_FORM))
        appendLine()
        appendLine("```")
        appendLine("MEAL PLANNER RECIPE")
        appendLine("Name: ${t(RecipesMsg.ASK_FORM_NAME)}")
        appendLine("Serves: $servings")
        appendLine("Time: ${t(RecipesMsg.ASK_FORM_MINUTES)} min")
        appendLine()
        appendLine("Ingredients:")
        appendLine(t(RecipesMsg.ASK_FORM_INGREDIENT))
        appendLine(t(RecipesMsg.ASK_FORM_INGREDIENT))
        appendLine()
        appendLine("Steps:")
        appendLine("1. ${t(RecipesMsg.ASK_FORM_STEP)}")
        appendLine("2. ${t(RecipesMsg.ASK_FORM_STEP)}")
        appendLine("```")
        appendLine()
        appendLine(t(RecipesMsg.ASK_LINES))
        appendLine(t(RecipesMsg.ASK_LABELS))
        appendLine()
        append(t(RecipesMsg.ASK_WISH))
    }

    /** The targets as a list: kcal and protein, and fibre, carbs and fat where the profile has them. */
    private fun targetsText(t: Strings, targets: DailyTargets): String = listOfNotNull(
        "${targets.kcal} kcal",
        t(RecipesMsg.ASK_TARGET_PROTEIN, targets.proteinG),
        targets.fibreG?.let { t(RecipesMsg.ASK_TARGET_FIBRE, it) },
        targets.carbsG?.let { t(RecipesMsg.ASK_TARGET_CARBS, it) },
        targets.fatG?.let { t(RecipesMsg.ASK_TARGET_FAT, it) },
    ).joinToString(", ")

    /** The week's offers my recipes use, each product once, those that save the most first, at most [MAX_OFFERS]. */
    fun offersOf(ranked: RankedRecipes): List<OfferLine> =
        ranked.recipes.flatMap { it.offers }
            .sortedByDescending { it.savingPerServing ?: 0.0 }
            .distinctBy { it.store to it.product }
            .take(MAX_OFFERS)
            .map { OfferLine(it.store, it.product, it.deal) }

    /** The week's offers at my stores as the server ranked and cut them: the biggest saving first, at most [RankedOffers.MAX]. */
    fun offersOf(ranked: RankedOffers): List<OfferLine> = ranked.offers.map { OfferLine(it.store, it.title, it.deal) }
}
