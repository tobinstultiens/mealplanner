package dev.tobins.mealplanner.app

import androidx.compose.runtime.saveable.SaverScope
import dev.tobins.mealplanner.app.recipes.RecipesPart
import dev.tobins.mealplanner.app.shopping.RowComparison
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutesTest {
    private val today = Route.TabRoute(Tab.TODAY)

    private val allRoutes = Tab.bar.map { Route.TabRoute(it) } + listOf(
        Route.Recipe(12), Route.RecipeEditor(12), Route.RecipeEditor(null), Route.MyRecipes, Route.Bank, Route.Profile, Route.Settings,
        Route.PasteRecipe, Route.AskAssistant, Route.Compare, Route.Scan,
    )

    @Test
    fun everyRouteReadsBackFromItsAddress() {
        allRoutes.forEach { assertEquals(it, parseRoute(it.hash), it.hash) }
        assertEquals("#/recipes/12", Route.Recipe(12).hash)
        assertEquals("#/recipes/bank", Route.Bank.hash)
        assertEquals("#/today", today.hash, "the diary keeps the address links to it were made with")
    }

    /**
     * Issue 683: the comparison opened from a row of the shopping list has the comparison's address; a reload or a route from
     * outside opens it by itself, and the row it was opened from is kept over a re-created activity.
     */
    @Test
    fun theComparisonOfARowHasTheComparisonsAddressAndTheRowIsKeptOverARecreatedActivity() {
        val row = RowComparison(12, "kipfilet")
        val fromRow = OpenScreens(tab = Tab.SHOPPING, comparing = true, comparingRow = row)
        assertEquals(Route.Compare, fromRow.route)
        assertEquals(OpenScreens(tab = Tab.SHOPPING, comparing = true), parseRoute(fromRow.route.hash).openScreens())
        assertNull(fromRow.opening(Route.Compare.openScreens(), keepTyping = false).comparingRow, "a route from outside is the comparison by itself")
        assertNull(fromRow.backToTheDiary(keepTyping = true).comparingRow)

        val saver = RowComparison.Saver
        val scope = SaverScope { true }
        val saved = with(saver) { scope.save(row) }!!
        assertEquals(row, saver.restore(saved))
        assertNull(saver.restore(with(saver) { scope.save(null) }!!))
    }

    /** Issue 533: the list of my recipes and the bank are parts of the Recipes tab, each with an address that survives a reload. */
    @Test
    fun myRecipesAndTheBankArePartsOfTheRecipesTabWithAnAddressEach() {
        val mine = OpenScreens(tab = Tab.RECIPES, recipesPart = RecipesPart.MINE)
        val bank = OpenScreens(tab = Tab.RECIPES, recipesPart = RecipesPart.BANK)
        assertEquals("#/recipes/mine", Route.MyRecipes.hash)
        assertEquals(mine, parseRoute("#/recipes/mine").openScreens())
        assertEquals(bank, parseRoute("#/recipes/bank").openScreens())
        assertEquals(OpenScreens(tab = Tab.RECIPES), parseRoute("#/recipes").openScreens(), "the tab's own address is this week")
        assertEquals("#/recipes/mine", addressFor(mine, loggedIn = true))
        assertEquals("#/recipes/bank", addressFor(bank, loggedIn = true))
        assertEquals("#/recipes", addressFor(OpenScreens(tab = Tab.RECIPES, recipesPart = RecipesPart.WEEK), loggedIn = true))
        // A recipe opened from a part is in front of it, and going back finds the part.
        assertEquals(Route.Recipe(8), bank.copy(recipeId = 8).route)
        assertEquals(Route.Recipe(8), mine.copy(recipeId = 8).route)
        // The part shown stays while another tab is open, which has its own address.
        assertEquals("#/shopping", addressFor(mine.copy(tab = Tab.SHOPPING), loggedIn = true))
        // `bank` and `mine` are no recipe numbers, and a recipe number is no part.
        assertEquals(Route.Recipe(7), parseRoute("#/recipes/7"))
        assertEquals(today, parseRoute("#/recipes/bank/extra"))
        assertEquals(today, parseRoute("#/recipes/mine/extra"))
    }

    /** Issue 536: "Paste a recipe" has an address of its own in front of the Recipes tab, and the editor goes before it. */
    @Test
    fun thePasteScreenHasAnAddressInFrontOfTheRecipesTab() {
        val pasting = OpenScreens(tab = Tab.RECIPES, pasting = true)
        assertEquals("#/recipes/paste", Route.PasteRecipe.hash)
        assertEquals(pasting, parseRoute("#/recipes/paste").openScreens())
        assertEquals("#/recipes/paste", addressFor(pasting, loggedIn = true))
        assertEquals("#/recipes/paste", addressFor(pasting.copy(recipesPart = RecipesPart.MINE), loggedIn = true))
        assertEquals(Route.RecipeEditor(null), pasting.copy(editing = -1).route)
        assertEquals(today, parseRoute("#/recipes/paste/extra"))
    }

    /** Issue 539: the request to a chat assistant has an address of its own in front of the Recipes tab; the editor a found answer opens goes before it. */
    @Test
    fun theRequestToAChatAssistantHasAnAddressInFrontOfTheRecipesTab() {
        val asking = OpenScreens(tab = Tab.RECIPES, asking = true)
        assertEquals("#/recipes/ask", Route.AskAssistant.hash)
        assertEquals(asking, parseRoute("#/recipes/ask").openScreens())
        assertEquals("#/recipes/ask", addressFor(asking.copy(recipesPart = RecipesPart.MINE), loggedIn = true))
        assertEquals(Route.RecipeEditor(null), asking.copy(editing = -1).route)
        assertEquals(today, parseRoute("#/recipes/ask/extra"))
    }

    /** Issue 680: the comparison of the stores' products has an address of its own in front of the Shopping tab, and closes for the diary. */
    @Test
    fun theComparisonHasAnAddressInFrontOfTheShoppingTab() {
        val comparing = OpenScreens(tab = Tab.SHOPPING, comparing = true)
        assertEquals("#/shopping/compare", Route.Compare.hash)
        assertEquals(comparing, parseRoute("#/shopping/compare").openScreens())
        assertEquals("#/shopping/compare", addressFor(comparing, loggedIn = true))
        assertEquals(OpenScreens(tab = Tab.TODAY), comparing.backToTheDiary(keepTyping = true))
        assertEquals(today, parseRoute("#/shopping/compare/extra"))
    }

    /** Issue 709: the scan in the shop has an address of its own in front of the Shopping tab, and closes for the diary. */
    @Test
    fun theScanHasAnAddressInFrontOfTheShoppingTab() {
        val scanning = OpenScreens(tab = Tab.SHOPPING, scanning = true)
        assertEquals("#/shopping/scan", Route.Scan.hash)
        assertEquals(scanning, parseRoute("#/shopping/scan").openScreens())
        assertEquals("#/shopping/scan", addressFor(scanning, loggedIn = true))
        assertEquals(OpenScreens(tab = Tab.TODAY), scanning.backToTheDiary(keepTyping = true))
        assertEquals(today, parseRoute("#/shopping/scan/extra"))
    }

    @Test
    fun aSavedPartReadsBackByItsName() {
        RecipesPart.entries.forEach { assertEquals(it, RecipesPart.of(it.slug), it.slug) }
        assertEquals(RecipesPart.WEEK, RecipesPart.of("gone"))
        val saving = SaverScope { true }
        assertEquals("bank", with(RecipesPart.Saver) { saving.save(RecipesPart.BANK) })
        assertEquals(RecipesPart.MINE, RecipesPart.Saver.restore("mine"))
    }

    @Test
    fun anEmptyUnknownOrMalformedAddressIsToday() {
        listOf(
            "", "#", "#/", "#/nowhere", "#/recipes/abc", "#/recipes/-3", "#/recipes/12/delete",
            "#/recipes/12/edit/more", "#/today/extra", "recipes/12/%", "#//", "#/recipes/99999999999999999999",
        ).forEach { assertEquals(today, parseRoute(it), it) }
    }

    /** Issue 478: a link or bookmark to a screen the app no longer has opens the diary, not an error. */
    @Test
    fun theAddressOfARemovedScreenOpensTheDiary() {
        listOf(
            "#/plan", "plan", "#/pantry", "#/offers", "#/offers/prices", "#/mapping", "#/meals/2026-11-16/4/dinner",
        ).forEach { assertEquals(today, parseRoute(it), it) }
    }

    @Test
    fun aTrailingSlashAndAMissingHashAreTolerated() {
        assertEquals(Route.TabRoute(Tab.RECIPES), parseRoute("#/recipes"))
        assertEquals(Route.Recipe(7), parseRoute("#/recipes/7/"))
        assertEquals(Route.Recipe(7), parseRoute("/recipes/7"))
        assertEquals(Route.TabRoute(Tab.SHOPPING), parseRoute("shopping"))
    }

    @Test
    fun aRouteOpensTheScreensThatShowItAndShowsAsTheSameRoute() {
        allRoutes.forEach { assertEquals(it, it.openScreens().route, it.hash) }
    }

    @Test
    fun goingBackFromAReloadedScreenFindsTheScreenItWasOpenedFrom() {
        // The editor sits over its recipe, as when opened by hand; the profile over Progress.
        assertEquals(12L, Route.RecipeEditor(12).openScreens().recipeId)
        assertNull(Route.RecipeEditor(null).openScreens().recipeId)
        assertEquals(-1L, Route.RecipeEditor(null).openScreens().editing)
        assertEquals(Tab.PROGRESS, Route.Profile.openScreens().tab)
    }

    @Test
    fun theBottomBarHasTheDiaryRecipesShoppingAndProgressInThatOrder() {
        assertEquals(listOf(Tab.TODAY, Tab.RECIPES, Tab.SHOPPING, Tab.PROGRESS), Tab.bar)
        assertEquals(listOf("Diary", "Recipes", "Shopping", "Progress"), Tab.bar.map { it.label.english })
    }

    /** Issue 478: an installed app saved the open tab by its address, the Plan's `plan` among them; that one is the diary now. */
    @Test
    fun aSavedTabReadsBackByItsAddressAndThePlansIsTheDiary() {
        Tab.entries.forEach { assertEquals(it, Tab.of(it.slug), it.slug) }
        assertEquals(Tab.TODAY, Tab.of("plan"))
        assertEquals(Tab.TODAY, Tab.of(""))
        val saving = SaverScope { true }
        assertEquals("shopping", with(Tab.Saver) { saving.save(Tab.SHOPPING) })
        assertEquals(Tab.TODAY, Tab.Saver.restore("plan"))
    }

    @Test
    fun theAddressFollowsTheOpenScreenWhileLoggedIn() {
        assertEquals("#/recipes/5", addressFor(OpenScreens(tab = Tab.TODAY, recipeId = 5), loggedIn = true))
        assertEquals("#/shopping", addressFor(OpenScreens(tab = Tab.SHOPPING), loggedIn = true))
        // Settings is on top of everything else that is open.
        assertEquals("#/settings", addressFor(OpenScreens(recipeId = 5, settings = true), loggedIn = true))
    }

    @Test
    fun withoutALoginTheAddressIsLeftAloneSoTheRouteSurvivesTheLogin() {
        // Not logged in the app shows the login whatever the address says; the address must survive for later.
        assertNull(addressFor(OpenScreens(settings = true), loggedIn = false))
        assertNull(addressFor(OpenScreens(recipeId = 5), loggedIn = false))
        // The route asked for is still read as that route, to be shown after logging in.
        assertEquals(Route.Recipe(5), parseRoute("#/recipes/5"))
    }

    @Test
    fun androidHasNoAddressAndStartsOnToday() {
        assertEquals(today, parseRoute(NoRoutes.read()))
        NoRoutes.write("#/shopping")
        assertEquals("", NoRoutes.read())
    }

    @Test
    fun somethingAskedForFromOutsideKeepsWhatHoldsUnsavedTypingInFront() {
        val shopping = Route.TabRoute(Tab.SHOPPING).openScreens()
        assertEquals(shopping, OpenScreens(tab = Tab.RECIPES, recipeId = 4, recipesPart = RecipesPart.BANK, settings = true).opening(shopping, keepTyping = true), "the rest closes")
        val editing = OpenScreens(tab = Tab.RECIPES, recipeId = 4, editing = 4)
        assertEquals(OpenScreens(tab = Tab.SHOPPING, editing = 4), editing.opening(shopping, keepTyping = true))
        assertEquals(Route.RecipeEditor(4), editing.opening(shopping, keepTyping = true).route, "the editor stays in front")
        val profile = OpenScreens(tab = Tab.PROGRESS, profile = true)
        assertEquals(OpenScreens(tab = Tab.TODAY, recipeId = 7, profile = true), profile.opening(Route.Recipe(7).openScreens().copy(tab = Tab.TODAY), keepTyping = true))
        val pasting = OpenScreens(tab = Tab.RECIPES, pasting = true)
        assertEquals(Route.PasteRecipe, pasting.opening(shopping, keepTyping = true).route, "the paste screen's text stays in front")
        assertEquals(shopping, OpenScreens(tab = Tab.RECIPES, asking = true).opening(shopping, keepTyping = true), "the request holds nothing typed and closes")
    }

    @Test
    fun aFormWithNothingUnsavedIsLeftLikeAnyScreen() {
        val progress = Route.TabRoute(Tab.PROGRESS).openScreens()
        assertEquals(progress, OpenScreens(tab = Tab.RECIPES, editing = 4).opening(progress, keepTyping = false))
        assertEquals(progress, OpenScreens(tab = Tab.PROGRESS, profile = true).opening(progress, keepTyping = false))
        assertEquals(Route.PasteRecipe, OpenScreens(tab = Tab.RECIPES, pasting = true).opening(progress, keepTyping = false).route, "the paste screen has no guard and stays")
    }
}
