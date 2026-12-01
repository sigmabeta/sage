package net.sigmabeta.sage.logging

/**
 * A [Hatchet] for desktop JVM apps. Lines read `L/Tag: <thread> || message`, one per line of the
 * message, with WARN and above on stderr and the rest on stdout. [fallbackTag] names the logger
 * when no caller frame is found. Nothing is printed unless [enabled]; errors are recorded anyway.
 * Open so an app can subclass it; tags still resolve to the app's calling code.
 */
open class JvmHatchet internal constructor(
    private val fallbackTag: String,
    enabled: Boolean,
    stackOf: (Throwable) -> Array<StackTraceElement>,
) : StackTagHatchet(enabled, fallbackTag, stackOf) {
    constructor(fallbackTag: String, enabled: Boolean = true) : this(fallbackTag, enabled, Throwable::getStackTrace)

    override fun write(severity: Int, tag: String?, line: String) {
        val prefix = "${severity.toLevelChar()}/${tag ?: formatFixedWidth(fallbackTag, TAG_WIDTH)}"
        val sink = if (severity >= Severity.WARN) System.err else System.out
        // Per line, so the prefix appears on every line of a multi-line message.
        for (part in line.lineSequence()) {
            sink.println("$prefix: $part")
        }
    }

    private fun Int.toLevelChar() = when (this) {
        Severity.VERBOSE -> 'V'
        Severity.DEBUG -> 'D'
        Severity.INFO -> 'I'
        Severity.WARN -> 'W'
        Severity.ERROR -> 'E'
        else -> 'A'
    }
}
