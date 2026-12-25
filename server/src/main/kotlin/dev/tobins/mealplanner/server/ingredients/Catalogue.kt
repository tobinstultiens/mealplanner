package dev.tobins.mealplanner.server.ingredients

import dev.tobins.mealplanner.api.Food
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.IngredientInput
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LabelSource
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.nutrition.PIECE_UNIT
import dev.tobins.mealplanner.nutrition.PartOfFood
import dev.tobins.mealplanner.nutrition.countedPart
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.server.NotFoundException
import dev.tobins.mealplanner.server.db.SelectMyLines
import dev.tobins.mealplanner.server.prices.ExcludedOffers
import dev.tobins.mealplanner.server.prices.offers.ExcludedMatch
import dev.tobins.mealplanner.server.prices.offers.OfferTerms
import dev.tobins.mealplanner.server.recipes.MyRecipes
import dev.tobins.mealplanner.shopping.ShopSection
import dev.tobins.mealplanner.units.Dimension
import dev.tobins.mealplanner.server.db.Ingredient as IngredientRow
import dev.tobins.mealplanner.server.db.IngredientPortion as PortionRow

/**
 * One account's ingredient catalogue, as every feature reads it: its ingredients, the one a recipe line means
 * ([resolver]), the names the offers are matched by, and the shop section other features set on one. New and changed
 * ingredients, the default catalogue and the texts linked to a NEVO food by their exact name are added here, each in one
 * transaction with moving the ticks of the texts it linked ([linking]), as is a text's link taken away ([unlinking]);
 * checking and writing an ingredient's values is [IngredientEdits]', and the texts the account links by hand are
 * [TextMappings]'. It reads and writes through [store], built for the account, so it never names one.
 */
class Catalogue(private val store: IngredientStore, private val foods: NevoFoods, private val edits: IngredientEdits) {
    /** The account's ingredients, each with the unit it was last saved in ([Ingredient.lastUnit]). */
    fun list(): List<Ingredient> {
        val lastUnits = lastUnits()
        val portions = store.portions().groupBy { it.ingredientId }
        return store.all().map { it.toIngredient(portions[it.id].orEmpty(), foods).copy(lastUnit = lastUnits[it.id]) }
    }

    /**
     * The unit each ingredient has in the recipe of mine saved last (issue 346), or in the food of a slot of the plan
     * (issue 358) or of the log of what was eaten (issue 362) picked or changed last, for the editor, the plan and the log
     * to start a picked ingredient in it. Only a line saved
     * with its ingredient counts, not one that means it through its text: that is the cooking site's wording, not something
     * the account picked. Several lines of one recipe: the last.
     */
    private fun lastUnits(): Map<Long, String> = buildMap {
        store.linkedUnits().forEach { line -> line.unit?.let { put(line.ingredientId!!, it) } }
    }

    fun find(id: Long): Ingredient? = store.ingredient(id)?.toIngredient()

    /**
     * The account's food of [barcode] (digits as `ProductFinder.barcodeOf` gives them), found without asking a store (issue
     * 523): the food saved with it, else one whose label Open Food Facts gave for it. Null when the account has none.
     */
    fun byBarcode(barcode: String): Ingredient? =
        (store.byBarcode(barcode) ?: store.byLabelSource(LabelSource(LabelSource.Origin.OPEN_FOOD_FACTS, barcode).toString()))?.toIngredient()

    /** The account's first food whose label came from AH's product [productId], changed by hand or not; null when it has none. */
    fun byAhProduct(productId: Long): Ingredient? = store.byLabelSource(LabelSource(LabelSource.Origin.AH, productId.toString()).toString())?.toIngredient()

    /** A new ingredient ([IngredientEdits.insert]); a text its name links has its ticks moved ([linking]). */
    fun create(input: IngredientInput): Ingredient = linking { edits.insert(input) }

    /**
     * Replaces ingredient [id] with [input] ([IngredientEdits.update]); a text its new name links has its ticks moved
     * ([linking]). Another account's is one that does not exist (404).
     */
    fun update(id: Long, input: IngredientInput): Ingredient = linking { edits.update(id, input) }

