package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.app.Msg

/** The texts of the progress screen and the logged foods, in English and Dutch side by side. */
enum class TrackingMsg(override val english: String, override val dutch: String) : Msg {
    // --- Tabs
    TAB_PROGRESS("Progress", "Voortgang"),

    // --- Foods logged as eaten outside the plan (issue 362)
    // The food screen's bar has one line, which must fit at the largest font.
    LOG_CHANGE_FOOD_TITLE("Change food", "Wijzig eten"),

    // --- Progress
    WEIGHT_LOAD_FAILED("Could not load your weight log", "Je gewichtslogboek kon niet worden geladen"),
    TODAYS_WEIGHT("Today's weight, kg", "Gewicht vandaag, kg"),
    WEIGH_HINT(
        "Weigh yourself at the same time each day, for example after getting up. After two weeks the trend shows whether the calorie target fits.",
        "Weeg jezelf elke dag op hetzelfde moment, bijvoorbeeld na het opstaan. Na twee weken zie je aan de trend of je caloriedoel past.",
    ),
    TARGET_NOW("Calorie target is now {0} kcal", "Je caloriedoel is nu {0} kcal"),
    TARGET_CHANGE_FAILED("Could not change the target", "Het doel kon niet worden aangepast"),
    WEIGHING_REMOVED("Weigh-in of {0} removed", "Meting van {0} verwijderd"),
    WEIGHT_KEPT(
        "Your last weigh-in is removed. Your profile keeps the weight it has now: if a mistyped weigh-in set it, correct it on the profile.",
        "Je laatste meting is verwijderd. Je profiel houdt het gewicht dat het nu heeft: als een verkeerd getypte meting het zette, verbeter het dan in je profiel.",
    ),
    WEIGHINGS("Weighings", "Metingen"),
    WEIGHING_ROW("{0}  ·  trend {1}", "{0}  ·  trend {1}"),
    TREND_WEIGHT("Trend weight", "Trendgewicht"),
    RATE_LATER("A weekly rate appears after two weeks of regular weighings.", "Het weekelijkse tempo verschijnt na twee weken regelmatig wegen."),
    SUGGESTION_LOSS(
        "Your goal is {0} kg a week, and the trend shows a loss of {1} kg a week. Changing the target from {2} to {3} kcal should close the gap.",
        "Je doel is {0} kg per week en de trend laat een afname van {1} kg per week zien. Pas je doel aan van {2} naar {3} kcal om het verschil te dichten.",
    ),
    SUGGESTION_GAIN(
        "Your goal is {0} kg a week, and the trend shows a gain of {1} kg a week. Changing the target from {2} to {3} kcal should close the gap.",
        "Je doel is {0} kg per week en de trend laat een toename van {1} kg per week zien. Pas je doel aan van {2} naar {3} kcal om het verschil te dichten.",
    ),
    USE_KCAL("Use {0} kcal", "Gebruik {0} kcal"),
    NOT_NOW("Not now", "Niet nu"),
    RATE_DOWN("{0} kg down", "{0} kg lichter"),
    RATE_UP("{0} kg up", "{0} kg zwaarder"),
    A_WEEK(" a week", " per week"),
    RATE_OVER("over the last 2 weeks", "over de afgelopen 2 weken"),
    CHART_CAPTION("Grey dots are weigh-ins, the green line is the trend.", "Grijze stippen zijn metingen, de groene lijn is de trend."),
    CHART_DESCRIPTION("Weight: the trend goes from {0} to {1}", "Gewicht: de trend gaat van {0} naar {1}"),
    WEEK_TITLE("This week, kcal a day", "Deze week, kcal per dag"),
    TARGET_LINE("line = {0} target", "lijn = {0} doel"),
    WEEK_LOAD_FAILED("Could not load this week", "Deze week kon niet worden geladen"),
    AVG_KCAL("kcal", "kcal"),
    AVG_PROTEIN("protein", "eiwit"),
    AVG_FIBRE("fibre", "vezels"),
    AVG_WITH_TARGET("{0}, of {1}", "{0}, van {1}"),
    AVERAGES_ONE("Average of the one full day. Today counts once it is over.", "Gemiddelde van de ene volle dag. Vandaag telt mee als hij voorbij is."),
    AVERAGES_MANY("Averages of the {0} full days. Today counts once it is over.", "Gemiddelden van de {0} volle dagen. Vandaag telt mee als hij voorbij is."),
    AVERAGES_NONE("No full day yet. Today counts once it is over.", "Nog geen volle dag. Vandaag telt mee als hij voorbij is."),
    TARGET_TITLE("Target", "Doel"),
    ADVICE_ON_GOAL("The trend matches your goal.", "De trend past bij je doel."),
    ADVICE_KEEP("Keep {0} kcal.", "Houd {0} kcal aan."),
    ADVICE_LATER(
        "The advice on your target appears after two weeks of regular weighings.",
        "Het advies over je doel verschijnt na twee weken regelmatig wegen.",
    ),
    CHANGE_TARGETS("Change goal and targets", "Pas doel en streefwaarden aan"),
    CHART_SELECTED("{0}: weighed {1}, trend {2}", "{0}: gewogen {1}, trend {2}"),
    // --- The diary (issue 466)
    TAB_DIARY("Diary", "Dagboek"),
    DIARY_LOAD_FAILED("Could not load your diary", "Je dagboek kon niet worden geladen"),
    LOG_FOOD("Log food", "Eten loggen"),
    KCAL_LEFT("kcal left", "kcal over"),
    KCAL_OVER("kcal over", "kcal te veel"),
    KCAL_EATEN_LABEL("kcal eaten", "kcal gegeten"),
    EATEN_OF("{0} of {1} kcal eaten", "{0} van {1} kcal gegeten"),
    EATEN_ONLY("{0} kcal eaten", "{0} kcal gegeten"),
    NUTRIENT_PROTEIN("Protein", "Eiwit"),
    NUTRIENT_FIBRE("Fibre", "Vezels"),
    NUTRIENT_CARBS("Carbs", "Koolhydraten"),
    NUTRIENT_FAT("Fat", "Vet"),
    NUTRIENT_OF("{0} / {1} g", "{0} / {1} g"),
    NUTRIENT_ONLY("{0} g", "{0} g"),
    EMPTY_DAY("Nothing logged on this day yet.", "Nog niets gelogd op deze dag."),
    NO_TIME_GROUP("No time", "Zonder tijd"),
    GROUP_ONE_FOOD("1 food", "1 product"),
    GROUP_FOODS("{0} foods", "{0} producten"),
    GROUP_NUMBERS("{0} kcal · {1} g protein", "{0} kcal · {1} g eiwit"),
    ENTRY_KCAL("{0} kcal", "{0} kcal"),
    ENTRY_TITLE("Change entry", "Invoer wijzigen"),
    ENTRY_TIME("Time (hh:mm)", "Tijd (uu:mm)"),
    ENTRY_AMOUNT("Amount ({0})", "Hoeveelheid ({0})"),
    ;
}
