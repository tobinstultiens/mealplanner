package dev.tobins.mealplanner.server.shopping

import dev.tobins.mealplanner.api.WeekShopping
import dev.tobins.mealplanner.server.ServerConfig
import dev.tobins.mealplanner.server.TestTokens
import dev.tobins.mealplanner.server.ingredients.parseDelimited
import dev.tobins.mealplanner.server.ingredients.products.FoodNames
import dev.tobins.mealplanner.server.ingredients.products.OneNight
import dev.tobins.mealplanner.server.ingredients.products.ProductComparisons
import dev.tobins.mealplanner.server.ingredients.products.ProductsAhead
import dev.tobins.mealplanner.server.ingredients.products.WordStore
import dev.tobins.mealplanner.server.module
import dev.tobins.mealplanner.server.openDatabase
import dev.tobins.mealplanner.server.recipes.PICK_WEEK
import dev.tobins.mealplanner.server.recipes.answer
import dev.tobins.mealplanner.server.recipes.newRecipe
import dev.tobins.mealplanner.server.recipes.pick
import dev.tobins.mealplanner.server.recipes.pickClient
import dev.tobins.mealplanner.api.Store
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The word a food is searched by (issue 724) names the food: not another food's name, and its Dutch name first. It is
 * [ProductsAhead.wordsFor], for the night's fetch and for "Compare" on a row of the list alike.
 */
class FoodWordsTest {
    /** The default catalogue's foods as the server stores them: the name, then the aliases in the order of their text. */
    private fun seed(): List<FoodNames> {
        val text = checkNotNull(javaClass.getResource("/catalogue-seed.csv")).readText()
        return parseDelimited(text.lineSequence().filterNot { it.startsWith("#") }.joinToString("\n"), '|')
            .mapIndexed { index, row -> FoodNames(index.toLong(), listOf(row[0]) + row[4].split(';').filter { it.isNotBlank() }.sorted()) }
    }

    @Test
    fun noFoodOfTheDefaultCatalogueIsSearchedByAnotherFoodsName() {
        // As it is, and with a food Skyr added, which the catalogue may come to hold: quark lists skyr among its names.
        for (foods in listOf(seed(), seed() + FoodNames(1000, listOf("Skyr", "skyr naturel")))) {
            val words = ProductsAhead.wordsFor(foods)
            assertTrue(words.size > 100, "most foods get a word: ${words.size}")
            for ((id, word) in words) {
                val others = foods.filter { it.id != id }.flatMap { it.names }.mapNotNull(ProductComparisons::wordOrNull)
                val food = foods.first { it.id == id }.names.first()
                assertTrue(word !in others, "$food is searched by '$word', which is another food's name")
            }
        }
    }

    @Test
    fun aNameOfAnotherFoodIsPassedOverAndTheDutchNameComesFirst() {
        val skyr = FoodNames(1, listOf("Skyr"))
        val quark = FoodNames(2, listOf("Low-fat quark", "kwark", "magere kwark", "skyr"), "Kwark magere")
        assertEquals(mapOf(1L to "skyr", 2L to "magere kwark"), ProductsAhead.wordsFor(listOf(skyr, quark)))
        assertEquals("magere kwark", ProductsAhead.wordsFor(listOf(skyr, quark.copy(dutchName = null)))[2L], "no Dutch name: the last name that is its own")
        assertEquals("skyr", ProductsAhead.wordsFor(listOf(quark.copy(names = listOf("Skyr"))))[2L])
        val twins = listOf(FoodNames(1, listOf("Oats", "haver")), FoodNames(2, listOf("Oatmeal", "haver")))
        assertEquals(mapOf(1L to "oats", 2L to "oatmeal"), ProductsAhead.wordsFor(twins), "a name both have is nobody's")
        assertEquals(mapOf(3L to "haver", 4L to "haver"), ProductsAhead.wordsFor(listOf(FoodNames(3, listOf("haver")), FoodNames(4, listOf("haver")))), "when every name is shared the food keeps one")
    }

    @Test
    fun theRowOfLowFatQuarkIsComparedAsKwarkAndWheatTortillaAndChickenFilletKeepTheirOwnKind() = testApplication {
        val store = WordStore(Store.AH)
        val night = OneNight()
        val nevo = listOf(
            "\"NEVO-versie/NEVO-version\"|\"Voedingsmiddelgroep\"|\"Food group\"|\"NEVO-code\"|\"Voedingsmiddelnaam/Dutch food name\"|\"Engelse naam/Food name\"|\"Synoniem\"|\"Hoeveelheid/Quantity\"|\"ENERCC (kcal)\"|\"PROT (g)\"|\"FAT (g)\"|\"FASAT (g)\"|\"CHO (g)\"|\"SUGAR (g)\"|\"FIBT (g)\"|\"NA (mg)\"",
            "NEVO-Online 2025 9.0|Melk|Milk|305|Kwark magere|Quark low fat||per 100g|50|8|0|0|4|4|0|40",
            "NEVO-Online 2025 9.0|Granen|Cereals|2359|Wrap/tortilla obv tarwe naturel|Wrap/tortilla wheat white||per 100g|300|8|7|1|50|2|3|500",
            "NEVO-Online 2025 9.0|Vlees|Meat|1634|Kipfilet rauw|Chicken fillet raw||per 100g|110|23|2|1|0|0|0|50",
        ).joinToString("\n")
        val config = ServerConfig(
            port = 0, databaseUrl = "jdbc:sqlite::memory:", cookingRepo = null, fetchAhead = true,
            nevoFile = createTempFile("nevo", ".csv").toFile().apply { writeText(nevo) },
        )
        application {
            module(
                config, openDatabase(config.databaseUrl).second, offerSources = emptyList(), priceSource = null, verifier = TestTokens,
                today = { LocalDate.parse(PICK_WEEK) }, productSources = listOf(store), night = night.night,
            )
        }
        val http = pickClient("alice")
        val meal = http.newRecipe("Wraps", 2, "200 | g | low-fat quark\n4 | | wheat tortilla\n300 | g | chicken fillet")
        http.pick(meal.id, 2)

        night.pass()
        val rows = answer(http.get("/api/shopping/$PICK_WEEK"), HttpStatusCode.OK).body<WeekShopping>().groups.flatMap { it.rows }.associateBy { it.name }

        assertEquals("magere kwark", rows.getValue("Low-fat quark").compareWord)
        assertNotEquals("skyr", rows.getValue("Low-fat quark").compareWord)
        assertEquals("wraps", rows.getValue("Wheat tortilla").compareWord)
        assertEquals("kipfilet", rows.getValue("Chicken fillet").compareWord)
        assertEquals(listOf("kipfilet", "magere kwark", "wraps"), store.asked.sorted(), "the night asks the same words")
    }
}
