package net.sigmabeta.sage.audio.output

/**
 * Pulls mono frames from a consumer whenever an [AudioOutput] needs more audio.
 *
 * [render] is called on the output's own thread with a buffer that holds at least [frames] entries.
 * The callback must fill exactly `buffer[0 until frames]` with samples in `[-1.0, 1.0]`, where
 * `1.0` is full scale, and return [frames].
 *
 * A source that runs dry may fill fewer and return the number it did write; the output plays silence
 * for the rest of that render window and advances its clock by the frames the callback wrote. A
 * return value outside `0..frames` is clamped to that range.
 *
 * Do not block: the output calls [render] back to back on a real-time thread, and a slow callback
 * shows up as a dropout. The buffer is reused between calls, so copy anything that must outlive the
 * call.
 */
fun interface AudioRenderer {
    /**
     * Fills [frames] mono frames into [buffer] and returns how many frames it wrote: [frames] unless
     * the source ran short.
     */
    fun render(buffer: FloatArray, frames: Int): Int
}
