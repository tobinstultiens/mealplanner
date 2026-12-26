package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingAlwaysInput
import dev.tobins.mealplanner.api.ShoppingCheck
import dev.tobins.mealplanner.api.ShoppingExtraInput
import dev.tobins.mealplanner.api.ShoppingGroup
import dev.tobins.mealplanner.api.ShoppingMeasure
import dev.tobins.mealplanner.api.ShoppingPacks
import dev.tobins.mealplanner.api.ShoppingProduct
import dev.tobins.mealplanner.api.ShoppingProductInput
import dev.tobins.mealplanner.api.ShoppingRest
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.api.ShoppingRowKey
import dev.tobins.mealplanner.api.ShoppingSeasoning
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.StockUpSuggestion
import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.FakeBackend.Refusal
import dev.tobins.mealplanner.app.ingredients.sampleAh
import dev.tobins.mealplanner.app.ingredients.sampleJumbo
import dev.tobins.mealplanner.shopping.BuyingUnit
import dev.tobins.mealplanner.shopping.MILLILITRES
import dev.tobins.mealplanner.shopping.ShopSection
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/*
 * The shopping list's part of [FakeBackend]: the week's list of the picks with what the account ticked and added since it
 * started, and the suggestions to stock up on that are not on it yet. The dinners picked are the chicken thighs, the chickpea
 * salad and the oats of the sample week, so the rows name recipes the other screens know.
 */

private const val CHICKEN = "Slow-cooked chicken thighs with coconut, lemon and spinach"
private const val CHICKPEA = "Chickpea salad with feta and roasted peppers"
private const val OATS = "Overnight oats with blueberries"

/** The deal of [store] as the server sends it: the offer, valid this week, with the share of the regular price it takes off. */
private fun deal(store: Store, title: String, deal: String, price: Double, paidShare: Double, ingredientName: String? = null) =
    Offer(store, title, deal, price, null, null, null, "2026-11-16", "2026-11-22", paidShare = paidShare, ingredientName = ingredientName)

/**
 * What the picks need as the server groups it: a card per store with an offer, in the order of [Store], then "Any store". Each
 * row of a food has the word the night asks the stores for it (issue 683), and a food with a product taken for it
 * ([FakeBackend.shoppingProducts]) goes by that product, under its store and without the week's offer.
 *
 * The rows cover what there is to pick up (issue 783): pieces alone (the peppers), several packs with more than is needed
 * (the chicken) and just enough (the feta), one pack (the oats) and no known pack (the spinach).
 */
private fun FakeBackend.pickedRows(): List<ShoppingRow> {
    fun row(key: String, name: String, section: String, recipes: List<String>, word: String, grams: Double? = null, pieces: Double? = null, offer: Offer? = null, saving: Double? = null, pickUp: ShoppingPacks? = null): ShoppingRow {
        val id = key.removePrefix("i").toLong()
        val product = shoppingProducts[id]
        val leftAtHome = shoppingAlways[id] == ShoppingAlways.AT_HOME && key !in shoppingChecked
        return ShoppingRow(
            key, name, section, grams = grams, pieces = pieces, recipes = recipes, checked = key in shoppingChecked,
            offer = offer.takeIf { product == null }, saving = saving.takeIf { product == null }, product = product, compareWord = word,
            pickUp = pickUp.takeIf { product == null }, allPieces = pieces != null && grams == null,
            atHome = leftAtHome && id !in toBuy, addedToBuy = leftAtHome && id in toBuy, always = shoppingAlways[id],
        )
    }
    return listOf(
        row("i9", "Red bell pepper", ShopSection.FRUIT_VEG.title, listOf(CHICKPEA), "rode paprika", pieces = 4.0, offer = deal(Store.AH, "Rode paprika 500 g", "25% korting", 2.24, 0.75), saving = 0.75),
        row("i1", "Chicken thigh fillet", ShopSection.MEAT.title, listOf(CHICKEN), "kipdijfilet", grams = 1400.0, offer = deal(Store.JUMBO, "Kipdijfilet 600 g", "2 voor 9,00", 4.50, 0.75), saving = 3.50, pickUp = ShoppingPacks(3, "600 g")),
        row("i2", "Feta", ShopSection.DAIRY.title, listOf(CHICKPEA), "feta", grams = 400.0, offer = deal(Store.LIDL, "Griekse feta 200 g", "1+1 gratis", 1.79, 0.5), saving = 2.30, pickUp = ShoppingPacks(2, "200 g")),
        row("i8", "Spinach", ShopSection.FRUIT_VEG.title, listOf(CHICKEN), "spinazie", grams = 430.0),
        row("i6", "Rolled oats", ShopSection.BREAKFAST.title, listOf(OATS, CHICKPEA), "havermout", grams = 350.0, pickUp = ShoppingPacks(1, "500 g")),
    )
}

