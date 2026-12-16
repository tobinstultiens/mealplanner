package dev.tobins.mealplanner.server.accounts

import dev.tobins.mealplanner.server.ConflictException
import dev.tobins.mealplanner.server.RefusingWrites
import dev.tobins.mealplanner.server.db.Database
import dev.tobins.mealplanner.server.openDatabase
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The server's own logins (issue 578): how long they last, whose they are, and that the database holds no way in. */
class ServerLoginsTest {
    /** The time the logins take; a test moves it. */
    private var now: Instant = Instant.parse("2026-12-16T09:00:00Z")

    /** A database file, so that requests on threads of their own each have a connection, as on the server. */
    private val url = "jdbc:sqlite:${createTempFile("logins", ".db").toFile().apply { delete() }.path}"
    private val opened = openDatabase(url)
    private val db: Database = opened.second
    private val users = AccountStore(db)
    private val alice = account("alice")
    private val bob = account("bob")

    /** A new account named [name], by its id; read back by its subject, as each statement outside a transaction may have a connection of its own. */
    private fun account(name: String): Long {
        users.insert("sub-$name", name, name.replaceFirstChar(Char::uppercase), "2026-01-01T00:00:00Z")
        return users.bySubject("sub-$name")!!.id
    }

    private fun logins(lifetime: Duration = ServerLogins.LIFETIME, group: String? = null, on: Database = db) =
        ServerLogins(ServerLoginStore(on), AccountStore(on), lifetime, group) { now }

    /** The account [id] as a call with an access token the provider issued [ago] names it. */
    private fun withAccessToken(id: Long, ago: Duration = Duration.ofSeconds(5)) =
        Account(id, "sub-$id", null, null, issuedAt = now - ago)

    private fun ServerLogins.login(id: Long) = start(withAccessToken(id)).token

    @Test
    fun aLoginLastsNinetyDaysSinceItWasLastUsedAndEachUseRenewsThem() {
        val logins = logins()
        val token = logins.start(withAccessToken(alice)).also { assertEquals(90, it.days) }.token
        assertEquals(alice, logins.account(token)?.id)

        // Used now and then, it goes on and on, long after any refresh token of the provider.
        repeat(3) {
            now += Duration.ofDays(89)
            assertEquals(alice, logins.account(token)?.id, "after ${89 * (it + 1)} days, each 89 days after the last use")
        }
        // Ninety days unused, and it still works, as the last use may have come just before an hour passed with nothing written.
        now += Duration.ofMinutes(59)
        assertEquals(alice, logins.account(token)?.id, "a use within the hour writes nothing")
        now += Duration.ofDays(90)
        assertEquals(alice, logins.account(token)?.id, "90 days after the last use")
        // More than ninety days without a use: it has ended, and the phone logs in again.
        now += Duration.ofDays(90) + Duration.ofHours(1) + Duration.ofSeconds(1)
        assertNull(logins.account(token))
        assertNull(logins.account(token), "and a later use does not bring it back")
    }

    @Test
    fun theSettingSetsHowLongALoginLasts() {
        val logins = logins(lifetime = Duration.ofDays(30))
        val token = logins.start(withAccessToken(alice)).also { assertEquals(30, it.days) }.token
        now += Duration.ofDays(30)
        assertEquals(alice, logins.account(token)?.id)
        now += Duration.ofDays(31)
        assertNull(logins.account(token))
    }

    @Test
    fun aTokenLogsInOnlyWithTheSecretMadeWithIt() {
        val logins = logins()
        val ann = logins.login(alice)
        val his = logins.login(bob)
        val (annSelector, annSecret) = ann.removePrefix("mpl.").split('.')
        val (bobSelector, bobSecret) = his.removePrefix("mpl.").split('.')
        val flipped = annSecret.dropLast(1) + (if (annSecret.last() == 'A') 'B' else 'A')
        for (forged in listOf(
            "mpl.$annSelector.$bobSecret", "mpl.$bobSelector.$annSecret", "mpl.$annSelector.$flipped", "mpl.$annSelector.",
            "mpl.$annSelector", "mpl..$annSecret", "mpl.$annSelector.$annSecret.x", "mpl.$annSelector.$annSecret=", "mpl.", "",
            annSecret, ann.removePrefix("mpl."), ann.uppercase(), "eyJhbGciOiJSUzI1NiJ9.e30.c2ln",
        )) {
            assertNull(logins.account(forged), forged)
        }
        assertEquals(alice, logins.account(ann)?.id)
        assertEquals(bob, logins.account(his)?.id)
        assertFalse(ServerLogins.isServerLogin("eyJhbGciOiJSUzI1NiJ9.e30.c2ln"), "a provider's access token is checked by the provider's keys")
    }

