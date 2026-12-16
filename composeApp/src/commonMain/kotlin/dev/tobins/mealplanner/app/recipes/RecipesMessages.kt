package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Plural

/** The texts of the recipe bank, lists, editor and cook mode, in English and Dutch side by side. */
enum class RecipesMsg(override val english: String, override val dutch: String) : Msg {
    // --- Tabs
    TAB_RECIPES("Recipes", "Recepten"),

    // --- Recipe editor
    NEW_RECIPE("New recipe", "Nieuw recept"),
    EDIT_RECIPE("Edit recipe", "Recept bewerken"),
    SERVINGS("Servings", "Porties"),
    INGREDIENTS("Ingredients", "Ingrediënten"),
    EDITOR_NAME_HINT("What is it called?", "Hoe heet het?"),
    EDITOR_FEWER_SERVINGS("One serving fewer", "Eén portie minder"),
    EDITOR_MORE_SERVINGS("One serving more", "Eén portie meer"),
    EDITOR_COUNTED_SOME("{0} of {1} counted", "{0} van {1} meegeteld"),
    EDITOR_NONE_YET("None yet", "Nog geen"),
    EDITOR_ADD_LINE("2 tbsp olive oil", "2 el olijfolie"),
    EDITOR_STEPS("Steps", "Stappen"),
    EDITOR_STEPS_HINT("Write how it is made, or leave it empty.", "Schrijf op hoe je het maakt, of laat het leeg."),
    EDITOR_NO_INGREDIENTS("No ingredients yet", "Nog geen ingrediënten"),
    EDITOR_NOTHING_COUNTED("Nothing counted yet", "Nog niets meegeteld"),
    EDITOR_PER_SERVING_OF("Per serving, of {0}", "Per portie, van {0}"),
    EDITOR_CHANGE_ROW("Change the line", "Regel wijzigen"),
    EDITOR_WHICH_FOOD("Which food is “{0}”?", "Welk voedingsmiddel is “{0}”?"),
    EDITOR_WHICH_FOOD_HINT("Chosen once; the next recipe with this word knows it.", "Eén keer gekozen; het volgende recept met dit woord weet het."),
    EDITOR_SEARCH_FOOD("Search for the food", "Zoek het voedingsmiddel"),
    EDITOR_LEAVE_OUT("Leave it out of the numbers", "Niet meetellen"),
    EDITOR_LEAVE_OUT_HINT("A pinch, a garnish: the line stays in the recipe", "Een snufje, een garnering: de regel blijft in het recept"),
    EDITOR_FOUND_COUNTS("{0} · {1} kcal", "{0} · {1} kcal"),
    EDITOR_LINK_FAILED("Could not choose the food: {0}", "Het voedingsmiddel kiezen is niet gelukt: {0}"),
    EDITOR_NO_SERVINGS("Give the number of servings (1 to 100) to see what a serving has.", "Vul het aantal porties in (1 tot 100) om te zien wat een portie bevat."),
    EDITOR_ADD_INGREDIENT("Add an ingredient", "Ingrediënt toevoegen"),
    EDITOR_SEARCH_HINT("Your ingredients and NEVO foods, in English or Dutch", "Je ingrediënten en NEVO-voedingsmiddelen, in het Nederlands of Engels"),
    EDITOR_NOTHING_FOUND("No ingredient or food found.", "Geen ingrediënt of voedingsmiddel gevonden."),
    EDITOR_SEARCH_FAILED("Could not search the NEVO foods: {0}", "Zoeken in de NEVO-voedingsmiddelen is niet gelukt: {0}"),
    FOUND_PER_100("{0} kcal · {1} g protein per {2}", "{0} kcal · {1} g eiwit per {2}"),
    FOUND_NEW("New from NEVO", "Nieuw uit NEVO"),
    EDITOR_LOOKUP_FAILED("Could not look the pasted lines up: {0}", "De geplakte regels opzoeken is niet gelukt: {0}"),
    EDITOR_AMOUNT("Amount", "Hoeveelheid"),
    EDITOR_UNIT("Unit", "Eenheid"),
    EDITOR_AMOUNT_UNREADABLE("Not an amount", "Geen hoeveelheid"),
    EDITOR_REMOVE_ROW("Remove {0}", "{0} verwijderen"),
    ROW_COUNTED("{0} · {1} · {2} kcal", "{0} · {1} · {2} kcal"),
    ROW_CHOOSE_FOOD("Not counted yet: choose the food", "Telt nog niet mee: kies het voedingsmiddel"),
    ROW_NOT_COUNTED("{0} · {1}", "{0} · {1}"),
    ROW_NO_AMOUNT("no amount, not counted", "geen hoeveelheid, telt niet mee"),
    ROW_NO_NUTRITION("no nutrition data, not counted", "geen voedingswaarden, telt niet mee"),
    ROW_WEIGHT_UNKNOWN("weight unknown, not counted", "gewicht onbekend, telt niet mee"),
    ROW_PORTION_GONE("the portion {0} is gone, not counted", "de portie {0} bestaat niet meer, telt niet mee"),
    EDITOR_CHOSEN("Food: {0}", "Voedingsmiddel: {0}"),
    EDITOR_NONE_CHOSEN("No food yet: the line is kept as text and not counted.", "Nog geen voedingsmiddel: de regel blijft tekst en telt niet mee."),
    EDITOR_ROW_TEXT("Text in the recipe", "Tekst in het recept"),
    EDITOR_GROUP("Group", "Groep"),
    EDITOR_GROUP_HINT("Empty for none", "Leeg voor geen"),
    EDITOR_NEW_GROUP("New group", "Nieuwe groep"),
    EDITOR_RENAME_GROUP("Rename the group {0}", "De groep {0} hernoemen"),
    EMPTY_GROUP_SAVE("Save", "Opslaan"),
    EDITOR_NEXT_GROUP("New ingredients go here", "Nieuwe ingrediënten komen hier"),
    EDITOR_PASTE("Paste lines", "Regels plakken"),
    EDITOR_PASTE_TITLE("Paste ingredient lines", "Ingrediëntregels plakken"),
    EDITOR_PASTE_LINES("One ingredient per line", "Eén ingrediënt per regel"),
    EDITOR_PASTE_HINT("Such as 200 g chicken fillet, 2 tbsp olive oil or salt.", "Zoals 200 g kipfilet, 2 el olijfolie of zout."),
    EDITOR_ADD_ROWS("Add as rows", "Als regels toevoegen"),
    EDITOR_UNREAD(
        "The cooking site could not read these lines, so they are not in the recipe: {0}",
        "Deze regels kon de kookwebsite niet lezen, dus ze staan niet in het recept: {0}",
    ),
    EDITOR_TAGS("Tags", "Labels"),
    EDITOR_ADD_TAG("Add a tag", "Label toevoegen"),
    EDITOR_REMOVE_TAG("Remove the tag {0}", "Het label {0} verwijderen"),
    UNIT_PIECE("pieces", "stuks"),
    UNIT_TBSP("tbsp", "el"),
    UNIT_TSP("tsp", "tl"),
    UNIT_CLOVE("cloves", "teentjes"),
    UNIT_CUP("cups", "kopjes"),

