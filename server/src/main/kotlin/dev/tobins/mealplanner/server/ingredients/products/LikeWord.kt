package dev.tobins.mealplanner.server.ingredients.products

/**
 * The words of a scanned product's name that say what it is, as the search word for "products like it" (issue 702,
 * `docs/data-sources.md`, "The rule for the word"): in lower case, the brand at the start dropped (it is kept when nothing else is left), pack sizes (`320 g`, `0,150 kg`, `6 x 1,5 L`), counts
 * (`8 Stuks`, `6 Plakken`), fat and age figures (`2%`, `48+`) and the words that only size or dress a pack (`medium`,
 * `large`, `original`, `stijl`, `vet`, ...) dropped, the first three words that remain.
 */
internal fun likeWord(title: String, brand: String): String {
    val text = title.lowercase().replace(" - ", " ")
        .replace(PACK, " ").replace(FIGURE, " ").replace(".", " ")
    val withoutBrand = text.trim().removePrefix(brand.lowercase()).trim()
    val words = (withoutBrand.ifEmpty { text }).split(Regex("""\s+""")).filter { it.isNotEmpty() && it !in FILLER }
    return words.take(3).joinToString(" ")
}

private val PACK = Regex("""\d+(?:[.,]\d+)?(?:\s*x\s*\d+(?:[.,]\d+)?)?\s*(?:g|gr|gram|kg|ml|cl|l|liter|stuks|stuk|st|plakken|x|-?\s*p(?:ack|ck|k))\b""")
private val FIGURE = Regex("""\d+(?:[.,]\d+)?\s*[%+]""")
private val FILLER = setOf("mini", "medium", "large", "xl", "original", "regular", "stijl", "vet", "heel", "half", "voordeelverpakking", "ca")
