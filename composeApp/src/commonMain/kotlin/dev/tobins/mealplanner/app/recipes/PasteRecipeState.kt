package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.api.LinkedRecipe
import dev.tobins.mealplanner.api.RecipeLinkReason
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.reasonOf
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import dev.tobins.mealplanner.recipes.pasted.RecipeReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The paste screen's state (issues 536 and 537): the [text] in its field, kept over a re-created activity ([saver]), and
 * what "Read it" starts the editor with. A text is read in the app, by rules ([RecipeReader]), and the editor looks the
 * ingredient lines up as it does typed ones ([RecipeEditorState.Place.pasted]). A text that is one web address
 * ([linkIn]) is read by the server from the recipe data the page publishes ([PasteRecipeServer.readLink]), in the
 * screen's [scope], one at a time; when that fails, [problem] says why and that the text can be pasted instead, and the
 * field keeps what was typed.
 */
internal class PasteRecipeState(private val server: PasteRecipeServer, private val scope: CoroutineScope, text: String = "") {
    private var typed: String by mutableStateOf(text)

    private var readingJob: Job? = null

    /**
     * What is in the field; changing it takes away what was said about the link it held and gives up reading that link,
     * so that its answer, which is no longer for what the field says, opens nothing and says nothing.
     */
    var text: String
        get() = typed
        set(value) {
            if (value != typed) {
                readingJob?.cancel()
                readingJob = null
                reading = false
            }
            typed = value
            problem = null
        }

    /** True while the server reads a link. */
    var reading: Boolean by mutableStateOf(false)
        private set

    /** Why the link in the field was not read, as a sentence; null when nothing went wrong. */
    var problem: String? by mutableStateOf(null)
        private set

    /** "Read it" reads only a text with something in it, and one link at a time. */
    val canRead: Boolean get() = text.isNotBlank() && !reading

    /**
     * Reads the field and hands the recipe to [onRead], which opens the editor: a text at once, a link once the server
     * has read it. An `http://` link is not asked for: the server reads only `https`, so it is told so (not that the page
     * could not be read). Ignored while the field is empty or a link is being read.
     */
    fun read(onRead: (PastedRecipe) -> Unit) {
        if (!canRead) return
        val link = linkIn(text)
        when {
            link == null -> onRead(RecipeReader.read(text))
            !link.startsWith("https://", ignoreCase = true) -> problem = Strings.current(RecipesMsg.LINK_NOT_HTTPS)
            else -> readLink(link, onRead)
        }
    }

    private fun readLink(link: String, onRead: (PastedRecipe) -> Unit) {
        reading = true
        readingJob = scope.launch {
            val result = load { server.readLink(link) }
            readingJob = null
            reading = false
            when (result) {
                is Load.Ready -> onRead(result.value.toPasted())
                is Load.Failed -> problem = sentenceFor(result)
                Load.Loading -> {}
            }
        }
    }

    companion object {
        fun saver(server: PasteRecipeServer, scope: CoroutineScope): Saver<PasteRecipeState, String> =
            Saver(save = { it.text }, restore = { PasteRecipeState(server, scope, it) })
    }
}

private val webAddress = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

/**
 * The web address [text] is, when the whole of it, trimmed, is one `https://` or `http://` address; null for any other
 * text, also one with a link among other words, which is read as a text. The one place that decides what a link is.
 */
internal fun linkIn(text: String): String? = text.trim().takeIf(webAddress::matches)

/** A linked page's recipe as a pasted text's: what the editor is filled with, none of it from the fixed form. */
private fun LinkedRecipe.toPasted() = PastedRecipe(name, servings, minutes, ingredientLines, steps, fixedForm = false)

/**
 * What the screen says of a link that was not read: the server's reason in the app's words, each offering to paste the
 * text instead. A server from before links has no such route (404), so it is said as one that does not read them.
 */
private fun sentenceFor(failed: Load.Failed): String {
    val msg = when {
        failed.reason == RecipeLinkReason.NO_RECIPE -> RecipesMsg.LINK_NO_RECIPE
        failed.reason == RecipeLinkReason.NOT_READ -> RecipesMsg.LINK_NOT_READ
        failed.reason == RecipeLinkReason.BUSY -> RecipesMsg.LINK_BUSY
        failed.reason == RecipeLinkReason.OFF || failed.status == 404 -> RecipesMsg.LINK_OFF
        else -> null
    }
    return msg?.let { Strings.current(it) } ?: Strings.current(RecipesMsg.LINK_FAILED, reasonOf(failed).trimEnd('.'))
}
