package dev.tobins.mealplanner.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * No screen writes a colour or a border of its own: colours come from `MaterialTheme` and its `appColors` (`ui/Theme.kt`
 * holds the palette of `docs/design/redesign/README.md`), and a card or a field has its hairline shadow from
 * `ui/Controls.kt`, so the look is decided in one place. The check reads the source of the common code, without comments:
 * a colour written as a number (`Color(0xFF...)`), a border (`.border(`, `BorderStroke`, an outlined Material component)
 * stands only in the files that make the look. `Illustrations.kt` draws the app's artwork in the colours of the launcher
 * icon.
 */
class ScreensWriteNoColourTest {
    private val appFolder = File("src/commonMain/kotlin/dev/tobins/mealplanner/app")
    private val makeTheLook = setOf("Theme.kt", "Controls.kt", "Illustrations.kt")

    private val forbidden = listOf(
        Regex("""Color\(\s*0x"""),
        Regex("""\.border\("""),
        Regex("""\bBorderStroke\b"""),
        Regex("""\bOutlined(?:Card|Button|TextField)\b"""),
    )

    private fun codeOf(source: String): String = source
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .lines().joinToString("\n") { it.substringBefore("//") }

    @Test
    fun onlyTheFilesThatMakeTheLookWriteColoursAndBorders() {
        val found = appFolder.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name !in makeTheLook }
            .flatMap { file ->
                codeOf(file.readText()).lines().withIndex().flatMap { (index, line) ->
                    forbidden.filter { it.containsMatchIn(line) }.map { "${file.name}:${index + 1}: ${line.trim()}" }
                }
            }
            .toList()
        assertEquals(emptyList(), found, "These lines write a colour or a border of their own; use the theme's roles or the controls of ui/Controls.kt")
    }
}
