package dev.tobins.mealplanner.recipes.pasted

/** Where a text says how many it serves and how long it takes, as a whole line or one part of a line. */
internal object Facts {
    private const val SERVING_WORDS = "servings?|portions?|porties|personen|persons?|people|pers"
    private val flags = setOf(RegexOption.IGNORE_CASE)

    private val labelledServings = Regex("^(?:serves|$SERVING_WORDS|makes|yields?|voor)\\s*:?\\s*(\\d+)(?:\\s*(?:$SERVING_WORDS))?$", flags)
    private val countedServings = Regex("^(\\d+)\\s*(?:$SERVING_WORDS)$", flags)

    private const val HOURS = "h|hr|hrs|hours?|uur|uren"
    private const val MINUTES = "m|min|mins|minutes?|minuten"
    private val hoursAndMinutes = Regex("^(\\d+)\\s*(?:$HOURS)\\b\\s*(?:(\\d+)\\s*(?:$MINUTES)?)?$", flags)
    private val minutesOnly = Regex("^(\\d+)\\s*(?:$MINUTES)$", flags)
    private val label = Regex("^[\\p{L} ]{1,30}:\\s*")

    /**
     * Kcal and macros, which are not read: a line of them is dropped, not taken for an ingredient. A macro line is a label,
     * a number and a unit and nothing else (`Fat: 12 g`, `Energy 450 kcal`), so `Fat free yoghurt 500 g` stays an ingredient.
     */
    private val energy = Regex("^(?:[\\p{L} ]{1,30}:\\s*)?\\d+(?:[.,]\\d+)?\\s*(?:kcal|kj|cal)\\b.*$|^(?:calories|calorieën|kcal|energy|energie|protein|proteïne|eiwit|carbs|koolhydraten|fat|vet|fibre|fiber|vezels)\\s*:?\\s*\\d+(?:[.,]\\d+)?\\s*(?:g|mg|kcal|kj|cal)?\\.?$", flags)

    private val separators = Regex("\\s*[·|•,;]\\s*")

    fun servings(part: String): Int? {
        val clean = part.trim().trimEnd('.')
        val match = labelledServings.find(clean) ?: countedServings.find(clean) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    fun minutes(part: String): Int? {
        val clean = part.trim().trimEnd('.').replace(label, "")
        hoursAndMinutes.find(clean)?.let { return it.groupValues[1].toInt() * 60 + (it.groupValues[2].toIntOrNull() ?: 0) }
        return minutesOnly.find(clean)?.groupValues?.get(1)?.toInt()
    }

    fun isEnergy(part: String): Boolean = energy.matches(part.trim())

    /**
     * A line made only of such facts, as `Serves 2 · 50 min`, `Bereidingstijd: 30 minuten` or `450 kcal per serving`;
     * null for any other line. A fact it holds is in [LineFacts], null where the line does not give it.
     */
    fun of(line: String): LineFacts? {
        val parts = line.split(separators).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var facts = LineFacts(null, null)
        for (part in parts) {
            val servings = servings(part)
            val minutes = if (servings == null) minutes(part) else null
            if (servings == null && minutes == null && !isEnergy(part)) return null
            facts = LineFacts(facts.servings ?: servings, facts.minutes ?: minutes)
        }
        return facts
    }
}

internal data class LineFacts(val servings: Int?, val minutes: Int?)