    // --- A product with the values of its label and named portions (issue 351)
    NEW_PRODUCT_NAMED("New product “{0}”", "Nieuw product “{0}”"),
    DELETE("Delete", "Verwijderen"),
    DELETE_FAILED("Could not delete: {0}", "Verwijderen is niet gelukt: {0}"),

    // --- Recipes
    SYNCING("Syncing the cooking site", "Kookwebsite wordt gesynchroniseerd"),
    SYNC("Sync the cooking site", "Kookwebsite synchroniseren"),
    SYNCED("Synced: {0} added, {1} updated, {2} removed", "Gesynchroniseerd: {0} toegevoegd, {1} bijgewerkt, {2} verwijderd"),
    SYNCED_BANK(
        "Synced: {0} new in the bank, {1} updated, {2} removed",
        "Gesynchroniseerd: {0} nieuw in de receptenbank, {1} bijgewerkt, {2} verwijderd",
    ),
    SYNC_FAILED("Sync failed: {0}", "Synchroniseren is mislukt: {0}"),
    IMPORTED("Imported: {0} added, {1} updated, {2} removed", "Geïmporteerd: {0} toegevoegd, {1} bijgewerkt, {2} verwijderd"),
    IMPORTED_BANK(
        "Imported: {0} new in the bank, {1} updated, {2} removed",
        "Geïmporteerd: {0} nieuw in de receptenbank, {1} bijgewerkt, {2} verwijderd",
    ),
    IMPORT_FAILED("Import failed: {0}", "Importeren is mislukt: {0}"),
    RECIPES_LOAD_FAILED("Could not load recipes", "De recepten konden niet worden geladen"),
    NO_RECIPES_YET(
        "No recipes yet. Add your cooking site to import them, or write one yourself.",
        "Nog geen recepten. Voeg je kookwebsite toe om ze te importeren, of schrijf er zelf een.",
    ),
    NO_RECIPES_YET_BANK(
        "No recipes yet. Add some from the recipe bank, or write one yourself.",
        "Nog geen recepten. Voeg er een paar toe uit de receptenbank, of schrijf er zelf een.",
    ),
    NO_RECIPES_MATCH("No recipes match.", "Geen recepten gevonden."),

