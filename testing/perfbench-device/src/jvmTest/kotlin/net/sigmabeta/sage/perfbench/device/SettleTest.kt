package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettleTest {
    private val a = listOf("a@0,0")
    private val b = listOf("a@0,4")

    @Test
    fun settlesOnceQuietLongEnough() {
        val tracker = SettleTracker(startMs = 0, quietMs = 1_000, timeoutMs = 20_000)
        assertEquals(SettleState.Waiting, tracker.observe(0, a).state)
        assertEquals(SettleState.Waiting, tracker.observe(999, a).state)
        assertEquals(SettleState.Settled, tracker.observe(1_000, a).state)
    }

    @Test
    fun aChangeRestartsTheQuietClockAndIsReported() {
        val tracker = SettleTracker(0, 1_000, 20_000)
        tracker.observe(0, a)
        val moved = tracker.observe(800, b)
        assertEquals(SettleState.Waiting, moved.state)
        assertNotNull(moved.change)
        assertEquals(SettleState.Waiting, tracker.observe(1_700, b).state)
        assertEquals(SettleState.Settled, tracker.observe(1_800, b).state)
    }

    @Test
    fun anUnreadableScreenNeverSettles() {
        val tracker = SettleTracker(0, 1_000, 20_000)
        assertEquals(SettleState.Waiting, tracker.observe(0, null).state)
        assertEquals(SettleState.Waiting, tracker.observe(5_000, null).state)
        assertNull(tracker.observe(5_200, null).change)
    }

    @Test
    fun timesOutWithTheLastTwoPositions() {
        val tracker = SettleTracker(0, 1_000, 3_000)
        tracker.observe(0, a)
        var t = 500L
        var state: SettleState = SettleState.Waiting
        var flip = true
        while (state == SettleState.Waiting && t < 10_000) {
            state = tracker.observe(t, if (flip) b else a).state
            flip = !flip
            t += 500
        }
        val timedOut = state as SettleState.TimedOut
        assertTrue(timedOut.last != timedOut.previous)
    }
}
