package dev.tobins.mealplanner.server

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.tobins.mealplanner.server.db.Database
import java.io.File
import java.sql.DriverManager
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Migrates a copy of a real database across the log's rebuild as a diary (29.sqm) and checks that no row is lost: every
 * table keeps its rows, every entry its id, account, date, description, numbers and food, with no time or group, and the
 * log's counter stays where it was. Prints row counts and integrity checks. Runs only when DIARY_DB names a database file;
 * that file is copied first and never opened itself:
 * `DIARY_DB=/path/to/mealplanner.db ./gradlew :server:test --tests '*DiaryRealDataTest*' -i`
 */
class DiaryRealDataTest {
    private fun query(url: String, sql: String): List<String> = DriverManager.getConnection(url).use { connection ->
        connection.createStatement().executeQuery(sql).use { rows ->
            generateSequence { if (rows.next()) rows.getString(1).orEmpty() else null }.toList()
        }
    }

    private fun counts(url: String): Map<String, Long> =
        query(url, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
            .associateWith { query(url, "SELECT count(*) FROM \"$it\"").single().toLong() }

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

    /** Every entry of the log in the columns it had before the diary, by id. */
    private fun entries(url: String) = query(
        url,
        "SELECT " + LOG_COLUMNS.joinToString(" || '|' || ") { "coalesce($it, 'NULL')" } + " FROM foodLog ORDER BY id",
    )

    private fun counter(url: String) = query(url, "SELECT name || ':' || seq FROM sqlite_sequence WHERE name LIKE 'foodLog%' ORDER BY name")

    @Test
    fun aCopyOfARealDatabaseKeepsEveryEntryOfItsLogWithItsNumbers() {
        val original = System.getenv("DIARY_DB")?.let(::File) ?: return
        val copy = File(createTempDirectory("diary").toFile(), "copy.db")
        original.copyTo(copy)
        val url = "jdbc:sqlite:${copy.path}"
        println("As copied: version ${version(url)}, checks ${checks(url)}, rows ${counts(url)}")
        migrate(url, DIARY_VERSION - 1)
        val before = counts(url)
        val logged = entries(url)
        val counter = counter(url)
        println("Before the diary: version ${version(url)}, checks ${checks(url)}, rows $before, counter $counter")

        migrate(url, DIARY_VERSION)
        val after = counts(url)
        println("After: version ${version(url)}, checks ${checks(url)}, rows $after, counter ${counter(url)}")
        assertEquals(listOf("ok") to emptyList(), checks(url))
        assertEquals(before + ("foodLogGroup" to 0L), after, "every table keeps its rows; there is no group yet")
        assertEquals(logged, entries(url), "every entry as it was")
        assertEquals(listOf("0"), query(url, "SELECT count(time) + count(groupId) + count(carbsG) + count(fatG) FROM foodLog"))
        assertEquals(counter, counter(url), "the log's counter")

        // The server opens it as usual afterwards.
        openDatabase(url).first.close()
        assertEquals(Database.Schema.version, version(url))
    }

    private companion object {
        /** The version the log became a diary with (29.sqm). */
        const val DIARY_VERSION = 30L

        val LOG_COLUMNS = listOf(
            "id", "userId", "date", "description", "kcal", "proteinG", "fibreG", "ingredientId", "foodName", "amount", "unit", "counted", "pickedAt",
        )
    }
}
