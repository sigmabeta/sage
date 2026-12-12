package net.sigmabeta.sage.analytics.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.io.IOException
import net.sigmabeta.sage.testing.RecordingHatchet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OtlpHttpTransportTest {
    private val requests = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()
    private val hatchet = RecordingHatchet()

    private fun transport(
        token: String = "secret",
        respond: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
            respond("", HttpStatusCode.OK)
        },
    ): OtlpHttpTransport {
        val client = HttpClient(
            MockEngine { request ->
                requests += request
                bodies += request.body.toByteArray().decodeToString()
                respond(request)
            },
        )
        return OtlpHttpTransport(client, "https://collector.example/v1/logs", token, hatchet)
    }

    @Test
    fun `posts the body as JSON with a bearer token`() = runTest {
        val result = transport().send("""{"resourceLogs":[]}""")

        assertEquals(SendResult.Sent, result)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://collector.example/v1/logs", request.url.toString())
        assertEquals("Bearer secret", request.headers[HttpHeaders.Authorization])
        assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
        assertEquals("""{"resourceLogs":[]}""", bodies.single())
    }

    @Test
    fun `omits the authorization header when the token is blank`() = runTest {
        transport(token = " ").send("{}")

        assertNull(requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `retries what the OTLP spec calls retryable, holds auth failures and rejects every other status`() = runTest {
        val expected = mapOf(
            200 to SendResult.Sent,
            202 to SendResult.Sent,
            204 to SendResult.Sent,
            429 to SendResult.Retry(null),
            502 to SendResult.Retry(null),
            503 to SendResult.Retry(null),
            504 to SendResult.Retry(null),
            301 to SendResult.Rejected(301),
            308 to SendResult.Rejected(308),
            400 to SendResult.Rejected(400),
            401 to SendResult.Unauthorized(401),
            403 to SendResult.Unauthorized(403),
            404 to SendResult.Rejected(404),
            408 to SendResult.Rejected(408),
            413 to SendResult.Rejected(413),
            500 to SendResult.Rejected(500),
            501 to SendResult.Rejected(501),
            505 to SendResult.Rejected(505),
        )

        expected.forEach { (code, result) ->
            val actual = transport { respond("", HttpStatusCode.fromValue(code)) }.send("{}")
            assertEquals(result, actual, "status $code")
        }
    }

    @Test
    fun `passes a Retry-After hint through in milliseconds`() = runTest {
        listOf(429, 503).forEach { code ->
            val result = transport {
                respond("", HttpStatusCode.fromValue(code), headersOf(HttpHeaders.RetryAfter, "120"))
            }.send("{}")

            assertEquals(SendResult.Retry(120_000L), result, "status $code")
        }
    }

    @Test
    fun `ignores an unparseable Retry-After`() = runTest {
        val result = transport {
            val httpDate = "Wed, 21 Oct 2015 07:28:00 GMT"
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, httpDate))
        }.send("{}")

        assertEquals(SendResult.Retry(null), result)
    }

    @Test
    fun `turns an I-O failure into a retry`() = runTest {
        val result = transport { throw IOException("connection reset") }.send("{}")

        assertEquals(SendResult.Retry(null), result)
        assertEquals(listOf("w: Telemetry send failed: IOException: connection reset"), hatchet.formatted)
    }

    @Test
    fun `turns a Ktor timeout into a retry`() = runTest {
        val timeout = HttpRequestTimeoutException("https://collector.example/v1/logs", 10_000)

        val result = transport { throw timeout }.send("{}")

        assertEquals(SendResult.Retry(null), result)
    }

    @Test
    @Suppress("TooGenericExceptionThrown") // reproduces exactly what Ktor's JS engine throws
    fun `turns a JS fetch failure into a retry`() = runTest {
        // Ktor's JS engine reports a failed fetch as kotlin.Error, not an exception.
        val result = transport { throw Error("Fail to fetch") }.send("{}")

        assertEquals(SendResult.Retry(null), result)
        assertEquals(listOf("w: Telemetry send failed: Error: Fail to fetch"), hatchet.formatted)
    }

    @Test
    fun `turns any other failure into a retry, logging a redacted message`() = runTest {
        val result = transport { error("engine blew up at /home/someone/cache/x") }.send("{}")

        assertEquals(SendResult.Retry(null), result)
        assertEquals(listOf("w: Telemetry send failed: IllegalStateException: engine blew up at x"), hatchet.formatted)
    }

    @Test
    fun `turns a cancellation thrown by the engine into a retry while the caller is active`() = runTest {
        val result = transport { throw CancellationException("engine") }.send("{}")

        assertEquals(SendResult.Retry(null), result)
    }

    @Test
    fun `propagates the caller's own cancellation`() = runTest {
        val requested = CompletableDeferred<Unit>()
        var result: SendResult? = null
        val job = launch {
            result = transport {
                requested.complete(Unit)
                awaitCancellation()
            }.send("{}")
        }
        requested.await()

        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertNull(result)
    }
}
