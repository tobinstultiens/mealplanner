package dev.tobins.mealplanner.app.ingredients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.ProductLookup
import dev.tobins.mealplanner.api.hasValues
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.nutrition.LabelNutrient
import dev.tobins.mealplanner.nutrition.LabelReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/**
 * Where the values of a new food come from. The form is the same for each: only the panel above the fields differs. A photo
 * of the label (issue 470) fills the same fields as a barcode does and marks the values it read with doubt ([NewFoodState.check]);
 * the browser has no photo, so its form offers the other two. The order is the order of the source control.
 */
@Serializable
enum class FoodSource { BARCODE, PHOTO, TYPED }

/** The six values the form shows, in the order of its grid: kcal, protein, fibre, carbs, sugar, fat. */
internal val FORM_VALUES = listOf(
    LabelValue.ENERGY, LabelValue.PROTEIN, LabelValue.FIBRE, LabelValue.CARBS, LabelValue.SUGARS, LabelValue.FAT,
)

/** The value of the form that a nutrient read from a photo is. */
internal val LabelNutrient.labelValue: LabelValue
    get() = when (this) {
        LabelNutrient.ENERGY -> LabelValue.ENERGY
        LabelNutrient.FAT -> LabelValue.FAT
        LabelNutrient.SATURATED_FAT -> LabelValue.SATURATED_FAT
        LabelNutrient.CARBS -> LabelValue.CARBS
        LabelNutrient.SUGARS -> LabelValue.SUGARS
        LabelNutrient.FIBRE -> LabelValue.FIBRE
        LabelNutrient.PROTEIN -> LabelValue.PROTEIN
        LabelNutrient.SALT -> LabelValue.SALT
    }

/** Whether the form shows the nutrient: saturated fat and salt it only keeps. */
private val LabelNutrient.shown: Boolean get() = labelValue in FORM_VALUES

/** Where the barcode lookup is. */
internal sealed interface BarcodeLookup {
    data object Idle : BarcodeLookup

    data object Busy : BarcodeLookup

    /** The text is no barcode (8 to 14 digits), so nothing was asked. */
    data object NotABarcode : BarcodeLookup

    data class Failed(val failed: Load.Failed) : BarcodeLookup

    /** The sources answered; [answer] has no product when neither knows the barcode. */
    data class Answered(val answer: ProductLookup) : BarcodeLookup
}

/** Where the photo of the label is. */
internal sealed interface LabelPhoto {
    data object Idle : LabelPhoto

    /** A photo was taken and is being read. */
    data object Reading : LabelPhoto

    /** The photo was read: [reading] holds what it gave, which is nothing at all when no table was found in it. */
    data class Read(val reading: LabelReading) : LabelPhoto {
        val nothing: Boolean get() = reading.values.isEmpty()
    }

    /** The recogniser failed on the photo. */
    data object Failed : LabelPhoto
}

/**
 * The question Save asks when the barcode already belongs to another food of the account (issue 621): [food] is that food,
 * and [log] whether the save was "Save and log", which "Move" goes on with.
 */
@Serializable
internal data class BarcodeTaken(val food: Ingredient, val log: Boolean) {
    /** The name of the food that has the barcode. */
    val name: String get() = food.name
}

/** What one portion counts, as the form says it under the portion: kcal, protein and carbs whole, fat and fibre to a tenth; each null while unknown. */
internal data class PortionNumbers(val kcal: Long?, val proteinG: Long?, val carbsG: Long?, val fatG: Double?, val fibreG: Double?)

/**
 * What the new-food form loads, sends and shows while that runs or fails (issue 469); the composable draws what is here and
 * tells it what the person did. A plain class in the screen's own [scope], with [Place] saved for a re-created activity.
 *
 * The food is a [ProductDraft] (the product form's model, so a food saved here is the same kind of product): its name, six
 * values per 100 g or 100 ml, one portion, and the weight of one piece where a lookup offered one (issue 755). A value
 * left empty is unknown, not zero. A barcode is looked up with
 * [lookUp] and its answer fills the form; one that neither AH nor Open Food Facts knows [offersLabel]. A value a source
 * could not read is in [toCheck] until it is typed over. [save] makes the product, and [onSaved] gets it with whether it
 * is to be logged ("Save and log", issue 525: the caller then asks the amount); a failure is said with [say]. A barcode a
 * scan finds another food of the account by is not moved unasked (issue 621): [barcodeTaken] asks, and [onOpen] gets that
 * food when the person chooses it over saving.
 */
