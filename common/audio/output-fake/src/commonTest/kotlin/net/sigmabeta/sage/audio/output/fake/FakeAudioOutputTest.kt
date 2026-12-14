package net.sigmabeta.sage.audio.output.fake

import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import kotlin.test.Test
import kotlin.test.assertEquals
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
