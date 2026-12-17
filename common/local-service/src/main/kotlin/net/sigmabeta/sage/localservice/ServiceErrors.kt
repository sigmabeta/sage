package net.sigmabeta.sage.localservice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.net.ConnectException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.nio.file.NoSuchFileException

/** Nothing is listening at [where] (a socket path or a URL). Apps usually turn this into their own wording. */
class NothingListeningError(
    val where: String,
    cause: Throwable? = null,
) : Exception("nothing is listening at $where", cause)

private val DIAL_FAILURES = listOf("No such file or directory", "Connection refused", "Not a socket")

/**
 * Whether [error], or any of its causes, means nothing is listening: a refused connection, a missing socket file,
 * a host that does not resolve. The JDK reports a failed Unix-socket dial as a plain `IOException` carrying the
 * `strerror` text, so those messages count too.
 */
fun isNothingListening(error: Throwable): Boolean = generateSequence(error) { it.cause }.any { cause ->
    cause is ConnectException ||
        cause is NoSuchFileException ||
        cause is UnresolvedAddressException ||
        cause is UnknownHostException ||
        DIAL_FAILURES.any { cause.message.orEmpty().contains(it) }
}

/** [NothingListeningError] for [endpoint] when [isNothingListening], else [error] itself. */
fun mapDialError(endpoint: ServiceEndpoint, error: Throwable): Throwable =
    if (isNothingListening(error)) NothingListeningError(endpoint.where, error) else error

/**
 * A non-2xx answer's error document: `{"code": <exit code>, "message": "…", …}`. [code] is 1 and [message] the
 * trimmed body when the body is not such a document; [fields] is the whole object when it is one, so an app reads
 * its own extra fields from it.
 */
data class ErrorBody(val status: Int, val code: Int, val message: String, val fields: JsonObject? = null)

/** A non-2xx answer from the service. */
class ServiceResponseError(val error: ErrorBody) : Exception(error.message) {
    val status: Int get() = error.status
    val code: Int get() = error.code
}

/** Decodes a non-2xx answer's [body]; see [ErrorBody]. */
fun decodeErrorBody(body: String, status: Int): ErrorBody {
    val document = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
    val code = (document?.get("code") as? JsonPrimitive)?.intOrNull
    val message = (document?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content
    return if (document != null && message != null) {
        ErrorBody(status, code ?: 1, message, document)
    } else {
        ErrorBody(status, 1, body.trim(), document)
    }
}
