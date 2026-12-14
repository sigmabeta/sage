package net.sigmabeta.sage.audio.output

/**
 * A mono audio sink that pulls from an [AudioRenderer] while it is started.
 *
 * The output owns playback: [start] hands rendering to the output's own thread and [stop] releases
 * the device. Callers read [framesPlayed] as an audio clock and size their buffers from
 * [streamFacts]. The interface is platform-free, so an app binds it to the implementation its
 * target provides.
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
     * backwards: [stop] freezes it and a later [start] continues from where it stopped. Frames
     * rendered but not played (for example those flushed by [stop]) do not advance it.
     *
     * The value is what the stream has consumed, which runs ahead of what is audible by the output
     * latency; subtracting [AudioStreamFacts.latencyMillis] (as frames) approximates what the
     * listener hears now.
     */
    val framesPlayed: Long

    /**
     * Facts about the live stream, for buffer sizing and diagnostics.
     *
     * The performance mode, sharing mode and burst size are fixed when the output is built, or, on a
     * platform that negotiates them, become what it granted once [start] has opened the stream.
     * [AudioStreamFacts.latencyMillis] may be `null` until [start] has opened the platform stream.
     */
    val streamFacts: AudioStreamFacts

    /**
     * Opens the platform stream and starts pulling from the renderer on the output's own thread.
     *
     * Never blocks on the caller's thread beyond opening the device and, bounded, waiting for an
     * earlier render thread to finish. Calling it while started does nothing.
     *
     * @throws IllegalStateException when the stream cannot open or start, with the platform's
     *   exception as the cause, or when an earlier render thread is still running, so the
     *   [AudioRenderer] is never called from two threads at once. [stop] is safe to call afterwards.
     */
    fun start()

    /**
     * Stops rendering, discards buffered audio and releases the device.
     *
     * Safe to call when not started and safe to call repeatedly. [framesPlayed] keeps the value it
     * reached.
     */
    fun stop()
}
