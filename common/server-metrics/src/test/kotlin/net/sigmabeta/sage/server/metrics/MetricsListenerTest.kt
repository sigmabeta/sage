package net.sigmabeta.sage.server.metrics

import net.sigmabeta.sage.server.EnvReader
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetricsListenerTest {
    private val http = HttpClient.newHttpClient()

    private fun get(port: Int, path: String): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path")).GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test
    fun `a disabled listener opens no port and its lifecycle is a no-op`() {
        val config = MetricsConfig.fromEnv(EnvReader.of(mapOf("SAGE_METRICS_PORT" to "off")))
        val metrics = SageMetrics("demo", config)

        metrics.start()
        assertNull(metrics.listeningPort)

        metrics.stop()
        assertNull(metrics.listeningPort)
    }

    @Test
    fun `an enabled listener serves the exposition and only that`() {
        val metrics = SageMetrics("demo", MetricsConfig(port = 0))
        metrics.counter("resolve_requests").increment()
        metrics.start()
        val port = assertNotNull(metrics.listeningPort)
        try {
            val scrape = get(port, "/metrics")
            assertEquals(200, scrape.statusCode())
            assertEquals("text/plain", scrape.headers().firstValue("content-type").orElse("").substringBefore(';'))
            assertTrue(scrape.body().contains("resolve_requests_total"))
            assertTrue(scrape.body().contains("""app="demo""""))

            assertEquals(404, get(port, "/").statusCode())
        } finally {
            metrics.stop()
        }

        assertFailsWith<IOException> { get(port, "/metrics") }
    }

    @Test
    fun `a second start keeps the one listener and a second stop is safe`() {
        val metrics = SageMetrics("demo", MetricsConfig(port = 0))
        metrics.start()
        try {
            val port = assertNotNull(metrics.listeningPort)

            metrics.start()

            assertEquals(port, metrics.listeningPort)
            assertEquals(200, get(port, "/metrics").statusCode())
        } finally {
            metrics.stop()
        }
        assertNull(metrics.listeningPort)

        metrics.stop()
        assertNull(metrics.listeningPort)
    }
}
