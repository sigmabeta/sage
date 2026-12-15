package net.sigmabeta.sage.audio.output

/**
 * How an [AudioOutput] opens its stream, fixed when the output is built.
 *
 * Every field defaults to what the outputs did before these options existed: one channel (mono), the
 * output's own performance and sharing modes, its own line buffer, media usage with music content,
 * and sample-rate conversion allowed. A target applies the fields it has a platform knob for and
 * ignores the rest; each implementation's README lists which it honours. [AudioOutput.streamFacts]
 * reports what the platform granted, which may differ from what was asked.
 */
data class AudioStreamOptions(
    /**
     * Samples per frame, interleaved: `1` is mono and `2` is stereo (left, right). The
     * [AudioRenderer] then fills `frames * channelCount` samples per call. Between `1` and
     * [MAX_CHANNELS].
     */
    val channelCount: Int = MONO,
    /** The performance mode to ask for, or `null` for the output's default. */
    val performanceMode: AudioPerformanceMode? = null,
    /**
     * The sharing mode to ask for, or `null` for the output's default. [AudioSharingMode.Unspecified]
     * also leaves the default.
     */
    val sharingMode: AudioSharingMode? = null,
    /**
     * The size of the platform line's buffer in frames, or `null` for the output's default. A
     * bigger buffer survives longer stalls at the cost of latency. Desktop only; must be positive.
     */
    val lineBufferFrames: Int? = null,
    /** What the audio is for, which the platform uses for routing, focus and volume. */
    val usage: AudioUsage = AudioUsage.Media,
    /** What kind of audio it is, which the platform may use to tune processing. */
    val contentType: AudioContentType = AudioContentType.Music,
    /**
     * Whether the output may resample when the device runs at another rate than
     * [AudioOutput.sampleRate]. Turning it off leaves any conversion to the platform, which may
     * resample on a slower path or refuse the rate; it suits a caller that already renders at the
     * device's own rate.
     */
    val sampleRateConversion: Boolean = true,
) {
    init {
        require(channelCount in MONO..MAX_CHANNELS) { "channelCount must be in $MONO..$MAX_CHANNELS: $channelCount" }
        require(lineBufferFrames == null || lineBufferFrames > 0) {
            "lineBufferFrames must be positive: $lineBufferFrames"
        }
    }

    companion object {
        const val MONO = 1
        const val STEREO = 2

        /** The most interleaved channels an output accepts. */
        const val MAX_CHANNELS = 8
    }
}
