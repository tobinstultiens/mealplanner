package dev.tobins.mealplanner.server

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.tobins.mealplanner.server.accounts.AccountStore
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.ingredients.FoodStore
import dev.tobins.mealplanner.server.ingredients.NevoFoods
import dev.tobins.mealplanner.server.prices.PriceScope
import java.io.File
import java.security.MessageDigest
import java.sql.DriverManager
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Migrates a copy of a real database across the drop of the removed features' tables (32.sqm, issue 479) and checks that
 * nothing else is lost: those tables are gone, every other table keeps its rows, each row exactly as it was, and every
 * account reads its recipes, its picks, its diary and its shopping list afterwards. Prints row counts and integrity checks
 * before and after. Runs only when CLEANUP_DB names a database file; that file is copied first and never opened itself:
 * `CLEANUP_DB=/path/to/mealplanner.db ./gradlew :server:test --tests '*RemovedFeaturesRealDataTest*' -i`
 */
class RemovedFeaturesRealDataTest {
    private fun query(url: String, sql: String): List<String> = DriverManager.getConnection(url).use { connection ->
        connection.createStatement().executeQuery(sql).use { rows ->
            val count = rows.metaData.columnCount
            generateSequence { if (rows.next()) (1..count).joinToString("|") { rows.getString(it) ?: "NULL" } else null }.toList()
        }
    }

    private fun tables(url: String) = query(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")

    private fun counts(url: String): Map<String, Long> = tables(url).associateWith { query(url, "SELECT count(*) FROM \"$it\"").single().toLong() }

    /** Every row of each table, in the order SQLite keeps them, as a digest: the same rows give the same digest. */
    private fun digests(url: String, tables: List<String>): Map<String, String> = tables.associateWith { table ->
        val digest = MessageDigest.getInstance("SHA-256")
        query(url, "SELECT * FROM \"$table\" ORDER BY rowid").forEach { digest.update("$it\n".toByteArray()) }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checks(url: String) = query(url, "PRAGMA integrity_check") to query(url, "PRAGMA foreign_key_check")

    private fun version(url: String) = query(url, "PRAGMA user_version").single().toLong()

    /** Runs the migrations from the database's version up to [target], as [openDatabase] would. */
    private fun migrate(url: String, target: Long) {
        val driver = JdbcSqliteDriver(url, Properties().apply { put("foreign_keys", "true") })
        val from = version(url)
        if (from < target) Database.Schema.migrate(driver, from, target)
        driver.execute(null, "PRAGMA user_version = $target", 0)
        driver.close()
    }

    @Test
    fun aCopyOfARealDatabaseLosesOnlyTheTablesOfTheRemovedFeatures() {
        val original = System.getenv("CLEANUP_DB")?.let(::File) ?: return
        val copy = File(createTempDirectory("cleanup").toFile(), "copy.db")
        original.copyTo(copy)
        val url = "jdbc:sqlite:${copy.path}"
        println("As copied: version ${version(url)}, checks ${checks(url)}, rows ${counts(url)}")
        migrate(url, CLEANUP_VERSION - 1)
        val before = counts(url)
        val kept = before.keys.filterNot { it in REMOVED }
        val rows = digests(url, kept)
        println("Before the drop: version ${version(url)}, checks ${checks(url)}, rows $before")
        println("Rows the drop takes: ${before.filterKeys { it in REMOVED }}")

        migrate(url, CLEANUP_VERSION)
        val after = counts(url)
        println("After: version ${version(url)}, checks ${checks(url)}, rows $after")
        assertEquals(listOf("ok") to emptyList(), checks(url))
        assertEquals(before.filterKeys { it !in REMOVED }, after, "the removed tables are gone and every other keeps its rows")
        assertEquals(rows, digests(url, kept), "every row of every other table as it was")

        // The server opens it as usual afterwards, and every account reads what it has.
        val (driver, db) = openDatabase(url)
        assertEquals(Database.Schema.version, version(url))
        val foods = NevoFoods(FoodStore(db))
        val priceScope = PriceScope(db, emptyList(), null, foods)
        val today = LocalDate.now()
        val week = today.with(DayOfWeek.MONDAY).toString()
        for (account in AccountStore(db).all()) {
            val scope = UserScope(account, db, foods, priceScope.offers, priceScope.prices, createTempDirectory("pictures").toFile(), today = { today })
            val recipes = scope.recipes.view.list().size
            val picks = scope.recipes.picks.week(week).picks.size
            val diary = scope.tracking.diary.day(today.toString()).groups.size
            val rowsOnList = scope.shopping.week.get(week).groups.sumOf { it.rows.size }
            println("Account $account: $recipes recipes, $picks picks this week, $diary groups today, $rowsOnList rows on this week's list")
        }
        driver.close()
    }

    private companion object {
        /** The version the removed features' tables are dropped with (32.sqm). */
        const val CLEANUP_VERSION = 33L

        /** The tables 32.sqm drops. */
        val REMOVED = setOf(
            "planMeal", "planPick", "mealLine", "prep", "prepPortion", "onHand", "stock", "stockUse", "recipeTopping", "accountRequest",
        )
    }
}
