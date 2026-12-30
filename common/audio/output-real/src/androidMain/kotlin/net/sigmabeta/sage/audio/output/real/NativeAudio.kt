package net.sigmabeta.sage.audio.output.real

/**
 * The JNI surface of `libsage_audio_output.so` (built by `:common:audio:output-native`): one thin
 * object of `external` functions over an Oboe stream and the ring that feeds it.
 *
 * The native symbols embed this object's package and name
 * (`Java_net_sigmabeta_sage_audio_output_real_NativeAudio_*`), so moving or renaming it, or any of
 * its functions, needs the same change in `jni_bridge.cpp`. The handle is the native engine's
 * address: it never leaves [AndroidAudioOutput], and every call for one handle comes from that
 * stream's render thread. Counts are in frames; a frame holds one float per channel.
 */
internal object NativeAudio {
    private val library by lazy { System.loadLibrary(LIBRARY_NAME) }

    /** Loads the native library once; later calls do nothing. */
    fun loadNativeLib() = library

    /**
     * Opens an interleaved float Oboe output stream at [sampleRate] and returns its handle. [config]
     * holds the channel count, performance mode, sharing mode, usage, content type and sample-rate
     * conversion (`0` or `1`), in that order; see [AndroidAudioOutput] for the codes. Throws
     * [IllegalStateException] with Oboe's reason when the stream cannot open.
     */
    external fun nativeOpen(sampleRate: Int, config: IntArray): Long

    /**
     * Starts the stream, or resumes it after [nativePause]. Throws [IllegalStateException] when it cannot;
     * [nativeStreamError] then says whether the device disconnected, which may take up to 50 ms to settle.
     */
    external fun nativeStart(handle: Long)

    /** Pauses the stream, keeping what it holds. Throws when it cannot, as [nativeStart] does. */
    external fun nativePause(handle: Long)

    /** Drops every frame in the ring; the stream next plays what is written after this call. */
    external fun nativeFlush(handle: Long)

    /**
     * Copies up to [count] interleaved frames from [frames] into the ring and returns how many
     * fitted. A [count] that is not positive or needs more than `frames.size` samples writes nothing
     * and returns `0`, without throwing.
     */
    external fun nativeWrite(handle: Long, frames: FloatArray, count: Int): Int

    /** Frames in the ring that the stream has not read or dropped yet. */
    external fun nativeQueuedFrames(handle: Long): Int

    /**
     * How many frames [nativeWrite] can take now; until the next write it only grows. That is all the
     * ring doesn't have queued, except for an instant after a [nativeFlush] that met the stream's
     * callback copying: what it dropped then stays in use until the callback is done.
     */
    external fun nativeFreeFrames(handle: Long): Int

    /** How many frames the ring holds at this stream's channel count. */
    external fun nativeRingCapacity(handle: Long): Int

    /** Frames the stream has read, at the requested sample rate. */
    external fun nativeFramesRead(handle: Long): Long

    /**
     * Frames of silence the stream has played because the ring was empty. Only grows; includes the
     * silence around a pause or a flush.
     */
    external fun nativeUnderrunFrames(handle: Long): Long

    /**
     * Writes the stream's facts into [out] (five entries): performance mode, sharing mode, frames
     * per burst, latency in milliseconds and channel count. See [AndroidAudioOutput] for the codes.
     */
    external fun nativeStreamFacts(handle: Long, out: IntArray)

    /**
     * The first error Oboe's error callback recorded for the stream (an Oboe result code), or a disconnect
     * that the callback, [nativeStart] or [nativePause] found; `0` when there is none.
     */
    external fun nativeStreamError(handle: Long): Int

    /**
     * Records [error] from a native thread of its own, as Oboe's error callback would; the next
     * [nativeStreamError] returns it. With a [delayMillis] it returns at once and the error follows that
     * much later. For the device test, which cannot unplug the device.
     */
    external fun nativeRaiseError(handle: Long, error: Int, delayMillis: Int)

    /**
     * Makes the next [nativeStart] or [nativePause] fail with [result] instead of asking the stream. Just
     * before it fails, it raises [error] as [nativeRaiseError] does, unless that is `0`: without a
     * [delayMillis] the error is recorded first, with one it follows the failure. A [result] of `0` asks
     * for nothing. For the device test too.
     */
    external fun nativeFailNextCall(handle: Long, result: Int, error: Int, delayMillis: Int)

    /** Stops the stream; harmless when it already stopped or closed. */
    external fun nativeStop(handle: Long)

    /** Closes the stream and frees the engine; the handle is dead afterwards. */
    external fun nativeClose(handle: Long)

    private const val LIBRARY_NAME = "sage_audio_output"
}
