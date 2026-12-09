package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.app.Msg

/** The texts of login, the profile and the settings, in English and Dutch side by side. */
enum class AccountsMsg(override val english: String, override val dutch: String) : Msg {
    // --- Settings: language
    LANGUAGE("Language", "Taal"),

    // --- "Not this ingredient" (issue 316)
    EXCLUSIONS_HINT(
        "Offers you said are not the ingredient they were matched to. They stay apart in later weeks and in other packs.",
        "Aanbiedingen waarvan je zei dat ze niet het ingrediënt zijn waar ze bij stonden. Ze blijven apart, ook in latere weken en andere verpakkingen.",
    ),
    EXCLUSIONS_NONE(
        "None yet. An offer on a recipe's page has “Not this ingredient”.",
        "Nog geen. Een aanbieding op de pagina van een recept heeft “Niet dit ingrediënt”.",
    ),
    EXCLUDED_FROM("{0} · not counted as {1}", "{0} · telt niet als {1}"),
    EXCLUSION_WAITING("not sent yet", "nog niet verstuurd"),
    TAKE_BACK("Take back", "Intrekken"),

    // --- Login screen
    APP_NAME("Meal planner", "Meal planner"),
    LOGGED_OUT_BY_USER("You are logged out.", "Je bent uitgelogd."),
    LOGGED_OUT_EXPIRED(
        "You were logged out: your login ran out or was ended. Log in again to carry on.",
        "Je bent uitgelogd: je inlog is verlopen of beëindigd. Log opnieuw in om verder te gaan.",
    ),
    LOGGED_OUT_NOT_RENEWED(
        "You were logged out: your login could not be renewed for a while, as the login server kept answering with an error. Log in again to carry on.",
        "Je bent uitgelogd: je inlog kon al een tijd niet worden verlengd, omdat de inlogserver steeds met een fout antwoordde. Log opnieuw in om verder te gaan.",
    ),

    // The server lets only its group in (issue 314); the first is all a person refused needs to know.
    LOGGED_OUT_NOT_ALLOWED(
        "This account may not use the meal planner yet. Ask the person who runs this server.",
        "Dit account mag de meal planner nog niet gebruiken. Vraag het aan degene die deze server beheert.",
    ),
    LOGGED_OUT_NO_GROUPS(
        "You were logged out: your login does not say which groups your account is in. Log in again; if this stays, ask the person who runs this server.",
        "Je bent uitgelogd: je inlog zegt niet in welke groepen je account zit. Log opnieuw in; blijft dit zo, vraag het dan aan degene die deze server beheert.",
    ),

    // Asked for an account on the login screen, and the owner has not decided yet (issue 314).
    LOGGED_OUT_WAITING("Your request is waiting for approval.", "Je aanvraag wacht op goedkeuring."),
    LOGGING_IN("Logging in…", "Inloggen…"),
    LOGIN_AT("Logs in at {0}", "Logt in bij {0}"),
    CHANGE_SERVER("Change server", "Andere server"),

    // --- Settings
    CARD_SERVER("Server", "Server"),
    SERVER_ADDRESS("Server address", "Serveradres"),
    SERVER_ADDRESS_HINT("For example https://mealplanner.example.nl", "Bijvoorbeeld https://mealplanner.example.nl"),
    CONNECTED("Connected to server {0}.", "Verbonden met server {0}."),
    TESTING("Testing…", "Testen…"),
    TEST_CONNECTION("Test connection", "Verbinding testen"),
    CANNOT_REACH("Cannot reach the server", "De server is niet bereikbaar"),
    CARD_ACCOUNT("Account", "Account"),
    LOGGED_IN_AS("Logged in as {0}.", "Ingelogd als {0}."),
    LOGGED_IN("Logged in.", "Ingelogd."),
    LOG_OUT("Log out", "Uitloggen"),
    LOG_IN("Log in", "Inloggen"),
    LOGIN_EXPLAIN(
        "Log in with your account on the server's login page (Authelia). Each account has its own recipes, diary and progress.",
        "Log in met je account op de inlogpagina van de server (Authelia). Elk account heeft zijn eigen recepten, dagboek en voortgang.",
    ),
    COULD_NOT_LOG_IN("Could not log in", "Inloggen is niet gelukt"),
    CARD_APPEARANCE("Appearance", "Weergave"),
    CARD_SHOPPING("Shopping", "Boodschappen"),
    SYSTEM_COLORS("Use system colours", "Systeemkleuren gebruiken"),
    SYSTEM_COLORS_HINT("Take the colours from your wallpaper.", "Neem de kleuren over van je achtergrond."),
    CARD_APP("App", "App"),
    VERSION("Version {0}", "Versie {0}"),
    CHECKING("Checking…", "Controleren…"),
    CHECK_UPDATES("Check for updates", "Controleren op updates"),
    LATEST_VERSION("You have the latest version.", "Je hebt de nieuwste versie."),

    // --- App updates and login errors made by the app itself
    LOGIN_NOT_STARTED("No login was started", "Er is geen inlog gestart"),
    LOGIN_ANSWER_MISMATCH("The login answer does not match the login that was started", "Het antwoord van de inlogpagina hoort niet bij de inlog die is gestart"),
    LOGIN_NO_CODE("The login answer has no code", "Het antwoord van de inlogpagina bevat geen code"),
    LOGIN_FAILED_STATUS("Logging in failed ({0})", "Inloggen is mislukt ({0})"),
    LOGIN_SETTINGS_STATUS("The server answered {0} for its login settings", "De server antwoordde met {0} op het ophalen van de inloginstellingen"),

