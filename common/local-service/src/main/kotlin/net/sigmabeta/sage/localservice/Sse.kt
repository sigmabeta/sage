package net.sigmabeta.sage.localservice

/** One server-sent event: its [name] and its [payload] (the data lines joined with a newline). */
data class SseEvent(val name: String, val payload: String)

/** A stream of server-sent events: [next] blocks for the next one and returns null at the end of the stream. */
interface EventStream : AutoCloseable {
    fun next(): SseEvent?

    /** Ends the stream; safe from any thread and more than once. */
    override fun close()
}

/**
 * Assembles server-sent event frames from lines: `event:` names the frame, each `data:` line adds a payload line,
 * a blank line ends the frame. Comment lines (keepalives), unknown fields and lines without a colon are skipped;
 * a trailing carriage return and one space after the colon are dropped. A frame with neither a name nor data
 * yields nothing.
 *
 * A frame without an `event:` line is named [defaultEventName]: `message`, as the SSE specification says, unless
 * the caller passes something else (an empty string keeps the name empty).
 */
class SseFrameParser(private val defaultEventName: String = DEFAULT_EVENT_NAME) {
    private var name = ""
    private val data = mutableListOf<String>()

    /** Feeds one line (without its newline); returns the frame it completes, or null. */
    fun feed(rawLine: String): SseEvent? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return complete()
        if (':' in line) {
            val value = line.substringAfter(':').removePrefix(" ")
            when (line.substringBefore(':')) {
                "event" -> name = value
                "data" -> data += value
            }
        }
        return null
    }

    private fun complete(): SseEvent? {
        if (name.isEmpty() && data.isEmpty()) return null
        val event = SseEvent(name.ifEmpty { defaultEventName }, data.joinToString("\n"))
        name = ""
        data.clear()
        return event
    }

    companion object {
        /** The SSE specification's name for an event without an `event:` line. */
        const val DEFAULT_EVENT_NAME: String = "message"
    }
}

/** Writing server-sent event frames. */
object SseFrames {
    /** A comment frame a server writes when it has had nothing to send for a while. */
    const val KEEPALIVE: String = ": keepalive\n\n"

    /**
     * One frame: an `event:` line (left out when [name] is empty), one `data:` line per line of [payload], and a
     * blank line. [SseFrameParser] reads it back as the same name and payload.
     */
    fun frame(name: String, payload: String): String = buildString {
        if (name.isNotEmpty()) append("event: ").append(name).append('\n')
        payload.split('\n').forEach { append("data: ").append(it).append('\n') }
        append('\n')
    }
}
