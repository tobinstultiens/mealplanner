package dev.tobins.mealplanner.api

import kotlinx.serialization.Serializable

/**
 * What became of a meal of the plan with days that issue 479 removed. No type of today holds it, but it stays: the apps
 * from v0.1.16 to v0.1.23 know it, and an enum a frozen release reads stays as long as one has it (README, "API
 * compatibility").
 */
@Serializable
enum class MealStatus { PLANNED, EATEN, SKIPPED }

/**
 * A food logged as eaten outside the plan (issue 362): the account's ingredient or product [ingredientId] in [amount] of
 * [unit], one of the units it has, as picked. [name] is the food's name when it was logged, so that the entry reads the
 * same once the food is renamed or gone.
 */
@Serializable
data class LoggedFood(
    /** Null once the food is gone from the catalogue: the entry keeps its numbers, which can be typed over but not recounted. */
    val ingredientId: Long? = null,
    val name: String,
    val amount: Double,
    /** `g`, `ml`, `piece` or the name of one of the food's portions (`bar`). */
    val unit: String,
    /** False when it counted as nothing: the food had no values, or its amount could not be weighed. */
    val counted: Boolean = true,
)

/**
 * One day of the diary (`GET /api/diary/{date}`, issue 465): what was logged, by time of day, and what it adds up to. It
 * holds the log alone, not the meals of the plan.
 */
@Serializable
data class DiaryDay(
    /** ISO date. */
    val date: String,
    /** Null until a profile exists; its carbs and fat are null until set by hand. */
    val targets: DailyTargets?,
    /** Entries logged before entries had a time, in the order they were logged. */
    val untimed: List<DiaryEntry>,
    /** What was logged at a time, as it was logged together: by time, then in the order logged. */
    val groups: List<DiaryGroup>,
    /** Everything above added up; a value an entry does not know adds nothing. */
    val eaten: DiaryTotals,
    /**
     * Only in the answer of a route that logs (foods, a combo, a recipe, a pick): the ids of exactly the entries that one
     * call inserted, which "Undo" removes. Empty in every other answer, and in that of a server from before it was added.
     */
    val addedEntryIds: List<Long> = emptyList(),
)

/**
 * What was logged in one request, at one time of day ([time], `HH:mm`): foods eaten together. An entry whose time is
 * changed leaves its group for one of its own, so that a group is always at one time.
 */
@Serializable
data class DiaryGroup(
    val id: Long,
    val time: String,
    val entries: List<DiaryEntry>,
    /**
     * The name of the [Combo] it was logged from (issue 467), or the title of the recipe whose serving it is (issue 471),
     * kept when either changes; null when logged food by food.
     */
    val name: String? = null,
)

/**
 * An entry of the diary: a food of the catalogue in an amount ([food]) or a typed one. A number is null when it is not
 * known (the food has no such value, or the entry was typed without it): it is not zero, and adds nothing to the day.
 */
@Serializable
data class DiaryEntry(
    val id: Long,
    /** ISO date. */
    val date: String,
    /** `HH:mm`, the household's time; null for an entry logged before entries had a time. */
    val time: String? = null,
    /** For a food, the server's line in English ("2 bar Protein bar"); as typed otherwise. */
    val description: String,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fibreG: Double? = null,
    /** The food it is, in the amount and unit it was picked in; null for a typed entry. */
    val food: LoggedFood? = null,
)

/** The five numbers of a day added up, each of the entries that know it. */
@Serializable
data class DiaryTotals(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fibreG: Double = 0.0,
)

/**
 * Body of `POST /api/diary/foods`: the account's [foods] eaten together on [date] at [time] (`HH:mm`), one group of the
 * day, each counted from its food's values now. Without a time they get the server's time of day when they are logged.
 */
@Serializable
data class LogFoodsInput(val date: String, val time: String? = null, val foods: List<MealFoodInput>)

/** Body of `POST /api/diary/typed`: [entry] typed on [date] at [time], as [LogFoodsInput] for its time. */
@Serializable
data class LogTypedInput(val date: String, val time: String? = null, val entry: TypedEntry)

/**
 * A typed entry's description and numbers, as far as they are known: kcal is needed, the rest is left out when not known.
 * Also the body of `PUT /api/diary/entries/{id}/typed`, which types any entry over.
 */
@Serializable
data class TypedEntry(
    val description: String,
    val kcal: Double,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fibreG: Double? = null,
)

/** Body of `PUT /api/diary/entries/{id}/time`: the entry's new time of day, `HH:mm`, on its own date. */
@Serializable
data class EntryTimeInput(val time: String)

