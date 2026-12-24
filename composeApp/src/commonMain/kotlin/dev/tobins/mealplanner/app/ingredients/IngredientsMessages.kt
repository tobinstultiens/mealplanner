package dev.tobins.mealplanner.app.ingredients

import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Plural
import dev.tobins.mealplanner.shopping.ITEM_PORTION_DUTCH
import dev.tobins.mealplanner.shopping.ITEM_PORTION_ENGLISH

/** The texts of products and foods, in English and Dutch side by side. */
enum class IngredientsMsg(override val english: String, override val dutch: String) : Msg {
    // --- A product with the values of its label and named portions (issue 351)
    NEW_PRODUCT("New product", "Nieuw product"),
    EDIT_PRODUCT("Edit product", "Product bewerken"),
    PRODUCT_VALUES_PER("Values per", "Waarden per"),
    PRODUCT_VALUES_HINT(
        "As on the label. Leave empty what the label does not give: it stays unknown, not 0.",
        "Zoals op het etiket. Laat leeg wat het etiket niet geeft: dat blijft onbekend, niet 0.",
    ),
    PRODUCT_NAME_NEEDED("Needed: the product's name", "Nodig: de naam van het product"),
    PRODUCT_NEEDS_ENERGY("Needed: the energy in kcal from the label", "Nodig: de energie in kcal van het etiket"),
    PRODUCT_NOT_A_NUMBER("Not a number", "Geen getal"),
    PRODUCT_NEGATIVE("May not be negative", "Mag niet negatief zijn"),
    LABEL_ENERGY("Energy", "Energie"),
    LABEL_FAT("Fat", "Vet"),
    LABEL_SATURATED_FAT("of which saturated", "waarvan verzadigd"),
    LABEL_CARBS("Carbohydrates", "Koolhydraten"),
    LABEL_SUGARS("of which sugars", "waarvan suikers"),
    LABEL_FIBRE("Fibre", "Vezels"),
    LABEL_PROTEIN("Protein", "Eiwitten"),
    LABEL_SALT("Salt", "Zout"),
    PORTIONS("Portions", "Porties"),
    PORTIONS_HINT(
        "Each is a unit of this product in the recipe editor, such as bar = 45 g.",
        "Elk is een eenheid van dit product in de recepteditor, zoals reep = 45 g.",
    ),
    PORTION_NAME("Name", "Naam"),
    PORTION_SIZE("Size", "Grootte"),
    PORTION_UNIT("In {0}; tap for the other", "In {0}; tik voor de andere"),
    ADD_PORTION("Add a portion", "Portie toevoegen"),
    REMOVE_PORTION("Remove the portion {0}", "De portie {0} verwijderen"),
    PORTION_NAME_NEEDED("Needed: a name for the portion", "Nodig: een naam voor de portie"),
    PORTION_NAME_TAKEN("Another portion has this name", "Een andere portie heeft deze naam"),
    PORTION_NAME_IS_UNIT("“{0}” is a unit already: give the portion another name", "“{0}” is al een eenheid: geef de portie een andere naam"),
    PORTION_NAME_BAD("A portion's name cannot hold | or a line break", "De naam van een portie mag geen | of regeleinde bevatten"),
    PORTION_SIZE_NEEDED("Needed: its size in {0}", "Nodig: de grootte in {0}"),
    PORTION_SIZE_ZERO("Must be more than 0", "Moet meer dan 0 zijn"),
    REMOVE_PORTIONS_TITLE("Remove {0}?", "{0} verwijderen?"),
    REMOVE_PORTIONS_TEXT(
        "Recipes with a line in {0} will no longer count that line, until a portion of that name is added again.",
        "Recepten met een regel in {0} tellen die regel niet meer mee, tot er weer een portie met die naam is.",
    ),
    REMOVE_AND_SAVE("Remove and save", "Verwijderen en opslaan"),
    KEEP_PORTIONS("Keep it", "Behouden"),
    PRODUCT_VALUES_FROM("Values from {0}", "Waarden van {0}"),
    PRODUCT_CHANGED_BY_HAND("{0}, changed by hand", "{0}, met de hand aangepast"),
    OFF_LICENCE("Open Food Facts' data is under the Open Database Licence: {0}", "De gegevens van Open Food Facts vallen onder de Open Database License: {0}"),
    LOOKUP_TITLE("Look up at AH", "Opzoeken bij AH"),
    LOOKUP_FIELD("Name or barcode", "Naam of streepjescode"),
    LOOKUP_HINT(
        "A barcode AH does not know is looked up at Open Food Facts. The form is filled in: check it against the pack, then save.",
        "Een streepjescode die AH niet kent, wordt opgezocht bij Open Food Facts. Het formulier wordt ingevuld: vergelijk het met de verpakking en sla dan op.",
    ),
    LOOKUP("Look up", "Opzoeken"),
    LOOKUP_BUSY("Looking up…", "Opzoeken…"),
    SCAN("Scan barcode", "Streepjescode scannen"),
    SCAN_HELP("Hold the barcode inside the frame.", "Houd de streepjescode in het kader."),
    SCAN_CLOSE("Close the scanner", "Scanner sluiten"),
    SCAN_TORCH("Torch", "Zaklamp"),
    SCAN_TORCH_ON("On", "Aan"),
    SCAN_TORCH_OFF("Off", "Uit"),
    SCAN_SETTINGS("Open the app's settings", "Instellingen van de app openen"),
    SCAN_REFUSED(
        "The camera is not allowed, so nothing can be scanned. Type the digits instead, or allow the camera for this app in the phone's settings (Settings, Apps, Meal planner, Permissions).",
        "De camera is niet toegestaan, dus er kan niets gescand worden. Typ de cijfers in, of sta de camera voor deze app toe in de instellingen van de telefoon (Instellingen, Apps, Meal planner, Rechten).",
    ),
    SCAN_UNAVAILABLE("The camera could not be opened. Type the digits instead.", "De camera kon niet geopend worden. Typ de cijfers in."),
    // --- The camera of the diary's scanner (issue 523), also the recipe editor's (issue 640)
    CAMERA_HOLD("Hold the barcode inside the frame", "Houd de streepjescode in het kader"),
    CAMERA_READ("Read: {0}", "Gelezen: {0}"),
    CAMERA_LOOKING("Looking up {0}…", "{0} opzoeken…"),
    CAMERA_TYPE("Type the number instead", "Typ het nummer in"),
    CAMERA_TYPE_TITLE("The number under the barcode", "Het nummer onder de streepjescode"),
    CAMERA_TYPE_FIELD("8 to 14 digits", "8 tot 14 cijfers"),
    CAMERA_REFUSED(
        "The camera is not allowed. Type the number instead, or allow the camera for this app in the phone's settings.",
        "De camera is niet toegestaan. Typ het nummer in, of sta de camera voor deze app toe in de instellingen van de telefoon.",
    ),
    CAMERA_UNAVAILABLE("The camera could not be opened. Type the number instead.", "De camera kon niet geopend worden. Typ het nummer in."),
    LOOKUP_TOO_SHORT("Type at least 2 characters of a name, or a barcode.", "Typ minstens 2 tekens van een naam, of een streepjescode."),
    PRODUCT_NAME_TAKEN("There is already an ingredient with this name", "Er is al een ingrediënt met deze naam"),
    LOOKUP_FAILED("Could not look it up: {0}", "Opzoeken is niet gelukt: {0}"),
    LOOKUP_NOTHING("Nothing found at AH for “{0}”.", "Niets gevonden bij AH voor “{0}”."),
    LOOKUP_NOT_FOUND("No product found for it.", "Geen product gevonden."),
    LOOKUP_AH_FAILED("AH did not answer.", "AH gaf geen antwoord."),
    LOOKUP_AH_NO_TABLE("AH gives no values per 100 g or 100 ml for it.", "AH geeft er geen waarden per 100 g of 100 ml voor."),
    LOOKUP_OFF_FAILED("Open Food Facts did not answer.", "Open Food Facts gaf geen antwoord."),
    LOOKUP_OFF_BUSY("Open Food Facts was asked too often this minute: try again in a moment.", "Open Food Facts is deze minuut te vaak gevraagd: probeer het zo nog eens."),
    LOOKUP_OFF_NOT_CONFIGURED("Open Food Facts is not set up on this server, so it was not asked.", "Open Food Facts is niet ingesteld op deze server en is dus niet gevraagd."),
    LOOKUP_JUMBO_FAILED("Jumbo did not answer.", "Jumbo gaf geen antwoord."),
    LOOKUP_JUMBO_BUSY(
        "Too many barcodes were looked up at the stores this minute, so Jumbo was not asked: try again in a moment.",
        "Er zijn deze minuut te veel streepjescodes bij de winkels opgezocht, dus Jumbo is niet gevraagd: probeer het zo nog eens.",
    ),
    LOOKUP_NO_VALUES("{0} gives no values per 100 g or 100 ml for it.", "{0} geeft er geen waarden per 100 g of 100 ml voor."),
    LOOKUP_BASIS_UNKNOWN(
        "{0} does not say whether the values are per 100 g or per 100 ml: choose below.",
        "{0} zegt niet of de waarden per 100 g of per 100 ml zijn: kies hieronder.",
    ),
    PRODUCT_BASIS_NEEDED("Needed: per 100 g or per 100 ml, as on the label", "Nodig: per 100 g of per 100 ml, zoals op het etiket"),
    LOOKUP_OTHER_PROBLEM("A source answered in a way this app does not know.", "Een bron gaf een antwoord dat deze app niet kent."),
    LOOKUP_TYPE_VALUES("Type the values from the label.", "Typ de waarden van het etiket over."),
    LOOKUP_UNREAD("Could not be read: {0}.", "Niet te lezen: {0}."),
    LOOKUP_NOT_GIVEN("Not given: {0}.", "Niet gegeven: {0}."),
    LOOKUP_ONE_OF_PACK("The values are of one of the {0} in the pack.", "De waarden zijn van één van de {0} in de verpakking."),
    LOOKUP_PACK_OF("pack of {0}", "verpakking van {0}"),
    NUTRIENT_SATURATED_FAT("saturated fat", "verzadigd vet"),
    NUTRIENT_SUGARS("sugars", "suikers"),
    PORTION_PACK("pack", "verpakking"),
    PORTION_ITEM(ITEM_PORTION_ENGLISH, ITEM_PORTION_DUTCH),

