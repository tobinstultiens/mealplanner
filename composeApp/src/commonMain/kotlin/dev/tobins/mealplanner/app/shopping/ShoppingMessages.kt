package dev.tobins.mealplanner.app.shopping

import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Plural

/** The texts of the shopping list of the week's picks and of the stores it is split by, in English and Dutch side by side. */
enum class ShoppingMsg(override val english: String, override val dutch: String) : Msg {
    // --- Common
    RETRY("Retry", "Opnieuw"),

    // --- The header
    TICKED_COUNT("{0} of {1} ticked", "{0} van {1} afgevinkt"),
    INTRO_NO_PICKS(
        "What this week's dinner picks need, per store, and what is worth stocking up on.",
        "Wat de gekozen avondmaaltijden van deze week nodig hebben, per winkel, en wat het inslaan waard is.",
    ),
    SAVED("{0} saved", "{0} bespaard"),
    SAVED_WITH_OFFERS("with this week's offers.", "met de aanbiedingen van deze week."),

    // --- The way into the comparison of the stores' products (issue 680)
    COMPARE_PRODUCTS("Compare products at the stores", "Producten vergelijken bij de winkels"),

    // --- Scanning a product in the shop, beside it (issue 709)
    SCAN("Scan", "Scannen"),
    SCAN_NAMED("Scan a product in the shop", "Scan een product in de winkel"),

    // --- A row compared, and the product taken for its food (issue 683)
    ROW_COMPARE("Compare", "Vergelijken"),
    ROW_COMPARE_NAMED("Compare {0} at the stores", "Vergelijk {0} bij de winkels"),
    TO_THE_LIST("To the shopping list", "Op de boodschappenlijst"),
    PRODUCT_GONE("No longer sold, price as of {0}", "Niet meer te koop, prijs van {0}"),
    PRODUCT_CLEAR("Clear the product", "Product wissen"),
    PRODUCT_NEEDS_CONNECTION("Choosing a product needs a connection", "Een product kiezen kan alleen met een verbinding"),
    PRODUCT_CHOOSE_FAILED("Could not put the product on the list: {0}", "Het product op de lijst zetten is niet gelukt: {0}"),
    PRODUCT_CLEAR_FAILED("Could not clear the product: {0}", "Het product wissen is niet gelukt: {0}"),

    // --- Stock up
    STOCK_UP_TITLE("Stock up", "Inslaan"),
    STOCK_UP_HINT(
        "On offer now, and in your diary often over the last {0} days.",
        "Nu in de aanbieding, en de laatste {0} dagen vaak in je dagboek.",
    ),
    STOCK_UP_HABIT("Logged on {0} of the last {1} days", "Op {0} van de laatste {1} dagen gelogd"),
    STOCK_UP_DEAL("{0} at {1}", "{0} bij {1}"),
    STOCK_UP_ADD("Add", "Toevoegen"),
    STOCK_UP_ON_LIST("On list", "Op de lijst"),
    STOCK_UP_ADD_NAMED("Add {0} to the list", "Zet {0} op de lijst"),
    STOCK_UP_ADD_FAILED("Could not put it on the list: {0}", "Het op de lijst zetten is niet gelukt: {0}"),

    // --- What is probably at home (issue 782)
    AT_HOME_TITLE("Probably at home", "Waarschijnlijk in huis"),
    AT_HOME_HINT(
        "Check that you have these. \"Add\" puts a food on this week's list; tap its name to set it for every week.",
        "Kijk of je dit in huis hebt. \"Toevoegen\" zet iets op de lijst van deze week; tik op de naam om het voor elke week in te stellen.",
    ),
    AT_HOME_UNDO("I have it at home", "Heb ik in huis"),
    AT_HOME_UNDO_NAMED("I have {0} at home, take it off the list", "Ik heb {0} in huis, haal het van de lijst"),
    AT_HOME_UNDO_FAILED("Could not take it off the list: {0}", "Het van de lijst halen is niet gelukt: {0}"),
    ALL_AT_HOME(
        "Nothing to buy: what your picks need is probably at home.",
        "Niets te kopen: wat je gekozen recepten nodig hebben, is waarschijnlijk in huis.",
    ),

