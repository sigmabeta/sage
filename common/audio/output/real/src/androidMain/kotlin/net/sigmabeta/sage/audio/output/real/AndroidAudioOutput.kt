package net.sigmabeta.sage.audio.output.real

import android.os.Process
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
 * [start] starts that thread, which opens the stream and then keeps the ring a few milliseconds
 * ahead of it, rendering one burst at a time from [renderer]. Oboe's audio callback only copies
 * from the ring, so nothing renders on the real-time audio thread. [stop] ends the thread, which
 * stops and closes the stream. Every native call for a stream happens on that stream's render
 * thread.
 *
 * [framesPlayed] is the stream's frames read (`getFramesRead`) plus the frames read by earlier
 * streams, as last published by the render thread. [streamFacts] reports what the platform granted
 * once a stream has opened: the performance and sharing modes, the burst size and the latency.
 */
class AndroidAudioOutput(
    override val sampleRate: Int,
    private val renderer: AudioRenderer,
) : AudioOutput {
    /** Serialises [start] and [stop], including the bounded waits inside them. */
    private val lifecycleLock = ReentrantLock()

    /** Guards the clock and the facts. Never held across a wait. */
    private val stateLock = Any()

    private var activeStream: Stream? = null

    /** Frames read by streams this output has already stopped. */
    private var baseFramesPlayed = 0L

    /** The last facts a stream reported: the requested modes and a typical burst until then. */
    @Volatile
    private var grantedFacts = AudioStreamFacts(
        performanceMode = AudioPerformanceMode.LowLatency,
        sharingMode = AudioSharingMode.Exclusive,
        framesPerBurst = FRAMES_PER_BURST_BEFORE_OPEN,
        latencyMillis = null,
    )

    /** Names of the threads that made native calls, for the confinement test. */
    private val nativeCallers: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /** The names of every thread that has called into the native library for this output. */
    internal val nativeCallerThreads: Set<String>
        get() = synchronized(nativeCallers) { nativeCallers.toSet() }

    override val framesPlayed: Long
        get() = synchronized(stateLock) { baseFramesPlayed + (activeStream?.framesRead ?: 0L) }

    override val streamFacts: AudioStreamFacts
        get() {
            val facts = grantedFacts
            val open = synchronized(stateLock) { activeStream }
            return facts.copy(latencyMillis = open?.latencyMillis)
        }

    override fun start() {
        lifecycleLock.withLock {
            if (synchronized(stateLock) { activeStream } != null) return
            val stream = Stream()
            val worker = Thread({ runStream(stream) }, THREAD_NAME)
            worker.isDaemon = true
            stream.thread = worker
            worker.start()

            if (!stream.opened.await(OPEN_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                stream.running = false
                LockSupport.unpark(worker)
                throw IllegalStateException("The audio stream did not open within $OPEN_TIMEOUT_MILLIS ms")
            }
            stream.openFailure?.let { throw IllegalStateException("Could not start the audio output", it) }
            synchronized(stateLock) { activeStream = stream }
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

    /** The render thread: opens the stream, feeds it until [Stream.running] clears, then closes it. */
    private fun runStream(stream: Stream) {
        raiseToAudioPriority()
        var handle = NO_HANDLE
        try {
            try {
                NativeAudio.loadNativeLib()
                handle = stream.native { nativeOpen(sampleRate) }
                stream.native { nativeStart(handle) }
            } catch (e: IllegalStateException) {
                stream.openFailure = e
                return
            } catch (e: UnsatisfiedLinkError) {
                stream.openFailure = e
                return
            } finally {
                if (handle != NO_HANDLE) publishFacts(stream, handle)
                stream.opened.countDown()
            }
            feed(stream, handle)
        } finally {
            if (handle != NO_HANDLE) {
                stream.native { nativeStop(handle) }
                stream.framesRead = maxOf(stream.framesRead, stream.native { nativeFramesRead(handle) })
                stream.native { nativeClose(handle) }
            }
        }
    }

    /**
     * Keeps the ring [targetQueuedFrames] ahead of the stream, one burst at a time, and publishes the
     * stream's frames read after every step. Waits are short parks, never unbounded.
     */
    private fun feed(stream: Stream, handle: Long) {
        val capacity = stream.native { nativeRingCapacity() }
        val burst = grantedFacts.framesPerBurst.coerceIn(1, capacity / MIN_BURSTS_IN_RING)
        val target = targetQueuedFrames(burst, capacity)
        val waitNanos = (burst * NANOS_PER_SECOND / sampleRate / 2).coerceIn(MIN_WAIT_NANOS, MAX_WAIT_NANOS)
        val buffer = FloatArray(burst)
        var nextFactsAt = System.nanoTime() + FACTS_REFRESH_NANOS

        while (stream.running) {
            val queued = stream.native { nativeQueuedFrames(handle) }
            if (queued + burst <= target) {
                val written = renderer.render(buffer, burst).coerceIn(0, burst)
                if (written < burst) buffer.fill(SILENCE, written, burst)
                // Only this thread writes, and queued + burst <= target <= capacity, so it all fits.
                stream.native { nativeWrite(handle, buffer, burst) }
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

    /** About [HEADROOM_MILLIS] or [HEADROOM_BURSTS] bursts, whichever is more, within the ring. */
    private fun targetQueuedFrames(burst: Int, capacity: Int): Int {
        val forTime = (sampleRate.toLong() * HEADROOM_MILLIS / MILLIS_PER_SECOND).toInt()
        return maxOf(burst * HEADROOM_BURSTS, forTime).coerceAtMost(capacity)
    }

    private fun publishFacts(stream: Stream, handle: Long) {
        stream.native { nativeStreamFacts(handle, stream.facts) }
        val facts = stream.facts
        grantedFacts = AudioStreamFacts(
            performanceMode = if (facts[FACT_PERFORMANCE] == PERFORMANCE_LOW_LATENCY) {
                AudioPerformanceMode.LowLatency
            } else {
                AudioPerformanceMode.None
            },
            sharingMode = if (facts[FACT_SHARING] == SHARING_EXCLUSIVE) {
                AudioSharingMode.Exclusive
            } else {
                AudioSharingMode.Shared
            },
            framesPerBurst = facts[FACT_BURST],
            latencyMillis = null,
        )
        stream.latencyMillis = facts[FACT_LATENCY].takeIf { it >= 0 }
    }

    /** Runs one native call, recording the calling thread and refusing any but the render thread. */
    private inline fun <T> Stream.native(call: NativeAudio.() -> T): T {
        val current = Thread.currentThread()
        check(current === thread) { "Native audio call on ${current.name}, not the render thread" }
        if (current !== lastNativeCaller) {
            nativeCallers.add(current.name)
            lastNativeCaller = current
        }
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
     * One stream and its render thread. The stop flag lives here rather than on the output, so a
     * restart can open a new stream while the old thread is still closing its own.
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

        @Volatile
        var latencyMillis: Int? = null

        /** Render-thread scratch for the native facts call. */
        val facts = IntArray(FACT_COUNT)

        /** Render-thread only: the last thread recorded as a native caller. */
        var lastNativeCaller: Thread? = null
    }

    private companion object {
        const val THREAD_NAME = "sage-audio-output"
        const val NO_HANDLE = 0L
        const val SILENCE = 0f

        /** Reported as the burst size until a stream has opened and said its own. */
        const val FRAMES_PER_BURST_BEFORE_OPEN = 256

        const val OPEN_TIMEOUT_MILLIS = 5_000L
        const val THREAD_JOIN_TIMEOUT_MILLIS = 2_000L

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
