package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

/**
 * A failure whose [message] is a sentence the app wrote for the user (a login answer that does not match,
 * a refusal the picker passes on). It stays as it is, while any other exception, a library's
 * [IllegalStateException] included, is told in plain words by [failedFrom]. Throw this, not `error(...)`, for such sentences.
 */
internal class AppError(override val message: String) : IllegalStateException(message)

/** Result of loading something from the server. */
internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    /**
     * [status] is the HTTP status when the server answered with an error. [technical]: [message] is
     * the text of an exception, such as "unexpected end of stream on http://...", not a sentence for
     * the user. [unreadable]: the server answered, but the app could not read the answer.
     * [lostConnection]: the request could not connect, timed out or was cut off. [timedOut]: of those, the request went
     * out and no answer came within the client's limit ([ApiClient.ANSWER_LIMIT][dev.tobins.mealplanner.app.ApiClient.ANSWER_LIMIT]),
     * so the server may still have made what it asked (issue 437). [reason] is the
     * server's optional machine-readable `reason` next to its `error` sentence, for a screen that must
     * tell two answers with the same status apart (503: generation is off, or a write is busy), and [detail] the optional
     * `detail` that says more about it (a refused login whose request for an account waits, issue 314).
     */
    data class Failed(
        val message: String,
        val status: Int? = null,
        val technical: Boolean = false,
        val unreadable: Boolean = false,
        val lostConnection: Boolean = false,
        val reason: String? = null,
        val detail: String? = null,
        val timedOut: Boolean = false,
    ) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

internal suspend fun <T> load(block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    failedFrom(e)
}

/** What [e], thrown by a request, means for the user: the server's explanation, or a technical failure flagged as such. */
internal suspend fun failedFrom(e: Throwable): Load.Failed {
    if (e is AppError) return Load.Failed(e.message)
    if (e is ResponseException) {
        // The server explains errors as {"error": "...", "reason": "...", "detail": "..."} (reason and detail are optional); fall back to the status line when there is no sentence or it is empty.
        val body = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(e.response.bodyAsText()) as? kotlinx.serialization.json.JsonObject }.getOrNull()
        fun field(name: String) = (body?.get(name) as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        val status = e.response.status
        return Load.Failed(field("error") ?: Strings.current(CommonMsg.SERVER_ANSWERED, status.value, status.description), status.value, reason = field("reason"), detail = field("detail"))
    }
    return Load.Failed(
        e.message ?: Strings.current(CommonMsg.UNKNOWN_ERROR),
        technical = e.message != null,
        unreadable = e is SerializationException || e is ContentConvertException,
        lostConnection = e is IOException || e is HttpRequestTimeoutException,
        timedOut = sentButNotAnswered(e),
    )
}

/**
 * Whether [e] says that the request went out and its answer did not come in time: Ktor's limit of the whole call (the
 * only one the web's fetch has), or OkHttp's of reading the answer. A time-out while connecting is no such thing, as
 * nothing was sent: on Android it ends sooner ([ApiClient.CONNECT_LIMIT][dev.tobins.mealplanner.app.ApiClient.CONNECT_LIMIT])
 * as a `ConnectTimeoutException`, no [SocketTimeoutException]. The web's fetch has no connect limit, so there a connect
 * that hangs ends at the call's limit and cannot be told apart from a call that got no answer.
 */
private fun sentButNotAnswered(e: Throwable): Boolean = e is HttpRequestTimeoutException || e is SocketTimeoutException

/**
 * The sentence for a change that failed with [failed], as [failureSentence] says it with [msg]; but a change that got no
 * answer in time ([Load.Failed.timedOut]) may still have been made by a server that was only slow (issue 437), so then
 * [showSaved] first asks the server for what the page shows, answering whether it answered, and the sentence says that no
 * answer came and whether the page now shows what is saved. A caller in a [ChangeQueue]'s turn asks straight, not through
 * what waits for the queue, which would wait for its own turn. [showSaved] stops at the first request that fails: the
 * page cannot be refreshed then, and that is said without waiting for the rest.
 *
 * It asks twice. The server may not have made the change yet when it reads the first asking: a server that stopped for a
 * while takes up the change and the asking at once when it goes on, and may read the recipe before it has written it (on
 * the emulator a keeping time stayed as it was on the page, though the server had it). The second asking is sent once
 * the first is answered, so the server has been running the change since before then.
 */
