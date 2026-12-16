package dev.tobins.mealplanner.server.recipes.links

/**
 * A value of a page's recipe data as plain text (issue 537). Pages put HTML in their data more often than not (`<p>`,
 * `<br>`, `&amp;`, `&#8217;`); it is taken out, so that the editor shows text and nothing of the page is markup:
 * tags go (a paragraph, a line break or a list item ends a line), entities become their characters, control characters
 * and runs of spaces go, and the `](` of a Markdown link is broken up, so that the recipe's page, which shows its steps
 * as Markdown, does not make it a link.
 */
internal object PlainText {
    private val lineEnds = Regex("<\\s*(?:br|/p|/li|/div|/h[1-6])\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[^>]*>")
    private val entity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
    private val controls = Regex("[\\p{Cntrl}&&[^\\n]]")
    private val spaces = Regex("[\\s&&[^\\n]]+")
    private val markdownLink = Regex("]\\s*\\(")

    /** [text] as lines of plain text, without empty ones. */
    fun lines(text: String): List<String> {
        val bare = decode(text.replace(lineEnds, "\n").replace(tag, " "))
        return bare.replace(controls, " ")
            .replace(markdownLink, "] (")
            .split('\n')
            .map { it.replace(spaces, " ").trim() }
            .filter { it.isNotEmpty() }
    }

    /** [text] as one line of plain text. */
    fun line(text: String): String = lines(text).joinToString(" ")

    /** [text] cut to at most [max] characters, at the end of a line when there is one. */
    fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        val cut = text.take(max)
        return cut.substringBeforeLast('\n', cut).trim()
    }

    private fun decode(text: String): String = text.replace(entity) { match ->
        val name = match.groupValues[1]
        val code = when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> NAMED[name]
        }
        code?.takeIf { Character.isValidCodePoint(it) && it != 0 }?.let { String(Character.toChars(it)) } ?: match.value
    }

    /** The named entities recipe pages use; any other is left as written. */
    private val NAMED = mapOf(
        "amp" to '&'.code, "lt" to '<'.code, "gt" to '>'.code, "quot" to '"'.code, "apos" to '\''.code, "nbsp" to ' '.code,
        "ndash" to 0x2013, "mdash" to 0x2014, "hellip" to 0x2026, "lsquo" to 0x2018, "rsquo" to 0x2019, "ldquo" to 0x201C,
        "rdquo" to 0x201D, "deg" to 0xB0, "frac12" to 0xBD, "frac14" to 0xBC, "frac34" to 0xBE, "times" to 0xD7,
        "eacute" to 0xE9, "egrave" to 0xE8, "euml" to 0xEB, "iuml" to 0xEF, "ouml" to 0xF6, "uuml" to 0xFC, "auml" to 0xE4,
        "ccedil" to 0xE7, "ntilde" to 0xF1, "szlig" to 0xDF,
    )
}
