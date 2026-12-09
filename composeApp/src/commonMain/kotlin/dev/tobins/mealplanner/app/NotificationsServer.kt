package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.NotificationFacts
import dev.tobins.mealplanner.app.accounts.Session
import dev.tobins.mealplanner.app.tracking.WeightsServer
import dev.tobins.mealplanner.app.tracking.progressServer
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.get
import io.ktor.client.request.parameter

/**
 * What the background check of the notifications asks of the server, so that [askWhatIsDue] is tested with a server that
 * answers what a test says. Like the call it stands for, [due] throws when the call fails. The connection is [close]d when
 * the check is done.
 */
internal interface DueServer {
    suspend fun due(): NotificationFacts

    /** The weight log, which the check brings Health Connect's weighings into before it asks what is due. */
    val weights: WeightsServer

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
    today: String?,
    renew: suspend (refused: String?) -> Session?,
): DueServer {
    val api = ApiClient(settings, session, engine, refresh = renew)
    return object : DueServer {
        override suspend fun due() = api.notifications(today)
        override val weights = api.progressServer()
        override fun close() = api.close()
    }
}

/** What the account's data says is due, for the notifications (Android's background check); [today] is the device's own day (ISO) when it is asked for. */
internal suspend fun ApiClient.notifications(today: String?): NotificationFacts =
    http.get("api/notifications") { today?.let { parameter("today", it) } }.body()
