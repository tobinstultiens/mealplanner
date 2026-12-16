package dev.tobins.mealplanner.server.prices.offers

import dev.tobins.mealplanner.server.SERVER_ZONE
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.Store
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant

/*
 * Parsers for the three stores' offer data. None of it is an official API, so every
 * parser is lenient: an entry it cannot read is skipped rather than failing the batch.
 * See docs/data-sources.md for where each format comes from.
 */

private val json = Json { ignoreUnknownKeys = true }

private val JsonElement?.obj: JsonObject? get() = this as? JsonObject
private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

/** "voor 4,99" or "VOOR 3.49" -> 4.99; anything else (multi-buys, percentages) -> null. */
internal fun singlePrice(text: String?): Double? =
    text?.trim()?.let { Regex("(?i)^voor\\s+(\\d+)[,.](\\d{2})$").find(it) }
        ?.let { "${it.groupValues[1]}.${it.groupValues[2]}".toDouble() }

object AhParser {
    /** Bonus categories that hold no food. */
    private val nonFood = setOf(
        "Drogisterij", "Huishouden", "Baby en kind", "Gezondheid en sport", "Koken, tafelen, vrije tijd", "AH Voordeelshop",
    )

    /**
     * Section paths (relative to `mobile-services/`) of the current week's national food
     * offers, from the bonus metadata. The spotlight section only repeats offers listed
     * elsewhere, and partner shops (Etos, Gall & Gall) are not groceries.
     */
    fun sectionPaths(metadata: String): List<String> {
        val period = json.parseToJsonElement(metadata).jsonObject["periods"]?.jsonArray?.firstOrNull()?.obj ?: return emptyList()
        return period["tabs"]?.jsonArray.orEmpty()
            .flatMap { it.obj?.get("urlMetadataList")?.jsonArray.orEmpty() }
            .mapNotNull { it.obj }
            .filter { it.str("bonusType") == "NATIONAL" && it.str("description") !in nonFood }
            .mapNotNull { it.str("url") }
            .distinct()
    }

    /** Offers of one bonus section. An entry is a single product or a group of products. */
    fun section(body: String): List<Offer> =
        json.parseToJsonElement(body).jsonObject["bonusGroupOrProducts"]?.jsonArray.orEmpty().mapNotNull { entry ->
            entry.obj?.get("product")?.obj?.let(::product) ?: entry.obj?.get("bonusGroup")?.obj?.let(::group)
        }

    private fun product(p: JsonObject): Offer? {
        val deal = p.str("bonusMechanism") ?: firstLabel(p)
        // Small multi-pack discounts are flagged as bonus but save next to nothing.
        if (deal?.contains("volume voordeel", ignoreCase = true) == true) return null
        return Offer(
            store = Store.AH,
            title = p.str("title") ?: return null,
            deal = deal,
            price = p.num("currentPrice") ?: singlePrice(deal),
            originalPrice = p.num("priceBeforeBonus"),
            packSize = p.str("salesUnitSize"),
            category = p.str("mainCategory"),
            validFrom = p.str("bonusStartDate") ?: return null,
            validUntil = p.str("bonusEndDate") ?: return null,
            url = (p["webshopId"] as? JsonPrimitive)?.longOrNull?.let { "https://www.ah.nl/producten/product/wi$it" },
            imageUrl = image(p),
        ).cleaned()
    }

    private fun group(g: JsonObject): Offer? = Offer(
        store = Store.AH,
        title = g.str("segmentDescription") ?: return null,
        deal = g.str("discountDescription")?.lowercase()?.replaceFirstChar { it.uppercase() } ?: firstLabel(g),
        category = g.str("category"),
        validFrom = g.str("bonusStartDate") ?: return null,
        validUntil = g.str("bonusEndDate") ?: return null,
        url = g.str("id")?.let { "https://www.ah.nl/bonus/groep/$it" },
        imageUrl = image(g),
    ).cleaned()

    private fun firstLabel(o: JsonObject): String? =
        o["discountLabels"]?.jsonArray?.firstOrNull()?.obj?.str("defaultDescription")

