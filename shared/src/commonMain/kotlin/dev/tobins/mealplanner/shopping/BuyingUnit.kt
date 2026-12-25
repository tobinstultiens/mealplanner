package dev.tobins.mealplanner.shopping

/** The [dev.tobins.mealplanner.api.ShoppingMeasure.unit] of a volume; any other is a [BuyingUnit.key]. */
const val MILLILITRES = "ml"

/**
 * The name the editor of a food gives the portion of a product sold one by one, in the app's two languages. The shopping
 * list reads a count in it as a count of whole ones (issue 799).
 */
const val ITEM_PORTION_ENGLISH = "item"
const val ITEM_PORTION_DUTCH = "los stuk"

/**
 * A container or a part of a food that a shopping list asks for by its count (issue 793): nobody asks for 20 g of garlic,
 * but for 5 cloves. [words] are the ways recipes write it, in English and Dutch. Apart from the unit table and the
 * parser, which these do not change: a line is read, weighed and priced as before.
 *
 * A [part] is less than what the shop sells, so it also says what is needed of a pack. A container does not: the recipe's
 * tin is not the store's pack, and "1 jar needed" under two packs would contradict them.
 */
enum class BuyingUnit(val key: String, private val words: Set<String>, val part: Boolean = false) {
    CAN("can", setOf("can", "cans", "tin", "tins", "blik", "blikken", "blikje", "blikjes")),
    JAR("jar", setOf("jar", "jars", "pot", "potten", "potje", "potjes")),
    BOTTLE("bottle", setOf("bottle", "bottles", "fles", "flessen", "flesje", "flesjes")),
    PACK("pack", setOf("pack", "packs", "package", "packages", "packet", "packets", "pak", "pakken", "pakje", "pakjes")),
    BAG("bag", setOf("bag", "bags", "zak", "zakken", "zakje", "zakjes")),
    CLOVE("clove", setOf("clove", "cloves", "teen", "tenen", "teentje", "teentjes"), part = true),
    SLICE("slice", setOf("slice", "slices", "plak", "plakken", "plakje", "plakjes", "snee", "snede", "sneden", "sneeën", "sneetje", "sneetjes", "schijf", "schijven", "schijfje", "schijfjes"), part = true),
    SPRIG("sprig", setOf("sprig", "sprigs", "tak", "takken", "takje", "takjes"), part = true),
    SHEET("sheet", setOf("sheet", "sheets", "vel", "vellen", "velletje", "velletjes"), part = true),
    BUNCH("bunch", setOf("bunch", "bunches", "bos", "bossen", "bosje", "bosjes"), part = true),
    STALK("stalk", setOf("stalk", "stalks", "stengel", "stengels"), part = true),
    HANDFUL("handful", setOf("handful", "handfuls", "handje", "handjes", "handvol", "handjevol", "handenvol"), part = true),
    PINCH("pinch", setOf("pinch", "pinches", "snufje", "snufjes"), part = true),
    STICK("stick", setOf("stick", "sticks", "stokje", "stokjes"), part = true),
    KNOB("knob", setOf("knob", "knobs", "klontje", "klontjes"), part = true),
    LEAF("leaf", setOf("leaf", "leaves", "blaadje", "blaadjes", "blad", "bladeren"), part = true),
    RIB("rib", setOf("rib", "ribs", "ribbe", "ribben"), part = true),
    FLORET("floret", setOf("floret", "florets", "roosje", "roosjes"), part = true),
    TUB("tub", setOf("tub", "tubs", "bak", "bakken", "bakje", "bakjes")),
    BOX("box", setOf("box", "boxes", "doos", "dozen", "doosje", "doosjes")),
    CARTON("carton", setOf("carton", "cartons")),
    TUBE("tube", setOf("tube", "tubes", "tubetje", "tubetjes")),
    ;

    companion object {
        /** The unit [word] writes, in any case and with or without an abbreviation's dot; null for another word. */
        fun of(word: String): BuyingUnit? = word.trim().trimEnd('.').lowercase().let { written -> entries.firstOrNull { written in it.words } }

        /** The unit with this [key]; null for one this version does not know. */
        fun fromKey(key: String): BuyingUnit? = entries.firstOrNull { it.key == key }
    }
}
