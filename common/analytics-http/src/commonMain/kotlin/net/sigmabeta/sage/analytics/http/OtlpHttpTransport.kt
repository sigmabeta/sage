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
import kotlinx.io.IOException
import net.sigmabeta.sage.connectivity.parseRetryAfterMs
import net.sigmabeta.sage.logging.Hatchet

/** What one POST came to. */
internal sealed interface SendResult {
    /** A 2xx: the batch is delivered. */
    data object Sent : SendResult

    /** Worth sending again later: 429, 502, 503, 504, or an I/O failure (timeouts included). */
    data class Retry(val afterMs: Long?) : SendResult

    /** Any other status: the collector won't take this batch, so it is dropped rather than retried. */
    data class Rejected(val code: Int) : SendResult
}

/** Sends one encoded request body. The batcher's only view of the network. */
internal fun interface TelemetryTransport {
    /** Maps a response or an I/O failure onto a [SendResult]; cancellation propagates. */
    suspend fun send(body: String): SendResult
}

/**
 * POSTs an OTLP/HTTP JSON body to [endpoint] with [httpClient], whose engine is the app's choice.
 * An I/O failure is a [SendResult.Retry]; cancellation and other exceptions propagate.
 */
internal class OtlpHttpTransport(
    private val httpClient: HttpClient,
    private val endpoint: String,
    private val token: String,
    private val hatchet: Hatchet,
) : TelemetryTransport {
    /**
     * Only an I/O failure becomes a [SendResult.Retry]: `kotlinx.io.IOException`, which Ktor's timeouts
     * and the JVM engines' connection errors extend. Cancellation and any other exception propagate.
     */
    override suspend fun send(body: String): SendResult = try {
        val response = httpClient.post(endpoint) {
            // Status codes are mapped below, whatever the client's own default.
            expectSuccess = false
            if (token.isNotBlank()) header(HttpHeaders.Authorization, "Bearer $token")
            setBody(TextContent(body, ContentType.Application.Json))
        }
        classify(response.status, response.headers[HttpHeaders.RetryAfter])
    } catch (failure: IOException) {
        hatchet.w("Telemetry send failed: ${failure::class.simpleName}: ${failure.message}")
        SendResult.Retry(afterMs = null)
    }

    // The OTLP/HTTP spec's retryable set; everything else that isn't 2xx won't succeed on a resend.
    private fun classify(status: HttpStatusCode, retryAfter: String?): SendResult = when {
        status.isSuccess() -> SendResult.Sent
        status.value in RETRYABLE -> SendResult.Retry(parseRetryAfterMs(retryAfter))
        else -> SendResult.Rejected(status.value)
    }

    private companion object {
        // 429 Too Many Requests, 502 Bad Gateway, 503 Service Unavailable, 504 Gateway Timeout.
        val RETRYABLE = setOf(429, 502, 503, 504)
    }
}
