package net.sigmabeta.sage.server.metrics

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpMetricsTest {
    private fun metrics(app: String = "sage-sample-test") = SageMetrics(app, MetricsConfig(port = null))

    private fun samples(text: String) = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }

    @Test
    fun `a parameterised route is labelled with its template, not the request path`() = testApplication {
        val metrics = metrics()
        application {
            metrics.install(this)
            routing {
                get("/items/{id}") { call.respondText("an item") }
            }
        }

        assertEquals(HttpStatusCode.OK, client.get("/items/42").status)

        val text = metrics.scrape()
        assertTrue(text.contains("http_server_requests_seconds"), text)
        assertTrue(text.contains("http_server_requests_seconds_bucket"), text)
        assertTrue(text.contains("""route="/items/{id}""""), text)
        assertFalse(text.contains("/items/42"), text)
        assertFalse(text.contains("""route="42""""), text)
    }

    @Test
    fun `the HTTP family drops Ktor's address label`() = testApplication {
        val metrics = metrics()
        application {
            metrics.install(this)
            routing {
                get("/items/{id}") { call.respondText("an item") }
            }
        }

        assertEquals(
            HttpStatusCode.OK,
            client.get("/items/1") { header(HttpHeaders.Host, "evil.example:1234") }.status,
        )

        val text = metrics.scrape()
        val http = text.lines().filter { it.startsWith("http_server_requests_") }
        assertTrue(http.isNotEmpty(), text)
        for (line in http) {
            assertFalse(line.contains("address="), line)
        }
        assertFalse(text.contains("evil.example"), text)
    }

    @Test
    fun `the address label stays dropped when a meter predates install`() = testApplication {
        val metrics = metrics()
        // An app that records at startup registers facade meters before the Ktor module installs.
        metrics.gauge("queue_depth") { 1.0 }
        application {
            metrics.install(this)
            routing {
                get("/items/{id}") { call.respondText("an item") }
            }
        }

        client.get("/items/1")

        val http = metrics.scrape().lines().filter { it.startsWith("http_server_requests_") }
        assertTrue(http.isNotEmpty())
        for (line in http) {
            assertFalse(line.contains("address="), line)
        }
    }

    @Test
    fun `every sample the plugin registers carries the app tag`() = testApplication {
        val metrics = metrics("sage-sample-test")
        application {
            metrics.install(this)
            routing {
                get("/items/{id}") { call.respondText("an item") }
            }
        }
        client.get("/items/1")

        val text = metrics.scrape()
        assertTrue(samples(text).isNotEmpty(), text)
        for (sample in samples(text)) {
            assertTrue(sample.contains("""app="sage-sample-test""""), sample)
        }
    }

    @Test
    fun `the JVM and process meters are bound`() = testApplication {
        val metrics = metrics()
        application { metrics.install(this) }
        // The application block runs on the first client call, which is when the plugin binds.
        client.get("/")

        val text = metrics.scrape()
        for (family in listOf(
            "jvm_memory_used_bytes",
            "jvm_classes_loaded_classes",
            "jvm_threads_live_threads",
            "system_cpu_count",
            "process_uptime_seconds",
            "process_start_time_seconds",
            "process_files_open_files",
        )) {
            assertTrue(text.contains(family), "no $family in:\n$text")
        }
    }

    @Test
    fun `the metrics route serves the Prometheus text exposition`() = testApplication {
        val metrics = metrics()
        metrics.counter("resolve_requests").increment()
        application { metricsRoute(metrics) }

        val response = client.get("/metrics")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Text.Plain.withoutParameters(), response.contentType()?.withoutParameters())
        assertEquals("0.0.4", response.contentType()?.parameter("version"))
        assertTrue(response.bodyAsText().contains("resolve_requests_total"))
    }

    @Test
    fun `the metrics route serves nothing else`() = testApplication {
        val metrics = metrics()
        application { metricsRoute(metrics) }

        assertEquals(HttpStatusCode.NotFound, client.get("/").status)
    }
}
