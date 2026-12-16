package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeSource
import dev.tobins.mealplanner.api.Routines
import dev.tobins.mealplanner.api.ToppingInput
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.db.Recipe
import dev.tobins.mealplanner.server.db.SelectPlanPicksOfRecipe
import dev.tobins.mealplanner.server.db.SelectWeekPicksOfRecipe
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * What deleting a recipe took away (issue 535), kept so that Undo can put it back as it was: its row with its rating, kind,
 * rotation and picture, its lines and toppings, the planning screen's rows of it, the week's picks of it with the servings
 * the log has eaten of each, and the routines it was pinned as. Deleting the recipe takes all of these: the lines, toppings
 * and picks go with its row (ON DELETE CASCADE), the log's servings point at no pick then, and the routines are unpinned.
 */
internal class KeptRecipe(
    val row: Recipe,
    val lines: List<IngredientLine>,
    val toppings: List<ToppingInput>,
    val planPicks: List<SelectPlanPicksOfRecipe>,
    /** Each pick with the ids of the log's entries that were servings of it. */
    val picks: List<Pair<SelectWeekPicksOfRecipe, List<Long>>>,
    val routines: Routines,
)

/**
 * The recipes deleted in the last [window] on this server, of every account, kept in memory for Undo (issue 535). The app
 * offers Undo for a few seconds; the window is longer, for a slow answer or a phone turned meanwhile, and short enough that
 * nothing deleted is held on to. A restart of the server forgets them all: an Undo after one is answered as a late one.
 * Built once for the server, as the prices are; each account reaches only its own through [of].
 */
class DeletedRecipes(
    private val window: Duration = WINDOW,
    private val now: () -> Instant = Instant::now,
) {
    /** What each deletion kept, by account and recipe, with when it was deleted: Undo is offered for [window] from then. */
    private val kept = ConcurrentHashMap<Pair<Long, Long>, Pair<KeptRecipe, Instant>>()

    /** The recipes deleted by account [userId] alone: another account's are not there for it. */
    fun of(userId: Long): Of = Of(userId)

    inner class Of internal constructor(private val userId: Long) {
        /** Keeps [recipe], deleted [at] (now, or when a failed Undo took it), for Undo; those deleted before the window are let go. */
        internal fun keep(recipe: KeptRecipe, at: Instant = now()) {
            val oldest = now() - window
            kept.values.removeIf { (_, deleted) -> deleted < oldest }
            kept[userId to recipe.row.id] = recipe to at
        }

        /** Takes away what deleting recipe [id] kept, so that only one Undo gets it; null when there is none, or it is too late. */
        internal fun take(id: Long): Pair<KeptRecipe, Instant>? = kept.remove(userId to id)?.takeIf { (_, at) -> at >= now() - window }
    }

    companion object {
        /** How long a deleted recipe can be brought back. */
        val WINDOW: Duration = Duration.ofMinutes(5)
    }
}

/**
 * Deleting one of my recipes so that Undo can bring it back, and bringing it back (issue 535). The route of the released
 * app (`DELETE /api/recipes/{id}`, [MyRecipes.delete]) deletes for good and stays as it was; these are routes of their own.
 *
 * A recipe taken from the cooking site and not changed in the app goes back to the bank at once, as the same recipe with
 * the same id, out of the rotation; one changed in the app is deleted, and the site's file is in the bank again after the next
 * sync, as before. Either way what deleting took is [kept] for a few minutes ([DeletedRecipes]), and [restore] writes it back
 * with the recipe's own id: what still points at that id (the plan's past meals) finds it again. Only the account that
 * deleted can bring it back, only once, and only what that deletion took.
 */
class RecipeDeletions(
    private val store: RecipeStore,
    private val pickStore: PickStore,
    private val mine: MyRecipes,
    private val view: RecipeView,
    private val kept: DeletedRecipes.Of,
) {
    /**
     * Deletes one of my recipes [id] as [MyRecipes.delete] does (another account's: 404; one only in the bank or planned:
     * 409), keeping what it takes for [restore]; one that goes back to the bank ([toBank]) is in it again at once.
     */
    fun delete(id: Long): DeletedRecipe {
        val recipe = store.writing {
            val row = mine.requireMine(id)
            val recipe = KeptRecipe(
                row = row,
                lines = store.linesOf(id),
                toppings = store.toppings(id).map { ToppingInput(it.ingredientId, it.grams) },
                planPicks = store.planPicksOf(id),
                picks = pickStore.picksOf(id).map { it to pickStore.servingsOf(it.id) },
                routines = store.routines(),
            )
            mine.delete(id)
            if (row.toBank()) write(row.copy(addedAt = null, inRotation = 0L, standardMeal = 0L), recipe)
            recipe
        }
        // Kept once the deletion is stored: an Undo cannot come before its answer.
        kept.keep(recipe)
        return DeletedRecipe(id, recipe.row.title, recipe.row.toBank())
    }

    /**
     * Brings back recipe [id] as deleting it found it, picks and routines included, and answers it. Nothing to bring back
     * (never deleted with Undo, another account's, brought back already, or deleted longer ago than the window) is a 404, as
     * a recipe that is not the account's is. When it cannot go back (it was added to my recipes from the bank again since,
     * [makeRoom]) that is a 409, and what was kept stays for the rest of the window.
     */
    fun restore(id: Long): RecipeDetail {
        val (recipe, deletedAt) = kept.take(id) ?: throw NotFoundException("Recipe $id cannot be brought back: it was not deleted just now")
        try {
            store.writing {
                makeRoom(recipe.row)
                write(recipe.row, recipe)
                recipe.planPicks.forEach { store.restorePlanPick(id, it) }
                recipe.picks.forEach { (pick, servings) -> pickStore.restore(id, pick, servings) }
                pinAgain(id, recipe.routines)
            }
        } catch (e: Exception) {
            kept.keep(recipe, deletedAt)
            throw e
        }
        return view.found(id)
    }

    /**
     * Takes out of the bank what stands where the recipe goes back: the recipe itself as it went back to the bank, or the
     * site's file the sync brought in again since. Either is the site's file only. Added to my recipes again since, it is
     * the account's again, and the recipe is not brought back over it (409).
     */
    private fun makeRoom(row: Recipe) {
        val inTheWay = listOfNotNull(store.byId(row.id), row.sourcePath?.let(store::bySourcePath)).distinctBy { it.id }
        inTheWay.firstOrNull { it.addedAt != null }?.let {
            throw ConflictException("\"${it.title}\" is one of your recipes again, so the deleted one cannot come back")
        }
        inTheWay.forEach { store.deleteFromBank(it.id) }
    }

    /** Writes [row] with the lines and toppings [recipe] kept. An ingredient is never deleted on its own, so each is still there. */
    private fun write(row: Recipe, recipe: KeptRecipe) {
        store.restore(row)
        store.replaceLines(row.id, recipe.lines)
        store.replaceToppings(row.id, recipe.toppings)
    }

    /** Pins recipe [id] again as the routine it was in [before], where no other recipe is pinned since. */
    private fun pinAgain(id: Long, before: Routines) {
        val current = store.routines()
        val pinned = Routines(
            breakfast = current.breakfast ?: id.takeIf { before.breakfast == it },
            snack = current.snack ?: id.takeIf { before.snack == it },
        )
        if (pinned != current) store.saveRoutines(pinned)
    }

    /** Whether the recipe goes back to the bank when deleted: taken from the cooking site and not changed in the app since. */
    private fun Recipe.toBank(): Boolean = source == RecipeSource.COOKING_SITE.name && sourcePath != null && editedAt == null
}
