package net.sigmabeta.sage.testing

import net.sigmabeta.sage.logging.RecentErrors
import net.sigmabeta.sage.logging.Severity
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingHatchetTest {
    @Test
    fun recordsEveryLevelWithItsSeverityInOrder() {
        val hatchet = RecordingHatchet()

        hatchet.v("a")
        hatchet.d("b")
        hatchet.i("c")
        hatchet.w("d")
        hatchet.e("e")
        hatchet.log(Severity.ASSERT, "f")

        assertEquals(
            listOf(
                LogEntry(Severity.VERBOSE, "a"),
                LogEntry(Severity.DEBUG, "b"),
                LogEntry(Severity.INFO, "c"),
                LogEntry(Severity.WARN, "d"),
                LogEntry(Severity.ERROR, "e"),
                LogEntry(Severity.ASSERT, "f"),
            ),
            hatchet.entries,
        )
    }

    @Test
    fun messagesAtSelectsOneSeverity() {
        val hatchet = RecordingHatchet()
        hatchet.w("one")
        hatchet.e("two")
        hatchet.log(Severity.WARN, "three")

        assertEquals(listOf("one", "three"), hatchet.messagesAt(Severity.WARN))
    }

    @Test
    fun errorsHoldsErrorSeverityAndAboveFromBothEntryPoints() {
        val hatchet = RecordingHatchet()
        hatchet.w("warn")
        hatchet.e("direct")
        hatchet.log(Severity.ERROR, "via log")
        hatchet.log(Severity.ASSERT, "assert")
        hatchet.log(Severity.WARN, "quiet")

        assertEquals(listOf("direct", "via log", "assert"), hatchet.errors)
    }

    @Test
    fun formattedPrefixesTheLevelLetter() {
        val hatchet = RecordingHatchet()
        hatchet.v("a")
        hatchet.d("b")
        hatchet.i("c")
        hatchet.w("d")
        hatchet.e("e")

        assertEquals(listOf("v: a", "d: b", "i: c", "w: d", "e: e"), hatchet.formatted)
    }

    @Test
    fun formattedShowsANumberThatIsNoLevel() {
        val hatchet = RecordingHatchet()
        hatchet.log(Severity.ASSERT, "a")
        hatchet.log(42, "b")

        assertEquals(listOf("a: a", "42: b"), hatchet.formatted)
    }

    @Test
    fun recentErrorsKeepsOnlyErrorsOldestFirst() {
        val hatchet = RecordingHatchet()
        hatchet.w("warn")
        hatchet.e("first")
        hatchet.log(Severity.ERROR, "second")

        assertEquals(listOf("first", "second"), hatchet.recentErrors.map { it.message })
    }

    @Test
    fun recentErrorsCanBeSeededAndCapped() {
        val ring = RecentErrors(capacity = 2)
        val hatchet = RecordingHatchet(ring)
        ring.record("seeded")

        hatchet.e("a")
        hatchet.e("b")

        assertEquals(listOf("a", "b"), hatchet.recentErrors.map { it.message })
    }
}
