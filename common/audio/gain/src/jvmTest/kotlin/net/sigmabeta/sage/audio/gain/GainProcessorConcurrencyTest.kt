package net.sigmabeta.sage.audio.gain

import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Real threads that change different stages at the same time. */
class GainProcessorConcurrencyTest {
    @Test
    fun `every stage ends at its last value when threads set and clear stages at once`() = repeat(ROUNDS) {
        val processor = GainProcessor()
        val start = CyclicBarrier(THREADS)

        val threads = List(THREADS) { index ->
            thread {
                start.await()
                repeat(CHANGES) {
                    processor.setStage("stage-$index", 0.0)
                    processor.clearStage("stage-$index")
                }
                // Odd threads leave their stage set, even ones leave it cleared.
                if (index % 2 == 1) processor.setStage("stage-$index", lastScale(index))
            }
        }
        threads.forEach(Thread::join)

        // A lost clear leaves a 0.0 behind; a lost set leaves its factor out.
        val expected = (1 until THREADS step 2).fold(1.0) { product, index -> product * lastScale(index) }
        assertTrue(
            abs(processor.targetGain - expected) < 1e-9,
            "expected a target of $expected, was ${processor.targetGain}",
        )
    }

    /** A different factor for each thread, so that no two lost changes cancel out. */
    private fun lastScale(index: Int): Double = 1.0 + index / 10.0

    private companion object {
        const val ROUNDS = 50
        const val THREADS = 8
        const val CHANGES = 200
    }
}