    /**
     * Runs [change], which may link line texts to ingredients (a link, an alias, a new or renamed
     * ingredient), in one transaction with moving the ticks of the text rows it linked (issue 116).
     * A linked text's row changes key, from `t:<text>` to the ingredient's `i<id>`; without this its
     * tick would stay behind under the old key, listed as bought and no longer needed, while the new
     * row starts un-ticked. Each such tick, in any week, moves to the ingredient's key with what it
     * remembers. Only ticks of texts that [change] linked move, and never onto a tick of the ingredient
     * that is there already: then both stay as they were, as before.
     */
    fun <T> linking(change: () -> T): T = store.writing {
        val ticks = store.textTicks()
            .mapNotNull { row -> (ShoppingKey.parseOrNull(row.itemKey) as? ShoppingKey.Text)?.let { row.weekStart to it } }
        // The resolver reads the whole catalogue: only when there is a tick to move.
        if (ticks.isEmpty()) return@writing change()
        val before = resolver()
        val result = change()
        val after = resolver()
        for ((week, key) in ticks) {
            // The row's key is its text as the list keeps it, which resolves as the lines it stands for do.
            val text = IngredientLine(null, null, null, null, key.text, null)
            if (before(text) != null) continue
            val ingredient = after(text) ?: continue
            store.moveTick(week, key.toString(), ShoppingKey.Ingredient(ingredient.id).toString())
        }
        result
    }

    /**
     * Runs [change], which takes the account's link of the line text [text] (as [normalise] keys it) away, in one
     * transaction with moving back the ticks that linking it moved ([linking]). Left under the ingredient's key (issue 424), a
     * tick would be listed as bought and no longer needed, while the text's row starts un-ticked. In every week it moves to
     * the row the text's lines then make, as the shopping list keys a line no ingredient is linked to ([ShoppingKey.Text]),
     * when it was made on that row, which the name it remembers says (issue 795), or can have been for that row alone: the
     * lines of my recipes no longer make the ingredient's row,
     * no line anywhere is saved with the ingredient itself (my recipes, the foods of the plan's slots, the log), and the
     * text's lines make one row. Otherwise what was bought is not known to be the text's, and the tick stays; where the
     * text's row is ticked already, both stay, as for [linking].
     */
    fun <T> unlinking(text: String, change: () -> T): T = store.writing {
        val id = store.aliases().firstOrNull { it.text == text }?.ingredientId
        val key = id?.let { ShoppingKey.Ingredient(it).toString() }
        val ticks = key?.let(store::ticksOf).orEmpty()
        // The resolver reads the whole catalogue: only when there is a tick to move.
        if (key == null || ticks.isEmpty()) return@writing change()
        val lines = store.myLines().map { it.toLine() }
        val before = resolver()
        val result = change()
        val after = resolver()
        val rows = lines.filter { before(it)?.id == id && after(it) == null }
            .mapTo(HashSet()) { ShoppingKey.Text(normalise(IngredientLine.coreText(it.ingredientText))) }
        val alone = lines.none { after(it)?.id == id } && store.linkedUnits().none { it.ingredientId == id }
        for (tick in ticks) {
            val row = tick.name?.let { ShoppingKey.Text(normalise(it)) }?.takeIf { it in rows } ?: rows.singleOrNull().takeIf { alone } ?: continue
            store.moveTick(tick.weekStart, key, row.toString())
        }
        result
    }

    /**
     * What the account's store offers are matched with: per ingredient, the names it is known by, and the offers the
     * account said are not the ingredient ([ExcludedOffers]). Negligible ingredients (spices and the like) are
     * left out.
     */
    fun matchTerms(): OfferTerms {
        val ingredients = list().filterNot { it.negligible }.associateBy { it.id }
        val aliases = aliasesByIngredient()
        val excluded = store.excludedMatches()
            .mapTo(HashSet()) { ExcludedMatch(Store.valueOf(it.store), it.titleKey, it.ingredientId) }
        return OfferTerms(ingredients.mapValues { (id, ingredient) -> listOf(ingredient.name) + aliases[id].orEmpty() }, excluded)
    }

    /** The aliases of each ingredient, in the order of their text. */
    fun aliasesByIngredient(): Map<Long, List<String>> = store.aliases().groupBy({ it.ingredientId }, { it.text })

    /** The ingredients my recipes use, by id; recipes only in the bank are not cooked from, so they do not count. */
    fun usedIds(): Set<Long> {
        val resolve = resolver()
        return myLines().mapNotNullTo(HashSet()) { resolve(it)?.id }
    }

    /** Shop sections the account set by hand, by ingredient id. Keys this version does not know are skipped. */
    fun sectionsByHand(): Map<Long, ShopSection> = store.sectionsByHand()
        .mapNotNull { row -> ShopSection.fromKey(row.section)?.let { row.id to it } }.toMap()

