package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutputError
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pins that no burst whose render began before a flush is left to play after it. The line is a stand-in
 * that keeps every burst until it is flushed; each burst carries its number, counted from 1.
 */
class DesktopFlushTest {
    /** What the line holds: the numbers of the bursts written since it was last flushed. */
    private val kept = mutableListOf<Int>()
    private val renders = AtomicInteger()
    private val lastAsked = CountDownLatch(1)
    private val finish = CountDownLatch(1)
    private val held = CountDownLatch(1)
    private val release = CountDownLatch(1)

    /** Runs inside render number `it`, on the render thread, and returns the frames it wrote. */
    private var onRender: (Int) -> Int = { BURST }

    /** Runs inside the write of burst number `it`, before the line has taken it. */
    private var onWrite: (Int) -> Unit = {}

    // Around the calls to the line of [startIntercepted], on the thread that makes them.
    private var beforeFlush: () -> Unit = {}
    private var afterFlush: () -> Unit = {}

    /** Returns whether the line takes burst number `it`; if not, the write returns `0`. */
    private var beforeWrite: (Int) -> Boolean = { true }

    private val errors = LinkedBlockingQueue<AudioOutputError>()

    @Volatile
    private var renderThread: Thread? = null

    private val output = DesktopAudioOutput(
        sampleRate = SAMPLE_RATE,
        renderer = { buffer, _ ->
            val number = renders.incrementAndGet()
            renderThread = Thread.currentThread()
            if (number == LAST) {
                lastAsked.countDown()
                finish.await()
            }
            buffer.fill(number * STEP)
            onRender(number)
        },
        framesPerBurst = BURST,
    ).also {
        it.lineForFormat = { keepingLine() }
        it.setErrorListener { error -> errors += error }
    }

    @AfterTest
    fun stop() {
        release.countDown()
        finish.countDown()
        output.stop()
    }

    @Test
    fun `a flush from inside the renderer drops the burst being rendered`() {
        onRender = { number ->
            if (number == FLUSHED) output.flush()
            BURST
        }
        output.start()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
    }

    @Test
    fun `a flush from another thread drops the burst being rendered`() {
        holdRender()

        output.flush()
        release.countDown()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
    }

    @Test
    fun `a flush while paused drops the burst being rendered`() {
        holdRender()

        output.pause()
        output.flush()
        output.resume()
        release.countDown()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
    }

    @Test
    fun `a burst a paused line was waiting with is dropped by a flush and is no shortfall`() {
        // Late enough for the line to have been full, and for a full render to have settled the count.
        holdRender(number = STEADY, written = 0)
        output.pause()
        release.countDown()
        awaitRenderThreadWaiting()

        output.flush()
        output.resume()

        assertKeptInTheEnd(STEADY + 1 until LAST)
        assertEquals(0L, output.streamFacts.shortfallFrames, "none of that silence was played")
    }

    @Test
    fun `a flush just before the line takes a burst drops it`() {
        onWrite = { number -> if (number == FLUSHED) output.flush() }
        output.start()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
    }

    @Test
    fun `a dropped burst does not count towards filling the line again`() {
        onRender = { number ->
            if (number == STEADY) output.flush()
            // The first burst after the line is full again. It is silent, which is still normal as long as
            // no full burst came after the line filled; counting the dropped one would make the last one that.
            if (number == STEADY + LINE_BURSTS + 1) 0 else BURST
        }
        output.start()

        assertKeptInTheEnd((STEADY + 1..STEADY + LINE_BURSTS) + SILENT + (STEADY + LINE_BURSTS + 2 until LAST))
        assertEquals(0L, output.streamFacts.shortfallFrames)
    }

    @Test
    fun `a flush still on its way to the line does not empty it of the next burst`() {
        flushOnceTheRenderThreadRanAhead()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
    }

    @Test
    fun `a flush still on its way to a full line does not look like a failed one to the next burst`() {
        val emptied = CountDownLatch(1)
        afterFlush = { emptied.countDown() }
        // Full until the flush reaches the line, which then cuts the waiting write short.
        beforeWrite = { number ->
            val isCutShort = number == FLUSHED + 1 && emptied.count > 0
            if (isCutShort) emptied.await()
            !isCutShort
        }
        flushOnceTheRenderThreadRanAhead()

        assertKeptInTheEnd(FLUSHED + 1 until LAST)
        assertEquals(emptyList(), errors.toList())
    }

    @Test
    fun `a write cut short by a pause that has already ended is tried again`() {
        val attempts = AtomicInteger()
        beforeWrite = { number ->
            val isCutShort = number == FLUSHED && attempts.incrementAndGet() == 1
            if (isCutShort) pauseAndResume()
            !isCutShort
        }
        startIntercepted()

        assertKeptInTheEnd(1 until LAST)
        assertEquals(emptyList(), errors.toList())
    }

    @Test
    fun `a line that takes nothing after a quick pause has still failed`() {
        val attempts = AtomicInteger()
        beforeWrite = { number ->
            if (number == FLUSHED && attempts.incrementAndGet() == 1) pauseAndResume()
            number != FLUSHED
        }
        startIntercepted()

        val error = errors.poll(DEADLINE_SECONDS, TimeUnit.SECONDS)
        assertEquals(AudioOutputError.Kind.StreamFailed, error?.kind)
        assertEquals(2, attempts.get(), "one more try, since the pause may have cut the first one short")
    }

