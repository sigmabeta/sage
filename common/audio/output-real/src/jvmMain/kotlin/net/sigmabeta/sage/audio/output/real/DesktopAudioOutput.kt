package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioOutputErrorListener
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Line
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.withLock
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * The desktop [AudioOutput]: a [SourceDataLine] at [sampleRate], interleaved signed 16-bit
 * little-endian PCM with [AudioStreamOptions.channelCount] channels (mono by default), fed by a
 * dedicated render thread.
 *
 * [start] opens and starts the line and hands rendering to that thread; [stop] stops and flushes
 * the line, joins the thread and closes the line. Neither call does the rendering on the caller's
 * thread. [pause] stops the line and parks the thread with the line's buffer kept; [resume] starts
 * it again; [flush] discards the line's buffer and the burst being rendered or written.
 *
 * [framesPlayed] is the line's own frame position (plus the frames played by earlier lines), so it
 * counts frames the device has played, not frames written into its buffer. A short render is padded
 * with silence and the whole window is written, so the clock counts that silence too.
 *
 * Of [options] it honours the channel count and [AudioStreamOptions.lineBufferFrames] (default four
 * bursts); `javax.sound` has no performance or sharing mode, usage, content type or resampler switch,
 * so those are ignored.
 *
 * [start] throws [IllegalStateException] when the line cannot open or start, and waits, bounded, for
 * the render thread of the previous line before starting another, so the renderer is never called
 * from two threads at once. An exception from the renderer, or a line that fails or closes under the
 * render thread, is logged to `System.err`; the thread stops feeding the line and tells the
 * [AudioOutputErrorListener].
 *
 * The silence added after short renders counts in [AudioStreamFacts.shortfallFrames], and a warning
 * goes to `System.err` when it keeps growing. `javax.sound` does not report a line that ran empty, so
 * [AudioStreamFacts.underrunFrames] is always `null`.
 *
 * The app's `log` gets that warning instead when the constructor is given one, on a short-lived thread
 * of its own, never on the render thread. It may block, throw or call this output without holding up
 * the rendering, [stop] or a restart. Warnings reach it one at a time and in order, and one may still
 * arrive after [stop] has returned. While it is busy only the latest warning waits, and then says how
 * many it replaced; a `log` that never returns gets no more, and nothing goes to `System.err` instead. A
 * warning no thread could be started for waits for the next one, and one from just before the process
 * exits may be lost. The counts in [streamFacts] show the silence of the open stream regardless. What
 * the `log` throws goes to `System.err`. Errors never go to it.
 */
