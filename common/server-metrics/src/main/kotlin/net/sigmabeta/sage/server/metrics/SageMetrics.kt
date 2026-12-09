package net.sigmabeta.sage.server.metrics

import io.micrometer.core.instrument.Meter
import io.micrometer.core.instrument.Tag
import io.micrometer.core.instrument.Timer
import io.micrometer.core.instrument.binder.MeterBinder
import io.micrometer.core.instrument.binder.jvm.ClassLoaderMetrics
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics
import io.micrometer.core.instrument.binder.system.FileDescriptorMetrics
import io.micrometer.core.instrument.binder.system.ProcessorMetrics
import io.micrometer.core.instrument.binder.system.UptimeMetrics
import io.micrometer.core.instrument.config.MeterFilter
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import net.sigmabeta.sage.server.EnvReader
import net.sigmabeta.sage.server.isLoopbackHost
import org.slf4j.LoggerFactory
import java.util.concurrent.CopyOnWriteArrayList

private val logger = LoggerFactory.getLogger(SageMetrics::class.java)

/** Ktor's own prefix, replaced so the HTTP family reads like the rest of the registry. */
private const val HTTP_METRIC_NAME = "http.server.requests"

/** Ktor's tag for the request's authority; it is not route-derived, so it does not ship. */
private const val ADDRESS_TAG = "address"

/**
 * Drops Ktor's `address` tag from the HTTP family. The value comes from the request's authority
 * rather than the route, and a `Host` header can vary it, so it would be a client-controlled label
 * on every series. The family's labels stay `app`, `method`, `route`, `status` and `throwable`.
 */
private val DROP_ADDRESS_TAG = object : MeterFilter {
    override fun map(id: Meter.Id): Meter.Id =
        if (id.name == HTTP_METRIC_NAME) id.replaceTags(id.tags.filterNot { it.key == ADDRESS_TAG }) else id
}

/** How long the exposition listener is given to drain when [SageMetrics.stop] is called. */
private const val STOP_GRACE_MILLIS = 1_000L

/**
 * The JVM and process meters: memory, garbage collection, threads, class loading, the processor,
 * uptime (which carries the process start time) and file descriptors.
 *
 * Built per install: binders keep per-registry state (the GC listener, most visibly), so two
 * applications in one JVM do not share them.
 */
private fun jvmMeterBinders(): List<MeterBinder> = listOf(
    ClassLoaderMetrics(),
    JvmMemoryMetrics(),
    JvmGcMetrics(),
    JvmThreadMetrics(),
    ProcessorMetrics(),
    UptimeMetrics(),
    FileDescriptorMetrics(),
)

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
 * The exposition listener is separate from the app's own server: [start] opens a second Netty engine
 * that serves only `GET /metrics`, so a scrape never queues behind app work, and [stop] closes it.
 * Where it binds comes from [config]; a disabled config makes both calls no-ops.
 *
 * Names are snake_case and labels are bounded enumerations, never a name, id, path or query string;
 * the facade rejects a malformed name or label key at the call site rather than at scrape time.
 */
class SageMetrics(
    /** The value of the `app` label on every series. */
    val appName: String,
    /** Where the exposition listener binds, and whether it does. */
    private val config: MetricsConfig = MetricsConfig.fromEnv(EnvReader.system()),
) {
    private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT).also {
        it.config().commonTags(APP_LABEL, appName)
        // Before any meter exists: a filter added later makes Micrometer warn, and apps register
        // facade meters before their Ktor module calls install().
        it.config().meterFilter(DROP_ADDRESS_TAG)
    }

    // Micrometer holds a gauge's state object weakly, and the object here is the supplier itself.
    // Without a strong reference the supplier is collected and the gauge silently stops reporting.
    private val gaugeStates = CopyOnWriteArrayList<() -> Double>()

    private val lifecycleLock = Any()
    private var expositionServer: EmbeddedServer<*, *>? = null

    /** The port the listener bound to while it runs, or null. After `port = 0`, the OS's pick. */
    internal val listeningPort: Int?
        get() = synchronized(lifecycleLock) { boundPort }

    private var boundPort: Int? = null

    /**
     * Installs Ktor's Micrometer plugin on [app], pointed at this instance's registry. The app's
     * own application then records one `http.server.requests` timer per request, labelled with the
     * route template (never the request path), plus the JVM and process meters, with a percentile
     * histogram so Prometheus can compute p50/p95/p99.
     *
     * Install it once. The registry's own tags and filters are set when this instance is built, so
     * registering facade meters before install is fine; install first only so Ktor's plugin adds its
     * distribution filter before any meter exists, which is when Micrometer warns.
     */
    fun install(app: Application) {
        app.install(MicrometerMetrics) {
            registry = this@SageMetrics.registry
            metricName = HTTP_METRIC_NAME
            distributionStatisticConfig = DistributionStatisticConfig.Builder()
                .percentilesHistogram(true)
                .build()
            meterBinders = jvmMeterBinders()
        }
    }

    /**
     * Starts the exposition listener: a Netty engine of its own, serving only `GET /metrics` on
     * [MetricsConfig.bindHost] and [MetricsConfig.port], so a scrape never waits on app work.
     *
     * A disabled config makes this a no-op, and starting an already-running listener changes
     * nothing. A bind that is not [loopback][isLoopbackHost] logs a warning, because anyone who can
     * reach the port can read every series.
     */
    fun start() {
        synchronized(lifecycleLock) {
            if (expositionServer != null || !config.enabled) return
            val port = checkNotNull(config.port)
            if (!isLoopbackHost(config.bindHost)) {
                logger.warn(
                    "Metrics are exposed on {}:{}: the bind address is not loopback, so anyone who " +
                        "can reach it can read every series.",
                    config.bindHost,
                    port,
                )
            }
            val server = embeddedServer(Netty, host = config.bindHost, port = port) {
                metricsRoute(this@SageMetrics)
            }
            server.start(wait = false)
            expositionServer = server
            boundPort = runBlocking { server.engine.resolvedConnectors().firstOrNull()?.port }
        }
    }

    /** Stops the exposition listener. Safe when it was never started, or is already stopped. */
    fun stop() {
        synchronized(lifecycleLock) {
            expositionServer?.stop(STOP_GRACE_MILLIS, STOP_GRACE_MILLIS)
            expositionServer = null
            boundPort = null
        }
    }

    /** A counter, registered on first use. Increment it rather than keeping a second count. */
    fun counter(name: String, labels: Map<String, String> = emptyMap()): SageCounter {
        requireSnakeCase("counter", name)
        return SageCounter(registry.counter(name, tags(labels)))
    }

    /**
     * A timer that records durations in seconds. Hold the returned handle: looking it up again is a
     * registry map hit, but a field or local is clearer than a lookup per request.
     *
     * The timer publishes a percentile histogram, so the exposition carries `_bucket` series and
     * Prometheus computes p50/p95/p99 from them. Labels multiply those buckets.
     */
    fun timer(name: String, labels: Map<String, String> = emptyMap()): SageTimer {
        requireSnakeCase("timer", name)
        val timer = Timer.builder(name)
            .tags(tags(labels))
            .publishPercentileHistogram()
            .register(registry)
        return SageTimer(timer)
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
