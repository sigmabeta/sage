package net.sigmabeta.sage.audio.output

/**
 * What an [AudioOutput]'s stream is doing, without exposing a platform type.
 */
data class AudioStreamFacts(
    /** How much the platform tunes the stream for latency, if at all. */
    val performanceMode: AudioPerformanceMode,
    /** Whether other streams may share the device. */
    val sharingMode: AudioSharingMode,
    /** Frames the output consumes per render call; [AudioRenderer.render] is asked for this many. */
    val framesPerBurst: Int,
    /**
     * Output latency the platform reports, in milliseconds, or `null` when it reports none or the
     * stream is not open yet.
     */
    val latencyMillis: Int?,
)