class DesktopAudioOutput(
    override val sampleRate: Int,
    private val renderer: AudioRenderer,
    private val framesPerBurst: Int = DEFAULT_FRAMES_PER_BURST,
    private val options: AudioStreamOptions = AudioStreamOptions(),
    log: (String) -> Unit = STDERR_LOG,
) : AudioOutput {
    private val channelCount = options.channelCount
    private val bytesPerFrame = BYTES_PER_SAMPLE * channelCount
    private val lineBufferFrames = options.lineBufferFrames ?: (framesPerBurst * LINE_BUFFER_BURSTS)

    private val lock = ReentrantLock()
    private var activeStream: Stream? = null

    /** Frames played by lines this output has already stopped. */
    private var baseFramesPlayed = 0L

    /** The frozen clock while no line is open. */
    private var stoppedFramesPlayed = 0L

    /** The highest clock reported, so a line whose position steps back cannot move it backwards. */
    private var reportedFramesPlayed = 0L

    /** The render thread of the last stopped line, which [start] waits for before starting another. */
    private var previousWorker: Thread? = null

    @Volatile
    private var errorListener: AudioOutputErrorListener? = null

    /** Test hook: where [start] gets its line, so a test needs no audio hardware. */
    internal var lineForFormat: (AudioFormat) -> SourceDataLine = AudioSystem::getSourceDataLine

    /** Test hook: the time the warning about a renderer that runs short is limited by. */
    internal var timeSource: TimeSource = TimeSource.Monotonic

    /** Test hook: where that warning goes. Called on the render thread, which only the platform's log may use. */
    internal var warn: (String) -> Unit = if (log === STDERR_LOG) log else WarningHandOff(log, STDERR_LOG)::warn

    override val framesPlayed: Long
        get() = lock.withLock { currentFramesPlayed() }

    override val streamFacts: AudioStreamFacts
        get() = lock.withLock {
            val stream = activeStream
            AudioStreamFacts(
                performanceMode = AudioPerformanceMode.None,
                sharingMode = AudioSharingMode.Shared,
                framesPerBurst = framesPerBurst,
                latencyMillis = stream?.line?.let {
                    it.bufferSize * MILLIS_PER_SECOND / (bytesPerFrame * sampleRate)
                },
                channelCount = channelCount,
                shortfallFrames = stream?.shortfallFrames ?: 0L,
                // A line that starved says nothing about it.
                underrunFrames = null,
            )
        }

    /** Must hold [lock]. */
    private fun currentFramesPlayed(): Long {
        val stream = activeStream
        val position = if (stream == null) stoppedFramesPlayed else baseFramesPlayed + stream.line.longFramePosition
        reportedFramesPlayed = maxOf(reportedFramesPlayed, position)
        return reportedFramesPlayed
    }

    override fun start() {
        lock.withLock {
            if (activeStream != null) return
            awaitPreviousWorker()
            val line = openLine()
            val stream = Stream(line, line.bufferSize / bytesPerFrame, SilenceMeter(sampleRate, timeSource, warn))
            val worker = Thread({ renderLoop(stream) }, THREAD_NAME)
            worker.isDaemon = true
            stream.thread = worker
            activeStream = stream
            worker.start()
        }
    }

    /**
     * Waits, bounded, for the render thread of the last stopped line, so a restart never overlaps a
     * renderer that a slow [stop] left running. Throws if it is still running; an interrupt stays
     * set on the calling thread.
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
     * Opens and starts a line in this output's format, or throws [IllegalStateException] with the
     * platform's exception as the cause. A line that opened but could not start is closed again.
     */
    private fun openLine(): SourceDataLine {
        val format = AudioFormat(sampleRate.toFloat(), BITS_PER_SAMPLE, channelCount, SIGNED, LITTLE_ENDIAN)
        var line: SourceDataLine? = null
        val failure: Exception? = try {
            line = lineForFormat(format)
            line.open(format, lineBufferFrames * bytesPerFrame)
            line.start()
            null
        } catch (e: LineUnavailableException) {
            e
        } catch (e: IllegalArgumentException) {
            e
        } catch (e: SecurityException) {
            e
        }
        if (failure != null) {
            line?.close()
            throw IllegalStateException("Could not start the audio output", failure)
        }
        return checkNotNull(line)
    }

    override fun stop() {
        val stopping = detachStream() ?: return
        val worker = stopping.thread
        if (worker !== null && worker !== Thread.currentThread()) {
            worker.join(THREAD_JOIN_TIMEOUT_MILLIS)
        }
        stopping.line.flush()
        stopping.line.close()
    }

    /**
     * Takes the live stream out of [activeStream] under the lock, freezes the clock, wakes a paused
     * render thread and stops the line so a blocked write returns. The caller owns joining and
     * closing.
     */
    private fun detachStream(): Stream? = lock.withLock {
        val stream = activeStream ?: return@withLock null
        stoppedFramesPlayed = currentFramesPlayed()
        activeStream = null
        stream.end()
        previousWorker = stream.thread
        baseFramesPlayed = stoppedFramesPlayed
        stream.line.stop()
        // Unblocks a write into a paused line, which stop() alone may leave waiting for space.
        stream.line.flush()
        stream
    }

    override fun pause() {
        lock.withLock {
            val stream = activeStream ?: return
            if (stream.paused) return
            // Paused first, so a write that the stop cuts short sees why and waits.
            stream.paused = true
            stream.line.stop()
        }
    }

    override fun resume() {
        lock.withLock {
            val stream = activeStream ?: return
            if (!stream.paused) return
            stream.line.start()
            stream.resume()
        }
    }

    override fun flush() {
        lock.withLock {
            activeStream?.flush()
        }
    }

    override fun setErrorListener(listener: AudioOutputErrorListener?) {
        errorListener = listener
    }

    /** Test hook: closes the line under the render thread, as a device that goes away does. */
    internal fun closeLineForTest() {
        lock.withLock { activeStream?.line?.close() }
    }

    /**
     * Renders and writes one burst at a time until the stream stops, waiting while it is paused.
     * Anything thrown here (a renderer exception included), or a line that fails while the stream
     * is running, is logged and ends the loop: the line keeps playing what it holds and then
     * starves, the listener hears why, and nothing reaches the thread's uncaught-exception handler.
     */
    // A line can fail with any unchecked exception, and none may reach the uncaught-exception handler.
    @Suppress("TooGenericExceptionCaught")
    private fun renderLoop(stream: Stream) {
        val error = try {
            feed(stream)
        } catch (e: Throwable) {
            // A stop closes the line under the writer; only a running stream has failed.
            if (stream.running) classifyLineFailure(stream.line, e) else null
        }
        if (error != null && stream.running) report(stream, error)
    }

    /** Feeds the line until the stream stops or fails, and returns why it failed, if it did. */
    private fun feed(stream: Stream): AudioOutputError? {
        val samples = FloatArray(framesPerBurst * channelCount)
        val bytes = ByteArray(framesPerBurst * bytesPerFrame)
        var outcome = WriteOutcome.Written
        var rendererFailure: Throwable? = null
        while (outcome.goesOn && stream.awaitPlaying()) {
            // Before the render, so a flush during it drops what it renders.
            val flushes = stream.awaitFlushes()
            // The renderer is consumer code, so any Throwable from it must end this thread quietly.
            val rendered = runCatching { renderer.render(samples, framesPerBurst) }
            rendererFailure = rendered.exceptionOrNull()
            if (rendererFailure != null) break
            val written = rendered.getOrDefault(0).coerceIn(0, framesPerBurst)
            val resumes = stream.resumes
            if (written < framesPerBurst) samples.fill(SILENCE, written * channelCount, samples.size)
            encode(samples, bytes)
            outcome = writeFully(stream, bytes, flushes)
            // A dropped burst plays no silence and does nothing to fill the line.
            if (outcome == WriteOutcome.Written) stream.recordRender(framesPerBurst, written, flushes, resumes)
        }
        return when {
            rendererFailure != null ->
                AudioOutputError(AudioOutputError.Kind.RendererFailed, "The renderer threw", rendererFailure)

            outcome == WriteOutcome.Failed -> classifyLineFailure(stream.line, cause = null)

            else -> null
        }
    }

    // A listener is consumer code too: what it throws is logged, never left to kill this thread.
    @Suppress("TooGenericExceptionCaught")
    private fun report(stream: Stream, error: AudioOutputError) {
        System.err.println(
            "$THREAD_NAME: the render thread stopped feeding the line: $error\n" +
                (error.cause?.stackTraceToString() ?: ""),
        )
        try {
            // Read before the check: stop() clears running before the app can set another listener.
            val listener = errorListener
            if (stream.running) listener?.onError(error)
        } catch (e: Throwable) {
            System.err.println("$THREAD_NAME: the error listener threw\n${e.stackTraceToString()}")
        }
    }

    /** Converts interleaved floats into interleaved signed 16-bit little-endian PCM. */
    private fun encode(samples: FloatArray, target: ByteArray) {
        for (index in samples.indices) {
            val value = (samples[index].coerceIn(MIN_SAMPLE, MAX_SAMPLE) * Short.MAX_VALUE)
                .roundToInt()
                .toShort()
                .toInt()
            target[index * BYTES_PER_SAMPLE] = (value and BYTE_MASK).toByte()
            target[index * BYTES_PER_SAMPLE + HIGH_BYTE_OFFSET] = ((value shr BITS_PER_BYTE) and BYTE_MASK).toByte()
        }
    }

    /**
     * Writes every byte of one burst, waiting out a pause. A [flush] after the first [flushes] ones
     * drops the burst; a stop, or a line that stops taking audio while playing, ends the loop.
     */
    private fun writeFully(stream: Stream, bytes: ByteArray, flushes: Int): WriteOutcome {
        var offset = 0
        var outcome = WriteOutcome.Written
        while (offset < bytes.size && outcome == WriteOutcome.Written) {
            outcome = when {
                !stream.awaitPlaying() -> WriteOutcome.Stopped

                stream.flushes != flushes -> WriteOutcome.Flushed

                else -> {
                    val resumes = stream.resumes
                    val written = writeSome(stream, bytes, offset)
                    offset += written
                    when {
                        // The next pass waits, tries again or drops the rest.
                        written > 0 || stream.hasCutShort(flushes, resumes) -> WriteOutcome.Written

                        stream.running -> WriteOutcome.Failed

                        else -> WriteOutcome.Stopped
                    }
                }
            }
        }
        if (outcome == WriteOutcome.Written && stream.flushes != flushes) outcome = WriteOutcome.Flushed
        // A write that raced the flush may have reached the line after it was emptied, and may have played
        // for an instant. Only this thread writes, so all the line can hold now is this burst.
        if (outcome == WriteOutcome.Flushed && offset > 0) stream.line.flush()
        return outcome
    }

    /** One blocking write; `0` when [stop] closed the line under it. */
    private fun writeSome(stream: Stream, bytes: ByteArray, offset: Int): Int = try {
        stream.line.write(bytes, offset, bytes.size - offset).coerceAtLeast(0)
    } catch (e: IllegalStateException) {
        // stop() closes the line from another thread; that ends the loop, not the process.
        if (stream.running) throw e
        0
    }

    /** How one burst's write ended, and whether the next burst follows. */
    private enum class WriteOutcome(val goesOn: Boolean) {
        Written(true),
        Flushed(true),
        Stopped(false),
        Failed(false),
    }

    /**
     * One opened line and its render thread. The stop and pause flags live here rather than on the
     * output so a restart can open a new stream while the old thread is still winding down.
     */
    private class Stream(
        val line: SourceDataLine,
        private val bufferFrames: Int,
        private val silence: SilenceMeter,
    ) {
        private val pauseLock = ReentrantLock()
        private val playing = pauseLock.newCondition()

        @Volatile
        var running = true
            private set

        @Volatile
        var paused = false

        /** Held while a flush is counted and reaches the line, and never during a render or a write. */
        private val flushLock = ReentrantLock()

        /** How many times [flush] has run on this stream; the writer drops its burst when it moves. */
        @Volatile
        var flushes = 0
            private set

        var thread: Thread? = null

        /** How many times [resume] has run on this stream. */
        @Volatile
        var resumes = 0
            private set

        // Render-thread only: the flushes and resumes [silence] has heard about.
        private var recordedFlushes = 0
        private var recordedResumes = 0

        init {
            silence.restarted(primingFrames = bufferFrames)
        }

        val shortfallFrames: Long
            get() = silence.shortfallFrames

        /**
         * Counts one render whose burst the line has taken, on the render thread. An empty line takes
         * [bufferFrames] back to back before it plays in step, so a start and a flush prime that much; a
         * resume plays on from what the line kept.
         *
         * [flushesBefore] is [flushes] when the render began: a later flush applies to the next burst.
         * [resumesAfter] is [resumes] when it ended: a resume during the render already applies to it.
         */
        fun recordRender(frames: Int, written: Int, flushesBefore: Int, resumesAfter: Int) {
            if (flushesBefore != recordedFlushes) {
                silence.restarted(primingFrames = bufferFrames)
            } else if (resumesAfter != recordedResumes) {
                silence.restarted(primingFrames = 0)
            }
            recordedFlushes = flushesBefore
            recordedResumes = resumesAfter
            silence.rendered(frames, written)
            silence.warnIfGrowing()
        }

        /** Waits while paused; returns whether the stream is still running. */
        fun awaitPlaying(): Boolean = pauseLock.withLock {
            while (paused && running) playing.await()
            running
        }

        /** Counts a flush first, so the render thread drops the burst it is rendering or writing. */
        fun flush() = flushLock.withLock {
            flushes++
            line.flush()
        }

        /**
         * [flushes], for a render about to begin. A flush that is counted but has not emptied the line yet
         * is waited for: it would otherwise take the coming burst with it, or cut its write short.
         */
        fun awaitFlushes(): Int = flushLock.withLock { flushes }

        /**
         * Whether a pause or a flush explains a write that took nothing. [flushesBefore] and
         * [resumesBefore] are the counts before it: a pause may already have ended again.
         */
        fun hasCutShort(flushesBefore: Int, resumesBefore: Int): Boolean =
            paused || flushes != flushesBefore || resumes != resumesBefore

        fun resume() = pauseLock.withLock {
            resumes++
            paused = false
            playing.signalAll()
        }

        fun end() = pauseLock.withLock {
            running = false
            playing.signalAll()
        }
    }

    private companion object {
        const val DEFAULT_FRAMES_PER_BURST = 512
        const val BITS_PER_SAMPLE = 16
        const val BYTES_PER_SAMPLE = 2
        const val BITS_PER_BYTE = 8
        const val HIGH_BYTE_OFFSET = 1
        const val BYTE_MASK = 0xFF
        const val LINE_BUFFER_BURSTS = 4
        const val MILLIS_PER_SECOND = 1_000
        const val THREAD_JOIN_TIMEOUT_MILLIS = 2_000L
        const val PREVIOUS_WORKER_JOIN_TIMEOUT_MILLIS = 2_000L
        const val THREAD_NAME = "sage-audio-output"

        /** Where warnings go when the app passes no log of its own. */
        val STDERR_LOG: (String) -> Unit = { System.err.println("$THREAD_NAME: $it") }

        const val SILENCE = 0f
        const val MIN_SAMPLE = -1.0f
        const val MAX_SAMPLE = 1.0f
        const val SIGNED = true
        const val LITTLE_ENDIAN = false
    }
}

