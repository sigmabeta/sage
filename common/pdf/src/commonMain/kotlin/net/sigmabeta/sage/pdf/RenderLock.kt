package net.sigmabeta.sage.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * Runs one render at a time on a document that is not thread-safe, and closes the document without
 * blocking the caller.
 *
 * [close] calls [release] at once when no render holds the lock. Otherwise the render in flight
 * finishes and calls it as it lets go. A render asked for after [close] throws [CancellationException]
 * instead of running. [release] runs exactly once, under the lock.
 */
internal class RenderLock(private val release: () -> Unit) {
    private val mutex = Mutex()

    @Volatile
    private var closing = false

    // Only read and written under the mutex.
    private var released = false

    suspend fun <T> withRender(render: () -> T): T {
        try {
            return mutex.withLock {
                if (closing) {
                    releaseOnce()
                    throw CancellationException("The decoder is closed.")
                }
                render()
            }
        } finally {
            // A close that found the lock taken left the release to whoever holds it.
            releaseIfClosing()
        }
    }

    fun close() {
        closing = true
        releaseIfClosing()
    }

    private fun releaseIfClosing() {
        if (closing && mutex.tryLock()) {
            try {
                releaseOnce()
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun releaseOnce() {
        if (!released) {
            released = true
            release()
        }
    }
}
