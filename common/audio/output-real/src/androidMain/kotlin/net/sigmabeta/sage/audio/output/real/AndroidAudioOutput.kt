package net.sigmabeta.sage.audio.output.real

import android.os.Process
import android.util.Log
import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The Android [AudioOutput]: an Oboe stream (mono float, low latency, exclusive where the device
 * grants it) fed through a lock-free ring buffer by a dedicated render thread.
 *
 * [start] starts that thread, which opens the stream, primes the ring with a few milliseconds of
 * audio, starts the stream and then keeps the ring that far ahead of it, rendering one burst at a
 * time from [renderer]. Oboe's audio callback only copies from the ring, so nothing renders on the
 * real-time audio thread. [stop] ends the thread, which stops and closes the stream. Every native
 * call for a stream happens on that stream's render thread.
 *
 * [framesPlayed] is the stream's frames read (`getFramesRead`) plus the frames read by earlier
 * streams, as last published by the render thread; it counts whole render windows, including the
 * silence that pads a short render. [streamFacts] reports what the platform granted while a stream
 * is open: the performance and sharing modes, the burst size and the latency.
 *
 * [start] throws [IllegalStateException] when the stream cannot open or start, and waits, bounded,
 * for a render thread left running by an abandoned [start] or a slow [stop] before starting another,
 * so the renderer is never called from two threads at once. An exception from the renderer after
 * [start] has returned is caught and logged on the render thread, which stops feeding and closes
 * the stream.
 */