/**
 * Rows of what nobody asks for in grams (issue 793), in place of the others ([FakeBackend.buyingWords]): a tin and a drink
 * without a known pack, and cloves of garlic and millilitres of milk under their packs.
 */
private fun FakeBackend.wordRows(): List<ShoppingRow> {
    fun row(id: Long, name: String, section: ShopSection, measure: ShoppingMeasure, grams: Double, pack: String? = null, packMl: Double? = null) = ShoppingRow(
        "i$id", name, section.title, neededMillilitres = packMl, grams = grams, recipes = listOf(CHICKEN), checked = "i$id" in shoppingChecked,
        compareWord = name.lowercase(), pickUp = pack?.let { ShoppingPacks(1, it) }, measure = measure,
    )
    return listOf(
        row(51, "Garlic", ShopSection.FRUIT_VEG, ShoppingMeasure(5.0, BuyingUnit.CLOVE.key), 20.0, "100 g"),
        row(52, "Milk", ShopSection.DAIRY, ShoppingMeasure(80.0, MILLILITRES), 82.4, "1 l", packMl = 80.0),
        row(53, "Sweetcorn (canned)", ShopSection.TINS, ShoppingMeasure(1.0, BuyingUnit.CAN.key), 150.0),
        row(54, "Red wine", ShopSection.DRINKS, ShoppingMeasure(150.0, MILLILITRES, drink = true), 150.0),
    )
}

/**
 * Rows ticked before the picks came to need more (issue 816), in place of the others ([FakeBackend.grownNeeds]): a weight,
 * pieces, cloves, packs, packs of a taken product, and one of which nobody can tell how much more. The oat milk is covered by
 * the litre that was bought.
 */
private fun FakeBackend.grownRows(): List<ShoppingRow> {
    fun ShoppingRow.with(rest: ShoppingRest?): ShoppingRow {
        val ticked = key !in shoppingUnticked
        return copy(checked = ticked, stillToBuy = rest.takeIf { ticked && key !in restBought }, compareWord = name.lowercase())
    }
    fun row(id: Long, name: String, section: ShopSection, vararg recipes: String) = ShoppingRow("i$id", name, section.title, recipes = recipes.toList())
    val wraps = ShoppingProduct(Store.AH, "441215", "AH Protein wraps", "6 stuks", 2.49, "2026-11-18T09:00:00Z", packs = 3, price = 7.47)
    return listOf(
        row(61, "Tomato", ShopSection.FRUIT_VEG, CHICKEN, CHICKPEA).copy(grams = 2000.0, boughtGrams = 1200.0).with(ShoppingRest(grams = 800.0)),
        row(62, "Lime", ShopSection.FRUIT_VEG, CHICKEN).copy(pieces = 3.0, allPieces = true, boughtPieces = 2.0).with(ShoppingRest(pieces = 1.0)),
        row(63, "Garlic", ShopSection.FRUIT_VEG, CHICKEN).copy(grams = 20.0, measure = ShoppingMeasure(4.0, BuyingUnit.CLOVE.key)).with(ShoppingRest(measure = ShoppingMeasure(2.0, BuyingUnit.CLOVE.key))),
        row(64, "Kale", ShopSection.FRUIT_VEG, CHICKPEA).copy(knownGrams = 200.0, pieces = 2.0, otherAmounts = listOf("2 bag")).with(ShoppingRest()),
        row(65, "Milk", ShopSection.DAIRY, CHICKEN, OATS).copy(grams = 1339.0, neededMillilitres = 1300.0, pickUp = ShoppingPacks(2, "1 l"), offer = deal(Store.JUMBO, "Halfvolle melk 1 l", "25% korting", 0.99, 0.75)).with(ShoppingRest(pickUp = ShoppingPacks(1, "1 l"))),
        row(66, "Oat milk", ShopSection.DAIRY, OATS).copy(grams = 650.0, neededMillilitres = 650.0, pickUp = ShoppingPacks(1, "1 l")).with(null),
        row(67, "Tortilla wraps", ShopSection.BREAD, CHICKPEA).copy(pieces = 14.0, allPieces = true, pickUp = ShoppingPacks(3, "6 stuks"), product = wraps).with(ShoppingRest(pickUp = ShoppingPacks(1, "6 stuks"))),
    )
}

