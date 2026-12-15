package net.sigmabeta.sage.audio.output

/**
 * What an [AudioOutput]'s stream is doing, without exposing a platform type.
 */
data class AudioStreamFacts(
    /** How much the platform tunes the stream for latency, if at all. */
    val performanceMode: AudioPerformanceMode,
    /** Whether other streams may share the device. */
    val sharingMode: AudioSharingMode,
    /**
     * The largest render window: [AudioRenderer.render] is asked for at most this many frames per
     * call, and may be asked for fewer (for example while an output primes its buffer).
     */
    val framesPerBurst: Int,
    /**
     * Output latency the platform reports, in milliseconds, or `null` when it reports none or the
     * stream is not open yet.
     */
    val latencyMillis: Int?,
    /**
     * Interleaved samples per frame the renderer fills: `1` for mono, `2` for stereo. Comes from
     * [AudioStreamOptions.channelCount].
     */
    val channelCount: Int = AudioStreamOptions.MONO,
)
