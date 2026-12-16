package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings

/**
 * Whether the screen in front holds changes not saved yet, as its [UnsavedChangesGuard] reports it: the app reads it before
 * it opens something over that screen on its own (a shortcut on the icon, a tapped notification, an address), to keep what was typed.
 */
class UnsavedWork {
    private val unsaved = mutableSetOf<Any>()

    /** Whether any guard on screen reports changes not saved: a form over another (a new product over the recipe) does not hide the other's. */
    val dirty: Boolean get() = unsaved.isNotEmpty()

    /** The guard [guard] says whether its form holds changes not saved. */
    fun report(guard: Any, dirty: Boolean) {
        if (dirty) unsaved += guard else unsaved -= guard
    }
}

/** The [UnsavedWork] of the app; none in a screen drawn alone. */
val LocalUnsavedWork = staticCompositionLocalOf<UnsavedWork?> { null }

/**
 * Makes leaving a form safe: while [dirty] (the form differs from what was loaded or saved), going
 * back asks "Discard your changes?" first and calls [onLeave] only on "Discard"; without changes it
 * leaves at once. Covers the system back (the gesture, the browser's back) as well as the screen's
 * own arrow, which is the returned function: call it instead of [onLeave].
 *
 * The one place that handles the system back for such a screen: the screen must not also sit under
 * a [BackHandler] of its own, as the browser's one back would then reach both.
 */
@Composable
fun UnsavedChangesGuard(dirty: Boolean, onLeave: () -> Unit): () -> Unit {
    // Kept over a re-created activity: a question that was open is still open.
    var asking by rememberSaveable { mutableStateOf(false) }
    var rearm by remember { mutableIntStateOf(0) }
    val work = LocalUnsavedWork.current
    val guard = remember { Any() }
    DisposableEffect(work, guard, dirty) {
        work?.report(guard, dirty)
        onDispose { work?.report(guard, false) }
    }
    fun back() = if (dirty) asking = true else onLeave()
    BackHandler(enabled = true, rearm = rearm) {
        // The browser used up its history entry on this back; the next one must ask again.
        if (dirty) rearm++
        back()
    }
    if (asking) {
        DiscardDialog(onKeep = { asking = false }, onDiscard = { asking = false; onLeave() })
    }
    return ::back
}

@Composable
private fun DiscardDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    val t = LocalStrings.current
    ConfirmDialog(t(CommonMsg.DISCARD_CHANGES_TITLE), t(CommonMsg.DISCARD_CHANGES_TEXT), t(CommonMsg.KEEP_EDITING), t(CommonMsg.DISCARD), onKeep, onDiscard)
}

/** A further answer of a [ConfirmDialog] besides keeping and its action: [label] on the button, [onClick] when it is pressed. */
class ConfirmAnswer(val label: String, val onClick: () -> Unit)

/**
 * The app's confirm dialog: a [title], one sentence ([text]) and two buttons, [keepLabel] (which also dismisses) and
 * [actionLabel]. "Discard your changes?" and the recipe editor's question about an empty group are both this. With an
 * [other] answer (New food's question about a barcode another food has, issue 621) the three buttons are stacked at the
 * end, the action on top and keeping at the bottom, as three side by side do not fit a narrow phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmDialog(title: String, text: String, keepLabel: String, actionLabel: String, onKeep: () -> Unit, onAction: () -> Unit, other: ConfirmAnswer? = null) {
    BasicAlertDialog(onDismissRequest = onKeep) {
        Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor, tonalElevation = AlertDialogDefaults.TonalElevation) {
            ConfirmQuestion(title, text, keepLabel, actionLabel, onKeep, onAction, other)
        }
    }
}

/** The dialog's content: a dialog is a window of its own, so the screenshot test draws this part (see `Shot`). */
@Composable
internal fun DiscardQuestion(onKeep: () -> Unit, onDiscard: () -> Unit) {
    val t = LocalStrings.current
    ConfirmQuestion(t(CommonMsg.DISCARD_CHANGES_TITLE), t(CommonMsg.DISCARD_CHANGES_TEXT), t(CommonMsg.KEEP_EDITING), t(CommonMsg.DISCARD), onKeep, onDiscard)
}

/** What [ConfirmDialog] shows inside its window. */
@Composable
internal fun ConfirmQuestion(title: String, text: String, keepLabel: String, actionLabel: String, onKeep: () -> Unit, onAction: () -> Unit, other: ConfirmAnswer? = null) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (other != null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = androidx.compose.ui.Alignment.End) {
                TextButton(onClick = onAction) { Text(actionLabel, textAlign = TextAlign.End) }
                TextButton(onClick = other.onClick) { Text(other.label, textAlign = TextAlign.End) }
                TextButton(onClick = onKeep) { Text(keepLabel, textAlign = TextAlign.End) }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
            TextButton(onClick = onKeep) { Text(keepLabel) }
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}
