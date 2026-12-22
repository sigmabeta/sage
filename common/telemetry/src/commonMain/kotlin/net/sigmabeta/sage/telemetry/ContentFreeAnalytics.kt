package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.http.redact
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * The app's [Analytics] once Telemetry is configured. It calls [initial] until [attach] swaps in the
 * reporter's, and holds back the two calls whose arguments are free text, which the reporter would
 * otherwise send with only paths and addresses redacted:
 *
 * - [logError] becomes an `error` **Event** through [telemetry], carrying the operation and neither
 *   message.
 * - A screen opened with [SageAction.InitWithString] is reported without its argument, which can be a
 *   query or a title.
 */
internal class ContentFreeAnalytics(
    initial: Analytics,
    private val telemetry: Telemetry,
) : Analytics {
    private val target = MutableStateFlow(initial)

    fun attach(analytics: Analytics) {
        target.value = analytics
    }

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) =
        target.value.logScreenView(if (action is SageAction.InitWithString) NO_ARGUMENT else action, screen)

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) =
        target.value.logAction(action, fromScreen)

    override fun logEvent(event: SageEvent) = target.value.logEvent(event)

    override fun logAutoRefresh() = target.value.logAutoRefresh()

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) {
        val operation = redact(failedOperationName, TelemetryErrorForwarder.MAX_OPERATION_LENGTH)
        telemetry.recordError(operation.ifBlank { TelemetryErrorForwarder.UNKNOWN_OPERATION })
    }

    private companion object {
        val NO_ARGUMENT = SageAction.InitWithString("")
    }
}