    // --- Recipes: my recipes and the bank
    REMOVED_FROM_SITE("No longer on the cooking site", "Niet meer op de kookwebsite"),
    BROWSE_BANK_COUNT("Browse the bank ({0})", "Bekijk de receptenbank ({0})"),
    BANK_EMPTY(
        "The bank is empty. Set your cooking site to fill it.",
        "De receptenbank is leeg. Stel je kookwebsite in om hem te vullen.",
    ),
    BANK_ALL_SECTIONS("All sections", "Alle rubrieken"),
    BANK_NO_MATCH("No match for “{0}” in the bank.", "Niets gevonden voor “{0}” in de receptenbank."),
    ORDER_CHOOSE("Order: {0}", "Volgorde: {0}"),
    ADD_TO_MY_RECIPES("Add to my recipes", "Aan mijn recepten toevoegen"),
    ADD_RECIPE("Add {0} to my recipes", "Voeg {0} toe aan mijn recepten"),
    ADDED_ONE("“{0}” added", "“{0}” toegevoegd"),
    ADDED_FAILED("Could not add: {0}", "Toevoegen is niet gelukt: {0}"),
    SELECT_RECIPES("Select recipes", "Recepten selecteren"),
    STOP_SELECTING("Stop selecting", "Stoppen met selecteren"),
    SELECTED_COUNT("{0} selected", "{0} geselecteerd"),
    SELECT_ALL("Select all", "Alles selecteren"),
    REMOVE_FROM_MINE("Remove from my recipes", "Uit mijn recepten halen"),
    RATING_FAILED("Could not save the rating: {0}", "De beoordeling opslaan is niet gelukt: {0}"),
    REMOVE_FAILED("Could not remove: {0}", "Uit mijn recepten halen is niet gelukt: {0}"),
    NOTHING_TO_REMOVE(
        "Nothing was removed: recipes made or changed in the app have no bank to go back to. Delete them from the recipe's page.",
        "Er is niets uit je recepten gehaald: recepten die je in de app maakte of aanpaste kunnen niet terug naar de receptenbank. Verwijder ze op de pagina van het recept.",
    ),
    SYNC_NONE("No cooking site set. Tap to import recipes from one.", "Geen kookwebsite ingesteld. Tik om recepten te importeren."),
    LAST_SYNC_FAILED("Last sync failed", "Laatste synchronisatie mislukt"),
    COOKING_SITE("Cooking site", "Kookwebsite"),
    COOKING_SITE_CHOOSE(
        "Where the recipes in your bank come from. The ones you cook you add to your recipes.",
        "Waar de recepten in je receptenbank vandaan komen. Die je kookt, voeg je toe aan je recepten.",
    ),
    SITE_OF_SERVER("This server's cooking site", "De kookwebsite van deze server"),
    SITE_OWN("A repository of my own", "Een eigen repository"),
    COOKING_SITE_EXPLAIN(
        "The git repository of your cooking site. Its recipes are imported now and then automatically every 6 hours.",
        "De git-repository van je kookwebsite. De recepten worden nu geïmporteerd en daarna elke 6 uur automatisch.",
    ),
    SITE_NONE("None", "Geen"),
    SITE_NONE_EXPLAIN("No bank: only the recipes you make in the app.", "Geen receptenbank: alleen de recepten die je in de app maakt."),
    REPO_URL("Repository URL", "Repository-URL"),
    REPO_URL_EXAMPLE("https://github.com/you/cooking.git", "https://github.com/jij/koken.git"),
    IMPORTING("Importing…", "Importeren…"),

