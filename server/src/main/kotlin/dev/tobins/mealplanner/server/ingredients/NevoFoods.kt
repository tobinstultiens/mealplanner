package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.FoodDataset
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.search.folded
import dev.tobins.mealplanner.server.ingredients.products.basisOf
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * The NEVO reference foods: looked up, searched and imported. NEVO's conditions of use require the data to be used
 * unchanged and with a source reference, so this class only imports and reads. They are shared by every account, and
 * read and written through [store].
 */
class NevoFoods(private val store: FoodStore) {

    /** The foods as loaded, by NEVO code too; [version] counts the imports, so a load from before one is never kept. */
    private class Loaded(val version: Long, val all: List<Food>?) {
        val byCode: Map<Int, Food> = all.orEmpty().associateBy { it.nevoCode }
    }

    /**
     * All foods, cached: the dataset is small (about 2,300 rows) and only changes on import. Every
     * ingredient of every list and plan is looked up here, so a query each would be most of their work.
     */
    private val cache = AtomicReference(Loaded(0, null))

    private fun loaded(): Loaded {
        val current = cache.get()
        if (current.all != null) return current
        val fresh = Loaded(current.version, store.all())
        // Kept only when no import finished meanwhile: then it might be from before that import.
        cache.compareAndSet(current, fresh)
        return fresh
    }

    fun all(): List<Food> = loaded().all.orEmpty()

    fun dataset(): FoodDataset = FoodDataset(
        foodCount = store.count(),
        reference = store.version()?.let(::referenceFor),
    )

    fun find(nevoCode: Int): Food? = loaded().byCode[nevoCode]

    /**
     * Foods whose Dutch name, English name or synonym contains every word of [query], without regard to case or accents.
     * Best matches first: a name that starts with the query, then shorter names.
     */
    fun search(query: String, limit: Int = 20): List<Food> {
        val words = folded(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val phrase = words.joinToString(" ")
        return all().mapNotNull { food ->
            val names = listOfNotNull(food.nameEn, food.nameNl, food.synonym).map(::folded)
            val haystack = names.joinToString(" | ")
            if (!words.all { it in haystack }) return@mapNotNull null
            val best = names.filter { name -> words.all { it in name } }.minOfOrNull { name ->
                val rank = when {
                    name == phrase -> 0
                    name.startsWith(phrase) -> 1
                    name.split(Regex("[^\\p{L}\\p{N}]+")).containsAll(words) -> 2
                    else -> 3
                }
                rank * 1000 + name.length
            } ?: (4000 + haystack.length)
            food to best
        }.sortedWith(compareBy({ it.second }, { it.first.nevoCode })).take(limit).map { it.first }
    }

    /**
     * Replaces all foods with the contents of the NEVO main file
     * (`NEVO2025_v9.0.csv`: UTF-8, `|`-separated, decimal commas).
     * @return the number of foods imported.
     */
    fun importNevo(file: File): Int {
        val records = parseDelimited(file.readText(Charsets.UTF_8).removePrefix("\uFEFF"), '|')
        val header = records.firstOrNull() ?: throw IllegalArgumentException("NEVO file is empty")
        fun column(name: String) = header.indexOf(name).also {
            require(it >= 0) { "NEVO file has no column '$name'; is this the main NEVO csv?" }
        }
        val version = column("NEVO-versie/NEVO-version")
        val code = column("NEVO-code")
        val nameNl = column("Voedingsmiddelnaam/Dutch food name")
        val nameEn = column("Engelse naam/Food name")
        val synonym = column("Synoniem")
        val groupNl = column("Voedingsmiddelgroep")
        val groupEn = column("Food group")
        val quantity = column("Hoeveelheid/Quantity")
        val nutrients = listOf("ENERCC (kcal)", "PROT (g)", "FAT (g)", "FASAT (g)", "CHO (g)", "SUGAR (g)", "FIBT (g)", "NA (mg)")
            .map(::column)

        val rows = records.drop(1)
        fun basisOf(row: List<String>) = when (row[quantity]) {
            "per 100g" -> FoodBasis.PER_100_G
            "per 100ml" -> FoodBasis.PER_100_ML
            else -> throw IllegalArgumentException("NEVO food ${row[code]} has unknown quantity '${row[quantity]}'")
        }
        // Validate every row before touching the table.
        rows.forEach(::basisOf)
        store.writing {
            store.deleteAll()
            for (row in rows) {
                val values = nutrients.map { row[it].replace(',', '.').toDoubleOrNull() }
                store.insert(
                    nevoCode = row[code].toLong(),
                    nameNl = row[nameNl],
                    nameEn = row[nameEn],
                    synonym = row[synonym].ifBlank { null },
                    groupNl = row[groupNl],
                    groupEn = row[groupEn],
                    basis = basisOf(row),
                    per100 = Nutrition(values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7]),
                )
            }
            rows.firstOrNull()?.let { store.setVersion(it[version]) }
        }
        cache.updateAndGet { Loaded(it.version + 1, null) }
        return rows.size
    }

    companion object {
        /** `NEVO-Online 2025 9.0` -> the reference wording RIVM prescribes. */
        fun referenceFor(version: String): String {
            val match = Regex("(\\d{4})\\s+(\\d+(?:\\.\\d+)?)").find(version)
            val label = match?.let { "${it.groupValues[1]}/${it.groupValues[2]}" } ?: version
            return "NEVO-online version $label, RIVM, Bilthoven"
        }
    }
}
