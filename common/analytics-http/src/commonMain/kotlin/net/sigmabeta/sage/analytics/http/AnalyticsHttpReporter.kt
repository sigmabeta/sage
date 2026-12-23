package net.sigmabeta.sage.analytics.http

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.connectivity.NetworkStatusProvider
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Hatchet
import okio.FileSystem
import okio.Path
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * An [Analytics] that ships telemetry to an OpenTelemetry collector as OTLP/HTTP JSON logs, through a
 * bounded on-disk queue. Build it with [create], bind [analytics] (and [sink], for app-specific
 * events) in the app graph, and call [start] once the app is up.
 *
 * [analytics] sends class names and redacted free text, plus two strings the app controls: each
 * `AnalyticsScreenId`'s `toString()` (an enum's `name`) and the argument of
 * `SageAction.InitWithString` on screen views. They are redacted, but must not carry personal data.
 */
class AnalyticsHttpReporter private constructor(
    /** The [Analytics] to bind: an OTLP reporter, or a [NoopAnalytics] when reporting is disabled. */
    val analytics: Analytics,
    /** Records app-specific [TelemetryEvent]s into the same queue as [analytics]. */
    val sink: TelemetrySink,
    private val onStart: () -> Unit,
    private val onFlush: () -> Unit,
) {
    /**
     * Starts sending: one flush now, then one every [AnalyticsHttpConfig.flushInterval] and whenever
     * the network comes online. Events recorded before this call wait in the queue. Calling it again
     * does nothing.
     */
    fun start(): Unit = onStart()

    /**
     * Sends what is queued now instead of at the next interval, for an event that may not wait, such as a
     * crash in a page the user is about to close. Returns at once. It is one more trigger: consent, the
     * backoff and connectivity still apply, and before [start] it does nothing.
     */
    fun flush(): Unit = onFlush()

    companion object {
        /**
         * Builds a reporter. Construction does no I/O and sends nothing; [start] does.
         *
         * A blank [AnalyticsHttpConfig.endpoint] returns a reporter whose [analytics] is a
         * [NoopAnalytics] logging through [hatchet] and whose [sink] discards: no file is created and
         * no request is made.
         *
         * @param httpClient the client to POST with. Its engine is the app's choice.
         * @param fileSystem where the queue lives; `FileSystem.SYSTEM` in an app, a fake in tests.
         * @param queuePath the queue file, in a directory the app owns (its data or cache directory).
         * @param scope owns the reporter's coroutines; cancel it to stop the reporter.
         * @param dispatchers the queue's work runs one coroutine at a time on [SageDispatchers.disk].
         * @param networkStatusProvider when given, nothing is sent while its status doesn't allow API
         *   requests, and going online triggers a flush.
         * @param clock stamps events.
         * @param timeSource times the backoff; monotonic, so wall-clock changes don't affect it.
         */
        fun create(
            config: AnalyticsHttpConfig,
            httpClient: HttpClient,
            fileSystem: FileSystem,
            queuePath: Path,
            scope: CoroutineScope,
            dispatchers: SageDispatchers,
            hatchet: Hatchet,
            networkStatusProvider: NetworkStatusProvider? = null,
            clock: Clock = Clock.System,
            timeSource: TimeSource = TimeSource.Monotonic,
        ): AnalyticsHttpReporter {
            if (config.isDisabled) {
                return AnalyticsHttpReporter(NoopAnalytics(hatchet), DiscardingSink, onStart = {}, onFlush = {})
            }
            val encoder = OtlpJsonEncoder(
                serviceName = config.serviceName,
                installId = config.installId,
                appInfo = config.appInfo,
                clock = clock,
                resourceAttributes = config.resourceAttributes,
            )
            if (encoder.ignoredResourceAttributes.isNotEmpty()) {
                hatchet.w(
                    "resourceAttributes keys ignored because the reporter sets them already: " +
                        encoder.ignoredResourceAttributes.joinToString(", "),
                )
            }
            val consent = ConsentCheck(config.consent, hatchet)
            val batcher = TelemetryBatcher(
                queue = TelemetryQueue(
                    fileSystem = fileSystem,
                    path = queuePath,
                    maxSize = config.maxQueuedEvents,
                    hatchet = hatchet,
                    accepts = OtlpJsonEncoder::isEntry,
                ),
                transport = OtlpHttpTransport(httpClient, config.endpoint, config.token, hatchet),
                encoder = encoder,
                config = config,
                consent = consent,
                scope = scope,
                dispatcher = dispatchers.disk.limitedParallelism(1),
                timeSource = timeSource,
                networkStatusProvider = networkStatusProvider,
                hatchet = hatchet,
            )
            val sink = QueueingSink(encoder, batcher, consent, hatchet)
            return AnalyticsHttpReporter(
                analytics = HttpAnalytics(sink, hatchet, config.consent),
                sink = sink,
                onStart = batcher::start,
                onFlush = batcher::flushSoon,
            )
        }
    }
}

/**
 * Encodes on the caller's thread (so the timestamp is the call's) and hands off to the batcher. A
 * failure in the app's consent lambda or clock drops the event and is logged; it never reaches the
 * caller.
 */
private class QueueingSink(
    private val encoder: OtlpJsonEncoder,
    private val batcher: TelemetryBatcher,
    private val consent: ConsentCheck,
    private val hatchet: Hatchet,
) : TelemetrySink {
    override fun record(event: TelemetryEvent) {
        contained(hatchet, "record", fallback = Unit) {
            if (consent.granted()) batcher.enqueue(encoder.encodeRecord(event))
        }
    }
}

private object DiscardingSink : TelemetrySink {
    override fun record(event: TelemetryEvent) = Unit
}