/**
 * The pinches of the picks ([FakeBackend.pinches]) as rows: each at home until it is put on the list as to buy or ticked. The
 * garam masala only seasons, so it is a row only then ([seasonings] names it otherwise). The soy sauce is on offer at Jumbo.
 */
private fun FakeBackend.pinchRows(): List<ShoppingRow> {
    if (!pinches) return emptyList()
    fun row(id: Long, name: String, section: ShopSection, recipes: List<String>, grams: Double? = null, pack: String? = null, offer: Offer? = null, saving: Double? = null, packMl: Double? = null): ShoppingRow {
        val ticked = "i$id" in shoppingChecked
        val always = shoppingAlways[id]
        val leftAtHome = !ticked && always != ShoppingAlways.BUY
        return ShoppingRow(
            "i$id", name, section.title, grams = grams, recipes = recipes, checked = ticked, offer = offer, saving = saving,
            compareWord = name.lowercase(), atHome = leftAtHome && id !in toBuy, addedToBuy = leftAtHome && id in toBuy, always = always, pickUp = pack?.let { ShoppingPacks(1, it) }, neededMillilitres = packMl,
        )
    }
    return listOfNotNull(
        row(41, "Soy sauce, less salt", ShopSection.SAUCES, listOf(CHICKEN), 30.0, "150 ml", deal(Store.JUMBO, "Sojasaus 150 ml", "1+1 gratis", 1.35, 0.5), 0.27, packMl = 30.0),
        row(42, "Black pepper", ShopSection.SAUCES, listOf(CHICKEN, CHICKPEA), 1.0, "50 g"),
        row(44, "Garam masala", ShopSection.SAUCES, listOf(CHICKEN)).takeIf { masalaIsRow },
        row(43, "Sugar", ShopSection.BAKING, listOf(CHICKPEA), 2.0, "1 kg"),
    )
}

/** 50 g of light mayo, a line linked to no food (issue 795). */
private val unlinkedRow = ShoppingRow("t:light mayo", "Light mayo", ShopSection.OTHER.title, grams = 50.0, recipes = listOf(CHICKPEA))

/** [rows] with [unlinkedRow] when the picks need it: its own row, or once its text is linked the food's, joined with the row the food has. */
private fun FakeBackend.withUnlinkedLine(rows: List<ShoppingRow>): List<ShoppingRow> {
    if (!unlinkedLine) return rows
    val food = linkedTexts["light mayo"] ?: return rows + unlinkedRow.copy(checked = unlinkedRow.key in shoppingChecked)
    val own = rows.firstOrNull { it.key == "i$food" }
        ?: return rows + unlinkedRow.copy(key = "i$food", name = catalogue.single { it.id == food }.name, category = ShopSection.SAUCES.title, checked = "i$food" in shoppingChecked)
    return rows.map { if (it == own) own.copy(grams = own.grams?.plus(50.0), recipes = own.recipes + CHICKPEA) else it }
}

