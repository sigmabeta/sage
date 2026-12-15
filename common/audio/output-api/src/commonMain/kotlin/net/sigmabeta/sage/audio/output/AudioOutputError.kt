package net.sigmabeta.sage.audio.output

/**
 * Why a started [AudioOutput] stopped playing without being asked to.
 *
 * After any of these the output stays started but silent and its clock stops advancing; the caller
 * recovers with [AudioOutput.stop] and [AudioOutput.start], which opens a new stream.
 */
class AudioOutputError(
    val kind: Kind,
    val message: String,
    /** The platform's or renderer's exception, when there was one. */
    val cause: Throwable? = null,
) {
    enum class Kind {
        /** The device went away (unplugged headphones, a Bluetooth drop) and the stream closed. */
        Disconnected,

        /** The platform stream failed for another reason. */
        StreamFailed,

        /** [AudioRenderer.render] threw; the output stopped feeding the stream. */
        RendererFailed,
    }

    override fun toString(): String = "AudioOutputError($kind: $message${cause?.let { ", cause=$it" } ?: ""})"
}

/**
 * Hears about an [AudioOutputError] on a started [AudioOutput].
 *
 * It is called once per failed stream, on the output's own render thread after that stream has
 * stopped feeding, never on the platform's real-time audio or error thread and never with the
 * output's locks held. It may call [AudioOutput.stop] and [AudioOutput.start] to recover, or hand
 * the error to another thread. Keep it short: a restart waits, bounded, for that thread to end.
 */
fun interface AudioOutputErrorListener {
    fun onError(error: AudioOutputError)
}
