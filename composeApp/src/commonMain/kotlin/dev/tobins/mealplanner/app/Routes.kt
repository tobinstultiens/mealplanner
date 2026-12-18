package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.app.recipes.RecipesPart
import dev.tobins.mealplanner.app.shopping.RowComparison
import dev.tobins.mealplanner.app.tracking.Shortcut
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Which screen is open, as the address of the page (`#/recipes/12`), so that a reload or a
 * shared link lands on the same screen. Only the browser keeps it (see [RouteStore]); Android
 * navigates as before and never writes a route.
 */
sealed interface Route {
    /** A tab of the bottom bar, with nothing opened over it. */
    data class TabRoute(val tab: Tab) : Route

    data class Recipe(val id: Long) : Route

    /** The recipe editor: [id] is the recipe being edited, null a new recipe. */
    data class RecipeEditor(val id: Long?) : Route

    /** "Paste a recipe" (issue 536): the field for a recipe's text, before the editor. */
    data object PasteRecipe : Route

    /** "Ask Claude or ChatGPT" (issue 539): the request to a chat assistant, before it is shared. */
    data object AskAssistant : Route

    /** The Recipes tab's part "My recipes": the list of every recipe of the account (issue 533). */
    data object MyRecipes : Route

    /** The Recipes tab's part "Bank": the cooking-site recipes to add to my recipes from. */
    data object Bank : Route

    /** The comparison of the stores' products of a word (issue 680), in front of the Shopping tab. */
    data object Compare : Route

    /** The scan in the shop (issue 709): the camera, then the scanned product and what beats it, in front of the Shopping tab. */
    data object Scan : Route

    data object Profile : Route
    data object Settings : Route

    /** The address fragment of this route, as [parseRoute] reads it back. */
    val hash: String
        get() = "#/" + when (this) {
            is TabRoute -> tab.slug
            is Recipe -> "recipes/$id"
            is RecipeEditor -> if (id == null) "recipes/new" else "recipes/$id/edit"
            PasteRecipe -> "recipes/paste"
            AskAssistant -> "recipes/ask"
            MyRecipes -> "recipes/mine"
            Bank -> "recipes/bank"
            Compare -> "shopping/compare"
            Scan -> "shopping/scan"
            Profile -> "profile"
            Settings -> "settings"
        }
}

/**
 * The route of an address fragment; an empty, unknown or malformed one is the diary. So is the address of a screen the app
 * no longer has (`#/plan`, `#/pantry`, `#/offers`, `#/mapping`, a meal's `#/meals/…`, issue 478), from a link or bookmark made
 * before.
 */
fun parseRoute(hash: String): Route {
    val parts = hash.removePrefix("#").trim('/').split('/')
    val id = parts.getOrNull(1)?.toLongOrNull()?.takeIf { it >= 0 }
    val route = when {
        parts.size == 1 -> Tab.entries.firstOrNull { it.slug == parts[0] }?.let { Route.TabRoute(it) }
            ?: when (parts[0]) {
                "profile" -> Route.Profile
                "settings" -> Route.Settings
                else -> null
            }
        parts[0] == "recipes" && parts.size == 2 && parts[1] == "new" -> Route.RecipeEditor(null)
        parts == listOf("recipes", "paste") -> Route.PasteRecipe
        parts == listOf("recipes", "ask") -> Route.AskAssistant
        parts == listOf("recipes", "mine") -> Route.MyRecipes
        parts == listOf("recipes", "bank") -> Route.Bank
        parts == listOf("shopping", "compare") -> Route.Compare
        parts == listOf("shopping", "scan") -> Route.Scan
        parts[0] == "recipes" && parts.size == 2 && id != null -> Route.Recipe(id)
        parts[0] == "recipes" && parts.size == 3 && parts[2] == "edit" && id != null -> Route.RecipeEditor(id)
        else -> null
    }
    return route ?: Route.TabRoute(Tab.TODAY)
}

