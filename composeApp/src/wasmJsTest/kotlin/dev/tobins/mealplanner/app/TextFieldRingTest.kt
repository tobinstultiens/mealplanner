package dev.tobins.mealplanner.app

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.window.ComposeViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

@JsFun("() => { const host = document.createElement('div'); host.id = 'ringTestHost'; host.style.cssText = 'position:fixed;left:0;top:0;width:600px;height:600px'; document.body.append(host); return host; }")
private external fun buildHost(): org.w3c.dom.Element

@JsFun("() => { const host = document.getElementById('ringTestHost'); if (host) host.remove(); }")
private external fun removeHost()

/**
 * The keyboard ring is not drawn around a text field, and the app knows a text field has the focus without the page's
 * accessibility elements, which Compose stops building after a dialog has been open (issue 379). A Compose update that
 * changes the element it looks for must fail here.
 */
@OptIn(ExperimentalComposeUiApi::class)
class TextFieldRingTest {
    /** A wait in real time: `runTest` skips the delays of its own scope. */
    private suspend fun pause() = withContext(Dispatchers.Default) { delay(300) }

    /** Checks [expected] for up to a second: Compose answers a focus change in a frame or two. */
    private suspend fun assertTextFieldFocused(expected: Boolean, message: String) {
        withContext(Dispatchers.Default) {
            repeat(20) {
                if (isTextFieldFocused() == expected) return@withContext
                delay(50)
            }
        }
        assertEquals(expected, isTextFieldFocused(), message)
    }

    @Test
    fun aTextFieldHasTheFocusOnlyWhileItHasIt_alsoAfterADialogWasOpenAndClosed() = runTest {
        val field = FocusRequester()
        val button = FocusRequester()
        var dialog by mutableStateOf(false)
        ComposeViewport(buildHost()) {
            MaterialTheme {
                Column {
                    TextField("", {}, Modifier.focusRequester(field), label = { Text("Search") })
                    Button({ dialog = true }, Modifier.focusRequester(button)) { Text("Open") }
                }
                if (dialog) {
                    AlertDialog(onDismissRequest = { dialog = false }, confirmButton = { Button({ dialog = false }) { Text("Close") } })
                }
            }
        }
        try {
            assertTextFieldFocused(false, "nothing is focused yet")
            pause()
            field.requestFocus()
            assertTextFieldFocused(true, "a focused text field")
            button.requestFocus()
            assertTextFieldFocused(false, "a focused button")

            dialog = true
            pause()
            dialog = false
            pause()
            assertTextFieldFocused(false, "a button after the dialog")
            field.requestFocus()
            assertTextFieldFocused(true, "a text field after the dialog")
        } finally {
            removeHost()
        }
    }
}
