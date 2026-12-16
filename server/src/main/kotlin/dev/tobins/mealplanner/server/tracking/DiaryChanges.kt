package dev.tobins.mealplanner.server.tracking

import dev.tobins.mealplanner.api.DiaryCopied
import dev.tobins.mealplanner.api.DiaryCopyInput
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryRemoveInput
import dev.tobins.mealplanner.api.DiaryRemoved
import dev.tobins.mealplanner.api.DiaryRestoreInput
import dev.tobins.mealplanner.api.EntryPlaceInput
import dev.tobins.mealplanner.api.RemovedEntry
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
 * - a removal answers every entry it removed as it was ([RemovedEntry]), which "Undo" sends back to [restore]. The entry
 *   comes back with its own id, group, numbers and pick, so the diary is as it was, and a second "Undo" finds it there
 *   and changes nothing.
 *
 * A copy has the same foods, amounts, numbers and descriptions as the entries it copies: it counts what they counted, not the
 * food's values now, as the same meal eaten again. A serving of a pick of the week is copied as a serving of its recipe of
 * no pick, so that the pick's servings left stay what was eaten of it (a pick with none left would refuse one more).
 *
 * Another account's meal or entry is not there (404), as for the diary's other routes.
 */
class DiaryChanges(private val store: TrackingStore, private val diary: Diary) {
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
     * group goes with it, as when its time changes; one of a meal leaves it for a group of its own. A group it leaves empty
     * goes. Answers the day it is on then.
     */
    fun place(id: Long, input: EntryPlaceInput): DiaryDay {
        val (date, time) = placeOf(input.date, input.time)
        store.writing {
            val entry = store.entry(id) ?: throw NotFoundException("No log entry with id $id")
            val old = entry.groupId
            val group = input.groupId?.takeIf { it != old && joinable(it, date, time) }
                ?: old?.takeIf { store.entriesInGroup(it) == 1L || (entry.date == date && entry.time == time) }
                ?: store.newGroup()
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
     * Answers the day asked for and each entry removed as it was.
     */
    fun remove(input: DiaryRemoveInput): DiaryRemoved {
        val date = parseDate(input.date).toString()
        require(input.entryIds.size <= MAX_AT_ONCE) { "at most $MAX_AT_ONCE entries are removed at once" }
        val removed = store.writing {
            input.entryIds.distinct().mapNotNull { id ->
                store.entry(id)?.let { entry ->
                    val removed = entry.removed(entry.groupId?.let(store::groupName))
                    store.deleteEntry(entry.id)
                    entry.groupId?.let { if (store.entriesInGroup(it) == 0L) store.deleteGroup(it) }
                    removed
                }
            }
        }
        return DiaryRemoved(diary.day(date), removed)
    }

    /**
     * [DiaryRestoreInput.entries] put back as they were removed: each with its own id, in its own group (brought back with
     * its name when it went with it) while that group is at the entry's day and time, else in a group of its own. An entry
     * that is back already stays as it is; an id another account has is not this account's to bring back (404, and nothing
     * is put back). Its food or pick, gone since, is none, as it would be had the entry stayed. Answers the day asked for.
     */
    fun restore(input: DiaryRestoreInput): DiaryCopied {
        val date = parseDate(input.date).toString()
        require(input.entries.size <= MAX_AT_ONCE) { "at most $MAX_AT_ONCE entries are put back at once" }
        val ids = store.writing {
            input.entries.map { removed ->
                val entry = checked(removed)
                if (store.entry(entry.id) == null) {
                    val group = entry.time?.let { time ->
                        entry.groupId?.let { id ->
                            store.restoreGroup(id, entry.groupName)
                            id.takeIf { joinable(it, entry.date, time) }
                        } ?: store.newGroup(entry.groupName)
                    }
                    store.restoreEntry(entry.copy(groupId = group))
                    store.entry(entry.id) ?: throw NotFoundException("No log entry with id ${entry.id}")
                }
                entry.id
            }
        }
        return DiaryCopied(diary.day(date), ids)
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

    /** [entry] as stored, once its day, time and numbers are ones an entry can have; else a 400. */
    private fun checked(entry: RemovedEntry): RemovedEntry {
        require(entry.description.isNotBlank()) { "description must not be blank" }
        val numbers = listOf(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.fibreG)
        require(numbers.all { it == null || (it.isFinite() && it >= 0.0) }) { "an entry's numbers are non-negative" }
        require(entry.amount.let { it == null || (it.isFinite() && it > 0.0) }) { "amount must be positive" }
        return entry.copy(date = parseDate(entry.date).toString(), time = entry.time?.let(::parseTime))
    }

    private fun FoodLog.removed(groupName: String?) = RemovedEntry(
        id = id, date = date, time = time, groupId = groupId, groupName = groupName, description = description,
        kcal = kcal, proteinG = proteinG, carbsG = carbsG, fatG = fatG, fibreG = fibreG,
        ingredientId = ingredientId, foodName = foodName, amount = amount, unit = unit, counted = counted != 0L,
        pickedAt = pickedAt, pickId = pickId,
    )

    private companion object {
        /** More entries than a day holds: a mistake of the client rather than a meal. */
        const val MAX_AT_ONCE = 200
    }
}