    // The weight of one piece a lookup offers next to the pack (issue 755), saved as the food's piece: the diary's word for it.
    PORTION_PIECE("piece", "stuk"),
    PIECE_WEIGHT("Weight of one piece in {0}", "Gewicht van één stuk in {0}"),
    REMOVE_PIECE("Remove the piece", "Het stuk verwijderen"),

    // --- The new-food form (issue 469)
    NEW_FOOD("New food", "Nieuw product"),
    EDIT_FOOD("Edit food", "Product wijzigen"),
    EDIT_FOOD_SAVE("Save changes", "Wijzigingen opslaan"),
    NEW_FOOD_BARCODE("Barcode", "Streepjescode"),
    NEW_FOOD_TYPED("Typed", "Getypt"),
    NEW_FOOD_SOURCES("Where the values come from", "Waar de waarden vandaan komen"),
    NEW_FOOD_BARCODE_HINT(
        "A barcode AH does not know is looked up at Open Food Facts and Jumbo; one that none of them knows goes on to the label.",
        "Een streepjescode die AH niet kent, wordt bij Open Food Facts en Jumbo opgezocht; een die geen van drieën kent gaat door naar het etiket.",
    ),
    NEW_FOOD_BARCODE_FIELD("Barcode, 8 to 14 digits", "Streepjescode, 8 tot 14 cijfers"),
    NEW_FOOD_BARCODE_BAD("A barcode has 8 to 14 digits.", "Een streepjescode heeft 8 tot 14 cijfers."),
    NEW_FOOD_FOUND_AT("Found at {0}", "Gevonden bij {0}"),
    NEW_FOOD_FROM_PAGE(
        "The values below come from the shop's product page. Check them against the pack.",
        "De waarden hieronder komen van de productpagina. Controleer ze aan de hand van de verpakking.",
    ),
    NEW_FOOD_FROM_OFF(
        "The values below come from Open Food Facts. Check them against the pack.",
        "De waarden hieronder komen van Open Food Facts. Controleer ze aan de hand van de verpakking.",
    ),
    NEW_FOOD_NOT_FOUND("Not found", "Niet gevonden"),
    NEW_FOOD_UNKNOWN_BARCODE(
        "AH, Jumbo and Open Food Facts have no values for this barcode. Copy them from the label on the pack.",
        "AH, Jumbo en Open Food Facts hebben geen waarden voor deze streepjescode. Neem ze over van het etiket op de verpakking.",
    ),
    NEW_FOOD_TO_LABEL("Type the label", "Typ het etiket over"),
    NEW_FOOD_TO_PHOTO("Photograph the label", "Fotografeer het etiket"),
    NEW_FOOD_PHOTO("Photo", "Foto"),
    NEW_FOOD_PHOTO_HINT(
        "Photograph the nutrition table on the pack, close and straight on. It is read on this phone: the photo is not kept and nothing is sent anywhere.",
        "Fotografeer de voedingswaardetabel op de verpakking, van dichtbij en recht van voren. Hij wordt op deze telefoon gelezen: de foto wordt niet bewaard en er wordt niets verstuurd.",
    ),
    NEW_FOOD_PHOTO_TAKE("Take a photo", "Maak een foto"),
    NEW_FOOD_PHOTO_AGAIN("Another photo", "Andere foto"),
    NEW_FOOD_PHOTO_READING("Reading the table…", "De tabel wordt gelezen…"),
    NEW_FOOD_PHOTO_READ("Read from your photo", "Gelezen uit je foto"),
    NEW_FOOD_PHOTO_COUNT("{0} of 8 values", "{0} van 8 waarden"),
    NEW_FOOD_PHOTO_TABLE("Nutrition per {0}", "Voedingswaarde per {0}"),
    NEW_FOOD_PHOTO_PRIVACY(
        "The table is read on the phone itself. The photo is not kept and nothing is sent anywhere.",
        "De tabel wordt op de telefoon zelf gelezen. De foto wordt niet bewaard en er wordt niets verstuurd.",
    ),
    NEW_FOOD_PHOTO_NOTHING("Nothing read", "Niets gelezen"),
    NEW_FOOD_PHOTO_NOTHING_HINT(
        "No nutrition table could be read in the photo. Take it again closer, straight on and in good light, or type the label.",
        "In de foto kon geen voedingswaardetabel gelezen worden. Maak hem opnieuw, van dichterbij, recht van voren en met goed licht, of typ het etiket over.",
    ),
    NEW_FOOD_PHOTO_FAILED(
        "The photo could not be read. Try again, or type the label.",
        "De foto kon niet gelezen worden. Probeer het opnieuw, of typ het etiket over.",
    ),
    PHOTO_HELP("Hold the nutrition table inside the frame, close and still.", "Houd de voedingswaardetabel in het kader, dichtbij en stil."),
    PHOTO_SHOOT("Take photo", "Maak foto"),
    PHOTO_CLOSE("Close the camera", "Camera sluiten"),
    PHOTO_REFUSED(
        "The camera is not allowed, so no photo can be taken. Type the label instead, or allow the camera for this app in the phone's settings (Settings, Apps, Meal planner, Permissions).",
        "De camera is niet toegestaan, dus er kan geen foto gemaakt worden. Typ het etiket over, of sta de camera voor deze app toe in de instellingen van de telefoon (Instellingen, Apps, Meal planner, Rechten).",
    ),
    PHOTO_UNAVAILABLE("The camera could not be opened. Type the label instead.", "De camera kon niet geopend worden. Typ het etiket over."),
    NEW_FOOD_OTHER_BARCODE("Another barcode", "Andere streepjescode"),
    NEW_FOOD_TYPED_HINT(
        "Copy the table on the pack, per {0}. Only kcal is required; what you leave empty counts as unknown, not as zero.",
        "Neem de tabel op de verpakking over, per {0}. Alleen kcal is nodig; wat je leeg laat telt als onbekend, niet als nul.",
    ),
    NEW_FOOD_NAME_HINT("Name", "Naam"),
    NEW_FOOD_PER("Per {0}", "Per {0}"),
    NEW_FOOD_PROTEIN("Protein g", "Eiwit g"),
    NEW_FOOD_FIBRE("Fibre g", "Vezels g"),
    NEW_FOOD_CARBS("Carbs g", "Koolh. g"),
    NEW_FOOD_SUGAR("of which sugar", "waarvan suikers"),
    NEW_FOOD_FAT("Fat g", "Vet g"),
    NEW_FOOD_CHECK("Hard to read: {0}. Check against the pack.", "Moeilijk te lezen: {0}. Controleer het aan de hand van de verpakking."),
    NEW_FOOD_PORTION("One portion", "Eén portie"),
    NEW_FOOD_NAME_TAKEN("There is already a food with this name", "Er is al een voedingsmiddel met deze naam"),
    NEW_FOOD_PORTION_NAME_HINT("bar", "reep"),
    NEW_FOOD_PORTION_NAME("Portion name", "Naam van de portie"),
    NEW_FOOD_PORTION_SIZE("Portion size in {0}", "Grootte van de portie in {0}"),
    NEW_FOOD_PER_PORTION("per portion", "per portie"),
    NEW_FOOD_PORTION_FIGURES(
        "{0} g protein · {1} g carbs · {2} g fat · {3} g fibre",
        "{0} g eiwit · {1} g koolhydraten · {2} g vet · {3} g vezels",
    ),
    NEW_FOOD_PER_ML("Per 100 ml instead", "Liever per 100 ml"),
    NEW_FOOD_PER_G("Per 100 g instead", "Liever per 100 g"),
    NEW_FOOD_SAVE_ONLY("Save only", "Alleen opslaan"),
    NEW_FOOD_SAVE_AND_LOG("Save and log", "Opslaan en loggen"),
    // Save with a barcode a scan finds another of the account's foods by (issue 621): the question before it moves.
    NEW_FOOD_BARCODE_TAKEN_TITLE("Barcode already in use", "Streepjescode al in gebruik"),
    NEW_FOOD_BARCODE_TAKEN_TEXT("This barcode already belongs to your food “{0}”.", "Deze streepjescode hoort al bij je product “{0}”."),
    NEW_FOOD_MOVE_BARCODE("Move it to the new food", "Naar het nieuwe product verplaatsen"),
    NEW_FOOD_OPEN_TAKEN("Open that food", "Dat product openen"),

