package net.sigmabeta.sage.audio.output.real

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Takes an output's warnings from its render thread to the app's [log], which may be slow, block or
 * throw without the render thread noticing.
 *
 * [warn] calls neither [log] nor [platformLog], which may block too: it leaves the warning in
 * [waiting] and starts a short-lived daemon thread to deliver it. Warnings come seconds apart, so a
 * thread kept for them would only wait. One thread delivers at a time, which keeps the warnings in
 * order and keeps threads from piling up behind a [log] that never returns.
 *
 * Only the latest warning waits, with the number it replaced: while [log] is busy, until it returns;
 * when no thread could be started, until the next warning. What [log] throws goes to [platformLog], on
 * the delivering thread.
 */
internal class WarningHandOff(
    private val log: (String) -> Unit,
    private val platformLog: (String) -> Unit,
    private val startThread: (Thread) -> Unit = Thread::start,
) {
    private val waiting = AtomicReference<Warning?>(null)

    /** Whether a thread is delivering. Only the thread that set it may start one, or be one. */
    private val isDelivering = AtomicBoolean(false)

    /** Waits for neither log: the render thread calls it. */
    fun warn(message: String) {
        do {
            val replaced = waiting.get()
            val latest = Warning(message, missed = if (replaced == null) 0 else replaced.missed + 1)
        } while (!waiting.compareAndSet(replaced, latest))
        if (isDelivering.compareAndSet(false, true)) startDelivering()
    }

    private fun startDelivering() {
        val thread = Thread(::deliver, THREAD_NAME)
        thread.isDaemon = true
        // A new thread takes its creator's priority, and the render thread's may be raised.
        thread.priority = Thread.NORM_PRIORITY
        try {
            startThread(thread)
        } catch (_: OutOfMemoryError) {
            // The platform's answer to too many threads. The warning waits for the next one.
            isDelivering.set(false)
        }
    }

    private fun deliver() {
        do {
            var warning = waiting.getAndSet(null)
            while (warning != null) {
                callLog(warning.text())
                warning = waiting.getAndSet(null)
            }
            isDelivering.set(false)
            // A warning that came after the last look, but before the flag cleared, started no thread.
        } while (waiting.get() != null && isDelivering.compareAndSet(false, true))
    }

    // Both logs and the exception are consumer code. Nothing they throw may reach the
    // uncaught-exception handler, which ends an Android app.
    @Suppress("TooGenericExceptionCaught")
    private fun callLog(text: String) {
        try {
            log(text)
        } catch (e: Throwable) {
            try {
                platformLog("$text (The app's log threw.)\n${describe(e)}")
            } catch (_: Throwable) {
                // Nowhere is left to report it.
            }
        }
    }

    /** The stack trace of [e], or its class when its own message or stack trace throws. */
    @Suppress("TooGenericExceptionCaught")
    private fun describe(e: Throwable): String = try {
        e.stackTraceToString()
    } catch (_: Throwable) {
        e.javaClass.name
    }

    /** A warning, and how many before it were never delivered. */
    private class Warning(private val message: String, val missed: Int) {
        fun text(): String =
            if (missed == 0) message else "$message (Earlier warnings not passed on: $missed.)"
    }

    private companion object {
        const val THREAD_NAME = "sage-audio-warning"
    }
}
