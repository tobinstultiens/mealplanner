package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.db.FoodLog
import java.time.Instant

/**
 * An entry or a meal of the diary changed as a whole (issue 524): a meal (a group) or an entry copied to a day and a time,
 * an entry moved there, entries removed and brought back. Each change answers what "Undo" needs to put the diary back as it
 * was, and "Undo" is one of these changes again:
 *
 * - a copy answers the ids it created, which "Undo" removes ([remove]);
 * - a move is undone by moving the entry back with its old group ([place] with [EntryPlaceInput.groupId]);
 * - a removal keeps every entry it removed as it was, in the server's memory for a few minutes ([RemovedEntries]), and
 *   answers the key it is kept under, which "Undo" sends to [restore]. The entries come back with their own ids, group,
 *   numbers and pick, so the diary is as it was. The client never says what is written: only what the server kept, for
 *   the account that removed it, once.
 *
 * A copy has the same foods, amounts, numbers and descriptions as the entries it copies: it counts what they counted, not the
 * food's values now, as the same meal eaten again. A serving of a pick of the week is copied as a serving of its recipe of
 * no pick, so that the pick's servings left stay what was eaten of it (a pick with none left would refuse one more).
 *
 * Another account's meal or entry is not there (404), as for the diary's other routes.
 */
class DiaryChanges(private val store: TrackingStore, private val diary: Diary, private val kept: RemovedEntries.Of) {
    /** The account's group [groupId] copied to [input]'s day and time, as one new group carrying its name. */
    fun copyGroup(groupId: Long, input: DiaryCopyInput): DiaryCopied {
        val (date, time) = placeOf(input.date, input.time)
        val ids = store.writing {
            val entries = store.groupEntries(groupId).ifEmpty { throw NotFoundException("No group with id $groupId") }
            val group = store.newGroup(store.groupName(groupId))
            entries.map { copy(it, date, time, group) }
        }
        return DiaryCopied(diary.day(date), ids)
    }

    /**
     * The account's entry [id] copied to [input]'s day and time, in a group of its own. It carries the name of the group it
     * was alone in (a serving of a recipe), and none when it was one of a meal.
     */
    fun copyEntry(id: Long, input: DiaryCopyInput): DiaryCopied {
        val (date, time) = placeOf(input.date, input.time)
        val ids = store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            val name = entry.groupId?.takeIf { store.entriesInGroup(it) == 1L }?.let(store::groupName)
            listOf(copy(entry, date, time, store.newGroup(name)))
        }
        return DiaryCopied(diary.day(date), ids)
    }

    /**
     * The account's entry [id] on [input]'s day and time. It joins the group [EntryPlaceInput.groupId] when that is the
     * account's and all of it is at that day and time (an "Undo" putting it back in its meal). Else, alone in its group, the
     * group goes with it, as when its time changes; one of a meal leaves it for a group of its own. Without a time it is in
     * no group, as an entry from before times is (an "Undo" putting such an entry back). A group it leaves empty goes.
     * Answers the day it is on then.
     */
    fun place(id: Long, input: EntryPlaceInput): DiaryDay {
        val date = parseDate(input.date).toString()
        val time = input.time?.let(::parseTime)
        store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            val old = entry.groupId
            val group = if (time == null) {
                null
            } else {
                input.groupId?.takeIf { it != old && joinable(it, date, time) }
                    ?: old?.takeIf { store.entriesInGroup(it) == 1L || (entry.date == date && entry.time == time) }
                    ?: store.newGroup()
            }
            if (entry.date != date || entry.time != time || group != old) {
                store.updatePlace(id, date, time, group)
                old?.let { if (it != group && store.entriesInGroup(it) == 0L) store.deleteGroup(it) }
            }
        }
        return diary.day(date)
    }

    /**
     * The account's entries [DiaryRemoveInput.entryIds] removed, each with its group once that has no entry left. One that
     * is not there (removed already, or not the account's) is left alone, so that an "Undo" sent twice answers cleanly.
     * What was removed is kept for [restore]; answers the day asked for, the ids removed and the key to bring them back.
     */
    fun remove(input: DiaryRemoveInput): DiaryRemoved {
        val date = parseDate(input.date).toString()
        require(input.entryIds.size <= MAX_AT_ONCE) { "at most $MAX_AT_ONCE entries are removed at once" }
        val removed = store.writing {
            input.entryIds.distinct().mapNotNull { id ->
                store.entry(id)?.let { entry ->
                    val removed = KeptEntry(entry, entry.groupId?.let(store::groupName))
                    store.deleteEntry(entry.id)
                    entry.groupId?.let { if (store.entriesInGroup(it) == 0L) store.deleteGroup(it) }
                    removed
                }
            }
        }
        // Kept once the removal is stored: an "Undo" cannot come before its answer.
        val key = removed.takeIf { it.isNotEmpty() }?.let(kept::keep)
        return DiaryRemoved(diary.day(date), removed.map { it.row.id }, key)
    }

    /**
     * What the removal [DiaryRestoreInput.key] took, put back as it was: each entry with its own id, in its own group
     * (brought back with its name when it went with it) while that group is at the entry's day and time, else in a group of
     * its own. Its food or pick, gone since, is none, as it would be had the entry stayed. A key that is not the account's,
     * used already or too old brings nothing back (404). The ids were this table's, so they push no counter; one taken in
     * the meantime brings nothing back (409), and the key stays for another try. The key is used up only by a restore that
     * wrote: taken for the transaction, so that two at the same moment write once, and given back when it fails.
     * Answers the day the entries are on.
     */
    fun restore(input: DiaryRestoreInput): DiaryDay {
        val taken = kept.take(input.key) ?: throw NotFoundException("Nothing to bring back: it was not removed just now")
        val entries = taken.first
        try {
            writeBack(entries)
        } catch (e: Exception) {
            kept.giveBack(input.key, taken)
            throw e
        }
        return diary.day(entries.first().row.date)
    }

    /** [entries] written back as they were, all or none. */
    private fun writeBack(entries: List<KeptEntry>) {
        store.writing {
            for (removed in entries) {
                val entry = removed.row
                val group = entry.time?.let { time ->
                    entry.groupId?.let { id ->
                        store.restoreGroup(id, removed.groupName)
                        id.takeIf { joinable(it, entry.date, time) }
                    } ?: store.newGroup(removed.groupName)
                }
                store.restoreEntry(entry, group)
                store.entry(entry.id) ?: throw ConflictException("\"${entry.description}\" could not be brought back")
            }
        }
    }

    /** A copy of [entry] on [date] at [time] in [group]; a food is picked again now. Its id. */
    private fun copy(entry: FoodLog, date: String, time: String, group: Long): Long =
        store.copyEntry(entry.id, date, time, group, Instant.now().toString().takeIf { entry.foodName != null })

    /** Whether the account's group [id] is there with all its entries at [date] and [time], so that an entry may join it. */
    private fun joinable(id: Long, date: String, time: String): Boolean {
        if (!store.hasGroup(id)) return false
        return store.groupEntries(id).all { it.date == date && it.time == time }
    }

    /** A day and a time as a request gives them, as stored; else a 400. */
    private fun placeOf(date: String, time: String): Pair<String, String> = parseDate(date).toString() to parseTime(time)

    private companion object {
        /** More entries than a day holds: a mistake of the client rather than a meal. */
        const val MAX_AT_ONCE = 200
    }
}
