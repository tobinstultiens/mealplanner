package dev.tobins.mealplanner.api

import kotlinx.serialization.Serializable

/*
 * An entry or a meal of the diary changed as a whole (issue 524): copied to a day and a time, moved there, removed, and
 * brought back by "Undo". Each change answers what "Undo" needs to put the diary back as it was: the ids of what it made,
 * or what it removed.
 */

/**
 * Body of `POST /api/diary/groups/{id}/copy` (a meal, [DiaryGroup.id]) and `POST /api/diary/entries/{id}/copy` (one entry):
 * the copy is eaten on [date] (ISO) at [time] (`HH:mm`). The answer is a [DiaryCopied].
 */
@Serializable
data class DiaryCopyInput(val date: String, val time: String)

/**
 * The answer of a copy: the [day] the copy is on, as it is then, and the ids of exactly the [entryIds] the copy created,
 * which "Undo" removes (`POST /api/diary/remove`).
 */
@Serializable
data class DiaryCopied(val day: DiaryDay, val entryIds: List<Long>)

/**
 * Body of `PUT /api/diary/entries/{id}/place`: the entry eaten on [date] (ISO) at [time] (`HH:mm`) instead. With [groupId]
 * it joins that group of the account when the group is still there at that date and time, which is how "Undo" puts an
 * entry back into the meal it was moved out of; else it takes a group of its own. The answer is the [DiaryDay] of [date].
 */
@Serializable
data class EntryPlaceInput(val date: String, val time: String, val groupId: Long? = null)

/**
 * Body of `POST /api/diary/remove`: the account's entries [entryIds] removed, an entry already gone (or never the
 * account's) left as it is, and the day [date] answered. The answer is a [DiaryRemoved].
 */
@Serializable
data class DiaryRemoveInput(val date: String, val entryIds: List<Long>)

/** The answer of `POST /api/diary/remove`: the [day] asked for as it is then, and each entry [removed] as it was, for "Undo". */
@Serializable
data class DiaryRemoved(val day: DiaryDay, val removed: List<RemovedEntry>)

/**
 * An entry as it was before it was removed, every field the server keeps of it, which `POST /api/diary/restore` puts back
 * as it was: with its own id, in its own group (carrying [groupName]), with the numbers it was counted with.
 */
@Serializable
data class RemovedEntry(
    val id: Long,
    /** ISO date. */
    val date: String,
    /** `HH:mm`; null for an entry logged before entries had a time. */
    val time: String? = null,
    val groupId: Long? = null,
    val groupName: String? = null,
    val description: String,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val fibreG: Double? = null,
    /** The food as picked; all null for a typed entry. */
    val ingredientId: Long? = null,
    val foodName: String? = null,
    val amount: Double? = null,
    val unit: String? = null,
    val counted: Boolean = true,
    /** When the food was picked or its amount changed (an instant). */
    val pickedAt: String? = null,
    /** The pick of the week this entry is a serving of (issue 471). */
    val pickId: Long? = null,
)

/**
 * Body of `POST /api/diary/restore`: the [entries] a removal answered, put back, and the day [date] answered. An entry that
 * is back already is left as it is, so a second "Undo" changes nothing. The answer is a [DiaryCopied] with the ids put back.
 */
@Serializable
data class DiaryRestoreInput(val date: String, val entries: List<RemovedEntry>)
