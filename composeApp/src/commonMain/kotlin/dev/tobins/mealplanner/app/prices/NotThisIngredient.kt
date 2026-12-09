package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.OfferExclusion
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.Store
import kotlinx.serialization.Serializable

/**
 * "Not this ingredient" (issue 316) made on this device ([excluded]) or taken back, as it waits to be sent: kept on the
 * device until the server has it ([OfferExclusionQueue]). Stored as JSON, so fields are only added, with defaults.
 */
@Serializable
internal data class ExclusionChange(
    val store: Store,
    /** The offer's title as the store wrote it; the server keeps it by its [OfferExclusion.titleKey]. */
    val title: String,
    val ingredientId: Long,
    /** For the list in Settings and the snackbar, before the server has answered with its own. */
    val ingredientName: String,
    val excluded: Boolean,
    /** When it was made, as an ISO instant. */
    val at: String,
) {
    /** What the server keeps it by: the same store, title key and ingredient are one exclusion, whatever the pack. */
    val key: ExclusionKey get() = ExclusionKey(store, OfferExclusion.titleKey(title), ingredientId)

    val request: OfferExclusionRequest get() = OfferExclusionRequest(store, title, ingredientId)

    /** The exclusion this makes, as the server would list it. */
    fun asExclusion() = OfferExclusion(store, title, key.titleKey, ingredientId, ingredientName, at)
}

/** What one exclusion is kept by, on the server as here. */
internal data class ExclusionKey(val store: Store, val titleKey: String, val ingredientId: Long)

internal val OfferExclusion.key: ExclusionKey get() = ExclusionKey(store, titleKey, ingredientId)

/**
 * The exclusions this device goes by: the server's [known] list with the [waiting] changes laid over it, the newest
 * first. A waiting exclusion counts at once, and a waiting take-back takes one out at once, so the screens follow what
 * the user chose and not what the server has heard so far.
 */
internal fun exclusionsInEffect(known: List<OfferExclusion>, waiting: List<ExclusionChange>): List<OfferExclusion> {
    if (waiting.isEmpty()) return known
    val changed = waiting.associateBy { it.key }
    val knownKeys = known.map { it.key }.toSet()
    val added = waiting.filter { it.excluded && it.key !in knownKeys }.reversed().map { it.asExclusion() }
    return added + known.filter { changed[it.key]?.excluded != false }
}
