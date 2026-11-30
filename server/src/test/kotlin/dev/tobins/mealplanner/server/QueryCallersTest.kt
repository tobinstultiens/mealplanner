package dev.tobins.mealplanner.server

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Where the server reads and writes its database (docs/architecture.md, "Rules and SQL go in different classes"), by a
 * rule every file is held to by its name and its text, so that a new file cannot be left out by forgetting a list:
 *
 * - a file calls a query (`db.planQueries`, `userQueries`, ...) only when it is a feature's store, named `*Store.kt`, or
 *   `Database.kt`, which takes the write lock;
 * - a file that is no store holds no database (it does not import the generated `Database`), unless it builds things
 *   from it: `Database.kt`, `Application.kt` and the `*Scope.kt` classes, and the few in [HOLDERS];
 * - a store holds no rule: it names no class with rules, which is a class built on a store, or on another such class.
 *
 * It reads the source files outside comments, nothing more: the name of a generated queries class (`planQueries`), the
 * import of the generated `Database`, and the classes' names.
 */
class QueryCallersTest {
    private val sourceRoot = File("src/main/kotlin/dev/tobins/mealplanner/server")

    /** Every production file, by its path under the server's package, with its text without comments. */
    private val sources: Map<String, String> = sourceRoot.walkTopDown().filter { it.extension == "kt" }
        .associate { it.relativeTo(sourceRoot).invariantSeparatorsPath to withoutComments(it.readText()) }

    @Test
    fun onlyTheStoresAndDatabaseKtCallAQuery() {
        assertTrue(sources.keys.any(::isStore), "no store was found: the files were not read")
        val callers = sources.filter { (path, text) -> path != "Database.kt" && !isStore(path) && QUERY.containsMatchIn(text) }.keys
        assertEquals(emptySet(), callers, "files that call a query but are no store: move the query into the feature's store (*Store.kt)")
    }

    @Test
    fun aFileThatIsNoStoreHoldsNoDatabase() {
        val holding = sources.filter { (path, text) -> !isStore(path) && !buildsFromTheDatabase(path) && DATABASE.containsMatchIn(text) }.keys
        assertEquals(emptySet(), holding - HOLDERS.keys, "files that hold the database but are no store: let them go through the feature's store")
    }

    /** An exception that names something no longer there, or no longer needed, would hide what it was for. */
    @Test
    fun theExceptionsAreStillNeeded() {
        for (path in HOLDERS.keys) {
            val text = assertNotNull(sources[path], "HOLDERS names $path, which is gone: take it off the list")
            assertTrue(DATABASE.containsMatchIn(text), "HOLDERS names $path, which holds no database any more: take it off the list")
            assertTrue(!isStore(path) && !buildsFromTheDatabase(path), "HOLDERS names $path, which the rule allows already: take it off the list")
        }
    }

    @Test
    fun noStoreNamesAClassWithRules() {
        assertTrue(classesWithRules(sources).isNotEmpty(), "no class with rules was found: the constructors were not read")
        assertEquals(emptyMap(), storesNamingRules(sources), "stores that name a class with rules: the rule goes in the class that calls the store")
    }

    @Test
    fun aClassBuiltOnAStoreOrOnSuchAClassHasRules() {
        val made = mapOf(
            "x/XStore.kt" to "class XStore(private val db: Database) { fun all() = db.xQueries.all() }",
            "x/Rules.kt" to "class Rules(private val store: XStore, today: () -> LocalDate = ::serverToday)\ndata class Value(val id: Long)",
            "x/More.kt" to "class More internal constructor(rules: Rules, value: Value) { fun f() = listOf(1).map { (it) } }",
            "x/Apart.kt" to "class Apart(value: Value)",
        )
        assertEquals(setOf("Rules", "More"), classesWithRules(made))
        assertEquals(emptyMap(), storesNamingRules(made))

        val careless = made + ("x/XStore.kt" to "class XStore(private val db: Database) { fun all(rules: Rules) = db.xQueries.all() }")
        assertEquals(mapOf("x/XStore.kt" to setOf("Rules")), storesNamingRules(careless))
    }

    private companion object {
        /**
         * Files that are no store and hold the database, each with the reason. Only for what cannot go through a store;
         * a file that builds stores is allowed by its name ([buildsFromTheDatabase]).
         */
        val HOLDERS = mapOf(
            "prices/DealVerdictRepository.kt" to
                "reads the price history in one transaction, so that every verdict of a request is judged on one snapshot; " +
                "the reading itself goes through PriceHistory and its PriceStore",
        )

        val QUERY = Regex("""\b[a-z][A-Za-z]*Queries\b""")
        val DATABASE = Regex("""\bdev\.tobins\.mealplanner\.server\.db\.(Database\b|\*)""")
        val CLASS = Regex("""\bclass\s+([A-Z]\w*)\s*(?:<[^>]*>\s*)?(?:(?:private|internal|public|protected)\s+)?(?:constructor\s*)?\(""")
        val NAME = Regex("""\b[A-Z]\w*\b""")

        fun isStore(path: String) = path.endsWith("Store.kt")

        /** The files that build the stores and the classes with rules from the database, and so hold it. */
        fun buildsFromTheDatabase(path: String) = path == "Database.kt" || path == "Application.kt" || path.endsWith("Scope.kt")

        /** The stores among [sources] that name a class with rules, with the classes each names. */
        fun storesNamingRules(sources: Map<String, String>): Map<String, Set<String>> {
            val rules = classesWithRules(sources)
            return sources.filterKeys(::isStore).mapValues { (_, text) -> namesIn(text) intersect rules }.filterValues { it.isNotEmpty() }
        }

        /**
         * The classes of [sources] built on a store, or on another class built so, and therefore holding rules (and the
         * scopes that build them): a class whose constructor names a store or such a class. A value is built on neither.
         */
        fun classesWithRules(sources: Map<String, String>): Set<String> {
            val stores = sources.keys.filter(::isStore).map { File(it).nameWithoutExtension }.toSet()
            val constructors = sources.filterKeys { !isStore(it) }.values.flatMap(::constructorsIn)
            val rules = HashSet<String>()
            do {
                val more = constructors.filter { (name, uses) -> name !in rules && uses.any { it in stores || it in rules } }.map { it.first }
                rules += more
            } while (more.isNotEmpty())
            return rules
        }

        /** Each class declared in [text] with a constructor, with the names its constructor's parameters use. */
        fun constructorsIn(text: String): List<Pair<String, Set<String>>> = CLASS.findAll(text).map { match ->
            val open = match.range.last
            var depth = 0
            val close = (open until text.length).first { i ->
                when (text[i]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                depth == 0
            }
            match.groupValues[1] to namesIn(text.substring(open, close))
        }.toList()

        fun namesIn(text: String): Set<String> = NAME.findAll(text).map { it.value }.toSet()

        /** [text] without its block comments and KDoc, and without its line comments. */
        fun withoutComments(text: String): String =
            text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ").replace(Regex("""(^|\s)//[^\n]*"""), "$1")
    }
}
