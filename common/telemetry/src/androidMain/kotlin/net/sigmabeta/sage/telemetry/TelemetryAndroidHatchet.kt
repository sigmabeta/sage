package net.sigmabeta.sage.telemetry

import android.util.Log
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.Severity
import net.sigmabeta.sage.logging.StackTagHatchet

/**
 * An Android app's logger: writes to logcat like SAGE's `AndroidHatchet` (caller-derived tag, nothing
 * unless `enabled`, errors kept in [recentErrors] either way, lines chunked to logcat's limit), and
 * hands its errors to [forwarder]. An error with no caller frame is tagged with `fallbackTag`, the
 * app's name.
 */
class TelemetryAndroidHatchet internal constructor(
    enabled: Boolean,
    fallbackTag: String,
    private val forwarder: TelemetryErrorForwarder,
    stackOf: (Throwable) -> Array<StackTraceElement>,
) : StackTagHatchet(enabled, fallbackTag, stackOf),
    TelemetryForwardingHatchet {
    constructor(enabled: Boolean, fallbackTag: String, forwarder: TelemetryErrorForwarder) :
        this(enabled, fallbackTag, forwarder, Throwable::getStackTrace)

    override val unforwarded: Hatchet = UnforwardedHatchet({ recentErrors }, ::logUnforwarded)

    override fun log(severity: Int, message: String) {
        super.log(severity, message)
        forwarder.forward(severity, message) { recentErrors }
    }

    private fun logUnforwarded(severity: Int, message: String) = super.log(severity, message)

    /** Sends [line] to logcat, split at newlines and into chunks that fit its limit. */
    override fun write(severity: Int, tag: String?, line: String) {
        if (line.length < MAX_LOG_LENGTH) {
            println(severity, tag, line)
            return
        }
        var index = 0
        while (index < line.length) {
            val newline = line.indexOf('\n', index).let { if (it == -1) line.length else it }
            do {
                val end = newline.coerceAtMost(index + MAX_LOG_LENGTH)
                println(severity, tag, line.substring(index, end))
                index = end
            } while (index < newline)
            index++
        }
    }

    private fun println(severity: Int, tag: String?, text: String) {
        if (severity == Severity.ASSERT) Log.wtf(tag, text) else Log.println(severity, tag, text)
    }

    private companion object {
        const val MAX_LOG_LENGTH = 4000
    }
}
