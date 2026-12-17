package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.app.ingredients.CompareState
import dev.tobins.mealplanner.app.ingredients.comparedFood
import dev.tobins.mealplanner.app.ingredients.scannedProduct
import dev.tobins.mealplanner.app.ingredients.freeName
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.ComparedProduct
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LookupProblem
import dev.tobins.mealplanner.api.MappingRequest
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.barcodeIn
import dev.tobins.mealplanner.app.ingredients.problemText
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.recipes.PlainLines
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What the recipe editor loads, sends and shows while that runs or fails (a plain class in the screen's own [scope], as
 * [dev.tobins.mealplanner.app.plan.PlanState] is), around the rows being edited ([draft], which [RecipeDraft] changes). It
 * loads the account's ingredients and the recipe of [recipeId], looks typed and pasted lines up, links a row's word to the
 * food chosen for it (making an ingredient of a NEVO food) and saves; [say] shows a failure's sentence (a snackbar). Adding and looking up take one turn at a time ([busy]), and a
 * save once ([saving]); what each answers goes into the draft as it is when the answer comes. A failed load is [failure],
 * with a retry ([reload]). It also reads the account's calorie target for the numbers card ([dayKcal]). It holds the sheets
 * of "Add ingredient" (issue 639): the search ([searching], with the foods used lately and the line typed into it read by
 * the server, [quick]) and the amount sheet of a food picked or a counted row pressed ([amount]). What is typed in the
 * other fields, which dialog is open and where the focus is stay with the composable. From the search sheet a pack is
 * scanned (issue 640): the camera is [scan] while it is open, and a barcode it reads or that is typed is looked up as the
 * diary's scanner looks it up ([scanned]); a store's product the account has no food of is made one of its foods only when
 * it is added, as a NEVO food is. With a word typed, the search sheet also opens the comparison of what the stores sell
 * under it (issue 682, [comparing]); a product chosen there with "Use in the recipe" comes back as a scanned one does.
 *
 * The recipe's photo (issue 645) is changed here as on the recipe's page, but stored only on Save, with the recipe: a photo
 * taken or chosen ([newPhoto]) or the recipe's own taken off ([photoRemoved]) is sent once the recipe is saved, so that
 * Cancel stores nothing, for a new recipe and for a saved one alike; both calls are the page's own.
 */
