package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.ProductHit
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.ProductSearch
import dev.tobins.mealplanner.app.ui.jsonSaver
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.nullable

/**
 * What the product's form loads, sends and shows while that runs or fails (a plain class in the screen's own [scope], as
 * [dev.tobins.mealplanner.app.plan.PlanState] is), around the product being typed ([ProductDraft], which stays with the
 * composable): looking a product up by name or barcode ([lookUp], [pick]), what the lookup shows ([lookup], [notes]) and
 * saving ([save]). A lookup that found a product hands it to [onFound], which fills the form; one at a time runs, and a
 * second asked meanwhile is ignored. Saving [ingredientId] changes that ingredient, with none it makes a new one: [onSaved]
 * gets it, and a failure is said with [say] (a snackbar). What is typed and the dialogs stay with the composable.
 */
internal class ProductState(
    private val server: ProductServer,
    private val scope: CoroutineScope,
    private val ingredientId: Long?,
    /** The barcode a new product is saved with when the form was opened for one (the recipe editor's unknown barcode); null for none. */
    private val barcode: String?,
    notes: ProductLookup?,
    /** Fills the form with what a lookup found. */
    private val onFound: (ProductLookup) -> Unit,
    /** Called with the product as the server saved it. */
    private val onSaved: (Ingredient) -> Unit,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
) {
    /** Where the lookup is. */
    var lookup: LookupState by mutableStateOf(LookupState.Idle)
        private set

    /** What the last lookup that filled the form said, which a re-created activity keeps with the values it filled in. */
    var notes: ProductLookup? by mutableStateOf(notes)
        private set

    /** True while a save is on its way; once it went through it stays, as the screen is left. */
    var saving: Boolean by mutableStateOf(false)
        private set

    /** The text of the lookup's field changed: what the last lookup said is of another text now. */
    fun queryChanged() {
        if (lookup != LookupState.Busy) lookup = LookupState.Idle
        notes = null
    }

    /** A barcode in [text] is looked up at once; a name is searched, to pick one of what is found ([pick]). */
    fun lookUp(text: String) {
        val trimmed = text.trim()
        if (trimmed.length < 2) {
            notes = null
            lookup = LookupState.TooShort
            return
        }
        val barcode = barcodeIn(trimmed)
        if (barcode != null) looking({ server.productByBarcode(barcode) }, ::fill)
        else looking({ server.searchProducts(trimmed) }) { lookup = LookupState.Found(trimmed, it) }
    }

    /** Looks up [hit], one of what a search found, and fills the form with it. */
    fun pick(hit: ProductHit) = looking({ server.ahProduct(hit) }, ::fill)

    /** Sends [input] with the form's [barcode] when it has one: changes the product, or makes a new one; a failure is said and saving can be tried again. Ignored while one runs. */
    fun save(input: IngredientInput) {
        if (saving) return
        val sent = if (barcode != null) input.copy(barcode = barcode) else input
        saving = true
        scope.launch {
            when (val result = load { ingredientId?.let { server.updateIngredient(it, sent) } ?: server.createIngredient(sent) }) {
                is Load.Ready -> onSaved(result.value)
                is Load.Failed -> {
                    saving = false
                    say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                }
                Load.Loading -> Unit
            }
        }
    }

    /** Fills the form with what [answer] found and keeps what it said. */
    private fun fill(answer: ProductLookup) {
        onFound(answer)
        notes = answer
        lookup = LookupState.Idle
    }

    /** Runs [ask] while the lookup says it is busy, and does [then] with its answer; a failure to reach the server is said. */
    private fun <T> looking(ask: suspend () -> T, then: (T) -> Unit) {
        if (lookup == LookupState.Busy) return
        lookup = LookupState.Busy
        notes = null
        scope.launch {
            when (val result = load { ask() }) {
                is Load.Ready -> then(result.value)
                is Load.Failed -> lookup = LookupState.Failed(result)
                Load.Loading -> Unit
            }
        }
    }

    companion object {
        /** Keeps [notes] over a re-created activity and makes a new state with them by [create]. */
        fun saver(create: (ProductLookup?) -> ProductState): Saver<ProductState, String> {
            val notes = jsonSaver(ProductLookup.serializer().nullable)
            return Saver(save = { with(notes) { save(it.notes) } }, restore = { create(notes.restore(it)) })
        }
    }
}

/**
 * Where the lookup is: nothing asked, a text too short to ask, waiting for the server, what a search found for
 * [Found.text], or the server not reached.
 */
internal sealed interface LookupState {
    data object Idle : LookupState

    data object TooShort : LookupState

    data object Busy : LookupState

    data class Found(val text: String, val search: ProductSearch) : LookupState

    data class Failed(val failed: Load.Failed) : LookupState
}