    @Test
    fun `without a flush every burst is kept`() {
        output.start()

        assertKeptInTheEnd(1 until LAST)
    }

    /** Starts the output and returns once render [number] is held, to end on [release] with [written] frames. */
    private fun holdRender(number: Int = FLUSHED, written: Int = BURST) {
        onRender = {
            if (it == number) {
                held.countDown()
                release.await()
                written
            } else {
                BURST
            }
        }
        output.start()
        assertTrue(held.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "render $number was reached")
    }

    private fun pauseAndResume() {
        output.pause()
        output.resume()
    }

    /**
     * Flushes during render [FLUSHED] and holds that flush just before it reaches the line, until the
     * render thread has gone as far as it can: that burst is dropped, and it waits for something.
     */
    private fun flushOnceTheRenderThreadRanAhead() {
        val left = CountDownLatch(1)
        beforeFlush = {
            if (Thread.currentThread() !== renderThread && left.count > 0) {
                release.countDown()
                assertTrue(left.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the held render ended")
                awaitRenderThread("waits") { it.state == Thread.State.WAITING }
            }
        }
        onRender = { number ->
            if (number == FLUSHED) {
                held.countDown()
                release.await()
                left.countDown()
            }
            BURST
        }
        startIntercepted()
        assertTrue(held.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "render $FLUSHED was reached")
        output.flush()
    }

    /** Starts the output on a [keepingLine] with [beforeFlush], [afterFlush] and [beforeWrite] around it. */
    private fun startIntercepted() {
        output.lineForFormat = {
            val line = keepingLine()
            Proxy.newProxyInstance(
                SourceDataLine::class.java.classLoader,
                arrayOf(SourceDataLine::class.java),
            ) { _, method, args ->
                if (method.name == "flush") beforeFlush()
                val isTaken = method.name != "write" || beforeWrite(numberOf(args[0] as ByteArray, args[1] as Int))
                val result = if (isTaken) method.invoke(line, *args.orEmpty()) else 0
                if (method.name == "flush") afterFlush()
                result
            } as SourceDataLine
        }
        output.start()
    }

    /** The render thread has left the renderer and waits for the pause to end. */
    private fun awaitRenderThreadWaiting() = awaitRenderThread("waits out the pause") { thread ->
        thread.stackTrace.any { it.methodName == "awaitPlaying" }
    }

    private fun awaitRenderThread(what: String, condition: (Thread) -> Boolean) {
        val thread = checkNotNull(renderThread)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
        while (!condition(thread) && System.nanoTime() - deadline < 0) Thread.sleep(1)
        assertTrue(condition(thread), "the render thread $what")
    }

    /** Waits for the last render, which is never written, and checks what the line holds by then. */
    private fun assertKeptInTheEnd(bursts: Iterable<Int>) {
        assertTrue(lastAsked.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the output went on rendering")
        assertEquals(bursts.toList(), synchronized(kept) { kept.toList() })
    }

    /** Takes a burst whole and at once, and keeps its number; one that is all silence is [SILENT]. */
    private fun write(bytes: ByteArray, offset: Int, length: Int): Int {
        val number = numberOf(bytes, offset)
        onWrite(number)
        synchronized(kept) { kept += number }
        return length
    }

    /** The number of the burst at [offset], from its first sample. */
    private fun numberOf(bytes: ByteArray, offset: Int): Int {
        val sample = (bytes[offset + 1].toInt() shl Byte.SIZE_BITS) or (bytes[offset].toInt() and 0xFF)
        return (sample / (STEP * Short.MAX_VALUE)).roundToInt()
    }

    private fun keepingLine(): SourceDataLine = Proxy.newProxyInstance(
        SourceDataLine::class.java.classLoader,
        arrayOf(SourceDataLine::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "open", "start", "stop", "close" -> null
            "flush" -> synchronized(kept) { kept.clear() }
            "isOpen" -> true
            "getLongFramePosition" -> 0L
            "getBufferSize" -> LINE_BURSTS * BURST * BYTES_PER_FRAME
            "write" -> write(args[0] as ByteArray, args[1] as Int, args[2] as Int)
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args[0]
            "toString" -> "KeepingLine"
            else -> throw UnsupportedOperationException("KeepingLine does not support ${method.name}")
        }
    } as SourceDataLine

    private companion object {
        /** A frame is a millisecond, so a burst lasts 100 ms. */
        const val SAMPLE_RATE = 1_000
        const val BURST = 100
        const val LINE_BURSTS = 4
        const val BYTES_PER_FRAME = 2

        /** The sample value of burst 1; every later burst is one step louder. */
        const val STEP = 0.01f
        const val SILENT = 0

        /** The render a flush meets, and one that comes after the line was full and a full render more. */
        const val FLUSHED = 3
        const val STEADY = LINE_BURSTS + 3

        /** The render that waits for the end of the test. */
        const val LAST = STEADY + LINE_BURSTS + 3
        const val DEADLINE_SECONDS = 10L
    }
}