/**
 * Says why a running stream's [line] stopped taking audio: a line that closed under it is a
 * disconnect; one that stayed open failed for another reason.
 *
 * A close from another thread (a lost device, or the test hook) cuts the writer short before the line
 * reports itself closed, so a line that still reads open is watched for up to [graceNanos] before it
 * counts as a stream failure. Only the failure path waits, and never longer than that.
 */
internal fun classifyLineFailure(
    line: Line,
    cause: Throwable?,
    graceNanos: Long = LINE_CLOSE_GRACE_NANOS,
): AudioOutputError {
    val deadline = System.nanoTime() + graceNanos
    var waiting = true
    while (waiting && line.isOpen && System.nanoTime() - deadline < 0) {
        try {
            Thread.sleep(LINE_CLOSE_POLL_MILLIS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            waiting = false
        }
    }
    return if (line.isOpen) {
        AudioOutputError(AudioOutputError.Kind.StreamFailed, "The line stopped taking audio", cause)
    } else {
        AudioOutputError(AudioOutputError.Kind.Disconnected, "The line closed", cause)
    }
}

/** How long a failed line that still reads open gets to finish closing; see [classifyLineFailure]. */
internal const val LINE_CLOSE_GRACE_NANOS = 250_000_000L

private const val LINE_CLOSE_POLL_MILLIS = 2L
