package dev.tobins.mealplanner.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every text field of the app says what it asks of the keyboard: `Typing.Sentence` (it starts a name or a sentence with a
 * capital letter) or `Typing.Plain` (it leaves the keyboard as it is), both of `ui/Controls.kt`. The framework's default
 * asks for nothing, so a field that says nothing would have its name typed in lower case without anyone having chosen that.
 * The check reads the source of the common code, without comments: each call of `AppTextField`, `TextField`,
 * `BasicTextField` and `OutlinedTextField` holds one of the two in its arguments.
 */
class TextFieldsSayTheirKeyboardTest {
    private val appFolder = File("src/commonMain/kotlin/dev/tobins/mealplanner/app")
    private val makeTheControls = "Controls.kt"
    private val call = Regex("""(?<!fun )\b(?:AppTextField|BasicTextField|OutlinedTextField|TextField)\(""")
    private val choices = listOf("Typing.Sentence", "Typing.Plain")

    private fun codeOf(source: String): String = source
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .lines().joinToString("\n") { it.substringBefore("//") }

    /** The text from the opening bracket at [open] to its closing one. */
    private fun argumentsFrom(code: String, open: Int): String {
        var depth = 0
        for (i in open until code.length) {
            if (code[i] == '(') depth++
            if (code[i] == ')' && --depth == 0) return code.substring(open, i + 1)
        }
        return code.substring(open)
    }

    /** One `file:line` for each call in [code] of file [name] whose arguments hold neither choice. */
    private fun callsWithoutChoice(name: String, code: String): List<String> = call.findAll(code)
        .filter { match -> choices.none { argumentsFrom(code, match.range.last).contains(it) } }
        .map { "$name:${code.substring(0, it.range.first).count { c -> c == '\n' } + 1}" }
        .toList()

    @Test
    fun everyTextFieldSaysWhetherItStartsWithACapital() {
        val files = appFolder.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != makeTheControls }.toList()
        val missing = files.flatMap { callsWithoutChoice(it.name, codeOf(it.readText())) }
        assertEquals(
            emptyList(), missing,
            "These text fields say nothing about the keyboard; add keyboardOptions = Typing.Sentence (a name or a sentence) " +
                "or Typing.Plain (anything else), with .copy(...) for a keyboard type or an action",
        )
    }

    @Test
    fun theCheckFindsFieldsAndNoticesOneWithoutAChoice() {
        val fields = files().sumOf { call.findAll(codeOf(it.readText())).count() }
        assertTrue(fields > 20, "The check found only $fields text fields; its pattern no longer matches the screens")
        val silent = "Column {\n    AppTextField(\n        name, { name = it },\n        singleLine = true,\n    )\n}"
        assertEquals(listOf("Silent.kt:2"), callsWithoutChoice("Silent.kt", silent))
        val chosen = silent.replace("singleLine = true,", "keyboardOptions = Typing.Plain.copy(imeAction = Done),")
        assertEquals(emptyList(), callsWithoutChoice("Chosen.kt", chosen))
    }

    private fun files() = appFolder.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != makeTheControls }
}