    /** Sets an ingredient's shop section by hand; null goes back to the automatic one. */
    fun setSection(id: Long, section: ShopSection?): Unit = store.writing {
        requireIngredient(id)
        store.setSection(id, section)
    }

    /** The ids of the ingredients marked as a staple ([Ingredient.isStaple]), which the shopping list takes as always at home. */
    fun staples(): Set<Long> = store.staples().toSet()

    /** Takes the mark of a staple off ingredient [id]; one without it stays as it is. */
    fun clearStaple(id: Long): Unit = store.writing {
        requireIngredient(id)
        store.clearStaple(id)
    }

    private fun requireIngredient(id: Long) =
        store.ingredient(id) ?: throw NotFoundException("No ingredient with id $id")

    /**
     * Looks up the ingredient each line means: the one it was saved with ([IngredientLine.ingredientId], issue 340),
     * whatever its text and the aliases say. A line without one is looked up by its text, in order: a link for the
     * exact text, a link for its core text ("garlic, minced" -> "garlic"), then an ingredient
     * whose name is the core text, ignoring a plural s; the last two are then retried
     * without leading preparation words ("chopped green onion" -> "green onion") and
     * for each alternative of an "a or b" text.
     *
     * A line that starts with the word for a part (`2 | tenen | garlic`, the plain "2 ribs celery") is the food the rest
     * of it names, where there is one and no food is named by all of it ("rib roast"): before its text is looked up, as
     * "ribs" alone is meat (issue 797). Only the food is found so; the line stays as written, and [countedPart] reads its
     * part. A container ("2 cans tomatoes") is not read so (issue 814). Every reader of a recipe's lines goes through this.
     */
    fun resolver(): (IngredientLine) -> Ingredient? {
        val all = list()
        val byId = all.associateBy { it.id }
        val byName = all.associateBy { singular(it.name.lowercase()) }
        val aliases = store.aliases().associate { it.text to it.ingredientId }
        fun named(core: String) = (aliases[core] ?: aliases[singular(core)])?.let(byId::get) ?: byName[singular(core)]
        fun ofText(text: String) = IngredientLine.lookupTexts(text).firstNotNullOfOrNull(::named)

        /** The food behind the word for a part that [line] starts with; null when the line is not to be read so. */
        fun behindPart(line: IngredientLine): Ingredient? {
            val (word, text) = line.partAndText() ?: return null
            if (named(IngredientLine.coreText("$word $text")) != null) return null
            // Not where the word is no part of that food: a rib of beef, or a food with the word in its name.
            return ofText(text)?.takeIf { line.countedPart(it) != null }
        }
        return { line ->
            line.ingredientId?.let(byId::get)
                ?: aliases[normalise(line.ingredientText)]?.let(byId::get)
                ?: behindPart(line)
                ?: ofText(line.ingredientText)
        }
    }

    /**
     * Adds the default catalogue (`catalogue-seed.csv`): common ingredients with the NEVO
     * food they mean. Existing ingredients and links are left alone, so it is safe to
     * run on every start. Does nothing until NEVO data has been imported.
     * @return the number of ingredients added.
     */
    fun applySeed(): Int = linking {
        if (foods.dataset().foodCount == 0) return@linking 0
        val text = checkNotNull(javaClass.getResource("/catalogue-seed.csv")) { "catalogue-seed.csv is missing" }.readText()
        var added = 0
        for (row in parseDelimited(text.lineSequence().filterNot { it.startsWith("#") }.joinToString("\n"), '|')) {
            val (name, code, gramsPerPiece, gramsPerMl, aliases) = row
            val existing = store.byName(name)
            val id = existing?.id ?: run {
                val nevoCode = code.toIntOrNull()
                if (nevoCode != null && foods.find(nevoCode) == null) return@run null // not in this NEVO release
                added++
                edits.insert(
                    IngredientInput(name, nevoCode, gramsPerPiece.toDoubleOrNull(), gramsPerMl.toDoubleOrNull(), negligible = nevoCode == null),
                ).id
            } ?: continue
            aliases.split(';').map(::normalise).filter { it.isNotEmpty() }.forEach { store.addAlias(it, id) }
        }
        added
    }

