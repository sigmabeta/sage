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
}