/**
 * Everything that can be open at once: the tab and the screens opened over it, as [App]
 * keeps them. Several can be set together (the editor over a recipe), so
 * that going back lands where it would have before a reload.
 */
data class OpenScreens(
    val tab: Tab = Tab.TODAY,
    val recipeId: Long? = null,
    /** Null: no editor open. -1: a new recipe. Otherwise the recipe being edited. */
    val editing: Long? = null,
    val profile: Boolean = false,
    val settings: Boolean = false,
    /**
     * The part of the Recipes tab shown: this week's offers, my recipes or the bank (issue 533). It stays when another tab
     * is open, so that the Recipes tab comes back on it; a recipe opened from a part is in front of it.
     */
    val recipesPart: RecipesPart = RecipesPart.WEEK,
    /** The paste screen is open (issue 536), in front of the Recipes tab. */
    val pasting: Boolean = false,
    /** The request to a chat assistant is open (issue 539), in front of the Recipes tab. */
    val asking: Boolean = false,
    /** The comparison of the stores' products is open (issue 680), in front of the Shopping tab. */
    val comparing: Boolean = false,
    /**
     * The row of the shopping list the comparison was opened from (issue 683), whose food a product's sheet puts a product
     * on; null for the comparison opened by itself. The address does not name it: a reload opens the comparison by itself.
     */
    val comparingRow: RowComparison? = null,
    /**
     * The scan in the shop is open (issue 709), in front of the Shopping tab. A reload opens it at its camera again: the
     * barcode read is the screen's own to keep.
     */
    val scanning: Boolean = false,
) {
    /** The route of what is on screen: the same order of precedence as the screens are drawn in. */
    val route: Route
        get() = when {
            settings -> Route.Settings
            editing != null -> Route.RecipeEditor(editing.takeIf { it >= 0 })
            pasting -> Route.PasteRecipe
            asking -> Route.AskAssistant
            comparing -> Route.Compare
            scanning -> Route.Scan
            profile -> Route.Profile
            recipeId != null -> Route.Recipe(recipeId)
            tab == Tab.RECIPES && recipesPart == RecipesPart.MINE -> Route.MyRecipes
            tab == Tab.RECIPES && recipesPart == RecipesPart.BANK -> Route.Bank
            else -> Route.TabRoute(tab)
        }
}

/**
 * What is open when the diary is to show, whatever was in front of it: the Today tab and nothing over it. The one rule for
 * that, built from nothing so that a screen added to [OpenScreens] is closed unless it is named here; only what holds
 * typing not saved yet stays, when [keepTyping]: the recipe editor and the profile, which show again once what was opened
 * over them is left. The part of the Recipes tab is not a screen and stays.
 */
fun OpenScreens.backToTheDiary(keepTyping: Boolean): OpenScreens =
    OpenScreens(tab = Tab.TODAY, recipesPart = recipesPart, editing = editing.takeIf { keepTyping }, profile = profile && keepTyping)

/** The screens a route opens, with the tab it was opened from underneath for going back. */
fun Route.openScreens(): OpenScreens = when (this) {
    is Route.TabRoute -> OpenScreens(tab = tab)
    is Route.Recipe -> OpenScreens(tab = Tab.RECIPES, recipeId = id)
    is Route.RecipeEditor -> OpenScreens(tab = Tab.RECIPES, recipeId = id, editing = id ?: -1)
    Route.PasteRecipe -> OpenScreens(tab = Tab.RECIPES, pasting = true)
    Route.AskAssistant -> OpenScreens(tab = Tab.RECIPES, asking = true)
    Route.MyRecipes -> OpenScreens(tab = Tab.RECIPES, recipesPart = RecipesPart.MINE)
    Route.Bank -> OpenScreens(tab = Tab.RECIPES, recipesPart = RecipesPart.BANK)
    Route.Compare -> OpenScreens(tab = Tab.SHOPPING, comparing = true)
    Route.Scan -> OpenScreens(tab = Tab.SHOPPING, scanning = true)
    Route.Profile -> OpenScreens(tab = Tab.PROGRESS, profile = true)
    Route.Settings -> OpenScreens(settings = true)
}

