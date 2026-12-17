package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.db.Recipe
import dev.tobins.mealplanner.server.db.SelectBankPictures
import dev.tobins.mealplanner.server.db.SelectRecentRecipeFoods
import dev.tobins.mealplanner.server.db.SelectSynced
import dev.tobins.mealplanner.server.writing
import dev.tobins.mealplanner.units.Dimension
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * What the recipes' rules read and write in the database for one account: the recipes with their lines, what is
 * stored of their pictures and the account's own photos of them (`Recipe.sq`). Rows in, values out, and no rule of what may change. It is built for the
 * account [userId], so a caller never names one, and every query it runs is of that account only; a recipe's lines are
 * read and written by the recipe's id, which callers read with the account's id first. The rules ([RecipeView],
 * [MyRecipes], [RecipeEdits], [RecipePictures], ...) call it and no query.
 */
class RecipeStore(private val db: Database, private val userId: Long) {
    private val q = db.recipeQueries

    /**
     * Runs [body] in a transaction that holds the write lock ([writing]); inside another one on this thread it joins
     * that one, so a rule that calls another rule's change still makes one transaction of the two.
     */
    fun <T> writing(body: () -> T): T = db.writing(body)

    /** The account's recipe [id], of any source and also the foods of a slot of the plan the app had; null when it has none such. */
    fun byId(id: Long): Recipe? = q.selectById(userId, id).executeAsOneOrNull()

    /**
     * My recipes' rows. SQLDelight gives `selectMine` a type of its own, with `addedAt` not null as its
     * WHERE says; read as [Recipe] rows, they go through the same code as every other recipe.
     */
    fun mine(): List<Recipe> = q.selectMine(userId, ::Recipe).executeAsList()

    /** The bank's rows: the cooking-site recipes still on the site that the account has not added, by title. */
    fun bank(): List<Recipe> = q.selectBank(userId).executeAsList()

    /** The lines of recipe [recipeId], in their order. */
    fun linesOf(recipeId: Long): List<IngredientLine> = q.selectIngredients(recipeId).executeAsList().map {
        IngredientLine(
            amount = it.amount,
            unit = it.unit,
            dimension = it.dimension?.let(Dimension::valueOf),
            baseAmount = it.baseAmount,
            item = it.item,
            group = it.groupName,
            ingredientId = it.ingredientId,
        )
    }

    /** The foods of my recipes' lines saved with one, the recipe saved last first, each as often as a line has it. */
    fun recentFoods(): List<SelectRecentRecipeFoods> = q.selectRecentRecipeFoods(userId).executeAsList()

    /** Recipe [recipeId]'s lines become [lines], in their order, in place of those it had. */
    fun replaceLines(recipeId: Long, lines: List<IngredientLine>) {
        q.deleteIngredients(recipeId)
        lines.forEachIndexed { index, line ->
            q.insertIngredient(recipeId, index.toLong(), line.amount, line.unit, line.dimension?.name, line.baseAmount, line.item, line.group, line.ingredientId)
        }
    }

    /** The bank's recipes, the cooking-site ones still on the site that the account has not added, with what is stored of their pictures. */
    fun bankPictures(): List<SelectBankPictures> = q.selectBankPictures(userId).executeAsList()

    /** The ids of the account's recipes that have a copy of a picture: the files to keep. */
    fun keptPictures(): List<Long> = q.selectKeptPictures(userId).executeAsList()

    /** Stores what recipe [id]'s picture is now: the [hash] of its file, and the [version] of its copy when it has one. */
    fun setPicture(id: Long, hash: String?, version: String?) = q.setPicture(hash, version, userId, id)

    /** The recipes only in the bank forget their pictures; the account's own keep theirs. */
    fun clearBankPictures() = q.clearBankPictures(userId)

    /** Writes a new recipe with these values, without its lines or slots, and gives its id. */
    fun insert(
        source: RecipeSource,
        sourcePath: String?,
        contentHash: String?,
        section: String,
        title: String,
        tags: List<String>,
        servings: Int?,
        instructions: String,
        hasIngredientsBlock: Boolean,
        problems: List<String>,
        kind: RecipeKind,
        addedAt: Instant?,
        inRotation: Boolean,
        minutes: Int? = null,
    ): Long {
        q.insertRecipe(
            userId = userId,
            source = source.name,
            sourcePath = sourcePath,
            contentHash = contentHash,
            section = section,
            title = title,
            tagsJson = Json.encodeToString(tags),
            servings = servings?.toLong(),
            instructions = instructions,
            hasIngredientsBlock = hasIngredientsBlock.toLong(),
            problemsJson = Json.encodeToString(problems),
            kind = kind.name,
            addedAt = addedAt?.toString(),
            inRotation = inRotation.toLong(),
            minutes = minutes?.toLong(),
        )
        return q.lastInsertId().executeAsOne()
    }

    /** One of my recipes [id] gets these values, as saved in the app at [editedAt]; one only in the bank is left as it is. */
    fun updateMine(id: Long, title: String, tags: List<String>, servings: Int, instructions: String, minutes: Int?, editedAt: Instant) {
        q.updateMine(
            title = title,
            tagsJson = Json.encodeToString(tags),
            servings = servings.toLong(),
            instructions = instructions,
            editedAt = editedAt.toString(),
            minutes = minutes?.toLong(),
            userId = userId,
            id = id,
        )
    }

