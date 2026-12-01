package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.Health
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.ServerSettings

/**
 * What "Test connection" asks of a server that may not be the one in use: whether it answers. Like the [ApiClient] call it
 * stands for, [health] throws when the call fails. The connection is [close]d when the test is done.
 */
internal interface ConnectionServer {
    suspend fun health(): Health

    fun close()
}

/** A server at the address of [settings], asked without a login, with a client of its own. */
internal fun connectionServer(settings: ServerSettings): ConnectionServer {
    val api = ApiClient(settings)
    return object : ConnectionServer {
        override suspend fun health() = api.health()
        override fun close() = api.close()
    }
}