    /** Every value of every row of every table of the file, as text, and blobs also as hex and Base64. */
    private fun everyValue(): List<String> = DriverManager.getConnection(url).use { connection ->
        fun query(sql: String, read: (java.sql.ResultSet) -> List<String>) = connection.createStatement().executeQuery(sql).use { rows ->
            generateSequence { if (rows.next()) read(rows) else null }.toList().flatten()
        }
        val tables = query("SELECT name FROM sqlite_master WHERE type = 'table'") { listOf(it.getString(1)) }
        tables.flatMap { table ->
            query("SELECT * FROM \"$table\"") { row ->
                (1..row.metaData.columnCount).flatMap { column ->
                    when (val value = row.getObject(column)) {
                        is ByteArray -> listOf(HexFormat.of().formatHex(value), Base64.getUrlEncoder().withoutPadding().encodeToString(value), String(value, Charsets.ISO_8859_1))
                        null -> emptyList()
                        else -> listOf(value.toString())
                    }
                }
            }
        }
    }

    @Test
    fun nothingTheDatabaseHoldsLogsIn() {
        val logins = logins()
        val tokens = listOf(logins.login(alice), logins.login(alice), logins.login(bob))
        val values = everyValue()
        assertTrue(values.isNotEmpty())

        for (token in tokens) {
            val secret = token.substringAfterLast('.')
            assertTrue(values.none { secret in it || token in it }, "neither the token nor its secret is kept")
        }
        // Whatever is read from the file, a backup of it too, used as a token or as the secret of a stored selector, logs in nobody.
        val selectors = tokens.map { it.removePrefix("mpl.").substringBefore('.') }
        val tried = values + values.map { "mpl.$it" } + selectors.flatMap { selector -> values.map { "mpl.$selector.$it" } }
        assertTrue(tried.none { logins.account(it) != null }, "nothing read from the database logs in")
        assertTrue(tokens.all { logins.account(it) != null }, "while the tokens themselves do")
    }

    @Test
    fun endingALoginEndsThatDeviceOnly() {
        val logins = logins()
        val phone = logins.login(alice)
        val browser = logins.login(alice)
        val his = logins.login(bob)

        // Bob's account cannot end Alice's login, whatever id it names.
        val annPhone = assertNotNull(logins.account(phone)?.login)
        logins.end(bob, annPhone)
        assertEquals(alice, logins.account(phone)?.id)

        logins.end(alice, annPhone)
        assertNull(logins.account(phone))
        assertEquals(alice, logins.account(browser)?.id, "her other device stays logged in")
        assertEquals(bob, logins.account(his)?.id)
    }

    @Test
    fun aRenewalNeverBringsBackALoginEndedMeanwhile() {
        val logins = logins()
        val token = logins.login(alice)
        val store = ServerLoginStore(db)
        val row = assertNotNull(store.bySelector(token.removePrefix("mpl.").substringBefore('.')))
        // A request read the login, then "Log out" on another request ended it, then the first one renews it.
        logins.end(alice, row.id)
        now += Duration.ofDays(1)
        store.renew(row.id, alice, now.epochSecond, now.epochSecond - ServerLogins.LIFETIME.seconds)
        assertNull(store.bySelector(row.selector))
        assertNull(logins.account(token))
    }

