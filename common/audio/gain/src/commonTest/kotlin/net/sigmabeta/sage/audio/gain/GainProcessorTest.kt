package net.sigmabeta.sage.audio.gain

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GainProcessorTest {
    @Test
    fun `an empty registry targets unity gain`() {
        assertEquals(1.0, GainProcessor().targetGain)
    }

    @Test
    fun `one stage sets the target gain to its scale`() {
        val processor = GainProcessor()

        processor.setStage("master", 0.5)

        assertEquals(0.5, processor.targetGain)
    }

    @Test
    fun `the target gain is the product of every stage`() {
        val processor = GainProcessor()

        processor.setStage("master", 0.5)
        processor.setStage("duck", 0.5)

        assertEquals(0.25, processor.targetGain)
    }

    @Test
    fun `clearing one stage leaves the others in place`() {
        val processor = GainProcessor()
        processor.setStage("master", 0.5)
        processor.setStage("duck", 0.5)

        processor.clearStage("duck")

        assertEquals(0.5, processor.targetGain)
    }

    @Test
    fun `each stage is clamped between zero and the maximum gain`() {
        val processor = GainProcessor()

        processor.setStage("negative", -3.0)
        assertEquals(0.0, processor.targetGain)

        processor.setStage("negative", 1.0)
        processor.setStage("over", GainProcessor.DEFAULT_MAX_GAIN + 100.0)
        assertEquals(GainProcessor.DEFAULT_MAX_GAIN, processor.targetGain)
    }

    @Test
    fun `a fresh processor starts at unity applied gain`() {
        val processor = GainProcessor()

        assertEquals(1.0, GainProcessor.STARTING_GAIN)
        assertEquals(GainProcessor.STARTING_GAIN, processor.appliedGain)
    }

    @Test
    fun `the applied gain falls by at most one ramp step per frame`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)

        processor.process(FloatArray(2))

        assertEquals(0.5, processor.appliedGain)
    }

    @Test
    fun `the applied gain rises by at most one ramp step per frame`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("boost", 2.0)

        processor.process(FloatArray(2))

        assertEquals(1.5, processor.appliedGain)
    }

    @Test
    fun `the applied gain stops at the target instead of overshooting`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("master", 0.5)

        processor.process(FloatArray(5))

        assertEquals(0.5, processor.appliedGain)
    }

    @Test
    fun `a second process call continues the ramp where the first stopped`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)

        processor.process(FloatArray(2))
        processor.process(FloatArray(1))

        assertEquals(0.25, processor.appliedGain)
    }

    @Test
    fun `the default ramp step reaches full scale in ten milliseconds at 48 kHz`() {
        assertEquals(1.0 / (0.010 * 48_000.0), GainProcessor.DEFAULT_RAMP_STEP)
    }

    @Test
    fun `process scales only the frames in the requested range`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("master", 0.5)
        processor.process(FloatArray(1))
        val buffer = FloatArray(5) { 1f }

        processor.process(buffer, offset = 1, count = 3)

        assertContentEquals(floatArrayOf(1f, 0.5f, 0.5f, 0.5f, 1f), buffer)
    }

    @Test
    fun `a boosted buffer latches at unity instead of wrapping`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("boost", 2.0)
        processor.process(FloatArray(1))
        val buffer = floatArrayOf(-1f, -0.4f, 0.4f, 1f)

        processor.process(buffer)

        assertContentEquals(floatArrayOf(-1f, -0.8f, 0.8f, 1f), buffer)
    }

    @Test
    fun `a unity full buffer is left untouched even outside the clamp range`() {
        val processor = GainProcessor()
        val buffer = floatArrayOf(-1.5f, 0f, 1.5f)
        val expected = buffer.copyOf()

        processor.process(buffer)

        assertContentEquals(expected, buffer)
    }

    @Test
    fun `a sub-range process still clamps outside the clamp range`() {
        val processor = GainProcessor()
        val buffer = floatArrayOf(-1.5f, 1.5f)

        processor.process(buffer, offset = 0, count = 1)

        assertEquals(-1f, buffer[0])
        assertEquals(1.5f, buffer[1])
    }

    @Test
    fun `a stage change mid-ramp keeps every frame within one step`() {
        val processor = GainProcessor(rampStep = 0.1)
        processor.setStage("master", 0.25)
        processor.process(FloatArray(2))

        processor.setStage("master", 2.0)
        var previous = processor.appliedGain
        repeat(20) {
            processor.process(FloatArray(1))
            val delta = processor.appliedGain - previous
            assertTrue(delta >= 0.0 && delta <= 0.1 + 1e-9, "delta $delta left the bound")
            previous = processor.appliedGain
        }
    }

    @Test
    fun `asymmetric ramps use separate rise and fall steps`() {
        val processor = GainProcessor(rampUpStep = 0.1, rampDownStep = 0.4)
        processor.setStage("mute", 0.0)

        processor.process(FloatArray(1))
        assertEquals(0.6, processor.appliedGain)

        processor.setStage("mute", 2.0)
        processor.process(FloatArray(1))
        assertEquals(0.7, processor.appliedGain)
    }

    @Test
    fun `an unset asymmetric step falls back to the symmetric ramp step`() {
        val processor = GainProcessor(rampStep = 0.25, rampUpStep = 0.1)
        processor.setStage("mute", 0.0)

        processor.process(FloatArray(1))

        assertEquals(0.75, processor.appliedGain)
    }

    @Test
    fun `asymmetric ramp steps must be finite and positive`() {
        assertFailsWith<IllegalArgumentException> { GainProcessor(rampUpStep = 0.0) }
        assertFailsWith<IllegalArgumentException> { GainProcessor(rampUpStep = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { GainProcessor(rampDownStep = -0.1) }
        assertFailsWith<IllegalArgumentException> { GainProcessor(rampDownStep = Double.POSITIVE_INFINITY) }
    }

    @Test
    fun `resetGain sets the applied gain to a chosen level`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)
        processor.process(FloatArray(1))

        processor.clearStage("mute")
        processor.resetGain(0.5)
        val buffer = floatArrayOf(1f)
        processor.process(buffer)

        assertEquals(0.5f, buffer[0])
        assertEquals(0.75, processor.appliedGain)
    }

    @Test
    fun `resetGain with no argument returns to the starting gain`() {
        val processor = GainProcessor()
        processor.resetGain(0.2)

        processor.resetGain()

        assertEquals(GainProcessor.STARTING_GAIN, processor.appliedGain)
    }

    @Test
    fun `resetGain rejects negative and non-finite gains`() {
        val processor = GainProcessor()
        assertFailsWith<IllegalArgumentException> { processor.resetGain(-0.1) }
        assertFailsWith<IllegalArgumentException> { processor.resetGain(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { processor.resetGain(Double.POSITIVE_INFINITY) }
    }

    @Test
    fun `interleaved frames share one gain and advance the ramp once per frame`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)
        val buffer = floatArrayOf(1f, 1f, 1f, 1f)

        processor.processInterleaved(buffer, channels = 2)

        assertContentEquals(floatArrayOf(1f, 1f, 0.75f, 0.75f), buffer)
        assertEquals(0.5, processor.appliedGain)
    }

    @Test
    fun `interleaved processing selects a frame range`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("master", 0.5)
        processor.process(FloatArray(1))
        val buffer = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f)

        processor.processInterleaved(buffer, channels = 2, offsetFrames = 1, frameCount = 1)

        assertContentEquals(floatArrayOf(1f, 1f, 0.5f, 0.5f, 1f, 1f), buffer)
    }

    @Test
    fun `interleaved processing clamps every channel`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("boost", 2.0)
        processor.process(FloatArray(1))
        val buffer = floatArrayOf(-1f, 0.4f, -0.4f, 1f)

        processor.processInterleaved(buffer, channels = 2)

        assertContentEquals(floatArrayOf(-1f, 0.8f, -0.8f, 1f), buffer)
    }

    @Test
    fun `interleaved processing rejects a partial frame and bad channels`() {
        val processor = GainProcessor()
        assertFailsWith<IllegalArgumentException> { processor.processInterleaved(FloatArray(5), channels = 2) }
        assertFailsWith<IllegalArgumentException> { processor.processInterleaved(FloatArray(4), channels = 0) }
        assertFailsWith<IllegalArgumentException> {
            processor.processInterleaved(FloatArray(4), channels = 2, offsetFrames = 1, frameCount = 2)
        }
    }

    @Test
    fun `PCM16 mono frames scale and clamp to the signed 16-bit range`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("boost", 1.5)
        processor.process(FloatArray(1))
        val buffer = shortArrayOf(26_214, -26_214, 20_000)

        processor.processPcm16(buffer)

        assertContentEquals(shortArrayOf(32_767, -32_768, 30_000), buffer)
    }

    @Test
    fun `PCM16 stereo frames share one gain and advance the ramp once per frame`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)
        val buffer = shortArrayOf(1_000, 1_000, 1_000, 1_000)

        processor.processPcm16(buffer, channels = 2)

        assertContentEquals(shortArrayOf(1_000, 1_000, 750, 750), buffer)
        assertEquals(0.5, processor.appliedGain)
    }

    @Test
    fun `PCM16 processing selects a frame range and rounds to nearest`() {
        val processor = GainProcessor(rampStep = 10.0)
        processor.setStage("master", 0.5)
        processor.process(FloatArray(1))
        val buffer = shortArrayOf(100, 100, 6, 6, 100, 100)

        processor.processPcm16(buffer, channels = 2, offsetFrames = 1, frameCount = 1)
        assertContentEquals(shortArrayOf(100, 100, 3, 3, 100, 100), buffer)

        processor.resetGain(0.6)
        val rounding = shortArrayOf(7, -7)
        processor.processPcm16(rounding, channels = 2)
        assertContentEquals(shortArrayOf(4, -4), rounding)
    }

    @Test
    fun `PCM16 unity full buffer is left untouched`() {
        val processor = GainProcessor()
        val buffer = shortArrayOf(-32_768, 0, 32_767)
        val expected = buffer.copyOf()

        processor.processPcm16(buffer)

        assertContentEquals(expected, buffer)
    }

    @Test
    fun `an envelope multiplies each frame and bypasses the unity fast path`() {
        val processor = GainProcessor()
        val buffer = FloatArray(4) { 0.8f }
        val envelope = FrameEnvelope { frame -> (4 - frame) / 4.0 }

        processor.process(buffer, envelope = envelope)

        assertContentEquals(floatArrayOf(0.8f, 0.6f, 0.4f, 0.2f), buffer)
    }

    @Test
    fun `an envelope index is relative to the requested range`() {
        val processor = GainProcessor()
        val buffer = floatArrayOf(1f, 1f, 1f, 1f)
        val indices = mutableListOf<Int>()

        processor.process(
            buffer,
            offset = 1,
            count = 2,
            envelope = FrameEnvelope { frame ->
                indices += frame
                0.5
            },
        )

        assertEquals(listOf(0, 1), indices)
        assertContentEquals(floatArrayOf(1f, 0.5f, 0.5f, 1f), buffer)
    }

    @Test
    fun `an envelope applies once per interleaved frame and advances the ramp once`() {
        val processor = GainProcessor(rampStep = 0.25)
        processor.setStage("mute", 0.0)
        val buffer = floatArrayOf(1f, 1f, 1f, 1f)
        val indices = mutableListOf<Int>()

        processor.processInterleaved(
            buffer,
            channels = 2,
            envelope = FrameEnvelope { frame ->
                indices += frame
                0.5
            },
        )

        assertEquals(listOf(0, 1), indices)
        assertContentEquals(floatArrayOf(0.5f, 0.5f, 0.375f, 0.375f), buffer)
        assertEquals(0.5, processor.appliedGain)
    }

    @Test
    fun `a PCM16 envelope multiplies frames and clamps the result`() {
        val processor = GainProcessor(rampStep = 10.0)
        val buffer = shortArrayOf(20_000, 10_000)

        processor.processPcm16(
            buffer,
            envelope = FrameEnvelope { frame -> if (frame == 0) 2.0 else 0.5 },
        )

        assertContentEquals(shortArrayOf(32_767, 5_000), buffer)
    }
}