    /**
     * Links every unlinked core text of my recipes that is exactly the name of one NEVO food:
     * the same words in any order, ignoring a plural s and NEVO's neutral qualifiers
     * ("raw", "av"). Texts that match several foods are left for the user. Texts only bank
     * recipes use are left alone, so the catalogue does not fill with what the account never
     * added; adding a recipe runs this again ([MyRecipes.setAdded]).
     * @return the number of texts linked.
     */
    fun autoLink(): Int = linking {
        val resolve = resolver()
        val cores = myLines().filter { it.amount != null && resolve(it) == null }
            .mapTo(linkedSetOf()) { IngredientLine.withoutDescriptors(IngredientLine.coreText(it.ingredientText)) }
        if (cores.isEmpty()) return@linking 0

        val foodsByWords = HashMap<Set<String>, MutableSet<Food>>()
        for (food in foods.all()) {
            for (name in listOfNotNull(food.nameEn, food.nameNl) + food.synonym.orEmpty().split(',')) {
                nameWords(name).takeIf { it.isNotEmpty() }?.let { foodsByWords.getOrPut(it) { linkedSetOf() } += food }
            }
        }
        var linked = 0
        for (core in cores) {
            val food = foodsByWords[nameWords(core)]?.singleOrNull() ?: continue
            val ingredient = store.byNevoCode(food.nevoCode)?.toIngredient()
                ?: edits.insert(IngredientInput(name = uniqueName(food.nameEn), nevoCode = food.nevoCode))
            store.addAlias(core, ingredient.id)
            linked++
        }
        linked
    }

    private fun uniqueName(name: String): String =
        generateSequence(name) { "$it (NEVO)" }.first { store.byName(it) == null }

    private fun myLines(): List<IngredientLine> = store.myLines().map {
        IngredientLine(it.amount, it.unit, it.dimension?.let(Dimension::valueOf), it.baseAmount, it.item, it.groupName, it.ingredientId)
    }

    private fun IngredientRow.toIngredient(): Ingredient = toIngredient(store.portionsOf(id), foods)

    companion object {
        internal fun singular(word: String): String = if (word.length > 3 && word.endsWith("s")) word.dropLast(1) else word

        private val neutralWords = setOf("raw", "rauw", "av", "gem", "fresh", "vers", "verse")

        /** The words of a food or ingredient name that carry meaning, singular, as a set. */
        internal fun nameWords(name: String): Set<String> =
            name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in neutralWords }.mapTo(HashSet(), ::singular)

        /** Alias key: lower case with single spaces. */
        fun normalise(text: String): String = text.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}

/**
 * The word for a part ([PartOfFood]) that this count starts with, as its unit or as the first word of a plain line in
 * pieces, and the text behind it, without an "of" between them; null for any other line.
 */
internal fun IngredientLine.partAndText(): Pair<String, String>? {
    if (dimension != Dimension.COUNT) return null
    val said = if (unit == PIECE_UNIT) item else "$unit $item"
    val (word, text) = wordAndText.matchEntire(said.trim())?.destructured ?: return null
    return (word to text).takeIf { PartOfFood.of(word) != null }
}

private val wordAndText = Regex("(\\S+)\\s+(?:(?:of|van)\\s+)?(.+)", RegexOption.IGNORE_CASE)

/** The line of my recipes this row is, without its recipe's title. */
internal fun SelectMyLines.toLine() =
    IngredientLine(amount, unit, dimension?.let(Dimension::valueOf), baseAmount, item, groupName, ingredientId)

/** The ingredient of this row, with [portions], the rows of its portions (those removed too), and its food in [foods]. */
internal fun IngredientRow.toIngredient(portions: List<PortionRow>, foods: NevoFoods) = Ingredient(
    id = id,
    name = name,
    food = nevoCode?.let { foods.find(it.toInt()) },
    gramsPerPiece = gramsPerPiece,
    gramsPerMl = gramsPerMl,
    category = category,
    pricePerKg = pricePerKg,
    isStaple = isStaple != 0L,
    negligible = negligible != 0L,
    label = labelBasis?.let { basis ->
        LabelNutrition(
            basis = FoodBasis.valueOf(basis),
            per100 = Nutrition(labelKcal, labelProteinG, labelFatG, labelSaturatedFatG, labelCarbsG, labelSugarG, labelFibreG, labelSodiumMg),
            source = labelSource,
        )
    },
    portions = portions.filter { it.removed == 0L }.map { Portion(it.name, it.grams, it.ml) },
    removedPortions = portions.filter { it.removed != 0L }.map { it.name },
)
