package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFood
import dev.tobins.mealplanner.api.ComboInput
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.FoodBasis
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.api.LabelNutrition
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.Nutrition
import dev.tobins.mealplanner.api.Portion
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecentFood
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipeLineInput
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.UsualFood
import dev.tobins.mealplanner.api.UsualItem
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.FakeBackend.Refusal
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.nutrition.NutritionCalculator
import dev.tobins.mealplanner.recipes.toIngredientLine
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/* The log-food screen's part of [FakeBackend] (issue 468): the foods logged lately, combos, recipes with a serving's numbers, and the three ways to log. */

private fun label(kcal: Double, protein: Double, fibre: Double) =
    LabelNutrition(FoodBasis.PER_100_G, Nutrition(kcal, protein, 0.0, 0.0, 0.0, 0.0, fibre, 0.0))

/** The foods of the design's lists (sample values per 100 g), which the catalogue holds with [FakeBackend.logFood]. */
internal fun logFoodCatalogue(): List<Ingredient> = listOf(
    Ingredient(
        301, "Protein bar, caramel", null, null, null, null, null, false,
        label = label(360.0, 36.0, 6.0), portions = listOf(Portion("bar", grams = 55.0)),
    ),
    Ingredient(302, "Apple", null, 150.0, null, null, null, false, label = label(52.0, 0.3, 2.4)),
    Ingredient(303, "Skyr, plain", null, null, null, null, null, false, label = label(63.0, 11.0, 0.0), portions = listOf(Portion("scoop"))),
    Ingredient(304, "Rice cakes", null, 9.0, null, null, null, false, label = label(383.0, 8.0, 3.0)),
    Ingredient(305, "Banana", null, 120.0, null, null, null, false, label = label(89.0, 1.1, 2.6)),
    Ingredient(306, "Cottage cheese", null, null, null, null, null, false, label = label(87.0, 12.0, 0.0)),
    Ingredient(307, "Rolled oats", null, null, null, null, null, false, label = label(370.0, 13.0, 10.0)),
)

/** The foods logged, newest first, in the amount they were logged in last (all of them fit on Recent). */
internal val loggedFoods = listOf(
    RecentFood(301, "Protein bar, caramel", 1.0, "bar"),
    RecentFood(302, "Apple", 1.0, "piece"),
    RecentFood(303, "Skyr, plain", 300.0, "g"),
    RecentFood(304, "Rice cakes", 2.0, "piece"),
    RecentFood(305, "Banana", 1.0, "piece"),
    RecentFood(306, "Cottage cheese", 200.0, "g"),
)

/** What the account usually eats around the hour on the log-food screen (issue 527): a food that was also logged lately and a combo. */
internal val logFoodUsual = listOf(
    UsualFood("Skyr, plain", false, listOf(UsualItem(303, "Skyr, plain", 200.0, "g")), 126.0),
    UsualFood("Afternoon snack", true, listOf(UsualItem(302, "Apple", 1.0, "piece"), UsualItem(301, "Protein bar, caramel", 1.0, "bar")), 276.0),
)

/** The account's combos before a test makes one. */
internal fun startingCombos() = listOf(
    Combo(1, "Afternoon snack", listOf(ComboFood(302, "Apple", 1.0, "piece"), ComboFood(301, "Protein bar, caramel", 1.0, "bar"))),
    Combo(2, "Breakfast bowl", listOf(ComboFood(303, "Skyr, plain", 300.0, "g"), ComboFood(307, "Rolled oats", 40.0, "g"))),
    Combo(3, "Evening tea", listOf(ComboFood(304, "Rice cakes", 2.0, "piece"), ComboFood(306, "Cottage cheese", 200.0, "g"))),
)

/** My recipes with a serving's numbers, as the design's list has them. */
internal val servingsOfMyRecipes = listOf(
    RecipeServing(21, "Chicken and leek traybake", kcal = 610.0, proteinG = 52.0, carbsG = 40.0, fatG = 25.0, fibreG = 9.0, nutritionComplete = true),
    RecipeServing(22, "Lentil soup with spinach", kcal = 420.0, proteinG = 24.0, carbsG = 55.0, fatG = 8.0, fibreG = 14.0, nutritionComplete = true),
    RecipeServing(23, "Salmon, potatoes and green beans", kcal = 560.0, proteinG = 38.0, carbsG = 40.0, fatG = 28.0, fibreG = 8.0, nutritionComplete = true),
)