    // --- What is always at home, or always bought (issue 784)
    ALWAYS_HINT("Always have a food, or always buy it? Press and hold it.", "Heb je iets altijd in huis, of koop je het altijd? Houd het ingedrukt."),
    ALWAYS_SET("Set for every week", "Voor elke week instellen"),
    ALWAYS_EVERY_WEEK("What you choose counts for every week.", "Je keuze geldt voor elke week."),
    ALWAYS_RULE("Let the app judge", "Laat de app het bepalen"),
    ALWAYS_RULE_DETAIL(
        "At home when it keeps and your picks need only a little, else to buy.",
        "In huis als het lang goed blijft en je recepten er weinig van nodig hebben, anders kopen.",
    ),
    ALWAYS_AT_HOME("Always at home", "Altijd in huis"),
    ALWAYS_AT_HOME_DETAIL(
        "Under \"Probably at home\", however much your picks need. \"Add\" still puts it on the list for one week.",
        "Onder \"Waarschijnlijk in huis\", hoeveel je recepten ook nodig hebben. \"Toevoegen\" zet het nog steeds een week op de lijst.",
    ),
    ALWAYS_AT_HOME_ADDED("Always at home, to buy this week", "Altijd in huis, deze week wel kopen"),
    ALWAYS_BUY("Always buy", "Altijd kopen"),
    ALWAYS_BUY_DETAIL("On the list to buy, however little your picks need.", "Op de lijst, hoe weinig je recepten ook nodig hebben."),
    ALWAYS_AT_HOME_DONE("{0}: always at home", "{0}: altijd in huis"),
    ALWAYS_BUY_DONE("{0}: always buy", "{0}: altijd kopen"),
    ALWAYS_RULE_DONE("{0}: the app judges again", "{0}: de app bepaalt het weer"),
    ALWAYS_NEEDS_CONNECTION("Setting this needs a connection", "Dit instellen kan alleen met een verbinding"),
    ALWAYS_FAILED("Could not set it for every week: {0}", "Het voor elke week instellen is niet gelukt: {0}"),

    // --- Which food a row is, whose line is linked to none (issue 795)
    WHICH_FOOD("Which food is this?", "Welk voedingsmiddel is dit?"),
    WHICH_FOOD_NAMED("Which food is “{0}”?", "Welk voedingsmiddel is “{0}”?"),
    WHICH_FOOD_WHY(
        "Choose one of your foods, so that the list knows its section, offers and packs.",
        "Kies een van je producten, zodat de lijst de afdeling, de aanbiedingen en de verpakkingen kent.",
    ),
    WHICH_FOOD_SEARCH("Search your foods", "Zoek in je producten"),
    WHICH_FOOD_LIKELY("Likely", "Waarschijnlijk"),
    WHICH_FOOD_NONE(
        "None of your foods is called that. Add it on “Log food” first, then choose it here.",
        "Geen van je producten heet zo. Voeg het eerst toe bij “Eten loggen” en kies het dan hier.",
    ),
    WHICH_FOOD_LOAD_FAILED("Could not load your foods: {0}", "Je producten konden niet worden geladen: {0}"),
    LINK_IS("“{0}” is {1}?", "“{0}” is {1}?"),
    LINK_ON_THE_LIST("On the list it counts as {0}, this week and every week.", "Op de lijst telt het als {0}, deze week en elke week."),
    LINK_IN_RECIPES(
        "Every recipe with “{0}” then counts {1} too, so its calories, macros and cost change.",
        "Elk recept met “{0}” telt dan ook {1} mee, dus de calorieën, macro's en kosten ervan veranderen.",
    ),
    LINK_CHOOSE("Choose this food", "Kies dit voedingsmiddel"),
    LINK_ANOTHER("Another food", "Ander voedingsmiddel"),
    LINK_UNDERWAY("Choosing {0}…", "{0} wordt gekozen…"),
    LINK_DONE("Counts as {0}", "Telt als {0}"),
    LINK_DONE_AT_HOME("Probably at home: {0}", "Waarschijnlijk in huis: {0}"),
    LINK_NEEDS_CONNECTION("Choosing a food needs a connection", "Een voedingsmiddel kiezen kan alleen met een verbinding"),
    LINK_FAILED("Could not choose the food: {0}", "Het voedingsmiddel kiezen is niet gelukt: {0}"),
    LINK_UNDO_FAILED("Could not undo the choice: {0}", "De keuze ongedaan maken is niet gelukt: {0}"),

