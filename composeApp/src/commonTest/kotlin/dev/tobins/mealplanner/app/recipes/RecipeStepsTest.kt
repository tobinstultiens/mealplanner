package dev.tobins.mealplanner.app.recipes

import kotlin.test.Test
import kotlin.test.assertEquals

/** A recipe's text as steps and back (issue 641), without drawing the editor. */
class RecipeStepsTest {
    private val numbered = "1. Brown the chicken in a heavy pan.\n2. Stir in the spinach until it wilts.\n3. Add the coconut milk."
    private val lines = "Wash the rice.\nCook it for 12 minutes.\nLet it stand."
    private val paragraphs = "Wash the rice.\n\nCook it for 12 minutes.\n\nLet it stand."

    /** The sample recipe of the reference pictures: a paragraph, three numbered lines, a paragraph. */
    private val mixed = "Season the chicken and brown it in a heavy pan.\n\n" +
        "1. Add the coconut milk and the lemon juice.\n2. Cover and cook gently for 40 minutes.\n3. Stir in the spinach until it wilts.\n\n" +
        "Serve with rice or flatbread."

    private fun words(text: String) = RecipeSteps.read(text).map { it.text }

    @Test
    fun eachFormIsReadAsItsSteps() {
        assertEquals(listOf("Brown the chicken in a heavy pan.", "Stir in the spinach until it wilts.", "Add the coconut milk."), words(numbered))
        assertEquals(listOf("Wash the rice.", "Cook it for 12 minutes.", "Let it stand."), words(lines))
        assertEquals(listOf("Wash the rice.", "Cook it for 12 minutes.", "Let it stand."), words(paragraphs))
        assertEquals(
            listOf(
                "Season the chicken and brown it in a heavy pan.", "Add the coconut milk and the lemon juice.",
                "Cover and cook gently for 40 minutes.", "Stir in the spinach until it wilts.", "Serve with rice or flatbread.",
            ),
            words(mixed),
        )
        assertEquals(emptyList(), RecipeSteps.read(""))
    }

    @Test
    fun aTextReadIntoStepsAndWrittenBackUnchangedIsTheSameText() {
        for (text in listOf(numbered, lines, paragraphs, mixed, "One step only.", "1. One numbered step.")) {
            assertEquals(text, RecipeSteps.write(RecipeSteps.read(text)), text)
        }
    }

    @Test
    fun aLineUnderANumberedOneWithoutAnEmptyLineBelongsToIt() {
        val text = "1. Cover the pan\nand cook gently.\n2. Serve."
        assertEquals(listOf("Cover the pan\nand cook gently.", "Serve."), words(text))
        assertEquals(text, RecipeSteps.write(RecipeSteps.read(text)))
    }

    @Test
    fun aDraftOpenedAndSavedWithoutAChangeToItsStepsKeepsItsTextToTheLetter() {
        val odd = "Steps:\n  1) Soften the leek.\n  2) Crack in the eggs.\n\n\nEnjoy!\n"
        val draft = RecipeDraft(instructions = odd)
        assertEquals(odd, draft.instructionsText)
        // Opened and closed again, typed and typed back: still the text as it was.
        assertEquals(odd, draft.changingStep(1, "Soften").changingStep(1, "Soften the leek.").instructionsText)
    }

    @Test
    fun aStepAddedToAnEmptyRecipeIsANumberedLineAndTheNextFollowsTheText() {
        val draft = RecipeDraft().addingStep("Brown the chicken.").addingStep("  Stir in the spinach.\n").addingStep("   ")
        assertEquals("1. Brown the chicken.\n2. Stir in the spinach.", draft.instructionsText)
        assertEquals("Wash the rice.\n\nCook it for 12 minutes.\n\nLet it stand.\n\nServe.", RecipeDraft(instructions = paragraphs).addingStep("Serve.").instructionsText)
        assertEquals("Wash the rice.\nCook it for 12 minutes.\nLet it stand.\nServe.", RecipeDraft(instructions = lines).addingStep("Serve.").instructionsText)
        // In a text with numbered steps a new one is numbered, after a paragraph with an empty line before it.
        assertEquals("$mixed\n\n4. Garnish with coriander.", RecipeDraft(instructions = mixed).addingStep("Garnish with coriander.").instructionsText)
    }

    @Test
    fun aStepChangedIsWrittenInItsFormAndTheRestStays() {
        assertEquals(
            "1. Brown the chicken in a heavy pan.\n2. Stir in the spinach.\n3. Add the coconut milk.",
            RecipeDraft(instructions = numbered).changingStep(1, "Stir in the spinach.").instructionsText,
        )
        assertEquals(
            mixed.replace("Serve with rice or flatbread.", "Serve with rice."),
            RecipeDraft(instructions = mixed).changingStep(4, "Serve with rice.").instructionsText,
        )
        // A line break typed is a space: a step stays one.
        assertEquals(
            "1. Brown it well.\n2. Stir in the spinach until it wilts.\n3. Add the coconut milk.",
            RecipeDraft(instructions = numbered).changingStep(0, "Brown it\nwell.").instructionsText,
        )
    }

    @Test
    fun aStepMovedIsRenumberedAndTheEmptyLinesStayWhereTheyWere() {
        assertEquals(
            "1. Brown the chicken in a heavy pan.\n2. Add the coconut milk.\n3. Stir in the spinach until it wilts.",
            RecipeDraft(instructions = numbered).movingStep(2, -1).instructionsText,
        )
        assertEquals("Cook it for 12 minutes.\n\nWash the rice.\n\nLet it stand.", RecipeDraft(instructions = paragraphs).movingStep(0, 1).instructionsText)
        // The paragraph moved under the first numbered line keeps an empty line before it, or it would join that step.
        val moved = RecipeDraft(instructions = mixed).movingStep(0, 1)
        assertEquals(
            "1. Add the coconut milk and the lemon juice.\n\nSeason the chicken and brown it in a heavy pan.\n2. Cover and cook gently for 40 minutes.\n" +
                "3. Stir in the spinach until it wilts.\n\nServe with rice or flatbread.",
            moved.instructionsText,
        )
        assertEquals(moved.steps.map { it.text }, words(moved.instructionsText))
        // At either end nothing moves.
        assertEquals(numbered, RecipeDraft(instructions = numbered).movingStep(0, -1).movingStep(2, 1).instructionsText)
    }

    @Test
    fun aStepRemovedIsGoneAndTheNextKeepsTheEmptyLineBeforeIt() {
        assertEquals("1. Brown the chicken in a heavy pan.\n2. Add the coconut milk.", RecipeDraft(instructions = numbered).removingStep(1).instructionsText)
        assertEquals(
            "Season the chicken and brown it in a heavy pan.\n\n1. Cover and cook gently for 40 minutes.\n2. Stir in the spinach until it wilts.\n\nServe with rice or flatbread.",
            RecipeDraft(instructions = mixed).removingStep(1).instructionsText,
        )
        assertEquals("", RecipeDraft(instructions = "1. Only.").removingStep(0).instructionsText)
    }

    @Test
    fun aStepWithoutWordsIsNotWritten() {
        assertEquals("1. Brown the chicken in a heavy pan.\n2. Add the coconut milk.", RecipeDraft(instructions = numbered).changingStep(1, " ").instructionsText)
    }

    @Test
    fun theSaveSendsTheStepsAsText() {
        val draft = RecipeDraft(title = "Rice", rows = listOf(DraftRow(0, "100", "g", "rice", null, null))).addingStep("Wash the rice.")
        assertEquals("1. Wash the rice.", draft.input().instructions)
    }
}