    // --- Recipe detail
    RECIPE_LOAD_FAILED("Could not load recipe", "Het recept kon niet worden geladen"),
    COOK("Cook", "Koken"),
    COOK_STEPS("Steps", "Stappen"),
    COOK_STEP_NUMBER("Step {0}", "Stap {0}"),
    COOK_CURRENT_STEP("Now", "Nu"),
    COOK_ALL_DONE("All steps done. Enjoy your meal!", "Alle stappen gedaan. Eet smakelijk!"),
    COOK_NO_INSTRUCTIONS("This recipe has no instructions.", "Dit recept heeft geen bereidingswijze."),
    NOT_COUNTED("not counted (negligible)", "niet meegeteld (verwaarloosbaar)"),
    SOURCE("Source: {0}", "Bron: {0}"),

    // --- The web client's last resort and its own wording (browser, not phone)
    SYNC_NONE_BROWSER("No cooking site set. Click to import recipes from one.", "Geen kookwebsite ingesteld. Klik om recepten te importeren."),

    // --- The Recipes tab: my recipes ranked by the week's offers, and the pick for the week (issue 472)
    SHOPPING_LIST("Shopping list", "Boodschappenlijst"),
    ORDER_SAVING("Biggest saving", "Grootste besparing"),
    ORDER_PROTEIN("Most protein", "Meeste eiwit"),
    ORDER_FIBRE("Most fibre", "Meeste vezels"),
    NO_STORE_SELECTED("Pick at least one store to see what is on offer.", "Kies minstens één winkel om te zien wat in de aanbieding is."),
    NOTHING_TO_RANK(
        "None of your recipes is a meal with a number of servings yet: only those are ranked.",
        "Nog geen van je recepten is een maaltijd met een aantal porties: alleen die worden gerangschikt.",
    ),
    NO_OFFERS_ON_RECIPES(
        "None of your recipes has an offer at these stores this week.",
        "Geen van je recepten heeft deze week een aanbieding bij deze winkels.",
    ),
    SAVE_AT("Save {0} at {1}", "Bespaar {0} bij {1}"),
    COST_EACH("{0} per serving", "{0} per portie"),
    UNIT_PROTEIN("protein", "eiwit"),
    UNIT_FIBRE("fibre", "vezels"),
    UNIT_CARBS("carbs", "koolhydraten"),
    UNIT_FAT("fat", "vet"),
    PICK_FOR_WEEK("Pick for this week", "Kies voor deze week"),
    PICKED_FOR_WEEK("Picked for this week", "Gekozen voor deze week"),
    PICK_FAILED("Could not change the pick: {0}", "Kon de keuze niet wijzigen: {0}"),

