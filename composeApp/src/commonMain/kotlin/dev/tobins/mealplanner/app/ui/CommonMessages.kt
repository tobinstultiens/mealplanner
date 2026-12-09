package dev.tobins.mealplanner.app.ui

import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Plural

/** The texts of what more than one feature shows, and the building blocks (slots, buttons, common words), in English and Dutch side by side. */
enum class CommonMsg(override val english: String, override val dutch: String) : Msg {
    // --- Common
    BACK("Back", "Terug"),
    MORE("More", "Meer"),
    DETAILS("Details", "Details"),
    CLOSE("Close", "Sluiten"),
    LOADING("Loading…", "Laden…"),
    TRY_AGAIN("Try again", "Opnieuw proberen"),
    SERVER_SETTINGS("Server settings", "Serverinstellingen"),
    CANCEL("Cancel", "Annuleren"),
    SAVE("Save", "Opslaan"),
    ADD("Add", "Toevoegen"),
    REMOVE("Remove", "Verwijderen"),
    UNDO("Undo", "Ongedaan maken"),

    // --- Dates and times
    WHEN_TODAY("today {0}", "vandaag {0}"),
    WHEN_YESTERDAY("yesterday {0}", "gisteren {0}"),

    // --- Errors made by the app (the server's own messages are shown as they come)
    NO_CONNECTION("the server could not be reached", "de server is niet bereikbaar"),
    WENT_WRONG("something went wrong", "er ging iets mis"),
    UNREADABLE_ANSWER("the server's answer could not be read", "het antwoord van de server was niet te lezen"),

    // --- Nutrition
    KCAL_PROTEIN("{0} kcal · {1} g protein", "{0} kcal · {1} g eiwit"),
    KCAL_PROTEIN_FIBRE("{0} kcal · {1} g protein · {2} g fibre", "{0} kcal · {1} g eiwit · {2} g vezels"),

    // --- Formatted facts (recipes, offers)
    OFFER_WAS("(was {0})", "(was {0})"),
    ON_OFFER("on offer", "in de aanbieding"),
    NO_AMOUNTS_YET("No amounts yet", "Nog geen hoeveelheden"),
    MISSING_AMOUNTS("Missing amounts", "Hoeveelheden ontbreken"),

    // --- "Not this ingredient" (issue 316)
    NOT_THIS_INGREDIENT("Not this ingredient", "Niet dit ingrediënt"),

    // --- Settings
    SETTINGS("Settings", "Instellingen"),

    // --- Profile
    OPEN_PROFILE("Open profile", "Open profiel"),

    // --- Recipe editor
    NAME("Name", "Naam"),
    FOUND_NO_NUTRITION("No nutrition data", "Geen voedingswaarden"),
    EDITOR_ADD_FAILED("Could not add the food: {0}", "Het voedingsmiddel toevoegen is niet gelukt: {0}"),

    // --- A product with the values of its label and named portions (issue 351)
    SAVE_FAILED("Could not save: {0}", "Opslaan is niet gelukt: {0}"),

    // --- Errors made by the app (the server's own messages are shown as they come)
    SERVER_ANSWERED("The server answered {0} {1}", "De server antwoordde met {0} {1}"),
    UNKNOWN_ERROR("Unknown error", "Onbekende fout"),
    NO_ANSWER("The server did not answer in time", "De server antwoordde niet op tijd"),
    // A change that got no answer in time, which the server may still have made (issue 437): the page asked again.
    NO_ANSWER_SHOWS_SAVED("No answer from the server. This page shows what is saved now.", "Geen antwoord van de server. Deze pagina toont wat nu is opgeslagen."),
    NO_ANSWER_NOT_REFRESHED(
        "No answer from the server. The change may have been saved; this page could not be refreshed.",
        "Geen antwoord van de server. De wijziging is misschien toch opgeslagen; deze pagina kon niet worden vernieuwd.",
    ),
    // The same on a form or a dialog, which keeps what was typed rather than showing what the server has.
    NO_ANSWER_MAYBE_SAVED("No answer from the server. It may have been saved all the same.", "Geen antwoord van de server. Misschien is het toch opgeslagen."),

    // --- Progress
    PROFILE_AND_TARGETS("Profile and targets", "Profiel en doelen"),

    // --- Leaving a form with unsaved changes
    DISCARD_CHANGES_TITLE("Discard your changes?", "Wijzigingen weggooien?"),
    DISCARD_CHANGES_TEXT("What you changed has not been saved.", "Wat je hebt gewijzigd is nog niet opgeslagen."),
    KEEP_EDITING("Keep editing", "Blijven bewerken"),
    DISCARD("Discard", "Weggooien"),

    // --- Ingredients
    INGREDIENTS_LOAD_FAILED("Could not load ingredients", "De ingrediënten konden niet worden geladen"),
    ;
}

/** The texts of what more than one feature shows, and the building blocks (slots, buttons, common words) that depend on a count, in English and Dutch. */
enum class CommonPlural(
    override val englishOne: String,
    override val englishOther: String,
    override val dutchOne: String,
    override val dutchOther: String,
) : Plural {
    SERVINGS("{0} serving", "{0} servings", "{0} portie", "{0} porties"),

    /** For an amount that may be fractional: the count only picks the form, `{1}` is the amount as written (`1.5 pieces`). */
    PIECES_AMOUNT("{1} piece", "{1} pieces", "{1} stuk", "{1} stuks"),
    INGREDIENTS_TO_LINK("{0} ingredient to link", "{0} ingredients to link", "{0} ingrediënt om te koppelen", "{0} ingrediënten om te koppelen"),
    ;
}
