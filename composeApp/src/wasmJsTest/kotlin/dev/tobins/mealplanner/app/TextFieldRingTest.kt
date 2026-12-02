package dev.tobins.mealplanner.app

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.window.ComposeViewport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse

@JsFun("() => { const host = document.createElement('div'); host.id = 'ringTestHost'; host.style.cssText = 'position:fixed;left:0;top:0;width:600px;height:600px'; document.body.append(host); return host; }")
private external fun buildHost(): org.w3c.dom.Element

@JsFun("() => Array.from(document.body.querySelectorAll('*')).some((element) => element.shadowRoot)")
private external fun hasShadowHost(): Boolean

@JsFun("() => { const host = document.getElementById('ringTestHost'); if (host) host.remove(); }")
private external fun removeHost()

/**
 * The keyboard ring is not drawn around a text field, and the app knows a text field has the focus without the page's
 * accessibility elements, which Compose stops building after a dialog has been open (issue 379). A Compose update that
 * changes the element it looks for must fail here.
 */
@OptIn(ExperimentalComposeUiApi::class)
class TextFieldRingTest {
    @Test
    fun aTextFieldHasTheFocusOnlyWhileItHasIt_alsoAfterADialogWasOpenAndClosed() = runTest {
        val deadline = TestDeadline()
        val field = FocusRequester()
        val button = FocusRequester()
        var dialog by mutableStateOf(false)
        var dialogComposed by mutableStateOf(false)
        ComposeViewport(buildHost()) {
            MaterialTheme {
                Column {
                    TextField("", {}, Modifier.focusRequester(field), label = { Text("Search") })
                    Button({ dialog = true }, Modifier.focusRequester(button)) { Text("Open") }
                }
                if (dialog) {
                    AlertDialog(
                        onDismissRequest = { dialog = false },
                        confirmButton = {
                            Button({ dialog = false }) { Text("Close") }
                            DisposableEffect(Unit) {
                                dialogComposed = true
                                onDispose { dialogComposed = false }
                            }
                        },
                    )
                }
            }
        }
        try {
            deadline.awaitThat("the page's first frame") { hasShadowHost() }
            assertFalse(isTextFieldFocused(), "nothing is focused yet")
            field.requestFocus()
            deadline.awaitThat("a focused text field") { isTextFieldFocused() }
            button.requestFocus()
            deadline.awaitThat("a focused button without a text field's element") { !isTextFieldFocused() }

            dialog = true
            deadline.awaitThat("the dialog's content") { dialogComposed }
            dialog = false
            deadline.awaitThat("the dialog's content gone") { !dialogComposed }
            deadline.awaitThat("a button after the dialog") { !isTextFieldFocused() }
            field.requestFocus()
            deadline.awaitThat("a focused text field after the dialog") { isTextFieldFocused() }
        } finally {
            removeHost()
        }
    }
}
