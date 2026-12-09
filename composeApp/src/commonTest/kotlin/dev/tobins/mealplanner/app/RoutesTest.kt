package dev.tobins.mealplanner.app

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutesTest {
    private val today = Route.TabRoute(Tab.TODAY)

    private val allRoutes = Tab.bar.map { Route.TabRoute(it) } + listOf(
        Route.Recipe(12), Route.RecipeEditor(12), Route.RecipeEditor(null), Route.Bank, Route.Profile, Route.Settings,
    )

    @Test
    fun everyRouteReadsBackFromItsAddress() {
        allRoutes.forEach { assertEquals(it, parseRoute(it.hash), it.hash) }
        assertEquals("#/recipes/12", Route.Recipe(12).hash)
        assertEquals("#/recipes/bank", Route.Bank.hash)
        assertEquals("#/today", today.hash, "the diary keeps the address links to it were made with")
    }

    @Test
    fun theBankIsOpenedOverTheRecipesTabAndARecipeOpenedFromItIsInFrontOfIt() {
        assertEquals(OpenScreens(tab = Tab.RECIPES, bank = true), Route.Bank.openScreens())
        assertEquals(Route.Recipe(8), OpenScreens(tab = Tab.RECIPES, recipeId = 8, bank = true).route)
        assertEquals(Route.Bank, OpenScreens(tab = Tab.RECIPES, bank = true).route)
        assertEquals("#/recipes/bank", addressFor(OpenScreens(tab = Tab.RECIPES, bank = true), loggedIn = true))
        // `bank` is no recipe number, and a recipe number is no bank.
        assertEquals(Route.Recipe(7), parseRoute("#/recipes/7"))
        assertEquals(today, parseRoute("#/recipes/bank/extra"))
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
    fun anAddressTypedIntoThePageKeepsWhatHoldsUnsavedTypingInFront() {
        val shopping = Route.TabRoute(Tab.SHOPPING).openScreens()
        assertEquals(shopping, OpenScreens(tab = Tab.RECIPES, recipeId = 4, bank = true, settings = true).opening(shopping), "the rest closes")
        val editing = OpenScreens(tab = Tab.RECIPES, recipeId = 4, editing = 4)
        assertEquals(OpenScreens(tab = Tab.SHOPPING, editing = 4), editing.opening(shopping))
        assertEquals(Route.RecipeEditor(4), editing.opening(shopping).route, "the editor stays in front")
        val profile = OpenScreens(tab = Tab.PROGRESS, profile = true)
        assertEquals(OpenScreens(tab = Tab.TODAY, recipeId = 7, profile = true), profile.opening(Route.Recipe(7).openScreens().copy(tab = Tab.TODAY)))
    }
}
