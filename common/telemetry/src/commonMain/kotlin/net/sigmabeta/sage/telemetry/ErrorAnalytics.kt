package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.http.redact
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * The [Analytics] of a **Reporting build**. Only [logError] is sent: an `error` **Event** through [telemetry],
 * carrying the operation and neither message, under the same rule as logged errors ([ErrorEvents]).
 *
 * Everything else is dropped. SAGE's screens report every tap and event here, which would push crashes out of the
 * bounded queue. An app records its screens and its allowlisted actions on [Telemetry] instead.
 */
internal class ErrorAnalytics(private val telemetry: Telemetry) : Analytics {
    private val errors = ErrorEvents()

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) =
        errors.record(telemetry, redact(failedOperationName, ErrorEvents.MAX_OPERATION_LENGTH))

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) = Unit

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) = Unit

    override fun logEvent(event: SageEvent) = Unit

    override fun logAutoRefresh() = Unit
}