@Serializable
data class WeightEntry(
    /** ISO date. */
    val date: String,
    val kg: Double,
    /** Smoothed weight on that date; day-to-day noise mostly removed. */
    val trendKg: Double = kg,
)

/** A proposed change of the calorie target, from what was eaten and what the weight did (issue 800). */
@Serializable
data class TargetSuggestion(
    val currentKcal: Int,
    val suggestedKcal: Int,
    /** Loss per week over the weeks measured ([TargetBasis.weeks]); negative when gaining. */
    val actualKgPerWeek: Double,
    val goalKgPerWeek: Double,
    /**
     * The target that fits, when [suggestedKcal] is only a step on the way there (issue 817). Null when it is that target,
     * when it is the minimum that a target under it goes to at once (issue 822), or from a server before issue 817.
     */
    val fittingKcal: Int? = null,
    /**
     * What was eaten a day in the last two weeks, when that is why the step is no bigger: a lower target stays close to it.
     * Null when the step is as big as one change can be, or is none.
     */
    val eatenLatelyKcal: Int? = null,
)

/** Why a target that does not fit what was measured has no suggestion yet (issue 817). */
@Serializable
enum class TargetWait {
    /** The target is new, and the days measured do not show it yet: a lower or a higher one waits (issue 826). */
    NOT_IN_DIARY_YET,

    /** More was eaten than the target, so a lower one would not help. */
    EATING_MORE,
}

/**
 * What the advice on the calorie target rests on (issue 800): the last [weeks] of the diary and of the weighings. With
 * [foodMissing] or [weighingsMissing] there is too little of it: nothing is measured then, and there is no advice.
 */
@Serializable
data class TargetBasis(
    /** The full days among the last two weeks, today not among them, and how many the advice takes. */
    val fullDays: Int,
    val fullDaysNeeded: Int,
    /** From how many kcal a day of the diary is a full one. */
    val fullDayKcal: Int,
    /** Too few full days, or none of the last three days is one. */
    val foodMissing: Boolean = false,
    /** Too few weighings to say what the weight did, or none lately. */
    val weighingsMissing: Boolean = false,
    /** Over how many weeks up to yesterday the numbers below are: two, or three or four when those were tracked as well. */
    val weeks: Int? = null,
    /** What was eaten a day, on average; a day not logged in full counts as the full days around it. */
    val eatenKcal: Int? = null,
    /** What the weight lost a week, negative when gaining. At 1100 kcal a day for each kg it is what [usedKcal] is over [eatenKcal]. */
    val lossKgPerWeek: Double? = null,
    /** What the body uses a day. */
    val usedKcal: Int? = null,
    /** How far off [usedKcal] may be, by how much the weight jumps and by the days not logged. */
    val marginKcal: Int? = null,
    /** The target may be off by more than is worth changing, but within [marginKcal]: too unsure to suggest another or to say this one fits. */
    val unsure: Boolean = false,
    /** Why another target waits; null when none does (issue 817). */
    val wait: TargetWait? = null,
    /**
     * The lowest target advised, when it is what holds the advice: the goal asks for less, so nothing below it is suggested
     * (issue 817), or the target in use is under it and the suggestion goes up to it (issue 822).
     */
    val minimumKcal: Int? = null,
)

@Serializable
data class WeightLog(
    val entries: List<WeightEntry>,
    /**
     * What the weight loses a week, for apps up to v0.1.24, which read a rate without a [suggestion] as "on your goal, keep
     * the target": so null too when that would be untrue, as with a target under the minimum ([toMinimum]). Newer apps
     * read [lossKgPerWeek] and [basis].
     */
    val actualKgPerWeek: Double?,
    /** Null when the target fits what was measured, or when that is too little or too unsure to go by. */
    val suggestion: TargetSuggestion?,
    /**
     * What the weight lost a week over the last two weeks by the weighings alone, negative when gaining; null with too few of
     * them, or from a server before issue 800. Once the diary has enough too, [TargetBasis.lossKgPerWeek] is the better one.
     */
    val lossKgPerWeek: Double? = null,
    /** What the advice on the target rests on; null without a profile, or from a server before issue 800. */
    val basis: TargetBasis? = null,
    /** There is no profile, which any advice on the target needs; false from a server before issue 817. */
    val profileMissing: Boolean = false,
    /**
     * The way up to the lowest target advised from one under it, to be said without "fits your goal better": the
     * measurement is too unsure for that, or the goal asks for something nearer to the target in use (issue 824). It comes
     * before [suggestion], which may then hold the same change for apps before this field. Null otherwise, when too
     * little is logged or weighed, and from an older server.
     */
    val toMinimum: TargetSuggestion? = null,
)
