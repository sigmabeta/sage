package net.sigmabeta.sage.telemetry

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.analytics.http.AnalyticsHttpConfig
import net.sigmabeta.sage.analytics.http.AnalyticsHttpReporter
import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.appinfo.AppVersionKind
import net.sigmabeta.sage.appinfo.appVersionKind
import net.sigmabeta.sage.connectivity.NetworkStatusProvider
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Hatchet
import okio.FileSystem
import okio.Path
import kotlin.time.Duration.Companion.seconds

/**
 * An app's **Telemetry** for one launch: an [AnalyticsHttpReporter] with the stored Install id, this
 * [session] and [device] as resource attributes, and [consent] as its consent check. Each app graph
 * builds one and binds [analytics] and [telemetry].
 *
 * Only a **Reporting build** reports: one whose version is a release or a nightly (see [appVersionKind]) and
 * that was given an [endpoint]. Any other build, dev included, binds a [NoopAnalytics] and a [telemetry] that
 * records nothing: no client is made, no queue file is touched and nothing is sent.
 *
 * @param serviceName the OTLP `service.name` every Event is sent under: the app's name.
 * @param httpClient makes the client, on the app's choice of Ktor engine. Called once, and only when
 *   the endpoint is configured.
 * @param fileSystem where the queue lives; `FileSystem.SYSTEM`, or an in-memory one in the browser.
 * @param queuePath the reporter's queue file, in a directory the app owns.
 * @param scope the app's lifetime scope, which the reporter runs on.
 * @param hatchet the app's logger. The reporter logs through its [withoutTelemetry] view, so its own
 *   failures never become Events.
 * @param networkStatusProvider when given, nothing is sent while offline and going online triggers a
 *   send. Without it the reporter relies on its own retry and backoff.
 */
@Suppress("LongParameterList")
class TelemetryReporter(
    private val serviceName: String,
    private val endpoint: TelemetryEndpoint,
    private val device: TelemetryDevice,
    private val session: TelemetrySession,
    private val installIdStore: InstallIdStore,
    private val consent: TelemetryConsent,
    private val appInfo: AppInfo,
    private val httpClient: () -> HttpClient,
    private val fileSystem: FileSystem,
    private val queuePath: Path,
    private val scope: CoroutineScope,
    private val dispatchers: SageDispatchers,
    hatchet: Hatchet,
    private val networkStatusProvider: NetworkStatusProvider? = null,
) {
    private val hatchet = hatchet.withoutTelemetry()
    private val started = MutableStateFlow(false)
    private val deferredSink = DeferredTelemetrySink()
    private val running = MutableStateFlow<AnalyticsHttpReporter?>(null)
    private val versionReports = appVersionKind(appInfo.versionName) in REPORTING_KINDS
    private val isReporting = !endpoint.isBlank && versionReports

    /** Records the app's Events; inert unless this is a Reporting build. */
    val telemetry: Telemetry =
        if (isReporting) SinkTelemetry(deferredSink, consent, onCrash = ::sendCrashSoon) else InertTelemetry

    /**
     * The app's [Analytics]. It sends errors, as `error` Events with the operation only, and drops screens, actions
     * and the rest: those are recorded on [telemetry]. Outside a Reporting build it only logs.
     */
    val analytics: Analytics = if (isReporting) ErrorAnalytics(telemetry) else NoopAnalytics(this.hatchet)

    /**
     * Starts reporting: reads the Install id and the stored consent, hands the reporter whatever was
     * recorded meanwhile, records `app_open` and starts sending. A [TelemetryPlatform.SERVER] records
     * no `app_open`. Does nothing when unconfigured, and nothing on a second call. If storage or the HTTP
     * client fails, the failure is logged and nothing is sent in this launch.
     */
    fun start() {
        if (!started.compareAndSet(expect = false, update = true)) return
        if (!isReporting) {
            hatchet.i(notReportingReason())
            return
        }
        scope.launch {
            containFailure(hatchet, "start") {
                val installId = installIdStore.installId()
                // Wait for the stored choice, so a user who turned Telemetry off gets no app_open.
                consent.enabled.first()
                val reporter = reporter(installId)
                running.value = reporter
                deferredSink.attach(reporter.sink)
                if (device.platform != TelemetryPlatform.SERVER) telemetry.recordAppOpen()
                reporter.start()
            }
        }
    }

    private fun notReportingReason(): String = when {
        endpoint.isBlank && !versionReports ->
            "Telemetry is not configured and version '${appInfo.versionName}' is not a release or nightly; " +
                "nothing is sent."

        endpoint.isBlank -> "Telemetry is not configured for this build; nothing is sent."

        else -> "Telemetry is not sent from version '${appInfo.versionName}'; only release and nightly builds report."
    }

    // A browser's queue is in memory and its user may close the page before the next flush. Elsewhere the
    // queue is on disk, so a crash can wait.
    private fun sendCrashSoon() {
        if (device.platform == TelemetryPlatform.WEB) running.value?.flush()
    }

    private fun reporter(installId: String): AnalyticsHttpReporter = AnalyticsHttpReporter.create(
        config = AnalyticsHttpConfig(
            endpoint = endpoint.url,
            token = endpoint.token,
            installId = installId,
            serviceName = serviceName,
            appInfo = appInfo,
            consent = consent::isEnabled,
            resourceAttributes = telemetryResourceAttributes(session, device),
            flushInterval = if (device.platform == TelemetryPlatform.WEB) WEB_FLUSH_INTERVAL else FLUSH_INTERVAL,
        ),
        httpClient = httpClient(),
        fileSystem = fileSystem,
        queuePath = queuePath,
        scope = scope,
        dispatchers = dispatchers,
        hatchet = hatchet,
        networkStatusProvider = networkStatusProvider,
    )

    private object InertTelemetry : Telemetry {
        override val isReporting: Boolean = false

        override fun recordAppOpen() = Unit

        override fun recordScreenView(destination: Any) = Unit

        override fun recordError(operation: String): Boolean = false

        override fun recordCrash(crash: TelemetryCrash): Boolean = false

        override fun recordSearch(resultCount: Int, destination: Any) = Unit

        override fun <A> recordAction(action: A, detail: TelemetryDetail?) where A : Enum<A>, A : TelemetryAction = Unit

        override fun record(event: TelemetryEvent) = Unit
    }

    private companion object {
        val REPORTING_KINDS = setOf(AppVersionKind.Release, AppVersionKind.Nightly)

        val FLUSH_INTERVAL = 60.seconds

        // A browser's queue goes with its tab, so a short visit would otherwise send only app_open.
        val WEB_FLUSH_INTERVAL = 5.seconds
    }
}
