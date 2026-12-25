package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.IngredientAlias
import dev.tobins.mealplanner.server.db.SelectExcludedMatches
import dev.tobins.mealplanner.server.db.SelectLinkedUnits
import dev.tobins.mealplanner.server.db.SelectMyLines
import dev.tobins.mealplanner.server.db.SelectProductFoods
import dev.tobins.mealplanner.server.db.SelectSectionsByHand
import dev.tobins.mealplanner.server.db.SelectChecksOfKey
import dev.tobins.mealplanner.server.db.SelectTextChecks
import dev.tobins.mealplanner.server.writing
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.server.db.Ingredient as IngredientRow
import dev.tobins.mealplanner.server.db.IngredientPortion as PortionRow

/**
 * What the ingredients' rules read and write in the database for one account: the ingredients with their portions,
 * labels and marks, and the links from line texts to them (`Ingredient.sq`); the lines of my recipes those links are
 * for; the offers the account said are not an ingredient (`OfferExclusion.sq`, which the offers match by); and the
 * ticks of the shopping list's text rows, which move with a text that gets linked (`Shopping.sq`). Rows in, values out,
 * and no rule. It is built for the account [userId], so a caller never names one, and every query it runs is of that
 * account only. The rules ([Catalogue], [IngredientEdits], [TextMappings]) call it and no query. The NEVO foods,
 * shared by every account, are [FoodStore]'s.
 */
class IngredientStore(private val db: Database, private val userId: Long) {
    private val q = db.ingredientQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a rule that calls another rule's change still makes one transaction of the two.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's ingredients, by name. */
    fun all(): List<IngredientRow> = q.selectAllIngredients(userId).executeAsList()

    /** The account's ingredient [id]; null when it has none such. */
    fun ingredient(id: Long): IngredientRow? = q.selectIngredient(userId, id).executeAsOneOrNull()

    /** The account's first ingredient of NEVO food [nevoCode]; null when it has none. */
    fun byNevoCode(nevoCode: Int): IngredientRow? = q.selectIngredientByNevoCode(userId, nevoCode.toLong()).executeAsOneOrNull()

    /** The account's ingredient named exactly [name]; null when it has none. */
    fun byName(name: String): IngredientRow? = q.selectIngredientByName(userId, name).executeAsOneOrNull()

    /** The account's food saved with [barcode] (issue 523); null when it has none. */
    fun byBarcode(barcode: String): IngredientRow? = q.selectIngredientByBarcode(userId, barcode).executeAsOneOrNull()

    /** The account's first food whose label came from [source] (`off:<barcode>`, `ah:<id>`), changed by hand or not; null for none. */
    fun byLabelSource(source: String): IngredientRow? = q.selectIngredientByLabelSource(userId, source).executeAsOneOrNull()

    /** The account's foods with a label's source or a barcode, a row per barcode, the first made first ([ProductFoods]). */
    fun productFoods(): List<SelectProductFoods> = q.selectProductFoods(userId).executeAsList()

    /** Makes [barcode] the account's barcode of ingredient [id], whichever food had it before. */
    fun setBarcode(id: Long, barcode: String) = q.setBarcode(barcode, userId, id)

    /** Writes a new ingredient with these values, without its label or portions, and gives its id. */
    fun insert(
        name: String,
        nevoCode: Int?,
        gramsPerPiece: Double?,
        gramsPerMl: Double?,
        category: String?,
        pricePerKg: Double?,
        isStaple: Boolean,
        negligible: Boolean,
    ): Long {
        q.insertIngredient(
            userId, name, nevoCode?.toLong(), gramsPerPiece, gramsPerMl, category, pricePerKg, if (isStaple) 1 else 0, if (negligible) 1 else 0,
        )
        return q.lastIngredientId().executeAsOne()
    }

    /** Ingredient [id] gets these values; its label, portions and marks stay as they are. */
    fun update(
        id: Long,
        name: String,
        nevoCode: Int?,
        gramsPerPiece: Double?,
        gramsPerMl: Double?,
        category: String?,
        pricePerKg: Double?,
        isStaple: Boolean,
        negligible: Boolean,
    ) = q.updateIngredient(
        name, nevoCode?.toLong(), gramsPerPiece, gramsPerMl, category, pricePerKg, if (isStaple) 1 else 0, if (negligible) 1 else 0, userId, id,
    )

