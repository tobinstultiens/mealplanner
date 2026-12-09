package dev.tobins.mealplanner.app.prices

import dev.tobins.mealplanner.app.Msg

/** The texts of "not this ingredient", in English and Dutch side by side. */
enum class PricesMsg(override val english: String, override val dutch: String) : Msg {
    // --- "Not this ingredient" (issue 316)
    EXCLUDED("“{0}” at {1} no longer counts as {2}", "“{0}” van {1} telt niet meer als {2}"),
    TAKEN_BACK("“{0}” at {1} counts as {2} again", "“{0}” van {1} telt weer als {2}"),
    EXCLUSION_FAILED("Could not save “Not this ingredient”: {0}", "“Niet dit ingrediënt” opslaan is niet gelukt: {0}"),
    ;
}