    // --- The recipe's page
    SAVE_AT_THIS_WEEK("Save {0} at {1} this week", "Bespaar {0} bij {1} deze week"),
    ONE_SERVING("One serving", "Eén portie"),
    IF_EAT_TODAY("If you eat it today", "Als je het vandaag eet"),
    KCAL_LEFT("{0} kcal left", "Nog {0} kcal over"),
    KCAL_OVER("{0} kcal over", "{0} kcal te veel"),
    AFTER_THIS_DINNER("after this dinner.", "na dit diner."),
    LEFT_PROTEIN_FIBRE(
        "Protein {0} of {1} g and fibre {2} of {3} g, counting what you logged today.",
        "Eiwit {0} van {1} g en vezels {2} van {3} g, met wat je vandaag logde.",
    ),
    LEFT_PROTEIN("Protein {0} of {1} g, counting what you logged today.", "Eiwit {0} van {1} g, met wat je vandaag logde."),
    INGREDIENTS_FOR("Ingredients for {0}", "Ingrediënten voor {0}"),
    ONE_SERVING_FEWER("One serving fewer", "Eén portie minder"),
    ONE_SERVING_MORE("One serving more", "Eén portie meer"),
    DEAL_AT("{0} at {1}", "{0} bij {1}"),
    LINE_NOT_COUNTED("Not counted: no food is linked to it.", "Niet meegeteld: er is geen voedingsmiddel aan gekoppeld."),
    LOG_IT_NOW("Log it now", "Nu loggen"),
    SERVING_LOGGED("Logged one serving of {0}.", "Eén portie {0} gelogd."),
    LOG_FAILED("Could not log the serving: {0}", "Kon de portie niet loggen: {0}"),
    OFFER_EXCLUDED("Noted: {0} is not {1}.", "Genoteerd: {0} is geen {1}."),
    EXCLUDE_FAILED("Could not save that: {0}", "Kon dat niet opslaan: {0}"),
    // A recipe's page with its menu (issue 535, docs/design/recipes-ux/Recipe.dc.html).
    EDIT("Edit", "Bewerken"),
    MORE_FOR_RECIPE("More for this recipe", "Meer voor dit recept"),
    DUPLICATE("Duplicate", "Dupliceren"),
    DUPLICATE_DETAIL("A copy of your own to change", "Een eigen kopie om aan te passen"),
    COOK_DETAIL("One step a screen, the screen stays on", "Eén stap per scherm, het scherm blijft aan"),
    NOT_A_MEAL("Not a meal", "Geen maaltijd"),
    NOT_A_MEAL_DETAIL("A sauce or a side: keep it out of This week", "Een saus of bijgerecht: niet in Deze week"),
    A_MEAL("A meal after all", "Toch een maaltijd"),
    A_MEAL_DETAIL("Back in This week, ranked by its offers", "Weer in Deze week, op zijn aanbiedingen"),
    DELETE_DETAIL(
        "Can be undone. A recipe from the bank goes back to the bank.",
        "Kan ongedaan gemaakt worden. Een recept uit de receptenbank gaat terug naar de receptenbank.",
    ),
    COPY_MADE("Copy made, open here", "Kopie gemaakt, hier geopend"),
    DELETED_ONE("Deleted {0}", "{0} verwijderd"),
    YOUR_RATING("Your rating", "Jouw beoordeling"),
    RATE_IT("Rate it", "Beoordeel het"),
    COOK_ONE_STEP("Cook: one step a screen", "Koken: één stap per scherm"),
    NOW_NOT_A_MEAL("“{0}” stays out of This week", "“{0}” staat niet meer in Deze week"),
    NOW_A_MEAL("“{0}” is a meal again", "“{0}” is weer een maaltijd"),
    KIND_FAILED("Could not change it: {0}", "Wijzigen is niet gelukt: {0}"),
    COPY_FAILED("Could not copy: {0}", "Kopiëren is niet gelukt: {0}"),
    RESTORE_FAILED("Could not bring it back: {0}", "Terugzetten is niet gelukt: {0}"),
    COPY_ONE("Copy one of mine", "Een van mijn recepten kopiëren"),
    COPY_ONE_DETAIL("Start from a recipe you have and change it.", "Begin bij een recept dat je hebt en pas het aan."),
    NOTHING_TO_COPY("You have no recipes of your own to copy yet.", "Je hebt nog geen eigen recepten om te kopiëren."),

    // --- The Recipes tab's three parts, the list of my recipes, the bank and the New recipe sheet (issue 533)
    PART_WEEK("This week", "Deze week"),
    PART_MINE("My recipes", "Mijn recepten"),
    PART_MINE_COUNT("My recipes\u00A0·\u00A0{0}", "Mijn recepten\u00A0·\u00A0{0}"),
    // The same word in Dutch: "Receptenbank" does not fit a third of the narrowest phone.
    PART_BANK("Bank", "Bank"),
    PART_BANK_COUNT("Bank\u00A0·\u00A0{0}", "Bank\u00A0·\u00A0{0}"),
    SEARCH_MINE("Search a name, an ingredient or a tag", "Zoek op naam, ingrediënt of label"),
    FILTER_ALL("All", "Alle"),
    FILTER_ON_OFFER("On offer\u00A0·\u00A0{0}", "In de aanbieding\u00A0·\u00A0{0}"),
    FILTER_MEALS("Meals", "Maaltijden"),
    FILTER_TO_CHECK("To check\u00A0·\u00A0{0}", "Na te kijken\u00A0·\u00A0{0}"),
    ROW_FACTS("{0} kcal · {1} g protein", "{0} kcal · {1} g eiwit"),
    ROW_NOT_A_MEAL("not a meal", "geen maaltijd"),
    SAVE_EACH("Save {0}", "Bespaar {0}"),
    NO_SERVINGS("No number of servings", "Geen aantal porties"),
    HOLD_TO_SELECT("Hold a recipe to select several.", "Houd een recept vast om er meerdere te selecteren."),
    BANK_FROM_OWN(
        "From your cooking site, synced {0}. A recipe you add becomes your own copy.",
        "Van je kookwebsite, gesynchroniseerd {0}. Een recept dat je toevoegt wordt je eigen versie.",
    ),
    BANK_FROM_SERVER(
        "From this server's cooking site, synced {0}. A recipe you add becomes your own copy.",
        "Van de kookwebsite van deze server, gesynchroniseerd {0}. Een recept dat je toevoegt wordt je eigen versie.",
    ),
    BANK_NOT_SYNCED(
        "From your cooking site, not synced yet. A recipe you add becomes your own copy.",
        "Van je kookwebsite, nog niet gesynchroniseerd. Een recept dat je toevoegt wordt je eigen versie.",
    ),
    SYNC_NOW("Sync", "Synchroniseren"),
    ADDED("Added", "Toegevoegd"),
    PRESS_TO_READ("Press a recipe to read it before adding.", "Druk op een recept om het te lezen voor je het toevoegt."),
    TYPE_IT("Type it", "Zelf typen"),
    TYPE_IT_DETAIL(
        "Start empty. One line per ingredient, such as “400 ml coconut milk”.",
        "Begin leeg. Eén regel per ingrediënt, zoals “400 ml kokosmelk”.",
    ),

