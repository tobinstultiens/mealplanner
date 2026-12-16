package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import dev.tobins.mealplanner.recipes.pasted.RecipeReader

/**
 * The paste screen's state (issue 536): the [text] in its field, kept over a re-created activity ([Saver]), and what its
 * two buttons start the editor with. It asks no server: the text is read in the app, by rules ([RecipeReader]), and the
 * editor looks the ingredient lines up as it does typed ones ([RecipeEditorState.Place.pasted]).
 */
internal class PasteRecipeState(text: String = "") {
    var text: String by mutableStateOf(text)

    /** "Read it" reads only a text with something in it. */
    val canRead: Boolean get() = text.isNotBlank()

    /** What "Read it" opens the editor with: the recipe the text gives; null while the field is empty. */
    fun read(): PastedRecipe? = text.takeIf { it.isNotBlank() }?.let(RecipeReader::read)

    companion object {
        val Saver: Saver<PasteRecipeState, String> = Saver(save = { it.text }, restore = { PasteRecipeState(it) })
    }
}
