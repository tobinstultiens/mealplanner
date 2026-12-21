package dev.tobins.mealplanner.search

private val ACCENTS = mapOf(
    'à' to 'a', 'á' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'å' to 'a', 'ç' to 'c', 'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
    'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i', 'ñ' to 'n', 'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'õ' to 'o', 'ö' to 'o',
    'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u', 'ý' to 'y', 'ÿ' to 'y',
)

/**
 * [text] in lower case without accents, each character one character, so that a place in it is a place in [text]. Names
 * and what is typed are compared in this form, so that "entrecôte" finds "Entrecote" and "creme fraiche" finds "Crème fraîche".
 */
fun folded(text: String): String = text.lowercase().map { if (it == 'ß') 's' else ACCENTS[it] ?: it }.joinToString("")
