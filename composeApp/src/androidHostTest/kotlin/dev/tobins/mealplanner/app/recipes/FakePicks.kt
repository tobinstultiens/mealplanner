package dev.tobins.mealplanner.app.recipes

import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.LogRecipeInput
import dev.tobins.mealplanner.api.MappedLine
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.RankedOffers
import dev.tobins.mealplanner.api.RankedRecipes
import dev.tobins.mealplanner.api.RecipeKind
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeOrder
import dev.tobins.mealplanner.api.RecipePick
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.api.Store
import dev.tobins.mealplanner.api.WeekPicks
import dev.tobins.mealplanner.app.FakeBackend
import dev.tobins.mealplanner.app.tracking.diaryDay
import dev.tobins.mealplanner.app.tracking.diaryEntriesOf
import dev.tobins.mealplanner.recipes.IngredientLine
import dev.tobins.mealplanner.units.Dimension
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/*
 * The Recipes tab's part of [FakeBackend] (issue 472): my meals ranked by the week's offers, the week's picks, and the
 * servings logged in the diary; and the week's offers at the account's stores, the biggest saving first (issue 573). The
 * offers are fixed sample data on the recipes of the sample account; the picks and the servings logged are kept as the
 * server keeps them, so that a screen shows what it did.
 */

/** The offers of each recipe of the sample account (the ingredient is the one of the recipe's lines), as the ranking has them. */
private fun FakeBackend.offersOf(id: Long): List<RecipeOffer> = when (id) {
    4L -> listOf(
        RecipeOffer("chicken thigh fillet", Store.AH, "AH Kipdijfilet 1 kg", "35% off", 1.40),
        RecipeOffer("spinach", Store.JUMBO, "Jumbo Spinazie 450 g", "30% off", 0.40),
    )
    2L -> listOf(RecipeOffer("feta", Store.JUMBO, "Jumbo Feta 200 g", "2 for €4.00", 0.85))
    1L -> listOf(RecipeOffer("blueberries", Store.LIDL, "Lidl Blauwe bessen 150 g", "25% off", 0.60))
    5L -> listOf(RecipeOffer("lentils", Store.AH, "AH Rode linzen 500 g", "1 + 1 free", 0.55))
    else -> emptyList()
}

/** The first of the 214 offers of the week starting on Monday [week], the biggest saving first: those of [offersOf] and others. */
private fun rankedOffers(week: String): RankedOffers {
    fun offer(store: Store, title: String, deal: String) = Offer(store, title, deal, validFrom = week, validUntil = week)
    return RankedOffers(
        week,
        listOf(
            offer(Store.AH, "AH Zalmfilet 2 stuks", "1 + 1 free"),
            offer(Store.AH, "AH Rode linzen 500 g", "1 + 1 free"),
            offer(Store.AH, "AH Kipdijfilet 1 kg", "35% off"),
            offer(Store.JUMBO, "Jumbo Spinazie 450 g", "30% off"),
            offer(Store.JUMBO, "Jumbo Zoete aardappel 1 kg", "30% off"),
            offer(Store.LIDL, "Runderreepjes 400 g", "30% off"),
            offer(Store.AH, "AH Kikkererwten 400 g", "2nd half price"),
            offer(Store.LIDL, "Lidl Blauwe bessen 150 g", "25% off"),
            offer(Store.JUMBO, "Jumbo Paksoi", "25% off"),
            offer(Store.JUMBO, "Jumbo Feta 200 g", "2 for €4.00"),
            offer(Store.LIDL, "Halloumi 225 g", "2 for €4.00"),
        ),
        total = 214,
    )
}

/** A serving of [recipe] with the offers of [stores] only: its numbers are the recipe's own, its saving what those offers take off its cost. */
private fun FakeBackend.servingOf(recipe: RecipeSummary, stores: Set<Store>): RecipeServing {
    val each = recipe.nutrition?.perServing
    val offers = offersOf(recipe.id).filter { it.store in stores }
    val saving = offers.sumOf { it.savingPerServing ?: 0.0 }
    // What a serving costs without offers: the recipe's own cost is the sample's small one, which a saving would nearly wipe out.
    val cost = (recipe.cost?.perServing ?: 2.50) + 2.0
    return RecipeServing(
        recipeId = recipe.id,
        title = recipe.title,
        imageUrl = recipe.imageUrl,
        kcal = each?.kcal,
        proteinG = each?.proteinG,
        carbsG = each?.carbsG,
        fatG = each?.fatG,
        fibreG = each?.fibreG,
        nutritionComplete = recipe.nutrition?.complete == true,
        costPerServing = cost - saving,
        savingPerServing = saving,
        offers = offers,
    )
}

/** My recipes that are meals with servings, ordered as the server orders them: the most first, then by title. */
private fun FakeBackend.ranked(order: RecipeOrder, stores: Set<Store>): List<RecipeServing> {
    val measure: (RecipeServing) -> Double = when (order) {
        RecipeOrder.SAVING -> { s -> s.savingPerServing ?: 0.0 }
        RecipeOrder.PROTEIN -> { s -> s.proteinG ?: 0.0 }
        RecipeOrder.FIBRE -> { s -> s.fibreG ?: 0.0 }
    }
    return (if (emptyRecipes) emptyList() else mine()).filter { it.kind == RecipeKind.MEAL && it.servings != null }.map { servingOf(it, stores) }
        .sortedWith(compareByDescending(measure).thenBy { it.title })
}

