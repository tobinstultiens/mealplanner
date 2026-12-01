package dev.tobins.mealplanner.server.shopping

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

/**
 * A driver that writes down the reads a piece of work runs ([of]), each with whether it ran inside a transaction: to
 * see what a change does while it holds the write turn, which every other writer waits for.
 */
class QueryLog(private val delegate: SqlDriver) : SqlDriver by delegate {
    /** One read: its SQL, and whether a transaction was open as it ran. */
    data class Read(val sql: String, val inTransaction: Boolean)

    @Volatile
    private var reads: MutableList<Read>? = null

    /** The reads [work] runs, in order; on this thread only, as a test runs one piece of work at a time. */
    fun of(work: () -> Unit): List<Read> {
        val log = mutableListOf<Read>()
        reads = log
        try {
            work()
        } finally {
            reads = null
        }
        return log
    }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        reads?.add(Read(sql, delegate.currentTransaction() != null))
        return delegate.executeQuery(identifier, sql, mapper, parameters, binders)
    }
}
