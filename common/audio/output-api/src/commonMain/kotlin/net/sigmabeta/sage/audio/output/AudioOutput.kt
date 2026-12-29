package net.sigmabeta.sage.audio.output

/**
 * An audio sink that pulls interleaved frames from an [AudioRenderer] while it is started.
 *
 * The output owns playback: [start] hands rendering to the output's own thread and [stop] releases
 * the device. Callers read [framesPlayed] as an audio clock and size their buffers from
 * [streamFacts]. The interface is platform-free, so an app binds it to the implementation its
 * target provides. How the stream opens (channel count, modes, usage) is fixed when the output is
 * built, from [AudioStreamOptions]; the defaults are a mono stream with the output's own modes.
 *
 * The output is in one of three states: stopped (before [start] and after [stop]), playing, or
 * paused (after [pause], until [resume] or [stop]). Paused counts as started.
 */
interface AudioOutput {
    /** Frames per second the output consumes; the renderer produces frames at this rate. */
    val sampleRate: Int

    /**
     * The audio clock: frames the stream has consumed (played) since the output was first started.
     *
     * It counts whole render windows, including the silence an output pads after a short
     * [AudioRenderer.render] and the silence a platform plays on an underrun, because the device
     * played those frames too. On a real output it comes from the platform's own playback position.
     * It is `0` before the first [start], advances only as frames are played, and never moves
     * backwards: [stop] and [pause] freeze it, and a later [start] or [resume] continues from where
     * it stopped. Frames rendered but not played (for example those discarded by [stop] or [flush])
     * do not advance it.
     *
     * The value is what the stream has consumed, which runs ahead of what is audible by the output
     * latency; subtracting [AudioStreamFacts.latencyMillis] (as frames) approximates what the
     * listener hears now.
     */
    val framesPlayed: Long

    /**
     * Facts about the live stream, for buffer sizing and diagnostics.
     *
     * The channel count, performance mode, sharing mode and burst size are fixed when the output is
     * built, or, on a platform that negotiates them, become what it granted once [start] has opened
     * the stream. [AudioStreamFacts.latencyMillis] may be `null` until [start] has opened the
     * platform stream.
     *
     * [AudioStreamFacts.shortfallFrames] and [AudioStreamFacts.underrunFrames] change during playback, so read
     * this again for current values. They belong to the open stream and reset on [stop].
     */
    val streamFacts: AudioStreamFacts

    /**
     * Opens the platform stream and starts pulling from the renderer on the output's own thread.
     *
     * Never blocks on the caller's thread beyond opening the device and, bounded, waiting for an
     * earlier render thread to finish. Calling it while started (playing or paused) does nothing.
     *
     * @throws IllegalStateException when the stream cannot open or start, with the platform's
     *   exception as the cause, or when an earlier render thread is still running, so the
     *   [AudioRenderer] is never called from two threads at once. [stop] is safe to call afterwards.
     */
    fun start()

    /**
     * Stops rendering, discards buffered audio and releases the device.
     *
     * Safe to call when not started and safe to call repeatedly; it also ends a pause. [framesPlayed]
     * keeps the value it reached.
     */
    fun stop()

    /**
     * Pauses playback and keeps the audio already rendered, so [resume] carries on without a gap.
     *
     * The renderer is not called and [framesPlayed] stays frozen while paused; the device stays open.
     * Does nothing unless the output is playing. Returns once the platform has paused, or after a
     * short bounded wait if the render thread is busy, in which case the pause applies as soon as it
     * is free.
     */
    fun pause()

    /**
     * Resumes a paused output from the audio it kept. Does nothing unless the output is paused.
     * Returns once playback has restarted, or after the same bounded wait as [pause].
     */
    fun resume()

    /**
     * Discards audio rendered but not yet played, so the next audio heard is freshly rendered: for a
     * seek, or before resuming after a pause. Works while playing or paused and leaves that state as
     * it was; does nothing while stopped. Discarded frames never count in [framesPlayed]. A platform
     * may still play the few milliseconds already handed to the device; each implementation's README
     * says how much.
     */
    fun flush()

    /**
     * Sets the listener told when the stream fails on its own after [start] has returned (a device
     * disconnect, a platform error or a renderer exception), or clears it with `null`. Takes effect
     * for errors that happen after the call. See [AudioOutputErrorListener] for the thread it runs on.
     */
    fun setErrorListener(listener: AudioOutputErrorListener?)
}
