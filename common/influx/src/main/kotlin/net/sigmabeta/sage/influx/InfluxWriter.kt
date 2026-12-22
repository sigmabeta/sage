package net.sigmabeta.sage.influx

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** Why a write failed. */
enum class WriteFailureKind {
    /** The token file is missing, unreadable or blank; nothing was sent. */
    TokenUnreadable,

    /** An I/O error, a timeout or an interrupted send; nothing about the answer is known. */
    Transport,

    /** The destination answered with a non-2xx status. */
    Rejected,
}

/** How one write went. */
sealed interface WriteOutcome {
    /** The destination accepted the body (any 2xx). */
    data object Sent : WriteOutcome

    /**
     * The body was not written: an unreadable token file, an I/O error, a timeout or a non-2xx answer. [kind] says
     * which, so callers need not match on [reason] text. [reason] may be logged: it never holds the token, the
     * destination's address or any point's content. [status] is the HTTP status of a non-2xx answer; [detail] is
     * the start of its body, which can quote what was sent, so it is kept apart from [reason].
     */
    data class Failed(
        val reason: String,
        val status: Int? = null,
        val detail: String = "",
        val kind: WriteFailureKind = WriteFailureKind.Transport,
    ) : WriteOutcome
}

/** Writes one line-protocol body (one line per point, joined by newlines). */
fun interface InfluxWriter {
    fun write(body: String): WriteOutcome

    /** Writes [lines] as one body. */
    fun write(lines: List<String>): WriteOutcome = write(lines.joinToString("\n"))
}

/**
 * The token in [path], trimmed, or null when the file is missing, unreadable or blank. Read at each use, so a
 * rotated token needs no restart.
 */
fun readInfluxToken(path: Path): String? = try {
    Files.readString(path).trim().takeIf { it.isNotEmpty() }
} catch (ignored: IOException) {
    null
}

/**
 * Writes to [destination] with the JDK's HTTP client: `POST` to [InfluxDestination.writeEndpoint] (nanosecond
 * precision) with `Authorization: Token <token>`. The token is read from [tokenFile] at every write and is never
 * kept, logged or put in a [WriteOutcome]; when it cannot be read, nothing is sent.
 *
 * The client is made at the first write that has a token, with [connectTimeout]; each request is bounded by
 * [requestTimeout]. [newClient] is a seam for tests.
 */
class JdkInfluxWriter(
    destination: InfluxDestination,
    val tokenFile: Path,
    private val requestTimeout: Duration = DEFAULT_REQUEST_TIMEOUT,
    connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    newClient: () -> HttpClient = { HttpClient.newBuilder().connectTimeout(connectTimeout).build() },
) : InfluxWriter {
    /** Where every body is written. */
    val endpoint: URI = URI(destination.writeEndpoint())

    private val client: HttpClient by lazy(newClient)

    override fun write(body: String): WriteOutcome {
        val token = readInfluxToken(tokenFile) ?: return WriteOutcome.Failed(
            "cannot read the token file $tokenFile",
            kind = WriteFailureKind.TokenUnreadable,
        )
        val request = HttpRequest.newBuilder(endpoint)
            .timeout(requestTimeout)
            .header("Authorization", "Token $token")
            .header("Content-Type", "text/plain; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofString(body, Charsets.UTF_8))
            .build()
        return try {
            val response = client.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
            outcome(response.statusCode(), response.body().orEmpty())
        } catch (e: IOException) {
            // The exception's message can name the destination's address, so only its kind is given.
            WriteOutcome.Failed(e.javaClass.simpleName, kind = WriteFailureKind.Transport)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            WriteOutcome.Failed("interrupted", kind = WriteFailureKind.Transport)
        }
    }

    private fun outcome(status: Int, body: String): WriteOutcome = if (status in SUCCESS) {
        WriteOutcome.Sent
    } else {
        WriteOutcome.Failed("HTTP $status", status, body.take(DETAIL_PREVIEW).trim(), WriteFailureKind.Rejected)
    }

    companion object {
        /** How long connecting may take. */
        val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)

        /** How long one write may take. */
        val DEFAULT_REQUEST_TIMEOUT: Duration = Duration.ofSeconds(10)

        /** How much of a rejected write's answer [WriteOutcome.Failed.detail] keeps. */
        const val DETAIL_PREVIEW: Int = 500

        private val SUCCESS = 200..299
    }
}
