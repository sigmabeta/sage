package net.sigmabeta.sage.logging

/**
 * Severity levels accepted by [Hatchet.log]. The values match `android.util.Log`'s constants, so
 * a call site that passes a raw int stays portable across platforms.
 */
object Severity {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    /** Whether a Hatchet should keep a message of this severity in its recent errors. */
    fun isRecorded(severity: Int): Boolean = severity >= ERROR

    /** The level's letter in a log line; anything that is not a level below [ASSERT] is `A`. */
    fun letter(severity: Int): Char = when (severity) {
        VERBOSE -> 'V'
        DEBUG -> 'D'
        INFO -> 'I'
        WARN -> 'W'
        ERROR -> 'E'
        else -> 'A'
    }
}
