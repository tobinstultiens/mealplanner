package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.SettingsStorage
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberTextSharing
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.appClock
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.todayIso
import dev.tobins.mealplanner.recipes.pasted.PastedRecipe
import kotlinx.coroutines.launch
import kotlin.time.ExperimentalTime

/**
 * "Ask Claude or ChatGPT" (issue 539), in the family of the paste screen: the title with the cross, a line that says what to
 * do, the servings, which of the week's offers the request lists (issue 573: the choice is kept in [storage]), the request as
 * it will leave the app, and "Copy the request" and "Share" side by side ("Copy the request" alone in a browser without a
 * share). The request can be selected, so that a part of it can be copied too.
 *
 * After a copy, or a share in which an app was chosen (not one closed without a choice), and while this screen is open, the app looks at the clipboard once each time it comes back to
 * the front ([AskAssistantState.lookAtClipboard]) and hands a recipe it finds to [onFound], which opens the editor filled in
 * and not saved. A browser never looks: the line says to paste the answer with "Paste a recipe". The cross and Back are
 * [onClose], which ends the watch. [opened] are the answers opened before, which outlive this screen.
 */
@OptIn(ExperimentalTime::class)
@Composable
internal fun AskAssistantScreen(
    api: ApiClient,
    opened: AnswersOpened,
    storage: SettingsStorage,
    onFound: (PastedRecipe) -> Unit,
    onClose: () -> Unit,
) {
    val t = LocalStrings.current
    val server = remember(api) { api.askAssistantServer() }
    val week = remember { mondayOf(todayIso()) }
    val state = rememberSaveable(saver = AskAssistantState.saver(server, week, opened, storage)) { AskAssistantState(server, week, opened, storage) }
    val sharing = rememberTextSharing()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val found = rememberUpdatedState(onFound)
    // The height of the buttons' row: the bar that says the request was copied stands above it, not over "Share".
    var buttonsHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    BackHandler(enabled = true, onBack = onClose)
    LaunchedEffect(state, state.reloads) { state.load() }
    // Each return to the front, not the first draw: the app was away only after a share or a copy took the person elsewhere.
    val returns = rememberFrontReturns()
    LaunchedEffect(returns) {
        if (returns > 0 && sharing.readsClipboardByItself) state.lookAtClipboard(appClock.now(), sharing::read)?.let { found.value(it) }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = {
        Box(Modifier.padding(bottom = with(density) { buttonsHeight.toDp() } + Spacing.ScreenEdge)) { AppSnackbarHost(snackbar) }
    }) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            EditorHeader(t(RecipesMsg.NEW_RECIPE), onClose = onClose)
            val facts = state.facts
            if (facts is Load.Failed) {
                ErrorMessage(t(RecipesMsg.ASK_LOAD_FAILED), facts) { state.reload() }
                return@Column
            }
            if (facts !is Load.Ready) {
                LoadingState()
                return@Column
            }
            // Null only for "All offers" that could not be loaded: then there is nothing to copy or share.
            val request = state.request(t)
            Column(
                Modifier.weight(1f).padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = Spacing.ScreenEdge),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    t.onWeb(RecipesMsg.ASK_INTRO, RecipesMsg.ASK_INTRO_BROWSER),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Servings(state.servings ?: AskAssistantState.DEFAULT_SERVINGS, enabled = true, onStep = state::stepServings)
                state.offersLine(t)?.let { line -> OffersChoice(state.offersChoice, line, state.allOffersFailed, state::reload, state::chooseOffers) }
                if (request == null) return@Column
                RequestText(request, Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth().onSizeChanged { buttonsHeight = it.height }, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val big = Modifier.weight(1f).heightIn(min = 48.dp)
                    val copy = {
                        scope.launch {
                            if (sharing.copy(request)) {
                                state.sent(appClock.now())
                                snackbar.showSnackbar(t(RecipesMsg.ASK_COPIED))
                            } else {
                                snackbar.showSnackbar(t(RecipesMsg.ASK_COPY_FAILED))
                            }
                        }
                        Unit
                    }
                    if (sharing.canShare) {
                        SecondaryButton(copy, big) { ButtonText(t(RecipesMsg.ASK_COPY), FontWeight.SemiBold) }
                        PrimaryButton({ sharing.share(request) { state.sent(appClock.now()) } }, big) { ButtonText(t(RecipesMsg.ASK_SHARE), FontWeight.Bold) }
                    } else {
                        PrimaryButton(copy, big) { ButtonText(t(RecipesMsg.ASK_COPY), FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

/**
 * The card under the servings (issue 573): which of the week's offers the request lists, three choices in one row, and the
 * [line] that says what the [chosen] one gives and how many, or, when the list of all offers could not be [failed] to load,
 * that and Try again ([onRetry]).
 */
@Composable
private fun OffersChoice(chosen: OffersInRequest, line: String, failed: Boolean, onRetry: () -> Unit, onChoose: (OffersInRequest) -> Unit) {
    val t = LocalStrings.current
    val shape = MaterialTheme.shapes.small
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(t(RecipesMsg.ASK_OFFERS_TITLE), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp), color = muted)
        val choices = listOf(
            OffersInRequest.MINE to t(RecipesMsg.ASK_OFFERS_MINE),
            OffersInRequest.ALL to t(RecipesMsg.ASK_OFFERS_ALL),
            OffersInRequest.NONE to t(RecipesMsg.ASK_OFFERS_NONE),
        )
        val label = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        Segments(choices, chosen, onChoose, label, chosenStyle = label.copy(fontWeight = FontWeight.Bold), role = Role.RadioButton)
        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp), color = muted)
        if (failed) TextButton(onClick = onRetry) { Text(t(CommonMsg.TRY_AGAIN)) }
    }
}

/** The request as it leaves the app, on the field's surface, scrolled within and selectable. */
@Composable
private fun RequestText(text: String, modifier: Modifier) {
    val shape = MaterialTheme.shapes.small
    Box(modifier.hairlineShadow(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)) {
        SelectionContainer(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** A word of the two buttons, centred as the paste screen's, so that one wrapped on a narrow screen with large text stays even. */
@Composable
private fun ButtonText(text: String, weight: FontWeight) {
    Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = weight), textAlign = TextAlign.Center)
}
