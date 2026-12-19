// Frozen from v0.1.23 (70c4086077d1b6e2299a6c18030971e0ec4d7052) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The meals of a day, in eating order. [share] is the part of the daily calories a slot gets. */
enum class MealSlot(val share: Double) {
    BREAKFAST(0.22),
    LUNCH(0.30),
    DINNER(0.38),
    SNACK(0.10),
}

/**
 * One meal in a week plan, of the plan with days that issue 479 removed. It stays, with the types it holds, as the type of
 * [DayView.meals]: the installed app requires that field, which the server sends empty.
 */
@Serializable
data class PlannedMeal(
    /** 0 is the plan's first day. */
    val day: Int,
    val slot: MealSlot,
    val recipeId: Long,
    val title: String,
    /** How many of the recipe's servings to eat. */
    val portions: Double,
    val kcal: Double,
    val proteinG: Double,
    /** True when this is what is left of a recipe cooked on an earlier day. */
    val leftover: Boolean = false,
    /** Locked meals survive regeneration of the plan. */
    val locked: Boolean = false,
    val status: MealStatus = MealStatus.PLANNED,
    /** Estimated euros for the portions eaten, with the week's offers; null when unknown. */
    val cost: Double? = null,
    /**
     * The servings to cook when this meal is made, what the recipe shows when opened from it; null
     * from a server that does not send it. A dinner: its own [portions] plus those of the next day's
     * leftover lunch cooked with it. That lunch: 0, it was cooked the day before. A skipped meal: 0.
     * Not stored: it follows from the week's meals, and agrees with what the shopping list counts.
     */
    val cookPortions: Double? = null,
    /**
     * Grams of fibre in the portions eaten; null from a server before fibre counted (issue 223), and then
     * the app shows no fibre. Not stored with the meal as [kcal] is: it follows from the recipe's
     * nutrition as it is now, as [cost] follows from today's prices, so meals planned before fibre
     * counted have it too.
     */
    val fibreG: Double? = null,
    /**
     * True when what was in this meal differs from its recipe (issue 226). Then [kcal],
     * [proteinG] and [fibreG] are those of the meal as adjusted, worked out when read; an app that
     * does not know adjustments shows the right numbers without this.
     */
    val adjusted: Boolean = false,
    /**
     * The prepped batch this meal is eaten from (issue 234); null for any other meal and from a server
     * before preps. A prepped meal is always [locked]. The meal on the day the batch is made cooks all
     * of it ([cookPortions]); the later ones are [leftover] and cook nothing, so an app that does not
     * know preps shows them as leftovers.
     */
    val prep: MealPrep? = null,
    /**
     * The side next to this meal's main, taken from a prepped batch (issue 234, step 2); null for a meal without
     * one and from a server before sides. The main keeps its own [portions], [kcal], [proteinG], [fibreG] and
     * [cost]: the side's are its own, and the day's totals ([DayView]) count both. It shares the
     * meal's [status]: eaten, skipped or planned with it. An app that does not know sides shows the main alone.
     */
    val side: MealSide? = null,
    /**
     * The foods planned in this slot (issue 358), in the order they were added; empty for a meal of a recipe alone and from
     * a server before foods. Next to a recipe, [kcal], [proteinG], [fibreG] and [cost] count them with it, as an adjusted
     * meal's do, so an app that does not know foods shows the right numbers.
     */
    val foods: List<MealFood> = emptyList(),
    /**
     * True when the slot holds [foods] and no recipe. [recipeId] and [title] are then those of the recipe the server makes of
     * the foods for an app that does not know them (the foods' names, "Banana + 2 more"); it is in no list of recipes, is
     * one portion, and is no leftover. The meal is eaten, skipped, moved and removed as any other.
     */
    val foodsOnly: Boolean = false,
    /** The server's own: the recipe that holds the slot's [foods], or null for none. Never sent. */
    @Transient
    val foodsId: Long? = null,
) {
    /** The kcal of the meal with its [side]: what the meal and its day count. */
    val totalKcal: Double get() = kcal + (side?.kcal ?: 0.0)

    /** The protein of the meal with its [side]. */
    val totalProteinG: Double get() = proteinG + (side?.proteinG ?: 0.0)

    /** The fibre of the meal with its [side]; null when the main's is not known. */
    val totalFibreG: Double? get() = fibreG?.let { it + (side?.fibreG ?: 0.0) }

    /** The cost of the meal with its [side]; null when the main's is not known. */
    val totalCost: Double? get() = cost?.let { it + (side?.cost ?: 0.0) }
}

/**
 * A side next to a meal's main (issue 234, step 2): [portions] (a quarter or half a serving) of a prepped batch's
 * recipe, added by hand; the planner never adds one. Its numbers are those of its portions of the recipe as the
 * recipe is now, as a meal's fibre is.
 */
@Serializable
data class MealSide(
    val recipeId: Long,
    val title: String,
    val portions: Double,
    val kcal: Double,
    val proteinG: Double,
    val fibreG: Double? = null,
    /** Estimated euros for its portions with the week's offers; null when unknown. */
    val cost: Double? = null,
    /**
     * The servings to cook when this meal is made, as [PlannedMeal.cookPortions]: the whole batch on the day it is
     * made with this side, and 0 on its later days.
     */
    val cookPortions: Double,
    /** The batch it is taken from: its [MealPrep.meals] hold this side ([PrepMeal.side]). */
    val prep: MealPrep,
)

/**
 * One batch of a recipe, cooked once on [madeOn] and eaten in [meals] until [lastDay] (issue 234). Started
 * by hand only: the planner plans around it and never starts one.
 */
@Serializable
data class MealPrep(
    val id: Long,
    /** ISO date it is made; its first meal is that day. */
    val madeOn: String,
    /** ISO date of the last day it keeps: [madeOn] plus the recipe's days for a normal box or [vacuum] sealed. */
    val lastDay: String,
    val vacuum: Boolean,
    /** Every meal of the batch in eating order, also those in another plan week. */
    val meals: List<PrepMeal>,
) {
    /** The servings in the batch: what is cooked and bought on [madeOn]. */
    val portions: Double get() = meals.sumOf { it.portions }
}

/** A meal of a [MealPrep]: where it is eaten, its share of the batch and what became of it. */
@Serializable
data class PrepMeal(
    val date: String,
    val slot: MealSlot,
    /** Its share of the batch: the meal's portions, or 0 when it was skipped and its share is eaten in another meal. */
    val portions: Double,
    val status: MealStatus,
    /** True when this is a side next to the meal at [date]'s [slot], whose status it shares, rather than the meal itself. */
    val side: Boolean = false,
)
