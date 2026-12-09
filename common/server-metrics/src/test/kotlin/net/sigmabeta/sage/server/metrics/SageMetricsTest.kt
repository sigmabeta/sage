package net.sigmabeta.sage.server.metrics

import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class SageMetricsTest {
    private fun metrics(app: String = "demo") = SageMetrics(app, MetricsConfig(port = null))

    /** The exposition line for [prefix], or the whole text when there is none. */
    private fun line(text: String, prefix: String): String =
        text.lines().firstOrNull { it.startsWith(prefix) } ?: error("no $prefix line in:\n$text")

    private fun value(text: String, prefix: String): Double {
        val line = line(text, prefix)
        return line.substringAfterLast(' ').toDouble()
    }

    @Test
    fun `a counter is exposed from its snake_case name with a total suffix`() {
        val metrics = metrics()
        val counter = metrics.counter("resolve_requests", mapOf("result" to "hit"))
        counter.increment()
        counter.increment(2.0)

        val text = metrics.scrape()
        assertEquals(3.0, value(text, "resolve_requests_total"), 0.0)
        assertTrue(line(text, "resolve_requests_total").contains("""result="hit""""))
        assertTrue(line(text, "resolve_requests_total").contains("""app="demo""""))
        assertFalse(text.contains("\nresolve_requests{"))
    }

    @Test
    fun `a timer records a measured duration in seconds`() {
        val metrics = metrics()
        metrics.timer("resolve_seconds", mapOf("target" to "catalog")).record(1500.milliseconds)

        val text = metrics.scrape()
        assertEquals(1.0, value(text, "resolve_seconds_count"), 0.0)
        assertEquals(1.5, value(text, "resolve_seconds_sum"), 0.001)
        assertTrue(line(text, "resolve_seconds_count").contains("""target="catalog""""))
    }

    @Test
    fun `a timer publishes a percentile histogram`() {
        val metrics = metrics()
        metrics.timer("resolve_seconds", mapOf("provider" to "igdb")).record(1500.milliseconds)

        val text = metrics.scrape()
        val buckets = text.lines().filter { it.startsWith("resolve_seconds_bucket") }
        assertTrue(buckets.isNotEmpty(), text)
        for (bucket in buckets) {
            assertTrue(bucket.contains("le="), bucket)
            assertTrue(bucket.contains("""provider="igdb""""), bucket)
        }
        assertTrue(
            buckets.any { it.contains("le=\"+Inf\"") && it.substringAfterLast(' ').toDouble() == 1.0 },
            text,
        )
    }

    @Test
    fun `a timer times a suspend block`() = runBlocking {
        val metrics = metrics()
        val timer = metrics.timer("work_seconds")

        assertEquals(7, timer.time { 7 })

        assertEquals(1.0, value(metrics.scrape(), "work_seconds_count"), 0.0)
    }

    @Test
    fun `a gauge reads its supplier at scrape time`() = runBlocking {
        val metrics = metrics()
        var depth = 3
        metrics.gauge("queue_depth", mapOf("queue" to "covers")) { depth.toDouble() }

        assertEquals(3.0, value(metrics.scrape(), "queue_depth"), 0.0)

        depth = 9
        val text = metrics.scrape()
        assertEquals(9.0, value(text, "queue_depth"), 0.0)
        assertTrue(line(text, "queue_depth").contains("""queue="covers""""))
    }

    @Test
    fun `every series carries the app tag`() {
        val metrics = metrics("sage-sample-test")
        metrics.counter("resolve_requests").increment()
        metrics.timer("resolve_seconds").record(1.milliseconds)
        metrics.gauge("queue_depth") { 0.0 }

        val samples = metrics.scrape().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(samples.isNotEmpty())
        for (sample in samples) {
            assertTrue(sample.contains("""app="sage-sample-test""""), sample)
        }
    }

    @Test
    fun `a timer value is reported to the millisecond it measured`() {
        val metrics = metrics()
        metrics.timer("resolve_seconds").record(42.milliseconds)

        assertTrue(abs(value(metrics.scrape(), "resolve_seconds_sum") - 0.042) < 0.0001)
    }

    @Test
    fun `a metric name that is not snake case is rejected`() {
        val metrics = metrics()
        val invalid = listOf(
            "ResolveRequests",
            "resolve-requests",
            "resolve.requests",
            "resolve requests",
            "",
            "_resolve",
        )
        for (name in invalid) {
            assertFailsWith<IllegalArgumentException>(name) { metrics.counter(name) }
            assertFailsWith<IllegalArgumentException>(name) { metrics.timer(name) }
            assertFailsWith<IllegalArgumentException>(name) { metrics.gauge(name) { 0.0 } }
        }
    }

    @Test
    fun `a label key that is not snake case is rejected`() {
        val metrics = metrics()
        for (key in listOf("Result", "res-ult", "res.ult", "", "_result", "1result")) {
            assertFailsWith<IllegalArgumentException>(key) { metrics.counter("resolve_requests", mapOf(key to "hit")) }
            assertFailsWith<IllegalArgumentException>(key) { metrics.timer("resolve_seconds", mapOf(key to "hit")) }
            assertFailsWith<IllegalArgumentException>(key) { metrics.gauge("queue_depth", mapOf(key to "hit")) { 0.0 } }
        }
    }

    @Test
    fun `the app label cannot be overridden per series`() {
        assertFailsWith<IllegalArgumentException> {
            metrics().counter("resolve_requests", mapOf("app" to "somewhere-else"))
        }
    }
}
