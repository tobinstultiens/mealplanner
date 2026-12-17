package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.ManyAddedInput
import dev.tobins.mealplanner.api.ManyRotationInput
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.RotationInput
import dev.tobins.mealplanner.api.UsedFood
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.db.Recipe
import dev.tobins.mealplanner.server.ingredients.Catalogue
import java.time.Instant

/**
 * Which of the account's recipes are mine, and changing that. Those from its cooking site start in its bank; the
 * account adds the ones it cooks to "my recipes". Recipes made in the app are always mine. A recipe added from the bank
 * is taken: the account's own copy, edited and deleted as one made in the app, which the sync no longer changes (issue
 * 340). This adds recipes and puts them back in the bank, puts them in the rotation and takes them out, and deletes. See
 * README, "Recipes: the bank, my recipes and the rotation".
 */
class MyRecipes(
    private val store: RecipeStore,
    private val view: RecipeView,
    private val ingredients: Catalogue,
) {
    /**
     * The account's recipe [id], when it is in the bank or one of mine. One whose file left the site
     * while it was only in the bank is as good as not there, as removed recipes were before the bank; so are the foods of
     * a slot of the plan the app had until issue 479 (issue 358), which are no recipe to the person.
     */
    private fun known(id: Long): Recipe =
        ownRecipe(id).takeIf { it.addedAt != null || it.removedAt == null } ?: throw NotFoundException("No recipe with id $id")

    /** The account's recipe [id], from any source, but not the foods of a slot of the plan the app had (issue 358). */
    internal fun ownRecipe(id: Long): Recipe =
        store.byId(id)?.takeIf { it.slotFoods == 0L } ?: throw NotFoundException("No recipe with id $id")

    /**
     * The foods put lately into my recipes (issue 639), newest first and each once, at most [limit]: those of the lines saved
     * with a food of their own, which the account picked, in the recipe saved last first. A line that means a food only
     * through its words (the cooking site's wording) is left out, as [Catalogue.list]'s last unit leaves it out.
     */
    fun recentFoods(limit: Int): List<UsedFood> =
        store.recentFoods().distinctBy { it.ingredientId }.take(limit).map { UsedFood(it.ingredientId!!, it.name) }

    /** The account's recipe [id] as one of mine ([known]); a [ConflictException] while it is only in the bank. */
    fun requireMine(id: Long): Recipe =
        known(id).also { if (it.addedAt == null) throw ConflictException("Add \"${it.title}\" to your recipes first") }

    /** Adds a bank recipe to my recipes, or puts it back in the bank ([changeAdded]); answers it as it is then ([RecipeView.found]). */
    fun setAdded(id: Long, input: AddedInput): RecipeDetail {
        changeAdded(listOf(id), input.added, input.inRotation)
        return view.found(id)
    }

    /** [setAdded] for many recipes at once, answering my recipes as they are then. */
    fun setAdded(input: ManyAddedInput): List<RecipeSummary> {
        changeAdded(input.ids, input.added, input.inRotation)
        return view.list()
    }

    /** Puts one of my recipes in the rotation or takes it out ([changeRotation]); answers it as it is then ([RecipeView.found]). */
    fun setRotation(id: Long, input: RotationInput): RecipeDetail {
        changeRotation(listOf(id), input.inRotation)
        return view.found(id)
    }

    /** [setRotation] for many recipes at once, answering my recipes as they are then. */
    fun setRotation(input: ManyRotationInput): List<RecipeSummary> {
        changeRotation(input.ids, input.inRotation)
        return view.list()
    }

    /**
     * Adds [ids] to my recipes, [inRotation] or not, or puts them back in the bank: all of them, or none
     * when one cannot be (not the account's: 404; [requireRemovable]: 409). Adding
     * one that is added keeps when it was added and sets its rotation; putting back one that is in the
     * bank changes nothing. What is added gets its exact-name ingredients linked, as after a sync; that
     * runs after the change, as it reads every NEVO food and the write lock is everyone's.
     */
    private fun changeAdded(ids: Collection<Long>, added: Boolean, inRotation: Boolean) {
        store.writing {
            val rows = ids.distinct().map(::known)
            if (added) {
                val now = Instant.now()
                rows.forEach { store.addToMine(it.id, addedAt = now, inRotation = inRotation) }
            } else {
                val mine = rows.filter { it.addedAt != null }
                mine.forEach(::requireRemovable)
                mine.forEach { store.removeFromMine(it.id) }
            }
        }
        if (added) ingredients.autoLink()
    }

    /** Puts [ids], all of them mine, in the rotation or takes them out; none when one of them is not mine. */
    private fun changeRotation(ids: Collection<Long>, inRotation: Boolean) = store.writing {
        val rows = ids.distinct().map(::requireMine)
        rows.forEach { store.setInRotation(it.id, inRotation) }
    }

    /**
     * Refuses to put [row] back in the bank when it has none to go back to. A recipe made in the app has no
     * bank: it is deleted ([delete]), which putting back never does on its own. Nor has a
     * taken one saved in the app since (issue 340): in the bank the next sync would make it the site's file
     * again, and what was changed would be lost without a word.
     */
    private fun requireRemovable(row: Recipe) {
        if (row.source != RecipeSource.COOKING_SITE.name) {
            throw ConflictException("\"${row.title}\" was made in the app, so it has no bank to go back to: delete it instead")
        }
        if (row.editedAt != null) {
            throw ConflictException("\"${row.title}\" was changed in the app, so it is no longer the cooking site's: delete it instead")
        }
    }

    /**
     * Deletes one of my recipes ([requireMine]), also one taken from the cooking site: the site's file is then in the bank
     * again after the next sync, as a file the account never took. A bank recipe is the site's and is not deleted (409).
     * Its picks go with it (`weekPick`'s ON DELETE CASCADE), and the log's servings of them stay. The route deletes its
     * picture too ([RecipePictures.forget]).
     */
    fun delete(id: Long): Unit = store.writing {
        requireMine(id)
        store.deleteMine(id)
    }
}
