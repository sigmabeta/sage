package net.sigmabeta.sage.audio.output.real

import android.os.Process
import android.util.Log
import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioOutputErrorListener
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.TimeSource

/**
 * The Android [AudioOutput]: an Oboe stream (interleaved float, low latency and exclusive by
 * default, where the device grants them) fed through a lock-free ring buffer by a dedicated render
 * thread.
 *
 * [start] starts that thread, which opens the stream, primes the ring with a few milliseconds of
 * audio, starts the stream and then keeps the ring that far ahead of it, rendering one burst at a
 * time from [renderer]. Oboe's audio callback only copies from the ring, so nothing renders on the
 * real-time audio thread. [stop] ends the thread, which stops and closes the stream. [pause],
 * [resume] and [flush] are requests the thread applies. Every native call for a stream happens on
 * that stream's render thread.
 *
 * [options] set the channel count, the requested performance and sharing modes (default
 * `LowLatency` and `Exclusive`), the usage and content type, and whether Oboe may resample;
 * [AudioStreamOptions.lineBufferFrames] is desktop-only and ignored here.
 *
 * [framesPlayed] is the stream's frames read (`getFramesRead`) plus the frames read by earlier
 * streams, as last published by the render thread; it counts whole render windows, including the
 * silence that pads a short render. [streamFacts] reports what the platform granted while a stream
 * is open: the performance and sharing modes, the burst size, the latency and the channel count.
 *
 * [start] throws [IllegalStateException] when the stream cannot open or start, and waits, bounded,
 * for a render thread left running by an abandoned [start] or a slow [stop] before starting another,
 * so the renderer is never called from two threads at once. After [start] has returned, a renderer
 * exception or a stream error (a disconnect, say) is logged on the render thread, which stops
 * feeding, closes the stream and tells the [AudioOutputErrorListener]. A pause or resume that fails
 * because the device is going away counts as the disconnect.
 *
 * The silence added after short renders counts in [AudioStreamFacts.shortfallFrames] and the silence
 * Oboe's callback plays from an empty ring in [AudioStreamFacts.underrunFrames]; the render thread logs
 * a warning to logcat when they keep growing.
 *
 * The app's `log` gets that warning instead when the constructor is given one, on a short-lived thread
 * of its own, never on the render thread. It may block, throw or call this output without holding up
 * the rendering, [stop] or a restart. Warnings reach it one at a time and in order, and one may still
 * arrive after [stop] has returned. While it is busy only the latest warning waits, and then says how
 * many it replaced; a `log` that never returns gets no more, and nothing goes to logcat instead. A
 * warning no thread could be started for waits for the next one, and one from just before the process
 * exits may be lost. The counts in [streamFacts] show the silence of the open stream regardless. What
 * the `log` throws goes to logcat. Errors never go to it.
 */
