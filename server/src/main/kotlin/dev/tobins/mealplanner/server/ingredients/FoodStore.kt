package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.writing

/**
 * What [NevoFoods] reads and writes in the database: the NEVO foods (`Food.sq`) and the NEVO release they came from.
 * Rows in, values out, and no rule. Shared by every account, so it is built once and names none; the account's own
 * ingredients are [IngredientStore]'s.
 */
class FoodStore(private val db: Database) {
    private val q = db.foodQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** Every food, in no particular order. */
    fun all(): List<Food> = q.selectAllFoods().executeAsList().map {
        Food(
            nevoCode = it.nevoCode.toInt(),
            nameNl = it.nameNl,
            nameEn = it.nameEn,
            synonym = it.synonym,
            groupEn = it.groupEn,
            basis = FoodBasis.valueOf(it.basis),
            per100 = Nutrition(it.kcal, it.protein, it.fat, it.saturatedFat, it.carbs, it.sugar, it.fibre, it.sodiumMg),
        )
    }

    fun count(): Int = q.countFoods().executeAsOne().toInt()

    /** The NEVO release of the foods as its file names it, or null before the first import. */
    fun version(): String? = q.selectMeta(VERSION_KEY).executeAsOneOrNull()

    /** Every food goes, before [insert] writes those of a new file. */
    fun deleteAll() = q.deleteAllFoods()

    fun insert(
        nevoCode: Long,
        nameNl: String,
        nameEn: String,
        synonym: String?,
        groupNl: String,
        groupEn: String,
        basis: FoodBasis,
        per100: Nutrition,
    ) = q.insertFood(
        nevoCode = nevoCode,
        nameNl = nameNl,
        nameEn = nameEn,
        synonym = synonym,
        groupNl = groupNl,
        groupEn = groupEn,
        basis = basis.name,
        kcal = per100.kcal, protein = per100.proteinG, fat = per100.fatG, saturatedFat = per100.saturatedFatG,
        carbs = per100.carbsG, sugar = per100.sugarG, fibre = per100.fibreG, sodiumMg = per100.sodiumMg,
    )

    fun setVersion(version: String) = q.upsertMeta(VERSION_KEY, version)

    private companion object {
        const val VERSION_KEY = "nevoVersion"
    }
}