    // --- Paste a recipe (issue 536)
    PASTE_RECIPE("Paste a recipe", "Recept plakken"),
    PASTE_RECIPE_DETAIL(
        "Text from anywhere, or a link. The name, servings, ingredients and steps are read from it.",
        "Tekst van waar dan ook, of een link. De naam, porties, ingrediënten en stappen worden eruit gelezen.",
    ),
    PASTE_INTRO(
        "Paste the text of a recipe, or a link to it. Nothing is saved until you have checked it.",
        "Plak de tekst van een recept, of een link ernaar. Er wordt niets bewaard tot je het hebt nagekeken.",
    ),
    PASTE_FIELD("The recipe's text", "De tekst van het recept"),
    TYPE_IT_INSTEAD("Type it instead", "Liever zelf typen"),
    READ_IT("Read it", "Inlezen"),
    PASTE_NO_INGREDIENTS(
        "No ingredients were found in the text: all of it is in the steps.",
        "Er zijn geen ingrediënten in de tekst gevonden: alles staat bij de stappen.",
    ),

    // --- A link in "Paste a recipe" (issue 537)
    LINK_READING("Reading the page…", "De pagina wordt gelezen…"),
    LINK_NO_RECIPE(
        "This page does not publish its recipe in a form the app can read. Paste the recipe's text instead.",
        "Deze pagina geeft het recept niet in een vorm die de app kan lezen. Plak in plaats daarvan de tekst van het recept.",
    ),
    LINK_NOT_READ(
        "This page could not be read. Paste the recipe's text instead.",
        "Deze pagina kon niet worden gelezen. Plak in plaats daarvan de tekst van het recept.",
    ),
    LINK_NOT_HTTPS(
        "Only links starting with https:// are read. Paste the recipe's text instead.",
        "Alleen links die met https:// beginnen worden gelezen. Plak in plaats daarvan de tekst van het recept.",
    ),
    LINK_OFF(
        "Links are not read on this server. Paste the recipe's text instead.",
        "Links worden op deze server niet gelezen. Plak in plaats daarvan de tekst van het recept.",
    ),
    LINK_BUSY(
        "Too many links in a short time. Try again in a few minutes, or paste the recipe's text.",
        "Te veel links kort na elkaar. Probeer het over een paar minuten opnieuw, of plak de tekst van het recept.",
    ),
    LINK_FAILED(
        "Could not read the link: {0}. Paste the recipe's text instead.",
        "De link lezen is niet gelukt: {0}. Plak in plaats daarvan de tekst van het recept.",
    ),