    // --- The comparison of the stores' products of a word (issue 680); store names are names, not translated
    COMPARE_TITLE("Compare products", "Producten vergelijken"),
    COMPARE_SEARCH_FIELD("Search a food at the stores", "Zoek een product bij de winkels"),
    COMPARE_SEARCH_EXAMPLE("tortilla wrap, yoghurt, bread", "tortillawrap, yoghurt, brood"),

    // --- Per 100 g or per piece; the word of a piece is the general one ("Per wrap" in the design is an example)
    COMPARE_PER_100_G("Per 100 g", "Per 100 g"),
    COMPARE_PER_100_ML("Per 100 ml", "Per 100 ml"),
    COMPARE_PER_PIECE("Per piece", "Per stuk"),

    // --- The sorts and the order they give
    COMPARE_SORT_MIX("Best mix", "Beste mix"),
    COMPARE_SORT_PROTEIN("Protein", "Eiwit"),
    COMPARE_SORT_CALORIES("Calories", "Calorieën"),
    COMPARE_SORT_FIBRE("Fibre", "Vezels"),
    COMPARE_SORT_PRICE("Price", "Prijs"),
    // Best mix (issue 734): what the score counts, as the rows show it.
    COMPARE_ORDER_MIX(
        "best for the calories first: 10 is 20 g protein or 15 g fibre per 100 kcal",
        "beste voor de calorieën eerst: 10 is 20 g eiwit of 15 g vezels per 100 kcal",
    ),
    COMPARE_ORDER_PROTEIN("most protein first", "meeste eiwit eerst"),
    COMPARE_ORDER_CALORIES("fewest calories first", "minste calorieën eerst"),
    COMPARE_ORDER_FIBRE("most fibre first", "meeste vezels eerst"),
    COMPARE_ORDER_PRICE("cheapest per kg first", "goedkoopst per kg eerst"),
    COMPARE_ORDER_PRICE_LITRE("cheapest per litre first", "goedkoopst per liter eerst"),
    COMPARE_ORDER_PRICE_MIXED("cheapest per kg or litre first", "goedkoopst per kg of liter eerst"),
    COMPARE_NOTHING_YET("Nothing to show yet", "Nog niets te zien"),

