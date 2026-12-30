package net.sigmabeta.sage.audio.output.fake

import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioOutputErrorListener
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import net.sigmabeta.sage.audio.output.AudioStreamOptions

/**
 * A deterministic [AudioOutput] with no clock and no I/O.
 *
 * Nothing runs on its own: a test calls [renderFrames] while the output is playing to pull from the
 * [renderer] and advance [framesPlayed]. That makes a consumer's frame accounting exact and
 * repeatable, with no sleeping until a real device catches up. It holds no queued audio, so [flush]
 * only counts the call, and a test plays a stream failure with [raiseError].
 *
 * [options] shape the stream as a real output's would: the channel count sizes the buffer the
 * renderer fills, and a requested performance or sharing mode is reported as granted, in place of
 * the [performanceMode] and [sharingMode] the fake was built with.
 */
class FakeAudioOutput(
    private val renderer: AudioRenderer,
    override val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    framesPerBurst: Int = DEFAULT_FRAMES_PER_BURST,
    performanceMode: AudioPerformanceMode = AudioPerformanceMode.None,
    sharingMode: AudioSharingMode = AudioSharingMode.Unspecified,
    latencyMillis: Int? = null,
    /** The options the fake was built with, so a test can assert what a consumer asked for. */
    val options: AudioStreamOptions = AudioStreamOptions(),
) : AudioOutput {
    private val openFacts = AudioStreamFacts(
        performanceMode = options.performanceMode ?: performanceMode,
        sharingMode = options.sharingMode?.takeUnless { it == AudioSharingMode.Unspecified } ?: sharingMode,
        framesPerBurst = framesPerBurst,
        latencyMillis = latencyMillis,
        channelCount = options.channelCount,
    )

    /** What the fake was built with, plus the open stream's silence counts, as a real output reports them. */
    override val streamFacts: AudioStreamFacts
        get() = if (started) {
            openFacts.copy(shortfallFrames = shortfallFrames, underrunFrames = underrunFrames)
        } else {
            openFacts
        }

    override var framesPlayed: Long = 0L
        private set

    /** Whether the output is between [start] and [stop], paused or not. */
    val isStarted: Boolean
        get() = started

    /** Whether the output is paused; pumping does nothing while it is. */
    val isPaused: Boolean
        get() = paused

    /** How many times [flush] took effect (while started). */
    var flushCount: Int = 0
        private set

    /** The error [raiseError] reported since the last [start], or `null`; pumping stops while set. */
    var failure: AudioOutputError? = null
        private set

    private val isPlaying: Boolean
        get() = started && !paused && failure == null

    private var started = false
    private var paused = false
    private var shortfallFrames = 0L
    private var underrunFrames = 0L
    private var errorListener: AudioOutputErrorListener? = null

    /**
     * Pulls [frames] frames from the renderer once and advances [framesPlayed] by [frames], the
     * whole window, as a real output does: a short render is padded with silence that still plays,
     * so the renderer's return value never shrinks the clock.
     *
     * The frames a short render missed count in [AudioStreamFacts.shortfallFrames] at once: the fake
     * neither primes nor settles, so every pump is steady playback.
     *
     * Does nothing unless the output is playing (started, not paused, not failed), so a test can
     * stop or pause it and assert the clock froze. The renderer receives a fresh array of exactly
     * `frames * channelCount` entries, and an exception it throws reaches the caller with the clock
     * unchanged.
     */
    fun renderFrames(frames: Int) {
        if (!isPlaying || frames <= 0) return
        val written = renderer.render(FloatArray(frames * openFacts.channelCount), frames).coerceIn(0, frames)
        shortfallFrames += frames - written
        framesPlayed += frames
    }

    /**
     * Plays a stream failure: while started, the output stops pulling (as a real output winds its
     * stream down) and the listener hears [error] on the calling thread. [stop] and [start] recover.
     * Does nothing while stopped.
     */
    fun raiseError(error: AudioOutputError) {
        if (!started || failure != null) return
        failure = error
        errorListener?.onError(error)
    }

    /**
     * Plays an underrun, as when the renderer is late: [frames] frames of silence the renderer is never
     * asked for, which advance [framesPlayed] and count in [AudioStreamFacts.underrunFrames]. Does
     * nothing unless the output is playing.
     */
    fun underrun(frames: Int) {
        if (!isPlaying || frames <= 0) return
        underrunFrames += frames
        framesPlayed += frames
    }

    override fun start() {
        if (started) return
        started = true
        paused = false
        failure = null
        shortfallFrames = 0L
        underrunFrames = 0L
    }

    override fun stop() {
        started = false
        paused = false
    }

    override fun pause() {
        if (started) paused = true
    }

    override fun resume() {
        paused = false
    }

    override fun flush() {
        if (started) flushCount++
    }

    override fun setErrorListener(listener: AudioOutputErrorListener?) {
        errorListener = listener
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE = 44_100
        const val DEFAULT_FRAMES_PER_BURST = 128
    }
}
