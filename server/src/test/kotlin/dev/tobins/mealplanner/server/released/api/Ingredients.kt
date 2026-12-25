// Frozen from v0.1.25 (d935253e78bc372ae12d850bf63e449efd7f370b) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import dev.tobins.mealplanner.released.recipes.IngredientLine
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** An entry of the app's ingredient catalogue. */
@Serializable
data class Ingredient(
    val id: Long,
    val name: String,
    /** The NEVO food that supplies the nutrition; null when none is linked. */
    val food: Food?,
    /** Weight of one piece, clove, can and so on; needed for lines counted in pieces. */
    val gramsPerPiece: Double?,
    /** Density; needed for lines measured by volume. */
    val gramsPerMl: Double?,
    val category: String?,
    val pricePerKg: Double?,
    /** Always at home on the shopping list, as [ShoppingAlways.AT_HOME], unless the account set something else there (issue 784). */
    val isStaple: Boolean,
    /** Used in amounts that add next to nothing (herbs, spices, leaveners): left out of nutrition. */
    val negligible: Boolean = false,
    /**
     * The unit the ingredient has in the recipe the account saved last (a line saved with the ingredient itself), so
     * the editor starts a picked one in it; null when no saved recipe has it. Only the list answers it.
     */
    val lastUnit: String? = null,
    /** Nutrition of its own, as a product's label gives it (issue 351): counted in place of [food]'s; null for none. */
    val label: LabelNutrition? = null,
    /** Its named portions ("bar" = 45 g), each a unit a recipe line of it can be in, in the order they were given. */
    val portions: List<Portion> = emptyList(),
    /**
     * The names of portions it had and no longer has: a line in one of them is not counted, rather than counted as
     * pieces, until the portion is given again.
     */
    val removedPortions: List<String> = emptyList(),
)

/**
 * The values of a product's label (issue 351), in 100 g or 100 ml of it as [basis] says; a value the label does not give is
 * null, which is unknown and not zero. Salt is kept as sodium, as NEVO has it ([dev.tobins.mealplanner.nutrition.Salt]).
 */
@Serializable
data class LabelNutrition(
    val basis: FoodBasis,
    val per100: Nutrition,
    /** Where the values came from ([LabelSource]: `ah:61758`, with `;changed` once corrected by hand); null when typed from the label. */
    val source: String? = null,
)

/**
 * A named portion of an ingredient: "bar" of [grams] g, or for a drink "glass" of [ml] ml; exactly one of the two. A recipe
 * line of the ingredient in [name] counts as so many of it, weighed when it is counted, so correcting a portion corrects
 * every recipe that uses it.
 */
@Serializable
data class Portion(
    val name: String,
    val grams: Double? = null,
    val ml: Double? = null,
)

/**
 * Body for creating or replacing an ingredient. [label] replaces the values it had (null: none, counted by its NEVO food);
 * [portions], when given, replaces its portions, and null leaves them as they are. Neither is sent when null, so that the
 * body the editor sends for a NEVO food is the one a server from before them (refusing fields it does not know) takes.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class IngredientInput(
    val name: String,
    val nevoCode: Int? = null,
    val gramsPerPiece: Double? = null,
    val gramsPerMl: Double? = null,
    val category: String? = null,
    val pricePerKg: Double? = null,
    val isStaple: Boolean = false,
    val negligible: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val label: LabelNutrition? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val portions: List<Portion>? = null,
    /**
     * The barcode the food was scanned or typed with (issue 523), 8 to 14 digits, so that the next scan of it finds it among
     * the account's foods; it becomes this food's barcode in the account, whichever food had it before. Null: the barcodes
     * it has stay. Not sent when null, as [label] is.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val barcode: String? = null,
)

/**
 * A recipe line text that needs attention: either no ingredient is linked to it, or
 * one is ([linkedIngredient]) but the recipes count it in pieces and its weight per
 * piece is unknown.
 */
@Serializable
data class UnmappedText(
    /** The line's ingredient text in the normalised form aliases are keyed by (lower case, single spaces). */
    val text: String,
    /** How many active recipes use it. */
    val recipeCount: Int,
    val exampleRecipe: String,
    /** True when a line with this text is counted in pieces, so a weight per piece will be needed. */
    val countedInPieces: Boolean,
    /** Set when the text is already linked and only a weight is missing: that of a piece, or of [part]. */
    val linkedIngredient: Ingredient? = null,
    val suggestedIngredients: List<Ingredient>,
    val suggestedFoods: List<Food>,
    /**
     * The part a line of [linkedIngredient] counts, as the recipe writes it ("sticks"), when the ingredient has no weight for
     * that part (issue 804). A portion of that name gives it; its weight per piece may be known, and is then a whole one's.
     */
    val part: String? = null,
)

/**
 * Links [text] to an ingredient: an existing one ([ingredientId]), or the ingredient
 * for a NEVO food ([nevoCode]), created on the spot when the catalogue has none.
 */
@Serializable
data class MappingRequest(
    val text: String,
    val ingredientId: Long? = null,
    val nevoCode: Int? = null,
    /** Name for a newly created ingredient; defaults to the food's English name. */
    val name: String? = null,
    val gramsPerPiece: Double? = null,
    val gramsPerMl: Double? = null,
)

/** A recipe's ingredient line with what the catalogue knows about it. */
@Serializable
data class MappedLine(
    /** The line as stored; its `ingredientId` is the ingredient it was saved with (issue 340), null when it has none. */
    val line: IngredientLine,
    /** The ingredient the line means now: the one it was saved with, or else the one its text is linked to; null for none. */
    val ingredientId: Long?,
    val ingredientName: String?,
    /** Weight used for nutrition; null when the line is unmapped or cannot be converted. */
    val grams: Double?,
    /** True when the ingredient is deliberately left out of the nutrition. */
    val negligible: Boolean = false,
)

/** Nutrition of one serving, with how far it can be trusted. */
@Serializable
data class RecipeNutrition(
    val perServing: Nutrition,
    /** False when some lines with an amount could not be counted; see [uncounted]. */
    val complete: Boolean,
    /** True when a volume was converted with an assumed density of 1 g/ml. */
    val approximate: Boolean,
    /** Ingredient texts of the lines left out. */
    val uncounted: List<String>,
    /**
     * Ingredients listed without an amount that are more than seasoning or garnish, such as
     * "chicken thighs" with no weight. They cannot be counted, so the totals are too low
     * by however much they add. Fixed by giving them an amount in the recipe.
     */
    val unquantified: List<String> = emptyList(),
)

/**
 * Where in the shop an ingredient is, and why. Section keys are
 * [dev.tobins.mealplanner.shopping.ShopSection] names.
 */
@Serializable
data class IngredientSection(
    val ingredientId: Long,
    val name: String,
    /** The section the shopping list uses: the one set by hand, else [automatic]. */
    val section: String,
    /** The section the store's or the food's data gives. */
    val automatic: String,
    /** Where [automatic] comes from, e.g. "Albert Heijn: Kaas" or "NEVO food group: Cheese". */
    val source: String,
    val byHand: Boolean,
)

/** Body for setting an ingredient's section by hand; a null section goes back to the automatic one. */
@Serializable
data class SectionChoice(val section: String?)
