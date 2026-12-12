package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.appinfo.AppInfo
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * What [AnalyticsHttpReporter] reports to and how often. Data and the consent provider only; the
 * collaborators (HTTP client, file system, scope) are arguments of [AnalyticsHttpReporter.create].
 * A plain class, not a data class, so that [toString] can mask the token.
 *
 * @property endpoint the full OTLP/HTTP logs URL the batches are POSTed to, for example
 *   `https://collector.example.com/v1/logs`. A blank endpoint disables reporting entirely.
 * @property token sent as `Authorization: Bearer <token>`; a blank token sends no header.
 * @property installId a stable, anonymous per-install id, sent as `service.instance.id`.
 * @property serviceName sent as `service.name`.
 * @property appInfo supplies `service.version`, the version code, the build branch and
 *   `deployment.environment` (`debug` or `release`).
 * @property consent read on every record and every flush. While it returns false nothing is
 *   recorded, and a flush clears the queue instead of sending it.
 * @property resourceAttributes extra OTLP resource attributes, merged after the built-in ones. A key
 *   the reporter already sets (`service.name`, `service.version`, `service.instance.id`,
 *   `deployment.environment.name`, `deployment.environment`, `sage.version_code`,
 *   `sage.build_branch`) is ignored, and the reporter logs a warning naming it. Read once when the
 *   reporter is created, so it stays with the events that launch queues.
 * @property maxQueuedEvents the queue's bound; recording past it drops the oldest event.
 * @property maxBatchSize the most events sent in one request.
 * @property flushInterval how often the queue is flushed while the reporter runs.
 * @property initialBackoff the wait after the first failed send; each further failure doubles it.
 * @property maxBackoff the cap on the doubled wait. A larger `Retry-After` from the server still wins.
 */
class AnalyticsHttpConfig(
    val endpoint: String,
    val token: String,
    val installId: String,
    val serviceName: String,
    val appInfo: AppInfo,
    val consent: () -> Boolean,
    val resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
    val maxQueuedEvents: Int = DEFAULT_MAX_QUEUED_EVENTS,
    val maxBatchSize: Int = DEFAULT_MAX_BATCH_SIZE,
    val flushInterval: Duration = 60.seconds,
    val initialBackoff: Duration = 30.seconds,
    val maxBackoff: Duration = 1.hours,
) {
    init {
        require(maxQueuedEvents > 0) { "maxQueuedEvents must be positive, was $maxQueuedEvents" }
        require(maxBatchSize > 0) { "maxBatchSize must be positive, was $maxBatchSize" }
        require(flushInterval.isPositive()) { "flushInterval must be positive, was $flushInterval" }
        require(initialBackoff.isPositive()) { "initialBackoff must be positive, was $initialBackoff" }
        require(maxBackoff >= initialBackoff) { "maxBackoff ($maxBackoff) is below initialBackoff ($initialBackoff)" }
    }

    /** True when [endpoint] is blank, which turns the reporter into a no-op. */
    val isDisabled: Boolean get() = endpoint.isBlank()

    /**
     * Every field except [consent] and the attribute values, with the token shown as `***` (or
     * `<blank>`), never its value.
     */
    override fun toString(): String = "AnalyticsHttpConfig(" +
        "endpoint=$endpoint, token=${if (token.isBlank()) "<blank>" else "***"}, installId=$installId, " +
        "serviceName=$serviceName, appInfo=$appInfo, resourceAttributes=${resourceAttributes.keys}, " +
        "maxQueuedEvents=$maxQueuedEvents, maxBatchSize=$maxBatchSize, flushInterval=$flushInterval, " +
        "initialBackoff=$initialBackoff, maxBackoff=$maxBackoff)"

    companion object {
        const val DEFAULT_MAX_QUEUED_EVENTS = 500
        const val DEFAULT_MAX_BATCH_SIZE = 100
    }
}