/** Whether the garam masala is a row to buy: put on this week's list, or always bought. */
private val FakeBackend.masalaIsRow: Boolean get() = 44L in toBuy || shoppingAlways[44L] == ShoppingAlways.BUY

/** The product the list takes for a food from the comparison's sample products, as the server makes it: two packs for the row. */
internal fun sampleShoppingProduct(store: Store, id: String): ShoppingProduct? =
    (sampleAh + sampleJumbo).firstOrNull { it.store == store && it.id == id }?.let { compared ->
        ShoppingProduct(
            compared.store, compared.id, compared.name, compared.packSize, compared.priceEur, "2026-11-18T09:00:00Z",
            packs = 2, price = compared.priceEur?.times(2), imageUrl = compared.imageUrl,
        )
    }

/** What a row costs by its key, at its offer and without one ([FakeBackend.prices]): euros, whether that is about, and whose price it is. */
private class Cost(val euros: Double, val store: Store? = Store.AH, val about: Boolean = false)

private val offerCosts = mapOf("i9" to Cost(2.24, about = true), "i1" to Cost(15.0), "i2" to Cost(3.58, Store.LIDL), "i65" to Cost(1.98, Store.JUMBO))

/** Not in it are the spinach, which has no price, as own items have none. The soy sauce's one pack does not meet Jumbo's "1+1 gratis". */
private val regularCosts = mapOf(
    "i9" to Cost(2.99, about = true), "i1" to Cost(18.0), "i2" to Cost(5.18), "i6" to Cost(1.29), "i41" to Cost(2.69), "i43" to Cost(1.19), "i42" to Cost(1.99),
    "i61" to Cost(5.98, about = true), "i62" to Cost(1.35, store = null, about = true), "i65" to Cost(2.58), "i66" to Cost(1.79),
)

/** The row with what it costs as the server says it: a taken product's price, else its offer's, else the regular one; none for what is not to buy. */
private fun ShoppingRow.priced(): ShoppingRow {
    if (atHome || noLongerNeeded) return this
    product?.let { return copy(price = it.price, priceAbout = it.packs == null, priceStore = it.store) }
    val cost = offerCosts[key].takeIf { offer != null } ?: regularCosts[key] ?: return this
    return copy(price = cost.euros, priceAbout = cost.about, priceStore = cost.store)
}

/** The list of [weekStart] as the server answers it now: the rows grouped, the own items last, what is suggested left. */
internal fun FakeBackend.weekShopping(weekStart: String): WeekShopping {
    if (emptyWeek) return WeekShopping(weekStart, emptyList())
    val picked = withUnlinkedLine(if (grownNeeds) grownRows() else if (buyingWords) wordRows() else pickedRows())
    val rows = ((if (onlyPinches) emptyList() else picked) + pinchRows() + ownItems.map { it.copy(checked = it.key in shoppingChecked) })
        .map { row -> if (row.offer == null || row.offer?.store in stops) row else row.copy(offer = null, offerElsewhere = row.offer, saving = null) }
        .map { if (prices) it.priced() else it }
    val groups = (Store.entries + null).mapNotNull { store ->
        val inGroup = rows.filter { (it.product?.store ?: it.offer?.store) == store }
        if (inGroup.isEmpty()) null else ShoppingGroup(store, inGroup, saving = inGroup.sumOf { it.saving ?: 0.0 })
    }
    return WeekShopping(
        weekStart,
        groups,
        saving = groups.sumOf { it.saving },
        stockUp = suggestions.filter { it.ingredientId !in stockedUp },
        seasonings = if (pinches && !masalaIsRow) listOf(ShoppingSeasoning(44, "Garam masala", listOf(CHICKEN), shoppingAlways[44L])) else emptyList(),
    )
}