private fun FakeBackend.week(start: String): WeekPicks {
    val serving = { id: Long -> servingOf(row(id), Store.entries.toSet()) }
    return WeekPicks(
        start,
        pickedRecipes.map { (id, servings) ->
            val eaten = eatenOfPick.getOrDefault(id, 0)
            RecipePick(100 + id, servings, eaten, maxOf(0, servings - eaten), serving(id))
        },
    )
}

/** The day [date] as the diary shows it: what was eaten before the sample's servings, and the servings logged since. */
private fun FakeBackend.dayAfterServing(date: String): DiaryDay {
    val logged = servingsLogged.toList()
    return DiaryDay(
        date, targets, emptyList(), emptyList(),
        DiaryTotals(
            kcal = 1250.0 + logged.sumOf { it.kcal ?: 0.0 },
            proteinG = 80.0 + logged.sumOf { it.proteinG ?: 0.0 },
            carbsG = 120.0 + logged.sumOf { it.carbsG ?: 0.0 },
            fatG = 40.0 + logged.sumOf { it.fatG ?: 0.0 },
            fibreG = 18.0 + logged.sumOf { it.fibreG ?: 0.0 },
        ),
    )
}

/** The diary day [date] with [serving] logged on it at [time], as the server answers a pick logged: a group of its own named after the recipe. */
private fun FakeBackend.diaryAfterPick(date: String, time: String, serving: RecipeServing): DiaryDay {
    groupNames["$date $time"] = serving.title
    diaryEntries[date] = diaryEntriesOf(date) + DiaryEntry(
        nextLogId.getAndIncrement(), date, time, "1 serving ${serving.title}", serving.kcal, serving.proteinG, serving.carbsG, serving.fatG, serving.fibreG,
    )
    return diaryDay(date)
}

/**
 * The calls of the Recipes tab and the recipe's page, or null for a path that is not theirs: the ranking
 * (`GET /api/recipes/ranked`), the picks, a serving logged in the diary; and the week's offers (`GET /api/offers/ranked`).
 */
internal fun FakeBackend.picksRoute(method: String, parts: List<String>, query: Map<String, String>, sent: String): String? {
    val third = parts.getOrNull(2)
    return when {
        method == "GET" && parts.size == 3 && parts[1] == "recipes" && third == "ranked" -> {
            val stores = query["stores"]?.split(',')?.map { Store.valueOf(it) }?.toSet() ?: Store.entries.toSet()
            val order = RecipeOrder.valueOf(query["order"] ?: "SAVING")
            rankingsAsked += "$order ${stores.sortedBy { it.ordinal }.joinToString(",")}"
            json.encodeToString(RankedRecipes(query.getValue("week"), order, ranked(order, stores)))
        }
        method == "GET" && parts.size == 3 && parts[1] == "offers" && third == "ranked" ->
            if (rankedOffersDown) throw FakeBackend.Refusal(404, "No such route") else json.encodeToString(rankedOffers(query.getValue("week")))
        parts[1] == "picks" && parts.size == 3 && method == "GET" -> json.encodeToString(week(third!!))
        parts[1] == "picks" && parts.size == 4 && method == "PUT" -> {
            val id = parts[3].toLong()
            pickedRecipes.removeAll { it.first == id }
            pickedRecipes += id to json.decodeFromString<PickInput>(sent).servings
            changes += "PUT /api/picks/$third/$id $sent"
            json.encodeToString(week(third!!))
        }
        parts[1] == "picks" && parts.size == 4 && method == "DELETE" -> {
            pickedRecipes.removeAll { it.first == parts[3].toLong() }
            changes += "DELETE /api/picks/$third/${parts[3]}"
            json.encodeToString(week(third!!))
        }
        parts[1] == "diary" && method == "POST" && third == "recipes" -> {
            val input = json.decodeFromString<LogRecipeInput>(sent)
            changes += "POST /api/diary/recipes $sent"
            servingsLogged += servingOf(row(input.recipeId), Store.entries.toSet())
            json.encodeToString(dayAfterServing(input.date))
        }
        parts[1] == "diary" && method == "POST" && third == "picks" -> {
            val input = json.decodeFromString<LogPickInput>(sent)
            val id = input.pickId - 100
            changes += "POST /api/diary/picks $sent"
            eatenOfPick[id] = eatenOfPick.getOrDefault(id, 0) + 1
            val serving = servingOf(row(id), Store.entries.toSet())
            servingsLogged += serving
            // With the diary's own days the serving lands on its timeline, in a group named after the recipe as the server names it.
            if (diary) return json.encodeToString(diaryAfterPick(input.date, input.time ?: "18:00", serving))
            json.encodeToString(dayAfterServing(input.date))
        }
        else -> null
    }
}

/** Recipe [id] with a line more that no ingredient is linked to (sumac), which its page says it could not count. */
internal fun FakeBackend.withUnlinkedLine(id: Long) {
    val detail = recipeDetail(id)
    val sumac = MappedLine(IngredientLine(2.0, "tbsp", Dimension.VOLUME, 30.0, "sumac", null), ingredientId = null, ingredientName = null, grams = null)
    saved[id] = detail.copy(ingredients = detail.ingredients + sumac)
}
