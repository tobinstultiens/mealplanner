package dev.tobins.mealplanner.server

import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import java.util.concurrent.atomic.AtomicReference

/**
 * A driver that lets another request's change in at one moment of the request under test: right before one of its
 * statements, or right before it begins a transaction ([BEGIN]), outside any transaction, where a request on another
 * thread (or a second server process) could commit. The change runs on the request's own thread, as the turn to
 * write is that thread's while it waits to begin ([writing]); it goes through this driver too, but only once.
 */
class Interleaving(private val delegate: SqlDriver) : SqlDriver by delegate {
    private class Armed(val at: (String) -> Boolean, val change: () -> Unit)

    private val armed = AtomicReference<Armed?>(null)

    /** Runs [change] once, right before the first statement outside a transaction that [at] picks by its SQL, or [BEGIN]. */
    fun once(at: (String) -> Boolean, change: () -> Unit) = armed.set(Armed(at, change))

    /** Whether the change armed last ran: a test whose change never ran tested nothing. */
    val ran: Boolean get() = armed.get() == null

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        meddle(BEGIN)
        return delegate.newTransaction()
    }

    override fun execute(identifier: Int?, sql: String, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?): QueryResult<Long> {
        meddle(sql)
        return delegate.execute(identifier, sql, parameters, binders)
    }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        meddle(sql)
        return delegate.executeQuery(identifier, sql, mapper, parameters, binders)
    }

    private fun meddle(sql: String) {
        val next = armed.get() ?: return
        if (delegate.currentTransaction() == null && next.at(sql) && armed.compareAndSet(next, null)) next.change()
    }

    companion object {
        /** What [once] is given for the moment a transaction begins. */
        const val BEGIN = "BEGIN"
    }
}