    // --- What the list says when it has nothing, or a store has not answered as it should
    COMPARE_START("Type a food to see what AH and Jumbo sell, with the numbers of each.", "Typ een product om te zien wat AH en Jumbo verkopen, met de cijfers van elk."),
    COMPARE_STORES_OFF("Both stores are switched off. Switch one on to see its products.", "Beide winkels staan uit. Zet er een aan om de producten te zien."),
    COMPARE_NOTHING_FOUND("Nothing found for “{0}”.", "Niets gevonden voor “{0}”."),
    COMPARE_ASKING(
        "Still asking {0}. A word it was not asked before can take 15 seconds.",
        "{0} wordt nog gevraagd. Een woord dat nog niet eerder gevraagd is, kan 15 seconden duren.",
    ),
    COMPARE_STORE_FAILED("{0} could not be asked: {1}", "{0} kon niet gevraagd worden: {1}"),
    COMPARE_STORE_NO_ANSWER("{0} did not answer.", "{0} gaf geen antwoord."),
    COMPARE_STORE_BUSY("Too many new words this minute: ask {0} again in a moment.", "Te veel nieuwe woorden deze minuut: vraag {0} zo opnieuw."),
    COMPARE_STORE_OLD("{0} did not answer: its products are as of {1}.", "{0} gaf geen antwoord: de producten zijn van {1}."),
    COMPARE_STORE_OLD_BUSY("Too many new words this minute: {0}'s products are as of {1}.", "Te veel nieuwe woorden deze minuut: de producten van {0} zijn van {1}."),
    COMPARE_RETRY("Try again", "Opnieuw"),

