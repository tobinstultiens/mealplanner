package dev.tobins.mealplanner.search

import kotlin.test.Test
import kotlin.test.assertEquals

class FoldedTest {
    @Test
    fun caseAndAccentsAreLeftOutAndEveryCharacterStaysOne() {
        assertEquals("creme fraiche", folded("Crème Fraîche"))
        assertEquals("entrecote", folded("ENTRECÔTE"))
        assertEquals("a la creme", folded("à la crème"))
        assertEquals("rauw", folded("rauw"))
        assertEquals("Crème Fraîche".length, folded("Crème Fraîche").length)
    }
}
