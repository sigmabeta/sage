package net.sigmabeta.sage.logging

/**
 * A [Hatchet] that hands every line to [route] as `<thread> || <message>`, with [thread] padded
 * or center-ellipsized to 16 characters like the stack-tagged Hatchets, and keeps errors in
 * [recentErrors], tagged with the fixed [tag] and raw [thread]. For targets with no stack walking
 * and no thread names, such as a browser console, where [thread] is a fixed label.
 */
open class RoutedHatchet(
    private val tag: String,
    private val thread: String,
    private val route: (severity: Int, message: String) -> Unit,
) : Hatchet {
    private val errors = RecentErrors()
    private val linePrefix = "${formatFixedWidth(thread, THREAD_NAME_WIDTH)} || "

    override val recentErrors: List<HatchetError>
        get() = errors.snapshot()

    override fun v(message: String) = log(Severity.VERBOSE, message)

    override fun d(message: String) = log(Severity.DEBUG, message)

    override fun i(message: String) = log(Severity.INFO, message)

    override fun w(message: String) = log(Severity.WARN, message)

    override fun e(message: String) = log(Severity.ERROR, message)

    override fun log(severity: Int, message: String) {
        route(severity, linePrefix + message)
        if (Severity.isRecorded(severity)) errors.record(message, tag, thread)
    }

    private companion object {
        const val THREAD_NAME_WIDTH = 16
        const val ELLIPSIS = "..."

        /** Pads [text] to [width], or center-ellipsizes it when longer. */
        fun formatFixedWidth(text: String, width: Int): String = when {
            text.length == width -> text

            text.length < width -> text.padEnd(width)

            else -> {
                val keep = width - ELLIPSIS.length
                val head = (keep + 1) / 2
                val tail = keep / 2
                text.substring(0, head) + ELLIPSIS + text.substring(text.length - tail)
            }
        }
    }
}