    // --- A product's row
    COMPARE_KCAL("kcal", "kcal"),
    COMPARE_PROTEIN("protein", "eiwit"),
    COMPARE_FIBRE("fibre", "vezels"),
    COMPARE_SCORE("Score {0}", "Score {0}"),
    // "per kg" kept on one line: a narrow column breaks before it, not inside it.
    COMPARE_PRICE_PER_KG("{0} per\u00A0kg", "{0} per\u00A0kg"),
    COMPARE_PRICE_PER_LITRE("{0} per\u00A0litre", "{0} per\u00A0liter"),
    COMPARE_NO_VALUES("No nutrition values known", "Geen voedingswaarden bekend"),
    COMPARE_NO_PIECE("{0}: weight of one piece not known", "{0}: gewicht van één stuk onbekend"),
    COMPARE_IN_YOUR_FOODS("In your foods", "In je producten"),
    COMPARE_NOT_KNOWN("{0} not known", "{0} onbekend"),
    COMPARE_BEST_IN_LIST("{0}, the best in the list", "{0}, de beste van de lijst"),
    COMPARE_TICK("Compare: {0} at {1}", "Vergelijken: {0} bij {1}"),
    // The bar's hint as it is shown, `{0}` the plus drawn as the rows' (issue 757): short, so that at twice the font it keeps
    // to two lines on a phone of 411 dp; the last two words are kept together, so neither line ends in one alone.
    COMPARE_TICK_HINT_SHORT("Compare 2 or 3 with {0}. Green is the\u00A0best.", "Vergelijk 2 of 3 met {0}. Groen is het\u00A0beste."),
    // The same hint as a screen reader says it, which does not see the plus in it.
    COMPARE_TICK_HINT(
        "Tick two or three with the plus to put them side by side. Green numbers are the best in the list.",
        "Vink er twee of drie aan met de plus om ze naast elkaar te zetten. Groene getallen zijn de beste van de lijst.",
    ),
    COMPARE_COMPARE_SIDE_BY_SIDE("Compare {0} side by side", "{0} naast elkaar vergelijken"),

