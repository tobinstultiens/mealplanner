package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeyboardMakesRoom
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe

/**
 * "Paste a recipe" (issues 536 and 537), the first screen of `docs/design/recipes-ux/New.dc.html`: the title with the
 * cross, a line that says what happens, the field for the text or a link, and "Type it instead" and "Read it" side by
 * side. "Read it" reads the text, or has the server read the linked page ([PasteRecipeState.read]), and hands the recipe
 * to [onRead], which opens the editor filled in and not saved; while a link is read, and when it could not be, the line
 * under the field says so. "Type it instead" is [onTypeInstead], the empty editor; the cross and Back are [onClose], which
 * drops the text without asking. The field has the focus and the keyboard when the screen opens, so that the keyboard's
 * clipboard is one press away; the text is kept over a re-created activity, not over a reload of the web page.
 */
@Composable
fun PasteRecipeScreen(api: ApiClient, onRead: (PastedRecipe) -> Unit, onTypeInstead: () -> Unit, onClose: () -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val server = remember(api) { api.pasteRecipeServer() }
    val state = rememberSaveable(saver = PasteRecipeState.saver(server, scope)) { PasteRecipeState(server, scope) }
    val field = remember { FocusRequester() }
    BackHandler(enabled = true, onBack = onClose)
    // The keyboard makes room below the buttons instead of sliding the window, title and all, up under the status bar.
    KeyboardMakesRoom()
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }

    Scaffold(Modifier.imePadding(), containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            EditorHeader(t(RecipesMsg.NEW_RECIPE), onClose = onClose)
            Column(
                Modifier.weight(1f).padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = Spacing.ScreenEdge),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    t(RecipesMsg.PASTE_INTRO),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppTextField(
                    state.text, { state.text = it },
                    modifier = Modifier.weight(1f).fillMaxWidth().focusRequester(field),
                    description = t(RecipesMsg.PASTE_FIELD),
                    fillHeight = true,
                    keyboardOptions = Typing.Sentence,
                    // Said aloud as it comes: the person pressed "Read it" and waits for an answer.
                    supportingText = (state.problem ?: t(RecipesMsg.LINK_READING).takeIf { state.reading })?.let { said ->
                        { Text(said, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    },
                    isError = state.problem != null,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val big = Modifier.weight(1f).heightIn(min = 48.dp)
                    SecondaryButton(onTypeInstead, big) { ButtonText(t(RecipesMsg.TYPE_IT_INSTEAD), FontWeight.SemiBold) }
                    PrimaryButton({ state.read(onRead) }, big, enabled = state.canRead) { ButtonText(t(RecipesMsg.READ_IT), FontWeight.Bold) }
                }
            }
        }
    }
}

/** A word of the two buttons: centred, so that one wrapped to two lines on a narrow screen with large text stays even. */
@Composable
private fun ButtonText(text: String, weight: FontWeight) {
    Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = weight), textAlign = TextAlign.Center)
}
