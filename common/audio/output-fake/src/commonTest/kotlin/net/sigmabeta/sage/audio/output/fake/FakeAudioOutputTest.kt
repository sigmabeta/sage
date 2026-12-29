package net.sigmabeta.sage.audio.output.fake

import net.sigmabeta.sage.audio.output.AudioContentType
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import net.sigmabeta.sage.audio.output.AudioUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeAudioOutputTest {
    @Test
    fun `frames played is zero before start`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        assertEquals(0L, output.framesPlayed)
        assertTrue(renderer.calls.isEmpty(), "a stopped output must not pull from the renderer")
    }

    @Test
    fun `pumping 128 frames after start advances frames played by 128`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(128)

        assertEquals(128L, output.framesPlayed)
    }

    @Test
    fun `the renderer receives each pumped frame count and fills the buffer`() {
        val renderer = RecordingRenderer(amplitude = 0.25f)
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(128)

        assertEquals(listOf(128), renderer.calls)
        assertEquals(128, renderer.lastBuffer.size)
        assertEquals(List(128) { 0.25f }, renderer.lastBuffer)
    }

    @Test
    fun `pumping after stop leaves frames played unchanged and pulls nothing`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(64)
        output.stop()
        output.renderFrames(64)

        assertEquals(64L, output.framesPlayed)
        assertEquals(listOf(64), renderer.calls)
    }

    @Test
    fun `repeated pumps advance exactly`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(128)
        output.renderFrames(128)
        output.renderFrames(128)

        assertEquals(384L, output.framesPlayed)
        assertEquals(listOf(128, 128, 128), renderer.calls)
    }

    @Test
    fun `a restarted output pumps and advances again`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(32)
        output.stop()
        output.start()
        output.renderFrames(32)

        assertEquals(64L, output.framesPlayed)
        assertEquals(listOf(32, 32), renderer.calls)
    }

    @Test
    fun `a short render advances by the whole window`() {
        val renderer = RecordingRenderer(shortFrames = 10)
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(32)

        assertEquals(32L, output.framesPlayed)
    }

    @Test
    fun `the renderer's return value never shrinks the clock`() {
        val output = FakeAudioOutput(renderer = { _, _ -> -5 })

        output.start()
        output.renderFrames(16)
        output.renderFrames(16)

        assertEquals(32L, output.framesPlayed)
    }

    @Test
    fun `the reported stream facts are the ones it was built with`() {
        val output = FakeAudioOutput(
            renderer = RecordingRenderer(),
            sampleRate = 48_000,
            framesPerBurst = 256,
            performanceMode = AudioPerformanceMode.LowLatency,
            sharingMode = AudioSharingMode.Exclusive,
            latencyMillis = 12,
        )

        assertEquals(48_000, output.sampleRate)
        assertEquals(AudioPerformanceMode.LowLatency, output.streamFacts.performanceMode)
        assertEquals(AudioSharingMode.Exclusive, output.streamFacts.sharingMode)
        assertEquals(256, output.streamFacts.framesPerBurst)
        assertEquals(12, output.streamFacts.latencyMillis)
    }

    @Test
    fun `facts default to a plain shared stream`() {
        val output = FakeAudioOutput(RecordingRenderer())

        assertEquals(AudioPerformanceMode.None, output.streamFacts.performanceMode)
        assertEquals(AudioSharingMode.Unspecified, output.streamFacts.sharingMode)
        assertEquals(128, output.streamFacts.framesPerBurst)
        assertEquals(null, output.streamFacts.latencyMillis)
        assertEquals(1, output.streamFacts.channelCount)
        assertEquals(AudioStreamOptions(), output.options)
    }

    @Test
    fun `a mono output hands the renderer one sample per frame`() {
        var bufferSize = -1
        val output = FakeAudioOutput(renderer = { buffer, frames ->
            bufferSize = buffer.size
            frames
        })

        output.start()
        output.renderFrames(64)

        assertEquals(64, bufferSize)
    }

    @Test
    fun `a stereo output hands the renderer interleaved frames and counts frames, not samples`() {
        var received: List<Float> = emptyList()
        val output = FakeAudioOutput(
            renderer = { buffer, frames ->
                for (frame in 0 until frames) {
                    buffer[frame * 2] = frame + LEFT
                    buffer[frame * 2 + 1] = frame + RIGHT
                }
                received = buffer.toList()
                frames
            },
            options = AudioStreamOptions(channelCount = AudioStreamOptions.STEREO),
        )

        output.start()
        output.renderFrames(3)

        assertEquals(2, output.streamFacts.channelCount)
        assertEquals(listOf(0.25f, 0.75f, 1.25f, 1.75f, 2.25f, 2.75f), received)
        assertEquals(3L, output.framesPlayed)
    }

    @Test
    fun `requested modes are reported as granted`() {
        val output = FakeAudioOutput(
            renderer = RecordingRenderer(),
            options = AudioStreamOptions(
                performanceMode = AudioPerformanceMode.LowLatency,
                sharingMode = AudioSharingMode.Shared,
                lineBufferFrames = 2048,
                usage = AudioUsage.Game,
                contentType = AudioContentType.Sonification,
                sampleRateConversion = false,
            ),
        )

        assertEquals(AudioPerformanceMode.LowLatency, output.streamFacts.performanceMode)
        assertEquals(AudioSharingMode.Shared, output.streamFacts.sharingMode)
        assertEquals(2048, output.options.lineBufferFrames)
        assertEquals(AudioUsage.Game, output.options.usage)
        assertEquals(AudioContentType.Sonification, output.options.contentType)
        assertFalse(output.options.sampleRateConversion)
    }

    @Test
    fun `an unspecified sharing request keeps the built-in fact`() {
        val output = FakeAudioOutput(
            renderer = RecordingRenderer(),
            sharingMode = AudioSharingMode.Exclusive,
            options = AudioStreamOptions(sharingMode = AudioSharingMode.Unspecified),
        )

        assertEquals(AudioSharingMode.Exclusive, output.streamFacts.sharingMode)
    }

    @Test
    fun `pause freezes the clock and pulls nothing until resume`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(32)
        output.pause()
        output.renderFrames(32)

        assertTrue(output.isPaused)
        assertTrue(output.isStarted, "a paused output is still started")
        assertEquals(32L, output.framesPlayed)
        assertEquals(listOf(32), renderer.calls)

        output.resume()
        output.renderFrames(32)

        assertFalse(output.isPaused)
        assertEquals(64L, output.framesPlayed)
        assertEquals(listOf(32, 32), renderer.calls)
    }

    @Test
    fun `pause and resume do nothing while stopped`() {
        val output = FakeAudioOutput(RecordingRenderer())

        output.pause()
        assertFalse(output.isPaused)

        output.start()
        output.pause()
        output.stop()
        assertFalse(output.isPaused, "stop ends a pause")

        output.start()
        output.renderFrames(16)
        assertEquals(16L, output.framesPlayed, "a start after a paused stop plays")
    }

    @Test
    fun `start while paused stays paused`() {
        val output = FakeAudioOutput(RecordingRenderer())

        output.start()
        output.pause()
        output.start()

        assertTrue(output.isPaused)
    }

    @Test
    fun `flush counts only while started and keeps the playing or paused state`() {
        val output = FakeAudioOutput(RecordingRenderer())

        output.flush()
        assertEquals(0, output.flushCount)

        output.start()
        output.renderFrames(16)
        output.flush()
        output.pause()
        output.flush()

        assertEquals(2, output.flushCount)
        assertTrue(output.isPaused)
        assertEquals(16L, output.framesPlayed, "flushing never advances the clock")
    }

    @Test
    fun `a raised error reaches the listener once and stops pumping until restart`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)
        val heard = mutableListOf<AudioOutputError>()
        output.setErrorListener { heard += it }
        val disconnect = AudioOutputError(AudioOutputError.Kind.Disconnected, "unplugged")

        output.start()
        output.renderFrames(16)
        output.raiseError(disconnect)
        output.raiseError(AudioOutputError(AudioOutputError.Kind.StreamFailed, "again"))
        output.renderFrames(16)

        assertEquals(listOf(disconnect), heard)
        assertEquals(disconnect, output.failure)
        assertEquals(16L, output.framesPlayed)

        output.stop()
        output.start()
        output.renderFrames(16)
        assertNull(output.failure)
        assertEquals(32L, output.framesPlayed)
    }

    @Test
    fun `no error is raised while stopped or after the listener is cleared`() {
        val heard = mutableListOf<AudioOutputError>()
        val output = FakeAudioOutput(RecordingRenderer())
        output.setErrorListener { heard += it }

        output.raiseError(AudioOutputError(AudioOutputError.Kind.StreamFailed, "stopped"))
        output.start()
        output.setErrorListener(null)
        output.raiseError(AudioOutputError(AudioOutputError.Kind.StreamFailed, "cleared"))

        assertTrue(heard.isEmpty())
    }

    @Test
    fun `the listener may restart the output from inside the callback`() {
        val output = FakeAudioOutput(RecordingRenderer())
        output.setErrorListener {
            output.stop()
            output.start()
        }

        output.start()
        output.raiseError(AudioOutputError(AudioOutputError.Kind.Disconnected, "unplugged"))
        output.renderFrames(8)

        assertTrue(output.isStarted)
        assertEquals(8L, output.framesPlayed)
    }

    @Test
    fun `a short render counts the frames it missed and a full one counts none`() {
        val renderer = RecordingRenderer(shortFrames = 10)
        val output = FakeAudioOutput(renderer)

        output.start()
        output.renderFrames(32)
        assertEquals(22L, output.streamFacts.shortfallFrames)

        output.renderFrames(10)
        assertEquals(22L, output.streamFacts.shortfallFrames)
        assertEquals(0L, output.streamFacts.underrunFrames)
    }

    @Test
    fun `a return value outside the window is clamped before it is counted`() {
        var answer = -5
        val output = FakeAudioOutput(renderer = { _, _ -> answer })

        output.start()
        output.renderFrames(16)
        answer = 99
        output.renderFrames(16)

        assertEquals(16L, output.streamFacts.shortfallFrames)
    }

    @Test
    fun `an underrun plays silence without asking the renderer`() {
        val renderer = RecordingRenderer()
        val output = FakeAudioOutput(renderer)

        output.underrun(8)
        output.start()
        output.underrun(16)
        output.pause()
        output.underrun(32)

        assertEquals(16L, output.streamFacts.underrunFrames)
        assertEquals(0L, output.streamFacts.shortfallFrames)
        assertEquals(16L, output.framesPlayed, "the device played that silence")
        assertTrue(renderer.calls.isEmpty())
    }

    @Test
    fun `the silence counts belong to the open stream`() {
        val output = FakeAudioOutput(RecordingRenderer(shortFrames = 0))
        assertEquals(0L, output.streamFacts.shortfallFrames)
        assertNull(output.streamFacts.underrunFrames)

        output.start()
        output.renderFrames(16)
        output.underrun(4)
        output.stop()
        assertEquals(0L, output.streamFacts.shortfallFrames)
        assertNull(output.streamFacts.underrunFrames)

        output.start()
        assertEquals(0L, output.streamFacts.shortfallFrames)
        assertEquals(0L, output.streamFacts.underrunFrames)
    }

    private companion object {
        const val LEFT = 0.25f
        const val RIGHT = 0.75f
    }
}

/** Fills every frame with [amplitude] and records what it was asked for. */
private class RecordingRenderer(
    private val amplitude: Float = 0.5f,
    private val shortFrames: Int? = null,
) : AudioRenderer {
    val calls = mutableListOf<Int>()
    var lastBuffer: List<Float> = emptyList()

    override fun render(buffer: FloatArray, frames: Int): Int {
        calls += frames
        val written = shortFrames ?: frames
        for (index in 0 until written) {
            buffer[index] = amplitude
        }
        lastBuffer = buffer.take(frames)
        return written
    }
}