    // --- The side-by-side table
    COMPARE_SIDE_BY_SIDE("Side by side", "Naast elkaar"),
    COMPARE_LINE_PROTEIN("Protein", "Eiwit"),
    COMPARE_LINE_FIBRE("Fibre", "Vezels"),
    COMPARE_LINE_CARBS("Carbs", "Koolhydraten"),
    COMPARE_LINE_FAT("Fat", "Vet"),
    COMPARE_LINE_PACK("Pack", "Pak"),
    COMPARE_LINE_PROTEIN_PER_EURO("Protein for €1", "Eiwit voor €1"),
    COMPARE_LINE_SCORE("Score", "Score"),
    COMPARE_OPEN("Open", "Openen"),
    COMPARE_OPEN_NAMED("Open {0}", "{0} openen"),

    // --- A product's sheet
    COMPARE_MACROS("{0} kcal · {1} protein · {2} fibre", "{0} kcal · {1} eiwit · {2} vezels"),
    COMPARE_MACROS_NO_FIBRE("{0} kcal · {1} protein · fibre not known", "{0} kcal · {1} eiwit · vezels onbekend"),
    COMPARE_OPEN_AT_STORE("Open at {0}", "Openen bij {0}"),
    COMPARE_PIECE_OF("Per piece, {0}", "Per stuk, {0}"),
    COMPARE_PROTEIN_PER_EURO("{0} protein for €1", "{0} eiwit voor €1"),
    COMPARE_SAVE_TO_FOODS("Save to my foods", "Opslaan in mijn producten"),
    COMPARE_CANNOT_SAVE("Without its calories per 100 g or 100 ml it cannot be saved as a food from here.", "Zonder calorieën per 100 g of 100 ml kan het hier niet als product opgeslagen worden."),
    COMPARE_SAVED("Saved to your foods: {0}", "Opgeslagen in je producten: {0}"),

