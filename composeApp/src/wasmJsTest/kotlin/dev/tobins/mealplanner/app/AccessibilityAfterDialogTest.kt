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
import androidx.compose.ui.window.ComposeViewport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

@JsFun("() => { const host = document.createElement('div'); host.id = 'a11yTestHost'; host.style.cssText = 'position:fixed;left:0;top:0;width:600px;height:600px'; document.body.append(host); return host; }")
private external fun buildHost(): org.w3c.dom.Element

@JsFun("() => { const host = document.getElementById('a11yTestHost'); if (host) host.remove(); }")
private external fun removeHost()

/** The number of elements with a role in the test host's shadow root: the page's accessibility tree. */
@JsFun("(role) => { const owner = Array.from(document.getElementById('a11yTestHost').querySelectorAll('*')).find((element) => element.shadowRoot); const root = owner && owner.shadowRoot; return root ? root.querySelectorAll(role ? '[role=' + role + ']' : '[role]').length : 0; }")
private external fun elementsWithRole(role: String): Int

/**
 * Opening and closing a dialog leaves the page's accessibility elements as they were (issue 379): Compose 1.12.2
 * stopped building them after a dialog had been open, so a screen reader had nothing left until a reload.
 */
@OptIn(ExperimentalComposeUiApi::class)
class AccessibilityAfterDialogTest {
    @Test
    fun theElementsWithARoleAreTheSameAfterADialogWasOpenedAndClosed_andATextFieldIsATextbox() = runTest {
        val deadline = TestDeadline()
        var dialog by mutableStateOf(false)
        var dialogComposed by mutableStateOf(false)
        var label by mutableStateOf("Search")
        ComposeViewport(buildHost()) {
            MaterialTheme {
                Column {
                    TextField("", {}, label = { Text(label) })
                    Button({ dialog = true }) { Text("Open") }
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
            deadline.awaitThat("a textbox for the text field before the dialog") { elementsWithRole("textbox") > 0 }
            val before = elementsWithRole("")

            dialog = true
            deadline.awaitThat("the dialog's content") { dialogComposed }
            dialog = false
            deadline.awaitThat("the dialog's content gone") { !dialogComposed }
            // A changed label makes Compose rebuild the elements, so that a tree frozen by the dialog shows.
            label = "Find"
            deadline.awaitThat("as many elements with a role after the dialog as before it ($before)") { elementsWithRole("") == before }
            assertTrue(elementsWithRole("textbox") > 0, "a text field is a textbox after the dialog")
        } finally {
            removeHost()
        }
    }
}