    /** Recipe [id]'s kind and slots. */
    fun setSettings(id: Long, kind: RecipeKind, mealSlots: List<MealSlot>) =
        q.updateSettings(kind.name, Json.encodeToString(mealSlots), userId, id)

    /** Deletes one of my recipes [id] with its lines; one only in the bank stays. */
    fun deleteMine(id: Long) = q.deleteMine(userId, id)

    /** Deletes recipe [id] while it is only in the bank, with its lines; one of mine stays. */
    fun deleteFromBank(id: Long) = q.deleteFromBank(userId, id)

    /** The account's cooking-site recipe of the file at [sourcePath], in the bank or one of mine; null when it has none. */
    fun bySourcePath(sourcePath: String): Recipe? = q.selectBySourcePath(userId, sourcePath).executeAsOneOrNull()

    /**
     * Writes [row], a recipe of this account read before it was deleted, back as it was, with its id; without its lines
     * or picks. A row of another account is refused, so that nothing is ever written under another's id.
     */
    fun restore(row: Recipe) {
        require(row.userId == userId) { "recipe ${row.id} is not this account's" }
        q.restoreRecipe(
            id = row.id, userId = userId, source = row.source, sourcePath = row.sourcePath, contentHash = row.contentHash,
            section = row.section, title = row.title, tagsJson = row.tagsJson, servings = row.servings, instructions = row.instructions,
            hasIngredientsBlock = row.hasIngredientsBlock, problemsJson = row.problemsJson, kind = row.kind,
            mealSlotsJson = row.mealSlotsJson, removedAt = row.removedAt, rating = row.rating, imageSourceHash = row.imageSourceHash,
            imageVersion = row.imageVersion, addedAt = row.addedAt, inRotation = row.inRotation, editedAt = row.editedAt,
            slotFoods = row.slotFoods, minutes = row.minutes,
        )
    }

    /** The account's own photo of its recipe [id], as JPEG bytes; null when it has none, or the recipe is not the account's. */
    fun photoOf(id: Long): ByteArray? = q.selectPhoto(userId, id).executeAsOneOrNull()

    /** How many bytes the account's own photos take, without that of recipe [besides]. */
    fun photoBytesBesides(besides: Long): Long = q.selectPhotoBytes(userId, besides).executeAsOne()

    /** Recipe [id], one of mine, shows [jpeg] as its photo, of [version], in place of any picture it had; changed in the app at [at]. */
    fun setPhoto(id: Long, jpeg: ByteArray, version: String, at: Instant) {
        q.upsertPhoto(jpeg, userId, id)
        q.setOwnPicture(version, at.toString(), userId, id)
    }

    /** Recipe [id], one of mine, shows no picture any more, neither a photo of its own nor the site's; changed in the app at [at]. */
    fun removePicture(id: Long, at: Instant) {
        q.deletePhoto(userId, id)
        q.setOwnPicture(null, at.toString(), userId, id)
    }

    /** Puts back [jpeg] as the photo of recipe [id], brought back after a deletion with what its row says of it already. */
    fun restorePhoto(id: Long, jpeg: ByteArray) = q.upsertPhoto(jpeg, userId, id)

    /**
     * Writes a copy of recipe [id] named [title], made in the app at [addedAt] and in the rotation, without its lines, and gives
     * its id.
     */
    fun copy(id: Long, title: String, addedAt: Instant): Long {
        q.copyRecipe(title = title, addedAt = addedAt.toString(), userId = userId, id = id)
        return q.lastInsertId().executeAsOne()
    }

    fun setRating(id: Long, rating: Int?) = q.setRating(rating?.toLong(), userId, id)

    /** Recipe [id] is one of mine, [inRotation] or not; one added already keeps when it was added. */
    fun addToMine(id: Long, addedAt: Instant, inRotation: Boolean) =
        q.addToMine(addedAt = addedAt.toString(), inRotation = inRotation.toLong(), userId = userId, id = id)

    /** Recipe [id] is back in the bank, and out of the rotation. */
    fun removeFromMine(id: Long) = q.removeFromMine(userId, id)

    fun setInRotation(id: Long, inRotation: Boolean) = q.setInRotation(inRotation.toLong(), userId, id)

    /** Every cooking-site recipe of the account, in the bank, one of mine or removed from the site. */
    fun synced(): List<SelectSynced> = q.selectSynced(userId).executeAsList()

    /** Cooking-site recipe [id] gets the values of its file as it is now, and is on the site again. */
    fun updateSynced(
        id: Long,
        contentHash: String,
        section: String,
        title: String,
        tags: List<String>,
        servings: Int?,
        instructions: String,
        hasIngredientsBlock: Boolean,
        problems: List<String>,
    ) {
        q.updateSynced(
            contentHash = contentHash,
            section = section,
            title = title,
            tagsJson = Json.encodeToString(tags),
            servings = servings?.toLong(),
            instructions = instructions,
            hasIngredientsBlock = hasIngredientsBlock.toLong(),
            problemsJson = Json.encodeToString(problems),
            userId = userId,
            id = id,
        )
    }

    /** Cooking-site recipe [id]'s file left the site at [at]: it is hidden, and its picture forgotten. */
    fun markRemoved(id: Long, at: Instant) = q.markRemoved(at.toString(), userId, id)

    private fun Boolean.toLong() = if (this) 1L else 0L
}
