package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LoadState
import dev.tobins.mealplanner.app.ScreenMemory
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.load

/**
 * The bank as a screen that only offers it (the Recipes tab, the recipe picker) knows it: the recipes of the cooking site
 * not added yet, kept in [ScreenMemory] under `bank` so that the bank screen starts from them. Null until they are known,
 * and for good on a server from before the bank, which then gets no "Browse the bank". A failed fetch keeps what was there.
 */
internal class BankOfferedState(private val server: RecipeBankServer, memory: ScreenMemory) {
    private val loaded = LoadState<List<RecipeSummary>>(memory, BANK_KEY)

    /** The recipes in the bank, or null when they are not known (yet) or there is no bank. */
    val offered: List<RecipeSummary>? get() = (loaded.value as? Load.Ready)?.value

    /** Fetches the bank; the screen runs it again when it has reason to think the bank changed. */
    suspend fun fetch() {
        (load { server.recipeBank() } as? Load.Ready)?.value?.let { loaded.value = Load.Ready(it) }
    }
}

/** The key under which the bank is kept in [ScreenMemory], by the bank screen and by whoever offers it. */
internal const val BANK_KEY = "bank"
