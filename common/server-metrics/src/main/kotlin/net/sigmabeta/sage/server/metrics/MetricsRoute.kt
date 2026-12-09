package net.sigmabeta.sage.server.metrics

import io.ktor.http.ContentType
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing

/** The path the exposition is served on. */
private const val METRICS_PATH = "/metrics"

/** Prometheus' text exposition format, version 0.0.4. */
private val PROMETHEUS_CONTENT_TYPE = ContentType.parse("text/plain; version=0.0.4; charset=utf-8")

/**
 * Serves `GET /metrics` with [metrics]' Prometheus text exposition.
 *
 * [SageMetrics.start] mounts this on the exposition listener it runs on its own engine, so a scrape
 * never queues behind the app's work. This function is also the way to mount the route elsewhere,
 * including inside a test's `testApplication`.
 */
fun Application.metricsRoute(metrics: SageMetrics) {
    routing {
        get(METRICS_PATH) {
            call.respondText(metrics.scrape(), PROMETHEUS_CONTENT_TYPE)
        }
    }
}