    /** Ingredient [id]'s own label: its [basis], its values [per100] and its [source]; all null for none. */
    fun setLabel(id: Long, basis: FoodBasis?, per100: Nutrition?, source: String?) = q.setLabel(
        basis?.name, per100?.kcal, per100?.proteinG, per100?.fatG, per100?.saturatedFatG, per100?.carbsG,
        per100?.sugarG, per100?.fibreG, per100?.sodiumMg, source, userId, id,
    )

    /** The portions of the account's ingredients, those removed too, by ingredient and in their order. */
    fun portions(): List<PortionRow> = q.selectPortions(userId).executeAsList()

    /** The portions of ingredient [id], those removed too, in their order. */
    fun portionsOf(id: Long): List<PortionRow> = q.selectPortionsOf(userId, id).executeAsList()

    /** Every portion of ingredient [id] is marked removed, before [insertPortion] and [keepPortion] put back those it keeps. */
    fun removePortions(id: Long) = q.removePortions(userId, id)

    /** A portion new to ingredient [id], keyed [key], at [position]; one with that key there already stays as it is. */
    fun insertPortion(id: Long, key: String, name: String, grams: Double?, ml: Double?, position: Long) =
        q.insertPortion(key, name, grams, ml, position, userId, id)

    /** Ingredient [id]'s portion keyed [key] gets these values and is no longer removed. */
    fun keepPortion(id: Long, key: String, name: String, grams: Double?, ml: Double?, position: Long) =
        q.keepPortion(name, grams, ml, position, userId, id, key)

    /** The ingredients whose shop section the account set by hand, with it as stored. */
    fun sectionsByHand(): List<SelectSectionsByHand> = q.selectSectionsByHand(userId).executeAsList()

    fun setSection(id: Long, section: ShopSection?) = q.setSection(section?.name, userId, id)

    /** The ids of the ingredients marked as a staple. */
    fun staples(): List<Long> = q.selectStaples(userId).executeAsList()

    /** Ingredient [id] is no staple any more. */
    fun clearStaple(id: Long) = q.clearStaple(userId, id)

    /** The account's links from a line text (normalised) to an ingredient. */
    fun aliases(): List<IngredientAlias> = q.selectAliases(userId).executeAsList()

    /** [text] means ingredient [id], in place of what it meant. */
    fun setAlias(text: String, id: Long) = q.upsertAlias(userId, text, id)

    /** [text] means ingredient [id], unless it means one already. */
    fun addAlias(text: String, id: Long) = q.insertAliasIfAbsent(userId, text, id)

    fun deleteAlias(text: String) = q.deleteAlias(userId, text)

    /** Every line of my recipes, with its recipe's title. */
    fun myLines(): List<SelectMyLines> = q.selectMyLines(userId).executeAsList()

    /**
     * The unit of each line saved with an ingredient of its own, in my recipes, the foods of the plan's slots and the
     * log of what was eaten, the one saved last at the end.
     */
    fun linkedUnits(): List<SelectLinkedUnits> = q.selectLinkedUnits(userId).executeAsList()

    /** The offers the account said are not the ingredient they were matched with. */
    fun excludedMatches(): List<SelectExcludedMatches> = db.offerExclusionQueries.selectExcludedMatches(userId).executeAsList()

    /** The ticks of the shopping list's text rows (`t:<text>`), in any week. */
    fun textTicks(): List<SelectTextChecks> = db.shoppingQueries.selectTextChecks(userId).executeAsList()

    /** The ticks of the shopping list's row [key], in any week, with the name each remembers. */
    fun ticksOf(key: String): List<SelectChecksOfKey> = db.shoppingQueries.selectChecksOfKey(userId, key).executeAsList()

    /** The tick of row [from] in the week starting [week] moves to row [to]; where [to] has a tick already, both stay. */
    fun moveTick(week: String, from: String, to: String) = db.shoppingQueries.moveCheck(to, userId, week, from)
}
