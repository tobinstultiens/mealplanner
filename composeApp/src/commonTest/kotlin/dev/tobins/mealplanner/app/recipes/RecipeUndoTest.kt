package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The bar with "Undo" after "Duplicate" or "Delete" on a recipe's page: how long it shows, and that it is taken back once. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeUndoTest {
    private val deleted = RecipeUndoOffer.Deleted(4, "Stew")
    private val copied = RecipeUndoOffer.Copied(copyId = 9, originalId = 4)

    @Test
    fun theBarShowsForFiveSecondsAsTheDiarysDoes() = runTest {
        val undo = RecipeUndo(backgroundScope)

        undo.offer(deleted)
        advanceTimeBy(4_900)
        assertEquals(deleted, undo.offered)
        advanceTimeBy(200)
        assertNull(undo.offered)
        assertFalse(undo.take(deleted), "too late: nothing is taken back")
    }

    @Test
    fun anOfferIsTakenBackOnceAndANewOneTakesThePlaceOfTheOld() = runTest {
        val undo = RecipeUndo(backgroundScope)

        undo.offer(deleted)
        undo.offer(copied)
        assertFalse(undo.take(deleted), "the newer offer took its place")
        assertTrue(undo.take(copied))
        assertNull(undo.offered)
        assertFalse(undo.take(copied), "once only")
    }

    @Test
    fun theBarStaysThroughARecreatedActivityForTheTimeItHadLeft() = runTest {
        val undo = RecipeUndo(backgroundScope)
        undo.offer(deleted)
        advanceTimeBy(3_000)
        runCurrent()

        val saver = RecipeUndo.saver(backgroundScope)
        val kept = with(saver) { SaverScope { true }.save(undo) }!!
        val again = saver.restore(kept)!!

        assertEquals(deleted, again.offered)
        advanceTimeBy(1_900)
        assertEquals(deleted, again.offered)
        advanceTimeBy(200)
        assertNull(again.offered)
    }

    @Test
    fun withNoBarNothingIsKept() = runTest {
        val saver = RecipeUndo.saver(backgroundScope)

        assertNull(with(saver) { SaverScope { true }.save(RecipeUndo(backgroundScope)) })
    }
}
