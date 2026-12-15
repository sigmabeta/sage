package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutputError
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import javax.sound.sampled.Line
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pins how a desktop line failure is classified, without audio hardware: a [Line] stand-in whose
 * `isOpen` turns false at a chosen moment plays a close that lands just after the writer was cut short.
 */
class LineFailureClassificationTest {
    @Test
    fun `a line already closed is a disconnect`() {
        val error = classifyLineFailure(lineClosingAfter(millis = 0), cause = null)

        assertEquals(AudioOutputError.Kind.Disconnected, error.kind)
    }

    @Test
    fun `a line that reads open until its close finishes is still a disconnect`() {
        // The race: the write returned before close() marked the line closed.
        val error = classifyLineFailure(lineClosingAfter(millis = 40), cause = null)

        assertEquals(AudioOutputError.Kind.Disconnected, error.kind)
    }

    @Test
    fun `a line that stays open is a stream failure, reported within the grace period`() {
        val started = System.nanoTime()
        val error = classifyLineFailure(lineClosingAfter(millis = null), cause = null)
        val elapsedNanos = System.nanoTime() - started

        assertEquals(AudioOutputError.Kind.StreamFailed, error.kind)
        assertTrue(elapsedNanos >= LINE_CLOSE_GRACE_NANOS, "it waited out the grace period")
        assertTrue(
            elapsedNanos < LINE_CLOSE_GRACE_NANOS + TimeUnit.SECONDS.toNanos(1),
            "the wait is bounded: ${TimeUnit.NANOSECONDS.toMillis(elapsedNanos)} ms",
        )
    }

    @Test
    fun `a close that lands after the grace period is a stream failure`() {
        val error = classifyLineFailure(lineClosingAfter(millis = 200), cause = null, graceNanos = 20_000_000L)

        assertEquals(AudioOutputError.Kind.StreamFailed, error.kind)
    }

    @Test
    fun `the line's exception is kept as the cause for both kinds`() {
        val failure = IllegalStateException("line failure for the test")

        assertSame(failure, classifyLineFailure(lineClosingAfter(millis = 0), failure).cause)
        assertSame(failure, classifyLineFailure(lineClosingAfter(millis = null), failure, graceNanos = 0).cause)
    }

    /** A line that reads open until [millis] from now, or forever when `null`; nothing else is called. */
    private fun lineClosingAfter(millis: Long?): Line {
        val closesAt = millis?.let { System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(it) }
        return Proxy.newProxyInstance(Line::class.java.classLoader, arrayOf(Line::class.java)) { proxy, method, args ->
            when (method.name) {
                "isOpen" -> closesAt == null || System.nanoTime() - closesAt < 0
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "ClosingLine(after=$millis ms)"
                else -> throw UnsupportedOperationException("ClosingLine does not support ${method.name}")
            }
        } as Line
    }
}