class AndroidAudioOutput(
    override val sampleRate: Int,
    private val renderer: AudioRenderer,
) : AudioOutput {
    /** Serialises [start] and [stop], including the bounded waits inside them. */
    private val lifecycleLock = ReentrantLock()

    /** Guards the clock and the active stream. Never held across a wait. */
    private val stateLock = Any()

    private var activeStream: Stream? = null

    /**
     * The render thread of the last stream that was stopped, abandoned or failed, which [start] waits
     * for before starting another. Guarded by [lifecycleLock].
     */
    private var previousWorker: Thread? = null

    /** Frames read by streams this output has already stopped. */
    private var baseFramesPlayed = 0L

    /** Names of the threads that made native calls, for the confinement test. */
    private val nativeCallers: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /** The names of every thread that has called into the native library for this output. */
    internal val nativeCallerThreads: Set<String>
        get() = synchronized(nativeCallers) { nativeCallers.toSet() }

    override val framesPlayed: Long
        get() = synchronized(stateLock) { baseFramesPlayed + (activeStream?.framesRead ?: 0L) }

    override val streamFacts: AudioStreamFacts
        get() {
            val open = synchronized(stateLock) { activeStream }
            val granted = open?.granted ?: return REQUESTED_FACTS
            return granted.copy(latencyMillis = open.latencyMillis)
        }

    override fun start() {
        lifecycleLock.withLock {
            if (synchronized(stateLock) { activeStream } != null) return
            awaitPreviousWorker()
            val stream = Stream()
            val worker = Thread({ runStream(stream) }, THREAD_NAME)
            worker.isDaemon = true
            stream.thread = worker
            // Recorded before the wait, so a start that fails or gives up leaves it for the next one.
            previousWorker = worker
            worker.start()

            awaitOpened(stream, worker)
            stream.openFailure?.let { throw IllegalStateException("Could not start the audio output", it) }
            synchronized(stateLock) { activeStream = stream }
        }
    }

    /**
     * Waits, bounded, for the render thread of the last stopped, abandoned or failed stream, so a
     * restart never overlaps a renderer that is still winding down. Throws if it is still running;
     * an interrupt stays set on the calling thread.
     */
    private fun awaitPreviousWorker() {
        val previous = previousWorker ?: return
        if (previous !== Thread.currentThread()) {
            try {
                previous.join(PREVIOUS_WORKER_JOIN_TIMEOUT_MILLIS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("Interrupted while waiting for the previous render thread", e)
            }
            check(!previous.isAlive) { "The previous render thread is still running; not starting another" }
        }
        previousWorker = null
    }

    /**
     * Waits, bounded, for the worker to open and start [stream]. On a timeout or an interrupt it
     * abandons the stream and throws; an interrupt also stays set on the calling thread.
     */
    private fun awaitOpened(stream: Stream, worker: Thread) {
        val opened = try {
            stream.opened.await(OPEN_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            abandon(stream, worker)
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted while the audio stream was opening", e)
        }
        if (!opened) {
            abandon(stream, worker)
            throw IllegalStateException("The audio stream did not open within $OPEN_TIMEOUT_MILLIS ms")
        }
    }

    override fun stop() {
        lifecycleLock.withLock {
            val stopping = synchronized(stateLock) {
                val stream = activeStream ?: return
                activeStream = null
                // Freeze the clock at what the render thread last published.
                baseFramesPlayed += stream.framesRead
                stream
            }
            stopping.running = false
            val worker = stopping.thread ?: return
            LockSupport.unpark(worker)
            if (worker !== Thread.currentThread()) worker.join(THREAD_JOIN_TIMEOUT_MILLIS)
        }
    }

    /**
     * Gives up on a stream [start] will not make active: its worker then closes the stream instead
     * of starting it, or stops feeding it if it already started.
     */
    private fun abandon(stream: Stream, worker: Thread) {
        stream.running = false
        LockSupport.unpark(worker)
    }

    /**
     * The render thread: opens the stream, primes the ring, starts the stream, feeds it until
     * [Stream.running] clears, then stops and closes it.
     */
    // Anything thrown while opening is handed to start() through openFailure rather than left to
    // kill the process through this thread's uncaught-exception handler.
    @Suppress("TooGenericExceptionCaught")
    private fun runStream(stream: Stream) {
        raiseToAudioPriority()
        var handle = NO_HANDLE
        try {
            val feeder = try {
                NativeAudio.loadNativeLib()
                handle = stream.native { nativeOpen(sampleRate) }
                val granted = publishFacts(stream, handle)
                // start() gave up (timeout or interrupt) while this opened: close it unstarted.
                if (!stream.running) return
                Feeder(stream, handle, granted.framesPerBurst).also { feeder ->
                    feeder.prime()
                    // Abandoned while priming: leave the stream unstarted; the loop below ends at once.
                    if (stream.running) stream.native { nativeStart(handle) }
                }
            } catch (e: Throwable) {
                stream.openFailure = e
                return
            } finally {
                stream.opened.countDown()
            }
            feedUntilStopped(feeder)
        } finally {
            if (handle != NO_HANDLE) {
                stream.native { nativeStop(handle) }
                stream.framesRead = maxOf(stream.framesRead, stream.native { nativeFramesRead(handle) })
                stream.native { nativeClose(handle) }
            }
        }
    }

    /**
     * Runs [feeder] until the stream stops. Anything thrown while feeding (a renderer exception
     * included) is logged and ends the feeding, so the stream winds down instead of the exception
     * reaching this thread's uncaught-exception handler, which would kill the process.
     */
    // The renderer is consumer code, so any Throwable from it must end this thread quietly.
    @Suppress("TooGenericExceptionCaught")
    private fun feedUntilStopped(feeder: Feeder) {
        try {
            feeder.run()
        } catch (e: Throwable) {
            Log.e(LOG_TAG, "The render thread failed and stopped feeding the audio stream", e)
        }
    }

    /**
     * Keeps one stream's ring [target] frames ahead of the stream, one burst at a time. Lives on
     * that stream's render thread.
     */
    private inner class Feeder(private val stream: Stream, private val handle: Long, grantedBurst: Int) {
        private val capacity = stream.native { nativeRingCapacity() }
        private val burst = grantedBurst.coerceIn(1, capacity / MIN_BURSTS_IN_RING)
        private val target = targetQueuedFrames(burst, capacity)
        private val waitNanos = (burst * NANOS_PER_SECOND / sampleRate / 2).coerceIn(MIN_WAIT_NANOS, MAX_WAIT_NANOS)
        private val buffer = FloatArray(burst)

        /**
         * Fills the ring to exactly [target] frames before the stream starts, so its first callbacks
         * play rendered audio rather than underrun silence.
         */
        fun prime() {
            var queued = stream.native { nativeQueuedFrames(handle) }
            while (queued < target && stream.running) {
                val added = renderInto(minOf(burst, target - queued))
                // Cannot happen with one writer and target <= capacity; stops a spin if it ever does.
                if (added == 0) break
                queued += added
            }
        }

        /** Tops the ring up a burst at a time and publishes the frames read until the stream stops. */
        fun run() {
            var nextFactsAt = System.nanoTime() + FACTS_REFRESH_NANOS
            while (stream.running) {
                val queued = stream.native { nativeQueuedFrames(handle) }
                if (queued + burst <= target) {
                    renderInto(burst)
                } else {
                    LockSupport.parkNanos(waitNanos)
                }
                stream.framesRead = maxOf(stream.framesRead, stream.native { nativeFramesRead(handle) })
                if (System.nanoTime() - nextFactsAt >= 0) {
                    publishFacts(stream, handle)
                    nextFactsAt = System.nanoTime() + FACTS_REFRESH_NANOS
                }
            }
        }

        /**
         * Renders [frames] frames (silence after a short render) and writes them. Only this thread
         * writes, and callers keep queued + frames <= target <= capacity, so they all fit.
         */
        private fun renderInto(frames: Int): Int {
            val written = renderer.render(buffer, frames).coerceIn(0, frames)
            if (written < frames) buffer.fill(SILENCE, written, frames)
            return stream.native { nativeWrite(handle, buffer, frames) }
        }
    }

    /** About [HEADROOM_MILLIS] or [HEADROOM_BURSTS] bursts, whichever is more, within the ring. */
    private fun targetQueuedFrames(burst: Int, capacity: Int): Int {
        val forTime = (sampleRate.toLong() * HEADROOM_MILLIS / MILLIS_PER_SECOND).toInt()
        return maxOf(burst * HEADROOM_BURSTS, forTime).coerceAtMost(capacity)
    }

    /** Reads the stream's facts into [Stream.granted] and [Stream.latencyMillis], and returns them. */
    private fun publishFacts(stream: Stream, handle: Long): AudioStreamFacts {
        val codes = stream.factCodes
        stream.native { nativeStreamFacts(handle, codes) }
        val granted = AudioStreamFacts(
            performanceMode = if (codes[FACT_PERFORMANCE] == PERFORMANCE_LOW_LATENCY) {
                AudioPerformanceMode.LowLatency
            } else {
                AudioPerformanceMode.None
            },
            sharingMode = if (codes[FACT_SHARING] == SHARING_EXCLUSIVE) {
                AudioSharingMode.Exclusive
            } else {
                AudioSharingMode.Shared
            },
            framesPerBurst = codes[FACT_BURST],
            latencyMillis = null,
        )
        stream.latencyMillis = codes[FACT_LATENCY].takeIf { it >= 0 }
        stream.granted = granted
        return granted
    }

    /**
     * Runs one native call on the stream's render thread. The calling thread is recorded first, so a
     * call from any other thread leaves its name in [nativeCallerThreads] before the guard throws.
     */
    private inline fun <T> Stream.native(call: NativeAudio.() -> T): T {
        val current = Thread.currentThread()
        if (current !== lastNativeCaller) {
            nativeCallers.add(current.name)
            if (current === thread) lastNativeCaller = current
        }
        check(current === thread) { "Native audio call on ${current.name}, not the render thread" }
        return NativeAudio.call()
    }

    private fun raiseToAudioPriority() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: SecurityException) {
            // Keep the default priority; the ring's headroom absorbs ordinary scheduling delays.
        } catch (_: IllegalArgumentException) {
            // Same: a platform that refuses the priority still plays.
        }
    }

    /**
     * One stream and its render thread. The stop flag and the facts live here rather than on the
     * output, so a restart can open a new stream while an old thread is still closing its own, and
     * an old thread only ever writes its own stream.
     */
    private class Stream {
        @Volatile
        var running = true

        var thread: Thread? = null

        val opened = CountDownLatch(1)

        /** Set before [opened] is released when the stream could not open or start. */
        @Volatile
        var openFailure: Throwable? = null

        /** The stream's frames read, published by the render thread; never decreases. */
        @Volatile
        var framesRead = 0L

        /** What the platform granted, once the stream has opened; the latency is [latencyMillis]. */
        @Volatile
        var granted: AudioStreamFacts? = null

        @Volatile
        var latencyMillis: Int? = null

        /** Render-thread scratch for the native facts call. */
        val factCodes = IntArray(FACT_COUNT)

        /** Render-thread only: the render thread, once recorded as a native caller. */
        var lastNativeCaller: Thread? = null
    }

    private companion object {
        const val THREAD_NAME = "sage-audio-output"
        const val LOG_TAG = "SageAudioOutput"
        const val NO_HANDLE = 0L
        const val SILENCE = 0f

        /** Reported as the burst size while no stream is open. */
        const val FRAMES_PER_BURST_BEFORE_OPEN = 256

        /** The facts while no stream is open: the requested modes, a typical burst, no latency. */
        val REQUESTED_FACTS = AudioStreamFacts(
            performanceMode = AudioPerformanceMode.LowLatency,
            sharingMode = AudioSharingMode.Exclusive,
            framesPerBurst = FRAMES_PER_BURST_BEFORE_OPEN,
            latencyMillis = null,
        )

        const val OPEN_TIMEOUT_MILLIS = 5_000L
        const val THREAD_JOIN_TIMEOUT_MILLIS = 2_000L
        const val PREVIOUS_WORKER_JOIN_TIMEOUT_MILLIS = 2_000L

        /** The ring is kept this far ahead of the stream, or [HEADROOM_BURSTS] bursts if more. */
        const val HEADROOM_MILLIS = 10L
        const val HEADROOM_BURSTS = 4
        const val MIN_BURSTS_IN_RING = 4
        const val MILLIS_PER_SECOND = 1_000L
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val MIN_WAIT_NANOS = 250_000L
        const val MAX_WAIT_NANOS = 2_000_000L
        const val FACTS_REFRESH_NANOS = 250_000_000L

        // The layout and codes of nativeStreamFacts, shared with audio_engine.h.
        const val FACT_COUNT = 4
        const val FACT_PERFORMANCE = 0
        const val FACT_SHARING = 1
        const val FACT_BURST = 2
        const val FACT_LATENCY = 3
        const val PERFORMANCE_LOW_LATENCY = 0
        const val SHARING_EXCLUSIVE = 0
    }
}
