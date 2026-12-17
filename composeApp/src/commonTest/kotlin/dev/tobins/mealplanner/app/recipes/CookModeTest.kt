package dev.tobins.mealplanner.app.recipes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CookModeTest {
    @Test
    fun cookModeShowsTheEditorsRowsInOrder() {
        val text = "Prepare everything first.\n\n1. Brown the chicken.\n2. Add the milk.\n3) Simmer.\n\nServe with rice."
        assertEquals(
            listOf("Prepare everything first.", "Brown the chicken.", "Add the milk.", "Simmer.", "Serve with rice."),
            cookSteps(text),
        )
        assertEquals(RecipeSteps.read(text).map { it.text }, cookSteps(text))
    }

    @Test
    fun anAllNumberedTextShowsItsItems() {
        assertEquals(listOf("Chop.", "Fry.", "Serve."), cookSteps("1. Chop.\n2. Fry.\n3. Serve."))
        // Lines right under a numbered line are part of its step, joined by a space.
        assertEquals(listOf("Chop. Keep the skins.", "Fry."), cookSteps("1. Chop.\nKeep the skins.\n2. Fry."))
    }

    @Test
    fun anAllParagraphsTextShowsItsParagraphs() {
        assertEquals(listOf("Chop the onion.", "Fry it.", "Serve."), cookSteps("Chop the onion.\n\nFry it.\n\nServe."))
    }

    @Test
    fun fourStepsTypedOnePerLineAreFourSteps() {
        val typed = "Chop the onion\nFry it in butter\nAdd the rice and water\nSimmer for 15 minutes"
        assertEquals(4, cookSteps(typed).size)
        assertEquals("Add the rice and water", cookSteps(typed)[2])
    }

    @Test
    fun noInstructionsMeansNoSteps() {
        assertEquals(emptyList(), cookSteps(""))
        assertEquals(emptyList(), cookSteps("  \n\n"))
    }

    @Test
    fun theFirstStepNotDoneIsTheCurrentOne() {
        var progress = CookProgress()
        assertEquals(0, progress.currentStep(3))
        progress = progress.toggleStep(0)
        assertEquals(1, progress.currentStep(3))
        progress = progress.toggleStep(2).toggleStep(1)
        assertNull(progress.currentStep(3))
        // Taking a step back makes it the current one again.
        assertEquals(1, progress.toggleStep(1).currentStep(3))
    }

    @Test
    fun anIngredientIsTickedAndUntickedByTappingItAgain() {
        val ticked = CookProgress().toggleIngredient(2).toggleIngredient(0)
        assertEquals(setOf(0, 2), ticked.ingredients)
        assertEquals(setOf(2), ticked.toggleIngredient(0).ingredients)
        assertEquals(emptySet(), ticked.steps)
    }

    @Test
    fun theTicksSurviveBeingSaved() {
        val saver = CookProgress.Saver
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        val progress = CookProgress(setOf(1, 4), setOf(0))
        assertEquals(progress, saver.restore(with(saver) { scope.save(progress)!! }))
        val none = CookProgress()
        assertEquals(none, saver.restore(with(saver) { scope.save(none)!! }))
    }
}
