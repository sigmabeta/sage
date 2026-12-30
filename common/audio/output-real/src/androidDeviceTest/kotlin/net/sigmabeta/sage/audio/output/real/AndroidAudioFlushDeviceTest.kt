package net.sigmabeta.sage.audio.output.real

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks that a flush costs the renderer only what the flush itself drops: every frame it is asked for
 * afterwards reaches the ring, and it is asked for them no faster than the stream plays them.
 *
 * The streams are stereo, which halves the frames the ring holds, so a device with bursts of over 1 024
 * frames has no room for a second full target beside one that was just discarded.
 */
@RunWith(AndroidJUnit4::class)
class AndroidAudioFlushDeviceTest {
    /** The stream never starts, so no callback ever moves the ring's reader past what was discarded. */
    @Test
    fun aFlushedRingTakesAFullLoadAgainWithoutACallback() {
        NativeAudio.loadNativeLib()
        val handle = NativeAudio.nativeOpen(SAMPLE_RATE, STEREO_CONFIG)
        try {
            val capacity = NativeAudio.nativeRingCapacity(handle)
            val frames = FloatArray(capacity * AudioStreamOptions.STEREO)
            val written = (0 until RING_FLUSHES).map {
                val fitted = NativeAudio.nativeWrite(handle, frames, capacity)
                assertEquals(0, NativeAudio.nativeWrite(handle, frames, 1), "a full ring takes nothing more")
                NativeAudio.nativeFlush(handle)
                assertEquals(0, NativeAudio.nativeQueuedFrames(handle))
                fitted
            }
            assertEquals(List(RING_FLUSHES) { capacity }, written)
        } finally {
            NativeAudio.nativeClose(handle)
        }
    }

    @Test
    fun aFlushWhilePlayingLosesNothingRenderedAfterIt() = assertNothingLost(LOW_LATENCY, 1, ::flushPlaying)

    @Test
    fun aFlushWhilePlayingLosesNothingWithoutLatencyTuning() = assertNothingLost(UNTUNED, 1, ::flushPlaying)

    @Test
    fun aFlushWhilePausedLosesNothingRenderedAfterIt() = assertNothingLost(LOW_LATENCY, 1, ::flushPaused)

    @Test
    fun aFlushWhilePausedLosesNothingWithoutLatencyTuning() = assertNothingLost(UNTUNED, 1, ::flushPaused)

    @Test
    fun quickFlushesLoseNothingRenderedAfterThem() = assertNothingLost(LOW_LATENCY, QUICK_FLUSHES, ::flushQuickly)

    @Test
    fun quickFlushesLoseNothingWithoutLatencyTuning() = assertNothingLost(UNTUNED, QUICK_FLUSHES, ::flushQuickly)

    private fun flushPlaying(output: AndroidAudioOutput) = output.flush()

    private fun flushPaused(output: AndroidAudioOutput) {
        output.pause()
        output.flush()
        output.resume()
    }

    private fun flushQuickly(output: AndroidAudioOutput) = repeat(QUICK_FLUSHES) { output.flush() }

    /** Plays, runs [flush] and plays on, [ROUNDS] times, and accounts for every frame rendered. */
    private fun assertNothingLost(
        options: AudioStreamOptions,
        flushesPerRound: Int,
        flush: (AndroidAudioOutput) -> Unit,
    ) {
        val renderer = CountingRenderer()
        val output = AndroidAudioOutput(SAMPLE_RATE, options, renderer)
        try {
            output.start()
            SystemClock.sleep(PLAY_MILLIS)
            val renderedBefore = renderer.frames
            val playedBefore = output.framesPlayed
            val flushMillis = (0 until ROUNDS).map { round ->
                val before = SystemClock.elapsedRealtime()
                flush(output)
                val took = SystemClock.elapsedRealtime() - before
                // A little longer each time, so the flushes meet the stream at different points of a burst.
                SystemClock.sleep(PLAY_MILLIS + round)
                took
            }
            // Read before the renderer's count, which only makes the check below stricter.
            val played = output.framesPlayed - playedBefore
            val rendered = renderer.frames - renderedBefore
            val facts = output.streamFacts
            val lost = output.framesNotQueued
            val summary = "$flushesPerRound a round: burst=${facts.framesPerBurst} rendered=$rendered " +
                "played=$played lost=$lost shortfall=${facts.shortfallFrames} underrun=${facts.underrunFrames} " +
                "flushes took $flushMillis ms"
            Log.i(LOG_TAG, summary)

            assertEquals(0L, lost, "the ring had no room for frames already rendered: $summary")
            // Each flush drops at most what the ring is kept filled to, and one more may be queued now.
            val headroom = maxOf(facts.framesPerBurst * HEADROOM_BURSTS, HEADROOM_FRAMES)
            val dropped = headroom.toLong() * (ROUNDS * flushesPerRound + 1)
            assertTrue(rendered <= played + dropped, "the renderer ran ahead of the stream: $summary")
            assertTrue(rendered >= played - headroom, "the stream played on without the renderer: $summary")
            assertEquals(0L, facts.shortfallFrames, summary)
            assertTrue((facts.underrunFrames ?: 0L) <= NEAR_ZERO_FRAMES, "a flush counted as an underrun: $summary")
        } finally {
            output.stop()
        }
    }

    /** A very quiet signal that counts up frame by frame. Called only on the output's render thread. */
    private class CountingRenderer : AudioRenderer {
        @Volatile
        var frames = 0L
            private set

        override fun render(buffer: FloatArray, frames: Int): Int {
            for (frame in 0 until frames) {
                val sample = (this.frames + frame) % RAMP_FRAMES * AMPLITUDE / RAMP_FRAMES
                for (channel in 0 until AudioStreamOptions.STEREO) {
                    buffer[frame * AudioStreamOptions.STEREO + channel] = sample
                }
            }
            this.frames += frames
            return frames
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val PLAY_MILLIS = 300L
        const val ROUNDS = 10
        const val QUICK_FLUSHES = 12
        const val RING_FLUSHES = 5
        const val RAMP_FRAMES = 200L
        const val AMPLITUDE = 0.02f

        /** What the output keeps queued: four bursts, or 10 ms if that is more. */
        const val HEADROOM_BURSTS = 4
        const val HEADROOM_FRAMES = SAMPLE_RATE / 100

        /** 10 ms over the whole test: room for one scheduling hiccup, not for a gap at every flush. */
        const val NEAR_ZERO_FRAMES = SAMPLE_RATE / 100
        const val LOG_TAG = "SageAudioOutput"

        val LOW_LATENCY = AudioStreamOptions(channelCount = AudioStreamOptions.STEREO)

        /** Goes through Android's mixer, whose bursts are the large ones: 1 922 frames on some phones. */
        val UNTUNED = LOW_LATENCY.copy(performanceMode = AudioPerformanceMode.None)

        /** Stereo, low latency, exclusive, media, music, resampling on: `nativeOpen`'s config. */
        val STEREO_CONFIG = intArrayOf(AudioStreamOptions.STEREO, 0, 0, 1, 2, 1)
    }
}
