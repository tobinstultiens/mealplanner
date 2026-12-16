package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The paste screen's state, without drawing it (issue 536). */
class PasteRecipeStateTest {
    @Test
    fun readItReadsTheTextAndNothingWhileTheFieldIsEmpty() {
        val state = PasteRecipeState()
        assertFalse(state.canRead)
        assertNull(state.read())
        state.text = " \n "
        assertFalse(state.canRead, "blanks are no text")
        assertNull(state.read())

        state.text = "Rice\nServes 3\n200 g rice\nBoil it."
        assertTrue(state.canRead)
        val recipe = state.read()!!
        assertEquals("Rice", recipe.name)
        assertEquals(3, recipe.servings)
        assertEquals(listOf("200 g rice"), recipe.ingredientLines)
        assertEquals("Boil it.", recipe.steps)
    }

    @Test
    fun theTextIsKeptOverARecreatedActivity() {
        val state = PasteRecipeState("Rice\n200 g rice")
        val saved = with(PasteRecipeState.Saver) { SaverScope { true }.save(state) }!!
        assertEquals("Rice\n200 g rice", PasteRecipeState.Saver.restore(saved)!!.text)
    }
}
