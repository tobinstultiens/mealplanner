package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.plan.notifications
import io.ktor.client.engine.HttpClientEngine

/**
 * What the background check of the notifications asks of the server, so that [askWhatIsDue] is tested with a server that
 * answers what a test says. Like the call it stands for, [due] throws when the call fails. The connection is [close]d when
 * the check is done.
 */
internal interface DueServer {
    suspend fun due(): NotificationFacts

    fun close()
}

/**
 * A server at [settings] asked with the stored [session], with a client of its own. [renew] is asked for a new session when
 * the server refuses the token the request was sent with (see [ApiClient]).
 */
internal fun dueServer(
    settings: ServerSettings,
    session: Session,
    engine: HttpClientEngine?,
    renew: suspend (refused: String?) -> Session?,
): DueServer {
    val api = ApiClient(settings, session, engine, refresh = renew)
    return object : DueServer {
        override suspend fun due() = api.notifications()
        override fun close() = api.close()
    }
}
