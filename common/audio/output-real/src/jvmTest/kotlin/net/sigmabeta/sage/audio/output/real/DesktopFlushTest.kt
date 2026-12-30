package net.sigmabeta.sage.audio.output.real

import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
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
    ).also { it.lineForFormat = { keepingLine() } }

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
            // One full burst after the flush, then the short ones that are normal until the line is full.
            if (number in STEADY + 2..STEADY + LINE_BURSTS) 0 else BURST
        }
        output.start()

        val silent = List(LINE_BURSTS - 1) { SILENT }
        assertKeptInTheEnd(listOf(STEADY + 1) + silent + (STEADY + LINE_BURSTS + 1 until LAST))
        assertEquals(0L, output.streamFacts.shortfallFrames)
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

    /** The render thread has left the renderer and waits for the pause to end. */
    private fun awaitRenderThreadWaiting() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
        while (!isWaitingForPlay() && System.nanoTime() - deadline < 0) Thread.sleep(1)
        assertTrue(isWaitingForPlay(), "the render thread waits out the pause")
    }

    private fun isWaitingForPlay(): Boolean = renderThread?.stackTrace.orEmpty().any { it.methodName == "awaitPlaying" }

    /** Waits for the last render, which is never written, and checks what the line holds by then. */
    private fun assertKeptInTheEnd(bursts: Iterable<Int>) {
        assertTrue(lastAsked.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the output went on rendering")
        assertEquals(bursts.toList(), synchronized(kept) { kept.toList() })
    }

    /** Takes a burst whole and at once, and keeps its number; one that is all silence is [SILENT]. */
    private fun write(bytes: ByteArray, offset: Int, length: Int): Int {
        val sample = (bytes[offset + 1].toInt() shl Byte.SIZE_BITS) or (bytes[offset].toInt() and 0xFF)
        val number = (sample / (STEP * Short.MAX_VALUE)).roundToInt()
        onWrite(number)
        synchronized(kept) { kept += number }
        return length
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
