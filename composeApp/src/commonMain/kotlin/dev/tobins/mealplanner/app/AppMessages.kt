package dev.tobins.mealplanner.app

/** The texts of the app's shell: the tabs, notifications, updates and the web client's last resort, in English and Dutch side by side. */
enum class AppMsg(override val english: String, override val dutch: String) : Msg {
    // --- Common
    REFRESH_FAILED_KEPT("Could not refresh. Showing what was loaded before.", "Vernieuwen lukte niet. Dit is wat eerder is geladen."),

    // --- Meal slots (lower case, capitalised by the caller for titles) and shop sections
    SLOT_BREAKFAST("breakfast", "ontbijt"),
    SLOT_LUNCH("lunch", "lunch"),
    SLOT_DINNER("dinner", "avondeten"),
    SLOT_SNACK("snack", "tussendoortje"),
    SECTION_FRUIT_VEG("Fruit and vegetables", "Groente en fruit"),
    SECTION_BREAD("Bread", "Brood"),
    SECTION_DELI("Cold meats and cheese", "Vleeswaren en kaas"),
    SECTION_SAUCES("Sauces, spices and oil", "Sauzen, kruiden en olie"),
    SECTION_MEAT("Meat", "Vlees"),
    SECTION_FISH("Fish", "Vis"),
    SECTION_VEGETARIAN("Vegetarian and plant-based", "Vegetarisch en plantaardig"),
    SECTION_DAIRY("Dairy and eggs", "Zuivel en eieren"),
    SECTION_READY_MEALS("Ready meals and salads", "Kant-en-klaar en salades"),
    SECTION_WORLD("Pasta, rice and world foods", "Pasta, rijst en wereldkeuken"),
    SECTION_TINS("Tins and jars", "Blik en pot"),
    SECTION_BREAKFAST("Breakfast and spreads", "Ontbijt en beleg"),
    SECTION_BAKING("Baking", "Bakken"),
    SECTION_SNACKS("Snacks and sweets", "Snacks en snoep"),
    SECTION_DRINKS("Drinks", "Drinken"),
    SECTION_FROZEN("Frozen", "Diepvries"),
    SECTION_NON_FOOD("Household and non-food", "Huishouden en non-food"),
    SECTION_OTHER("Other", "Overig"),

    // --- Tabs
    TAB_TODAY("Today", "Vandaag"),
    TAB_SHOPPING("Shopping", "Boodschappen"),

    // --- Settings: language
    LANGUAGE_SYSTEM("System", "Systeem"),
    LANGUAGE_ENGLISH("English", "English"),
    LANGUAGE_DUTCH("Nederlands", "Nederlands"),

    // --- Settings: theme; shopping: views and progress
    THEME_SYSTEM("System", "Systeem"),
    THEME_LIGHT("Light", "Licht"),
    THEME_DARK("Dark", "Donker"),

    // --- App shell and login
    YOUR_ACCOUNT("your account", "je account"),
    LOGIN_START_FAILED("Could not start the login: {0}", "Kon het inloggen niet starten: {0}"),

    // --- Settings
    CHECK_FAILED("Could not check: {0}", "Controleren is niet gelukt: {0}"),

    // --- App updates and login errors made by the app itself
    GITHUB_ANSWERED("GitHub answered {0}", "GitHub antwoordde met {0}"),
    UPDATE_AVAILABLE("Version {0} is available", "Versie {0} is beschikbaar"),
    UPDATE_EXPLAIN(
        "You have {0}. The update downloads and then asks Android to install it.",
        "Je hebt {0}. De update wordt gedownload en daarna vraagt Android of je hem wilt installeren.",
    ),
    WHATS_NEW("What's new", "Wat is er nieuw"),
    UPDATE("Update", "Bijwerken"),
    LATER("Later", "Later"),

    // --- Profile
    WEIGHT("Weight", "Gewicht"),
    HEIGHT("Height", "Lengte"),
    GOAL("Weight loss per week", "Gewichtsverlies per week"),
    PROBLEM_RANGE("{0} must be between {1} and {2}", "{0} moet tussen {1} en {2} liggen"),

    // --- Android: the download of an update (toasts)
    DOWNLOADING_VERSION("Downloading version {0}…", "Versie {0} wordt gedownload…"),
    DOWNLOAD_FAILED("The download failed; try again from Settings.", "Het downloaden is mislukt; probeer het opnieuw via Instellingen."),

    // --- Android: the notifications, their switches in Settings and the texts they post (issue 225)
    NOTIFY_UPDATE("App update", "App-update"),
    NOTIFY_UPDATE_HINT("When a new version is out", "Als er een nieuwe versie is"),
    NOTIFY_WEIGH_IN("Weigh-in", "Wegen"),
    NOTIFY_WEIGH_IN_HINT("When the last weigh-in is a week old", "Als je laatste meting een week oud is"),
    UPDATE_NOTIFICATION_TITLE("Meal planner {0} is available", "Meal planner {0} is beschikbaar"),
    UPDATE_NOTIFICATION_TEXT("Tap to update.", "Tik om bij te werken."),
    WEIGH_IN_NOTIFICATION_TITLE("Time for a weigh-in", "Tijd om te wegen"),

    // --- The web client's last resort and its own wording (browser, not phone)
    CRASH_TITLE("Something went wrong", "Er ging iets mis"),
    CRASH_TEXT(
        "The app stopped working. Reloading the page usually fixes it. Nothing was sent anywhere.",
        "De app werkt niet meer. De pagina opnieuw laden lost het meestal op. Er is niets verstuurd.",
    ),
    CRASH_RELOAD("Reload", "Opnieuw laden"),
    ;
}

/** The texts of the app's shell that depend on a count, in English and Dutch. */
enum class AppPlural(
    override val englishOne: String,
    override val englishOther: String,
    override val dutchOne: String,
    override val dutchOther: String,
) : Plural {
    LAST_WEIGH_IN("The last one was {0} day ago", "The last one was {0} days ago", "De vorige was {0} dag geleden", "De vorige was {0} dagen geleden"),
}
