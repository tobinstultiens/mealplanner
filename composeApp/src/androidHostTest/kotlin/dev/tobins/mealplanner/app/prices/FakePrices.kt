package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusion
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.OfferExclusions
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.FakeBackend.Companion.TODAY
import dev.tobins.mealplanner.app.FakeBackend.Refusal
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/* The prices' part of [FakeBackend]: the offers excluded from an ingredient. */

internal fun FakeBackend.changeExclusions(method: String, sent: String, query: Map<String, String>): String {
    val request = when (method) {
        "PUT" -> json.decodeFromString<OfferExclusionRequest>(sent)
        "DELETE" -> OfferExclusionRequest(Store.valueOf(query.getValue("store")), query.getValue("title"), query.getValue("ingredientId").toLong())
        else -> null
    }
    if (request != null) {
        val key = OfferExclusion.titleKey(request.title)
        val name = if (method == "PUT") excludable[request.ingredientId] ?: throw Refusal(404, "No ingredient with id ${request.ingredientId}") else null
        exclusions.removeIf { it.store == request.store && it.titleKey == key && it.ingredientId == request.ingredientId }
        if (name != null) exclusions.add(0, OfferExclusion(request.store, request.title, key, request.ingredientId, name, "${TODAY}T10:30:00Z"))
        // Recorded once made: a test that waits for the change in [changes] and then reads [exclusions] finds it there.
        changes += "$method /api/offers/exclusions ${request.store} ${request.title} ${request.ingredientId}"
    }
    return json.encodeToString(OfferExclusions(exclusions.toList()))
}

/** The week's offers, of which [FakeBackend.excludable] takes the ingredients. */
internal val FakeBackend.offerList get() = listOf(
    Offer(Store.AH, "Rode paprika 500 g", "25% korting", 2.24, 2.99, "500 g", "Groente", "2026-11-16", "2026-11-22", ingredientId = 9, ingredientName = "Red bell pepper", imageUrl = "https://static.ah.nl/dam/product/paprika.webp"),
    Offer(Store.JUMBO, "Kipdijfilet 600 g", "2 voor 9,00", 4.50, 5.99, "600 g", "Vlees", "2026-11-16", "2026-11-22", ingredientId = 1, ingredientName = "Chicken thigh fillet", imageUrl = "https://www.jumbo.com/INTERSHOP/static/kip.png"),
    Offer(Store.LIDL, "Griekse feta 200 g", "1+1 gratis", 1.79, null, "200 g", "Zuivel", "2026-11-16", "2026-11-22", ingredientId = 2, ingredientName = "Feta", imageUrl = "https://www.lidl.nl/assets/feta.png"),
    Offer(Store.AH, "Bio havermout met een heel lange productnaam voor de test", "voor 1,49", 1.49, 1.89, "500 g", null, "2026-11-16", "2026-11-22"),
)
