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
    /**
     * Frames of silence the output added because [AudioRenderer.render] returned fewer frames than it
     * was asked for while the stream was playing steadily. A count that keeps growing means the
     * source can't keep up, or the output asks for more at once than it holds: the audio is slowed
     * and broken up, though the platform sees full buffers and reports nothing.
     *
     * It belongs to the open stream: it only grows until [AudioOutput.stop], and it is `0` while no
     * stream is open, so a reopened stream counts from `0`. The short renders that are normal just
     * after a start, a resume or a flush are left out. A source that has ended and returns short is
     * counted, since the output cannot tell the two apart; see [AudioRenderer].
     */
    val shortfallFrames: Long = 0L,
    /**
     * Frames of silence the stream played because [AudioRenderer.render] was late: nothing rendered
     * was left when the device asked. Counted apart from [shortfallFrames] (no frame is in both), over
     * the same span, without the gaps a pause or a flush makes. `null` when no stream is open or the
     * output cannot tell.
     */
    val underrunFrames: Long? = null,
)
