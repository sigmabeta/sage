package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryCrashFields

/**
 * The reports in [store] as a [CrashSource]. A report's message and its recent errors' text stay on the
 * device: only the exception's type, the thread, the stack's structural lines and the errors' tags go on.
 */
class StoredCrashes(private val store: CrashReportStore) : CrashSource {
    override val markerKey: String = MARKER_KEY

    override fun crashes(): List<DatedCrash> = store.list().map { DatedCrash(it.timestampMs) { it.reduced() } }

    private fun CrashReport.reduced() = TelemetryCrash(
        exceptionClass = TelemetryCrashFields.exceptionClass(exceptionClass),
        thread = TelemetryCrashFields.threadName(threadName),
        stack = structuralStack ?: TelemetryCrashFields.printedStack(exceptionClass, message, stackTrace),
        recentErrors = TelemetryCrashFields.recentErrors(recentErrors.map { it.tag }),
    )

    companion object {
        const val MARKER_KEY = "telemetry.crash.reported_through_ms"
    }
}
