package dev.tobins.mealplanner.server

import dev.tobins.mealplanner.api.AddedInput
import dev.tobins.mealplanner.api.Combo
import dev.tobins.mealplanner.api.ComboFood
import dev.tobins.mealplanner.api.ComboFromGroupInput
import dev.tobins.mealplanner.api.LogComboInput
import dev.tobins.mealplanner.api.LogPickInput
import dev.tobins.mealplanner.api.PickInput
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryTotals
import dev.tobins.mealplanner.api.LogFoodsInput
import dev.tobins.mealplanner.api.LogTypedInput
import dev.tobins.mealplanner.api.LoggedFood
import dev.tobins.mealplanner.api.MealFoodInput
import dev.tobins.mealplanner.api.TypedEntry
import dev.tobins.mealplanner.api.Offer
import dev.tobins.mealplanner.api.OfferExclusionRequest
import dev.tobins.mealplanner.api.RecipeInput
import dev.tobins.mealplanner.api.Store
import app.cash.sqldelight.db.AfterVersion
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.tobins.mealplanner.recipes.HugoRecipeParser
import dev.tobins.mealplanner.server.accounts.Account
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.accounts.ServerLoginStore
import dev.tobins.mealplanner.server.accounts.ServerLogins
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.IngredientScope
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.ingredients.products.ProductSearchStore
import dev.tobins.mealplanner.server.ingredients.products.ProductValues
import dev.tobins.mealplanner.server.ingredients.products.ProductVerdictStore
import dev.tobins.mealplanner.server.ingredients.products.StoreListing
import dev.tobins.mealplanner.server.prices.PriceScope
import dev.tobins.mealplanner.server.prices.offers.OfferSource
import dev.tobins.mealplanner.server.prices.sharedOffers
import dev.tobins.mealplanner.server.recipes.SitePage
import dev.tobins.mealplanner.server.shopping.ShoppingStore
import kotlinx.coroutines.runBlocking
import java.sql.DriverManager
import java.sql.Statement
import java.util.Properties
import java.time.Instant
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MigrationTest {
    private fun columns(url: String, table: String): List<String> = DriverManager.getConnection(url).use { connection ->
        connection.createStatement().executeQuery("PRAGMA table_info($table)").use { rows ->
            generateSequence { if (rows.next()) rows.getString("name") else null }.toList()
        }
    }

    private fun version(url: String): Int = DriverManager.getConnection(url).use { connection ->
        connection.createStatement().executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) }
    }

    /**
     * A table as SQLite has it: its columns (name, type, not null, default, place in the key), its
     * indexes and its foreign keys, so that a rebuilt table is compared in full with a fresh one.
     */
    private fun shape(url: String, table: String): List<String> = DriverManager.getConnection(url).use { connection ->
        fun rows(pragma: String, vararg columns: String) = connection.createStatement().executeQuery("PRAGMA $pragma($table)").use { rows ->
            generateSequence { if (rows.next()) columns.joinToString("|") { rows.getString(it).orEmpty() } else null }.toList()
        }
        rows("table_info", "name", "type", "notnull", "dflt_value", "pk") +
            rows("index_list", "name", "unique", "origin", "partial").sorted() +
            rows("foreign_key_list", "table", "from", "to", "on_delete").sorted()
    }

    // Older versions are made from today's schema by taking back each version's changes, the newest first.

    /** Version 7 added the recipe pictures' columns (6.sqm). */
    private fun dropRecipePictureColumns(statement: Statement) {
        dropBuyAheadColumns(statement)
        statement.execute("ALTER TABLE recipe DROP COLUMN imageSourceHash")
        statement.execute("ALTER TABLE recipe DROP COLUMN imageVersion")
    }

    /** Version 8 added what keeps, and since when a ticked item is on hand (7.sqm). */
    private fun dropBuyAheadColumns(statement: Statement) {
        dropStockAmountColumn(statement)
        statement.execute("ALTER TABLE ingredient DROP COLUMN keeps")
        statement.execute("ALTER TABLE onHand DROP COLUMN fromWeek")
    }

    /** Version 9 added what is left of a ticked item (8.sqm). */
    private fun dropStockAmountColumn(statement: Statement) {
        dropOwnItems(statement)
        statement.execute("ALTER TABLE onHand DROP COLUMN grams")
    }

    /** Version 10 added the own items of the shopping list (9.sqm); dropping the table drops its index. */
    private fun dropOwnItems(statement: Statement) {
        dropStockUses(statement)
        statement.execute("DROP TABLE shoppingExtra")
    }

    /** Version 11 added what eating a meal took from the stock (10.sqm). */
    private fun dropStockUses(statement: Statement) {
        dropTickMemory(statement)
        statement.execute("DROP TABLE stockUse")
    }

    /** Version 12 added what a tick remembers of its row (11.sqm). */
    private fun dropTickMemory(statement: Statement) {
        dropPriceHistory(statement)
        for (column in listOf("name", "grams", "pieces")) statement.execute("ALTER TABLE shoppingCheck DROP COLUMN $column")
    }

    /** Version 13 added the price history (12.sqm); dropping the tables drops their indexes. */
    private fun dropPriceHistory(statement: Statement) {
        dropStockSources(statement)
        statement.execute("DROP TABLE offerHistory")
        statement.execute("DROP TABLE regularPriceHistory")
    }

    /**
     * Version 14 kept the stock per source (13.sqm): until then one onHand entry per ingredient held both
     * what was put on hand by hand (fromWeek NULL) and what a tick put there, and stockUse named its stock
     * by week alone. The tables as version 13 had them, empty.
     */
    private fun dropStockSources(statement: Statement) {
        dropVerdictRecords(statement)
        statement.execute("DROP TABLE stock")
        statement.execute("DROP TABLE onHand")
        statement.execute("DROP TABLE stockUse")
        statement.execute(
            "CREATE TABLE onHand (ingredientId INTEGER PRIMARY KEY REFERENCES ingredient(id) ON DELETE CASCADE, " +
                "addedAt TEXT NOT NULL, fromWeek TEXT, grams REAL)",
        )
        statement.execute(
            "CREATE TABLE stockUse (userId INTEGER NOT NULL, weekStart TEXT NOT NULL, day INTEGER NOT NULL, slot TEXT NOT NULL, " +
                "ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE, fromWeek TEXT NOT NULL, addedAt TEXT NOT NULL, grams REAL, " +
                "PRIMARY KEY (userId, weekStart, day, slot, ingredientId), " +
                "FOREIGN KEY (userId, weekStart, day, slot) REFERENCES planMeal(userId, weekStart, day, slot) ON DELETE CASCADE)",
        )
        statement.execute("CREATE INDEX stockUse_ingredient ON stockUse(ingredientId)")
    }

    /** Version 15 added the category, address and price per litre to the history, and its recordings (14.sqm). */
    private fun dropVerdictRecords(statement: Statement) {
        dropTickSavings(statement)
        for (column in listOf("category", "url", "eurosPerLitre")) statement.execute("ALTER TABLE offerHistory DROP COLUMN $column")
        statement.execute("DROP TABLE offerRecording")
    }

    /** Version 16 added what a tick's offer saved (15.sqm). */
    private fun dropTickSavings(statement: Statement) {
        dropRecipeBank(statement)
        for (column in listOf("saving", "savingStore")) statement.execute("ALTER TABLE shoppingCheck DROP COLUMN $column")
    }

    /** Version 17 added whether a recipe is one of the account's and in its rotation (16.sqm). */
    private fun dropRecipeBank(statement: Statement) {
        dropMealLines(statement)
        for (column in listOf("addedAt", "inRotation")) statement.execute("ALTER TABLE recipe DROP COLUMN $column")
    }

    /** Version 18 added what a meal ate that differs from its recipe (17.sqm); dropping the table drops its index. */
    private fun dropMealLines(statement: Statement) {
        dropRecipeToppings(statement)
        statement.execute("DROP TABLE mealLine")
    }

    /** Version 19 added a recipe's optional toppings (18.sqm); dropping the table drops its index. */
    private fun dropRecipeToppings(statement: Statement) {
        dropPreps(statement)
        statement.execute("DROP TABLE recipeTopping")
    }

    /** Version 20 added prepped meals (19.sqm): a recipe's two keeps columns and the batches' tables, with their indexes. */
    private fun dropPreps(statement: Statement) {
        dropStockUseRoles(statement)
        statement.execute("DROP TABLE prepPortion")
        statement.execute("DROP TABLE prep")
        statement.execute("ALTER TABLE recipe DROP COLUMN keepsDays")
        statement.execute("ALTER TABLE recipe DROP COLUMN keepsVacuumDays")
    }

    /** Version 21 kept the stock a side took apart from its meal's (20.sqm): stockUse as version 20 had it, empty. */
    private fun dropStockUseRoles(statement: Statement) {
        dropStandardMeals(statement)
        statement.execute("DROP TABLE stockUse")
        statement.execute(
            "CREATE TABLE stockUse (userId INTEGER NOT NULL, weekStart TEXT NOT NULL, day INTEGER NOT NULL, slot TEXT NOT NULL, " +
                "ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE, fromWeek TEXT NOT NULL, source TEXT NOT NULL, " +
                "addedAt TEXT NOT NULL, grams REAL, PRIMARY KEY (userId, weekStart, day, slot, ingredientId, fromWeek, source), " +
                "FOREIGN KEY (userId, weekStart, day, slot) REFERENCES planMeal(userId, weekStart, day, slot) ON DELETE CASCADE)",
        )
        statement.execute("CREATE INDEX stockUse_ingredient ON stockUse(ingredientId)")
    }

    /** Version 22 added standard meals (21.sqm): a recipe's column. */
    private fun dropStandardMeals(statement: Statement) {
        dropPlanPicks(statement)
        statement.execute("ALTER TABLE recipe DROP COLUMN standardMeal")
    }

    /** Version 23 added the dinners chosen and the recipes hidden on the planning screen (22.sqm): a table, with its index. */
    private fun dropPlanPicks(statement: Statement) {
        dropOfferExclusions(statement)
        statement.execute("DROP TABLE planPick")
    }

    /** Version 24 added the offers an account said are not one of its ingredients (23.sqm): a table, with its index. */
    private fun dropOfferExclusions(statement: Statement) {
        dropAccountRequests(statement)
        statement.execute("DROP TABLE offerExclusion")
    }

    /** Version 25 added the requests for an account (24.sqm): a table. */
    private fun dropAccountRequests(statement: Statement) {
        dropLineIngredients(statement)
        statement.execute("DROP TABLE accountRequest")
    }

    /**
     * Version 26 added a line's own ingredient and when a recipe was saved in the app (25.sqm): two columns. SQLite drops
     * no column with a foreign key, so the lines' table, empty here, is made again as it was.
     */
    private fun dropLineIngredients(statement: Statement) {
        dropProducts(statement)
        statement.execute("DROP INDEX recipeIngredient_ingredient")
        statement.execute("DROP INDEX recipeIngredient_recipe")
        statement.execute("DROP TABLE recipeIngredient")
        statement.execute(
            "CREATE TABLE recipeIngredient (id INTEGER PRIMARY KEY AUTOINCREMENT, recipeId INTEGER NOT NULL REFERENCES recipe(id) ON DELETE CASCADE, " +
                "position INTEGER NOT NULL, amount REAL, unit TEXT, dimension TEXT, baseAmount REAL, item TEXT NOT NULL, groupName TEXT)",
        )
        statement.execute("CREATE INDEX recipeIngredient_recipe ON recipeIngredient(recipeId, position)")
        statement.execute("ALTER TABLE recipe DROP COLUMN editedAt")
    }

    /** Version 27 added an ingredient's own values and its portions (26.sqm, issue 351): ten columns and a table. */
    private fun dropProducts(statement: Statement) {
        dropSlotFoods(statement)
        statement.execute("DROP TABLE ingredientPortion")
        for (column in labelColumns) statement.execute("ALTER TABLE ingredient DROP COLUMN $column")
    }

    /** Version 28 added the foods of a slot (27.sqm, issue 358): a column of the recipes and one of the planned meals. */
    private fun dropSlotFoods(statement: Statement) {
        dropLoggedFoods(statement)
        statement.execute("ALTER TABLE recipe DROP COLUMN slotFoods")
        statement.execute("ALTER TABLE planMeal DROP COLUMN foodsId")
    }

    /**
     * Version 29 added a food logged as eaten (28.sqm, issue 362): seven columns of the log and an index. SQLite drops no
     * column with a foreign key, so the log, empty here, is made again as it was.
     */
    private fun dropLoggedFoods(statement: Statement) {
        dropDiary(statement)
        statement.execute("DROP INDEX foodLog_ingredient")
        statement.execute("DROP INDEX foodLog_date")
        statement.execute("DROP TABLE foodLog")
        statement.execute(
            "CREATE TABLE foodLog (id INTEGER PRIMARY KEY AUTOINCREMENT, userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE, " +
                "date TEXT NOT NULL, description TEXT NOT NULL, kcal REAL NOT NULL, proteinG REAL NOT NULL)",
        )
        statement.execute("CREATE INDEX foodLog_date ON foodLog(userId, date)")
    }

    /**
     * Version 30 made the log a diary (29.sqm, issue 465): a table of groups, and the log rebuilt with a time, a group, carbs
     * and fat, and kcal and protein that may be unknown. The log, empty here, is made again as version 29 had it.
     */
    private fun dropDiary(statement: Statement) {
        dropCombos(statement)
        for (index in listOf("foodLog_group", "foodLog_ingredient", "foodLog_date")) statement.execute("DROP INDEX $index")
        statement.execute("DROP TABLE foodLog")
        statement.execute("DROP TABLE foodLogGroup")
        statement.execute(
            "CREATE TABLE foodLog (id INTEGER PRIMARY KEY AUTOINCREMENT, userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE, " +
                "date TEXT NOT NULL, description TEXT NOT NULL, kcal REAL NOT NULL, proteinG REAL NOT NULL, fibreG REAL, " +
                "ingredientId INTEGER REFERENCES ingredient(id) ON DELETE SET NULL, foodName TEXT, amount REAL, unit TEXT, " +
                "counted INTEGER NOT NULL DEFAULT 1, pickedAt TEXT)",
        )
        statement.execute("CREATE INDEX foodLog_date ON foodLog(userId, date)")
        statement.execute("CREATE INDEX foodLog_ingredient ON foodLog(ingredientId)")
    }

    /** Version 31 added combos (30.sqm, issue 467): a group's name and two tables, whose indexes go with them. */
    private fun dropCombos(statement: Statement) {
        dropWeekPicks(statement)
        statement.execute("DROP TABLE comboFood")
        statement.execute("DROP TABLE combo")
        statement.execute("ALTER TABLE foodLogGroup DROP COLUMN name")
    }

    /** Version 32 added the week's picks (31.sqm, issue 471): a table, and the log's column of the pick a serving was eaten of. */
    private fun dropWeekPicks(statement: Statement) {
        dropBarcodes(statement)
        statement.execute("DROP INDEX foodLog_pick")
        statement.execute("ALTER TABLE foodLog DROP COLUMN pickId")
        statement.execute("DROP TABLE weekPick")
    }

    /** Version 33 added the barcodes of the account's products (32.sqm, issue 523): a table with its index. */
    private fun dropBarcodes(statement: Statement) {
        bringBackRemovedFeatures(statement)
        statement.execute("DROP TABLE ingredientBarcode")
    }

    /**
     * Version 34 dropped the tables of the features the app no longer has (33.sqm, issue 479): taken back, they are as
     * version 33 had them, empty, with their indexes.
     */
    private fun bringBackRemovedFeatures(statement: Statement) {
        dropServerLogins(statement)
        for (sql in removedTables) statement.execute(sql)
    }

    /** Version 35 added the server's own logins (34.sqm, issue 578): a table with its index. */
    private fun dropServerLogins(statement: Statement) {
        dropRecipeTimesAndPhotos(statement)
        statement.execute("DROP TABLE serverLogin")
    }

    /** Version 36 added a recipe's time and the account's own photos (35.sqm, issue 538): a column and a table. */
    private fun dropRecipeTimesAndPhotos(statement: Statement) {
        bringBackUnreadColumns(statement)
        statement.execute("DROP TABLE recipePhoto")
        statement.execute("ALTER TABLE recipe DROP COLUMN minutes")
    }

    /**
     * Version 37 dropped the columns the removed features left in the recipes and the ingredients (36.sqm, issue 518): taken
     * back, they are as version 36 had them, empty, but at the end of their tables, where a column added later would be.
     */
    private fun bringBackUnreadColumns(statement: Statement) {
        dropProductSearches(statement)
        statement.execute("ALTER TABLE recipe ADD COLUMN keepsDays INTEGER")
        statement.execute("ALTER TABLE recipe ADD COLUMN keepsVacuumDays INTEGER")
        statement.execute("ALTER TABLE recipe ADD COLUMN standardMeal INTEGER NOT NULL DEFAULT 0")
        statement.execute("ALTER TABLE ingredient ADD COLUMN keeps INTEGER")
    }

    /** Version 38 added what the stores answered for the comparison of products (37.sqm, issue 678): three tables and an index. */
    private fun dropProductSearches(statement: Statement) {
        dropProductVerdicts(statement)
        for (table in productSearchTables) statement.execute("DROP TABLE $table")
    }

    /** Version 40 added the accounts' verdicts on the compared products (39.sqm, issue 681): a table. */
    private fun dropProductVerdicts(statement: Statement) {
        dropChosenProducts(statement)
        statement.execute("DROP TABLE $verdictTable")
    }

    /** Version 41 added the products the accounts take for their foods on the shopping list (40.sqm, issue 711): a table. */
    private fun dropChosenProducts(statement: Statement) {
        dropShelves(statement)
        statement.execute("DROP TABLE $chosenProductTable")
    }

    /** Version 42 added the store's shelf of a compared product (41.sqm, issue 744): a column, last in its table. */
    private fun dropShelves(statement: Statement) {
        dropAlways(statement)
        statement.execute("ALTER TABLE searchedProduct DROP COLUMN shelf")
    }

    /** Version 43 added the foods an account always has at home or always buys (42.sqm, issue 784): a table. */
    private fun dropAlways(statement: Statement) {
        statement.execute("DROP TABLE $alwaysTable")
    }

    /** The tables 37.sqm adds, which start empty; the hits first, as they refer to the lists. */
    private val productSearchTables = listOf("productSearchHit", "productSearch", "searchedProduct")

    /** The table 39.sqm adds, which starts empty. */
    private val verdictTable = "productVerdict"

    /** The table 40.sqm adds, which starts empty. */
    private val chosenProductTable = "shoppingProduct"

    /** The table 42.sqm adds, which starts empty. */
    private val alwaysTable = "shoppingAlways"

    /** The columns 36.sqm drops, by table. */
    private val unreadColumns = mapOf("recipe" to listOf("keepsDays", "keepsVacuumDays", "standardMeal"), "ingredient" to listOf("keeps"))

    /** The columns of [table] in the file at [url] but those 36.sqm drops: what a row of an older version keeps of itself. */
    private fun keptColumns(url: String, table: String): List<String> = columns(url, table) - unreadColumns[table].orEmpty().toSet()

    /** The names of the tables 33.sqm drops. */
    private val removedTableNames = setOf(
        "planMeal", "planPick", "mealLine", "prep", "prepPortion", "onHand", "stock", "stockUse", "recipeTopping", "accountRequest",
    )

    /**
     * The tables of the file at [url] but those 33.sqm drops: an older database loses their rows on its way to today's
     * schema, and keeps every row of these.
     */
    private fun keptTables(url: String): List<String> =
        single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
            .filterNot { it in removedTableNames }

    /** The tables 33.sqm drops, as version 33 had them, in an order that creates each after those it refers to. */
    private val removedTables = listOf(
        """CREATE TABLE planMeal (
            userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE,
            weekStart TEXT NOT NULL,
            day INTEGER NOT NULL,
            slot TEXT NOT NULL,
            recipeId INTEGER NOT NULL,
            title TEXT NOT NULL,
            portions REAL NOT NULL,
            kcal REAL NOT NULL,
            proteinG REAL NOT NULL,
            leftover INTEGER NOT NULL,
            locked INTEGER NOT NULL,
            status TEXT NOT NULL DEFAULT 'PLANNED',
            foodsId INTEGER,
            PRIMARY KEY (userId, weekStart, day, slot)
        )""",
        """CREATE TABLE planPick (
            userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE,
            weekStart TEXT NOT NULL,
            recipeId INTEGER NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
            refused INTEGER NOT NULL,
            position INTEGER NOT NULL,
            PRIMARY KEY (userId, weekStart, recipeId)
        )""",
        "CREATE INDEX planPick_recipe ON planPick(recipeId)",
        """CREATE TABLE mealLine (
            userId INTEGER NOT NULL,
            weekStart TEXT NOT NULL,
            day INTEGER NOT NULL,
            slot TEXT NOT NULL,
            ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE,
            grams REAL NOT NULL,
            PRIMARY KEY (userId, weekStart, day, slot, ingredientId),
            FOREIGN KEY (userId, weekStart, day, slot) REFERENCES planMeal(userId, weekStart, day, slot) ON DELETE CASCADE
        )""",
        "CREATE INDEX mealLine_ingredient ON mealLine(ingredientId)",
        """CREATE TABLE prep (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE,
            recipeId INTEGER NOT NULL,
            madeOn TEXT NOT NULL,
            lastDay TEXT NOT NULL,
            vacuum INTEGER NOT NULL
        )""",
        "CREATE INDEX prep_user ON prep(userId, lastDay)",
        """CREATE TABLE prepPortion (
            userId INTEGER NOT NULL,
            weekStart TEXT NOT NULL,
            day INTEGER NOT NULL,
            slot TEXT NOT NULL,
            role TEXT NOT NULL DEFAULT 'MEAL',
            prepId INTEGER NOT NULL REFERENCES prep(id) ON DELETE CASCADE,
            portions REAL,
            PRIMARY KEY (userId, weekStart, day, slot, role),
            FOREIGN KEY (userId, weekStart, day, slot) REFERENCES planMeal(userId, weekStart, day, slot) ON DELETE CASCADE
        )""",
        "CREATE INDEX prepPortion_prep ON prepPortion(prepId)",
        """CREATE TABLE onHand (
            ingredientId INTEGER PRIMARY KEY REFERENCES ingredient(id) ON DELETE CASCADE,
            addedAt TEXT NOT NULL
        )""",
        """CREATE TABLE stock (
            ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE,
            fromWeek TEXT NOT NULL,
            source TEXT NOT NULL,
            addedAt TEXT NOT NULL,
            grams REAL,
            PRIMARY KEY (ingredientId, fromWeek, source)
        )""",
        """CREATE TABLE stockUse (
            userId INTEGER NOT NULL,
            weekStart TEXT NOT NULL,
            day INTEGER NOT NULL,
            slot TEXT NOT NULL,
            role TEXT NOT NULL DEFAULT 'MEAL',
            ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE,
            fromWeek TEXT NOT NULL,
            source TEXT NOT NULL,
            addedAt TEXT NOT NULL,
            grams REAL,
            PRIMARY KEY (userId, weekStart, day, slot, role, ingredientId, fromWeek, source),
            FOREIGN KEY (userId, weekStart, day, slot) REFERENCES planMeal(userId, weekStart, day, slot) ON DELETE CASCADE
        )""",
        "CREATE INDEX stockUse_ingredient ON stockUse(ingredientId)",
        """CREATE TABLE recipeTopping (
            userId INTEGER NOT NULL REFERENCES appUser(id) ON DELETE CASCADE,
            recipeId INTEGER NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
            ingredientId INTEGER NOT NULL REFERENCES ingredient(id) ON DELETE CASCADE,
            position INTEGER NOT NULL,
            grams REAL NOT NULL,
            PRIMARY KEY (userId, recipeId, ingredientId)
        )""",
        "CREATE INDEX recipeTopping_ingredient ON recipeTopping(ingredientId)",
        """CREATE TABLE accountRequest (
            username TEXT NOT NULL PRIMARY KEY,
            displayName TEXT NOT NULL,
            email TEXT NOT NULL,
            requestedAt TEXT NOT NULL
        )""",
    )

    /** The columns of the log 29.sqm adds. */
    private val diaryColumns = listOf("time", "groupId", "carbsG", "fatG")

    /** The columns 27.sqm adds, by table. */
    private val slotFoodsColumns = mapOf("recipe" to "slotFoods", "planMeal" to "foodsId")

    /** The columns of the log 28.sqm adds. */
    private val loggedFoodColumns = listOf("fibreG", "ingredientId", "foodName", "amount", "unit", "counted", "pickedAt")

    private val labelColumns = listOf(
        "labelBasis", "labelKcal", "labelProteinG", "labelFatG", "labelSaturatedFatG", "labelCarbsG", "labelSugarG",
        "labelFibreG", "labelSodiumMg", "labelSource",
    )

    @Test
    fun aVersionOneDatabaseIsMigratedToTheCurrentSchema() {
        val file = createTempFile("v1", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        val v1 = checkNotNull(javaClass.getResource("/schema/v1.sql")).readText()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                // Comments go first: some contain semicolons. The schema has no "--" inside strings.
                v1.lines().joinToString("\n") { it.substringBefore("--") }
                    .split(";").map { it.trim() }.filter { it.isNotEmpty() }
                    .forEach(statement::execute)
                statement.execute("INSERT INTO recipe (source, section, title, tagsJson, instructions, hasIngredientsBlock, problemsJson, kind) VALUES ('MANUAL', 'own', 'Old', '[]', '', 1, '[]', 'MEAL')")
                statement.execute("PRAGMA user_version = 1")
            }
        }

        val (driver, database) = openDatabase(url)
        driver.close()

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        val tables = listOf(
            "appUser", "userMeta", "recipe", "recipeIngredient", "ingredient", "ingredientAlias", "ingredientPrice",
            "shoppingCheck", "shoppingExtra", "offer", "foodLog", "weight", "offerHistory", "regularPriceHistory", "offerRecording",
        )
        for (table in tables) {
            assertEquals(columns(fresh, table), columns(url, table), "table $table after migration")
        }
        val (_, reopened) = openDatabase(url)
        // Everything from before accounts belongs to account 1, which nobody has claimed yet.
        val owner = reopened.userQueries.selectUnclaimed().executeAsOne()
        assertEquals(1L, owner.id)
        assertTrue(reopened.recipeQueries.selectMine(owner.id).executeAsList().single().rating == null, "existing rows survive, as my recipes")
    }

    @Test
    fun aVersionFourDatabaseKeepsItsRowsAndLooksUpPricesAgainForTheirCategory() {
        val file = createTempFile("v4", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 4 is today's schema without the shop section and picture columns.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipePictureColumns(statement)
                statement.execute("ALTER TABLE offer DROP COLUMN imageUrl")
                statement.execute("ALTER TABLE ingredientPrice DROP COLUMN imageUrl")
                statement.execute("ALTER TABLE ingredient DROP COLUMN section")
                statement.execute("ALTER TABLE ingredientPrice DROP COLUMN category")
                statement.execute("ALTER TABLE ingredientPrice DROP COLUMN subCategory")
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (userId, name, isStaple) VALUES (1, 'Gouda', 1)")
                statement.execute("INSERT INTO onHand (ingredientId, addedAt) VALUES (1, '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredientPrice (name, store, product, eurosPerKg, fetchedAt) VALUES ('Gouda', 'AH', 'AH Gouda', 12.0, '2026-11-14T00:00:00Z')")
                statement.execute("INSERT INTO meta (key, value) VALUES ('pricesFetchedAt', '2026-11-14T00:00:00Z'), ('other', 'kept')")
                statement.execute("PRAGMA user_version = 4")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        for (table in listOf("ingredient", "ingredientPrice")) {
            assertEquals(columns(fresh, table), columns(url, table), "table $table after migration")
        }
        val gouda = db.ingredientQueries.selectIngredientByName(1, "Gouda").executeAsOne()
        assertEquals(null, gouda.section, "automatic until set by hand")
        assertEquals(1L, gouda.isStaple)
        val price = db.priceQueries.selectPrices().executeAsOne()
        assertEquals(12.0, price.eurosPerKg, "the price stays until the lookup replaces it")
        assertEquals(null, price.category)
        assertEquals(null, db.foodQueries.selectMeta("pricesFetchedAt").executeAsOneOrNull(), "so the next check looks prices up again")
        assertEquals("kept", db.foodQueries.selectMeta("other").executeAsOneOrNull())
        driver.close()
    }

    @Test
    fun aVersionFiveDatabaseKeepsItsOffersAndPricesWithoutPictures() {
        val file = createTempFile("v5", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 5 is today's schema without the picture columns.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipePictureColumns(statement)
                statement.execute("ALTER TABLE offer DROP COLUMN imageUrl")
                statement.execute("ALTER TABLE ingredientPrice DROP COLUMN imageUrl")
                statement.execute(
                    "INSERT INTO offer (store, title, deal, price, validFrom, validUntil, url) " +
                        "VALUES ('LIDL', 'Rundergehakt', NULL, 4.29, '2026-11-16', '2026-11-22', 'https://www.lidl.nl/p/rundergehakt/p1')",
                )
                statement.execute("INSERT INTO offerSource (store, fetchedAt) VALUES ('LIDL', '2026-11-15T00:00:00Z')")
                statement.execute(
                    "INSERT INTO ingredientPrice (name, store, product, eurosPerKg, fetchedAt, category, subCategory) " +
                        "VALUES ('Gouda', 'AH', 'AH Gouda', 12.0, '2026-11-14T00:00:00Z', 'Kaas', 'Goudse kaas')",
                )
                statement.execute("INSERT INTO meta (key, value) VALUES ('pricesFetchedAt', '2026-11-14T00:00:00Z')")
                statement.execute("PRAGMA user_version = 5")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        for (table in listOf("offer", "ingredientPrice")) {
            assertEquals(columns(fresh, table), columns(url, table), "table $table after migration")
        }
        val offer = db.offerQueries.selectOffersValidOn("2026-11-18").executeAsOne()
        assertEquals("Rundergehakt" to 4.29, offer.title to offer.price)
        assertEquals(null, offer.imageUrl, "until the store is fetched again")
        assertEquals("2026-11-15T00:00:00Z", db.offerQueries.selectSources().executeAsOne().fetchedAt, "the next fetch comes at its usual time")
        val price = db.priceQueries.selectPrices().executeAsOne()
        assertEquals(Triple(12.0, "Kaas", "Goudse kaas"), Triple(price.eurosPerKg, price.category, price.subCategory))
        assertEquals(null, price.imageUrl, "until the next weekly lookup")
        assertEquals("2026-11-14T00:00:00Z", db.foodQueries.selectMeta("pricesFetchedAt").executeAsOneOrNull(), "no early lookup for pictures")
        driver.close()
    }

    @Test
    fun aVersionSixDatabaseKeepsItsRecipesWithoutPicturesUntilTheNextSync() {
        val file = createTempFile("v6", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 6 is today's schema without the recipe picture columns.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipePictureColumns(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO recipe (userId, source, sourcePath, contentHash, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, rating) " +
                        "VALUES (1, 'COOKING_SITE', 'recipes/ala_mario/index.md', 'abc', 'recipes', 'Ala Mario', '[]', 2, 'Bake.', 1, '[]', 'MEAL', 4)",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, item) VALUES (1, 0, 200, 'g', 'salmon')")
                statement.execute("PRAGMA user_version = 6")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(columns(fresh, "recipe"), columns(url, "recipe"), "table recipe after migration")
        val recipe = db.recipeQueries.selectById(1, 1).executeAsOne()
        assertEquals(Triple("Ala Mario", "abc", 4L), Triple(recipe.title, recipe.contentHash, recipe.rating))
        assertEquals(null to null, recipe.imageSourceHash to recipe.imageVersion, "the next sync reads the picture")
        assertEquals(1, db.recipeQueries.selectIngredients(1).executeAsList().size)
        driver.close()
    }

    @Test
    fun aVersionSevenDatabaseKeepsItsIngredientsWithTheirSections() {
        val file = createTempFile("v7", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 7 is today's schema without the columns for buying ahead.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropBuyAheadColumns(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (userId, name, section) VALUES (1, 'Chicken fillet', 'MEAT'), (1, 'Spinach', NULL)")
                statement.execute("INSERT INTO onHand (ingredientId, addedAt) VALUES (2, '2026-11-01T00:00:00Z')")
                statement.execute("PRAGMA user_version = 7")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(columns(fresh, "ingredient"), columns(url, "ingredient"), "table ingredient after migration")
        assertEquals("MEAT", db.ingredientQueries.selectIngredientByName(1, "Chicken fillet").executeAsOne().section)
        driver.close()
    }

    @Test
    fun aVersionEightDatabaseKeepsItsIngredientsWhenItsTicksGoWithThePantry() {
        val file = createTempFile("v8", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 8 is today's schema without the amount left of a ticked item.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStockAmountColumn(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (userId, name, section) VALUES (1, 'Chicken fillet', 'MEAT'), (1, 'Spinach', NULL)")
                statement.execute(
                    "INSERT INTO onHand (ingredientId, addedAt, fromWeek) VALUES " +
                        "(1, '2026-11-01T00:00:00Z', '2026-11-23'), (2, '2026-11-01T00:00:00Z', NULL)",
                )
                statement.execute("PRAGMA user_version = 8")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        // The ticks went with the pantry (33.sqm); the ingredients stay.
        assertEquals("Chicken fillet:MEAT,Spinach:", single(url, "SELECT name || ':' || coalesce(section, '') FROM ingredient ORDER BY id"))
        driver.close()
    }

    @Test
    fun aVersionNineDatabaseKeepsItsListsAndStartsWithoutOwnItems() {
        val file = createTempFile("v9", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 9 is today's schema without the own items.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropOwnItems(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO shoppingCheck (userId, weekStart, itemKey) VALUES (1, '2026-11-16', 'i12'), (1, '2026-11-16', 'dismissed:stock-up')")
                statement.execute("PRAGMA user_version = 9")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(columns(fresh, "shoppingExtra"), columns(url, "shoppingExtra"), "table shoppingExtra after migration")
        assertEquals(setOf("i12", "dismissed:stock-up"), db.shoppingQueries.selectChecks(1, "2026-11-16").executeAsList().map { it.itemKey }.toSet())
        assertEquals(0L, db.shoppingQueries.countOpenExtras(1).executeAsOne())
        db.shoppingQueries.insertExtra(1, "Coffee", "2026-11-16")
        assertEquals(listOf("Coffee"), db.shoppingQueries.selectExtrasForWeek(1, "2026-11-23").executeAsList().map { it.name })
        driver.close()
    }

    @Test
    fun aVersionTenDatabaseKeepsItsIngredientsWhenItsStockAndMealsGo() {
        val file = createTempFile("v10", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 10 is today's schema without what meals took from the stock.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStockUses(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (userId, name) VALUES (1, 'Chicken fillet'), (1, 'Rice')")
                statement.execute(
                    "INSERT INTO onHand (ingredientId, addedAt, fromWeek, grams) VALUES " +
                        "(1, '2026-11-01T00:00:00Z', '2026-11-23', 600.0), (2, '2026-11-01T00:00:00Z', '2026-11-16', 1000.0)",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '2026-11-23', 0, 'DINNER', 1, 'Chicken', 2.0, 800.0, 40.0, 0, 0, 'EATEN'), " +
                        "(1, '2026-11-23', 1, 'DINNER', 1, 'Chicken', 2.0, 800.0, 40.0, 0, 0, 'PLANNED')",
                )
                statement.execute("PRAGMA user_version = 10")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        // The stock and the meals went with the pantry and the plan (33.sqm); the ingredients stay.
        assertEquals("Chicken fillet,Rice", single(url, "SELECT name FROM ingredient ORDER BY id"))
        driver.close()
    }

    @Test
    fun aVersionElevenDatabaseKeepsItsTicksAsPlainTicksThatRememberNothing() {
        val file = createTempFile("v11", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        // Version 11 is today's schema without what a tick remembers.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropTickMemory(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'sub', '2026-11-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO shoppingCheck (userId, weekStart, itemKey) VALUES " +
                        "(1, '$week', 't:beef'), (1, '$week', 't:leek'), (1, '$week', 'dismissed:stock-up')",
                )
                statement.execute("PRAGMA user_version = 11")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(columns(fresh, "shoppingCheck"), columns(url, "shoppingCheck"), "table shoppingCheck after migration")
        val ticks = db.shoppingQueries.selectChecks(1, week).executeAsList()
        assertEquals(setOf("t:beef", "t:leek", "dismissed:stock-up"), ticks.map { it.itemKey }.toSet())
        assertTrue(ticks.all { it.name == null && it.grams == null && it.pieces == null }, "nothing is known of what was bought")

        // The week's stew needs beef (no catalogue here, so its row is "t:beef") and no leek any more.
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        val scope = UserScope(1, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile())
        val stew = scope.recipes.edits.create(RecipeInput("Stew", 2, "400 | g | beef")).summary
        scope.recipes.picks.pick(week, stew.id, PickInput(2))
        // Still ticked as before, without an amount bought: never "more needed", never "no longer needed".
        val beef = scope.shopping.week.get(week).groups.flatMap { it.rows }.single()
        assertEquals("t:beef" to true, beef.key to beef.checked)
        assertEquals(null to null, beef.boughtGrams to beef.boughtPieces)
        assertFalse(beef.noLongerNeeded)
        driver.close()
    }

    @Test
    fun aVersionTwelveDatabaseKeepsItsOffersAndPricesAndStartsAnEmptyHistory() {
        val file = createTempFile("v12", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        // Version 12 is today's schema without the price history.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropPriceHistory(statement)
                statement.execute(
                    "INSERT INTO offer (store, title, deal, price, validFrom, validUntil) " +
                        "VALUES ('LIDL', 'Rundergehakt', NULL, 4.29, '2026-11-16', '2026-11-22')",
                )
                statement.execute("INSERT INTO offerSource (store, fetchedAt) VALUES ('LIDL', '2026-11-16T01:00:00.123Z')")
                statement.execute(
                    "INSERT INTO ingredientPrice (name, store, product, packSize, packPrice, eurosPerKg, fetchedAt) " +
                        "VALUES ('Gouda', 'AH', 'AH Gouda', '500 g', 6.0, 12.0, '2026-11-14T00:00:00Z')",
                )
                statement.execute("PRAGMA user_version = 12")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        for (table in listOf("offerHistory", "regularPriceHistory")) {
            assertEquals(columns(fresh, table), columns(url, table), "table $table after migration")
        }
        assertEquals("Rundergehakt", db.offerQueries.selectOffersValidOn("2026-11-18").executeAsOne().title)
        assertEquals(12.0, db.priceQueries.selectPrices().executeAsOne().eurosPerKg)
        assertEquals(emptyList(), db.priceHistoryQueries.selectOfferHistory().executeAsList(), "history starts on the first refresh")
        assertEquals(emptyList(), db.priceHistoryQueries.selectRegularPriceHistory().executeAsList())

        // The first refresh after the migration starts the history with what the store offers.
        val lidl = object : OfferSource {
            override val store = Store.LIDL
            override suspend fun fetch() = listOf(Offer(Store.LIDL, "Rundergehakt", null, 4.29, validFrom = "2026-11-16", validUntil = "2026-11-22"))
        }
        runBlocking { sharedOffers(db, listOf(lidl)).refresh(now = Instant.parse("2026-11-17T01:00:00Z")) }
        val row = db.priceHistoryQueries.selectOfferHistory().executeAsOne()
        assertEquals(Triple("LOWER_PRICE", "2026-11-17T01:00:00Z", "2026-11-17T01:00:00Z"), Triple(row.dealKind, row.firstSeen, row.lastSeen))
        driver.close()
    }

    private fun single(url: String, sql: String): String = DriverManager.getConnection(url).use { connection ->
        connection.createStatement().executeQuery(sql).use { rows -> generateSequence { if (rows.next()) rows.getString(1) else null }.joinToString(",") }
    }

    @Test
    fun aVersionThirteenDatabaseKeepsItsTicksAndIngredientsWhenItsStockGoes() {
        val file = createTempFile("v13", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        val next = "2026-11-23"
        // Version 13 is today's schema with one onHand entry per ingredient, by hand or ticked, and uses named by week.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStockSources(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name) VALUES " +
                        "(1, 1, 'Chicken fillet'), (2, 1, 'Rice'), (3, 1, 'Lettuce'), (4, 1, 'Olive oil'), (5, 1, 'Beef'), (6, 2, 'Chicken fillet')",
                )
                // Alice: chicken bought ahead last week, rice stocked up and lettuce used up this week, oil on hand by hand,
                // beef stocked up this week and bought ahead last week (one entry: the second tick added nothing).
                // Bob: chicken of which he has no tick (Alice's tick of his key is hers, and changes nothing of his).
                statement.execute(
                    "INSERT INTO onHand (ingredientId, addedAt, fromWeek, grams) VALUES " +
                        "(1, '2026-11-12T10:00:00Z', '$next', 3600.0), (2, '2026-11-16T10:00:00Z', '$week', 900.0), " +
                        "(3, '2026-11-17T10:00:00Z', '$week', 100.0), (4, '2026-11-01T10:00:00Z', NULL, NULL), " +
                        "(5, '2026-11-10T10:00:00Z', '$week', 800.0), (6, '2026-11-12T10:00:00Z', '$next', 500.0)",
                )
                statement.execute(
                    "INSERT INTO shoppingCheck (userId, weekStart, itemKey) VALUES " +
                        "(1, '2026-11-16', 'ahead:i1'), (1, '$week', 'stock:i2'), (1, '2026-11-09', 'ahead:i5'), (1, '$week', 'stock:i5'), " +
                        "(1, '2026-11-16', 'ahead:i6')",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) " +
                        "VALUES (1, '$week', 0, 'DINNER', 1, 'Bowl', 2.0, 800.0, 40.0, 0, 0, 'EATEN')",
                )
                // Monday's dinner took 100 g of the rice and 50 g of the lettuce.
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, ingredientId, fromWeek, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 2, '$week', '2026-11-16T10:00:00Z', 100.0), (1, '$week', 0, 'DINNER', 3, '$week', '2026-11-17T10:00:00Z', 50.0)",
                )
                statement.execute("PRAGMA user_version = 13")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals("", single(url, "SELECT name FROM sqlite_master WHERE name LIKE '%_old'"), "the old tables are gone")
        // The stock, the meals and what they took went with the pantry and the plan (33.sqm); the ticks and ingredients stay.
        assertEquals("5:6", single(url, "SELECT (SELECT count(*) FROM shoppingCheck) || ':' || (SELECT count(*) FROM ingredient)"))
        driver.close()
    }

    /**
     * Rows as the old server wrote them through its API (the check on a copy of dev.db for PR 126): stock that
     * meals used up, so only what they took is left of it, and a used-up item merged into what was bought ahead. 13.sqm
     * rebuilds the stock from them, and 33.sqm drops it.
     */
    @Test
    fun aVersionThirteenDatabaseWrittenByTheOldServerKeepsItsTicks() {
        val file = createTempFile("v13", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        val next = "2026-11-23"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStockSources(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'tester', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Tuna'), (2, 1, 'Chicken fillet'), (3, 1, 'Minced beef')")
                // Tuna stocked up this week (200 g). Chicken bought ahead on this week's list (500 g) and stocked up on
                // next week's, which added nothing. Minced beef bought ahead (262.5 g), then 75 g of it used up on this
                // week's list, which the old server added to that entry and counted from this week.
                statement.execute(
                    "INSERT INTO shoppingCheck (userId, weekStart, itemKey) VALUES " +
                        "(1, '$week', 'stock:i1'), (1, '$week', 'ahead:i2'), (1, '$next', 'stock:i2'), (1, '$week', 'ahead:i3')",
                )
                statement.execute("INSERT INTO onHand (ingredientId, addedAt, fromWeek, grams) VALUES (3, '2026-11-16T00:28:24.382531489Z', '$week', 75.0)")
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Tuna bowl', 1.75, 800.0, 40.0, 0, 0, 'EATEN'), " +
                        "(1, '$next', 2, 'DINNER', 2, 'Chicken Boursin', 2.0, 800.0, 40.0, 0, 0, 'EATEN'), " +
                        "(1, '$next', 3, 'LUNCH', 2, 'Chicken Boursin', 1.0, 400.0, 20.0, 1, 0, 'PLANNED'), " +
                        "(1, '$next', 4, 'DINNER', 3, 'Bolognese', 2.0, 800.0, 40.0, 0, 0, 'EATEN'), " +
                        "(1, '$next', 5, 'LUNCH', 3, 'Bolognese', 1.5, 600.0, 30.0, 1, 0, 'EATEN')",
                )
                // The tuna and the chicken were used up by their dinners (the chicken's leftover lunch kept its own share);
                // the bolognese and its lunch took 262.5 g of the merged minced beef.
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, ingredientId, fromWeek, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, '$week', '2026-11-16T00:28:24.795235719Z', 200.0), " +
                        "(1, '$next', 2, 'DINNER', 2, '$next', '2026-11-16T00:28:25.283499610Z', 333.333333333333), " +
                        "(1, '$next', 3, 'LUNCH', 2, '$next', '2026-11-16T00:28:25.283499610Z', 166.666666666667), " +
                        "(1, '$next', 4, 'DINNER', 3, '$week', '2026-11-16T00:28:24.382531489Z', 150.0), " +
                        "(1, '$next', 5, 'LUNCH', 3, '$week', '2026-11-16T00:28:24.382531489Z', 112.5)",
                )
                statement.execute("PRAGMA user_version = 13")
            }
        }

        val (driver, db) = openDatabase(url)

        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        // The stock and the meals went with the pantry and the plan (33.sqm); the ticks stay.
        assertEquals("$week:ahead:i2,$week:ahead:i3,$week:stock:i1,$next:stock:i2", single(url, "SELECT weekStart || ':' || itemKey FROM shoppingCheck ORDER BY weekStart, itemKey"))
        driver.close()
    }

    /** Every table of the database at [url] as SQLite has it ([shape]), by name. */
    private fun shapes(url: String): Map<String, List<String>> =
        single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
            .associateWith { shape(url, it) }

    @Test
    fun aVersionFourteenDatabaseKeepsEveryHistoryRowWithTheNewColumnsEmpty() {
        val file = createTempFile("v14", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val open = "2026-11-16T03:00:00Z"
        // Version 14 is today's schema without the history's category, address and price per litre, and without recordings.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropVerdictRecords(statement)
                // An oil offer still open at the last recording, one that ended, and another store's.
                statement.execute(
                    "INSERT INTO offerHistory (id, store, productKey, packKey, title, packSize, ingredient, deal, dealKind, dealPacks, dealFree, " +
                        "dealPercent, dealEuros, price, originalPrice, paidShare, eurosPerKg, eurosPerPiece, validFrom, validUntil, firstSeen, lastSeen) VALUES " +
                        "(1, 'AH', 'ah olijfolie', '750 ml', 'AH Olijfolie', '750 ml', 'Olive oil', 'voor 4,50', 'LOWER_PRICE', 1, NULL, NULL, 4.5, " +
                        "NULL, 6.0, 0.75, NULL, NULL, '2026-11-16', '2026-11-22', '2026-11-14T03:00:00Z', '$open'), " +
                        "(2, 'AH', 'ah kipfilet', '500 g', 'AH Kipfilet', '500 g', NULL, '1+1 gratis', 'X_PLUS_Y_FREE', 2, 1, NULL, NULL, " +
                        "NULL, 8.0, 0.5, 8.0, NULL, '2026-11-09', '2026-11-15', '2026-11-09T03:00:00Z', '2026-11-15T03:00:00Z'), " +
                        "(3, 'JUMBO', 'kaas', '', 'Kaas', NULL, NULL, '25% korting', 'PERCENT_OFF', 1, NULL, 25.0, NULL, " +
                        "2.25, 3.0, 0.75, NULL, NULL, '2026-11-16', '2026-11-22', '$open', '$open')",
                )
                statement.execute(
                    "INSERT INTO regularPriceHistory (name, store, product, packSize, packPrice, eurosPerKg, firstSeen, lastSeen) " +
                        "VALUES ('Olive oil', 'AH', 'AH Olijfolie', '750 ml', 6.0, 8.0, '2026-11-14T00:00:00Z', '2026-11-14T00:00:00Z')",
                )
                statement.execute("PRAGMA user_version = 14")
            }
        }
        // Each history row in full, as text, by the columns version 14 has.
        val oldColumns = listOf("offerHistory", "regularPriceHistory").associateWith { columns(url, it) }
        fun rows() = oldColumns.map { (table, columns) ->
            single(url, "SELECT ${columns.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" }} FROM $table ORDER BY id")
        }
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM offerHistory WHERE category IS NOT NULL OR url IS NOT NULL OR eurosPerLitre IS NOT NULL"))
        assertEquals("0", single(url, "SELECT count(*) FROM offerRecording"), "recordings start with the next refresh")

        // The next refresh continues the open period without a new row, and gives it what it lacked.
        val ah = object : OfferSource {
            override val store = Store.AH
            override suspend fun fetch() = listOf(
                Offer(
                    Store.AH, "AH Olijfolie", "voor 4,50", null, 6.0, "750 ml", "Olie en azijn", "2026-11-16", "2026-11-22",
                    "https://www.ah.nl/producten/product/wi1234",
                ),
            )
        }
        runBlocking { sharedOffers(db, listOf(ah)).refresh(now = Instant.parse("2026-11-17T03:00:00Z")) }
        val periods = db.priceHistoryQueries.selectOfferHistory().executeAsList().filter { it.store == "AH" }
        assertEquals(listOf(2L, 1L), periods.map { it.id }, "no new row")
        val oil = periods.single { it.id == 1L }
        assertEquals(listOf("2026-11-17T03:00:00Z", "Olie en azijn", "https://www.ah.nl/producten/product/wi1234"), listOf(oil.lastSeen, oil.category, oil.url))
        assertTrue(oil.eurosPerLitre?.let { abs(it - 6.0) < 1e-9 } == true, "4,50 for 750 ml: ${oil.eurosPerLitre}")
        assertEquals("AH:1", single(url, "SELECT store || ':' || offers FROM offerRecording"))
        driver.close()
    }

    @Test
    fun aVersionFifteenDatabaseKeepsEveryTickWithNothingKnownOfWhatItSaved() {
        val file = createTempFile("v15", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        // Version 15 is today's schema without what a tick's offer saved.
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropTickSavings(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Kipfilet'), (2, 2, 'Kipfilet')")
                // Alice: a row of her meals that remembers what it said, a plain tick from before that, advice and a
                // dismissed group. Bob: his own row.
                statement.execute(
                    "INSERT INTO shoppingCheck (userId, weekStart, itemKey, name, grams, pieces) VALUES " +
                        "(1, '$week', 'i1', 'Kipfilet', 1000.0, NULL), (1, '$week', 't:leek', NULL, NULL, NULL), " +
                        "(1, '$week', 'stock:i1', NULL, NULL, NULL), (1, '$week', 'dismissed:buy-ahead', NULL, NULL, NULL), " +
                        "(2, '$week', 'i2', 'Kipfilet', 500.0, 2.0)",
                )
                statement.execute("PRAGMA user_version = 15")
            }
        }
        val oldColumns = columns(url, "shoppingCheck")
        fun rows() = single(url, "SELECT ${oldColumns.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" }} FROM shoppingCheck ORDER BY userId, itemKey")
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every tick as it was")
        assertEquals("5:0", single(url, "SELECT count(*) || ':' || (count(saving) + count(savingStore)) FROM shoppingCheck"))

        // Alice's chicken is still ticked with what it said, and nothing is known of what it saved: the app
        // works that out as before.
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        val scope = UserScope(1, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile())
        val chicken = scope.recipes.edits.create(RecipeInput("Chicken", 1, "1000 | g | kipfilet")).summary
        scope.recipes.picks.pick(week, chicken.id, PickInput(1))
        val row = scope.shopping.week.get(week).groups.flatMap { it.rows }.single()
        assertEquals(listOf("i1", true, 1000.0, null), listOf(row.key, row.checked, row.boughtGrams, row.boughtSaving))
        driver.close()
    }

    /**
     * Version 16 is the schema of 15.sqm, which servers before the bank (issue 205) run. Under option 1(a)
     * of that issue every recipe the account sees stays one of its recipes and in the rotation, so a released
     * app lists the same recipes and the planner picks from the same ones. A recipe whose file had left the
     * site was hidden; it goes to the bank, where it stays hidden until its file is back.
     */
    @Test
    fun aVersionSixteenDatabaseKeepsEveryRecipeItShowsAddedAndInTheRotation() {
        val file = createTempFile("v16", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipeBank(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                // Alice: a site meal she rated, a site sauce, one whose file left the site, one of her own (her
                // breakfast routine) and one Claude wrote. Bob: a meal of his own site.
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, sourcePath, contentHash, section, title, tagsJson, servings, instructions, " +
                        "hasIngredientsBlock, problemsJson, kind, mealSlotsJson, removedAt, rating, imageSourceHash, imageVersion) VALUES " +
                        "(1, 1, 'COOKING_SITE', 'recipes/stew.md', 'h1', 'recipes', 'Stew', '[]', 4, '', 1, '[]', 'MEAL', '[\"DINNER\"]', NULL, 4, 'p1', 'v1'), " +
                        "(2, 1, 'COOKING_SITE', 'sauces/salsa.md', 'h2', 'sauces', 'Salsa', '[]', 2, '', 1, '[]', 'COMPONENT', NULL, NULL, NULL, NULL, NULL), " +
                        "(3, 1, 'COOKING_SITE', 'recipes/gone.md', 'h3', 'recipes', 'Gone', '[]', 2, '', 1, '[]', 'MEAL', NULL, '2026-11-02T00:00:00Z', 5, NULL, NULL), " +
                        "(4, 1, 'MANUAL', NULL, NULL, 'own', 'Porridge', '[]', 1, '', 1, '[]', 'MEAL', '[\"BREAKFAST\"]', NULL, NULL, NULL, NULL), " +
                        "(5, 1, 'GENERATED', NULL, NULL, 'own', 'Curry', '[]', 4, '', 1, '[]', 'MEAL', NULL, NULL, 3, NULL, NULL), " +
                        "(6, 2, 'COOKING_SITE', 'recipes/stew.md', 'h1', 'recipes', 'Bob stew', '[]', 4, '', 1, '[]', 'MEAL', NULL, NULL, NULL, NULL, NULL)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, item) VALUES (1, 0, 500, 'g', 'beef'), (3, 0, 1, NULL, 'onion'), (6, 0, 400, 'g', 'beef')",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked) " +
                        "VALUES (1, '2026-11-16', 0, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 0)",
                )
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'shops', '[\"AH\"]')")
                statement.execute("PRAGMA user_version = 16")
            }
        }
        val oldColumns = columns(url, "recipe")
        fun recipes() = single(url, "SELECT ${oldColumns.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" }} FROM recipe ORDER BY id")
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = recipes() to counts()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, recipes() to counts(), "every row as it was, in every table")
        assertEquals(
            "1:1:1,2:1:1,3:0:0,4:1:1,5:1:1,6:1:1",
            single(url, "SELECT id || ':' || (addedAt IS NOT NULL) || ':' || inRotation FROM recipe ORDER BY id"),
            "all but the recipe that had left the site are added and in the rotation",
        )

        // The installed app lists what it listed before: every recipe but the one that had left the site.
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile())
        val alice = scope(1).recipes
        assertEquals(listOf("Curry", "Porridge", "Salsa", "Stew"), alice.view.list().map { it.title })
        assertTrue(alice.view.list().all { it.added && it.inRotation && !it.removedFromSite })
        assertEquals(4, alice.view.list().single { it.title == "Stew" }.rating, "the rating stays")
        assertEquals(emptyList(), alice.view.bank(), "the recipe that had left the site is hidden in the bank")
        assertEquals(listOf("Bob stew"), scope(2).recipes.view.list().map { it.title })

        // With its file back on the site, it is in the bank with its rating, not among Alice's recipes.
        val parser = HugoRecipeParser()
        val pages = listOf("recipes/stew.md" to "h1", "sauces/salsa.md" to "h2", "recipes/gone.md" to "h3b").map { (path, hash) ->
            SitePage(parser.parse(path, "---\ntitle: ${path.substringAfter('/').removeSuffix(".md")}\n---\n```ingredients\nservings: 2\n1 | | onion\n```"), hash)
        }
        alice.bankSync.syncCookingSite(pages)
        val gone = alice.view.bank().single()
        assertEquals(Triple(3L, false, 5), Triple(gone.id, gone.added, gone.rating))
        assertEquals(listOf("Curry", "Porridge", "Salsa", "Stew"), alice.view.list().map { it.title })
        driver.close()
    }

    /**
     * Version 17 is the schema of 16.sqm, which servers before adjusted meals (issue 226) run. Its meals and stock go
     * with the plan and the pantry (33.sqm); every other row stays.
     */
    @Test
    fun aVersionSeventeenDatabaseKeepsEveryRowButThoseOfThePlanAndThePantry() {
        val file = createTempFile("v17", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropMealLines(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Beef'), (2, 1, 'Egg'), (3, 2, 'Beef')")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1), " +
                        "(2, 2, 'MANUAL', 'own', 'Bob stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1)",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES (1, 0, 400, 'g', 'WEIGHT', 400, 'beef'), (2, 0, 400, 'g', 'WEIGHT', 400, 'beef')")
                // Alice: an eaten dinner that took beef from her stock, and its leftover lunch. Bob: a planned dinner.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 0, 'EATEN'), (1, '$week', 1, 'LUNCH', 1, 'Stew', 1.0, 600.0, 40.0, 1, 0, 'PLANNED'), " +
                        "(2, '$week', 0, 'DINNER', 2, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'PLANNED')",
                )
                statement.execute("INSERT INTO stock (ingredientId, fromWeek, source, addedAt, grams) VALUES (1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 600.0)")
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, ingredientId, fromWeek, source, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), (1, '$week', 1, 'LUNCH', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0)",
                )
                statement.execute("PRAGMA user_version = 17")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts(), "every row as it was, in every table it keeps")
        driver.close()
    }

    /**
     * Version 18 is the schema of 17.sqm, which servers before a recipe's toppings (issue 226) run. Its meals and what
     * was added to them go with the plan (33.sqm); every other row stays.
     */
    @Test
    fun aVersionEighteenDatabaseKeepsEveryRowButThoseOfThePlan() {
        val file = createTempFile("v18", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipeToppings(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Rice'), (2, 1, 'Egg'), (3, 2, 'Rice')")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Bowl', '[]', 1, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1), " +
                        "(2, 2, 'MANUAL', 'own', 'Bob bowl', '[]', 1, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1)",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES (1, 0, 100, 'g', 'WEIGHT', 100, 'rice'), (2, 0, 100, 'g', 'WEIGHT', 100, 'rice')")
                // Alice's bowl had an egg added; Bob's is as planned.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Bowl', 1.0, 400.0, 10.0, 0, 0, 'EATEN'), (2, '$week', 0, 'DINNER', 2, 'Bob bowl', 1.0, 400.0, 10.0, 0, 0, 'PLANNED')",
                )
                statement.execute("INSERT INTO mealLine (userId, weekStart, day, slot, ingredientId, grams) VALUES (1, '$week', 0, 'DINNER', 2, 60.0)")
                statement.execute("PRAGMA user_version = 18")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts(), "every row as it was, in every table it keeps")
        driver.close()
    }

    /**
     * Version 19 is the schema of 18.sqm, which servers before prepped meals (issue 234) run. Two columns of the recipes
     * are added, which no recipe has set; its meals, toppings and stock go with the plan and the pantry (33.sqm), and
     * every other row stays.
     */
    @Test
    fun aVersionNineteenDatabaseKeepsEveryRowButThoseOfThePlanAndNoRecipeKeeps() {
        val file = createTempFile("v19", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropPreps(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Beef'), (2, 1, 'Egg'), (3, 2, 'Beef')")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1), " +
                        "(2, 2, 'MANUAL', 'own', 'Bob stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1)",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES (1, 0, 400, 'g', 'WEIGHT', 400, 'beef'), (2, 0, 400, 'g', 'WEIGHT', 400, 'beef')")
                statement.execute("INSERT INTO recipeTopping (userId, recipeId, ingredientId, position, grams) VALUES (1, 1, 2, 0, 60.0)")
                // Alice: an eaten dinner that took beef from her stock, its leftover lunch, and an adjusted meal. Bob: a planned dinner.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 0, 'EATEN'), (1, '$week', 1, 'LUNCH', 1, 'Stew', 1.0, 600.0, 40.0, 1, 0, 'PLANNED'), " +
                        "(1, '$week', 3, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'PLANNED'), (2, '$week', 0, 'DINNER', 2, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'PLANNED')",
                )
                statement.execute("INSERT INTO mealLine (userId, weekStart, day, slot, ingredientId, grams) VALUES (1, '$week', 3, 'DINNER', 2, 60.0)")
                statement.execute("INSERT INTO stock (ingredientId, fromWeek, source, addedAt, grams) VALUES (1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 600.0)")
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, ingredientId, fromWeek, source, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), (1, '$week', 1, 'LUNCH', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0)",
                )
                statement.execute("PRAGMA user_version = 19")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts(), "every row as it was, in every table it keeps")
        assertEquals(listOf(), columns(url, "recipe").filter { it.startsWith("keeps") }, "no recipe keeps: the columns went with 36.sqm")
        driver.close()
    }

    /**
     * Version 20 is the schema of 19.sqm, which servers before sides (issue 234, step 2) run. 19.sqm rebuilds stockUse,
     * which goes with the pantry later (33.sqm), as do the meals and batches; every other row stays.
     */
    @Test
    fun aVersionTwentyDatabaseKeepsEveryRowButThoseOfThePlanAndThePantry() {
        val file = createTempFile("v20", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStockUseRoles(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Beef'), (2, 1, 'Lettuce'), (3, 2, 'Beef')")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt, inRotation, keepsDays) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1, 3), " +
                        "(2, 1, 'MANUAL', 'own', 'Salad', '[]', 4, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1, 3), " +
                        "(3, 2, 'MANUAL', 'own', 'Bob stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-11-01T00:00:00Z', 1, NULL)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef'), (2, 0, 400, 'g', 'WEIGHT', 400, 'lettuce'), (3, 0, 400, 'g', 'WEIGHT', 400, 'beef')",
                )
                // Alice: an eaten dinner and a prepped batch made on Tuesday, each with what it took of the beef; a dinner still to eat.
                // Bob: an eaten dinner that took beef of his own.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 0, 'EATEN'), (1, '$week', 1, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'EATEN'), " +
                        "(1, '$week', 2, 'LUNCH', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'PLANNED'), (1, '$week', 3, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 0, 'PLANNED'), " +
                        "(2, '$week', 0, 'DINNER', 3, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'EATEN')",
                )
                statement.execute("INSERT INTO prep (id, userId, recipeId, madeOn, lastDay, vacuum) VALUES (1, 1, 1, '2026-11-17', '2026-11-20', 0)")
                statement.execute("INSERT INTO prepPortion (userId, weekStart, day, slot, role, prepId, portions) VALUES (1, '$week', 1, 'DINNER', 'MEAL', 1, NULL), (1, '$week', 2, 'LUNCH', 'MEAL', 1, NULL)")
                statement.execute("INSERT INTO stock (ingredientId, fromWeek, source, addedAt, grams) VALUES (1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 400.0), (3, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 800.0)")
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, ingredientId, fromWeek, source, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), (1, '$week', 1, 'DINNER', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), " +
                        "(1, '$week', 2, 'LUNCH', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), (2, '$week', 0, 'DINNER', 3, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0)",
                )
                statement.execute("PRAGMA user_version = 20")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts(), "every row as it was, in every table it keeps")
        driver.close()
    }

    @Test
    fun aVersionTwentyOneDatabaseKeepsEveryRowAndNoRecipeIsAStandardMeal() {
        val file = createTempFile("v21", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropStandardMeals(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple) VALUES (1, 1, 'Beef', 0), (2, 1, 'Bread', 1), (3, 2, 'Beef', 0)")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, mealSlotsJson, addedAt, inRotation, keepsDays) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '[\"LUNCH\",\"DINNER\"]', '2026-11-01T00:00:00Z', 1, 3), " +
                        "(2, 1, 'MANUAL', 'own', 'Beef toast', '[]', 1, '', 1, '[]', 'MEAL', '[\"LUNCH\"]', '2026-11-01T00:00:00Z', 0, NULL), " +
                        "(3, 2, 'MANUAL', 'own', 'Bob stew', '[]', 2, '', 1, '[]', 'MEAL', NULL, '2026-11-01T00:00:00Z', 1, NULL)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef'), (2, 0, 100, 'g', 'WEIGHT', 100, 'beef'), (2, 1, 80, 'g', 'WEIGHT', 80, 'bread'), (3, 0, 400, 'g', 'WEIGHT', 400, 'beef')",
                )
                // Alice: a batch of stew made on Tuesday (eaten) with Wednesday's lunch skipped, what it took of the beef; Bob: a dinner.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 1, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'EATEN'), (1, '$week', 2, 'LUNCH', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'SKIPPED'), " +
                        "(2, '$week', 0, 'DINNER', 3, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'EATEN')",
                )
                statement.execute("INSERT INTO prep (id, userId, recipeId, madeOn, lastDay, vacuum) VALUES (1, 1, 1, '2026-11-17', '2026-11-20', 0)")
                statement.execute("INSERT INTO prepPortion (userId, weekStart, day, slot, role, prepId, portions) VALUES (1, '$week', 1, 'DINNER', 'MEAL', 1, NULL), (1, '$week', 2, 'LUNCH', 'MEAL', 1, NULL)")
                statement.execute("INSERT INTO stock (ingredientId, fromWeek, source, addedAt, grams) VALUES (1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 600.0)")
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, role, ingredientId, fromWeek, source, addedAt, grams) VALUES " +
                        "(1, '$week', 1, 'DINNER', 'MEAL', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0), (1, '$week', 2, 'LUNCH', 'MEAL', 1, '$week', 'STOCK_UP', '2026-11-15T00:00:00Z', 200.0)",
                )
                statement.execute("PRAGMA user_version = 21")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        // What a recipe keeps went with 36.sqm, which its own test compares.
        val columns = listOf("id", "userId", "title", "kind", "mealSlotsJson", "addedAt", "inRotation")
        fun recipes() = single(url, "SELECT ${columns.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" }} FROM recipe ORDER BY id")
        // The lines gain a column in a later version: compared by those they had.
        val lineColumns = columns(url, "recipeIngredient")
        val lines = rowsOf(url, "recipeIngredient", lineColumns)
        val before = Triple(counts(), recipes(), everythingBut(url, "recipe", "recipeIngredient"))

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, Triple(counts(), recipes(), everythingBut(url, "recipe", "recipeIngredient", "planPick", "offerExclusion", "accountRequest", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto")), "every row as it was, in every table")
        assertEquals(lines, rowsOf(url, "recipeIngredient", lineColumns))
        assertFalse("standardMeal" in columns(url, "recipe"), "no recipe is a standard meal: the column went with 36.sqm")
        driver.close()
    }

    @Test
    fun aVersionTwentyTwoDatabaseKeepsEveryRowButThoseOfThePlan() {
        val file = createTempFile("v22", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropPlanPicks(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple) VALUES (1, 1, 'Beef', 0), (2, 2, 'Beef', 0)")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, mealSlotsJson, addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 4, '', 1, '[]', 'MEAL', '[\"DINNER\"]', '2026-11-01T00:00:00Z', 1), " +
                        "(2, 1, 'MANUAL', 'own', 'Soup', '[]', 4, '', 1, '[]', 'MEAL', '[\"DINNER\"]', '2026-11-01T00:00:00Z', 1), " +
                        "(3, 2, 'MANUAL', 'own', 'Bob stew', '[]', 4, '', 1, '[]', 'MEAL', NULL, '2026-11-01T00:00:00Z', 1)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item) VALUES " +
                        "(1, 0, 1600, 'g', 'WEIGHT', 1600, 'beef'), (2, 0, 1200, 'g', 'WEIGHT', 1200, 'beef'), (3, 0, 1600, 'g', 'WEIGHT', 1600, 'beef')",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 1, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'EATEN'), (2, '$week', 0, 'DINNER', 3, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'PLANNED')",
                )
                statement.execute("PRAGMA user_version = 22")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        // The recipes and their lines gain a column in a later version: compared by those they had.
        val recipeColumns = keptColumns(url, "recipe") to columns(url, "recipeIngredient")
        fun recipes() = rowsOf(url, "recipe", recipeColumns.first) to rowsOf(url, "recipeIngredient", recipeColumns.second)
        val before = Triple(counts(), recipes(), everythingBut(url, "planPick", "recipe", "recipeIngredient"))

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(
            before,
            Triple(counts(), recipes(), everythingBut(url, "planPick", "recipe", "recipeIngredient", "offerExclusion", "accountRequest", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto")),
            "every row as it was, in every table",
        )
        driver.close()
    }

    @Test
    fun aVersionTwentyThreeDatabaseKeepsEveryRowAndStartsWithNoExclusion() {
        val file = createTempFile("v23", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropOfferExclusions(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple) VALUES (1, 1, 'Curry powder', 0), (2, 2, 'Curry powder', 0)")
                statement.execute("INSERT INTO ingredientAlias (userId, text, ingredientId) VALUES (1, 'curry', 1), (2, 'curry', 2)")
                statement.execute(
                    "INSERT INTO offer (store, title, deal, price, originalPrice, packSize, category, validFrom, validUntil, url, imageUrl) VALUES " +
                        "('JUMBO', 'Hela curry', '25% korting', NULL, NULL, NULL, NULL, '2026-11-18', '2026-11-24', NULL, NULL)",
                )
                statement.execute("PRAGMA user_version = 23")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts() to everythingBut(url, "offerExclusion")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to everythingBut(url, "offerExclusion", "accountRequest", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"), "every row as it was, in every table")
        assertEquals("0", single(url, "SELECT count(*) FROM offerExclusion"), "no exclusion yet")

        // Alice says Jumbo's Hela curry is no curry powder; Bob's match stays.
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile())
        scope(1).offerExclusions.exclude(OfferExclusionRequest(Store.JUMBO, "Hela curry", 1))
        fun matched(id: Long) = scope(id).ingredients.matchTerms().let { offers.state(LocalDate.parse("2026-11-18"), it).offers.single().ingredientId }
        assertEquals(null to 2L, matched(1) to matched(2))
        assertEquals("1:JUMBO:hela curry:1", single(url, "SELECT userId || ':' || store || ':' || titleKey || ':' || ingredientId FROM offerExclusion"))
        driver.close()
    }

    @Test
    fun aVersionTwentyFourDatabaseKeepsEveryRow() {
        val file = createTempFile("v24", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropAccountRequests(statement)
                statement.execute("INSERT INTO appUser (id, subject, username, createdAt) VALUES (1, 'alice', 'alice', '2026-11-01T00:00:00Z'), (2, 'bob', 'Bob', '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple) VALUES (1, 1, 'Curry powder', 0), (2, 2, 'Curry powder', 0)")
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'profile', '{}')")
                statement.execute("PRAGMA user_version = 24")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val before = counts() to everythingBut(url, "accountRequest")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to everythingBut(url, "accountRequest", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"), "every row as it was, in every table")
        driver.close()
    }

    /**
     * Version 25 is the schema of 24.sqm, which servers before lines of their own ingredient (issue 340) run. Every row
     * stays, every line is looked up by its text as before, and the recipes taken from the cooking site long ago are the
     * account's own copies: a later sync changes none of them, also not one whose file had left the site already, which
     * loses that mark, and none keeps or loses its picture. Its plan, prep and toppings go with 33.sqm.
     */
    @Test
    fun aVersionTwentyFiveDatabaseKeepsEveryRowAndItsTakenRecipesNoLongerFollowTheSite() {
        val file = createTempFile("v25", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropLineIngredients(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple) VALUES (1, 1, 'Beef', 1), (2, 1, 'Egg', 0), (3, 2, 'Beef', 0)")
                statement.execute("INSERT INTO ingredientAlias (userId, text, ingredientId) VALUES (1, 'beef', 1), (2, 'beef', 3)")
                // Alice: a stew taken long ago, with its picture, a prep, a topping, a plan and a standard meal; a soup taken
                // whose file left the site; a curry in the bank and one in the bank whose file left; porridge of her own.
                // Bob: the same stew, taken from the same site.
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, sourcePath, contentHash, section, title, tagsJson, servings, instructions, hasIngredientsBlock, " +
                        "problemsJson, kind, mealSlotsJson, removedAt, rating, imageSourceHash, imageVersion, addedAt, inRotation, keepsDays, standardMeal) VALUES " +
                        "(1, 1, 'COOKING_SITE', 'recipes/stew.md', 'h1', 'recipes', 'Stew', '[\"winter\"]', 4, 'Brown it.', 1, '[]', 'MEAL', '[\"DINNER\"]', NULL, 4, 'p1', 'v1', '2026-02-01T00:00:00Z', 1, 3, 1), " +
                        "(2, 1, 'COOKING_SITE', 'soup/gone.md', 'h2', 'soup', 'Gone soup', '[]', 2, '', 1, '[]', 'MEAL', NULL, '2026-06-01T00:00:00Z', NULL, NULL, NULL, '2026-02-01T00:00:00Z', 0, NULL, 0), " +
                        "(3, 1, 'COOKING_SITE', 'recipes/curry.md', 'h3', 'recipes', 'Curry', '[]', 2, '', 1, '[]', 'MEAL', NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 0), " +
                        "(4, 1, 'COOKING_SITE', 'recipes/old.md', 'h4', 'recipes', 'Old', '[]', 2, '', 1, '[]', 'MEAL', NULL, '2026-06-01T00:00:00Z', NULL, NULL, NULL, NULL, 0, NULL, 0), " +
                        "(5, 1, 'MANUAL', NULL, NULL, 'own', 'Porridge', '[]', 1, '', 1, '[]', 'MEAL', '[\"BREAKFAST\"]', NULL, NULL, NULL, NULL, '2026-02-01T00:00:00Z', 1, NULL, 0), " +
                        "(6, 2, 'COOKING_SITE', 'recipes/stew.md', 'h1', 'recipes', 'Bob stew', '[]', 4, '', 1, '[]', 'MEAL', NULL, NULL, NULL, NULL, NULL, '2026-02-01T00:00:00Z', 1, NULL, 0)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, groupName) VALUES " +
                        "(1, 0, 1200, 'g', 'WEIGHT', 1200, 'beef', 'Stew'), (1, 1, 1, 'onion', 'COUNT', NULL, 'large', 'Stew'), (2, 0, 1, NULL, NULL, NULL, 'leek', NULL), " +
                        "(3, 0, 300, 'g', 'WEIGHT', 300, 'beef', NULL), (4, 0, 300, 'g', 'WEIGHT', 300, 'beef', NULL), (5, 0, 80, 'g', 'WEIGHT', 80, 'oats', NULL), " +
                        "(6, 0, 1200, 'g', 'WEIGHT', 1200, 'beef', NULL)",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 1, 'DINNER', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'EATEN'), (1, '$week', 2, 'LUNCH', 1, 'Stew', 1.0, 600.0, 40.0, 0, 1, 'PLANNED'), " +
                        "(2, '$week', 0, 'DINNER', 6, 'Bob stew', 1.0, 600.0, 40.0, 0, 0, 'PLANNED')",
                )
                statement.execute("INSERT INTO prep (id, userId, recipeId, madeOn, lastDay, vacuum) VALUES (1, 1, 1, '2026-11-17', '2026-11-19', 0)")
                statement.execute("INSERT INTO prepPortion (userId, weekStart, day, slot, role, prepId, portions) VALUES (1, '$week', 1, 'DINNER', 'MEAL', 1, NULL), (1, '$week', 2, 'LUNCH', 'MEAL', 1, NULL)")
                statement.execute("INSERT INTO recipeTopping (userId, recipeId, ingredientId, position, grams) VALUES (1, 1, 2, 0, 60.0)")
                statement.execute("INSERT INTO planPick (userId, weekStart, recipeId, refused, position) VALUES (1, '2026-11-23', 1, 0, 0)")
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'shops', '[\"LIDL\"]')")
                statement.execute("PRAGMA user_version = 25")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val recipeColumns = keptColumns(url, "recipe") - "removedAt"
        val lineColumns = columns(url, "recipeIngredient")
        fun rows() = listOf(rowsOf(url, "recipe", recipeColumns), rowsOf(url, "recipeIngredient", lineColumns))
        fun removed() = single(url, "SELECT id || ':' || (removedAt IS NOT NULL) FROM recipe ORDER BY id")
        val before = listOf(counts(), rows(), everythingBut(url, "recipe", "recipeIngredient"))
        assertEquals("1:0,2:1,3:0,4:1,5:0,6:0", removed())

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        val after = listOf(counts(), rows(), everythingBut(url, "recipe", "recipeIngredient", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        assertEquals(before, after, "every row as it was, in every table")
        assertEquals("1:0,2:0,3:0,4:1,5:0,6:0", removed(), "the taken soup is no longer marked; the bank's curry whose file left still is")
        assertEquals("", single(url, "SELECT group_concat(id) FROM recipeIngredient WHERE ingredientId IS NOT NULL"), "no line has an ingredient of its own")
        assertEquals("", single(url, "SELECT group_concat(id) FROM recipe WHERE editedAt IS NOT NULL"), "none saved in the app")

        // Alice's site: the stew changed, the soup still gone, the curry changed, the old one back.
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) })
        val alice = scope(1)
        val stew = alice.recipes.view.find(1)!!
        val parser = HugoRecipeParser()
        fun site(vararg files: Pair<String, String>) = files.map { (path, hash) ->
            SitePage(parser.parse(path, "---\ntitle: New ${path.substringAfter('/').removeSuffix(".md")}\n---\n```ingredients\nservings: 2\n100 | g | beef\n```"), hash)
        }
        val pages = site("recipes/stew.md" to "h1b", "recipes/curry.md" to "h3b", "recipes/old.md" to "h4")
        // The curry and the old one are the bank's; the stew is taken, and the soup's file is gone from a copy that is hers.
        assertEquals(Triple(2, 0, 1), alice.recipes.bankSync.syncCookingSite(pages).let { Triple(it.updated, it.removed, it.unchanged) })
        alice.pictures.sync(pages)
        assertEquals(stew, alice.recipes.view.find(1), "the stew as it was, picture and all")
        assertEquals("/api/recipes/1/image?v=v1", stew.summary.imageUrl)
        assertEquals(listOf("Gone soup", "Porridge", "Stew"), alice.recipes.view.list().map { it.title })
        assertTrue(alice.recipes.view.list().none { it.removedFromSite })
        assertEquals(listOf("New curry", "New old"), alice.recipes.view.bank().map { it.title }, "the bank follows the site; the taken stew is not in it")

        // The stew is hers to edit and stays edited, its file changed or gone; the soup, never edited, goes back to the
        // bank, hidden while its file is away.
        val edited = alice.recipes.edits.update(1, RecipeInput("My stew", 4, "1000 | g | beef", "Brown it well.", listOf("winter")))
        alice.recipes.bankSync.syncCookingSite(site("recipes/stew.md" to "h1c", "recipes/curry.md" to "h3b", "recipes/old.md" to "h4"))
        assertEquals(edited, alice.recipes.view.find(1))
        alice.recipes.mine.setAdded(2, AddedInput(added = false))
        alice.recipes.bankSync.syncCookingSite(site("recipes/curry.md" to "h3b", "recipes/old.md" to "h4"))
        assertEquals(edited, alice.recipes.view.find(1))
        assertEquals(listOf("My stew", "Porridge"), alice.recipes.view.list().map { it.title })
        assertEquals(listOf("New curry", "New old"), alice.recipes.view.bank().map { it.title })
        assertEquals("Bob stew", scope(2).recipes.view.find(6)!!.summary.title, "Bob's copy is his")
        driver.close()
    }

    /**
     * Version 26 is the schema of 25.sqm, which servers before an ingredient's own values and portions (issue 351) run.
     * Every row stays as it was, no ingredient has values of its own or a portion, and every recipe counts as it did:
     * by its NEVO foods, a drink by its volume, and a line in a unit such as "bar" by the weight per piece.
     */
    @Test
    fun aVersionTwentySixDatabaseKeepsEveryRowAndEveryRecipeCountsAsItDid() {
        val file = createTempFile("v26", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropProducts(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 0, 50), " +
                        "(20, 'Mueslireep', 'Muesli bar', NULL, 'Snacks', 'Snacks', 'PER_100_G', 450, 7, 18, 8, 60, 30, 4, 100), " +
                        "(305, 'Melk halfvol', 'Milk semi-skimmed', NULL, 'Zuivel', 'Dairy', 'PER_100_ML', 46, 3, 2, 1, 5, 5, 0, 40)",
                )
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES " +
                        "(1, 1, 'Beef', 10, NULL, NULL, 0), (2, 1, 'Muesli bar', 20, 40, NULL, 0), (3, 1, 'Milk', 305, NULL, NULL, 0), (4, 2, 'Beef', 10, NULL, NULL, 0)",
                )
                statement.execute("INSERT INTO ingredientAlias (userId, text, ingredientId) VALUES (1, 'beef', 1)")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, " +
                        "mealSlotsJson, addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '[\"DINNER\"]', '2026-02-01T00:00:00Z', 1), " +
                        "(2, 1, 'MANUAL', 'own', 'Snack', '[]', 1, '', 1, '[]', 'MEAL', '[\"SNACK\"]', '2026-02-01T00:00:00Z', 1), " +
                        "(3, 2, 'MANUAL', 'own', 'Stew', '[]', 1, '', 1, '[]', 'MEAL', '[\"DINNER\"]', '2026-02-01T00:00:00Z', 1)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, groupName, ingredientId) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef', NULL, NULL), (1, 1, 250, 'ml', 'VOLUME', 250, 'milk', NULL, 3), " +
                        "(2, 0, 2, 'bar', 'COUNT', NULL, 'muesli bar', NULL, 2), (3, 0, 400, 'g', 'WEIGHT', 400, 'beef', NULL, 4)",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 1, 'DINNER', 1, 'Stew', 1.0, 357.5, 43.75, 0, 1, 'EATEN'), (1, '$week', 1, 'SNACK', 2, 'Snack', 1.0, 360.0, 5.6, 0, 0, 'PLANNED')",
                )
                statement.execute("PRAGMA user_version = 26")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val ingredientColumns = keptColumns(url, "ingredient")
        val before = listOf(counts(), rowsOf(url, "ingredient", ingredientColumns), everythingBut(url, "ingredient", "ingredientPortion"))

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, listOf(counts(), rowsOf(url, "ingredient", ingredientColumns), everythingBut(url, "ingredient", "ingredientPortion", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto")), "every row as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM ingredient WHERE " + labelColumns.joinToString(" OR ") { "$it IS NOT NULL" }), "no values of its own")
        assertEquals("0", single(url, "SELECT count(*) FROM ingredientPortion"), "no portions")

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) })
        assertTrue(listOf(1L, 2L).flatMap { scope(it).ingredients.list() }.all { it.label == null && it.portions.isEmpty() && it.removedPortions.isEmpty() })
        fun counted(account: Long, recipe: Long) = scope(account).recipes.view.find(recipe)!!.let { detail ->
            val nutrition = detail.summary.nutrition!!
            listOf(detail.ingredients.map { it.grams }, listOf(nutrition.perServing.kcal, nutrition.perServing.proteinG).map { (it!! * 1000).roundToLong() / 1000.0 }, listOf(nutrition.complete, nutrition.approximate))
        }
        // 400 g of beef and 250 ml of milk counted per 100 ml (weighed at 1 g/ml), in two servings.
        assertEquals(listOf(listOf(400.0, 250.0), listOf(357.5, 43.75), listOf(true, false)), counted(1, 1))
        // Two bars counted in pieces of 40 g, as before: "bar" is no portion of it.
        assertEquals(listOf(listOf(80.0), listOf(360.0, 5.6), listOf(true, false)), counted(1, 2))
        assertEquals(listOf(listOf(400.0), listOf(600.0, 80.0), listOf(true, false)), counted(2, 3))
        driver.close()
    }

    /**
     * Version 27 to 28 (27.sqm, issue 358): every recipe is one of the account's as before (none is the foods of a slot),
     * the same recipes mine and in the bank. The planned meals go with the plan (33.sqm); every other row stays as it was.
     */
    @Test
    fun aVersionTwentySevenDatabaseKeepsEveryRecipeAsItWas() {
        val file = createTempFile("v27", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropSlotFoods(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 0, 50)",
                )
                statement.execute("INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES (1, 1, 'Beef', 10, NULL, NULL, 0), (2, 2, 'Beef', 10, NULL, NULL, 0)")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, sourcePath, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, " +
                        "addedAt, inRotation) VALUES " +
                        "(1, 1, 'MANUAL', NULL, 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-02-01T00:00:00Z', 1), " +
                        "(2, 1, 'COOKING_SITE', 'recipes/soup.md', 'recipes', 'Soup', '[]', 2, '', 1, '[]', 'MEAL', NULL, 0), " +
                        "(3, 2, 'MANUAL', NULL, 'own', 'Stew', '[]', 1, '', 1, '[]', 'MEAL', '2026-02-01T00:00:00Z', 1)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, groupName, ingredientId) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef', NULL, 1), (2, 0, 300, 'g', 'WEIGHT', 300, 'beef', NULL, NULL), (3, 0, 400, 'g', 'WEIGHT', 400, 'beef', NULL, 2)",
                )
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Stew', 1.0, 300.0, 40.0, 0, 1, 'EATEN'), (1, '$week', 1, 'LUNCH', 1, 'Stew', 1.0, 300.0, 40.0, 1, 0, 'PLANNED'), " +
                        "(1, '$week', 2, 'DINNER', 1, 'Stew', 1.5, 450.0, 60.0, 0, 0, 'SKIPPED'), (2, '$week', 0, 'DINNER', 3, 'Stew', 1.0, 600.0, 80.0, 0, 0, 'PLANNED')",
                )
                statement.execute("INSERT INTO mealLine (userId, weekStart, day, slot, ingredientId, grams) VALUES (1, '$week', 0, 'DINNER', 1, 150)")
                statement.execute("PRAGMA user_version = 27")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val recipeColumns = keptColumns(url, "recipe")
        fun rows() = listOf(counts(), rowsOf(url, "recipe", recipeColumns), everythingBut(url, "recipe", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("3:0", single(url, "SELECT count(*) || ':' || sum(slotFoods) FROM recipe"), "no recipe is the foods of a slot")

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        val alice = UserScope(1, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(week) })
        assertEquals(listOf(1L) to listOf(2L), alice.recipes.view.list().map { it.id } to alice.recipes.view.bank().map { it.id }, "the same recipes mine and in the bank")
        driver.close()
    }

    /**
     * 28.sqm (issue 362) adds columns to the log alone: every table keeps its rows and every row what it had, every entry
     * stays a typed one (no food, no fibre, counted), and each account reads its days in the diary with the entries, numbers
     * and totals they had. A food is logged in the new columns afterwards.
     */
    @Test
    fun aVersionTwentyEightDatabaseKeepsEveryRowAndEveryLoggedEntryAsItWas() {
        val file = createTempFile("v28", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val date = "2026-11-17"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropLoggedFoods(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 1, 50)",
                )
                statement.execute("INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES (1, 1, 'Beef', 10, NULL, NULL, 0)")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, description, kcal, proteinG) VALUES " +
                        "(1, 1, '$date', 'Apple', 80.0, 0.5), (2, 1, '$date', 'A handful of almonds', 170.0, 6.0), " +
                        "(3, 1, '2026-11-10', 'Beer', 210.5, 1.5), (4, 2, '$date', 'Crisps', 300.0, 3.0)",
                )
                statement.execute("PRAGMA user_version = 28")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val logColumns = columns(url, "foodLog")
        fun rows() = listOf(counts(), rowsOf(url, "foodLog", logColumns), everythingBut(url, "foodLog", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals(
            "4:0:0:0:0:0:0:4",
            single(url, "SELECT count(*) || ':' || count(fibreG) || ':' || count(ingredientId) || ':' || count(foodName) || ':' || count(amount) || ':' || count(unit) || ':' || count(pickedAt) || ':' || sum(counted) FROM foodLog"),
            "every entry a typed one, counted",
        )

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        val alice = scope(1).tracking.diary.day(date)
        assertEquals(listOf(DiaryEntry(1, date, null, "Apple", 80.0, 0.5), DiaryEntry(2, date, null, "A handful of almonds", 170.0, 6.0)), alice.untimed)
        assertEquals(DiaryTotals(kcal = 250.0, proteinG = 6.5), alice.eaten)
        assertEquals(listOf(DiaryEntry(3, "2026-11-10", null, "Beer", 210.5, 1.5)), scope(1).tracking.diary.day("2026-11-10").untimed)
        assertEquals(listOf(DiaryEntry(4, date, null, "Crisps", 300.0, 3.0)), scope(2).tracking.diary.day(date).untimed)

        // A food goes in the new columns: 100 g of beef, 150 kcal, 20 g protein, no carbs, 4 g fat and 1 g fibre.
        val logged = scope(1).tracking.foodLog.logFoods(LogFoodsInput(date, "12:00", listOf(MealFoodInput(1, 100.0, "g")))).groups.single().entries.single()
        assertEquals(DiaryEntry(5, date, "12:00", "100 g Beef", 150.0, 20.0, 0.0, 4.0, 1.0, LoggedFood(1, "Beef", 100.0, "g")), logged)
        driver.close()
    }

    /**
     * 29.sqm (issue 465) rebuilds the log: every table keeps its rows, and every entry its id, account, date, description,
     * numbers and food, with no time, no group and no carbs or fat. Each account's diary gives its entries untimed with the
     * numbers they had. The ids of removed entries are not given again.
     */
    @Test
    fun aVersionTwentyNineDatabaseKeepsEveryEntryWithItsNumbersAndNoTime() {
        val file = createTempFile("v29", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val date = "2026-11-17"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropDiary(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 1, 50)",
                )
                statement.execute("INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES (1, 1, 'Beef', 10, NULL, NULL, 0)")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, description, kcal, proteinG, fibreG, ingredientId, foodName, amount, unit, counted, pickedAt) VALUES " +
                        "(1, 1, '$date', 'Apple', 80.0, 0.5, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(2, 1, '$date', '100 g Beef', 150.0, 20.0, 1.0, 1, 'Beef', 100.0, 'g', 1, '2026-11-17T12:00:00Z'), " +
                        "(3, 1, '$date', '1 piece Gone', 0.0, 0.0, 0.0, NULL, 'Gone', 1.0, 'piece', 0, '2026-11-17T12:01:00Z'), " +
                        "(4, 1, '2026-11-10', 'Beer', 210.5, 1.5, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(5, 2, '$date', 'Crisps', 300.0, 3.0, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(7, 2, '$date', 'Removed', 1.0, 1.0, NULL, NULL, NULL, NULL, NULL, 1, NULL)",
                )
                statement.execute("DELETE FROM foodLog WHERE id = 7")
                statement.execute("PRAGMA user_version = 29")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val logColumns = columns(url, "foodLog")
        fun rows() = listOf(counts(), rowsOf(url, "foodLog", logColumns), everythingBut(url, "foodLog", "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()
        assertEquals("7", single(url, "SELECT seq FROM sqlite_sequence WHERE name = 'foodLog'"))

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals(
            "5:0:0:0:0:0",
            single(url, "SELECT count(*) || ':' || count(time) || ':' || count(groupId) || ':' || count(carbsG) || ':' || count(fatG) || ':' || (SELECT count(*) FROM foodLogGroup) FROM foodLog"),
            "no entry has a time, a group, carbs or fat; there is no group",
        )
        assertEquals("foodLog:7", single(url, "SELECT name || ':' || seq FROM sqlite_sequence WHERE name LIKE 'foodLog%'"), "the log's counter, and no other")

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val offers = priceScope.offers
        fun scope(id: Long) = UserScope(id, db, foods, offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        val diary = scope(1).tracking.diary.day(date)
        assertEquals(
            listOf(
                DiaryEntry(1, date, null, "Apple", 80.0, 0.5),
                DiaryEntry(2, date, null, "100 g Beef", 150.0, 20.0, fibreG = 1.0, food = LoggedFood(1, "Beef", 100.0, "g")),
                DiaryEntry(3, date, null, "1 piece Gone", 0.0, 0.0, fibreG = 0.0, food = LoggedFood(null, "Gone", 1.0, "piece", counted = false)),
            ),
            diary.untimed,
        )
        assertEquals(emptyList(), diary.groups)
        assertEquals(DiaryTotals(kcal = 230.0, proteinG = 20.5, fibreG = 1.0), diary.eaten)
        assertEquals(listOf(DiaryEntry(5, date, null, "Crisps", 300.0, 3.0)), scope(2).tracking.diary.day(date).untimed)
        assertEquals(listOf(DiaryEntry(4, "2026-11-10", null, "Beer", 210.5, 1.5)), scope(1).tracking.diary.day("2026-11-10").untimed)

        // A new entry gets an id no entry ever had, a time and a group.
        val logged = scope(2).tracking.foodLog.logTyped(LogTypedInput(date, "15:30", TypedEntry("Tea", 2.0))).groups.single()
        assertEquals(listOf(8L), logged.entries.map { it.id })
        assertEquals("15:30", logged.time)
        driver.close()
    }

    /**
     * 30.sqm (issue 467) adds combos: every table keeps its rows, every group of the log is there without a name, and there
     * is no combo yet. Afterwards a combo is made of a group logged before and logged as a group with its name.
     */
    @Test
    fun aVersionThirtyDatabaseKeepsEveryGroupWithoutANameAndHasNoCombos() {
        val file = createTempFile("v30", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val date = "2026-11-17"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropCombos(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 1, 50)",
                )
                statement.execute("INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES (1, 1, 'Beef', 10, NULL, NULL, 0)")
                statement.execute("INSERT INTO foodLogGroup (id, userId) VALUES (1, 1), (2, 1), (3, 2)")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, time, groupId, description, kcal, proteinG, carbsG, fatG, fibreG, ingredientId, foodName, amount, unit, counted, pickedAt) VALUES " +
                        "(1, 1, '$date', '12:00', 1, '100 g Beef', 150.0, 20.0, 0.0, 4.0, 1.0, 1, 'Beef', 100.0, 'g', 1, '2026-11-17T12:00:00Z'), " +
                        "(2, 1, '$date', '12:00', 1, 'Bread', 200.0, 7.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(3, 1, '$date', '15:00', 2, 'Apple', 80.0, 0.5, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(4, 2, '$date', '10:00', 3, 'Crisps', 300.0, 3.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL)",
                )
                statement.execute("PRAGMA user_version = 30")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(counts(), rowsOf(url, "foodLogGroup", listOf("id", "userId")), everythingBut(url, "foodLogGroup", "combo", "comboFood", "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("3:0:0:0", single(url, "SELECT count(*) || ':' || count(name) || ':' || (SELECT count(*) FROM combo) || ':' || (SELECT count(*) FROM comboFood) FROM foodLogGroup"))

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        fun scope(id: Long) = UserScope(id, db, foods, priceScope.offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        val diary = scope(1).tracking.diary.day(date)
        assertEquals(listOf<String?>(null, null), diary.groups.map { it.name })
        assertEquals(listOf(1L, 2L), diary.groups.map { it.id })

        // The lunch logged before becomes a combo of its beef, the bread being typed, and is logged again with its name.
        val combo = scope(1).tracking.combos.fromGroup(ComboFromGroupInput(1, "Lunch"))
        assertEquals(Combo(combo.id, "Lunch", listOf(ComboFood(1, "Beef", 100.0, "g"))), combo)
        val logged = scope(1).tracking.foodLog.logCombo(LogComboInput(date, "19:00", combo.id)).groups.last()
        assertEquals(Triple(4L, "Lunch", listOf("100 g Beef")), Triple(logged.id, logged.name, logged.entries.map { it.description }))
        assertEquals(emptyList(), scope(2).tracking.combos.list())
        driver.close()
    }

    @Test
    fun aVersionThirtyOneDatabaseKeepsEveryEntryAsNoServingOfAPickAndHasNoPicks() {
        val file = createTempFile("v31", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        val date = "2026-11-17"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropWeekPicks(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 1, 50)",
                )
                statement.execute("INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple) VALUES (1, 1, 'Beef', 10, NULL, NULL, 0)")
                // Alice's stew of two servings, 200 g of beef each.
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-01-01T00:00:00Z')",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, ingredientId) VALUES (1, 0, 400, 'g', 'WEIGHT', 400, 'beef', 1)")
                statement.execute("INSERT INTO foodLogGroup (id, userId, name) VALUES (1, 1, NULL), (2, 2, 'Snack')")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, time, groupId, description, kcal, proteinG, carbsG, fatG, fibreG, ingredientId, foodName, amount, unit, counted, pickedAt) VALUES " +
                        "(1, 1, '$date', '12:00', 1, '100 g Beef', 150.0, 20.0, 0.0, 4.0, 1.0, 1, 'Beef', 100.0, 'g', 1, '2026-11-17T12:00:00Z'), " +
                        "(2, 1, '$date', NULL, NULL, 'Bread', 200.0, 7.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL), " +
                        "(3, 2, '$date', '10:00', 2, 'Crisps', 300.0, 3.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL)",
                )
                statement.execute("PRAGMA user_version = 31")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(counts(), everythingBut(url, "weekPick", "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("3:0:0", single(url, "SELECT count(*) || ':' || count(pickId) || ':' || (SELECT count(*) FROM weekPick) FROM foodLog"))

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        fun scope(id: Long) = UserScope(id, db, foods, priceScope.offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        assertEquals(listOf("100 g Beef", "Bread"), scope(1).tracking.diary.day(date).let { day -> (day.groups.flatMap { it.entries } + day.untimed).map { it.description } })

        // The stew is picked for the week and a serving of it eaten: an entry of its own, the pick one serving down.
        val pick = scope(1).recipes.picks.pick(week, 1, PickInput(2)).picks.single()
        val logged = scope(1).tracking.eaten.logPick(LogPickInput(date, "19:00", pick.id)).groups.last()
        assertEquals("Stew" to listOf(300.0, 40.0, 0.0, 8.0, 2.0), logged.name to logged.entries.single().let { listOf(it.kcal, it.proteinG, it.carbsG, it.fatG, it.fibreG) })
        assertEquals(1 to 1, scope(1).recipes.picks.week(week).picks.single().let { it.servingsEaten to it.servingsLeft })
        assertEquals(emptyList(), scope(2).recipes.picks.week(week).picks)
        driver.close()
    }

    @Test
    fun aVersionThirtyTwoDatabaseKeepsEveryRowAndItsFoodsHaveNoBarcodeYet() {
        val file = createTempFile("v32", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropBarcodes(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name, isStaple, labelBasis, labelKcal, labelSource) VALUES " +
                        "(1, 1, 'Muesli', 0, 'PER_100_G', 380, 'off:8710000000005'), (2, 2, 'Bar', 0, 'PER_100_G', 360, NULL)",
                )
                statement.execute("PRAGMA user_version = 32")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(counts(), everythingBut(url, "ingredientBarcode", "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM ingredientBarcode"))

        val foods = NevoFoods(FoodStore(db))
        fun catalogue(id: Long) = IngredientScope(db, foods, id).catalogue
        // Alice's muesli from Open Food Facts is found by its barcode at once; Bob has no food of it.
        assertEquals("Muesli", catalogue(1).byBarcode("8710000000005")?.name)
        assertEquals(null, catalogue(2).byBarcode("8710000000005"))
        driver.close()
    }

    /**
     * 33.sqm (issue 479) drops the tables of the features the app no longer has, rows and all, children before parents so
     * that no drop cascades into another table. Every other table keeps every row as it was, the columns those features
     * left in kept tables (a recipe's keeps, standard meal and slot foods, an ingredient's keeps) among them, and each
     * account reads its recipes, its diary, its picks and their shopping list as before.
     */
    @Test
    fun aVersionThirtyThreeDatabaseLosesTheRemovedFeaturesAndKeepsEveryOtherRow() {
        val file = createTempFile("v33", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-11-16"
        val date = "2026-11-17"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                bringBackRemovedFeatures(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'routines', '{\"breakfast\":3}'), (1, 'shoppingAdvice', '{\"buyAhead\":false}'), (2, 'shops', '[\"AH\"]')")
                statement.execute(
                    "INSERT INTO food (nevoCode, nameNl, nameEn, synonym, groupNl, groupEn, basis, kcal, protein, fat, saturatedFat, carbs, sugar, fibre, sodiumMg) VALUES " +
                        "(10, 'Rundvlees', 'Beef raw', NULL, 'Vlees', 'Meat', 'PER_100_G', 150, 20, 4, 2, 0, 0, 1, 50)",
                )
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name, nevoCode, gramsPerPiece, gramsPerMl, isStaple, keeps) VALUES " +
                        "(1, 1, 'Beef', 10, NULL, NULL, 0, 1), (2, 1, 'Rice', NULL, NULL, NULL, 0, NULL), (3, 2, 'Beef', 10, NULL, NULL, 0, 0)",
                )
                // Alice's stew, which keeps and is a standard meal, the foods of one of her slots, and Bob's stew.
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, servings, instructions, hasIngredientsBlock, problemsJson, kind, addedAt, keepsDays, keepsVacuumDays, standardMeal, slotFoods) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-01-01T00:00:00Z', 3, 5, 1, 0), " +
                        "(2, 1, 'MANUAL', 'own', 'Foods', '[]', 1, '', 1, '[]', 'MEAL', NULL, NULL, NULL, 0, 1), " +
                        "(3, 2, 'GENERATED', 'own', 'Stew', '[]', 2, '', 1, '[]', 'MEAL', '2026-01-01T00:00:00Z', NULL, NULL, 0, 0)",
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, ingredientId) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef', 1), (1, 1, 150, 'g', 'WEIGHT', 150, 'rice', 2), (2, 0, 100, 'g', 'WEIGHT', 100, 'beef', 1), " +
                        "(3, 0, 400, 'g', 'WEIGHT', 400, 'beef', 3)",
                )
                statement.execute("INSERT INTO ingredientBarcode (userId, barcode, ingredientId) VALUES (1, '8710000000005', 1)")
                statement.execute("INSERT INTO weekPick (id, userId, weekStart, recipeId, servings) VALUES (1, 1, '$week', 1, 2), (2, 2, '$week', 3, 4)")
                statement.execute("INSERT INTO foodLogGroup (id, userId, name) VALUES (1, 1, NULL), (2, 2, 'Snack')")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, time, groupId, description, kcal, proteinG, carbsG, fatG, fibreG, ingredientId, foodName, amount, unit, counted, pickedAt, pickId) VALUES " +
                        "(1, 1, '$date', '12:00', 1, '100 g Beef', 150.0, 20.0, 0.0, 4.0, 1.0, 1, 'Beef', 100.0, 'g', 1, '2026-11-17T12:00:00Z', NULL), " +
                        "(2, 1, '$date', '19:00', 1, '1 serving Stew', 300.0, 40.0, 0.0, 8.0, 2.0, NULL, NULL, NULL, NULL, 1, NULL, 1), " +
                        "(3, 2, '$date', '10:00', 2, 'Crisps', 300.0, 3.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL, NULL)",
                )
                statement.execute("INSERT INTO combo (id, userId, name) VALUES (1, 1, 'Lunch')")
                statement.execute("INSERT INTO comboFood (id, comboId, position, ingredientId, foodName, amount, unit) VALUES (1, 1, 0, 1, 'Beef', 100.0, 'g')")
                statement.execute("INSERT INTO weight (userId, date, kg) VALUES (1, '2026-11-10', 70.0), (2, '2026-11-11', 80.0)")
                statement.execute(
                    "INSERT INTO shoppingCheck (userId, weekStart, itemKey, name, grams, pieces, saving, savingStore) VALUES " +
                        "(1, '$week', 'i1', 'Beef', 800.0, NULL, 2.0, 'JUMBO'), (1, '$week', 'ahead:i2', 'Rice', 500.0, NULL, NULL, NULL), (2, '$week', 'dismissed:buy-ahead', NULL, NULL, NULL, NULL, NULL)",
                )
                statement.execute("INSERT INTO shoppingExtra (id, userId, name, fromWeek, boughtWeek) VALUES (1, 1, 'Coffee', '$week', NULL), (2, 2, 'Tea', '$week', '$week')")
                statement.execute(
                    "INSERT INTO offer (store, title, deal, price, originalPrice, packSize, category, validFrom, validUntil, url, imageUrl) VALUES " +
                        "('JUMBO', 'Jumbo Rundvlees 500 g', '50% korting', 5.0, 10.0, '500 g', NULL, '$week', '2026-11-22', NULL, NULL)",
                )
                // What the removed features held, every row linked to the next as the server wrote them.
                statement.execute(
                    "INSERT INTO planMeal (userId, weekStart, day, slot, recipeId, title, portions, kcal, proteinG, leftover, locked, status, foodsId) VALUES " +
                        "(1, '$week', 0, 'DINNER', 1, 'Stew', 2.0, 800.0, 40.0, 0, 0, 'EATEN', NULL), (1, '$week', 1, 'LUNCH', 2, 'Foods', 1.0, 150.0, 20.0, 0, 0, 'PLANNED', 2), " +
                        "(2, '$week', 0, 'DINNER', 3, 'Stew', 2.0, 800.0, 40.0, 0, 0, 'PLANNED', NULL)",
                )
                statement.execute("INSERT INTO planPick (userId, weekStart, recipeId, refused, position) VALUES (1, '$week', 1, 0, 0), (2, '$week', 3, 1, 0)")
                statement.execute("INSERT INTO mealLine (userId, weekStart, day, slot, ingredientId, grams) VALUES (1, '$week', 0, 'DINNER', 1, 350.0)")
                statement.execute("INSERT INTO prep (id, userId, recipeId, madeOn, lastDay, vacuum) VALUES (1, 1, 1, '$week', '2026-11-19', 0)")
                statement.execute("INSERT INTO prepPortion (userId, weekStart, day, slot, role, prepId, portions) VALUES (1, '$week', 0, 'DINNER', 'MEAL', 1, NULL)")
                statement.execute("INSERT INTO onHand (ingredientId, addedAt) VALUES (2, '2026-11-01T00:00:00Z')")
                statement.execute("INSERT INTO stock (ingredientId, fromWeek, source, addedAt, grams) VALUES (1, '$week', 'BUY_AHEAD', '2026-11-15T00:00:00Z', 800.0)")
                statement.execute(
                    "INSERT INTO stockUse (userId, weekStart, day, slot, role, ingredientId, fromWeek, source, addedAt, grams) VALUES " +
                        "(1, '$week', 0, 'DINNER', 'MEAL', 1, '$week', 'BUY_AHEAD', '2026-11-15T00:00:00Z', 350.0)",
                )
                statement.execute("INSERT INTO recipeTopping (userId, recipeId, ingredientId, position, grams) VALUES (1, 1, 2, 0, 50.0)")
                statement.execute("INSERT INTO accountRequest (username, displayName, email, requestedAt) VALUES ('zoe', 'Zoe', 'zoe@example.org', '2026-11-01T00:00:00Z')")
                statement.execute("PRAGMA user_version = 33")
            }
        }
        val removed = removedTableNames.sorted()
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        assertTrue(tables.containsAll(removed))
        val kept = tables - removed.toSet()
        // A recipe's time, which 35.sqm adds, and what 36.sqm drops (columns of the recipes and the ingredients, and the
        // settings of the routines and the shopping advice) are compared by their own tests.
        fun from(table: String) = if (table == "userMeta") "\"$table\" WHERE key NOT IN ('routines', 'shoppingAdvice')" else "\"$table\""
        fun counts() = kept.associateWith { single(url, "SELECT count(*) FROM ${from(it)}") }
        fun rows() = kept.associateWith { table ->
            val compared = keptColumns(url, table).filterNot { table == "recipe" && it == "minutes" }
            single(url, "SELECT ${compared.joinToString(" || '|' || ") { "coalesce(\"$it\", 'NULL')" }} FROM ${from(table)} ORDER BY rowid")
        }
        val before = counts() to rows()
        assertTrue(before.first.filterKeys { it in fixtureTables }.values.none { it == "0" }, "the fixture has rows in every kept table it is about: ${before.first}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val after = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        assertEquals(
            kept, after - "serverLogin" - "recipePhoto" - productSearchTables.toSet() - verdictTable - chosenProductTable - alwaysTable,
            "the removed tables are gone, and only the logins of 34.sqm, the photos of 35.sqm, the stored products of 37.sqm, the verdicts of 39.sqm, " +
                "the chosen products of 40.sqm and the foods always at home of 42.sqm came",
        )
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to rows(), "every row of every other table as it was")
        assertEquals("2|shops", single(url, "SELECT userId || '|' || key FROM userMeta"), "of the settings, only the routines' and the advice's went")

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        fun scope(id: Long) = UserScope(id, db, foods, priceScope.offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        assertEquals(listOf("Stew"), scope(1).recipes.view.list().map { it.title }, "the slot's foods are no recipe of hers")
        assertEquals(listOf("100 g Beef", "1 serving Stew"), scope(1).tracking.diary.day(date).groups.flatMap { it.entries }.map { it.description })
        assertEquals(listOf(1L to 2), scope(1).recipes.picks.week(week).picks.map { it.recipe.recipeId to it.servings })
        val list = scope(1).shopping.week.get(week).groups.flatMap { it.rows }
        assertEquals(listOf("i1" to true, "i2" to false, "x:1" to false), list.map { it.key to it.checked }.sortedBy { it.first })
        assertEquals(listOf(3L), scope(2).recipes.view.list().map { it.id })
        driver.close()
    }

    /** The kept tables [aVersionThirtyThreeDatabaseLosesTheRemovedFeaturesAndKeepsEveryOtherRow] puts rows in. */
    private val fixtureTables = setOf(
        "appUser", "userMeta", "food", "ingredient", "ingredientBarcode", "recipe", "recipeIngredient", "weekPick", "foodLogGroup",
        "foodLog", "combo", "comboFood", "weight", "shoppingCheck", "shoppingExtra", "offer",
    )

    @Test
    fun aVersionThirtyFourDatabaseKeepsEveryRowAndHasNoLoginOfItsOwnYet() {
        val file = createTempFile("v34", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropServerLogins(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'shops', 'AH'), (2, 'shops', 'LIDL')")
                statement.execute("PRAGMA user_version = 34")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(counts(), everythingBut(url, "serverLogin", "recipePhoto"))
        val before = rows()

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM serverLogin"))

        // Alice's first login of the server's own is hers alone, and Bob's token is none of hers.
        val logins = ServerLogins(ServerLoginStore(db), AccountStore(db), ServerLogins.LIFETIME, group = null)
        fun account(id: Long, name: String) = Account(id, name, name, null, issuedAt = Instant.now())
        val alice = logins.start(account(1, "alice")).token
        assertEquals(1L, logins.account(alice)?.id)
        assertEquals(2L, logins.account(logins.start(account(2, "bob")).token)?.id)
        driver.close()
    }

    /**
     * Issue 538: a version 35 database with recipes of every kind (made in the app, in the bank and taken from the cooking site,
     * with and without the site's picture, rated, picked, with lines) keeps every row, and every recipe has no time and the
     * picture it had: the same address, served from the same copy in the account's folder. The account's own photos start
     * empty. The database is made up here; no account's database was used.
     */
    @Test
    fun aVersionThirtyFiveDatabaseKeepsEveryRecipeWithNoTimeAndItsPictureAsBefore() {
        val file = createTempFile("v35", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropRecipeTimesAndPhotos(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name) VALUES (1, 1, 'Beef'), (2, 2, 'Rice')")
                val recipe = "INSERT INTO recipe (id, userId, source, sourcePath, contentHash, section, title, tagsJson, servings, instructions, " +
                    "hasIngredientsBlock, problemsJson, kind, rating, imageSourceHash, imageVersion, addedAt, inRotation, editedAt) VALUES "
                statement.execute(
                    recipe + listOf(
                        "(1, 1, 'MANUAL', NULL, NULL, 'own', 'Stew', '[\"quick\"]', 4, 'Cook.', 1, '[]', 'MEAL', 4, NULL, NULL, '2026-11-01T10:00:00Z', 1, NULL)",
                        "(2, 1, 'COOKING_SITE', 'recipes/curry.md', 'h2', 'recipes', 'Curry', '[]', 2, 'Stir.', 1, '[]', 'MEAL', NULL, 'src2', '0a1b2c3d4e5f6a7b', NULL, 0, NULL)",
                        "(3, 1, 'COOKING_SITE', 'recipes/soup.md', 'h3', 'soup', 'Soup', '[]', 2, 'Boil.', 1, '[]', 'MEAL', 5, 'src3', '1122334455667788', '2026-11-02T10:00:00Z', 0, '2026-11-03T10:00:00Z')",
                        "(4, 2, 'MANUAL', NULL, NULL, 'own', 'Rice', '[]', 1, '', 1, '[]', 'COMPONENT', NULL, NULL, NULL, '2026-11-04T10:00:00Z', 1, NULL)",
                    ).joinToString(),
                )
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, groupName, ingredientId) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef', NULL, 1), (2, 0, 1, 'tbsp', 'VOLUME', 15, 'curry paste', 'Sauce', NULL), (4, 0, 100, 'g', 'WEIGHT', 100, 'rice', NULL, 2)",
                )
                statement.execute("INSERT INTO weekPick (userId, weekStart, recipeId, servings) VALUES (1, '2026-11-16', 1, 2), (1, '2026-11-16', 3, 1)")
                statement.execute("PRAGMA user_version = 35")
            }
        }
        val tables = keptTables(url)
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        val recipeColumns = keptColumns(url, "recipe")
        fun rows() = listOf(counts(), rowsOf(url, "recipe", recipeColumns), everythingBut(url, "recipe", "recipePhoto"))
        val before = rows()
        val pictures = createTempDirectory("pictures").toFile()
        for (id in listOf(2, 3)) java.io.File(pictures, "1/$id.jpg").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(id.toByte()))

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row as it was")
        assertEquals("4", single(url, "SELECT count(*) FROM recipe WHERE minutes IS NULL"), "no recipe has a time")
        assertEquals("0", single(url, "SELECT count(*) FROM recipePhoto"))
        val foods = NevoFoods(FoodStore(db))
        val prices = PriceScope(db, emptyList(), null, foods)
        val scope = UserScope(1, db, foods, prices.offers, prices.prices, pictures)
        val shown = (scope.recipes.view.list() + scope.recipes.view.bank()).associate { it.title to it.imageUrl }
        assertEquals(
            mapOf("Stew" to null, "Soup" to "/api/recipes/3/image?v=1122334455667788", "Curry" to "/api/recipes/2/image?v=0a1b2c3d4e5f6a7b"),
            shown, "each picture at the address it had",
        )
        assertEquals(listOf(null, 2.toByte(), 3.toByte()), listOf(1L, 2L, 3L).map { id ->
            scope.recipes.photos.find(id)?.single() ?: scope.pictures.find(id)?.readBytes()?.single()
        }, "served from the copy it had")
        driver.close()
    }

    /**
     * Issue 518: a version 36 database whose recipes and ingredients have values in the columns 36.sqm drops, and two
     * accounts with the settings of the routines and the shopping advice next to settings that stay, loses exactly those:
     * every recipe and ingredient keeps every other column, every row that refers to one stays, the ids AUTOINCREMENT
     * hands out go on where they were, and of the settings only the two keys go, for both accounts. The database is made
     * up here; no account's database was used.
     */
    @Test
    fun aVersionThirtySixDatabaseLosesTheUnreadColumnsAndSettingsAndKeepsEveryOtherValue() {
        val file = createTempFile("v36", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        val week = "2026-12-14"
        val date = "2026-12-15"
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                bringBackUnreadColumns(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute(
                    "INSERT INTO userMeta (userId, key, value) VALUES (1, 'shops', '[\"AH\"]'), (1, 'routines', '{\"breakfast\":4}'), " +
                        "(1, 'shoppingAdvice', '{\"buyAhead\":false}'), (2, 'cookingSyncedAt', '2026-12-01T00:00:00Z'), " +
                        "(2, 'routines', '{\"lunch\":7}'), (2, 'shoppingAdvice', '{\"stockUp\":false}')",
                )
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name, isStaple, negligible, section, keeps, labelBasis, labelKcal, labelProteinG, labelSource) VALUES " +
                        "(1, 1, 'Beef', 0, 0, 'MEAT', 1, NULL, NULL, NULL, NULL), (2, 1, 'Oats', 1, 0, NULL, 0, 'PER_100_G', 380, 13, 'off:8710000000005'), " +
                        "(3, 2, 'Rice', 0, 0, NULL, NULL, NULL, NULL, NULL, NULL)",
                )
                statement.execute("INSERT INTO ingredientPortion (ingredientId, nameKey, name, grams, ml, position, removed) VALUES (2, 'bowl', 'bowl', 60, NULL, 0, 0)")
                statement.execute("INSERT INTO ingredientBarcode (userId, barcode, ingredientId) VALUES (1, '8710000000005', 2)")
                statement.execute("INSERT INTO ingredientAlias (userId, text, ingredientId) VALUES (1, 'beef', 1), (2, 'rice', 3)")
                // Alice: a stew of her own that kept and was a standard meal, with a time, a rating and a photo; a curry in her
                // bank; the foods of one of her slots; and a recipe deleted since, whose id is not handed out again. Bob: a bowl.
                val recipe = "INSERT INTO recipe (id, userId, source, sourcePath, contentHash, section, title, tagsJson, servings, instructions, " +
                    "hasIngredientsBlock, problemsJson, kind, mealSlotsJson, rating, imageSourceHash, imageVersion, addedAt, inRotation, editedAt, " +
                    "slotFoods, minutes, keepsDays, keepsVacuumDays, standardMeal) VALUES "
                statement.execute(
                    recipe + listOf(
                        "(1, 1, 'MANUAL', NULL, NULL, 'own', 'Stew', '[\"winter\"]', 4, 'Brown it.', 1, '[]', 'MEAL', '[\"DINNER\"]', 4, NULL, 'ph1', '2026-11-01T10:00:00Z', 1, '2026-11-02T10:00:00Z', 0, 90, 3, 10, 1)",
                        "(2, 1, 'COOKING_SITE', 'recipes/curry.md', 'h2', 'recipes', 'Curry', '[]', 2, 'Stir.', 1, '[]', 'MEAL', NULL, NULL, 'src2', 'v2', NULL, 0, NULL, 0, NULL, NULL, NULL, 0)",
                        "(3, 1, 'MANUAL', NULL, NULL, 'own', 'Oats + 1 more', '[]', 1, '', 1, '[]', 'MEAL', NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, NULL, NULL, NULL, 0)",
                        "(4, 2, 'MANUAL', NULL, NULL, 'own', 'Rice bowl', '[]', 1, '', 1, '[]', 'COMPONENT', NULL, NULL, NULL, NULL, '2026-11-04T10:00:00Z', 1, NULL, 0, 15, 2, NULL, 1)",
                        "(5, 1, 'MANUAL', NULL, NULL, 'own', 'Gone', '[]', 1, '', 1, '[]', 'MEAL', NULL, NULL, NULL, NULL, '2026-11-05T10:00:00Z', 1, NULL, 0, NULL, 1, 1, 0)",
                    ).joinToString(),
                )
                statement.execute("DELETE FROM recipe WHERE id = 5")
                statement.execute(
                    "INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, groupName, ingredientId) VALUES " +
                        "(1, 0, 400, 'g', 'WEIGHT', 400, 'beef', 'Stew', 1), (2, 0, 1, 'tbsp', 'VOLUME', 15, 'curry paste', NULL, NULL), " +
                        "(3, 0, 1, 'bowl', 'COUNT', NULL, 'oats', NULL, 2), (4, 0, 100, 'g', 'WEIGHT', 100, 'rice', NULL, 3)",
                )
                statement.execute("INSERT INTO recipePhoto (recipeId, jpeg) VALUES (1, X'FFD8FF01')")
                statement.execute("INSERT INTO weekPick (id, userId, weekStart, recipeId, servings) VALUES (1, 1, '$week', 1, 2), (2, 2, '$week', 4, 1)")
                statement.execute("INSERT INTO foodLogGroup (id, userId, name) VALUES (1, 1, NULL), (2, 2, 'Lunch')")
                statement.execute(
                    "INSERT INTO foodLog (id, userId, date, time, groupId, description, kcal, proteinG, carbsG, fatG, fibreG, ingredientId, foodName, amount, unit, counted, pickedAt, pickId) VALUES " +
                        "(1, 1, '$date', '19:00', 1, '1 serving Stew', 500.0, 40.0, 10.0, 20.0, 2.0, NULL, NULL, NULL, NULL, 1, NULL, 1), " +
                        "(2, 1, '$date', '08:00', 1, '1 bowl Oats', 228.0, 7.8, NULL, NULL, NULL, 2, 'Oats', 1.0, 'bowl', 1, '2026-12-15T08:00:00Z', NULL), " +
                        "(3, 2, '$date', '12:00', 2, '1 serving Rice bowl', 300.0, 6.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, NULL, 2)",
                )
                statement.execute("INSERT INTO combo (id, userId, name) VALUES (1, 1, 'Breakfast')")
                statement.execute("INSERT INTO comboFood (id, comboId, position, ingredientId, foodName, amount, unit) VALUES (1, 1, 0, 2, 'Oats', 1.0, 'bowl')")
                statement.execute("INSERT INTO offerExclusion (userId, store, titleKey, ingredientId, title, excludedAt) VALUES (1, 'AH', 'rundergehakt', 1, 'AH Rundergehakt', '2026-12-01T00:00:00Z')")
                statement.execute("INSERT INTO weight (userId, date, kg) VALUES (1, '2026-12-10', 70.0), (2, '2026-12-11', 80.0)")
                statement.execute("PRAGMA user_version = 36")
            }
        }
        val touched = setOf("recipe", "ingredient", "userMeta")
        val others = keptTables(url) - touched
        val recipeColumns = keptColumns(url, "recipe")
        val ingredientColumns = keptColumns(url, "ingredient")
        fun counts() = others.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(
            counts(), rowsOf(url, "recipe", recipeColumns), rowsOf(url, "ingredient", ingredientColumns),
            single(url, "SELECT name || '=' || seq FROM sqlite_sequence ORDER BY name"),
        ) + others.map { single(url, "SELECT * FROM \"$it\" ORDER BY rowid") }
        fun settings() = single(url, "SELECT userId || '|' || key || '|' || value FROM userMeta ORDER BY userId, key")
        val before = rows()
        val referring = single(
            url,
            "SELECT DISTINCT m.name FROM sqlite_master m JOIN pragma_foreign_key_list(m.name) f " +
                "WHERE m.type = 'table' AND f.\"table\" IN ('recipe', 'ingredient') ORDER BY m.name",
        ).split(",")
        assertEquals(
            listOf("comboFood", "foodLog", "ingredientAlias", "ingredientBarcode", "ingredientPortion", "offerExclusion", "recipeIngredient", "recipePhoto", "weekPick"),
            referring, "the tables that refer to a recipe or an ingredient",
        )
        assertTrue(counts().filterKeys { it in referring }.values.none { it == "0" }, "the fixture has rows in every table that refers to them: ${counts()}")
        assertEquals("recipe=5", single(url, "SELECT name || '=' || seq FROM sqlite_sequence WHERE name = 'recipe'"), "the deleted recipe's id is spent")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(listOf(), unreadColumns.flatMap { (table, dropped) -> dropped.filter { it in columns(url, table) } }, "the columns are gone")
        assertEquals(before, rows(), "every other column of every recipe and ingredient, and every row of every other table, as it was")
        assertEquals(
            "1|shops|[\"AH\"],2|cookingSyncedAt|2026-12-01T00:00:00Z", settings(),
            "of the settings, the routines' and the shopping advice's went, for both accounts; every other stays",
        )

        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        fun scope(id: Long) = UserScope(id, db, foods, priceScope.offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { LocalDate.parse(date) })
        val alice = scope(1).recipes
        assertEquals(listOf(Triple("Stew", 4, 90)), alice.view.list().map { Triple(it.title, it.rating, it.minutes) })
        assertEquals(listOf("Curry"), alice.view.bank().map { it.title }, "the slot's foods are still no recipe of the bank")
        assertEquals(listOf(0xFF, 0xD8, 0xFF, 0x01).map { it.toByte() }, alice.photos.find(1)?.toList(), "the photo stays")
        assertEquals(listOf(1L to 2), alice.picks.week(week).picks.map { it.recipe.recipeId to it.servings })
        assertEquals(listOf("Beef", "Oats"), scope(1).ingredients.list().map { it.name })
        assertEquals(listOf("Rice bowl"), scope(2).recipes.view.list().map { it.title })
        driver.close()
    }

    /**
     * Issue 678: a version 37 database keeps every row of every table, and the stores' answers for the comparison of
     * products start empty, in tables the server then writes and reads. The database is made up here; no account's
     * database was used.
     */
    @Test
    fun aVersionThirtySevenDatabaseKeepsEveryRowAndHasNoStoredProductsYet() {
        val file = createTempFile("v37", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropProductSearches(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO userMeta (userId, key, value) VALUES (1, 'shops', '[\"AH\"]')")
                statement.execute(
                    "INSERT INTO ingredient (id, userId, name, isStaple, negligible, section, labelBasis, labelKcal, labelSource) VALUES " +
                        "(1, 1, 'Wraps', 0, 0, NULL, 'PER_100_G', 300, 'ah:61758'), (2, 2, 'Rice', 0, 0, NULL, NULL, NULL, NULL)",
                )
                statement.execute("INSERT INTO ingredientBarcode (userId, barcode, ingredientId) VALUES (1, '8710000000005', 1)")
                statement.execute(
                    "INSERT INTO recipe (id, userId, source, section, title, tagsJson, instructions, hasIngredientsBlock, problemsJson, kind) VALUES " +
                        "(1, 1, 'MANUAL', 'own', 'Wrap', '[]', '', 1, '[]', 'MEAL')",
                )
                statement.execute("INSERT INTO recipeIngredient (recipeId, position, amount, unit, dimension, baseAmount, item, ingredientId) VALUES (1, 0, 2, NULL, 'COUNT', NULL, 'wraps', 1)")
                statement.execute("INSERT INTO foodLog (id, userId, date, description, kcal, proteinG) VALUES (1, 2, '2026-12-17', 'Rice', 200.0, 4.0)")
                statement.execute("INSERT INTO serverLogin (userId, selector, secretHash, createdAt, lastUsedAt) VALUES (1, 's1', X'00', 1, 1)")
                statement.execute("PRAGMA user_version = 37")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = listOf(counts(), everythingBut(url))
        val before = rows()
        assertTrue(listOf("appUser", "ingredient", "recipe", "foodLog", "serverLogin").none { counts()[it] == "0" }, "the fixture has rows: ${counts()}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, rows(), "every row of every table as it was")
        assertEquals(productSearchTables.map { "0" }, productSearchTables.map { single(url, "SELECT count(*) FROM $it") })

        val store = ProductSearchStore(db)
        store.replaceSearch(Store.AH, "wraps", 1_800_000_000, listOf("61758"))
        store.replaceProduct(Store.AH, StoreListing("61758", "AH Tortilla wraps", priceEur = 1.99), ProductValues.NONE, 1_800_000_000)
        assertEquals(listOf("AH Tortilla wraps" to 1.99), store.listed(Store.AH, "wraps").map { it.product.name to it.product.priceEur })
        driver.close()
    }

    /**
     * Issue 681: a version 39 database keeps every row of every table, the stored products among them, and the accounts'
     * verdicts start empty, in a table the server then writes and reads and whose rows go with their account. The database
     * is made up here; no account's database was used.
     */
    @Test
    fun aVersionThirtyNineDatabaseKeepsEveryRowAndHasNoVerdictsYet() {
        val file = createTempFile("v39", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropProductVerdicts(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple, negligible) VALUES (1, 1, 'Wraps', 0, 0), (2, 2, 'Rice', 0, 0)")
                statement.execute("INSERT INTO foodLog (id, userId, date, description, kcal, proteinG) VALUES (1, 2, '2026-12-17', 'Rice', 200.0, 4.0)")
                statement.execute("INSERT INTO productSearch (store, word, fetchedAt) VALUES ('AH', 'wraps', 1800000000)")
                statement.execute("INSERT INTO productSearchHit (store, word, position, productId) VALUES ('AH', 'wraps', 0, '61758')")
                statement.execute("INSERT INTO searchedProduct (store, productId, name, valuesFetchedAt, ean) VALUES ('AH', '61758', 'AH Tortilla wraps', 1800000000, NULL)")
                statement.execute("PRAGMA user_version = 39")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        // By the columns each table has now: a later migration adds one (41.sqm, the products' shelf).
        val columnsBefore = tables.associateWith { columns(url, it) }
        fun rows() = tables.associateWith { table -> single(url, "SELECT ${columnsBefore.getValue(table).joinToString(" || '|' || ") { "coalesce(\"$it\", 'NULL')" }} FROM \"$table\" ORDER BY rowid") }
        val before = counts() to rows()
        assertTrue(listOf("appUser", "ingredient", "foodLog", "searchedProduct").none { before.first[it] == "0" }, "the fixture has rows: ${before.first}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to rows(), "every row of every table as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM $verdictTable"))

        ProductVerdictStore(db, 1).put("AH", "61758", "NOT_AGAIN")
        ProductVerdictStore(db, 2).put("AH", "61758", "GOOD")
        assertEquals(listOf("AH 61758 NOT_AGAIN"), ProductVerdictStore(db, 1).verdicts().map { "${it.store} ${it.productId} ${it.verdict}" })
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA foreign_keys = ON")
                statement.execute("DELETE FROM appUser WHERE id = 1")
            }
        }
        assertEquals("2|AH|61758|GOOD", single(url, "SELECT userId || '|' || store || '|' || productId || '|' || verdict FROM $verdictTable"), "Alice's verdict went with her account")
        driver.close()
    }

    /**
     * Issue 711: a version 40 database keeps every row of every table, the stored products and the verdicts among them,
     * and the products the accounts take for their foods start empty, in a table the server then writes and reads, whose
     * rows go with their account and with their food. The database is made up here; no account's database was used.
     */
    @Test
    fun aVersionFortyDatabaseKeepsEveryRowAndHasNoChosenProductsYet() {
        val file = createTempFile("v40", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropChosenProducts(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple, negligible) VALUES (1, 1, 'Wraps', 0, 0), (2, 2, 'Wraps', 0, 0), (3, 1, 'Rice', 0, 0)")
                statement.execute("INSERT INTO shoppingCheck (userId, weekStart, itemKey, name, grams) VALUES (1, '2026-12-14', 'i1', 'Wraps', 300.0)")
                statement.execute("INSERT INTO productSearch (store, word, fetchedAt) VALUES ('AH', 'wraps', 1800000000)")
                statement.execute("INSERT INTO productSearchHit (store, word, position, productId) VALUES ('AH', 'wraps', 0, '61758')")
                statement.execute("INSERT INTO searchedProduct (store, productId, name, packSize, priceEur, valuesFetchedAt, ean) VALUES ('AH', '61758', 'AH Tortilla wraps', '8 stuks', 1.99, 1800000000, NULL)")
                statement.execute("INSERT INTO productVerdict (userId, store, productId, verdict) VALUES (1, 'AH', '61758', 'GOOD')")
                statement.execute("PRAGMA user_version = 40")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        // By the columns each table has now: a later migration adds one (41.sqm, the products' shelf).
        val columnsBefore = tables.associateWith { columns(url, it) }
        fun rows() = tables.associateWith { table -> single(url, "SELECT ${columnsBefore.getValue(table).joinToString(" || '|' || ") { "coalesce(\"$it\", 'NULL')" }} FROM \"$table\" ORDER BY rowid") }
        val before = counts() to rows()
        val fixture = listOf("appUser", "ingredient", "shoppingCheck", "searchedProduct", "productVerdict")
        assertTrue(fixture.none { before.first[it] == "0" }, "the fixture has rows: ${before.first}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to rows(), "every row of every table as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM $chosenProductTable"))

        for ((account, food) in listOf(1L to 1L, 2L to 2L, 1L to 3L)) {
            val store = ShoppingStore(db, account)
            store.putChosenProduct(food, "AH", "61758", checkNotNull(store.storedProduct("AH", "61758")))
        }
        assertEquals(listOf(1L to "AH Tortilla wraps", 3L to "AH Tortilla wraps"), ShoppingStore(db, 1).chosenProducts().map { it.ingredientId to it.copy.name })
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA foreign_keys = ON")
                statement.execute("DELETE FROM ingredient WHERE id = 3")
                assertEquals("1|1,2|2", single(url, "SELECT userId || '|' || ingredientId FROM $chosenProductTable ORDER BY userId"), "the choice went with its food")
                statement.execute("DELETE FROM appUser WHERE id = 1")
            }
        }
        assertEquals("2|2|AH|61758", single(url, "SELECT userId || '|' || ingredientId || '|' || store || '|' || productId FROM $chosenProductTable"), "Alice's choice went with her account")
        assertEquals("1", single(url, "SELECT count(*) FROM searchedProduct"), "the stored product is shared, and stays")
        driver.close()
    }

    /**
     * Issue 744: a version 41 database keeps every row of every table, and its stored products have no shelf: their lists
     * lose nothing ([sameKind][dev.tobins.mealplanner.server.ingredients.products.sameKind] needs shelves), and a product
     * listed again gets its shelf. The database is made up here; no account's database was used.
     */
    @Test
    fun aVersionFortyOneDatabaseKeepsEveryRowAndItsProductsHaveNoShelfYet() {
        val file = createTempFile("v41", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropShelves(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple, negligible) VALUES (1, 1, 'Wraps', 0, 0)")
                statement.execute("INSERT INTO productSearch (store, word, fetchedAt) VALUES ('JUMBO', 'tortilla wraps', 1800000000)")
                statement.execute("INSERT INTO productSearchHit (store, word, position, productId) VALUES ('JUMBO', 'tortilla wraps', 0, '778049ZK'), ('JUMBO', 'tortilla wraps', 1, '179008STK')")
                statement.execute(
                    "INSERT INTO searchedProduct (store, productId, name, packSize, priceEur, valuesFetchedAt, ean) VALUES " +
                        "('JUMBO', '778049ZK', 'Jumbo Large Tortilla Naturel 12 Stuks', '740 g', 1.79, 1800000000, '8726900010537'), " +
                        "('JUMBO', '179008STK', 'Santa Maria Chunky Wrap Salsa Mild 230 g', '230 g', 2.39, 1800000000, NULL)",
                )
                statement.execute("INSERT INTO productVerdict (userId, store, productId, verdict) VALUES (1, 'JUMBO', '179008STK', 'NOT_AGAIN')")
                statement.execute("INSERT INTO shoppingProduct (userId, ingredientId, store, productId, name, priceAt) VALUES (1, 1, 'JUMBO', '778049ZK', 'Jumbo Large Tortilla Naturel 12 Stuks', 1800000000)")
                statement.execute("PRAGMA user_version = 41")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        val columnsBefore = tables.associateWith { columns(url, it) }
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = tables.associateWith { table -> single(url, "SELECT ${columnsBefore.getValue(table).joinToString(" || '|' || ") { "coalesce(\"$it\", 'NULL')" }} FROM \"$table\" ORDER BY rowid") }
        val before = counts() to rows()
        val fixture = listOf("appUser", "ingredient", "productSearch", "productSearchHit", "searchedProduct", "productVerdict", "shoppingProduct")
        assertTrue(fixture.none { before.first[it] == "0" }, "the fixture has rows: ${before.first}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to rows(), "every row of every table as it was")
        assertEquals("shelf", columns(url, "searchedProduct").last(), "added last")
        assertEquals("2", single(url, "SELECT count(*) FROM searchedProduct WHERE shelf IS NULL"))

        val store = ProductSearchStore(db)
        assertEquals(listOf(emptyList<String>(), emptyList()), store.listed(Store.JUMBO, "tortilla wraps").map { it.shelf })
        store.updateListing(Store.JUMBO, StoreListing("179008STK", "Santa Maria Chunky Wrap Salsa Mild 230 g", shelf = listOf("Wereldkeukens, kruiden, pasta en rijst", "Mexicaanse keuken")))
        assertEquals(listOf(emptyList(), listOf("Wereldkeukens, kruiden, pasta en rijst", "Mexicaanse keuken")), store.listed(Store.JUMBO, "tortilla wraps").map { it.shelf })
        driver.close()
    }

    /**
     * Issue 784: a version 42 database keeps every row of every table, the ingredients marked as a staple among them, and
     * nothing is set yet for the foods, in a table the server then writes and reads, whose rows go with their account and
     * with their food. The database is made up here; no account's database was used.
     */
    @Test
    fun aVersionFortyTwoDatabaseKeepsEveryRowAndHasNothingSetForItsFoodsYet() {
        val file = createTempFile("v42", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        openDatabase(url).first.close()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                dropAlways(statement)
                statement.execute("INSERT INTO appUser (id, subject, createdAt) VALUES (1, 'alice', '2026-01-01T00:00:00Z'), (2, 'bob', '2026-01-01T00:00:00Z')")
                statement.execute("INSERT INTO ingredient (id, userId, name, isStaple, negligible) VALUES (1, 1, 'Rice', 1, 0), (2, 2, 'Rice', 0, 0), (3, 1, 'Mirin', 0, 0)")
                statement.execute("INSERT INTO shoppingCheck (userId, weekStart, itemKey) VALUES (1, '2026-12-14', 'to-buy:i3')")
                statement.execute("INSERT INTO shoppingProduct (userId, ingredientId, store, productId, name, priceAt) VALUES (1, 3, 'AH', '61758', 'AH Mirin', 1800000000)")
                statement.execute("PRAGMA user_version = 42")
            }
        }
        val tables = single(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").split(",")
        val columnsBefore = tables.associateWith { columns(url, it) }
        fun counts() = tables.associateWith { single(url, "SELECT count(*) FROM \"$it\"") }
        fun rows() = tables.associateWith { table -> single(url, "SELECT ${columnsBefore.getValue(table).joinToString(" || '|' || ") { "coalesce(\"$it\", 'NULL')" }} FROM \"$table\" ORDER BY rowid") }
        val before = counts() to rows()
        val fixture = listOf("appUser", "ingredient", "shoppingCheck", "shoppingProduct")
        assertTrue(fixture.none { before.first[it] == "0" }, "the fixture has rows: ${before.first}")

        val (driver, db) = openDatabase(url)

        assertEquals(Database.Schema.version.toInt(), version(url))
        val fresh = "jdbc:sqlite:${createTempFile("fresh", ".db").toFile().apply { delete() }.path}"
        openDatabase(fresh).first.close()
        assertEquals(shapes(fresh), shapes(url), "every table as a fresh database has it")
        assertEquals("ok" to "", single(url, "PRAGMA integrity_check") to single(url, "PRAGMA foreign_key_check"))
        assertEquals(before, counts() to rows(), "every row of every table as it was")
        assertEquals("0", single(url, "SELECT count(*) FROM $alwaysTable"))

        for ((account, food) in listOf(1L to 1L, 2L to 2L, 1L to 3L)) ShoppingStore(db, account).putAlways(food, "BUY")
        assertEquals(mapOf(1L to "BUY", 3L to "BUY"), ShoppingStore(db, 1).always())
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA foreign_keys = ON")
                statement.execute("DELETE FROM ingredient WHERE id = 3")
                assertEquals("1|1,2|2", single(url, "SELECT userId || '|' || ingredientId FROM $alwaysTable ORDER BY userId"), "what was set went with its food")
                statement.execute("DELETE FROM appUser WHERE id = 1")
            }
        }
        assertEquals("2|2|BUY", single(url, "SELECT userId || '|' || ingredientId || '|' || always FROM $alwaysTable"), "what Alice set went with her account")
        driver.close()
    }

    /** The rows of [table] in [columns] only, by id: a table compared by the columns it had before a migration added one. */
    private fun rowsOf(url: String, table: String, columns: List<String>): String =
        single(url, "SELECT ${columns.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" }} FROM \"$table\" ORDER BY id")

    /**
     * Every row of every table of the file but [tables], to compare before and after a migration that adds a column to one
     * of them; a table a later migration adds is one of them too. The ingredients' label columns, which 26.sqm adds, the
     * columns of slots' foods, which 27.sqm adds, and those of logged foods, of the diary and of the picks, which 28.sqm,
     * 29.sqm and 31.sqm add, and a recipe's time, which 35.sqm adds, are left out, so that a migration before them is
     * compared by what it changed. The tables 33.sqm drops are left out too ([keptTables]), and so are the columns 36.sqm
     * drops ([unreadColumns]) and the tables 37.sqm, 39.sqm, 40.sqm and 42.sqm add ([productSearchTables], [verdictTable],
     * [chosenProductTable], [alwaysTable]), which start empty.
     */
    private fun everythingBut(url: String, vararg tables: String): List<String> = DriverManager.getConnection(url).use { connection ->
        fun query(sql: String): List<String> = connection.createStatement().executeQuery(sql).use { rows ->
            val count = rows.metaData.columnCount
            generateSequence { if (rows.next()) (1..count).joinToString("|") { rows.getString(it).orEmpty() } else null }.toList()
        }
        query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
            .filter { it !in tables && it !in removedTableNames && it !in productSearchTables && it != verdictTable && it != chosenProductTable && it != alwaysTable }
            .flatMap { name ->
                val columns = columns(url, name).filterNot {
                    name == "ingredient" && it in labelColumns || slotFoodsColumns[name] == it || name == "recipe" && it == "minutes" ||
                        it in unreadColumns[name].orEmpty() ||
                        name == "foodLog" && (it in loggedFoodColumns || it in diaryColumns || it == "pickId")
                }
                listOf(name) + query("SELECT ${columns.joinToString { "\"$it\"" }} FROM \"$name\"")
            }
    }

    /** Everything the file holds: its schema, its version and every row of every table, to compare before and after. */
    private fun everything(url: String): List<String> = DriverManager.getConnection(url).use { connection ->
        fun query(sql: String): List<String> = connection.createStatement().executeQuery(sql).use { rows ->
            val count = rows.metaData.columnCount
            generateSequence { if (rows.next()) (1..count).joinToString("|") { rows.getString(it).orEmpty() } else null }.toList()
        }
        val tables = query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
        query("SELECT type, name, sql FROM sqlite_master ORDER BY name") + query("PRAGMA user_version") +
            tables.flatMap { table -> listOf(table) + query("SELECT * FROM \"$table\"") }
    }

    /**
     * docs/deploy.md says a migration that fails changes nothing. The migrations of a start run in one
     * transaction together with the new `user_version` (SQLDelight's JdbcSqliteDriver), and SQLite's DDL is
     * transactional, so a failure half-way, after tables were rebuilt and rows moved, rolls it all back.
     */
    @Test
    fun aMigrationThatFailsLeavesTheDatabaseAsItWas() {
        val file = createTempFile("v1", ".db").toFile().apply { delete() }
        val url = "jdbc:sqlite:${file.path}"
        val v1 = checkNotNull(javaClass.getResource("/schema/v1.sql")).readText()
        DriverManager.getConnection(url).use { connection ->
            connection.createStatement().use { statement ->
                v1.lines().joinToString("\n") { it.substringBefore("--") }
                    .split(";").map { it.trim() }.filter { it.isNotEmpty() }
                    .forEach(statement::execute)
                statement.execute("INSERT INTO recipe (source, section, title, tagsJson, instructions, hasIngredientsBlock, problemsJson, kind) VALUES ('MANUAL', 'own', 'Old', '[]', '', 1, '[]', 'MEAL')")
                statement.execute("PRAGMA user_version = 1")
            }
        }
        val before = everything(url)

        // All real migrations run, then one more statement fails: the last step of a migration going wrong.
        val failing = object : SqlSchema<QueryResult.Value<Unit>> by Database.Schema {
            override fun migrate(driver: SqlDriver, oldVersion: Long, newVersion: Long, vararg callbacks: AfterVersion): QueryResult.Value<Unit> {
                Database.Schema.migrate(driver, oldVersion, newVersion, *callbacks)
                driver.execute(null, "ALTER TABLE noSuchTable ADD COLUMN x TEXT", 0, null)
                return QueryResult.Unit
            }
        }
        val properties = Properties().apply { put("foreign_keys", "true"); put("journal_mode", "WAL") }
        assertFailsWith<Exception> { JdbcSqliteDriver(url, properties, failing) }

        assertEquals(before, everything(url))
        assertEquals(1, version(url))
        // And the next start, with the real migrations, still works.
        openDatabase(url).first.close()
        assertEquals(Database.Schema.version.toInt(), version(url))
    }
}