    /**
     * The picture of an AH product or bonus group. AH lists each picture in five square sizes
     * (`images[]` with `width` and `url`: 48, 80, 200, 400 and 800 px); the narrowest of at least
     * [MIN_IMAGE_WIDTH] is sharp enough without loading more than needed.
     */
    fun image(o: JsonObject): String? {
        val sizes = (o["images"] as? JsonArray).orEmpty().mapNotNull { it.obj }
            .mapNotNull { image -> image.str("url")?.let { url -> (image.num("width") ?: 0.0) to url } }
        return (sizes.filter { it.first >= MIN_IMAGE_WIDTH }.minByOrNull { it.first } ?: sizes.maxByOrNull { it.first })?.second
    }
}

/** A 48 dp thumbnail is 192 px wide on the densest phone screens; narrower pictures look blurred. */
private const val MIN_IMAGE_WIDTH = 200

object JumboParser {
    private val AISLE_KEYS = setOf("id", "title", "promotions")

    private val reactive = setOf("Reactive", "ShallowReactive", "Ref", "ShallowRef")

    /**
     * Promotions from the offers page. Its data sits in `<script id="__NUXT_DATA__">` as
     * a flat JSON array in which objects and lists refer to other entries by index.
     */
    fun page(html: String): List<Offer> {
        val payload = Regex("""<script[^>]*id="__NUXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return emptyList()
        val entries = json.parseToJsonElement(payload).jsonArray

        fun resolve(index: Int, depth: Int): JsonElement {
            if (index !in entries.indices || depth > 8) return JsonNull
            return when (val value = entries[index]) {
                is JsonObject -> JsonObject(value.mapValues { (_, ref) -> (ref as? JsonPrimitive)?.intOrNull?.let { resolve(it, depth + 1) } ?: JsonNull })
                is JsonArray -> {
                    val head = (value.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (head in reactive) resolve(value.getOrNull(1)?.jsonPrimitive?.intOrNull ?: -1, depth + 1)
                    else JsonArray(value.map { ref -> (ref as? JsonPrimitive)?.intOrNull?.let { resolve(it, depth + 1) } ?: JsonNull })
                }
                else -> value
            }
        }

        val required = setOf("title", "tags", "start", "end", "url")
        // The page lists the week's promotions again by aisle ("Per gangpad"): each aisle has a title and its promotions.
        val aisleOf = entries.withIndex()
            .filter { (_, value) -> value is JsonObject && value.keys.containsAll(AISLE_KEYS) && "categories" !in value.keys }
            .map { (index, _) -> resolve(index, 0).jsonObject }
            .flatMap { aisle -> aisle["promotions"]?.jsonArray.orEmpty().mapNotNull { it.obj?.str("url")?.let { url -> url to aisle.str("title") } } }
            .toMap()
        return entries.withIndex()
            .filter { (_, value) -> value is JsonObject && value.keys.containsAll(required) }
            .mapNotNull { (index, _) -> promotion(resolve(index, 0).jsonObject, aisleOf) }
            // The page lists a promotion in several sections.
            .distinctBy { it.url ?: it.title }
    }

    /** A promotion's own address, and the aisle of the page it is listed in ([aisleOf], by address); no aisle for one listed in none. */
    private fun promotion(p: JsonObject, aisleOf: Map<String, String?>): Offer? {
        val tags = p["tags"] as? JsonArray ?: return null
        val tagTexts = tags.mapNotNull { it.obj?.str("text") }
        val deal = tagTexts.joinToString(" · ").ifBlank { null }
        return Offer(
            store = Store.JUMBO,
            title = p.str("title") ?: return null,
            deal = deal,
            price = tagTexts.firstNotNullOfOrNull(::singlePrice),
            packSize = p.str("subtitle"),
            category = p.str("url")?.let(aisleOf::get),
            validFrom = p["start"].obj?.str("iso")?.take(10) ?: return null,
            validUntil = p["end"].obj?.str("iso")?.take(10) ?: return null,
            url = p.str("url")?.let { "https://www.jumbo.com$it" },
            // One 300 by 300 picture per promotion, no other sizes.
            imageUrl = p.str("image"),
        ).cleaned()
    }
}

object LidlParser {
    /** Lidl's own tile categories that are food. Others are plants, flowers and non-food. */
    private val foodCategories = setOf("Food", "F+V")

    /** Product tiles of the offers page; each carries its data as HTML-escaped JSON. */
    fun page(html: String): List<Offer> =
        Regex("""data-grid-data="([^"]*)"""").findAll(html).mapNotNull { match ->
            runCatching { json.parseToJsonElement(htmlUnescape(match.groupValues[1])).jsonObject }.getOrNull()?.let(::tile)
        }.distinctBy { it.url ?: it.title }.toList()

    private fun tile(t: JsonObject): Offer? {
        if (t.str("category") !in foodCategories) return null
        val price = t["price"].obj
        val member = lidlPlus(t, shelf = price?.num("price"))
        return Offer(
            store = Store.LIDL,
            // Some Lidl titles start with a dash ("- Kipfilet").
            title = (t.str("fullTitle") ?: t.str("title"))?.trimStart('-', ' ')?.ifBlank { null } ?: return null,
            deal = member?.deal ?: price?.get("discount").obj?.str("discountText"),
            price = member?.price ?: price?.num("price"),
            originalPrice = member?.shelf ?: price?.num("oldPrice"),
            packSize = price?.get("packaging").obj?.str("text") ?: member?.packSize,
            category = t["keyfacts"].obj?.str("wonCategoryPrimary")?.substringAfterLast('/') ?: t.str("category"),
            // Tiles without store dates are regular-priced items; their Lidl Plus discount has no week to rank in.
            validFrom = date(t["storeStartDate"]) ?: return null,
            validUntil = date(t["storeEndDate"]) ?: return null,
            url = t.str("canonicalUrl")?.let { "https://www.lidl.nl$it" },
            // The tile's own picture: the small 4:3 rendition, 380 by 285 (the medium one is 772 wide).
            imageUrl = t.str("image"),
        ).cleaned()
    }

    /** The price a Lidl Plus member pays, the price it is compared with and the words that say so. */
    private class MemberPrice(val price: Double, val shelf: Double?, val deal: String, val packSize: String?)

    /**
     * The Lidl Plus price of a tile, when it has one lower than the [shelf] price (or when the tile has no shelf
     * price at all). `regionsPrices` lists prices per region; the six regions share one price id (`regionPriceId`
     * "1") and the tile holds region "1" only, so that is the one read, else the first region listed.
     * [MemberPrice.shelf] is the shelf price, else the price Lidl Plus itself compares with (`oldPrice`).
     * The deal says "met Lidl Plus" after the saving, in the order of the other stores' wording: the shared
     * deal reading ([dev.tobins.mealplanner.pricing.Discounts]) stops at the "·", so the part before it is what
     * is ranked: "25% korting" when Lidl gives a percentage, else "voor 1,59".
     */
    private fun lidlPlus(t: JsonObject, shelf: Double?): MemberPrice? {
        val regions = t["regionsPrices"].obj ?: return null
        val region = (regions["1"] ?: regions.values.firstOrNull()).obj ?: return null
        val member = region["currentLidlPlusPrice"].obj ?: return null
        val offer = member["price"].obj ?: return null
        val price = offer.num("price")?.takeIf { it > 0 } ?: return null
        if (shelf != null && price >= shelf) return null
        val compared = shelf ?: offer.num("oldPrice")?.takeIf { it > price }
        val discount = offer["discount"].obj
        val percent = discount?.num("percentageDiscount")?.let { it.toInt().toString() }
            ?: discount?.str("discountText")?.let { Regex("""^-(\d+)%$""").find(it.trim()) }?.groupValues?.get(1)
        val saving = percent?.let { "$it% korting" } ?: "voor ${"%.2f".format(java.util.Locale.ROOT, price).replace('.', ',')}"
        val words = member.str("lidlPlusText") ?: "met Lidl Plus"
        return MemberPrice(price, compared, "$saving · $words", offer["packaging"].obj?.str("text"))
    }

    private fun date(epochSeconds: JsonElement?): String? =
        (epochSeconds as? JsonPrimitive)?.longOrNull?.let { Instant.ofEpochSecond(it).atZone(SERVER_ZONE).toLocalDate().toString() }
}

/** Decodes the HTML character references used in attribute values; one that names no character is left as it is. */
internal fun htmlUnescape(text: String): String =
    Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);").replace(text) { match ->
        val name = match.groupValues[1]
        when {
            name.startsWith("#x") || name.startsWith("#X") -> character(name.drop(2), 16) ?: match.value
            name.startsWith("#") -> character(name.drop(1), 10) ?: match.value
            else -> when (name) {
                "quot" -> "\""
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "apos" -> "'"
                "nbsp" -> " "
                else -> match.value
            }
        }
    }

/** The character with the code [digits] in [radix], or null where the number is too large or a code point that is no character (a lone surrogate). */
private fun character(digits: String, radix: Int): String? =
    digits.toIntOrNull(radix)?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) }