    // --- The list
    FOR_THE_PICKS("For this week's picks", "Voor de recepten van deze week"),
    ANY_STORE("Any store", "Elke winkel"),
    TO_GET("{0} to get", "{0} te halen"),
    SAVES("Saves {0}", "Bespaart {0}"),
    OFFER_ELSEWHERE("At {0}: {1}", "Bij {0}: {1}"),
    OFFERS_ELSEWHERE("What is on offer elsewhere saves too little for an extra store.", "Wat elders in de aanbieding is, bespaart te weinig voor een extra winkel."),
    NEEDED("{0} needed", "{0} nodig"),
    MORE("{0} more", "nog {0}"),
    PARTLY_BOUGHT("Partly bought", "Deels gekocht"),
    ALL_DONE("All done", "Alles gehaald"),
    NO_LONGER_NEEDED("Bought, no pick needs it now", "Gekocht, geen gekozen recept heeft het nog nodig"),
    NOTHING_TO_BUY("Nothing to buy: no dinners are picked for this week.", "Niets te kopen: er zijn deze week geen avondmaaltijden gekozen."),
    TICK_FAILED("Could not save the tick: {0}", "Afvinken opslaan is niet gelukt: {0}"),
    SHOPPING_LOAD_FAILED("Could not load the shopping list", "De boodschappenlijst kon niet worden geladen"),
    OFFLINE_LIST(
        "Offline: the list as of {0}. Ticks are saved and sent later.",
        "Offline: de lijst van {0}. Afgevinkte producten worden bewaard en later verstuurd.",
    ),

    // --- What it costs (issue 787)
    PRICE_ABOUT("about {0}", "ca. {0}"),
    PRICE_WHOLE("{0} in\u00A0all", "{0} in\u00A0totaal"),
    PRICE_AT("at {0}", "bij {0}"),
    PRICE_TOTAL("Total {0}", "Totaal {0}"),
    UNPRICED("{0} without a price", "{0} zonder prijs"),
    PRICE_SPOKEN("Costs {0}", "Kost {0}"),
    PRICE_WITHOUT_SPOKEN("{0}, not counting {1}", "{0}, niet meegeteld: {1}"),

    // --- Own items
    EXTRA_FIELD("Something else to buy", "Nog iets anders kopen"),
    EXTRA_PLACEHOLDER("coffee, dish soap", "koffie, afwasmiddel"),
    EXTRA_REMOVE("Remove {0} from the list", "Haal {0} van de lijst"),
    EXTRA_NEEDS_CONNECTION("Adding and removing items needs a connection", "Producten toevoegen of weghalen kan alleen met een verbinding"),
    EXTRA_ADD_FAILED("Could not add the item: {0}", "Het product toevoegen is niet gelukt: {0}"),
    EXTRA_REMOVE_FAILED("Could not remove the item: {0}", "Het product weghalen is niet gelukt: {0}"),

    // --- The stores the account shops at (Settings)
    STORES_I_SHOP_AT("Stores I shop at", "Winkels waar ik kom"),
    SHOPS_NOTE(
        "Only these stores' offers count, in the order of Cook this week and on the shopping list. Savings are measured against Albert Heijn's regular prices.",
        "Alleen de aanbiedingen van deze winkels tellen mee, in de volgorde van Kook deze week en op de boodschappenlijst. Besparingen zijn vergeleken met de reguliere prijzen van Albert Heijn.",
    ),
    EXTRA_STORE_FROM("Extra store worth the trip", "Extra winkel de moeite waard"),
    EXTRA_STORE_ANY("Every offer", "Elke aanbieding"),
    EXTRA_STORE_AMOUNT("From {0}", "Vanaf {0}"),
    EXTRA_STORE_NOTE(
        "The store that saves you most always counts. Another one counts when going there too saves at least this much more, or when it sells a product you chose.",
        "De winkel die je het meest bespaart, telt altijd mee. Een andere telt mee als je daar minstens dit bedrag extra bespaart, of als een product dat je koos daar te koop is.",
    ),
    EXTRA_STORE_ANY_NOTE(
        "Every store with the best offer for something on your list counts, however little it saves.",
        "Elke winkel met de beste aanbieding voor iets op je lijst telt mee, hoe weinig je er ook bespaart.",
    ),
    SHOPS_SAVE_FAILED("Could not save the stores: {0}", "Winkels opslaan is niet gelukt: {0}"),
    ;
}

