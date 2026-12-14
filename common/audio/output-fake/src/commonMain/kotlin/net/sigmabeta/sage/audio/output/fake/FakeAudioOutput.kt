package net.sigmabeta.sage.audio.output.fake

import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts

/**
 * A deterministic [AudioOutput] with no clock and no I/O.
 *
 * Nothing runs on its own: a test calls [renderFrames] while the output is started to pull from the
 * [renderer] and advance [framesPlayed]. That makes a consumer's frame accounting exact and
 * repeatable, with no sleeping until a real device catches up.
 */
class FakeAudioOutput(
    private val renderer: AudioRenderer,
    override val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    framesPerBurst: Int = DEFAULT_FRAMES_PER_BURST,
    performanceMode: AudioPerformanceMode = AudioPerformanceMode.None,
    sharingMode: AudioSharingMode = AudioSharingMode.Unspecified,
    latencyMillis: Int? = null,
) : AudioOutput {
    override val streamFacts = AudioStreamFacts(
        performanceMode = performanceMode,
        sharingMode = sharingMode,
        framesPerBurst = framesPerBurst,
        latencyMillis = latencyMillis,
    )

    override var framesPlayed: Long = 0L
        private set

    /** Whether the output is between [start] and [stop]; pumping only does anything while it is. */
    val isStarted: Boolean
        get() = started

    private var started = false

    /**
     * Pulls [frames] frames from the renderer once and advances [framesPlayed] by [frames], the
     * whole window, as a real output does: a short render is padded with silence that still plays,
     * so the renderer's return value never shrinks the clock.
     *
     * Does nothing while the output is not started, so a test can stop it and assert the clock
     * froze. The renderer receives a fresh array of exactly [frames] entries, and an exception it
     * throws reaches the caller with the clock unchanged.
     */
    fun renderFrames(frames: Int) {
        if (!started || frames <= 0) return
        renderer.render(FloatArray(frames), frames)
        framesPlayed += frames
    }

    override fun start() {
        started = true
    }

    override fun stop() {
        started = false
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE = 44_100
        const val DEFAULT_FRAMES_PER_BURST = 128
    }
}