/**
 * `GET /api/diary/logged-foods`, `GET` and `POST /api/combos`, `GET /api/recipes/ranked` and `POST /api/diary/foods`, `/combos`
 * and `/recipes`: what the log-food screen asks, and the day a logging answers. A logging adds its entries to the day, at its
 * time; combos made stay.
 */
internal fun FakeBackend.logFoodRoute(method: String, path: String, sent: String): String? {
    val change = "$method $path $sent".trim()
    return when {
        path == "/api/diary/logged-foods" -> json.encodeToString(loggedFoods)
        path == "/api/recipes/ranked" -> json.encodeToString(RankedRecipes("2026-11-16", RecipeOrder.SAVING, servingsOfMyRecipes))
        method == "GET" && path == "/api/combos" -> json.encodeToString(combos.toList())
        method == "POST" && path == "/api/combos" -> {
            changes += change
            val input = json.decodeFromString<ComboInput>(sent)
            val made = Combo(combos.maxOf { it.id } + 1, input.name, input.foods.map { ComboFood(it.ingredientId, catalogue.single { c -> c.id == it.ingredientId }.name, it.amount, it.unit) })
            combos += made
            json.encodeToString(made)
        }
        method == "POST" && path == "/api/diary/foods" -> json.decodeFromString<LogFoodsInput>(sent).let {
            changes += change
            logged(it.date, it.time, it.foods)
        }
        method == "POST" && path == "/api/diary/combos" -> json.decodeFromString<LogComboInput>(sent).let { input ->
            changes += change
            val combo = combos.firstOrNull { it.id == input.comboId } ?: throw Refusal(404, "No combo with id ${input.comboId}")
            groupNames["${input.date} ${input.time}"] = combo.name
            logged(input.date, input.time, combo.foods.mapNotNull { f -> f.ingredientId?.let { MealFoodInput(it, f.amount, f.unit) } })
        }
        method == "POST" && path == "/api/diary/recipes" -> json.decodeFromString<LogRecipeInput>(sent).let { input ->
            changes += change
            val recipe = servingsOfMyRecipes.firstOrNull { it.recipeId == input.recipeId } ?: throw Refusal(404, "No recipe with id ${input.recipeId}")
            val time = input.time ?: "12:00"
            groupNames["${input.date} $time"] = recipe.title
            val served = DiaryEntry(
                nextLogId.getAndIncrement(), input.date, time, "1 serving ${recipe.title}", recipe.kcal, recipe.proteinG, recipe.carbsG, recipe.fatG, recipe.fibreG,
            )
            diaryEntries[input.date] = diaryEntriesOf(input.date) + served
            json.encodeToString(diaryDay(input.date).copy(addedEntryIds = listOf(served.id)))
        }
        else -> null
    }
}

/** [foods] logged on [date] at [time] (now, 12:00 here, when it is null) and the day as it is then. */
private fun FakeBackend.logged(date: String, time: String?, foods: List<MealFoodInput>): String {
    val entries = foods.map { input -> entryOf(nextLogId.getAndIncrement(), date, time ?: "12:00", input) }
    diaryEntries[date] = diaryEntriesOf(date) + entries
    return json.encodeToString(diaryDay(date).copy(addedEntryIds = entries.map { it.id }))
}

/** [input] as the server logs it: counted from its food's values now, with a line in English as the server's. */
private fun FakeBackend.entryOf(id: Long, date: String, time: String, input: MealFoodInput): DiaryEntry {
    val ingredient = catalogue.single { it.id == input.ingredientId }
    val line = RecipeLineInput(input.amount, input.unit, ingredient.name, ingredient.id).toIngredientLine()!!
    val counted = NutritionCalculator.perServing(listOf(line to ingredient), servings = 1).perServing
    return DiaryEntry(
        id, date, time, "${formatAmount(input.amount, FormatLocale.English)} ${input.unit} ${ingredient.name}", counted.kcal ?: 0.0, counted.proteinG ?: 0.0,
        fibreG = counted.fibreG ?: 0.0, food = LoggedFood(ingredient.id, ingredient.name, input.amount, input.unit),
    )
}