/** The texts of the shopping list that depend on a count, in English and Dutch. */
enum class ShoppingPlural(
    override val englishOne: String,
    override val englishOther: String,
    override val dutchOne: String,
    override val dutchOther: String,
) : Plural {
    INTRO(
        "What your {0} dinner pick needs, per store, and what is worth stocking up on.", "What your {0} dinner picks need, per store, and what is worth stocking up on.",
        "Wat je {0} gekozen avondmaaltijd nodig heeft, per winkel, en wat het inslaan waard is.", "Wat je {0} gekozen avondmaaltijden nodig hebben, per winkel, en wat het inslaan waard is.",
    ),
    AT_HOME_COUNT("{0} food", "{0} foods", "{0} product", "{0} producten"),
    // --- A count of containers or parts of a food (issue 793)
    CANS("{0} can", "{0} cans", "{0} blik", "{0} blikken"),
    JARS("{0} jar", "{0} jars", "{0} pot", "{0} potten"),
    BOTTLES("{0} bottle", "{0} bottles", "{0} fles", "{0} flessen"),
    PACKS("{0} pack", "{0} packs", "{0} pak", "{0} pakken"),
    BAGS("{0} bag", "{0} bags", "{0} zak", "{0} zakken"),
    CLOVES("{0} clove", "{0} cloves", "{0} teen", "{0} tenen"),
    SLICES("{0} slice", "{0} slices", "{0} plak", "{0} plakken"),
    SPRIGS("{0} sprig", "{0} sprigs", "{0} takje", "{0} takjes"),
    SHEETS("{0} sheet", "{0} sheets", "{0} vel", "{0} vellen"),
    BUNCHES("{0} bunch", "{0} bunches", "{0} bos", "{0} bossen"),
    STALKS("{0} stalk", "{0} stalks", "{0} stengel", "{0} stengels"),
    HANDFULS("{0} handful", "{0} handfuls", "{0} handje", "{0} handjes"),
    PINCHES("{0} pinch", "{0} pinches", "{0} snufje", "{0} snufjes"),
    STICKS("{0} stick", "{0} sticks", "{0} stokje", "{0} stokjes"),
    PLANT_STICKS("{0} stick", "{0} sticks", "{0} stengel", "{0} stengels"),
    KNOBS("{0} knob", "{0} knobs", "{0} klontje", "{0} klontjes"),
    LEAVES("{0} leaf", "{0} leaves", "{0} blaadje", "{0} blaadjes"),
    RIBS("{0} rib", "{0} ribs", "{0} rib", "{0} ribben"),
    FLORETS("{0} floret", "{0} florets", "{0} roosje", "{0} roosjes"),
    TUBS("{0} tub", "{0} tubs", "{0} bakje", "{0} bakjes"),
    BOXES("{0} box", "{0} boxes", "{0} doos", "{0} dozen"),
    CARTONS("{0} carton", "{0} cartons", "{0} pak", "{0} pakken"),
    TUBES("{0} tube", "{0} tubes", "{0} tube", "{0} tubes"),
    TICKS_NOT_SENT(
        "{0} tick has not reached the server yet; it is sent again", "{0} ticks have not reached the server yet; they are sent again",
        "{0} vinkje heeft de server nog niet bereikt; het wordt opnieuw verstuurd", "{0} vinkjes hebben de server nog niet bereikt; ze worden opnieuw verstuurd",
    ),
    ;
}
