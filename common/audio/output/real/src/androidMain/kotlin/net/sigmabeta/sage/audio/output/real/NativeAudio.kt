package net.sigmabeta.sage.audio.output.real

/**
 * The JNI surface of `libsage_audio_output.so` (built by `:common:audio:output:native`): one thin
 * object of `external` functions over an Oboe stream and the ring that feeds it.
 *
 * The native symbols embed this object's package and name
 * (`Java_net_sigmabeta_sage_audio_output_real_NativeAudio_*`), so moving or renaming it, or any of
 * its functions, needs the same change in `jni_bridge.cpp`. The handle is the native engine's
 * address: it never leaves [AndroidAudioOutput], and every call for one handle comes from that
 * stream's render thread.
 */
internal object NativeAudio {
    private val library by lazy { System.loadLibrary(LIBRARY_NAME) }

    /** Loads the native library once; later calls do nothing. */
    fun loadNativeLib() = library

    /**
     * Opens a mono float Oboe output stream at [sampleRate] and returns its handle. Throws
     * [IllegalStateException] with Oboe's reason when the stream cannot open.
     */
    external fun nativeOpen(sampleRate: Int): Long

    /** Starts the stream. Throws [IllegalStateException] with Oboe's reason when it cannot. */
    external fun nativeStart(handle: Long)

    /**
     * Copies up to [count] frames from [frames] into the ring and returns how many fitted. A [count]
     * that is not positive or exceeds `frames.size` writes nothing and returns `0`, without throwing.
     */
    external fun nativeWrite(handle: Long, frames: FloatArray, count: Int): Int

    /** Frames in the ring that the stream has not read yet. */
    external fun nativeQueuedFrames(handle: Long): Int

    /** How many frames the ring holds. */
    external fun nativeRingCapacity(): Int

    /** Frames the stream has read, at the requested sample rate. */
    external fun nativeFramesRead(handle: Long): Long

    /**
     * Writes the stream's facts into [out] (four entries): performance mode, sharing mode, frames
     * per burst and latency in milliseconds. See [AndroidAudioOutput] for the codes.
     */
    external fun nativeStreamFacts(handle: Long, out: IntArray)

    /** Stops the stream; harmless when it already stopped or closed. */
    external fun nativeStop(handle: Long)

    /** Closes the stream and frees the engine; the handle is dead afterwards. */
    external fun nativeClose(handle: Long)

    private const val LIBRARY_NAME = "sage_audio_output"
}
