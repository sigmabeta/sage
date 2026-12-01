@file:OptIn(ExperimentalAtomicApi::class, ExperimentalTime::class)

package net.sigmabeta.sage.logging

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * A thread-safe ring of the most recent [HatchetError]s, oldest first. Writers never block:
 * each write swaps in a new immutable list, so [snapshot] is always a consistent copy.
 */
class RecentErrors(private val capacity: Int = DEFAULT_CAPACITY) {
    private val entries = AtomicReference<List<HatchetError>>(emptyList())

    init {
        require(capacity > 0) { "capacity must be positive, was $capacity" }
    }

    /** The retained entries, oldest first. Unaffected by later writes. */
    fun snapshot(): List<HatchetError> = entries.load()

    fun add(error: HatchetError) {
        while (true) {
            val current = entries.load()
            val next = (current + error).takeLast(capacity)
            if (entries.compareAndSet(current, next)) return
        }
    }

    /** Adds an entry stamped with the current time in epoch milliseconds. */
    fun record(message: String, tag: String = "", thread: String = "") {
        add(
            HatchetError(
                timestamp = Clock.System.now().toEpochMilliseconds(),
                tag = tag,
                thread = thread,
                message = message,
            ),
        )
    }

    companion object {
        const val DEFAULT_CAPACITY = 16
    }
}
