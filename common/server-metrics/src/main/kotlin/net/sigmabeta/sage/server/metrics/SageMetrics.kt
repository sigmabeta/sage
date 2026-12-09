package net.sigmabeta.sage.server.metrics

import io.micrometer.core.instrument.Tag
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import net.sigmabeta.sage.server.EnvReader
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The metrics surface of one server: a Prometheus registry with `app=<appName>` on every series, and
 * the typed handles an app records through.
 *
 * Every method is safe from any thread, so a route, a background coroutine and an HTTP client
 * interceptor can share one instance. The registry itself is never exposed: meters come from
 * [counter], [timer] and [gauge], and the exposition from the module's own `/metrics` endpoint.
 *
 * The registry is created at construction, so a metric registered before the application is built is
 * fine. Installing [MicrometerMetrics] afterwards only adds the HTTP and JVM meters (see [install]).
 *
 * Names are snake_case and labels are bounded enumerations, never a name, id, path or query string;
 * the facade rejects a malformed name or label key at the call site rather than at scrape time.
 */
class SageMetrics(
    /** The value of the `app` label on every series. */
    val appName: String,
    config: MetricsConfig = MetricsConfig.fromEnv(EnvReader.system()),
) {
    private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT).apply {
        config().commonTags(APP_LABEL, appName)
    }

    // Micrometer holds a gauge's state object weakly, and the object here is the supplier itself.
    // Without a strong reference the supplier is collected and the gauge silently stops reporting.
    private val gaugeStates = CopyOnWriteArrayList<() -> Double>()

    /** A counter, registered on first use. Increment it rather than keeping a second count. */
    fun counter(name: String, labels: Map<String, String> = emptyMap()): SageCounter {
        requireSnakeCase("counter", name)
        return SageCounter(registry.counter(name, tags(labels)))
    }

    /**
     * A timer that records durations in seconds. Hold the returned handle: looking it up again is a
     * registry map hit, but a field or local is clearer than a lookup per request.
     */
    fun timer(name: String, labels: Map<String, String> = emptyMap()): SageTimer {
        requireSnakeCase("timer", name)
        return SageTimer(registry.timer(name, tags(labels)))
    }

    /**
     * A gauge whose value [supplier] is asked for at scrape time. The supplier must be cheap and
     * non-blocking — it runs on the scraping thread, and a slow one makes the scrape time out —
     * and must not throw. The facade keeps the supplier alive, so a lambda literal is enough.
     */
    fun gauge(name: String, labels: Map<String, String> = emptyMap(), supplier: () -> Double) {
        requireSnakeCase("gauge", name)
        registry.gauge(name, tags(labels), supplier) { it() }
        gaugeStates += supplier
    }

    /** The Prometheus text exposition of the whole registry, for the module's `/metrics` route. */
    internal fun scrape(): String = registry.scrape()

    private fun tags(labels: Map<String, String>): List<Tag> {
        for (key in labels.keys) {
            requireSnakeCase("label", key)
            require(key != APP_LABEL) { "the \"$APP_LABEL\" label is set by SageMetrics, not by a metric" }
        }
        return labels.map { Tag.of(it.key, it.value) }
    }

    companion object {
        /** The label every series carries: the app's name. */
        internal const val APP_LABEL: String = "app"

        private val SNAKE_CASE = Regex("[a-z][a-z0-9_]*")

        internal fun requireSnakeCase(kind: String, name: String) {
            require(SNAKE_CASE.matches(name)) {
                "$kind \"$name\" is not snake_case: lowercase letters, digits and underscores, starting with a letter"
            }
        }
    }
}