    // --- Ask Claude or ChatGPT (issue 539): the sheet's row, the screen with the request, and the request itself
    ASK_ASSISTANT("Ask Claude or ChatGPT", "Vraag het Claude of ChatGPT"),
    ASK_ASSISTANT_DETAIL(
        "Share a request with your chat app. The recipe you copy from its answer opens here.",
        "Deel een vraag met je chat-app. Het recept dat je uit het antwoord kopieert, opent hier.",
    ),
    ASK_ASSISTANT_DETAIL_BROWSER(
        "Copy a request into your chat app, then paste the recipe from its answer.",
        "Kopieer een vraag naar je chat-app en plak daarna het recept uit het antwoord.",
    ),
    ASK_INTRO(
        "Share this with Claude or ChatGPT and add what you feel like eating. Copy the recipe from the answer and come back: it opens here, not saved yet.",
        "Deel dit met Claude of ChatGPT en vul aan waar je zin in hebt. Kopieer het recept uit het antwoord en kom terug: het opent hier, nog niet bewaard.",
    ),
    ASK_INTRO_BROWSER(
        "Share or copy this to Claude or ChatGPT and add what you feel like eating. Copy the recipe from the answer and paste it with “Paste a recipe”.",
        "Deel of kopieer dit naar Claude of ChatGPT en vul aan waar je zin in hebt. Kopieer het recept uit het antwoord en plak het met “Recept plakken”.",
    ),
    // Which of the week's offers the request lists (issue 573): the card's title, its three choices, and the line under them.
    // The Dutch choices are short words, so that the three fit side by side on a narrow phone with large text.
    ASK_OFFERS_TITLE("This week's offers in the request", "Aanbiedingen van deze week in de vraag"),
    ASK_OFFERS_MINE("Foods I use", "Wat ik gebruik"),
    ASK_OFFERS_ALL("All offers", "Alles"),
    ASK_OFFERS_NONE("None", "Geen"),
    ASK_OFFERS_MINE_LINE("Offers on foods your recipes use, at your stores: {0} this week.", "Aanbiedingen op wat je recepten gebruiken, bij je winkels: {0} deze week."),
    ASK_OFFERS_MINE_NONE("No offers on foods your recipes use at your stores this week.", "Deze week geen aanbiedingen op wat je recepten gebruiken bij je winkels."),
    ASK_OFFERS_ALL_LINE("Every offer at your stores, the biggest savings first: {0} of {1} this week.", "Alle aanbiedingen bij je winkels, de grootste besparing eerst: {0} van {1} deze week."),
    ASK_OFFERS_ALL_EVERY("Every offer at your stores, the biggest savings first: {0} this week.", "Alle aanbiedingen bij je winkels, de grootste besparing eerst: {0} deze week."),
    ASK_OFFERS_ALL_FAILED("The offers could not be loaded, so there is no request with them yet.", "De aanbiedingen konden niet worden geladen, dus er is nog geen vraag met aanbiedingen."),
    ASK_OFFERS_ALL_NONE("No offers at your stores this week.", "Deze week geen aanbiedingen bij je winkels."),
    ASK_OFFERS_NONE_LINE("No offers: the request holds your servings and targets only.", "Geen aanbiedingen: de vraag bevat alleen je porties en doelen."),
    ASK_COPY("Copy the request", "Vraag kopiëren"),
    ASK_SHARE("Share", "Delen"),
    ASK_COPIED("The request is copied.", "De vraag is gekopieerd."),
    ASK_COPY_FAILED(
        "The request could not be copied: select the text and copy it.",
        "De vraag kon niet worden gekopieerd: selecteer de tekst en kopieer die.",
    ),
    ASK_LOAD_FAILED("Could not load what the request needs", "Kon niet laden wat de vraag nodig heeft"),
    ASK_OPENING(
        "Please suggest a recipe for me. Below I say what I feel like eating; ask me if something is unclear.",
        "Stel een recept voor me voor. Hieronder zeg ik waar ik zin in heb; vraag het als iets niet duidelijk is.",
    ),
    ASK_TARGETS(
        "- My targets per day are {0}. A serving should fit in them as one of the day's meals.",
        "- Mijn doelen per dag zijn {0}. Een portie moet daarin passen als een van de maaltijden van de dag.",
    ),
    ASK_TARGET_PROTEIN("{0} g protein", "{0} g eiwit"),
    ASK_TARGET_FIBRE("{0} g fibre", "{0} g vezels"),
    ASK_TARGET_CARBS("{0} g carbs", "{0} g koolhydraten"),
    ASK_TARGET_FAT("{0} g fat", "{0} g vet"),
    ASK_OFFERS(
        "- Use some of this week's offers at my stores where they suit the dish:",
        "- Gebruik waar het bij het gerecht past iets van de aanbiedingen van deze week bij mijn winkels:",
    ),
    ASK_FORM(
        "- Give the recipe in a code block, in exactly this form, so that I can copy it into my meal planner app:",
        "- Geef het recept in een codeblok, precies in deze vorm, zodat ik het in mijn maaltijdplanner-app kan kopiëren:",
    ),
    ASK_FORM_NAME("<the dish's name>", "<de naam van het gerecht>"),
    ASK_FORM_MINUTES("<minutes>", "<minuten>"),
    ASK_FORM_INGREDIENT("<amount> <unit> <food>", "<hoeveelheid> <eenheid> <voedingsmiddel>"),
    ASK_FORM_STEP("<a step>", "<een stap>"),
    ASK_LINES(
        "- One ingredient a line: an amount, a unit and the food's plain name, such as “400 ml coconut milk”. No brands, and no kcal or other numbers: the app counts them itself.",
        "- Eén ingrediënt per regel: een hoeveelheid, een eenheid en de gewone naam van het voedingsmiddel, zoals “400 ml kokosmelk”. Geen merken, en geen kcal of andere getallen: die telt de app zelf.",
    ),
    ASK_LABELS(
        "- Keep the words MEAL PLANNER RECIPE, Name, Serves, Time, Ingredients and Steps as they are, whatever language you answer in.",
        "- Houd de woorden MEAL PLANNER RECIPE, Name, Serves, Time, Ingredients en Steps zoals ze zijn, in welke taal je ook antwoordt.",
    ),
    ASK_WISH("What I feel like eating:", "Waar ik zin in heb:"),
    ;
}