    // --- Shopping
    SHOPS_SAVE_FAILED_TITLE("Could not save the stores", "Winkels opslaan is niet gelukt"),

    // --- Profile
    PROFILE_LOAD_FAILED("Could not load your profile", "Je profiel kon niet worden geladen"),
    WEIGHT_KG("Weight (kg)", "Gewicht (kg)"),
    HEIGHT_CM("Height (cm)", "Lengte (cm)"),
    AGE("Age", "Leeftijd"),
    MALE("Male", "Man"),
    FEMALE("Female", "Vrouw"),
    ACTIVITY("Activity", "Activiteit"),
    ACTIVITY_SEDENTARY("Mostly sitting", "Vooral zittend"),
    ACTIVITY_LIGHT("Light (1–3 workouts a week)", "Licht (1–3 keer sporten per week)"),
    ACTIVITY_MODERATE("Moderate (3–5 workouts)", "Gemiddeld (3–5 keer sporten)"),
    ACTIVITY_ACTIVE("Very active (6–7 workouts)", "Zeer actief (6–7 keer sporten)"),
    GOAL_PER_WEEK("Weight loss per week (kg, 0 to 1)", "Afvallen per week (kg, 0–1)"),
    DAILY_TARGETS("Daily targets", "Dagelijkse doelen"),
    FILL_IN("Fill in the fields above to see your targets.", "Vul de velden hierboven in om je doelen te zien."),
    MAINTENANCE(
        "You maintain your weight at about {0} kcal a day. Suggested: {1} kcal, {2} g protein, {3} g fibre.",
        "Je houdt je gewicht op ongeveer {0} kcal per dag. Voorstel: {1} kcal, {2} g eiwit, {3} g vezels.",
    ),
    OWN_TARGETS("Optional: use your own targets instead of the suggestion", "Optioneel: gebruik je eigen doelen in plaats van het voorstel"),
    CALORIES_PER_DAY("Calories per day", "Calorieën per dag"),
    PROTEIN_PER_DAY("Protein per day (g)", "Eiwit per dag (g)"),
    FIBRE_PER_DAY("Fibre per day (g)", "Vezels per dag (g)"),
    CARBS_PER_DAY("Carbs per day (g)", "Koolhydraten per dag (g)"),
    FAT_PER_DAY("Fat per day (g)", "Vet per dag (g)"),
    PROFILE_SAVED("Profile saved", "Profiel opgeslagen"),

    // --- Android: the notifications, their switches in Settings and the texts they post (issue 225)
    CARD_NOTIFICATIONS("Notifications", "Meldingen"),
    NOTIFICATIONS_INTRO(
        "Checked every few hours, as often as Android allows; nothing comes between 22:00 and 08:00.",
        "Een paar keer per dag bekeken, zo vaak als Android toestaat; tussen 22:00 en 08:00 komt er niets.",
    ),
    NOTIFICATIONS_BLOCKED("Android does not let the app post notifications.", "Android laat de app geen meldingen tonen."),
    NOTIFICATIONS_OPEN_SETTINGS("Open Android settings", "Android-instellingen openen"),

    // --- Android: weighings read from Health Connect (issue 506), the switch in Settings and the screen Health Connect asks for
    CARD_HEALTH_CONNECT("Health Connect", "Health Connect"),
    HEALTH_WEIGHT_TITLE("Read weight from Health Connect", "Gewicht uit Health Connect lezen"),
    HEALTH_WEIGHT_HINT(
        "Fills the days without a weighing with what your scale's app put in Health Connect, the first time from the last 30 days. A weight you typed is never changed, and nothing is written to Health Connect.",
        "Vult de dagen zonder weging met wat de app van je weegschaal in Health Connect zette, de eerste keer van de laatste 30 dagen. Een gewicht dat je zelf intypte verandert nooit, en er wordt niets naar Health Connect geschreven.",
    ),
    HEALTH_WEIGHT_REFUSED(
        "Health Connect does not let the app read weight. Allow it in Health Connect; until then typing a weight works as before.",
        "Health Connect laat de app geen gewicht lezen. Sta het toe in Health Connect; tot dan werkt een gewicht intypen zoals altijd.",
    ),
    HEALTH_WEIGHT_WHILE_OPEN(
        "Weighings are read only while the app is open, so a reminder can come before one from your scale is read.",
        "Wegingen worden alleen gelezen terwijl de app open is, dus een herinnering kan komen voordat een weging van je weegschaal is gelezen.",
    ),
    HEALTH_WEIGHT_OPEN_SETTINGS("Open Health Connect", "Health Connect openen"),
    HEALTH_WEIGHT_MISSING(
        "Health Connect is not available on this phone. Typing a weight works as before.",
        "Health Connect is niet beschikbaar op deze telefoon. Een gewicht intypen werkt zoals altijd.",
    ),
    HEALTH_RATIONALE_TITLE("Weight from Health Connect", "Gewicht uit Health Connect"),
    HEALTH_RATIONALE_TEXT(
        "The app reads your weight from Health Connect, only to fill a day that has no weighing yet. It writes nothing to Health Connect, and your weight goes nowhere but to your own server.",
        "De app leest je gewicht uit Health Connect, alleen om een dag zonder weging aan te vullen. Er wordt niets naar Health Connect geschreven, en je gewicht gaat nergens heen behalve naar je eigen server.",
    ),
    ;
}
