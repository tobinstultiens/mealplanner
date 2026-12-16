// Frozen from v0.1.18 (f35009e587c334c55b87e7344ee0a2003e723c4f) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/*
 * An entry or a meal of the diary changed as a whole (issue 524): copied to a day and a time, moved there, removed, and
 * brought back by "Undo". Each change answers what "Undo" needs to put the diary back as it was: the ids of what it made,
 * or the key the server keeps what it removed under.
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
 * entry back into the meal it was moved out of; else it takes a group of its own. A [time] of null puts it without a time
 * and in no group, as an entry from before times is: how "Undo" puts such an entry back. The answer is the [DiaryDay] of [date].
 */
@Serializable
data class EntryPlaceInput(val date: String, val time: String? = null, val groupId: Long? = null)

/**
 * Body of `POST /api/diary/remove`: the account's entries [entryIds] removed, an entry already gone (or never the
 * account's) left as it is, and the day [date] answered. The answer is a [DiaryRemoved].
 */
@Serializable
data class DiaryRemoveInput(val date: String, val entryIds: List<Long>)

/**
 * The answer of `POST /api/diary/remove`: the [day] asked for as it is then, the ids of the [entryIds] removed, and the
 * [undoKey] the server keeps them under for a few minutes, which "Undo" sends to `POST /api/diary/restore`; null when
 * nothing was removed.
 */
@Serializable
data class DiaryRemoved(val day: DiaryDay, val entryIds: List<Long>, val undoKey: String? = null)

/**
 * Body of `POST /api/diary/restore`: the [key] a removal answered. What that removal took is put back as it was, with the
 * same ids, for the account that removed it and once; a key that is unknown, another account's, used or too old brings
 * nothing back (404), nor does an entry whose id was taken meanwhile (409). The answer is the [DiaryDay] the entries are on.
 */
@Serializable
data class DiaryRestoreInput(val key: String)