/**
 * The fragment to show in the address while [screens] is open, or null to leave the address
 * alone: without a login every screen is replaced by the login in Settings, and the address
 * keeps the route asked for so that it is still there once logged in.
 */
fun addressFor(screens: OpenScreens, loggedIn: Boolean): String? = screens.route.hash.takeIf { loggedIn }

/** Where the browser keeps the open screen; Android has none. */
interface RouteStore {
    /** The address fragment now, `#/recipes/12` or empty. */
    fun read(): String

    /** Shows [hash] in the address without adding a history entry. */
    fun write(hash: String)

    /**
     * Calls [onChange] with the new address when the user typed or pasted one into the open page (or went back
     * to an entry that was made that way), not when the app itself changed it or the browser's Back and Forward
     * moved between the app's own entries (the back handlers answer those). Returns what stops it.
     */
    fun watch(onChange: (String) -> Unit): () -> Unit = {}
}

/** For platforms without addresses: the app always starts on the diary. */
object NoRoutes : RouteStore {
    override fun read(): String = ""

    override fun write(hash: String) = Unit
}

/**
 * What is open once [target] was asked for from outside (an address typed into the open page, a tapped notification): its
 * screens, with what holds typing not saved yet kept in front where it was open, since leaving it would lose that: the
 * recipe editor and the profile when [keepTyping] (some guard reports changes, see [UnsavedWork]), and the paste screen,
 * whose text always counts; leaving them shows [target]. The settings close, as on any route, and so does the request to
 * a chat assistant, which holds nothing typed (issue 539). A form with nothing unsaved is left like any other screen.
 */
fun OpenScreens.opening(target: OpenScreens, keepTyping: Boolean): OpenScreens =
    target.copy(
        editing = editing.takeIf { keepTyping } ?: target.editing,
        profile = profile && keepTyping || target.profile,
        pasting = pasting || target.pasting,
    )

/**
 * Screens asked for from outside the app while it starts or runs: a tapped notification on Android, or a shortcut on its icon. The platform keeps one
 * as long as its process and hands it each; [App] takes the one waiting when it starts, so that the first screen drawn is
 * the one asked for, and the later ones as they come. Only the last one asked for counts.
 */
class Openings {
    private val asked = Channel<Route>(Channel.CONFLATED)

    fun open(route: Route) {
        asked.trySend(route)
    }

    /** The one waiting, taken; null when none is. */
    fun take(): Route? = asked.tryReceive().getOrNull()

    /** Each one from now on, taken as it comes. */
    val requests: Flow<Route> = asked.receiveAsFlow()

    private val shortcuts = Channel<Shortcut>(Channel.CONFLATED)

    /** A shortcut on the app's icon was pressed (issue 526); the screen it names opens over the diary, after the login when there is none. */
    fun open(shortcut: Shortcut) {
        shortcuts.trySend(shortcut)
    }

    private var atStart: Shortcut? = null

    /**
     * A shortcut that started the activity (issue 526), for the [App] made with it to take. It does not go to
     * [shortcutRequests]: when the launcher clears the task with the app in front, the old screen is still collecting while the new one
     * starts, and would take it, to lose it with itself.
     */
    fun openAtStart(shortcut: Shortcut) {
        atStart = shortcut
    }

    /** The shortcut waiting, taken; null when none is. */
    fun takeShortcut(): Shortcut? = atStart?.also { atStart = null } ?: shortcuts.tryReceive().getOrNull()

    /** Each shortcut from now on, taken as it comes. */
    val shortcutRequests: Flow<Shortcut> = shortcuts.receiveAsFlow()
}
