package dev.tobins.mealplanner.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

enum class Store(val label: String) {
    AH("Albert Heijn"),
    JUMBO("Jumbo"),
    LIDL("Lidl"),
}

/** One weekly offer as a store publishes it. */
@Serializable
data class Offer(
    val store: Store,
    val title: String,
    /** The deal as the store words it: "25% korting", "1+1 gratis", "voor 3,49". */
    val deal: String?,
    /** Offer price of one item, when the store states one. */
    val price: Double? = null,
    /** Price before the offer, when known. */
    val originalPrice: Double? = null,
    /** Pack size as written by the store, e.g. "500 g". */
    val packSize: String? = null,
    /** The store's own category, when it gives one. */
    val category: String? = null,
    /** ISO dates, inclusive. */
    val validFrom: String,
    val validUntil: String,
    val url: String? = null,
    /** The catalogue ingredient this offer is for, when it matches one. Filled in by the server. */
    val ingredientId: Long? = null,
    val ingredientName: String? = null,
    /**
     * The store's picture of the product, at least 200 px wide where the store offers a choice.
     * Always https on one of the stores' own image hosts (docs/data-sources.md, "Product pictures").
     */
    val imageUrl: String? = null,
    /**
     * The share of the ingredient's regular price still paid with this offer: 0.75 for "25% korting",
     * 0.5 for "1+1 gratis" ([dev.tobins.mealplanner.pricing.Discounts.factor]). The regular price is
     * AH's, so for another store's offer this is an estimate. Filled in by the server on shopping
     * list items only; null when the deal can't be worked out or saves nothing.
     */
    val paidShare: Double? = null,
    /**
     * Whether this is a good deal by its price history (issue 118): filled in by the server on `/api/offers` for today
     * and on the shopping list, for the account's offers valid today; null elsewhere, and when the server could not
     * judge it.
     */
    val verdict: PriceVerdict? = null,
)

/**
 * The stores an account shops at (`GET` and `PUT /api/shops`), and from what saving an extra one is worth a stop. Offers at other
 * stores don't count when the server costs meals or makes the shopping list.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ShopsSetting(
    /** Null when the account never chose, which means every store. Never empty. */
    val stores: List<Store>? = null,
    /**
     * Euros an extra store must save on the shopping list, on top of the stores one goes to already, to be a stop too (issue
     * 786), 0 to [MAX_LEAST_SAVING]; 0 makes every offer count. The store that saves most is a stop whatever this is. The
     * server always answers the amount in force. Null in a `PUT` leaves it as it is, which is what an app that does not know
     * it sends; [stores] is saved either way. Not sent when null, so that an app that only changes its stores saves the body
     * it saved before.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val leastSaving: Double? = null,
) {
    /** The stores whose offers count: all of them until the account chose. */
    fun storesInUse(): Set<Store> = stores?.toSet()?.ifEmpty { null } ?: Store.entries.toSet()

    companion object {
        /** [leastSaving] until the account sets it. */
        const val DEFAULT_LEAST_SAVING = 5.0

        /** More than this is a typing error: no week's offers save it at one store. */
        const val MAX_LEAST_SAVING = 100.0
    }
}

/** How the last fetch for one store went. */
@Serializable
data class OfferSourceStatus(
    val store: Store,
    /** ISO instant of the last successful fetch; null if none succeeded yet. */
    val fetchedAt: String?,
    val offerCount: Int,
    /** Message of the last failed fetch, cleared by a successful one. */
    val error: String?,
    /**
     * A warning about the stored offers, in English, when they look stale although the fetch
     * worked (today only Lidl's page, see docs/data-sources.md). Null when there is none. It is
     * always in the response, so apps up to v0.1.1, which reject unknown fields, cannot read
     * the offers any more.
     */
    val warning: String? = null,
)

@Serializable
data class OffersState(
    /** Offers valid on the requested date. */
    val offers: List<Offer>,
    val sources: List<OfferSourceStatus>,
)

/**
 * `GET /api/offers/ranked` (issue 573): the offers of the week starting on Monday [weekStart] at the stores the account
 * shops at, the biggest saving first and at most [MAX], each product of a store once; [total] is how many there are in
 * all. What "All offers" of the request to a chat assistant lists: a chat message, not the week's leaflet.
 */
@Serializable
data class RankedOffers(
    val weekStart: String,
    val offers: List<Offer>,
    val total: Int,
) {
    companion object {
        /** The most offers in the answer: enough to choose from, few enough to read in a chat. */
        const val MAX = 30
    }
}

/** The regular price used as the baseline for an ingredient, from a store's product search. */
@Serializable
data class IngredientPrice(
    val ingredientId: Long,
    val ingredientName: String,
    val store: Store,
    /** The product the price was taken from; "Set by hand" for a price entered in the catalogue. */
    val product: String,
    val packSize: String? = null,
    val packPrice: Double? = null,
    val eurosPerKg: Double,
)

@Serializable
data class PricesState(
    val prices: List<IngredientPrice>,
    /** Ingredients no product was found for; costed at a typical price. */
    val unpriced: List<String>,
    /** ISO instant of the last completed lookup; null if none ran yet. */
    val fetchedAt: String?,
    /** True while a lookup is running (it takes a few minutes). */
    val refreshing: Boolean = false,
)
