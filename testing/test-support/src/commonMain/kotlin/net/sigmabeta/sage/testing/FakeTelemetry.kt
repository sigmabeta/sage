package net.sigmabeta.sage.testing

import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryAction
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryDetail

/**
 * A [Telemetry] that records each call in [calls], in order, and sends nothing. It applies no consent
 * and no de-duplication: a test sees exactly what its subject asked for. With [isReporting] false it is
 * the Telemetry of a silent build: [recordError] and [recordCrash] return false, and [calls] still has the call.
 */
class FakeTelemetry(override val isReporting: Boolean = true) : Telemetry {
    /** One recorded call. */
    sealed interface Call {
        data object AppOpen : Call

        data class ScreenView(val destination: Any) : Call

        data class Error(val operation: String) : Call

        data class Crash(val crash: TelemetryCrash) : Call

        data class Search(val resultCount: Int, val destination: Any) : Call

        data class Action(val action: TelemetryAction, val detail: TelemetryDetail?) : Call

        /** An app's own Event. */
        data class Recorded(val event: TelemetryEvent) : Call
    }

    val calls: MutableList<Call> = mutableListOf()

    /** The destinations passed to [recordScreenView], in order. */
    val screenViews: List<Any> get() = calls.filterIsInstance<Call.ScreenView>().map { it.destination }

    /** The crashes passed to [recordCrash], in order. */
    val crashes: List<TelemetryCrash> get() = calls.filterIsInstance<Call.Crash>().map { it.crash }

    override fun recordAppOpen() {
        calls += Call.AppOpen
    }

    override fun recordScreenView(destination: Any) {
        calls += Call.ScreenView(destination)
    }

    override fun recordError(operation: String): Boolean {
        calls += Call.Error(operation)
        return isReporting
    }

    override fun recordCrash(crash: TelemetryCrash): Boolean {
        calls += Call.Crash(crash)
        return isReporting
    }

    override fun recordSearch(resultCount: Int, destination: Any) {
        calls += Call.Search(resultCount, destination)
    }

    override fun <A> recordAction(action: A, detail: TelemetryDetail?) where A : Enum<A>, A : TelemetryAction {
        calls += Call.Action(action, detail)
    }

    override fun record(event: TelemetryEvent) {
        calls += Call.Recorded(event)
    }
}
