package dev.tobins.mealplanner.server.ingredients.products

import dev.tobins.mealplanner.api.Store
import java.text.Normalizer
import java.util.Locale

/**
 * [products], one store's whole list for [word] in its order, without the products of another kind (issue 744): a store's
 * search also finds a salsa for "tortilla wraps", and its few calories put it first in the comparison. The rule reads the
 * store's own shelves ([shelf] of a product: root first, empty when the store gave none), each store by its own and
 * without mapping one's to the other's: AH's main and sub category, Jumbo's path cut to its first [SHELF_LEVELS] levels
 * (root, aisle, shelf), as its finest levels split one kind by flavour or pack.
 *
 * A product is left out only when all of these hold, so that a store that files one kind on several shelves (AH's
 * yoghurts on seven, its oats among oat bars) keeps its list whole:
 * 1. its shelf holds at most [STRAY_SHELF] products of the list;
 * 2. one other shelf holds at least half of the list, and more than its own;
 * 3. no level of its whole path names a word of the search ("Groentewraps" names "wraps");
 * 4. its [title] does not hold every word of the search (Jumbo files two skyrs under "Kwark").
 *
 * Words are compared in lower case without accents, each as a part of a longer word too, and a final "s" may be
 * missing; a search's words under three letters are not counted, and a search without a word of three letters loses
 * nothing (every name holds all of its words, none).
 *
 * A product without a shelf stays, and counts in the list but on no shelf; as it could be on any, another product is
 * only left out when it would be wherever those are: its shelf with all of them added still holds at most
 * [STRAY_SHELF]. So a list stored before the stores' shelves were kept loses nothing, and one whose products have
 * shelves in part (some fetched again since under another word) loses no product the missing shelves could keep.
 */
internal fun <T> sameKind(store: Store, word: String, products: List<T>, title: (T) -> String, shelf: (T) -> List<String>): List<T> {
    val words = searchWords(word)
    val shelves = products.map { shelfKey(store, shelf(it)) }
    val counts = shelves.filterNotNull().groupingBy { it }.eachCount()
    val unknown = shelves.count { it == null }
    return products.filterIndexed { index, product ->
        val own = shelves[index] ?: return@filterIndexed true
        val most = counts.getValue(own) + unknown
        val stray = most <= STRAY_SHELF &&
            counts.any { (other, count) -> other != own && count * 2 >= products.size && count > most } &&
            !holdsAny(shelf(product).joinToString(" "), words) &&
            !holdsEvery(title(product), words)
        !stray
    }
}

/**
 * [products], one store's whole list for [word], without those whose [title] does not hold the word (issue 750): under
 * "yoghurt" a store also lists a kwark, on the very shelf of the yoghurts, which [sameKind] cannot see. It applies to a
 * search of one word (of three letters or more, as [sameKind] counts, so "kip a" is "kip") and only where the store's
 * titles nearly all hold it, at least [TITLE_SHARE_NUMERATOR] of [TITLE_SHARE_DENOMINATOR] of the list: where fewer do
 * ("wraps" at Jumbo, whose tortillas are not called wraps) the titles say nothing about what the product is, and the
 * list stays whole. Titles are read as in [sameKind].
 */
internal fun <T> titleHoldsWord(word: String, products: List<T>, title: (T) -> String): List<T> {
    val words = searchWords(word).singleOrNull() ?: return products
    val holding = products.filter { holdsEvery(title(it), listOf(words)) }
    return if (holding.size * TITLE_SHARE_DENOMINATOR >= products.size * TITLE_SHARE_NUMERATOR) holding else products
}

/**
 * Whether [title] holds every word of [word], read as [sameKind] reads names (issue 776): the comparison tells the app, so
 * that it lists the products named what was searched before the others. A search without a word of three letters is held
 * by every name.
 */
internal fun namesEvery(word: String, title: String): Boolean = holdsEvery(title, searchWords(word))

private const val TITLE_SHARE_NUMERATOR = 4
private const val TITLE_SHARE_DENOMINATOR = 5

/** The most products of a list a stray's shelf holds: a shelf of one or two is not what the list is about. */
private const val STRAY_SHELF = 2

/** The levels of a store's path that make its shelf, where the store gives more than are counted. */
private val SHELF_LEVELS = mapOf(Store.JUMBO to 3)

/** The levels of [shelf] that are counted at [store]; null for none. */
private fun shelfKey(store: Store, shelf: List<String>): List<String>? =
    if (shelf.isEmpty()) null else shelf.take(SHELF_LEVELS[store] ?: shelf.size)

/** Each word of the search of three letters or more, with its form without a final "s". */
private fun searchWords(word: String): List<Set<String>> =
    plain(word).split(NOT_A_LETTER).filter { it.length >= MIN_WORD }.map { setOf(it, it.removeSuffix("s")) }

private fun holdsAny(text: String, words: List<Set<String>>): Boolean = plain(text).let { plain -> words.any { forms -> forms.any { it in plain } } }

private fun holdsEvery(text: String, words: List<Set<String>>): Boolean = plain(text).let { plain -> words.all { forms -> forms.any { it in plain } } }

/** [text] in lower case without accents: "Proteïne" is "proteine". */
private fun plain(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFKD).replace(MARKS, "")

private val MARKS = Regex("""\p{M}+""")
private val NOT_A_LETTER = Regex("""[^\p{L}\p{N}]+""")
private const val MIN_WORD = 3
