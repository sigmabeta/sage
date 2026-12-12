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
import net.sigmabeta.sage.connectivity.parseRetryAfterMs
import net.sigmabeta.sage.logging.Hatchet

/** What one POST came to. */
internal sealed interface SendResult {
    /** A 2xx: the batch is delivered. */
    data object Sent : SendResult

    /** Worth sending again later: 429, 502, 503, 504, or a request that failed to complete. */
    data class Retry(val afterMs: Long?) : SendResult

    /** Any other status: the collector won't take this batch, so it is dropped rather than retried. */
    data class Rejected(val code: Int) : SendResult

    /**
     * A 401 or 403: the token is missing, wrong or revoked. The batcher keeps the batch and backs off
     * as for a [Retry], so a bad token can't wipe the queue; the queue's bound still limits growth.
     */
    data class Unauthorized(val code: Int) : SendResult
}

/** Sends one encoded request body. The batcher's only view of the network. */
internal fun interface TelemetryTransport {
    /** Maps a response or a failed request onto a [SendResult]; only cancellation propagates. */
    suspend fun send(body: String): SendResult
}

/**
 * POSTs an OTLP/HTTP JSON body to [endpoint] with [httpClient], whose engine is the app's choice.
 * A request that fails to complete is a [SendResult.Retry]; only cancellation propagates.
 */
internal class OtlpHttpTransport(
    private val httpClient: HttpClient,
    private val endpoint: String,
    private val token: String,
    private val hatchet: Hatchet,
) : TelemetryTransport {
    /**
     * Any failure to complete the request becomes a [SendResult.Retry]: I/O errors, Ktor timeouts and
     * anything else the engine throws, including the `kotlin.Error` Ktor's JS engine uses for a failed
     * fetch. A failed send must never crash the host. A cancellation propagates only when this
     * coroutine is itself cancelled; one the engine throws while it is active is a failed send.
     */
    override suspend fun send(body: String): SendResult =
        containedSuspending(hatchet, "send", SendResult.Retry(afterMs = null)) {
            val response = httpClient.post(endpoint) {
                // Status codes are mapped below, whatever the client's own default.
                expectSuccess = false
                if (token.isNotBlank()) header(HttpHeaders.Authorization, "Bearer $token")
                setBody(TextContent(body, ContentType.Application.Json))
            }
            classify(response.status, response.headers[HttpHeaders.RetryAfter])
        }

    // The OTLP/HTTP spec's retryable set is retried; everything else that isn't 2xx won't succeed on a
    // resend. Auth failures depart from the spec: the batch is held until the token is fixed.
    private fun classify(status: HttpStatusCode, retryAfter: String?): SendResult = when {
        status.isSuccess() -> SendResult.Sent
        status.value in RETRYABLE -> SendResult.Retry(parseRetryAfterMs(retryAfter))
        status.value in AUTH_FAILURES -> SendResult.Unauthorized(status.value)
        else -> SendResult.Rejected(status.value)
    }

    private companion object {
        // 429 Too Many Requests, 502 Bad Gateway, 503 Service Unavailable, 504 Gateway Timeout.
        val RETRYABLE = setOf(429, 502, 503, 504)

        // 401 Unauthorized, 403 Forbidden.
        val AUTH_FAILURES = setOf(401, 403)
    }
}
