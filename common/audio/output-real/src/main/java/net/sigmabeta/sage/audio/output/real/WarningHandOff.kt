package net.sigmabeta.sage.audio.output.real

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Takes an output's warnings from its render thread to the app's [log], which may be slow, block or
 * throw without the render thread noticing.
 *
 * Each warning gets a short-lived daemon thread of its own: they come seconds apart, so a thread kept
 * for them would only wait. One warning is with [log] at a time, which keeps them in order and keeps
 * threads from piling up behind a [log] that never returns. A warning that comes meanwhile goes to
 * [platformLog] on the calling thread, as does one no thread could be started for. What [log] throws
 * goes to [platformLog] too.
 */
internal class WarningHandOff(
    private val log: (String) -> Unit,
    private val platformLog: (String) -> Unit,
) {
    private val isLogBusy = AtomicBoolean(false)

    fun warn(message: String) {
        if (!isLogBusy.compareAndSet(false, true)) {
            platformLog("$message (The app's log is still busy with an earlier warning.)")
            return
        }
        val thread = Thread({ deliver(message) }, THREAD_NAME)
        thread.isDaemon = true
        // A new thread takes its creator's priority, and the render thread's may be raised.
        thread.priority = Thread.NORM_PRIORITY
        try {
            thread.start()
        } catch (e: OutOfMemoryError) {
            // The platform's answer to too many threads, which must not end the rendering.
            isLogBusy.set(false)
            platformLog("$message (No thread to call the app's log on: $e)")
        }
    }

    // The log is consumer code, so nothing it throws may reach the uncaught-exception handler.
    @Suppress("TooGenericExceptionCaught")
    private fun deliver(message: String) {
        try {
            log(message)
        } catch (e: Throwable) {
            platformLog("$message (The app's log threw.)\n${e.stackTraceToString()}")
        } finally {
            isLogBusy.set(false)
        }
    }

    private companion object {
        const val THREAD_NAME = "sage-audio-warning"
    }
}
