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
import androidx.compose.ui.window.ComposeViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
    /** Waits in real time (`runTest` skips the delays of its own scope) until [condition] holds, for at most a second. */
    private suspend fun waitUntil(message: String, condition: () -> Boolean) {
        withContext(Dispatchers.Default) {
            repeat(50) {
                if (condition()) return@withContext
                delay(20)
            }
        }
        assertTrue(condition(), message)
    }

    @Test
    fun theElementsWithARoleAreTheSameAfterADialogWasOpenedAndClosed_andATextFieldIsATextbox() = runTest {
        var dialog by mutableStateOf(false)
        var label by mutableStateOf("Search")
        ComposeViewport(buildHost()) {
            MaterialTheme {
                Column {
                    TextField("", {}, label = { Text(label) })
                    Button({ dialog = true }) { Text("Open") }
                }
                if (dialog) {
                    AlertDialog(onDismissRequest = { dialog = false }, confirmButton = { Button({ dialog = false }) { Text("Close") } })
                }
            }
        }
        try {
            waitUntil("a text field is a textbox before the dialog") { elementsWithRole("textbox") > 0 }
            val before = elementsWithRole("")

            dialog = true
            waitUntil("the dialog's own elements") { elementsWithRole("") != before }
            dialog = false
            // A changed label makes Compose rebuild the elements, so that a tree frozen by the dialog shows.
            label = "Find"
            waitUntil("the elements with a role after the dialog are as many as before ($before)") { elementsWithRole("") == before }
            assertTrue(elementsWithRole("textbox") > 0, "a text field is a textbox after the dialog")
        } finally {
            removeHost()
        }
    }
}
