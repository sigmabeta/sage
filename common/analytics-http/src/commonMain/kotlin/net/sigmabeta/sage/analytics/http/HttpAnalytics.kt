package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.getDetails
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.logging.Hatchet

/**
 * Maps [Analytics] calls onto [TelemetryEvent]s in [sink], recording nothing unless the consent lambda
 * returns true. Nothing thrown while mapping a call reaches the caller.
 *
 * Only type names and redacted text leave the device: an action or event is named by its class's
 * simple name and never by `toString()`, which can carry what the user typed. Errors carry no stack
 * trace. Two app-supplied strings are sent, redacted: a screen id (an enum's `name`, otherwise its
 * `toString()`) and a screen view's `SageAction.getDetails()`, which includes
 * `SageAction.InitWithString.arg`. Neither may carry personal data.
 */
internal class HttpAnalytics(
    private val sink: TelemetrySink,
    private val hatchet: Hatchet,
    consent: () -> Boolean,
) : Analytics {
    private val consent = ConsentCheck(consent, hatchet)

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) {
        mapped("logScreenView") {
            record(
                SCREEN_VIEW,
                attributes = buildMap {
                    put(SCREEN, screenName(screen))
                    put(ACTION_TYPE, TelemetryValue.Text(typeOf(action)))
                    action.getDetails()?.let { put(ACTION_DETAILS, text(it)) }
                },
            )
        }
    }

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) {
        mapped("logAction") {
            record(
                ACTION,
                attributes = mapOf(
                    SCREEN to screenName(fromScreen),
                    ACTION_TYPE to TelemetryValue.Text(typeOf(action)),
                ),
            )
        }
    }

    override fun logEvent(event: SageEvent) {
        mapped("logEvent") {
            record(EVENT, attributes = mapOf(EVENT_TYPE to TelemetryValue.Text(typeOf(event))))
        }
    }

    override fun logAutoRefresh() {
        mapped("logAutoRefresh") {
            record(AUTO_REFRESH)
        }
    }

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) {
        mapped("logError") {
            record(
                ERROR,
                severity = TelemetrySeverity.ERROR,
                attributes = buildMap {
                    put(ERROR_OPERATION, text(failedOperationName))
                    put(ERROR_MESSAGE, text(errorString))
                    put(EXCEPTION_TYPE, TelemetryValue.Text(typeOf(error)))
                    error.message?.let { put(EXCEPTION_MESSAGE, text(it)) }
                },
            )
        }
    }

    // App code runs while mapping (a screen id's toString, the consent lambda); a throw is logged and the
    // event dropped, never passed to the caller.
    private inline fun mapped(call: String, block: () -> Unit) = contained(hatchet, call, fallback = Unit, block)

    private fun record(
        name: String,
        severity: TelemetrySeverity = TelemetrySeverity.INFO,
        attributes: Map<String, TelemetryValue> = emptyMap(),
    ) {
        if (consent.granted()) sink.record(TelemetryEvent(name, severity, attributes))
    }

    private fun text(value: String) = TelemetryValue.Text(redact(value))

    // An enum screen is sent by its name, which an overridden toString can't change.
    private fun screenName(screen: AnalyticsScreenId) = text((screen as? Enum<*>)?.name ?: screen.toString())

    // simpleName, not qualifiedName: the latter is unavailable on JS.
    private fun typeOf(value: Any): String = value::class.simpleName ?: UNNAMED_TYPE

    companion object {
        const val SCREEN_VIEW = "sage.screen_view"
        const val ACTION = "sage.action"
        const val EVENT = "sage.event"
        const val AUTO_REFRESH = "sage.auto_refresh"
        const val ERROR = "sage.error"

        const val SCREEN = "sage.screen"
        const val ACTION_TYPE = "sage.action.type"
        const val ACTION_DETAILS = "sage.action.details"
        const val EVENT_TYPE = "sage.event.type"
        const val ERROR_OPERATION = "sage.error.operation"
        const val ERROR_MESSAGE = "sage.error.message"
        const val EXCEPTION_TYPE = "exception.type"
        const val EXCEPTION_MESSAGE = "exception.message"

        /** The type name of an anonymous class, which has no simple name. */
        const val UNNAMED_TYPE = "anonymous"
    }
}
