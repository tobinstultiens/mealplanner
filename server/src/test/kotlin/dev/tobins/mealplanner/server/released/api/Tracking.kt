// Frozen from v0.1.19 (79dfba64fb35973fadd50aa4b60eff919e7dcd66) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * What became of a planned meal. Annotated because the app sends it bare as a request body: the web
 * client cannot find a serializer by reflection, as the JVM and Android do for an enum without one.
 */
@Serializable
enum class MealStatus { PLANNED, EATEN, SKIPPED }

/**
 * Something eaten outside the plan (README, "Food eaten outside the plan"): typed, as a description with rough numbers, or
 * a food of the account's catalogue picked in an amount ([food], issue 362), whose numbers the server counted when it was
 * logged or its amount last changed. Either way the entry keeps its numbers: a food's values changed later do not reach it.
 * Also the body of `POST /api/log` for a typed entry, where [fibreG] and [food] stay null and are not sent, so that the body
 * is the one apps sent before them.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LogEntry(
    val id: Long = 0,
    /** ISO date. */
    val date: String,
    /** As typed; for a food, the server's line in English ("2 bar Protein bar"), for apps that do not know foods. */
    val description: String,
    val kcal: Double,
    val proteinG: Double,
    /**
     * The entry's fibre, which the day's fibre counts as it counts a planned meal's: a logged food's, or what was typed in
     * the diary; null when not known, as for an entry typed by `POST /api/log`.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val fibreG: Double? = null,
    /** The food it is, in the amount and unit it was picked in; null for a typed entry. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val food: LoggedFood? = null,
)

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
 * Body of `POST /api/log/foods`: the account's ingredient [ingredientId] in [amount] of [unit] eaten on [date] (ISO), counted
 * from its values now. The answer is the day's [DayView]. `PUT /api/log/{id}/food` takes a [MealFoodInput] to change the
 * amount, the unit or the food, and recounts.
 */
@Serializable
data class LogFoodInput(val date: String, val ingredientId: Long, val amount: Double, val unit: String)

/**
 * Body of `PUT /api/log/{id}`: the entry typed over, a typed entry from then on (a food's entry too, such as one whose food
 * is gone and cannot be recounted). Its date stays. The answer is the day's [DayView].
 */
@Serializable
data class LogTextInput(val description: String, val kcal: Double, val proteinG: Double)

/** One day as the Today screen shows it. */
@Serializable
data class DayView(
    val date: String,
    /** The plan week this day belongs to (its Monday). */
    val weekStart: String,
    /** Offset of the day within that week. */
    val dayIndex: Int,
    /** Null until a profile exists. */
    val targets: DailyTargets?,
    val meals: List<PlannedMeal>,
    val extras: List<LogEntry>,
    /** Eaten meals plus extras. */
    val eatenKcal: Double,
    val eatenProteinG: Double,
    /** Everything planned that is not skipped, plus extras: where the day ends if the plan is followed. */
    val expectedKcal: Double,
    val expectedProteinG: Double,
    /**
     * Fibre eaten and expected, as the kcal; null from a server before fibre counted. An extra's fibre counts here
     * ([LogEntry.fibreG]); one typed by `POST /api/log` has kcal and protein only, so it adds nothing.
     */
    val eatenFibreG: Double? = null,
    val expectedFibreG: Double? = null,
)

/**
 * One day of the diary (`GET /api/diary/{date}`, issue 465): what was logged, by time of day, and what it adds up to. It
 * holds the log alone, not the meals of the plan; the routes of the log ([DayView]) stay as they were for the installed app.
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

/** A proposed change of the calorie target, from comparing the weight trend with the goal. */
@Serializable
data class TargetSuggestion(
    val currentKcal: Int,
    val suggestedKcal: Int,
    /** Loss per week over the measured period according to the trend; negative when gaining. */
    val actualKgPerWeek: Double,
    val goalKgPerWeek: Double,
)

@Serializable
data class WeightLog(
    val entries: List<WeightEntry>,
    /** Trend change per week over the last two weeks; null with too little data. */
    val actualKgPerWeek: Double?,
    /** Null when the trend matches the goal or there is too little data. */
    val suggestion: TargetSuggestion?,
)
