package net.sigmabeta.sage.analytics.http

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.sigmabeta.sage.connectivity.parseRetryAfterMs
import net.sigmabeta.sage.logging.Hatchet
import kotlin.coroutines.cancellation.CancellationException

/** What one POST came to. */
internal sealed interface SendResult {
    /** A 2xx: the batch is delivered. */
    data object Sent : SendResult

    /** Worth sending again later: 408, 429, 5xx, anything unexpected, or a failed request. */
    data class Retry(val afterMs: Long?) : SendResult

    /** Any other 4xx: the collector won't take this batch, so it is dropped rather than retried. */
    data class Rejected(val code: Int) : SendResult
}

/** Sends one encoded request body. The batcher's only view of the network. */
internal fun interface TelemetryTransport {
    /** Never throws except to propagate the caller's cancellation. */
    suspend fun send(body: String): SendResult
}

/**
 * POSTs an OTLP/HTTP JSON body to [endpoint] with [httpClient], whose engine is the app's choice.
 * [send] never throws except to propagate its own cancellation.
 */
internal class OtlpHttpTransport(
    private val httpClient: HttpClient,
    private val endpoint: String,
    private val token: String,
    private val hatchet: Hatchet,
) : TelemetryTransport {
    override suspend fun send(body: String): SendResult = runCatching {
        httpClient.post(endpoint) {
            // Status codes are mapped below, whatever the client's own default.
            expectSuccess = false
            if (token.isNotBlank()) header(HttpHeaders.Authorization, "Bearer $token")
            setBody(TextContent(body, ContentType.Application.Json))
        }
    }.fold(
        onSuccess = { response -> classify(response.status, response.headers[HttpHeaders.RetryAfter]) },
        onFailure = { failure ->
            // Our own cancellation propagates; a cancellation from inside the client is a failed send.
            if (failure is CancellationException) currentCoroutineContext().ensureActive()
            // Any engine's I/O, timeout or platform failure means "try again later", never a crash.
            hatchet.w("Telemetry send failed: ${failure::class.simpleName}: ${failure.message}")
            SendResult.Retry(afterMs = null)
        },
    )

    private fun classify(status: HttpStatusCode, retryAfter: String?): SendResult = when {
        status.isSuccess() -> SendResult.Sent
        status.value in CLIENT_ERRORS && status.value !in RETRYABLE_CLIENT_ERRORS -> SendResult.Rejected(status.value)
        else -> SendResult.Retry(parseRetryAfterMs(retryAfter))
    }

    private companion object {
        val CLIENT_ERRORS = 400..499

        // 408 Request Timeout and 429 Too Many Requests say "later", not "never".
        val RETRYABLE_CLIENT_ERRORS = setOf(408, 429)
    }
}
