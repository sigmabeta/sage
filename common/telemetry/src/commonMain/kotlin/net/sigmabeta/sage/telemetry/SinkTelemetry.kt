package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.analytics.http.TelemetrySink
import net.sigmabeta.sage.analytics.http.TelemetryValue

/**
 * Maps the shared **Events** onto [sink] (the reporter's). Every path goes through [recorded],
 * which checks [consent], so nothing is even handed to the sink while it is off; the reporter checks again
 * when it records. [onCrash] runs after each crash that was recorded.
 */
internal class SinkTelemetry(
    private val sink: TelemetrySink,
    private val consent: TelemetryConsent,
    private val onCrash: () -> Unit = {},
) : Telemetry {
    override val isReporting: Boolean = true

    private val lastScreen = MutableStateFlow<String?>(null)

    override fun recordAppOpen() = record(TelemetryEvent(EVENT_APP_OPEN))

    override fun recordScreenView(destination: Any) {
        val screen = destination::class.simpleName
        // Checked here too, so a screen shown while consent is off does not count as already sent.
        if (!consent.isEnabled() || screen == null || lastScreen.value == screen) return
        lastScreen.value = screen
        record(EVENT_SCREEN_VIEW, ATTRIBUTE_SCREEN to TelemetryValue.Text(screen))
    }

    override fun recordError(operation: String): Boolean {
        val attributes = mapOf(ATTRIBUTE_OPERATION to TelemetryValue.Text(operation))
        return recorded(TelemetryEvent(EVENT_ERROR, attributes = attributes))
    }

    override fun recordCrash(crash: TelemetryCrash): Boolean {
        val attributes = mapOf(
            ATTRIBUTE_EXCEPTION_CLASS to TelemetryValue.Text(crash.exceptionClass),
            ATTRIBUTE_THREAD to TelemetryValue.Text(crash.thread),
            ATTRIBUTE_STACK to TelemetryValue.Text(crash.stack),
            ATTRIBUTE_RECENT_ERRORS to TelemetryValue.Text(crash.recentErrors.joinToString("\n")),
        )
        return recorded(TelemetryEvent(EVENT_CRASH, attributes = attributes, timestamp = crash.timestamp))
            .also { if (it) onCrash() }
    }

    override fun recordSearch(resultCount: Int, destination: Any) {
        val screen = destination::class.simpleName ?: return
        record(
            EVENT_SEARCH_PERFORMED,
            ATTRIBUTE_RESULT_COUNT to TelemetryValue.Integer(resultCount.toLong()),
            ATTRIBUTE_SCREEN to TelemetryValue.Text(screen),
        )
    }

    override fun <A> recordAction(action: A, detail: TelemetryDetail?) where A : Enum<A>, A : TelemetryAction {
        val attributes = buildMap {
            put(ATTRIBUTE_ACTION, TelemetryValue.Text(action.wireName))
            if (detail != null) put(ATTRIBUTE_DETAIL, TelemetryValue.Text(detail.wireValue))
        }
        record(TelemetryEvent(EVENT_ACTION, attributes = attributes))
    }

    override fun record(event: TelemetryEvent) {
        recorded(event)
    }

    /** Records [event] if consent is on, and says whether it did. */
    private fun recorded(event: TelemetryEvent): Boolean {
        val enabled = consent.isEnabled()
        if (enabled) sink.record(event)
        return enabled
    }

    private fun record(name: String, vararg attributes: Pair<String, TelemetryValue>) =
        record(TelemetryEvent(name, attributes = mapOf(*attributes)))

    private companion object {
        const val EVENT_APP_OPEN = "app_open"
        const val EVENT_SCREEN_VIEW = "screen_view"
        const val EVENT_ERROR = "error"
        const val EVENT_CRASH = "crash"
        const val EVENT_SEARCH_PERFORMED = "search_performed"
        const val EVENT_ACTION = "action"
        const val ATTRIBUTE_SCREEN = "screen"
        const val ATTRIBUTE_OPERATION = "operation"
        const val ATTRIBUTE_EXCEPTION_CLASS = "exception_class"
        const val ATTRIBUTE_THREAD = "thread"
        const val ATTRIBUTE_STACK = "stack"
        const val ATTRIBUTE_RECENT_ERRORS = "recent_errors"
        const val ATTRIBUTE_RESULT_COUNT = "result_count"
        const val ATTRIBUTE_ACTION = "action"
        const val ATTRIBUTE_DETAIL = "detail"
    }
}
