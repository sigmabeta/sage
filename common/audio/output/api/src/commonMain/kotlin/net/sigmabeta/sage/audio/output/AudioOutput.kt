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
     * The audio clock: frames played since the output was first started.
     *
     * It is `0` before the first [start], advances only as frames are played, and never moves
     * backwards: [stop] freezes it and a later [start] continues from where it stopped. Frames
     * rendered but not played (for example those flushed by [stop]) do not advance it.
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
     * Never blocks on the caller's thread beyond opening the device. Calling it while started does
     * nothing. A platform that cannot open the stream throws from here; the desktop implementation
     * throws `javax.sound.sampled.LineUnavailableException` when no line is available.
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