/** What the account eats often and is on offer: the suggestions to stock up on. */
internal val FakeBackend.suggestions: List<StockUpSuggestion>
    get() = if (emptyWeek) emptyList() else listOf(
        StockUpSuggestion(31, "Skyr, plain, 500 g", 19, 30, deal(Store.AH, "AH Skyr naturel 500 g", "2 voor 3,00", 1.50, 0.7)),
        StockUpSuggestion(32, "Rolled oats, 1 kg", 17, 30, deal(Store.LIDL, "Havermout 1 kg", "30% korting", 1.05, 0.7)),
        StockUpSuggestion(33, "Protein bar, caramel", 14, 30, deal(Store.JUMBO, "Proteïnereep caramel", "25% korting", 1.89, 0.75)),
    )

/** The shopping routes: the list, a tick, an own item, a suggestion or a food at home put on the list. Each change is noted in [FakeBackend.changes] and answers the list. */
internal fun FakeBackend.shoppingRoute(method: String, parts: List<String>, sent: String): String? {
    val week = parts.getOrNull(2) ?: return null
    when {
        method == "PUT" && parts.size == 3 -> {
            val check = json.decodeFromString<ShoppingCheck>(sent)
            if (check.checked) shoppingChecked += check.key else shoppingChecked -= check.key
            if (check.checked) shoppingUnticked -= check.key else shoppingUnticked += check.key
            changes += "PUT /api/shopping/$week $sent"
        }
        method == "PUT" && parts.getOrNull(3) == "again" -> {
            restBought += json.decodeFromString<ShoppingRowKey>(sent).key
            changes += "PUT /api/shopping/$week/again $sent"
        }
        method == "POST" && parts.getOrNull(3) == "extras" -> {
            val name = json.decodeFromString<ShoppingExtraInput>(sent).name
            ownItems += ShoppingRow("x:${ownItems.size + 1}", name, "Other")
            changes += "POST /api/shopping/$week/extras $sent"
        }
        method == "DELETE" && parts.getOrNull(3) == "extras" -> {
            val key = "x:${parts[4]}"
            ownItems.removeIf { it.key == key }
            shoppingChecked -= key
            changes += "DELETE /api/shopping/$week/extras/${parts[4]}"
        }
        method == "PUT" && parts.getOrNull(3) == "stock-up" -> {
            val id = parts[4].toLong()
            val suggestion = suggestions.firstOrNull { it.ingredientId == id && id !in stockedUp } ?: throw Refusal(409, "Not suggested")
            stockedUp += id
            ownItems += ShoppingRow("x:${ownItems.size + 1}", suggestion.name, "Other", offer = suggestion.offer)
            changes += "PUT /api/shopping/$week/stock-up/$id"
        }
        parts.getOrNull(3) == "to-buy" -> {
            val id = parts[4].toLong()
            if (method == "PUT") toBuy += id else toBuy -= id
            changes += "$method /api/shopping/$week/to-buy/$id"
        }
        parts.getOrNull(3) == "always" -> {
            val id = parts[4].toLong()
            if (method == "PUT") {
                val always = json.decodeFromString<ShoppingAlwaysInput>(sent).always
                if (shoppingAlways.put(id, always) != always && always == ShoppingAlways.AT_HOME) toBuy -= id
            } else {
                shoppingAlways.remove(id)
            }
            changes += "$method /api/shopping/$week/always/$id $sent".trim()
        }
        method == "PUT" && parts.getOrNull(3) == "product" -> {
            val input = json.decodeFromString<ShoppingProductInput>(sent)
            shoppingProducts[parts[4].toLong()] = sampleShoppingProduct(input.store, input.id) ?: throw Refusal(404, "No such product")
            changes += "PUT /api/shopping/$week/product/${parts[4]} $sent"
        }
        method == "DELETE" && parts.getOrNull(3) == "product" -> {
            shoppingProducts.remove(parts[4].toLong())
            changes += "DELETE /api/shopping/$week/product/${parts[4]}"
        }
        method != "GET" -> return null
    }
    return json.encodeToString(weekShopping(week))
}
