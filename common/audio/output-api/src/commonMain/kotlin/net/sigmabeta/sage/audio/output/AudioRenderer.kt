package net.sigmabeta.sage.audio.output

/**
 * Pulls mono frames from a consumer whenever an [AudioOutput] needs more audio.
 *
 * [render] is called on the output's own thread with a buffer that holds at least [frames] entries.
 * [frames] is at most [AudioStreamFacts.framesPerBurst] and may be smaller. The callback fills
 * `buffer[0 until frames]` with samples in `[-1.0, 1.0]`, where `1.0` is full scale, and returns
 * [frames].
 *
 * A source that runs dry may fill fewer and return the number it did write. The output pads the
 * rest of that render window with silence and plays the whole window, so [AudioOutput.framesPlayed]
 * advances by [frames], silence included, not by the return value. A return value outside
 * `0..frames` is clamped to that range.
 *
 * **One thread at a time.** An output never calls [render] from two threads at once, including
 * across a restart: a [AudioOutput.start] that would overlap a render thread still winding down
 * from an earlier, abandoned start or a slow stop waits for it, bounded, and throws
 * [IllegalStateException] instead of starting a second renderer.
 *
 * **Exceptions.** If [render] throws after [AudioOutput.start] has returned, the output catches it on
 * its render thread, logs it, stops feeding and lets the stream wind down; the exception never
 * reaches the thread's uncaught-exception handler. The clock then stops advancing, and the caller
 * recovers with [AudioOutput.stop] and [AudioOutput.start].
 *
 * Do not block: the output calls [render] back to back on a real-time thread, and a slow callback
 * shows up as a dropout. The buffer is reused between calls, so copy anything that must outlive the
 * call.
 */
fun interface AudioRenderer {
    /**
     * Fills [frames] mono frames into [buffer] and returns how many frames it wrote: [frames] unless
     * the source ran short, in which case the output plays silence for the rest.
     */
    fun render(buffer: FloatArray, frames: Int): Int
}
