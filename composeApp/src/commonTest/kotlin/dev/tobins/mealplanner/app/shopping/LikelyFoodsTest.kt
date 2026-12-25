package dev.tobins.mealplanner.app.shopping

import kotlin.test.Test
import kotlin.test.assertEquals

/** Which of the account's foods the sheet "Which food is …?" offers first for a line's text (issue 795). */
class LikelyFoodsTest {
    private val foods = listOf("Milk, light", "Mayonnaise", "Eggplant", "Egg", "Chicken thigh fillet", "Chicken fillet", "Kipfilet", "Crème fraîche", "Ei")
        .mapIndexed { id, name -> food(id.toLong(), name) }

    private fun likely(text: String) = likelyFoods(text, foods).map { it.name }

    @Test
    fun aFoodThatSharesALaterWordComesBeforeOneThatSharesTheFirst() {
        assertEquals(listOf("Mayonnaise", "Milk, light"), likely("light mayo"))
        assertEquals(listOf("Chicken thigh fillet", "Chicken fillet"), likely("chicken thighs"))
    }

    @Test
    fun theShortestNameComesFirstAmongEquals() = assertEquals(listOf("Egg", "Eggplant"), likely("eggs"))

    @Test
    fun aNameWithinALongerWordAndAccentsMakeNoDifference() {
        assertEquals(listOf("Kipfilet"), likely("kipfiletblokjes"))
        assertEquals(listOf("Crème fraîche"), likely("creme fraiche"))
    }

    @Test
    fun aTextThatSharesNothingHasNoLikelyFood() {
        assertEquals(emptyList(), likely("gochujang"))
        assertEquals(emptyList(), likely("prei"), "“Ei” is too short to be looked for in a word")
        assertEquals(emptyList(), likely("1 %"))
    }
}