internal suspend fun changeFailure(failed: Load.Failed, msg: Msg? = null, showSaved: suspend () -> Boolean): String =
    if (!failed.timedOut) failureSentence(failed, msg) else Strings.current(noAnswerMsg(showSaved))

/** What [changeFailure] says after a change that got no answer in time, once [showSaved] has asked twice as it says why. */
internal suspend fun noAnswerMsg(showSaved: suspend () -> Boolean): CommonMsg =
    if (showSaved() && showSaved()) CommonMsg.NO_ANSWER_SHOWS_SAVED else CommonMsg.NO_ANSWER_NOT_REFRESHED

/**
 * The sentence for a change that failed with [failed] on a screen that shows what is being typed or chosen, not what the
 * server has (a form, a dialog): as [failureSentence] says it with [msg], but for no answer in time that it may have been
 * saved all the same (issue 437), as the server may still have made it. What was typed stays, as it may not have been.
 */
internal fun changeFailureSentence(failed: Load.Failed, msg: Msg? = null): String =
    if (failed.timedOut) Strings.current(CommonMsg.NO_ANSWER_MAYBE_SAVED) else failureSentence(failed, msg)

/** [text] as a sentence: capitalised and with a full stop unless it ends in one already; blank stays as it is. */
internal fun sentence(text: String): String =
    if (text.isBlank()) text else text.replaceFirstChar { it.uppercase() }.let { if (it.last() in ".!?") it else "$it." }

/**
 * What a snackbar says about [failed], as a sentence: the server's own explanation, or for a technical
 * failure a plain reason (never the exception's text). With [msg] the reason is filled into it ("Could not refresh: {0}").
 * Every place that shows a failed request in a sentence goes through here, so none shows raw text.
 */
internal fun failureSentence(failed: Load.Failed, msg: Msg? = null): String {
    val reason = reasonOf(failed)
    return sentence(if (msg == null) reason else Strings.current(msg, reason))
}

/** Runs [action]; null when it worked, else the sentence for a snackbar. */
internal suspend fun failureOf(action: suspend () -> Unit): String? = (load(action) as? Load.Failed)?.let { failureSentence(it) }

/**
 * Why [e], caught where the app did something other than [load], failed, as a fragment for inside a sentence:
 * an [AppError]'s own sentence, else the plain reason from [failedFrom], so an exception's text
 * ("unexpected end of stream on http://...") is never shown.
 */
internal suspend fun reasonOf(e: Throwable): String = reasonOf(failedFrom(e))

/** Why [failed] failed, as a fragment for inside a sentence: the server's explanation or a plain reason. */
internal fun reasonOf(failed: Load.Failed): String = if (failed.technical) plainReason(failed) else failed.message

@Composable
internal fun ErrorMessage(title: String, failed: Load.Failed, onRetry: () -> Unit) {
    val t = LocalStrings.current
    val detail = failed.message
    val openServer = LocalOpenServerSettings.current
    Column(
        Modifier.fillMaxSize().padding(Spacing.Message),
        verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        // An exception's own text ("unexpected end of stream on http://...") is no sentence for the user:
        // a plain one says what happened and the text stays behind "Details".
        if (failed.technical) {
            val plain = plainReason(failed)
            ErrorBanner(summary = sentence(plain), details = detail, modifier = Modifier.fillMaxWidth())
        } else if (detail.length <= 100 && '\n' !in detail) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            ErrorBanner(summary = detail.lineSequence().first().take(100) + "…", details = detail, modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
            Button(onClick = onRetry) { Text(t(CommonMsg.TRY_AGAIN)) }
            if (openServer != null) TextButton(onClick = openServer) { Text(t(CommonMsg.SERVER_SETTINGS)) }
        }
    }
}

/** Opens the server settings; provided by [App] so any error message can offer it. */
val LocalOpenServerSettings = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** What a technical failure means in a few plain words, such as "the server could not be reached". */
internal fun plainReason(failed: Load.Failed): String = Strings.current(
    when {
        failed.unreadable -> CommonMsg.UNREADABLE_ANSWER
        failed.lostConnection -> CommonMsg.NO_CONNECTION
        else -> CommonMsg.WENT_WRONG
    },
)