class AndroidAudioOutput(
    override val sampleRate: Int,
    private val options: AudioStreamOptions,
    log: (String) -> Unit,
    private val renderer: AudioRenderer,
) : AudioOutput {
    /** Logs its warnings to logcat; the renderer stays last, so it can be a trailing lambda. */
    constructor(sampleRate: Int, options: AudioStreamOptions, renderer: AudioRenderer) :
        this(sampleRate, options, LOGCAT_LOG, renderer)

    /** A mono stream with the default options, which logs its warnings to logcat. */
    constructor(sampleRate: Int, renderer: AudioRenderer) : this(sampleRate, AudioStreamOptions(), renderer)

    /** Serialises [start], [stop], [pause], [resume] and [flush], including the bounded waits inside them. */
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

    @Volatile
    private var errorListener: AudioOutputErrorListener? = null

    /** The facts while no stream is open: the requested modes and layout, a typical burst, no latency. */
    private val requestedFacts = AudioStreamFacts(
        performanceMode = options.performanceMode ?: AudioPerformanceMode.LowLatency,
        sharingMode = options.sharingMode?.takeUnless { it == AudioSharingMode.Unspecified }
            ?: AudioSharingMode.Exclusive,
        framesPerBurst = FRAMES_PER_BURST_BEFORE_OPEN,
        latencyMillis = null,
        channelCount = options.channelCount,
    )

    /** The options as `nativeOpen`'s config array; read only by render threads. */
    private val nativeConfig = intArrayOf(
        options.channelCount,
        requestedFacts.performanceMode.toCode(),
        requestedFacts.sharingMode.toCode(),
        options.usage.toPlatform(),
        options.contentType.toPlatform(),
        if (options.sampleRateConversion) 1 else 0,
    )

    /** Test hook: the time the warning about a renderer that runs short is limited by. */
    internal var timeSource: TimeSource = TimeSource.Monotonic

    /** Test hook: where that warning goes. Called on the render thread, which only the platform's log may use. */
    internal var warn: (String) -> Unit = if (log === LOGCAT_LOG) log else WarningHandOff(log, LOGCAT_LOG)::warn

    /** Test hook: how the next native start or pause fails, the one that opens the stream included. */
    @Volatile
    internal var nextCallFailure: CallFailure? = null

    /** Names of the threads that made native calls, for the confinement test. */
    private val nativeCallers: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /** The names of every thread that has called into the native library for this output. */
    internal val nativeCallerThreads: Set<String>
        get() = synchronized(nativeCallers) { nativeCallers.toSet() }

    /** Test hook: frames the live stream's renderer produced and the ring then had no room for. */
    internal val framesNotQueued: Long
        get() = synchronized(stateLock) { activeStream }?.framesNotQueued ?: 0L

    override val framesPlayed: Long
        get() = synchronized(stateLock) { baseFramesPlayed + (activeStream?.framesRead ?: 0L) }

    override val streamFacts: AudioStreamFacts
        get() {
            val open = synchronized(stateLock) { activeStream }
            val granted = open?.granted ?: return requestedFacts
            return granted.copy(
                latencyMillis = open.latencyMillis,
                shortfallFrames = open.silence.shortfallFrames,
                underrunFrames = open.silence.underrunFrames,
            )
        }

    override fun start() {
        lifecycleLock.withLock {
            if (synchronized(stateLock) { activeStream } != null) return
            awaitPreviousWorker()
            val stream = Stream(SilenceMeter(sampleRate, timeSource, warn))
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

    override fun pause() {
        request(
            change = { stream ->
                val wasPlaying = !stream.pauseRequested
                stream.pauseRequested = true
                wasPlaying
            },
            applied = { it.pauseApplied },
        )
    }

    override fun resume() {
        request(
            change = { stream ->
                val wasPaused = stream.pauseRequested
                stream.pauseRequested = false
                wasPaused
            },
            applied = { !it.pauseApplied },
        )
    }

    override fun flush() {
        var wanted = 0
        request(
            change = { stream ->
                wanted = stream.flushRequests.incrementAndGet()
                true
            },
            applied = { it.flushesApplied >= wanted },
        )
    }

    override fun setErrorListener(listener: AudioOutputErrorListener?) {
        errorListener = listener
    }

    /**
     * Test hook: makes the live stream's native error state record [error] (an Oboe result code) from
     * a native thread, as Oboe's error callback does on a disconnect, [delayMillis] after the render
     * thread hears of it.
     */
    internal fun raiseStreamErrorForTest(error: Int = OBOE_ERROR_DISCONNECTED, delayMillis: Int = 0) {
        val stream = synchronized(stateLock) { activeStream } ?: return
        stream.errorDelayMillis = delayMillis
        stream.errorToRaise = error
        stream.thread?.let(LockSupport::unpark)
    }

    /**
     * Hands the live stream's render thread a request: [change] records it and returns whether there
     * is anything to do, then this waits, bounded, until [applied] holds or the thread stops feeding.
     * A busy thread applies it later; the wait never throws.
     */
    private fun request(change: (Stream) -> Boolean, applied: (Stream) -> Boolean) {
        lifecycleLock.withLock {
            val stream = synchronized(stateLock) { activeStream } ?: return
            if (!change(stream)) return
            val worker = stream.thread
            worker?.let(LockSupport::unpark)
            if (worker !== Thread.currentThread()) {
                stream.awaitAcknowledged(COMMAND_TIMEOUT_NANOS) { applied(stream) || !stream.feeding }
            }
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
     * [Stream.running] clears or the stream fails, then stops and closes it, and finally reports a
     * failure to the listener.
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
                handle = stream.native { nativeOpen(sampleRate, nativeConfig) }
                val granted = publishFacts(stream, handle)
                // start() gave up (timeout or interrupt) while this opened: close it unstarted.
                if (!stream.running) return
                Feeder(stream, handle, granted).also { feeder ->
                    feeder.prime()
                    // Abandoned while priming: leave the stream unstarted; the loop below ends at once.
                    if (stream.running) startNative(stream, handle)
                }
            } catch (e: Throwable) {
                stream.openFailure = e
                return
            } finally {
                stream.opened.countDown()
            }
            feedUntilStopped(stream, feeder)
        } finally {
            if (handle != NO_HANDLE) {
                stream.native { nativeStop(handle) }
                stream.framesRead = maxOf(stream.framesRead, stream.native { nativeFramesRead(handle) })
                stream.native { nativeClose(handle) }
            }
        }
        // The stream is closed and this thread renders no more, so the listener may restart the output.
        stream.failure?.takeIf { stream.running }?.let { report(stream, it) }
    }

    /**
     * Runs [feeder] until the stream stops or fails. Anything thrown while feeding (a renderer
     * exception included) is logged and ends the feeding, so the stream winds down instead of the
     * exception reaching this thread's uncaught-exception handler, which would kill the process.
     * Records why feeding ended in [Stream.failure], if it failed.
     */
    // The renderer is consumer code, so any Throwable from it must end this thread quietly.
    @Suppress("TooGenericExceptionCaught")
    private fun feedUntilStopped(stream: Stream, feeder: Feeder) {
        try {
            val error = feeder.run()
            if (error != OBOE_NO_ERROR) stream.failure = oboeStreamError(error, cause = null)
        } catch (e: Throwable) {
            Log.e(LOG_TAG, "The render thread failed and stopped feeding the audio stream", e)
            stream.failure = if (feeder.inRenderer) {
                AudioOutputError(AudioOutputError.Kind.RendererFailed, "The renderer threw", e)
            } else {
                // A failed native call has settled whether a disconnect explains it; asking may fail too.
                oboeStreamError(runCatching { feeder.pendingError() }.getOrDefault(OBOE_NO_ERROR), e)
            }
        } finally {
            stream.feeding = false
            stream.acknowledge()
        }
    }

    // A listener is consumer code too: what it throws is logged, never left to kill this thread.
    @Suppress("TooGenericExceptionCaught")
    private fun report(stream: Stream, error: AudioOutputError) {
        Log.w(LOG_TAG, "The audio stream stopped: $error", error.cause)
        try {
            // Read before the check: stop() clears running before the app can set another listener.
            val listener = errorListener
            if (stream.running) listener?.onError(error)
        } catch (e: Throwable) {
            Log.e(LOG_TAG, "The audio output error listener threw", e)
        }
    }

    /**
     * Keeps one stream's ring [target] frames ahead of the stream, one burst at a time, and applies
     * pause, resume and flush requests. Lives on that stream's render thread.
     */
    private inner class Feeder(private val stream: Stream, private val handle: Long, granted: AudioStreamFacts) {
        private val channels = granted.channelCount
        private val capacity = stream.native { nativeRingCapacity(handle) }
        private val burst = granted.framesPerBurst.coerceIn(1, capacity / MIN_BURSTS_IN_RING)
        private val target = targetQueuedFrames(burst, capacity)
        private val waitNanos = (burst * NANOS_PER_SECOND / sampleRate / 2).coerceIn(MIN_WAIT_NANOS, MAX_WAIT_NANOS)
        private val buffer = FloatArray(burst * channels)

        /** Whether the renderer is running, so a throw is told apart from a native failure. */
        var inRenderer = false
            private set

        /**
         * Fills the ring to exactly [target] frames, so the stream's next callbacks play rendered
         * audio rather than underrun silence: before it starts, on a resume and after a flush. Renders
         * nothing the ring has no room for; if the room doesn't come, [run] fills the rest later.
         */
        fun prime() {
            var queued = stream.native { nativeQueuedFrames(handle) }
            stream.silence.restarted(primingFrames = target - queued)
            while (queued < target && stream.running) {
                val frames = minOf(burst, target - queued)
                if (!awaitRoom(frames)) break
                renderInto(frames)
                queued += frames
            }
        }

        /**
         * Waits, at most [ROOM_TIMEOUT_NANOS], until the ring has room for [frames] frames, and returns
         * whether it has. It nearly always does at once: only a callback that was copying when a flush
         * dropped its audio holds the room back, until it has copied. A stop ends the wait. If the time
         * runs out, the silence played until [run] has filled the ring may count as an underrun.
         */
        private fun awaitRoom(frames: Int): Boolean {
            val deadline = System.nanoTime() + ROOM_TIMEOUT_NANOS
            while (stream.running && !hasRoom(frames) && System.nanoTime() - deadline < 0) {
                LockSupport.parkNanos(ROOM_WAIT_NANOS)
            }
            return stream.running && hasRoom(frames)
        }

        private fun hasRoom(frames: Int): Boolean = stream.native { nativeFreeFrames(handle) } >= frames

        /**
         * Tops the ring up a burst at a time and publishes the frames read until the stream stops or
         * fails. Returns the stream's error code, or [OBOE_NO_ERROR] when it was stopped.
         */
        fun run(): Int {
            var nextFactsAt = System.nanoTime() + FACTS_REFRESH_NANOS
            var error = pendingError()
            while (stream.running && error == OBOE_NO_ERROR) {
                applyRequests()
                if (stream.pauseApplied) {
                    LockSupport.parkNanos(PAUSED_WAIT_NANOS)
                } else if (stream.native { nativeQueuedFrames(handle) } + burst <= target && hasRoom(burst)) {
                    renderInto(burst)
                } else {
                    LockSupport.parkNanos(waitNanos)
                }
                publishFramesRead()
                if (System.nanoTime() - nextFactsAt >= 0) {
                    publishFacts(stream, handle)
                    // The callbacks still running into a pause may find the ring empty, which is no underrun.
                    if (!stream.pauseApplied) stream.silence.underrunsReported(underruns())
                    stream.silence.warnIfGrowing()
                    nextFactsAt = System.nanoTime() + FACTS_REFRESH_NANOS
                }
                error = pendingError()
            }
            return error
        }

        /** The stream's recorded error, after raising the one a test asked for. */
        fun pendingError(): Int {
            val raise = stream.errorToRaise
            if (raise != OBOE_NO_ERROR) {
                stream.errorToRaise = OBOE_NO_ERROR
                stream.native { nativeRaiseError(handle, raise, stream.errorDelayMillis) }
            }
            return stream.native { nativeStreamError(handle) }
        }

        /** Applies a pending pause or resume, then a pending flush, and wakes whoever asked. */
        private fun applyRequests() {
            val pause = stream.pauseRequested
            if (pause != stream.pauseApplied) {
                if (pause) {
                    stream.silence.underrunsReported(underruns())
                    failNextCallIfAsked(stream, handle)
                    stream.native { nativePause(handle) }
                    // Before whoever asked is woken, so the clock they read is the one that stays.
                    publishFramesRead()
                } else {
                    prime()
                    stream.silence.underrunsIgnored(underruns())
                    startNative(stream, handle)
                }
                stream.pauseApplied = pause
                stream.acknowledge()
            }
            val flushes = stream.flushRequests.get()
            if (flushes != stream.flushesApplied) {
                // A paused stream primes when it resumes.
                if (stream.pauseApplied) stream.native { nativeFlush(handle) } else flushPlaying()
                stream.flushesApplied = flushes
                stream.acknowledge()
            }
        }

        /** Empties the ring and fills it again, leaving out the silence played in between. */
        private fun flushPlaying() {
            stream.silence.underrunsReported(underruns())
            stream.native { nativeFlush(handle) }
            prime()
            stream.silence.underrunsIgnored(underruns())
        }

        private fun publishFramesRead() {
            stream.framesRead = maxOf(stream.framesRead, stream.native { nativeFramesRead(handle) })
        }

        private fun underruns(): Long = stream.native { nativeUnderrunFrames(handle) }

        /**
         * Renders [frames] frames (silence after a short render) and writes them. Callers check
         * [hasRoom] first; only this thread writes, so the room is still there and they all fit.
         */
        private fun renderInto(frames: Int) {
            inRenderer = true
            val written = renderer.render(buffer, frames).coerceIn(0, frames)
            inRenderer = false
            stream.silence.rendered(frames, written)
            if (written < frames) buffer.fill(SILENCE, written * channels, frames * channels)
            val queued = stream.native { nativeWrite(handle, buffer, frames) }
            stream.framesNotQueued += frames - queued
        }
    }

    /** About [HEADROOM_MILLIS] or [HEADROOM_BURSTS] bursts, whichever is more, within the ring. */
    private fun targetQueuedFrames(burst: Int, capacity: Int): Int {
        val forTime = (sampleRate.toLong() * HEADROOM_MILLIS / MILLIS_PER_SECOND).toInt()
        return maxOf(burst * HEADROOM_BURSTS, forTime).coerceAtMost(capacity)
    }

    private fun startNative(stream: Stream, handle: Long) {
        failNextCallIfAsked(stream, handle)
        stream.native { nativeStart(handle) }
    }

    /** Hands [nextCallFailure], if a test set one, to the native call that follows. */
    private fun failNextCallIfAsked(stream: Stream, handle: Long) {
        val failure = nextCallFailure ?: return
        nextCallFailure = null
        stream.native { nativeFailNextCall(handle, failure.result, failure.error, failure.errorDelayMillis) }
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
            channelCount = codes[FACT_CHANNELS],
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
     * A native start or pause that fails with the Oboe code [result], which must be an error. The error
     * callback reports [error] just before that, or [errorDelayMillis] later if that isn't `0`; it reports
     * nothing when [error] is [OBOE_NO_ERROR].
     */
    internal class CallFailure(val result: Int, val error: Int = OBOE_NO_ERROR, val errorDelayMillis: Int = 0)

    /**
     * One stream and its render thread. The stop flag, the requests and the facts live here rather
     * than on the output, so a restart can open a new stream while an old thread is still closing its
     * own, and an old thread only ever writes its own stream.
     */
    private class Stream(val silence: SilenceMeter) {
        @Volatile
        var running = true

        var thread: Thread? = null

        val opened = CountDownLatch(1)

        /** Set before [opened] is released when the stream could not open or start. */
        @Volatile
        var openFailure: Throwable? = null

        /** Why feeding ended, when the stream failed rather than being stopped. */
        @Volatile
        var failure: AudioOutputError? = null

        /** Whether the render thread is still feeding; a request does not wait for one that is not. */
        @Volatile
        var feeding = true

        /** The stream's frames read, published by the render thread; never decreases. */
        @Volatile
        var framesRead = 0L

        /** Render-thread written: rendered frames that did not fit in the ring, which must stay `0`. */
        @Volatile
        var framesNotQueued = 0L

        /** What the platform granted, once the stream has opened; the latency is [latencyMillis]. */
        @Volatile
        var granted: AudioStreamFacts? = null

        @Volatile
        var latencyMillis: Int? = null

        @Volatile
        var pauseRequested = false

        /** Render-thread written: whether the native stream is paused. */
        @Volatile
        var pauseApplied = false

        val flushRequests = AtomicInteger()

        /** Render-thread written: the last flush request applied. */
        @Volatile
        var flushesApplied = 0

        /** Test hook: an Oboe result code for the render thread to raise natively, or [OBOE_NO_ERROR]. */
        @Volatile
        var errorToRaise = OBOE_NO_ERROR

        /** Test hook: how long after that the error is raised; written before [errorToRaise]. */
        @Volatile
        var errorDelayMillis = 0

        /** Render-thread scratch for the native facts call. */
        val factCodes = IntArray(FACT_COUNT)

        /** Render-thread only: the render thread, once recorded as a native caller. */
        var lastNativeCaller: Thread? = null

        private val acknowledgeLock = ReentrantLock()
        private val acknowledged = acknowledgeLock.newCondition()

        /** Wakes callers waiting in [awaitAcknowledged]. */
        fun acknowledge() = acknowledgeLock.withLock { acknowledged.signalAll() }

        /** Waits until [done] holds or [timeoutNanos] pass; an interrupt ends the wait and stays set. */
        fun awaitAcknowledged(timeoutNanos: Long, done: () -> Boolean) {
            acknowledgeLock.withLock {
                var remaining = timeoutNanos
                try {
                    while (!done() && remaining > 0) remaining = acknowledged.awaitNanos(remaining)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }

    private companion object {
        const val THREAD_NAME = "sage-audio-output"
        const val LOG_TAG = "SageAudioOutput"

        /** Where warnings go when the app passes no log of its own. */
        val LOGCAT_LOG: (String) -> Unit = { Log.w(LOG_TAG, it) }

        const val NO_HANDLE = 0L
        const val SILENCE = 0f

        /** Reported as the burst size while no stream is open. */
        const val FRAMES_PER_BURST_BEFORE_OPEN = 256

        const val OPEN_TIMEOUT_MILLIS = 5_000L
        const val THREAD_JOIN_TIMEOUT_MILLIS = 2_000L
        const val PREVIOUS_WORKER_JOIN_TIMEOUT_MILLIS = 2_000L
        const val COMMAND_TIMEOUT_NANOS = 1_000_000_000L

        /** The ring is kept this far ahead of the stream, or [HEADROOM_BURSTS] bursts if more. */
        const val HEADROOM_MILLIS = 10L
        const val HEADROOM_BURSTS = 4
        const val MIN_BURSTS_IN_RING = 4
        const val MILLIS_PER_SECOND = 1_000L
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val MIN_WAIT_NANOS = 250_000L
        const val MAX_WAIT_NANOS = 2_000_000L
        const val PAUSED_WAIT_NANOS = 5_000_000L
        const val ROOM_WAIT_NANOS = 100_000L
        const val ROOM_TIMEOUT_NANOS = 20_000_000L
        const val FACTS_REFRESH_NANOS = 250_000_000L

        // The layout and codes of nativeOpen's config and nativeStreamFacts, shared with audio_engine.h.
        const val FACT_COUNT = 5
        const val FACT_PERFORMANCE = 0
        const val FACT_SHARING = 1
        const val FACT_BURST = 2
        const val FACT_LATENCY = 3
        const val FACT_CHANNELS = 4
        const val PERFORMANCE_LOW_LATENCY = 0
        const val PERFORMANCE_NONE = 1
        const val SHARING_EXCLUSIVE = 0
        const val SHARING_SHARED = 1

        fun AudioPerformanceMode.toCode(): Int =
            if (this == AudioPerformanceMode.LowLatency) PERFORMANCE_LOW_LATENCY else PERFORMANCE_NONE

        fun AudioSharingMode.toCode(): Int =
            if (this == AudioSharingMode.Exclusive) SHARING_EXCLUSIVE else SHARING_SHARED
    }
}