/** The texts of the recipe bank, lists, editor and cook mode that depend on a count, in English and Dutch. */
enum class RecipesPlural(
    override val englishOne: String,
    override val englishOther: String,
    override val dutchOne: String,
    override val dutchOther: String,
) : Plural {
    RATE_STARS("Rate {0} star", "Rate {0} stars", "Geef {0} ster", "Geef {0} sterren"),
    NEW_IN_BANK("{0} new recipe in the bank", "{0} new recipes in the bank", "{0} nieuw recept in de receptenbank", "{0} nieuwe recepten in de receptenbank"),
    ADDED_MANY("{0} recipe added", "{0} recipes added", "{0} recept toegevoegd", "{0} recepten toegevoegd"),
    REMOVED_MANY(
        "{0} recipe is back in the bank", "{0} recipes are back in the bank",
        "{0} recept staat weer in de receptenbank", "{0} recepten staan weer in de receptenbank",
    ),
    KEPT_MADE_IN_APP(
        "{0} recipe made or changed in the app stays: delete it from its page.", "{0} recipes made or changed in the app stay: delete them from their pages.",
        "{0} recept dat je in de app maakte of aanpaste blijft: verwijder het op de pagina van het recept.", "{0} recepten die je in de app maakte of aanpaste blijven: verwijder ze op de pagina van het recept.",
    ),
    NOT_COUNTED_INGREDIENTS(
        "{0} ingredient is not counted", "{0} ingredients are not counted",
        "{0} ingrediënt telt niet mee", "{0} ingrediënten tellen niet mee",
    ),
    TO_LINK_AFTER_ADDING(
        "{0} ingredient to link after adding", "{0} ingredients to link after adding",
        "{0} ingrediënt om te koppelen na het toevoegen", "{0} ingrediënten om te koppelen na het toevoegen",
    ),
    BANK_NO_MATCH_IN_SECTION(
        "No match for “{1}” in {2}; {0} in another section.", "No match for “{1}” in {2}; {0} in other sections.",
        "Niets gevonden voor “{1}” in {2}; {0} in een andere rubriek.", "Niets gevonden voor “{1}” in {2}; {0} in andere rubrieken.",
    ),
    EDITOR_ALL_COUNTED("{0} counted", "All {0} counted", "{0} meegeteld", "Alle {0} meegeteld"),
    EDITOR_NOT_COUNTED(
        "{0} line is not counted yet", "{0} lines are not counted yet",
        "{0} regel telt nog niet mee", "{0} regels tellen nog niet mee",
    ),
    EMPTY_GROUP_TITLE("Save without the empty group?", "Save without the empty groups?", "Opslaan zonder de lege groep?", "Opslaan zonder de lege groepen?"),
    EMPTY_GROUP_TEXT(
        "The group {1} has no ingredients, so it is not kept.", "The groups {1} have no ingredients, so they are not kept.",
        "De groep {1} heeft geen ingrediënten en wordt niet bewaard.", "De groepen {1} hebben geen ingrediënten en worden niet bewaard.",
    ),
    ASK_SERVINGS("- It is for {0} serving.", "- It is for {0} servings.", "- Het is voor {0} portie.", "- Het is voor {0} porties."),
    DINNERS_PICKED(
        "{0} dinner picked, no days attached", "{0} dinners picked, no days attached",
        "{0} diner gekozen, zonder dag", "{0} diners gekozen, zonder dag",
    ),
    ;
}
