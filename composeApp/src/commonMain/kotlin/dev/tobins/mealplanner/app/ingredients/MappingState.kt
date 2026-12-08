package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientSection
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.UnmappedText
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.recipes.FoodSearchState
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailure
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.noAnswerMsg
import dev.tobins.mealplanner.app.ui.reasonOf
import dev.tobins.mealplanner.app.ui.sentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the screen that links ingredients loads, sends and shows while that runs or fails (a plain class in the screen's
 * own [scope], as [dev.tobins.mealplanner.app.plan.PlanState] is): the recipe texts still to link ([unmapped]), the shop
 * [sections], the [catalogue] whose products are listed and the nutrition data's [reference], loaded one after another
 * ([load]); linking a text ([link]), choosing an ingredient's section ([placeInSection]) and the sentence a saved product is
 * welcomed with ([productSaved]). What came of each is said with [say] (a snackbar). Only the texts show a failure: the
 * rest is left out of the screen when it could not be loaded. The product open, the dialogs and what is typed stay with
 * the composable.
 */
internal class MappingState(
    private val server: MappingServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** The texts to link: the spinner, the list, or why there is none. */
    var unmapped: Load<List<UnmappedText>> by mutableStateOf(Load.Loading)
        private set

    /** Each ingredient's shop section; null until loaded, and when that failed. */
    var sections: List<IngredientSection>? by mutableStateOf(null)
        private set

    /** The account's ingredients; null until loaded, and when that failed. */
    var catalogue: List<Ingredient>? by mutableStateOf(null)
        private set

    /** What the nutrition data is credited to; null until loaded. Asked until it is known. */
    var reference: String? by mutableStateOf(null)
        private set

    /** How often the screen is to be loaded again: after a link or a product, or when the person asked to retry. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** Loads again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /** Loads the texts, then the sections, the ingredients and, until it is known, the data's reference. */
    suspend fun load() {
        if (unmapped !is Load.Ready) unmapped = Load.Loading
        unmapped = load { server.unmapped() }
        // Linking can add ingredients, so the sections and products are loaded again with the texts.
        sections = (load { server.ingredientSections() } as? Load.Ready)?.value
        catalogue = (load { server.ingredients() } as? Load.Ready)?.value
        if (reference == null) reference = (load { server.foodDataset() } as? Load.Ready)?.value?.reference
    }

    /** The food search of one link dialog, which starts with nothing found. */
    fun foodSearch() = FoodSearchState(server)

    /** Welcomes the saved [product]: the screen loads again and says it is saved. */
    fun productSaved(product: Ingredient) {
        reloads++
        scope.launch { say(strings()(IngredientsMsg.PRODUCT_SAVED, product.name)) }
    }

    /** Links the text [text] as [request] says; the screen loads again and says to which ingredient, or why it failed. */
    fun link(text: String, request: MappingRequest) {
        scope.launch {
            when (val result = load { server.map(request) }) {
                is Load.Ready -> {
                    reloads++
                    say(strings()(IngredientsMsg.LINKED, text, result.value.name))
                }
                is Load.Failed -> say(changeFailure(result, IngredientsMsg.LINK_FAILED) { showSaved() })
                Load.Loading -> Unit
            }
        }
    }

    /**
     * Puts [entry] in [section] and sets whether it [keeps] (see [place]); its row takes what the server has now. A step
     * that got no answer in time may have been made all the same (issue 437): what the screen shows is asked for again.
     */
    fun placeInSection(entry: IngredientSection, section: String?, keeps: Boolean?) {
        scope.launch {
            val placement = place(entry, section, keeps, server::setSection, server::setKeeps)
            placement.saved?.let { saved -> sections = sections?.map { if (it.ingredientId == saved.ingredientId) saved else it } }
            say(if (placement.timedOut) strings()(noAnswerMsg { showSaved() }) else placement.message(strings(), entry))
        }
    }

    /**
     * Asks again for what a link or a section can change after one that got no answer in time: the texts to link, then the
     * sections and the ingredients. Whether all were answered; it stops at the first that was not, and keeps what is shown.
     */
    private suspend fun showSaved(): Boolean {
        val texts = load { server.unmapped() } as? Load.Ready ?: return false
        unmapped = texts
        sections = (load { server.ingredientSections() } as? Load.Ready ?: return false).value
        catalogue = (load { server.ingredients() } as? Load.Ready ?: return false).value
        return true
    }
}

/**
 * What came of saving the section and "keeps" of one ingredient: [saved] is what the server has
 * now (null when nothing could be saved), [failure] what went wrong, and [keepsFailed] says it was
 * the second step: the section is saved then, and only "keeps" is not. [timedOut]: the step that
 * failed got no answer in time, so the server may have made it all the same.
 */
internal class Placement(
    val saved: IngredientSection?,
    val failure: String? = null,
    val keepsFailed: Boolean = false,
    val timedOut: Boolean = false,
) {
    /** The snackbar line: what was saved, or only what failed. */
    fun message(t: Strings, entry: IngredientSection): String = when {
        failure == null -> t(IngredientsMsg.SECTION_CHANGED, entry.name, t.sectionTitleOfKey(saved!!.section))
        keepsFailed -> sentence(t(IngredientsMsg.KEEPS_CHANGE_FAILED, entry.name, failure))
        else -> sentence(t(IngredientsMsg.SECTION_CHANGE_FAILED, failure))
    }
}

/**
 * Saves the section, then "keeps" when it was changed. The second is a call of its own, so it can
 * fail after the first went through: the result then still carries the saved section.
 */
internal suspend fun place(
    entry: IngredientSection,
    section: String?,
    keeps: Boolean?,
    setSection: suspend (Long, String?) -> IngredientSection,
    setKeeps: suspend (Long, Boolean?) -> IngredientSection,
): Placement {
    val placed = when (val result = load { setSection(entry.ingredientId, section) }) {
        is Load.Ready -> result.value
        else -> return (result as Load.Failed).let { Placement(null, reasonOf(it), timedOut = it.timedOut) }
    }
    if (keeps == entry.keepsChoice()) return Placement(placed)
    return when (val result = load { setKeeps(entry.ingredientId, keeps) }) {
        is Load.Ready -> Placement(result.value)
        else -> (result as Load.Failed).let { Placement(placed, reasonOf(it), keepsFailed = true, timedOut = it.timedOut) }
    }
}

/** Whether the ingredient keeps until next week as set by hand; null when it follows its section. */
internal fun IngredientSection.keepsChoice(): Boolean? = keeps.takeIf { keepsByHand }
