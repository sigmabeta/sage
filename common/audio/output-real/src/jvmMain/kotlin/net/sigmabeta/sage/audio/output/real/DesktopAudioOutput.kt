package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * The desktop [AudioOutput]: a [SourceDataLine] at [sampleRate], mono signed 16-bit little-endian
 * PCM, fed by a dedicated render thread.
 *
 * [start] opens and starts the line and hands rendering to that thread; [stop] stops and flushes
 * the line, joins the thread and closes the line. Neither call does the rendering on the caller's
 * thread.
 *
 * [framesPlayed] is the line's own frame position (plus the frames played by earlier lines), so it
 * counts frames the device has played, not frames written into its buffer. A short render is padded
 * with silence and the whole window is written, so the clock counts that silence too.
 *
 * [start] throws [IllegalStateException] when the line cannot open or start, and waits, bounded, for
 * the render thread of the previous line before starting another, so the renderer is never called
 * from two threads at once. An exception from the renderer is caught and logged to `System.err` on
 * the render thread, which then stops feeding the line.
 */
class DesktopAudioOutput(
    override val sampleRate: Int,
    private val renderer: AudioRenderer,
    private val framesPerBurst: Int = DEFAULT_FRAMES_PER_BURST,
) : AudioOutput {
    private val lock = ReentrantLock()
    private var activeStream: Stream? = null

    /** Frames played by lines this output has already stopped. */
    private var baseFramesPlayed = 0L

    /** The frozen clock while no line is open. */
    private var stoppedFramesPlayed = 0L

    /** The render thread of the last stopped line, which [start] waits for before starting another. */
    private var previousWorker: Thread? = null

    override val framesPlayed: Long
        get() = lock.withLock {
            val stream = activeStream
            if (stream == null) stoppedFramesPlayed else baseFramesPlayed + stream.line.longFramePosition
        }

    override val streamFacts: AudioStreamFacts
        get() = lock.withLock {
            val line = activeStream?.line
            AudioStreamFacts(
                performanceMode = AudioPerformanceMode.None,
                sharingMode = AudioSharingMode.Shared,
                framesPerBurst = framesPerBurst,
                latencyMillis = line?.let {
                    it.bufferSize * MILLIS_PER_SECOND / (BYTES_PER_FRAME * sampleRate)
                },
            )
        }

    override fun start() {
        lock.withLock {
            if (activeStream != null) return
            awaitPreviousWorker()
            val stream = Stream(openLine())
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
        val format = AudioFormat(sampleRate.toFloat(), BITS_PER_SAMPLE, CHANNELS, SIGNED, LITTLE_ENDIAN)
        var line: SourceDataLine? = null
        val failure: Exception? = try {
            line = AudioSystem.getSourceDataLine(format)
            line.open(format, framesPerBurst * BYTES_PER_FRAME * LINE_BUFFER_BURSTS)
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
     * Takes the live stream out of [activeStream] under the lock, freezes the clock and stops the
     * line so a blocked write returns. The caller owns joining and closing.
     */
    private fun detachStream(): Stream? = lock.withLock {
        val stream = activeStream ?: return@withLock null
        activeStream = null
        stream.running = false
        previousWorker = stream.thread
        stoppedFramesPlayed = baseFramesPlayed + stream.line.longFramePosition
        baseFramesPlayed = stoppedFramesPlayed
        stream.line.stop()
        stream
    }

    /**
     * Renders and writes one burst at a time until the stream stops. Anything thrown here (a
     * renderer exception included) is logged and ends the loop: the line keeps playing what it
     * holds and then starves, and nothing reaches the thread's uncaught-exception handler.
     */
    // The renderer is consumer code, so any Throwable from it must end this thread quietly.
    @Suppress("TooGenericExceptionCaught")
    private fun renderLoop(stream: Stream) {
        val samples = FloatArray(framesPerBurst)
        val bytes = ByteArray(framesPerBurst * BYTES_PER_FRAME)
        try {
            var writing = true
            while (writing && stream.running) {
                val written = renderer.render(samples, framesPerBurst).coerceIn(0, framesPerBurst)
                if (written < framesPerBurst) samples.fill(SILENCE, written, framesPerBurst)
                encode(samples, bytes)
                writing = writeFully(stream, bytes)
            }
        } catch (e: Throwable) {
            System.err.println(
                "$THREAD_NAME: the render thread failed and stopped feeding the line\n${e.stackTraceToString()}",
            )
        }
    }

    /** Converts one mono float per entry into signed 16-bit little-endian PCM. */
    private fun encode(samples: FloatArray, target: ByteArray) {
        for (index in 0 until framesPerBurst) {
            val value = (samples[index].coerceIn(MIN_SAMPLE, MAX_SAMPLE) * Short.MAX_VALUE)
                .roundToInt()
                .toShort()
                .toInt()
            target[index * BYTES_PER_FRAME] = (value and BYTE_MASK).toByte()
            target[index * BYTES_PER_FRAME + LOW_BYTE_OFFSET] = ((value shr BITS_PER_BYTE) and BYTE_MASK).toByte()
        }
    }

    /** Writes every byte or reports that the loop should end. */
    private fun writeFully(stream: Stream, bytes: ByteArray): Boolean {
        var offset = 0
        while (offset < bytes.size) {
            val written = try {
                stream.line.write(bytes, offset, bytes.size - offset)
            } catch (e: IllegalStateException) {
                // stop() closes the line from another thread; that ends the loop, not the process.
                if (stream.running) throw e
                0
            }
            if (written <= 0) return false
            offset += written
        }
        return true
    }

    /**
     * One opened line and its render thread. The stop flag lives here rather than on the output so a
     * restart can open a new stream while the old thread is still winding down.
     */
    private class Stream(val line: SourceDataLine) {
        @Volatile
        var running = true
        var thread: Thread? = null
    }

    private companion object {
        const val DEFAULT_FRAMES_PER_BURST = 512
        const val BITS_PER_SAMPLE = 16
        const val CHANNELS = 1
        const val BYTES_PER_FRAME = 2
        const val BITS_PER_BYTE = 8
        const val LOW_BYTE_OFFSET = 1
        const val BYTE_MASK = 0xFF
        const val LINE_BUFFER_BURSTS = 4
        const val MILLIS_PER_SECOND = 1_000
        const val THREAD_JOIN_TIMEOUT_MILLIS = 2_000L
        const val PREVIOUS_WORKER_JOIN_TIMEOUT_MILLIS = 2_000L
        const val THREAD_NAME = "sage-audio-output"
        const val SILENCE = 0f
        const val MIN_SAMPLE = -1.0f
        const val MAX_SAMPLE = 1.0f
        const val SIGNED = true
        const val LITTLE_ENDIAN = false
    }
}