internal class RecipeEditorState(
    private val server: RecipeEditorServer,
    private val scope: CoroutineScope,
    private val recipeId: Long?,
    place: Place,
    private val strings: () -> Strings,
    private val say: suspend (String) -> Unit,
    /** Called with the recipe's id once it is saved. */
    private val onSaved: (Long?) -> Unit,
) {
    /**
     * What a re-created activity keeps: the rows as they are, the recipe as it was loaded or last saved (to tell what is
     * unsaved; null before it is loaded) and the id a new recipe got once saved, so that saved again it is changed, not made twice.
     * A recipe read from a pasted text (issue 536) also has the ingredient lines still to look up ([toRead], until the
     * server answered) and whether its text had no ingredient, which is said once ([sayNoIngredients]). The numbers card
     * keeps whether it shows the whole recipe ([wholeRecipe]) or one serving. An open search sheet keeps what is typed in it
     * ([searching]) and an open amount sheet the food and the amount as they are ([amount]), issue 639. The step pressed open
     * is [openStep] (issue 641); its words as typed are in the draft. The recipe's own picture as loaded is [picture]; a
     * photo chosen and not saved yet is held by [ChosenPhotos] under [photoKey], and [photoRemoved] says the recipe's own is
     * to be taken off on Save (issue 645). The camera opened from the search sheet is [scan], and a barcode nobody knows, which
     * the search sheet says, [unknownBarcode] (issue 640), with whether Open Food Facts was not asked ([unknownBarcodeNotAsked],
     * issue 668); the product form opened from that message is saved with it,
     * [newProductBarcode] (issue 666). The comparison opened from the search sheet is [comparing], with the word it was
     * opened with (issue 682); what it shows and has ticked is its own to keep.
     */
    @Serializable
    data class Place(
        val draft: RecipeDraft,
        val baseline: RecipeDraft?,
        val savedId: Long?,
        val toRead: String? = null,
        val sayNoIngredients: Boolean = false,
        val wholeRecipe: Boolean = false,
        val searching: String? = null,
        val amount: IngredientAmount? = null,
        val openStep: Int? = null,
        val picture: String? = null,
        val photoKey: String? = null,
        val photoRemoved: Boolean = false,
        val scan: IngredientScan.Place? = null,
        val unknownBarcode: String? = null,
        val unknownBarcodeNotAsked: Boolean = false,
        val newProductBarcode: String? = null,
        val comparing: String? = null,
    ) {
        companion object {
            /**
             * A new recipe: empty ("Type it", "Type it instead"), or filled from [pasted] or [copied] when one is given.
             */
            fun newRecipe(pasted: PastedRecipe? = null, copied: RecipeDraft? = null): Place =
                pasted?.let(::pasted) ?: copied?.let(::copyOf) ?: Place(RecipeDraft(), RecipeDraft(), null)

            /** A new recipe filled from [copy] (`RecipeDetail.copyDraft`) and not saved: unsaved against the empty form, so leaving asks. */
            fun copyOf(copy: RecipeDraft): Place = Place(copy, RecipeDraft(), null)

            /**
             * A new recipe filled from a read text ([dev.tobins.mealplanner.recipes.pasted.RecipeReader]) and not saved: its
             * name, its servings where the text gave them, its steps and its time; its ingredient lines become rows as a
             * typed or pasted line does ([paste]) once the editor loads. Unsaved against the empty form, so leaving asks.
             */
            fun pasted(recipe: PastedRecipe): Place = Place(
                draft = RecipeDraft(
                    title = recipe.name,
                    servings = (recipe.servings?.coerceIn(1, MAX_SERVINGS) ?: 1).toString(),
                    instructions = recipe.steps,
                    time = recipe.minutes?.takeIf { it in 1..RecipeInput.MAX_MINUTES }?.toString().orEmpty(),
                ),
                baseline = RecipeDraft(),
                savedId = null,
                toRead = recipe.ingredientLines.joinToString("\n").ifBlank { null },
                sayNoIngredients = recipe.ingredientLines.isEmpty(),
            )
        }
    }

    /** The rows being edited; the screen changes it as the person types. */
    var draft: RecipeDraft by mutableStateOf(place.draft)

    /** The recipe as it was loaded (or last saved); null until it is loaded. A draft that differs is unsaved. */
    var baseline: RecipeDraft? by mutableStateOf(place.baseline)
        private set

    private var savedId: Long? = place.savedId

    /** The pasted recipe's ingredient lines while they are not rows yet; the editor shows when they are. */
    private var toRead: String? by mutableStateOf(place.toRead)

    private var sayNoIngredients: Boolean = place.sayNoIngredients

    /** Whether the numbers card shows the whole recipe ("Whole recipe") rather than one serving ("One serving"). */
    var wholeRecipe: Boolean by mutableStateOf(place.wholeRecipe)

    /**
     * The account's daily calorie target, which the numbers card sets one serving against; null without one (no profile),
     * and while or when it could not be read: the card is whole without that line, so a failure is not said.
     */
    var dayKcal: Int? by mutableStateOf(null)
        private set

    /** What the screen keeps over a re-created activity. */
    val place: Place
        get() = Place(
            draft, baseline, savedId, toRead, sayNoIngredients, wholeRecipe, searching, amount, openStep, picture, photoKey, photoRemoved,
            scan?.place, unknownBarcode, unknownBarcodeNotAsked, newProductBarcode, comparing,
        )

    /** The saved recipe's own picture, its address on the server as the server gives it; null for none and for a new recipe. */
    var picture: String? by mutableStateOf(place.picture)
        private set

    /** Under what [ChosenPhotos] holds [newPhoto]; null without one. */
    private var photoKey: String? = place.photoKey?.takeIf { ChosenPhotos[it] != null }

    /**
     * The photo taken or chosen in the editor and not saved yet, a JPEG; null for none. It lives through a re-created activity
     * but not through the end of the app's process, after which the editor is back to the recipe's own picture.
     */
    var newPhoto: ByteArray? by mutableStateOf(photoKey?.let { ChosenPhotos[it] })
        private set

    /** Whether the recipe's own [picture] is to be taken off on Save. */
    var photoRemoved: Boolean by mutableStateOf(place.photoRemoved)
        private set

    /** Whether the recipe will have a picture once saved: one chosen here, or its own that was not taken off. */
    val hasPhoto: Boolean get() = newPhoto != null || (picture != null && !photoRemoved)

    /** "Take a photo" or "Choose a photo": [jpeg] is the recipe's photo once it is saved. */
    fun choosePhoto(jpeg: ByteArray) {
        if (saving) return
        photoKey = ChosenPhotos.keep(jpeg)
        newPhoto = jpeg
        photoRemoved = false
    }

    /** "Remove the photo": the one chosen here goes, and the recipe's own is taken off on Save. */
    fun removePhoto() {
        if (saving) return
        photoKey?.let(ChosenPhotos::drop)
        photoKey = null
        newPhoto = null
        photoRemoved = picture != null
    }

    /** Whether something differs from the recipe as it was loaded or saved: the draft, or its photo. */
    val unsaved: Boolean get() = baseline.let { it != null && (draft != it || newPhoto != null || photoRemoved) }

    /** A press on one of the time's choices ([TIME_CHOICES]): it sets the time, or clears it when it was the time already. */
    fun chooseTime(minutes: Int) {
        draft = draft.timing(if (draft.minutes == minutes) "" else minutes.toString())
    }

    /** The search sheet "Add an ingredient" while it is open (issue 639): what is typed in it; null while it is closed. */
    var searching: String? by mutableStateOf(place.searching)
        private set

    /** The amount sheet while it is open: a food being added, or a counted row pressed ([IngredientAmount]); null while it is closed. */
    var amount: IngredientAmount? by mutableStateOf(place.amount)
        private set

    /** The camera opened from the search sheet (issue 640), over it; null while it is closed. */
    var scan: IngredientScan? by mutableStateOf(place.scan?.let(::IngredientScan))
        private set

    /**
     * The comparison of the stores' products opened from the search sheet (issue 682), in place of the editor: the word it
     * was opened with; null while it is closed. The search sheet waits under it as it was.
     */
    var comparing: String? by mutableStateOf(place.comparing)
        private set

    /** A barcode the last scan read that no food of the account and no store's product can be added by; the search sheet says so. */
    var unknownBarcode: String? by mutableStateOf(place.unknownBarcode)
        private set

    /**
     * Whether [unknownBarcode] is not known only because the server has no contact for Open Food Facts, so that nobody asked
     * it (issue 668): the search sheet then says so, and does not claim that no store has the values.
     */
    var unknownBarcodeNotAsked: Boolean by mutableStateOf(place.unknownBarcodeNotAsked)
        private set

    /**
     * The barcode the product form, opened from the search sheet's "New product", saves its product with: the one the
     * sheet said nobody knows when it was pressed, null after a search that merely found nothing. Kept in the place so that
     * a turned phone between the form and its Save does not lose it.
     */
    var newProductBarcode: String? by mutableStateOf(place.newProductBarcode)
        private set

    /** The step pressed open (issue 641), its words in a field with "Move up", "Move down" and "Remove" under it; null for none. */
    var openStep: Int? by mutableStateOf(place.openStep)
        private set

    /**
     * A press on step [index]: it opens, or closes when it was open; the step open before closes. A step whose words were all
     * taken out goes when it closes, as it would on saving ([RecipeSteps.write]).
     */
    fun pressStep(index: Int) {
        val was = openStep
        val gone = closeStep()
        if (was == index) return
        // A step without words that went before this one moved it up by one.
        openStep = (if (gone && was != null && was < index) index - 1 else index).takeIf { it in draft.steps.indices }
    }

    /** Closes the open step; without words it goes, and then this is true. */
    private fun closeStep(): Boolean {
        val index = openStep ?: return false
        openStep = null
        if (draft.steps.getOrNull(index)?.text?.isBlank() != true) return false
        draft = draft.removingStep(index)
        return true
    }

    /** The words typed in the open step. */
    fun typeStep(typed: String) {
        openStep?.let { draft = draft.changingStep(it, typed) }
    }

    /** "Move up" (-1) or "Move down" (1) of the open step, which stays open where it went. */
    fun moveStep(by: Int) {
        val index = openStep ?: return
        val moved = draft.movingStep(index, by)
        if (moved == draft) return
        draft = moved
        openStep = index + by
    }

    /** "Remove" of the open step: it goes, and nothing is open. */
    fun removeStep() {
        val index = openStep ?: return
        openStep = null
        draft = draft.removingStep(index)
    }

    /** "Add" under the steps: [typed] is the next step, and the step that was open closes. False when it has no words. */
    fun addStep(typed: String): Boolean {
        if (typed.isBlank()) return false
        closeStep()
        draft = draft.addingStep(typed)
        return true
    }

    /** The ids of the foods used lately, as the server lists them; empty until the search asked, and when that failed. */
    private var usedIds: List<Long> by mutableStateOf(emptyList())

    /** The account's foods used lately that it still has, in the server's order: what the search lists before a word is typed. */
    val usedLately: List<Ingredient>
        get() {
            val byId = ingredients.orEmpty().associateBy { it.id }
            return usedIds.mapNotNull(byId::get)
        }

    /** What the server read in the line typed into the search: the text it read and the food it means, null for none. */
    private var reading: Pair<String, Long?>? by mutableStateOf(null)

    /** The account's ingredients: the spinner, the list, or why there is none. */
    var catalogue: Load<List<Ingredient>> by mutableStateOf(Load.Loading)
        private set

    /** Why the recipe to edit could not be loaded. */
    var recipeFailed: Load.Failed? by mutableStateOf(null)
        private set

    /** True while a save is on its way. */
    var saving: Boolean by mutableStateOf(false)
        private set

    /** True while an ingredient is made for a food or pasted lines are looked up: one at a time. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** How often the person asked to load again; a key of the screen's load. */
    var reloads: Int by mutableIntStateOf(0)
        private set

    /** The account's ingredients once loaded. */
    val ingredients: List<Ingredient>? get() = (catalogue as? Load.Ready)?.value

    /** What failed to load, the recipe's or the catalogue's; null when nothing did. */
    val failure: Load.Failed? get() = recipeFailed ?: catalogue as? Load.Failed

    /** Whether the editor can be shown: the ingredients and the recipe are loaded, and a pasted recipe's lines are rows. */
    val ready: Boolean get() = ingredients != null && baseline != null && toRead == null

    /** Loads everything again: the retry of an error. */
    fun reload() {
        reloads++
    }

    /**
     * Loads the ingredients and, for an existing recipe, the recipe, which becomes the draft unless one was restored. A
     * pasted recipe's lines are looked up and become rows, and a pasted text without an ingredient is said once.
     */
    suspend fun load() {
        recipeFailed = null
        if (sayNoIngredients) {
            sayNoIngredients = false
            scope.launch { say(strings()(RecipesMsg.PASTE_NO_INGREDIENTS)) }
        }
        // Beside the rest, not before it: the editor does not wait for the line of the day.
        if (dayKcal == null) scope.launch { dayKcal = (load { server.profile() } as? Load.Ready)?.value?.targets?.kcal }
        // A search sheet kept over a re-created activity lists the foods used lately again.
        if (searching != null && usedIds.isEmpty()) loadUsedLately()
        catalogue = load { server.ingredients() }
        toRead?.let { text ->
            val lines = PlainLines.read(text)
            // The editor shows meanwhile: a failure is said beside it, not before it.
            if (lines.isNotEmpty()) draft = draft.pasting(lines, meaningsOf(lines) { scope.launch { say(it) } })
            toRead = null
        }
        // A restored draft is what was typed: the load must not replace it.
        if (recipeId == null || baseline != null) return
        when (val result = load { server.recipe(recipeId) }) {
            is Load.Ready -> {
                draft = result.value.toDraft()
                baseline = draft
                picture = result.value.summary.imageUrl
            }
            is Load.Failed -> recipeFailed = result
            Load.Loading -> Unit
        }
    }

    /**
     * The ingredient [found] is: one of the account's, or one made now for a NEVO food it did not have. Null when that
     * failed, which is said.
     */
    suspend fun ingredientOf(found: Found): Ingredient? = when (found) {
        is Found.Mine -> found.ingredient
        is Found.NewFood -> {
            val all = ingredients.orEmpty()
            when (val made = load { server.createIngredient(IngredientInput(nameFor(found.food, all), nevoCode = found.food.nevoCode)) }) {
                is Load.Ready -> made.value.also { catalogue = Load.Ready(all + it) }
                is Load.Failed -> null.also { say(changeFailureSentence(made, CommonMsg.EDITOR_ADD_FAILED)) }
                Load.Loading -> null
            }
        }
    }

    /**
     * Makes [found] the food of row [key] and of every other row with its word that has none, and links the word to it
     * for the account (`PUT /api/mappings`), so that the next recipe with that word means it too (issue 534). A NEVO food
     * becomes an ingredient of the account as it is linked. Ignored while another change or lookup runs.
     */
    fun choose(key: Long, found: Found) = linking(key) { word ->
        when (found) {
            is Found.Mine -> link(MappingRequest(word, ingredientId = found.ingredient.id))
            is Found.NewFood -> link(MappingRequest(word, nevoCode = found.food.nevoCode, name = nameFor(found.food, ingredients.orEmpty())))
        }
    }

    /**
     * "Leave it out of the numbers" for row [key]'s word: linked to an ingredient that is left out of the nutrition on
     * purpose (`negligible`), made for it unless the account has one of that name already, so the line stays in the
     * recipe, counts as written and is known as such in the next recipe.
     */
    fun leaveOut(key: Long) = linking(key) { word ->
        val all = ingredients.orEmpty()
        val ingredient = all.firstOrNull { it.negligible && it.name.equals(word.trim(), ignoreCase = true) }
            ?: when (val made = load { server.createIngredient(IngredientInput(leftOutName(word, all), negligible = true)) }) {
                is Load.Ready -> made.value.also { catalogue = Load.Ready(all + it) }
                is Load.Failed -> null.also { say(changeFailureSentence(made, RecipesMsg.EDITOR_LINK_FAILED)) }
                Load.Loading -> null
            }
        ingredient?.let { link(MappingRequest(word, ingredientId = it.id)) }
    }

    /** Takes a product made in the product's form for row [key] into the catalogue, and chooses it for the row's word. */
    fun adoptFor(key: Long, made: Ingredient) {
        catalogue = Load.Ready(ingredients.orEmpty().filter { it.id != made.id } + made)
        choose(key, Found.Mine(made))
    }

    /** Runs [link] for the word of row [key], one at a time, and puts the ingredient it gives in the catalogue and the rows. */
    private fun linking(key: Long, link: suspend (word: String) -> Ingredient?) {
        val word = draft.rows.firstOrNull { it.key == key }?.word?.takeIf { it.isNotBlank() } ?: return
        if (busy) return
        busy = true
        scope.launch {
            link(word)?.let { ingredient ->
                val all = ingredients.orEmpty()
                catalogue = Load.Ready(if (all.any { it.id == ingredient.id }) all else all + ingredient)
                draft = draft.changing(key) { it.copy(ingredientId = ingredient.id) }.choosing(word, ingredient.id)
            }
            busy = false
        }
    }

    /** The ingredient the server linked [request]'s text to; null when that failed, which is said. */
    private suspend fun link(request: MappingRequest): Ingredient? = when (val linked = load { server.linkText(request) }) {
        is Load.Ready -> linked.value
        is Load.Failed -> null.also { say(changeFailureSentence(linked, RecipesMsg.EDITOR_LINK_FAILED)) }
        Load.Loading -> null
    }

    /**
     * Makes rows of [text], typed in the field under the rows or pasted, one per line ([PlainLines]), each with the
     * ingredient the server read in its line (`POST /api/recipes/lines`), or none when it could not. False when there was
     * nothing to read or another lookup runs, so the text was not taken.
     */
    fun paste(text: String): Boolean {
        val lines = PlainLines.read(text)
        if (lines.isEmpty() || busy) return false
        busy = true
        scope.launch {
            val meanings = meaningsOf(lines, say)
            draft = draft.pasting(lines, meanings)
            busy = false
        }
        return true
    }

    /**
     * The ingredient the server read in each of [lines] (`POST /api/recipes/lines`), null where none. Without an answer
     * every row is one to choose the ingredient of, which each says; the failure is told with [tell].
     */
    private suspend fun meaningsOf(lines: List<RecipeLineInput>, tell: suspend (String) -> Unit): List<Long?> = when (val read = load { server.readLines(lines) }) {
        is Load.Ready -> read.value.map { it.ingredientId }
        is Load.Failed -> emptyList<Long?>().also { tell(failureSentence(read, RecipesMsg.EDITOR_LOOKUP_FAILED)) }
        Load.Loading -> emptyList()
    }

    /** Opens the search sheet "Add an ingredient", empty, and asks for the foods used lately beside it. */
    fun openSearch() {
        amount = null
        searching = ""
        forgetUnknownBarcode()
        loadUsedLately()
    }

    /** The foods used lately, beside what is shown: without them (an older server, a failure) the search is whole, so nothing is said. */
    private fun loadUsedLately() {
        scope.launch { usedIds = (load { server.usedLately() } as? Load.Ready)?.value?.map { it.ingredientId }.orEmpty() }
    }

    /** What is typed into the search sheet. */
    fun search(query: String) {
        if (searching == null) return
        if (query != searching) forgetUnknownBarcode()
        searching = query
    }

    /** "New product" in the search sheet: the sheet closes and the product form opens with the barcode the sheet said, if it did. */
    fun openNewProduct() {
        newProductBarcode = unknownBarcode
        closeSheets()
    }

    /** The product form is closed, saved or not: its barcode is no longer wanted. */
    fun productClosed() {
        newProductBarcode = null
    }

    /** The search sheet no longer says a barcode is unknown. */
    private fun forgetUnknownBarcode() {
        unknownBarcode = null
        unknownBarcodeNotAsked = false
    }

    /** The scan button of the search sheet: the camera opens over it, which keeps what is typed in it. */
    fun scanBarcode() {
        if (searching == null || busy) return
        forgetUnknownBarcode()
        scan = IngredientScan()
    }

    /** Close or Back on the camera: the search sheet is back, as it was. */
    fun closeScan() {
        scan = null
    }

    /** A barcode the camera read: looked up while the camera reads ([IngredientScan.reading]). */
    fun scanned(digits: String) {
        if (scan?.reading == true) lookUpBarcode(digits)
    }

    /** The number typed in place of the camera's reading: looked up when it is a barcode (8 to 14 digits, spaces left out). */
    fun typedBarcode(text: String) {
        val digits = barcodeIn(text) ?: return
        if (scan?.looking == false) lookUpBarcode(digits)
    }

    /**
     * Looks [digits] up as the diary's scanner does: the account's own food of it, else the product of it at a store. The
     * account's food, or a store's product that can be counted ([scannedProduct]), opens the amount sheet in place of the
     * camera and the search, and nothing is added until "Add to the recipe"; a barcode neither knows goes back to the search
     * sheet, which says so ([unknownBarcode]), also when only Open Food Facts could not be asked for it not being set up on the
     * server ([unknownBarcodeNotAsked]). Any other failure is said and the camera reads again. What comes after the camera was
     * closed is dropped.
     */
    private fun lookUpBarcode(digits: String) {
        val camera = scan ?: return
        camera.lookingUp(digits)
        scope.launch {
            val own = when (val answer = load { server.scannedFood(digits) }) {
                is Load.Ready -> answer.value.food
                is Load.Failed -> return@launch scanFailed(camera, failureSentence(answer, RecipesMsg.EDITOR_SCAN_FAILED))
                Load.Loading -> return@launch
            }
            if (scan !== camera) return@launch
            if (own != null) {
                catalogue = Load.Ready(ingredients.orEmpty().filter { it.id != own.id } + own)
                scan = null
                pick(Found.Mine(own))
                return@launch
            }
            val lookup = when (val answer = load { server.productByBarcode(digits) }) {
                is Load.Ready -> answer.value
                is Load.Failed -> return@launch scanFailed(camera, failureSentence(answer, RecipesMsg.EDITOR_SCAN_FAILED))
                Load.Loading -> return@launch
            }
            if (scan !== camera) return@launch
            val found = lookup.product
            val t = strings()
            // Only Open Food Facts not being set up is no failure: nobody could know the barcode, which the search says.
            val notAsked = found == null && lookup.problems == listOf(LookupProblem.OFF_NOT_CONFIGURED)
            if (found == null && lookup.problems.isNotEmpty() && !notAsked) {
                return@launch scanFailed(camera, t(RecipesMsg.EDITOR_SCAN_FAILED, lookup.problems.joinToString(" ") { problemText(it, t) }))
            }
            val product = found?.let { scannedProduct(it, digits, ingredients.orEmpty(), t) }
            scan = null
            if (product != null) {
                pickProduct(product)
            } else {
                unknownBarcode = digits
                unknownBarcodeNotAsked = notAsked
            }
        }
    }

    /** A lookup of the camera that failed: [sentence] is said, and the camera, when it is still open, reads again. */
    private suspend fun scanFailed(camera: IngredientScan, sentence: String) {
        if (scan !== camera) return
        camera.lookedUp()
        say(sentence)
    }

    /**
     * The word the search sheet's "Compare at AH and Jumbo" asks the stores for: the words typed without an amount
     * ("200 g tortilla" asks "tortilla"); null while the sheet is closed or has fewer letters than the comparison asks.
     */
    val compareWord: String?
        get() = searching?.let { searchWords(it).trim().replace(Regex("\\s+"), " ") }?.takeIf { it.length >= CompareState.MIN_WORD }

    /** "Compare" in the search sheet: the comparison opens with [compareWord], over the sheet, which keeps what is typed. */
    fun compare() {
        if (busy) return
        comparing = compareWord ?: return
    }

    /** Back or Cancel of the comparison: the search sheet is back, with its word. */
    fun closeCompare() {
        comparing = null
    }

    /**
     * "Use in the recipe" on a store's [product] in the comparison: its amount sheet opens, or for "Another food" the row's
     * sheet with it, as a scanned store's product does ([pickProduct]); it is made one of the account's foods only when it is
     * added. A product that is one of the account's foods already ([savedFood]: saved from the comparison, or before it, as
     * the server says, issue 715) is that food, not a second one; when the editor does not have it yet, the account's foods
     * are read again first. Nothing happens for a product that cannot be counted ([comparedFood]).
     */
    fun useCompared(product: ComparedProduct, savedFood: Long?) {
        if (comparing == null || searching == null || busy) return
        val known = savedFood?.let { id -> ingredients?.firstOrNull { it.id == id } }
        if (known != null) {
            comparing = null
            pick(Found.Mine(known))
            return
        }
        if (savedFood == null) {
            val input = comparedFood(product, ingredients.orEmpty(), strings()) ?: return
            comparing = null
            pickProduct(input)
            return
        }
        busy = true
        scope.launch {
            val answer = load { server.ingredients() }
            busy = false
            if (comparing == null || searching == null) return@launch
            if (answer !is Load.Ready) {
                // The foods cannot be told apart from a deleted one: adding the product could make a second food.
                say(failureSentence(answer as Load.Failed, RecipesMsg.EDITOR_COMPARED_FOOD_FAILED))
                return@launch
            }
            catalogue = Load.Ready(answer.value)
            val food = answer.value.firstOrNull { it.id == savedFood }
            if (food != null) {
                comparing = null
                pick(Found.Mine(food))
                return@launch
            }
            // Removed since: the product is a new food again, made when it is added, if its values are known.
            val input = comparedFood(product, answer.value, strings())
            if (input == null) {
                say(strings()(RecipesMsg.EDITOR_COMPARED_FOOD_GONE))
                return@launch
            }
            comparing = null
            pickProduct(input)
        }
    }

    /**
     * "Another food" in the sheet of a row in the recipe: the search opens over it, and a food chosen there comes back to the
     * same row's sheet ([pick]). The row's sheet waits as it is ([amount]); nothing changes in the recipe until "Change the amount".
     */
    fun anotherFood() {
        if (amount?.changing != true) return
        searching = ""
        forgetUnknownBarcode()
        loadUsedLately()
    }

    /** Whether the open search chooses another food for the row of [amount] rather than a food to add. */
    val choosingAnother: Boolean get() = searching != null && amount?.changing == true

    /**
     * Closes the sheet that is open and changes nothing ("Cancel", Back, a tap beside it): the search of "Another food" goes
     * back to its row's sheet; any other closes.
     */
    fun closeSheets() {
        scan = null
        comparing = null
        forgetUnknownBarcode()
        if (choosingAnother) {
            searching = null
            return
        }
        searching = null
        amount = null
    }

    /**
     * Reads the amount and food typed into the search ([typedLine]) as a pasted line is read, after a pause in typing: the
     * screen runs it in an effect keyed by the query, so typing on cancels it. The food the server finds for its words (a
     * word linked before, issue 534) is the one the one-press row adds; without one, or without an answer, the first food the
     * search found is.
     */
    suspend fun readTyped(query: String) {
        val line = typedLine(query) ?: return
        if (reading?.first == query) return
        delay(READ_PAUSE_MILLIS)
        val read = load { server.readLines(listOf(line)) }
        reading = query to (read as? Load.Ready)?.value?.singleOrNull()?.ingredientId?.takeIf { id -> ingredients.orEmpty().any { it.id == id } }
    }

    /**
     * The one-press row of the search for [query]: the line typed with it and the food it adds, which is the one the server
     * read in it, else the first of [found]. Null while the query has no amount and food, while the server has not answered
     * for it, and when nothing is found.
     */
    fun quick(query: String, found: List<Found>): Pair<RecipeLineInput, Found>? {
        val line = typedLine(query) ?: return null
        val read = reading?.takeIf { it.first == query } ?: return null
        val food = read.second?.let { id -> ingredients?.firstOrNull { it.id == id } }?.let(Found::Mine) ?: found.firstOrNull() ?: return null
        return line to food
    }

    /** The amount sheet for [found], picked in the search: in the amount typed with it ("400 ml"), else the one it starts in. */
    fun pick(found: Found) {
        val query = searching.orEmpty()
        val row = amount
        amount = if (choosingAnother && row != null) row.withFood(found, ingredients.orEmpty())
        else IngredientAmount.adding(found, ingredients.orEmpty(), typedLine(query)?.copy(text = ""))
        searching = null
    }

    /**
     * A store's [product] a scanned barcode found (issue 640): its amount sheet opens, or for "Another food" the row's sheet
     * with it, as a food picked in the search does. It is made one of the account's foods when it is added, not before.
     */
    private fun pickProduct(product: IngredientInput) {
        val row = amount
        amount = if (choosingAnother && row != null) row.withProduct(product)
        else IngredientAmount.addingProduct(product, typedLine(searching.orEmpty())?.copy(text = ""))
        searching = null
    }

    /** A product made from the search ("New product"), now one of the account's foods: its amount sheet opens to add it. */
    fun pickMade(made: Ingredient) {
        catalogue = Load.Ready(ingredients.orEmpty().filter { it.id != made.id } + made)
        searching = null
        val row = amount?.takeIf { it.changing }
        amount = row?.withFood(Found.Mine(made), ingredients.orEmpty()) ?: IngredientAmount.adding(Found.Mine(made), ingredients.orEmpty())
    }

    /** The one-press row: [line] typed with [found] added as it reads, and the sheet closes. */
    fun addQuick(line: RecipeLineInput, found: Found) {
        val sheet = IngredientAmount.adding(found, ingredients.orEmpty(), line)
        adding(sheet)
    }

    /** Opens the amount sheet of counted row [key]. */
    fun openRow(key: Long) {
        val row = draft.rows.firstOrNull { it.key == key } ?: return
        val food = row.ingredientId?.let { id -> ingredients?.firstOrNull { it.id == id } } ?: return
        amount = IngredientAmount.changing(row, food)
    }

    /** The amount sheet as [change] makes it: a step, a chip, what is typed. */
    fun changeAmount(change: (IngredientAmount) -> IngredientAmount) {
        amount = amount?.let(change)
    }

    /** The groups a row can be moved to in its sheet: the recipe's headings, in their order; none when it has no groups. */
    val groupNames: List<String> get() = (draft.rows.mapNotNull { it.group } + draft.groups).distinct()

    /**
     * "Add to the recipe" or "Change the amount": the row goes into the draft as the sheet has it, and the sheet closes. A
     * NEVO food is made an ingredient of the account first; when that fails it is said and the sheet stays open.
     */
    fun confirmAmount() {
        val sheet = amount?.takeIf { it.ready } ?: return
        if (sheet.changing) {
            if (!sheet.isNew) {
                draft = draft.changing(sheet.row.key) { sheet.row }
                amount = null
            } else if (!busy) {
                // Another food of the food table, or a store's product scanned: an ingredient of the account first, as when one is added.
                busy = true
                scope.launch {
                    madeOf(sheet)?.let { made ->
                        draft = draft.changing(sheet.row.key) { sheet.row.copy(ingredientId = made.id) }
                        amount = null
                    }
                    busy = false
                }
            }
        } else {
            adding(sheet)
        }
    }

    /**
     * The account's ingredient made of [sheet]'s food that is not one of its foods yet: of its NEVO food ([ingredientOf]), or
     * its store's product as it was read, with the barcode (issue 640). Null when that failed, which is said.
     */
    private suspend fun madeOf(sheet: IngredientAmount): Ingredient? {
        sheet.newFood?.let { return ingredientOf(Found.NewFood(it)) }
        val product = sheet.newProduct ?: return null
        val all = ingredients.orEmpty()
        return when (val made = load { server.createIngredient(product.copy(name = freeName(product.name, all))) }) {
            is Load.Ready -> made.value.also { catalogue = Load.Ready(all + it) }
            is Load.Failed -> null.also { say(changeFailureSentence(made, CommonMsg.EDITOR_ADD_FAILED)) }
            Load.Loading -> null
        }
    }

    /** "Remove from the recipe": the row of the open sheet is gone, and the sheet closes. */
    fun removeAmountRow() {
        val sheet = amount?.takeIf { it.changing } ?: return
        draft = draft.removing(sheet.row.key)
        amount = null
    }

    /** Adds the row of [sheet] to the draft, once its food is the account's, and closes the sheets; one at a time ([busy]). */
    private fun adding(sheet: IngredientAmount) {
        if (busy || !sheet.ready) return
        if (!sheet.isNew) {
            draft = draft.adding(sheet.row)
            closeSheets()
            return
        }
        busy = true
        scope.launch {
            madeOf(sheet)?.let { made ->
                draft = draft.adding(sheet.row.copy(ingredientId = made.id))
                closeSheets()
            }
            busy = false
        }
    }

    /** The empty groups a save is waiting to be told about; the screen asks and answers with [saveWithoutThem] or [keepEditing]. */
    var askingAbout: List<String> by mutableStateOf(emptyList())
        private set

    /** The answer "keep editing": the question closes and the draft stays as it is. */
    fun keepEditing() {
        askingAbout = emptyList()
    }

    /** The answer "save anyway": the empty groups are dropped from the draft, as the server would, and it is saved. */
    fun saveWithoutThem() {
        askingAbout = emptyList()
        draft = draft.withoutEmptyGroups()
        save()
    }

    /**
     * Saves the draft as it is now: a new recipe is made once, a saved one changed; then a photo chosen is sent, or the one
     * taken off is removed (issue 645). Calls [onSaved] when all of it went through. When the photo did not, the recipe is
     * saved and the editor stays with the photo still to send, which a next Save sends; why is said.
     * A group without a row is not kept by the server: nothing is saved yet, and [askingAbout] names it (issue 549).
     */
    fun save() {
        if (!draft.canSave || saving) return
        draft.emptyGroups.takeIf { it.isNotEmpty() }?.let { askingAbout = it; return }
        saving = true
        val sent = draft
        scope.launch {
            val id = savedId
            val input = sent.input()
            when (val result = load { if (id == null) server.createRecipe(input) else server.updateRecipe(id, input) }) {
                is Load.Ready -> {
                    val saved = result.value.summary
                    savedId = saved.id
                    picture = saved.imageUrl
                    val photoFailed = sendPhoto(saved.id)
                    if (photoFailed == null) {
                        onSaved(saved.id)
                    } else {
                        baseline = sent
                        saving = false
                        say(photoFailed)
                    }
                }
                is Load.Failed -> {
                    saving = false
                    say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
                }
                Load.Loading -> Unit
            }
        }
    }

    /** Sends the photo's change of the saved recipe [id], if there is one; why it failed, null when it did not. */
    private suspend fun sendPhoto(id: Long): String? {
        val jpeg = newPhoto
        val send: suspend () -> RecipeDetail = when {
            jpeg != null -> { { server.setPhoto(id, jpeg) } }
            photoRemoved -> { { server.removePhoto(id) } }
            else -> return null
        }
        return when (val result = load { send() }) {
            is Load.Ready -> {
                picture = result.value.summary.imageUrl
                photoKey?.let(ChosenPhotos::drop)
                photoKey = null
                newPhoto = null
                photoRemoved = false
                null
            }
            is Load.Failed -> PHOTO_REASONS[result.reason]?.let { strings()(it) } ?: changeFailureSentence(result, RecipesMsg.PHOTO_FAILED)
            Load.Loading -> null
        }
    }

    private companion object {
        /** A pause in typing before the typed line is read, as the search waits ([FoodSearchState]). */
        const val READ_PAUSE_MILLIS = 300L
    }
}

/** The time's choices in minutes, as `docs/design/recipe-editor-ux/Steps.dc.html` draws them; any other is typed. */
internal val TIME_CHOICES = listOf(15, 30, 45, 60, 90)

/**
 * The photo chosen in the recipe editor and not saved yet (issue 645), kept here and not in the editor's saved state: a JPEG
 * of a few hundred KB is too much for what Android keeps of a re-created activity, which holds about 1 MB for all of it.
 * So it lives through a turned phone, and not through the end of the app's process. One at a time: a new one replaces it.
 */
internal object ChosenPhotos {
    private var kept: Pair<String, ByteArray>? = null
    private var next = 0L

    /** Holds [jpeg] in place of the one held before; the key to it. */
    fun keep(jpeg: ByteArray): String = "photo-${++next}".also { kept = it to jpeg }

    operator fun get(key: String): ByteArray? = kept?.takeIf { it.first == key }?.second

    /** Lets go of the photo held under [key]. */
    fun drop(key: String) {
        if (kept?.first == key) kept = null
    }
}
