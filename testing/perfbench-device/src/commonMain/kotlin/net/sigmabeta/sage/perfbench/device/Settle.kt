package net.sigmabeta.sage.perfbench.device

/** A screen's settle progress after one poll. */
sealed interface SettleState {
    data object Waiting : SettleState

    data object Settled : SettleState

    /** [last] and [previous] are the final two distinct positions seen; either may be unreadable. */
    data class TimedOut(val last: Position?, val previous: Position?) : SettleState
}

/** [state] after a poll, and a note to log when this poll saw the position move. */
data class SettleStep(val state: SettleState, val change: String? = null)

/**
 * Decides when a scroller has stopped moving: its position has not changed for [quietMs]. A landing
 * signal appears before the screen stops changing (an enter transition, images loading), and a
 * gesture's position check compares against where the scroller was when it began, so a measurement
 * must start only once the screen holds still. Times are caller-supplied milliseconds, so the rule
 * is host-testable.
 */
class SettleTracker(
    private val startMs: Long,
    private val quietMs: Long = SETTLE_QUIET_MS,
    private val timeoutMs: Long = SETTLE_TIMEOUT_MS,
) {
    private var last: Position? = null
    private var previous: Position? = null
    private var lastChangeMs = startMs

    /** Feeds the position read at [nowMs] (null when it could not be read). */
    fun observe(nowMs: Long, reading: Position?): SettleStep {
        var change: String? = null
        if (reading != last) {
            val before = last
            if (reading != null && before != null) {
                change = "ms=${nowMs - startMs} ${positionDiff(before, reading)}"
            }
            previous = before ?: previous
            last = reading
            lastChangeMs = nowMs
        } else if (reading != null && nowMs - lastChangeMs >= quietMs) {
            return SettleStep(SettleState.Settled)
        }
        val state = if (nowMs - startMs > timeoutMs) SettleState.TimedOut(last, previous) else SettleState.Waiting
        return SettleStep(state, change)
    }

    companion object {
        const val SETTLE_QUIET_MS = 1_000L
        const val SETTLE_POLL_MS = 200L
        const val SETTLE_TIMEOUT_MS = 20_000L
    }
}
