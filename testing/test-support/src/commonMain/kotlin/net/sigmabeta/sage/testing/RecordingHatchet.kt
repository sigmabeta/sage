package net.sigmabeta.sage.testing

import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.logging.RecentErrors
import net.sigmabeta.sage.logging.Severity

/** One message a [RecordingHatchet] received, with the severity it arrived at. */
data class LogEntry(val severity: Int, val message: String)

/**
 * A [Hatchet] that keeps every message. Errors (severity at or above [Severity.ERROR]) also go to
 * [recentErrors], so code that reads the crash trail sees what a real Hatchet would show.
 *
 * Pass a [RecentErrors] to seed that trail or change its capacity. Not thread-safe; a test that
 * logs from several threads should read [entries] only after they finish.
 */
class RecordingHatchet(private val ring: RecentErrors = RecentErrors()) : Hatchet {
    private val recorded = mutableListOf<LogEntry>()

    /** Every message, oldest first. */
    val entries: List<LogEntry> get() = recorded.toList()

    /** Messages at error severity or above, oldest first. */
    val errors: List<String> get() = recorded.filter { Severity.isRecorded(it.severity) }.map { it.message }

    /** Every message as `"v: text"`, using the level's letter (`log` calls use the same letters). */
    val formatted: List<String> get() = recorded.map { "${letter(it.severity)}: ${it.message}" }

    override val recentErrors: List<HatchetError> get() = ring.snapshot()

    fun messagesAt(severity: Int): List<String> = recorded.filter { it.severity == severity }.map { it.message }

    override fun v(message: String) = log(Severity.VERBOSE, message)

    override fun d(message: String) = log(Severity.DEBUG, message)

    override fun i(message: String) = log(Severity.INFO, message)

    override fun w(message: String) = log(Severity.WARN, message)

    override fun e(message: String) = log(Severity.ERROR, message)

    override fun log(severity: Int, message: String) {
        recorded += LogEntry(severity, message)
        if (Severity.isRecorded(severity)) ring.record(message)
    }

    private fun letter(severity: Int): String = when (severity) {
        Severity.VERBOSE -> "v"
        Severity.DEBUG -> "d"
        Severity.INFO -> "i"
        Severity.WARN -> "w"
        Severity.ERROR -> "e"
        Severity.ASSERT -> "a"
        else -> severity.toString()
    }
}