    @Test
    fun manyRequestsAtOnceAndALogOutAmongThemEndTheLogin() {
        val logins = logins()
        val token = logins.login(alice)
        val other = logins.login(alice)
        now += Duration.ofDays(2)
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        // Every request renews the login at once, as the app's first requests after a night do; one of them logs out.
        val uses = (1..40).map { pool.submit<Long?> { start.await(); logins.account(token)?.id } }
        val logOut = pool.submit { start.await(); logins.end(alice, logins.account(other)!!.login!!) }
        start.countDown()
        assertTrue(uses.all { it.get(30, TimeUnit.SECONDS) == alice }, "each request got the account and none failed on the renewal")
        logOut.get(30, TimeUnit.SECONDS)
        pool.shutdown()

        assertNull(logins.account(other), "the login logged out of stays ended")
        assertEquals(alice, logins.account(token)?.id)
        // And a log-out among requests that renew the same login: whatever the order, it ends it.
        val loggedOut = logins.login(alice)
        val id = logins.account(loggedOut)!!.login!!
        now += Duration.ofDays(2)
        val again = Executors.newFixedThreadPool(8)
        val go = CountDownLatch(1)
        val renewals = (1..20).map { again.submit<Long?> { go.await(); logins.account(loggedOut)?.id } }
        val end = again.submit { go.await(); logins.end(alice, id) }
        go.countDown()
        renewals.forEach { assertTrue(it.get(30, TimeUnit.SECONDS) in setOf(alice, null)) }
        end.get(30, TimeUnit.SECONDS)
        again.shutdown()
        assertNull(logins.account(loggedOut))
    }

    @Test
    fun aLoginMadeWithoutTheGroupCheckEndsOnceTheServerChecksIt() {
        val token = logins(group = null).login(alice)
        val checked = logins(group = "mealplanner").login(bob)

        // MEALPLANNER_OIDC_GROUP switched on: the login made without it ends once, and logging in again checks the group.
        val withGroup = logins(group = "mealplanner")
        assertNull(withGroup.account(token))
        assertNull(logins(group = null).account(token), "it was deleted, so switching the check off again does not bring it back")
        assertEquals(bob, withGroup.account(checked)?.id)
        // Another group altogether: the login let in under the first one ends as well.
        assertNull(logins(group = "family").account(checked))

        // Switched off, a login made under a group goes on: the server asks less of it than it passed.
        val member = withGroup.login(alice)
        assertEquals(alice, logins(group = null).account(member)?.id)
    }

    @Test
    fun onlyAFreshAccessTokenOfTheProviderMakesALogin() {
        val logins = logins()
        assertFailsWith<ConflictException> { logins.start(withAccessToken(alice, ago = Duration.ofMinutes(11))) }
        assertFailsWith<ConflictException> { logins.start(Account(alice, "sub-alice", null, null, issuedAt = null)) }
        // A login of the server makes no other: one stolen cannot leave copies behind that outlive its "Log out".
        val made = logins.account(logins.login(alice))!!
        assertFailsWith<ConflictException> { logins.start(made.copy(issuedAt = now)) }
        assertEquals(alice, logins.account(logins.start(withAccessToken(alice, ago = Duration.ofMinutes(9))).token)?.id)
    }

    @Test
    fun theExpiryForgetsOnlyTheLoginsThatRanOut() {
        val logins = logins()
        val old = logins.login(alice)
        now += Duration.ofDays(60)
        val recent = logins.login(bob)
        now += Duration.ofDays(31)
        assertEquals(1L, logins.expire())
        assertNull(logins.account(old))
        assertEquals(bob, logins.account(recent)?.id)
        assertEquals(0L, logins.expire())
    }

    @Test
    fun aRenewalTheDatabaseCannotTakeNowFailsNoRequest() {
        val refusing = RefusingWrites(opened.first)
        val logins = logins(on = refusing.database)
        val token = logins.login(alice)
        now += Duration.ofDays(80)
        refusing.refuse = { it.startsWith("UPDATE serverLogin") }
        assertEquals(alice, logins.account(token)?.id, "the request goes on without the renewal")
        refusing.refuse = { false }
        now += Duration.ofDays(11)
        assertNull(logins.account(token), "it was not renewed, so it ran out 90 days after its last renewal")
    }
}
