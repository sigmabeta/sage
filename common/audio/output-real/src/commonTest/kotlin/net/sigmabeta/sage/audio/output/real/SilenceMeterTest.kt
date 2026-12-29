package net.sigmabeta.sage.audio.output.real

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** At 1 000 Hz a frame is a millisecond, so every count here reads as a duration too. */
class SilenceMeterTest {
    private val time = TestTimeSource()
    private val warnings = mutableListOf<String>()
    private val meter = SilenceMeter(SAMPLE_RATE, time) { warnings += it }

    @Test
    fun `a short render in steady playback counts the frames it missed`() {
        settle()

        meter.rendered(frames = 10, written = 4)
        meter.rendered(frames = 10, written = 0)
        meter.rendered(frames = 10, written = 10)

        assertEquals(16L, meter.shortfallFrames)
        assertEquals(0L, meter.underrunFrames)
    }

    @Test
    fun `a renderer that always fills the buffer counts nothing and warns about nothing`() {
        settle()

        play(windows = 5_000, missing = 0)

        assertEquals(0L, meter.shortfallFrames)
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `short renders while priming are left out, even after a full one`() {
        meter.restarted(primingFrames = 30)
        meter.rendered(frames = 10, written = 10)
        meter.rendered(frames = 10, written = 0)
        meter.rendered(frames = 10, written = 0)
        assertEquals(0L, meter.shortfallFrames)

        meter.rendered(frames = 10, written = 10)
        meter.rendered(frames = 10, written = 7)
        assertEquals(3L, meter.shortfallFrames)
    }

    @Test
    fun `short renders after a restart are left out until the renderer first fills a window`() {
        settle()
        meter.rendered(frames = 10, written = 5)

        meter.restarted(primingFrames = 0)
        repeat(10) { meter.rendered(frames = 10, written = 5) }
        assertEquals(5L, meter.shortfallFrames, "still settling")

        meter.rendered(frames = 10, written = 10)
        meter.rendered(frames = 10, written = 5)
        assertEquals(10L, meter.shortfallFrames)
    }

    @Test
    fun `a renderer that never fills a window is counted once it had time to settle`() {
        meter.restarted(primingFrames = 40)

        // 40 ms of priming, then 500 ms to settle, then ten windows that count.
        repeat(4 + 50 + 10) { meter.rendered(frames = 10, written = 9) }

        assertEquals(10L, meter.shortfallFrames)
    }

    @Test
    fun `underruns are counted by how far the platform's total moved`() {
        meter.underrunsReported(total = 5)
        meter.underrunsReported(total = 5)
        meter.underrunsReported(total = 12)

        assertEquals(12L, meter.underrunFrames)
        assertEquals(0L, meter.shortfallFrames)
    }

    @Test
    fun `underruns across a pause or a flush are left out`() {
        meter.underrunsReported(total = 5)
        meter.underrunsIgnored(total = 105)
        meter.underrunsReported(total = 107)

        assertEquals(7L, meter.underrunFrames)
    }

    @Test
    fun `growing silence warns once per interval, with what was added since the last warning`() {
        settle()

        // An eighth of the audio is missing: the threshold is reached after two seconds.
        play(windows = 118, missing = 125)
        assertEquals(1, warnings.size, "it warns as soon as the silence adds up: $warnings")
        assertContains(warnings.single(), "250 ms")

        warnings.clear()
        play(windows = 100, missing = 125)
        assertEquals(1, warnings.size, "one warning per interval: $warnings")
        assertContains(warnings.single(), "1250 ms")
    }

    @Test
    fun `a hiccup now and then never warns`() {
        settle()

        repeat(20) {
            meter.rendered(frames = 200, written = 0)
            meter.warnIfGrowing()
            time += 11.seconds
            meter.warnIfGrowing()
        }

        assertEquals(4_000L, meter.shortfallFrames)
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `underruns alone warn too`() {
        meter.underrunsReported(total = 250)
        meter.warnIfGrowing()

        assertEquals(1, warnings.size)
    }

    @Test
    fun `silence that ends after a warning is not warned about again`() {
        settle()
        meter.rendered(frames = 300, written = 0)
        meter.warnIfGrowing()
        assertEquals(1, warnings.size)

        play(windows = 1_000, missing = 0)

        assertEquals(1, warnings.size)
    }

    private fun settle() {
        meter.restarted(primingFrames = 0)
        meter.rendered(frames = 10, written = 10)
    }

    /** Plays [windows] windows of 100 ms, each short by [missing] thousandths of itself. */
    private fun play(windows: Int, missing: Int) {
        var owed = 0
        repeat(windows) {
            owed += 100 * missing
            val short = owed / 1_000
            owed %= 1_000
            meter.rendered(frames = 100, written = 100 - short)
            time += 100.milliseconds
            meter.warnIfGrowing()
        }
    }

    private companion object {
        const val SAMPLE_RATE = 1_000
    }
}