internal class NewFoodState(
    private val server: NewFoodServer,
    private val scope: CoroutineScope,
    private val strings: () -> Strings,
    /** The account's ingredients, to refuse a name that is taken, as the server would. */
    private val catalogue: List<Ingredient>,
    /** Called with the product as the server saved it, and whether it is to be logged: the caller asks how much. */
    private val onSaved: (Ingredient, Boolean) -> Unit,
    /** Shows a sentence to the person (a snackbar) and returns when it is gone. */
    private val say: suspend (String) -> Unit,
    place: Place,
    /** Called with the account's food that has the barcode when the person opens it instead of saving (its edit form): nothing is saved. */
    private val onOpen: (Ingredient) -> Unit = {},
) {
    /** What the screen keeps for a re-created activity: the source, the barcode, what its lookup answered and the form. */
    @Serializable
    data class Place(
        val source: FoodSource,
        val barcode: String = "",
        val answer: ProductLookup? = null,
        val draft: ProductDraft = ProductDraft(),
        val toCheck: Set<LabelValue> = emptySet(),
        /** What the last photo of the label gave, shown in the photo's panel. */
        val photo: LabelReading? = null,
        /** The form as it was just before a lookup or a photo filled it, and as it left it: what [NewFoodState.forgetLookup] takes away again. */
        val before: ProductDraft? = null,
        val filledByLookup: ProductDraft? = null,
        /** What the form started with, to tell whether anything was typed. */
        val start: ProductDraft = draft,
        /** The barcode the form opened with (the scanner's "not found" opens it with one): typing another is a change too. */
        val startBarcode: String = barcode,
        /** The question about a barcode another food has, while it is open: a turned phone still asks it. */
        val taken: BarcodeTaken? = null,
    )

    var source: FoodSource by mutableStateOf(place.source)
        private set

    /** The barcode as typed or scanned. */
    var barcode: String by mutableStateOf(place.barcode)
        private set

    var lookup: BarcodeLookup by mutableStateOf(place.answer?.let { BarcodeLookup.Answered(it) } ?: BarcodeLookup.Idle)
        private set

    var draft: ProductDraft by mutableStateOf(place.draft)
        private set

    /** The values a source could not read with certainty: the form marks them until each is typed over. */
    var toCheck: Set<LabelValue> by mutableStateOf(place.toCheck)
        private set

    /** Where the photo of the label is. */
    var labelPhoto: LabelPhoto by mutableStateOf(place.photo?.let { LabelPhoto.Read(it) } ?: LabelPhoto.Idle)
        private set

    /** True while a save is on its way; once it went through it stays, as the screen is left. */
    var saving: Boolean by mutableStateOf(false)
        private set

    /**
     * The question about the barcode, while Save waits for the answer (issue 621): a scan of it finds another of the account's
     * foods, which saving would take it from. Answered with [moveBarcode], [openTaken] or [keepEditing]; null while not asked.
     */
    var barcodeTaken: BarcodeTaken? by mutableStateOf(place.taken)
        private set

    private var before: ProductDraft? = place.before
    private var filledByLookup: ProductDraft? = place.filledByLookup

    private val start = place.start
    private var startBarcode = place.startBarcode

    val place: Place get() = Place(source, barcode, (lookup as? BarcodeLookup.Answered)?.answer, draft, toCheck, (labelPhoto as? LabelPhoto.Read)?.reading, before, filledByLookup, start, startBarcode, barcodeTaken)

    /** Whether anything was typed or filled in, so that leaving asks first and what is still needed is said. */
    val edited: Boolean get() = draft != start

    /**
     * Whether leaving loses something typed: [edited], or a new food's barcode that differs from the one the form opened
     * with (issue 617). Apart from [edited] because the barcode alone must not make the form say what is still missing.
     * What the guard reports to [dev.tobins.mealplanner.app.ui.UnsavedWork] is this, so a request from outside follows it too.
     * The question about a barcode another food has ([barcodeTaken], issue 621) does not change it: while it is open and after
     * "Keep editing" the form still holds its typing, so back still asks. "Open that food" leaves through the caller, which
     * closes the form, not through back, so nothing asks then.
     * What a barcode lookup filled in, and the barcode it was asked for, are not the person's typing: a form that holds just
     * that and was not touched since loses nothing, so back leaves at once. A photo's values are the person's own change.
     */
    val unsaved: Boolean get() = !holdsOnlyLookup && (edited || (editing == null && barcode != startBarcode))

    /** Whether the form is what the answer of the barcode lookup left it, with nothing changed since. */
    private val holdsOnlyLookup: Boolean
        get() = (lookup as? BarcodeLookup.Answered)?.answer?.product != null && draft == filledByLookup

    /** The unit the values and the portion are in: `g`, or `ml` for a drink. */
    val unit: String get() = if (draft.perMl) "ml" else "g"

    // --- Sources

    fun choose(source: FoodSource) {
        this.source = source
    }

    /** Whether both sources answered and neither has values for the barcode, so that the label is what is left: the form offers [toLabel]. */
    val offersLabel: Boolean
        get() = (lookup as? BarcodeLookup.Answered)?.let { it.answer.product?.hasValues != true } == true

    /** Goes on to the label from a barcode nobody knows: a photo of it where one can be taken ([photo]), else typing it. */
    fun toLabel(photo: Boolean) {
        if (photo) {
            // An earlier photo, and what it filled in, belonged to another product: the photo's panel starts from its prompt.
            forgetLookup()
            labelPhoto = LabelPhoto.Idle
        }
        choose(if (photo) FoodSource.PHOTO else FoodSource.TYPED)
    }

    /** The source's name, "AH" or "Open Food Facts", of the product the lookup found; null when it found none. */
    val foundAt: String?
        get() = (lookup as? BarcodeLookup.Answered)?.answer?.product?.source?.let { sourceName(it) ?: it }

    fun typeBarcode(text: String) {
        barcode = text
        if (lookup != BarcodeLookup.Busy) lookup = BarcodeLookup.Idle
    }

    /** Asks for another barcode: the lookup is forgotten, what it filled in stays to be changed. */
    fun forgetBarcode() {
        forgetLookup()
        barcode = ""
        lookup = BarcodeLookup.Idle
    }

    /**
     * Takes away what a lookup or a photo filled in, so that one product's numbers are never saved for another: the name, each value
     * (the saturated fat and salt that are not shown too), the portion, the piece and the basis go back to what they were
     * before the lookup, unless the person changed them since; the source of the values and the marks to check go. What
     * was typed stays.
     */
    private fun forgetLookup() {
        val old = before ?: return
        val filled = filledByLookup ?: return
        val now = draft
        draft = now.copy(
            name = if (now.name == filled.name) old.name else now.name,
            values = LabelValue.entries.mapNotNull { v ->
                (if (now.value(v) == filled.value(v)) old.value(v) else now.value(v)).takeIf { it.isNotEmpty() }?.let { v to it }
            }.toMap(),
            portions = if (now.portions == filled.portions) old.portions else now.portions,
            piece = if (now.piece == filled.piece) old.piece else now.piece,
            perMl = if (now.perMl == filled.perMl) old.perMl else now.perMl,
            filled = null,
            basisNeeded = false,
        )
        toCheck = emptySet()
        before = null
        filledByLookup = null
    }

    /**
     * Opens the form with the barcode [text] a scan on the screen before read (Log food's "Scan"): it is looked up like any
     * other, but it is what the form started with, so that it alone is no typing to lose ([unsaved]). A lookup that finds a
     * product fills the form, and what it left is nothing to discard ([unsaved]) until the person changes it.
     */
    fun startWith(text: String) {
        startBarcode = text
        lookUp(text)
    }

    /** Looks up the barcode in [text] (also what the scanner read) and fills the form with what is found. One lookup at a time. */
    fun lookUp(text: String = barcode) {
        if (lookup == BarcodeLookup.Busy) return
        forgetLookup()
        barcode = text
        val digits = barcodeIn(text)
        if (digits == null) {
            lookup = BarcodeLookup.NotABarcode
            return
        }
        lookup = BarcodeLookup.Busy
        scope.launch {
            lookup = when (val result = load { server.productByBarcode(digits) }) {
                is Load.Ready -> BarcodeLookup.Answered(result.value).also { fill(result.value) }
                is Load.Failed -> BarcodeLookup.Failed(result)
                Load.Loading -> BarcodeLookup.Idle
            }
        }
    }

    /**
     * Fills the form with the product [answer] found, if it found one: its name, values, basis, pack as the portion and the
     * weight of one of its pieces (issue 755); what it could not read is to be checked.
     */
    private fun fill(answer: ProductLookup) {
        val found = answer.product ?: return
        val t = strings()
        val old = draft
        val filled = old.filledWith(found, t(if (found.pack?.single == true) IngredientsMsg.PORTION_ITEM else IngredientsMsg.PORTION_PACK), t.locale)
        draft = filled.copy(portions = old.portions.ifEmpty { filled.portions }.take(1))
        before = old
        filledByLookup = draft
        toCheck = if (found.hasValues) found.unread.mapNotNull(::labelValueOf).filter { it in FORM_VALUES }.toSet() else emptySet()
    }

    /**
     * Takes what taking a photo of the label came to. A photo being read ends what the last lookup or photo filled in (what
     * was typed stays), and a barcode that was found, whose values go with it, is forgotten. What the reading gave fills the
     * form: each value it read, marked to check when it read it with doubt; each it did not read stays as it was, empty
     * unless typed. A refused or unavailable camera is the screen's to say.
     */
    fun photoResult(result: PhotoResult) {
        when (result) {
            PhotoResult.Reading -> {
                forgetLookup()
                if ((lookup as? BarcodeLookup.Answered)?.answer?.product != null) forgetBarcode()
                labelPhoto = LabelPhoto.Reading
            }
            is PhotoResult.Read -> {
                labelPhoto = LabelPhoto.Read(result.reading)
                fillFromPhoto(result.reading)
            }
            PhotoResult.Failed -> labelPhoto = LabelPhoto.Failed
            PhotoResult.Refused, PhotoResult.Unavailable -> if (labelPhoto == LabelPhoto.Reading) labelPhoto = LabelPhoto.Idle
        }
    }

    /**
     * Fills the form with [reading]: its values, and per 100 ml or 100 g as it says, asking the person to choose when it does
     * not. Saturated fat and salt are saved though the form does not show them, as a barcode lookup's are, but not when they
     * were read with doubt: the person cannot check them, so they stay unknown.
     */
    private fun fillFromPhoto(reading: LabelReading) {
        if (reading.values.isEmpty()) return
        val locale = strings().locale
        val old = draft
        val read = reading.values.filter { (nutrient, amount) -> !amount.doubt || nutrient.shown }
        draft = old.copy(
            values = old.values + read.entries.associate { (nutrient, amount) -> nutrient.labelValue to formatLabelValue(amount.amount, locale) },
            perMl = reading.perMl ?: old.perMl,
            basisNeeded = reading.perMl == null,
        )
        before = old
        filledByLookup = draft
        toCheck = reading.doubtful.map { it.labelValue }.filter { it in FORM_VALUES }.toSet()
    }

    /** Marks [values] to be checked: a source read them with doubt. Each stays marked until it is typed over. */
    fun check(values: Set<LabelValue>) {
        toCheck = values
    }

    // --- The fields

    fun setName(text: String) {
        draft = draft.copy(name = text)
    }

    fun setValue(of: LabelValue, text: String) {
        draft = draft.withValue(of, text)
        toCheck = toCheck - of
    }

    /** Values per 100 ml when [ml], else per 100 g, as the person chose. */
    fun chooseBasis(ml: Boolean) {
        draft = draft.choosingBasis(ml)
    }

    /** The food being changed, or null for a new one. */
    val editing: Ingredient? get() = draft.original

    /**
     * The one portion as the form shows it; empty while none was typed or filled in. A new food's portion is in the unit the
     * values are in; a saved food's portion keeps the unit it has, which may be the other one.
     */
    val portion: PortionRow
        get() = draft.portions.firstOrNull()?.let { if (editing == null) it.copy(ml = draft.perMl) else it } ?: PortionRow(0, ml = draft.perMl)

    /** The unit the portion's size is in. */
    val portionUnit: String get() = if (portion.ml) "ml" else "g"

    /** The portions of a saved food that the form does not show, after its first: they are saved as they are. */
    private val otherPortions: List<PortionRow> get() = draft.portions.drop(1)

    fun setPortionName(text: String) = changePortion { it.copy(name = text) }

    fun setPortionSize(text: String) = changePortion { it.copy(size = text) }

    private fun changePortion(change: (PortionRow) -> PortionRow) {
        draft = draft.copy(portions = listOf(change(portion)) + otherPortions, nextKey = maxOf(draft.nextKey, 1))
    }

    /**
     * The weight of one piece a lookup offered (issue 755), shown under the portion while there is one; null otherwise. It
     * stays while its field is emptied, which saves the food without it; [removePiece] takes it away.
     */
    val piece: PieceRow? get() = draft.piece

    /** Takes the piece away, as the product form's × does; a product looked up next offers its own piece again. */
    fun removePiece() {
        draft = draft.removingPiece()
    }

    fun setPieceSize(text: String) {
        draft = draft.changingPiece(text)
    }

    /** What is wrong with the piece's weight, or null; none while it is empty. */
    val pieceSizeProblem: NumberProblem? get() = draft.piece?.sizeProblem

    // --- What it says and counts

    /** What one portion counts as the values and its size are typed; every number is null while it cannot be told. */
    val perPortion: PortionNumbers
        get() {
            val row = portion
            // A portion in the other unit than the values are in cannot be counted without a density: its numbers stay unknown.
            val size = row.sizeValue?.takeIf { row.sizeProblem == null && row.ml == draft.perMl }
            fun part(of: LabelValue): Double? = draft.number(of)?.let { value -> size?.let { value * it / 100 } }
            fun tenth(value: Double?): Double? = value?.let { (it * 10).roundToLong() / 10.0 }
            return PortionNumbers(
                kcal = part(LabelValue.ENERGY)?.roundToLong(),
                proteinG = part(LabelValue.PROTEIN)?.roundToLong(),
                carbsG = part(LabelValue.CARBS)?.roundToLong(),
                fatG = tenth(part(LabelValue.FAT)),
                fibreG = tenth(part(LabelValue.FIBRE)),
            )
        }

    /**
     * Whether the portion has anything typed in it: a portion left empty is no portion. A saved food's first portion always
     * counts, so that clearing it is said at its fields and no portion is lost by it.
     */
    private val portionTyped: Boolean get() = portion.let { it.name.isNotBlank() || it.size.isNotBlank() || (editing != null && draft.portions.isNotEmpty()) }

    /** What is saved: the draft with the portion left out when it is empty, and the portions the form does not show kept. */
    private val toSave: ProductDraft
        get() = draft.copy(portions = (if (portionTyped) listOf(portion) else emptyList()) + otherPortions)

    /** Whether another ingredient has the name, which the server would refuse. */
    val nameTaken: Boolean get() = draft.nameTaken(catalogue)

    /** Whether the name is missing. */
    val nameNeeded: Boolean get() = draft.name.isBlank()

    /** What is wrong with the value of [of], or null. */
    fun valueProblem(of: LabelValue): NumberProblem? = draft.valueProblem(of)

    /** What is wrong with the portion's name, or null; none while the portion is empty. */
    val portionNameProblem: PortionNameProblem? get() = if (portionTyped) toSave.nameProblem(portion) else null

    /** What is wrong with the portion's size, or null; none while the portion is empty. */
    val portionSizeProblem: NumberProblem? get() = if (portionTyped) portion.sizeProblem else null

    /**
     * Whether the barcode field holds something that is no barcode ([barcodeIn]): said at the field and in the way of saving,
     * so that a typed number is never dropped. The barcode belongs to the food whichever tab is in view, so it counts on every tab; only for a new food.
     */
    val barcodeBad: Boolean get() = editing == null && barcode.isNotBlank() && barcodeIn(barcode) == null

    /** Whether the food can be saved: a name nobody has, the energy, values that read, a portion that is whole or none, and no barcode that is none. */
    val canSave: Boolean get() = !saving && !nameTaken && !barcodeBad && toSave.canSave

    /**
     * The barcode a new food is saved with (issue 523), so that the next scan of it finds it among the account's foods: the
     * one standing in the field, looked up or not (issue 607). It is the account's barcode of one food at a time: the server
     * moves it to this food from one that had it, which [save] asks about first (issue 621).
     */
    private val toKeep: String? get() = barcodeIn(barcode)

    /**
     * Makes the food, with the barcode in the field, or changes the one being edited; [onSaved] gets it with [log].
     * "Save and log" asks no more than "Save only" does (issue 525): a name and the kcal; a portion is not needed, as the
     * amount is asked once it is saved. A failure is said and saving can be tried again.
     *
     * A new food with a barcode first asks the server which of the account's foods a scan of it finds, as the diary's scanner
     * does (issue 621): one that does is named in [barcodeTaken] and nothing is saved until the person answers. When that
     * cannot be asked (no connection, the server fails) nothing is saved either, and the failure is said as a failed save:
     * the barcode is never moved unasked, and a save that cannot ask could not have gone through then either.
     */
    fun save(log: Boolean) {
        if (!canSave || barcodeTaken != null) return
        saving = true
        val barcode = toKeep.takeIf { editing == null }
        scope.launch {
            if (barcode != null) {
                when (val owner = load { server.ownFood(barcode) }) {
                    is Load.Ready -> owner.value.food?.let { other ->
                        saving = false
                        barcodeTaken = BarcodeTaken(other, log)
                        return@launch
                    }
                    is Load.Failed -> {
                        saving = false
                        // Only a question went out, so nothing can have been saved, even without an answer in time.
                        say(failureSentence(owner, CommonMsg.SAVE_FAILED))
                        return@launch
                    }
                    Load.Loading -> return@launch
                }
            }
            send(log, barcode)
        }
    }

    /** The answer "Move barcode": the food is saved with the barcode, which the server takes from the other food, and goes on as its Save would have. */
    fun moveBarcode() {
        val asked = barcodeTaken ?: return
        barcodeTaken = null
        saving = true
        scope.launch { send(asked.log, toKeep.takeIf { editing == null }) }
    }

    /** The answer "Open that food": nothing is saved, and the food that has the barcode is handed to [onOpen]. */
    fun openTaken() {
        val asked = barcodeTaken ?: return
        barcodeTaken = null
        onOpen(asked.food)
    }

    /** The answer "Keep editing" (and the system back): the question closes, nothing is saved, and the form stays as it is. */
    fun keepEditing() {
        barcodeTaken = null
    }

    /**
     * Sends the food as it is now, new with [barcode]: the one [save] asked about, not the field as it is when the answer
     * comes, so that a barcode typed or scanned meanwhile is never saved unasked (issue 634).
     */
    private suspend fun send(log: Boolean, barcode: String?) {
        when (val result = load { editing?.let { server.updateIngredient(it.id, toSave.input()) } ?: server.createIngredient(toSave.input().copy(barcode = barcode)) }) {
            is Load.Ready -> onSaved(result.value, log)
            is Load.Failed -> {
                saving = false
                say(changeFailureSentence(result, CommonMsg.SAVE_FAILED))
            }
            Load.Loading -> Unit
        }
    }

    companion object {
        /** The place a form starts at: [source], with [name] typed in already. */
        fun start(source: FoodSource, name: String = "") = Place(source, draft = ProductDraft(name = name))

        /** The place a form starts at to change [food], filled in with its name, values and portions as [locale] writes them. */
        fun start(food: Ingredient, locale: FormatLocale) = Place(FoodSource.TYPED, draft = food.toProductDraft(locale))

        private val json = Json

        /** Saves [Place] as one text Android can keep, and makes a new state at that place with [create]. */
        fun saver(create: (Place) -> NewFoodState): Saver<NewFoodState, String> = Saver(
            save = { json.encodeToString(Place.serializer(), it.place) },
            restore = { create(json.decodeFromString(Place.serializer(), it)) },
        )
    }
}
