package net.sigmabeta.sage.audio.gain

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