    // The account's verdict on a product (issue 681): asked on its sheet, shown on its row.
    COMPARE_VERDICT_ASK("Tried it? Your verdict is kept for next time", "Geprobeerd? Je oordeel wordt bewaard voor de volgende keer"),
    COMPARE_VERDICT_GOOD("Good", "Goed"),
    COMPARE_VERDICT_FINE("Fine", "Oké"),
    COMPARE_VERDICT_NOT_AGAIN("Not again", "Niet meer"),
    COMPARE_LIKED("You liked it", "Vond je lekker"),
    COMPARE_DISLIKED("You did not like these", "Deze vond je niet lekker"),
    COMPARE_NOT_NAMED("Names without all your words", "Namen zonder al je woorden"),

    // --- Scanning a product in the shop and what beats it (issue 709)
    SCAN_CAMERA_TITLE("Scan a product", "Scan een product"),
    SCAN_ALTERNATIVES("Alternatives", "Alternatieven"),
    SCAN_YOU_SCANNED("You scanned", "Je scande"),
    SCAN_UNKNOWN("Nobody knows barcode {0}.", "Niemand kent streepjescode {0}."),
    SCAN_WHAT_IS_IT("What is it? Type a word to see products like it.", "Wat is het? Typ een woord om producten zoals dit te zien."),
    SCAN_FAILED("{0} could not be looked up: {1}", "{0} kon niet opgezocht worden: {1}"),
    SCAN_STORE_BUSY("Too many scans this minute: ask {0} again in a moment.", "Te veel scans deze minuut: vraag {0} zo opnieuw."),
    SCAN_LIKE_IT("Products like it:", "Producten zoals dit:"),
    SCAN_CHANGE("Change", "Wijzigen"),
    SCAN_CHANGE_NAMED("Change the word for products like it: {0}", "Het woord voor producten zoals dit wijzigen: {0}"),
    SCAN_BETTER_MIX("{0} better for the calories than yours", "{0} beter voor de calorieën dan de jouwe"),
    SCAN_BETTER_PROTEIN("{0} with more protein than yours", "{0} met meer eiwit dan de jouwe"),
    SCAN_BETTER_CALORIES("{0} with fewer calories than yours", "{0} met minder calorieën dan de jouwe"),
    SCAN_BETTER_FIBRE("{0} with more fibre than yours", "{0} met meer vezels dan de jouwe"),
    SCAN_BETTER_PRICE("{0} with a lower price per kg than yours", "{0} met een lagere prijs per kg dan de jouwe"),
    SCAN_BETTER_PRICE_LITRE("{0} with a lower price per litre than yours", "{0} met een lagere prijs per liter dan de jouwe"),
    SCAN_BETTER("Better than yours", "Beter dan de jouwe"),
    SCAN_NONE_BETTER("Nothing here beats yours on this. You hold the best one.", "Niets hier is hierop beter dan de jouwe. Je hebt de beste in handen."),
    SCAN_NO_BETTER("No better than yours", "Niet beter dan de jouwe"),
    SCAN_ALL_BETTER("Every other one beats yours on this", "Alle andere zijn hierop beter dan de jouwe"),
    SCAN_MORE("{0} more", "{0} meer"),
    SCAN_LESS("{0} less", "{0} minder"),
    SCAN_SAME("the same", "even veel"),
    SCAN_NOT_KNOWN("not known", "onbekend"),
    ;
}

/** The texts of products and foods that depend on a count. */
enum class IngredientsPlural(
    override val englishOne: String,
    override val englishOther: String,
    override val dutchOne: String,
    override val dutchOther: String,
) : Plural {
    /** `{0}` the count, `{1}` the order ("most protein first"). */
    COMPARE_PRODUCTS("{0} product · {1}", "{0} products · {1}", "{0} product · {1}", "{0} producten · {1}"),

    /** `{0}` the count, `{1}` the weight of one ("40 g"). */
    COMPARE_PIECES_OF("{0} piece of {1}", "{0} pieces of {1}", "{0} stuk van {1}", "{0} stuks van {1}"),
}
