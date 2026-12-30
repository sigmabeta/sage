package net.sigmabeta.sage.audio.output.real

import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.sigmabeta.sage.audio.output.AudioContentType
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import net.sigmabeta.sage.audio.output.AudioUsage
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Opens a real Oboe stream on the device, plays a quiet 440 Hz sine and reports the stream facts
 * the platform granted, through logcat and the instrumentation status (so `am instrument -r` and
 * the Gradle run carry the numbers).
 */
@RunWith(AndroidJUnit4::class)
class AndroidAudioOutputDeviceTest {
    @Test
    fun playsASineThenFreezesAndResumesTheClock() {
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE, sine)
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            SystemClock.sleep(PLAY_MILLIS)
            report(output.streamFacts)

            val beforeStop = output.framesPlayed
            assertTrue(beforeStop > 0L, "framesPlayed advanced while playing: $beforeStop")

            output.stop()
            val frozen = output.framesPlayed
            assertTrue(frozen >= beforeStop, "framesPlayed never moves backwards: $beforeStop then $frozen")
            SystemClock.sleep(FROZEN_CHECK_MILLIS)
            assertEquals(frozen, output.framesPlayed, "framesPlayed is frozen while stopped")

            output.start()
            awaitFramesPlayed(output) { it > frozen }
            output.stop()

            assertTrue(sine.renderedFrames > 0L, "the renderer was called")
            assertEquals(
                setOf(RENDER_THREAD_NAME),
                output.nativeCallerThreads,
                "every native call came from the render thread",
            )
        } finally {
            output.stop()
        }
    }

    @Test
    fun aThrowingRendererStopsFeedingWithoutCrashing() {
        val armed = AtomicBoolean(false)
        val failures = AtomicInteger()
        val uncaught = AtomicReference<Throwable?>(null)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            if (armed.get()) {
                failures.incrementAndGet()
                error("renderer failure for the test")
            }
            sine.render(buffer, frames)
        }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            armed.set(true)
            awaitCondition { failures.get() > 0 }
            SystemClock.sleep(SETTLE_MILLIS)
            val stalled = output.framesPlayed
            SystemClock.sleep(FROZEN_CHECK_MILLIS)

            assertEquals(1, failures.get(), "the render thread stopped feeding after the renderer threw")
            assertEquals(stalled, output.framesPlayed, "the clock stops once the stream winds down")
            assertNull(uncaught.get(), "the renderer's exception reached the uncaught-exception handler")

            armed.set(false)
            output.stop()
            output.start()
            awaitFramesPlayed(output) { it > stalled }
        } finally {
            output.stop()
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    @Test
    fun aRestartNeverOverlapsARenderThreadAnAbandonedStartLeftRunning() {
        val release = CountDownLatch(1)
        val rendering = AtomicInteger()
        val maxRendering = AtomicInteger()
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            maxRendering.accumulateAndGet(rendering.incrementAndGet(), ::maxOf)
            release.await()
            val written = sine.render(buffer, frames)
            rendering.decrementAndGet()
            written
        }
        try {
            // The renderer blocks while priming, so the open times out and start() abandons it.
            assertFailsWith<IllegalStateException> { output.start() }
            // The abandoned render thread is still in the renderer: no second one may start.
            assertFailsWith<IllegalStateException> { output.start() }

            release.countDown()
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            output.stop()
            assertEquals(1, maxRendering.get(), "the renderer ran on one thread at a time")
        } finally {
            release.countDown()
            output.stop()
        }
    }

    @Test
    fun theDefaultsAskForAMonoLowLatencyExclusiveStream() {
        val output = AndroidAudioOutput(SAMPLE_RATE, SineRenderer(SAMPLE_RATE, TONE_HZ))

        val facts = output.streamFacts
        assertEquals(AudioPerformanceMode.LowLatency, facts.performanceMode)
        assertEquals(AudioSharingMode.Exclusive, facts.sharingMode)
        assertEquals(FRAMES_PER_BURST_BEFORE_OPEN, facts.framesPerBurst)
        assertNull(facts.latencyMillis)
        assertEquals(1, facts.channelCount)
    }

    @Test
    fun playsAStereoSineWithInterleavedFrames() {
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ, channels = 2)
        val output = AndroidAudioOutput(SAMPLE_RATE, AudioStreamOptions(channelCount = AudioStreamOptions.STEREO), sine)
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            SystemClock.sleep(PLAY_MILLIS)
            report(output.streamFacts)

            assertEquals(2, output.streamFacts.channelCount)
            assertTrue(sine.largestBuffer >= 2 * sine.largestRequest, "the buffer holds two samples a frame")
            output.stop()
            assertEquals(setOf(RENDER_THREAD_NAME), output.nativeCallerThreads)
        } finally {
            output.stop()
        }
    }

    @Test
    fun everyOpenOptionOpensAndPlays() {
        val cases = listOf(
            AudioStreamOptions(performanceMode = AudioPerformanceMode.None),
            AudioStreamOptions(sharingMode = AudioSharingMode.Shared),
            AudioStreamOptions(usage = AudioUsage.Game, contentType = AudioContentType.Sonification),
            AudioStreamOptions(usage = AudioUsage.AssistanceNavigationGuidance, contentType = AudioContentType.Speech),
            AudioStreamOptions(sampleRateConversion = false),
            // Desktop-only: Android ignores it and still opens.
            AudioStreamOptions(lineBufferFrames = IGNORED_LINE_BUFFER_FRAMES),
        )
        for (options in cases) {
            val output = AndroidAudioOutput(SAMPLE_RATE, options, SineRenderer(SAMPLE_RATE, TONE_HZ))
            try {
                output.start()
                awaitFramesPlayed(output) { it > 0L }
                val facts = output.streamFacts
                Log.i(LOG_TAG, "options=$options granted=$facts")
                if (options.sharingMode == AudioSharingMode.Shared) {
                    assertEquals(AudioSharingMode.Shared, facts.sharingMode, "a shared request is granted shared")
                }
                if (options.performanceMode == AudioPerformanceMode.None) {
                    assertEquals(AudioPerformanceMode.None, facts.performanceMode, "no latency tuning was asked for")
                }
            } finally {
                output.stop()
            }
        }
    }

    @Test
    fun pauseFreezesTheClockAndTheRendererAndResumeCarriesOn() {
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE, sine)
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            output.pause()
            SystemClock.sleep(SETTLE_MILLIS)
            val pausedFrames = output.framesPlayed
            val pausedRendered = sine.renderedFrames
            SystemClock.sleep(FROZEN_CHECK_MILLIS)

            assertEquals(pausedFrames, output.framesPlayed, "the clock is frozen while paused")
            assertEquals(pausedRendered, sine.renderedFrames, "the renderer is not called while paused")

            output.resume()
            awaitFramesPlayed(output) { it > pausedFrames }
            assertTrue(sine.renderedFrames > pausedRendered, "the renderer runs again after resume")
            output.stop()
            assertEquals(setOf(RENDER_THREAD_NAME), output.nativeCallerThreads)
        } finally {
            output.stop()
        }
    }

    @Test
    fun theClockIsFrozenAsSoonAsPauseReturns() = assertFrozenOncePaused(AudioStreamOptions())

    @Test
    fun theClockIsFrozenAsSoonAsPauseReturnsWithoutLatencyTuning() =
        assertFrozenOncePaused(AudioStreamOptions(performanceMode = AudioPerformanceMode.None))

    /** Where the platform grants it, AAudio's own service mixes this stream with others. */
    @Test
    fun theClockIsFrozenAsSoonAsPauseReturnsOnASharedStream() =
        assertFrozenOncePaused(AudioStreamOptions(sharingMode = AudioSharingMode.Shared))

    /** Pauses at different points of the platform's mixing period, and flushes on every other pause. */
    private fun assertFrozenOncePaused(options: AudioStreamOptions) {
        val output = AndroidAudioOutput(SAMPLE_RATE, options, SineRenderer(SAMPLE_RATE, TONE_HZ))
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            val moved = (0 until FROZEN_PAUSES).map { round ->
                SystemClock.sleep(QUICK_PLAY_MILLIS + round)
                output.pause()
                val paused = output.framesPlayed
                if (round % 2 == 1) output.flush()
                SystemClock.sleep(FROZEN_CHECK_MILLIS)
                val late = output.framesPlayed - paused
                output.resume()
                awaitFramesPlayed(output) { it > paused }
                late
            }
            Log.i(LOG_TAG, "frames played after pause() returned: $moved")
            assertTrue(moved.all { it == 0L }, "frames played after pause() returned: $moved")
        } finally {
            output.stop()
        }
    }

    @Test
    fun flushWhilePlayingOrPausedKeepsTheClockMovingForward() {
        val output = AndroidAudioOutput(SAMPLE_RATE, SineRenderer(SAMPLE_RATE, TONE_HZ))
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            val beforeFlush = output.framesPlayed
            output.flush()
            assertTrue(output.framesPlayed >= beforeFlush, "a flush never moves the clock backwards")
            awaitFramesPlayed(output) { it > beforeFlush }

            output.pause()
            val paused = output.framesPlayed
            output.flush()
            SystemClock.sleep(FROZEN_CHECK_MILLIS)
            assertEquals(paused, output.framesPlayed, "a paused flush does not count the dropped frames")
            output.resume()
            awaitFramesPlayed(output) { it > paused }
        } finally {
            output.stop()
        }
    }

    @Test
    fun aStreamErrorReachesTheListenerOnTheRenderThreadAndARestartRecovers() {
        val heard = LinkedBlockingQueue<Pair<AudioOutputError, String>>()
        val output = AndroidAudioOutput(SAMPLE_RATE, SineRenderer(SAMPLE_RATE, TONE_HZ))
        output.setErrorListener { heard += it to Thread.currentThread().name }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            // Recorded from a native thread of its own, as Oboe's error callback does on a disconnect.
            output.raiseStreamErrorForTest()

            val (error, thread) = assertNotNull(heard.poll(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS))
            assertEquals(AudioOutputError.Kind.Disconnected, error.kind)
            assertEquals(RENDER_THREAD_NAME, thread)
            val stalled = output.framesPlayed
            SystemClock.sleep(FROZEN_CHECK_MILLIS)
            assertEquals(stalled, output.framesPlayed, "the clock stops once the stream fails")
            assertTrue(heard.isEmpty(), "one error per failed stream")

            output.stop()
            output.start()
            awaitFramesPlayed(output) { it > stalled }
            assertEquals(setOf(RENDER_THREAD_NAME), output.nativeCallerThreads)
        } finally {
            output.stop()
        }
    }

    /** Without latency tuning, so the stream has a mixer whose last period a pause waits for: over 30 ms. */
    @Test
    fun aStreamErrorDuringAPauseEndsItsWait() {
        val pauses = (0 until ERROR_PAUSES).map {
            val options = AudioStreamOptions(performanceMode = AudioPerformanceMode.None)
            val output = AndroidAudioOutput(SAMPLE_RATE, options, SineRenderer(SAMPLE_RATE, TONE_HZ))
            val heard = CountDownLatch(1)
            output.setErrorListener { heard.countDown() }
            try {
                output.start()
                awaitFramesPlayed(output) { it > 0L }
                output.raiseStreamErrorForTest(delayMillis = ERROR_DELAY_MILLIS)
                val before = SystemClock.elapsedRealtime()
                output.pause()
                val took = SystemClock.elapsedRealtime() - before
                assertTrue(heard.await(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS), "the listener was told")
                took
            } finally {
                output.stop()
            }
        }
        Log.i(LOG_TAG, "pauses cut short by an error took: $pauses ms")
        val median = pauses.sorted()[ERROR_PAUSES / 2]
        assertTrue(median < SHORT_PAUSE_MILLIS, "pauses cut short by an error took: $pauses ms")
    }

    @Test
    fun aThrowingRendererReachesTheListenerAndTheListenerMayRestart() {
        val armed = AtomicBoolean(false)
        val heard = LinkedBlockingQueue<AudioOutputError>()
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            if (armed.getAndSet(false)) error("renderer failure for the test")
            sine.render(buffer, frames)
        }
        output.setErrorListener { error ->
            // Recover from inside the callback, on the render thread: it must not deadlock.
            output.stop()
            output.start()
            heard += error
        }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            armed.set(true)

            val error = assertNotNull(heard.poll(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS))
            assertEquals(AudioOutputError.Kind.RendererFailed, error.kind)
            val restarted = output.framesPlayed
            awaitFramesPlayed(output) { it > restarted }
        } finally {
            output.setErrorListener(null)
            output.stop()
        }
    }

    @Test
    fun stoppingDoesNotReachTheListener() {
        val heard = AtomicInteger()
        val output = AndroidAudioOutput(SAMPLE_RATE, SineRenderer(SAMPLE_RATE, TONE_HZ))
        output.setErrorListener { heard.incrementAndGet() }
        output.start()
        awaitFramesPlayed(output) { it > 0L }
        output.stop()
        SystemClock.sleep(SETTLE_MILLIS)

        assertEquals(0, heard.get())
    }

    @Test
    fun aRendererThatReturnsShortRaisesTheShortfallCountAndWarns() {
        val short = AtomicBoolean(false)
        val warnings = LinkedBlockingQueue<Pair<String, String>>()
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            sine.render(buffer, if (short.get()) frames / 2 else frames)
        }
        output.warn = { warnings += it to Thread.currentThread().name }
        try {
            output.start()
            SystemClock.sleep(PLAY_MILLIS)
            assertEquals(0L, output.streamFacts.shortfallFrames, "a renderer that fills every window adds nothing")
            assertTrue(warnings.isEmpty(), "$warnings")

            short.set(true)
            // Half of every window is missing, so the warning's 250 ms add up in half a second.
            val (message, thread) = assertNotNull(warnings.poll(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS))
            Log.i(LOG_TAG, "warned: $message")
            assertEquals(RENDER_THREAD_NAME, thread)
            assertTrue(output.streamFacts.shortfallFrames > 0L)
            assertTrue(warnings.isEmpty(), "one warning per interval: $warnings")

            output.stop()
            assertEquals(0L, output.streamFacts.shortfallFrames, "the count belongs to the open stream")
        } finally {
            output.stop()
        }
    }

    @Test
    fun withoutALogTheWarningGoesToLogcatOnTheRenderThread() {
        val renderThreadId = AtomicInteger()
        val output = AndroidAudioOutput(SAMPLE_RATE) { _, frames ->
            renderThreadId.set(Process.myTid())
            frames / 2
        }
        try {
            output.start()
            var line: String? = null
            awaitCondition {
                line = warningInLogcat(renderThreadId.get())
                line != null
            }
            assertNotNull(line, "no warning from thread ${renderThreadId.get()} in logcat")
        } finally {
            output.stop()
        }
    }

    /** This process's warning that thread [threadId] logged, or `null` if logcat has none. */
    private fun warningInLogcat(threadId: Int): String? {
        val logcat = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-s", "$LOG_TAG:W")
            .redirectErrorStream(true)
            .start()
        val source = Regex("""\s${Process.myPid()}\s+$threadId\s+W\s""")
        return logcat.inputStream.bufferedReader().useLines { lines ->
            lines.firstOrNull { source.containsMatchIn(it) && WARNING_START in it }
        }
    }

    @Test
    fun theAppsLogGetsTheWarningOffTheRenderThread() {
        val warnings = LinkedBlockingQueue<Pair<String, String>>()
        val output = halfRenderingOutput { warnings += it to Thread.currentThread().name }
        try {
            output.start()

            val (message, thread) = assertNotNull(warnings.poll(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS))
            assertTrue(message.startsWith(WARNING_START), message)
            assertNotEquals(RENDER_THREAD_NAME, thread)
        } finally {
            output.stop()
        }
    }

    @Test
    fun aBlockedLogHoldsUpNeitherRenderingNorAStopAndARestart() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val output = halfRenderingOutput {
            entered.countDown()
            release.await()
        }
        try {
            output.start()
            assertTrue(entered.await(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS), "the log was called")
            val played = output.framesPlayed
            awaitFramesPlayed(output) { it > played + PLAYING_ON_FRAMES }

            val stopStart = SystemClock.elapsedRealtime()
            output.stop()
            val stopMillis = SystemClock.elapsedRealtime() - stopStart
            assertTrue(stopMillis < STOP_LIMIT_MILLIS, "stop() took $stopMillis ms")

            val stopped = output.framesPlayed
            output.start()
            awaitFramesPlayed(output) { it > stopped }
        } finally {
            release.countDown()
            output.stop()
        }
    }

    @Test
    fun aThrowingLogEndsNeitherTheRenderingNorTheProcess() {
        val logThreads = LinkedBlockingQueue<Thread>()
        val output = halfRenderingOutput {
            logThreads += Thread.currentThread()
            error("log failure for the test")
        }
        try {
            output.start()
            val thread = assertNotNull(logThreads.poll(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS))
            assertNotEquals(RENDER_THREAD_NAME, thread.name)
            thread.join(CLOCK_DEADLINE_MILLIS)

            val played = output.framesPlayed
            awaitFramesPlayed(output) { it > played }
        } finally {
            output.stop()
        }
    }

    /** An output that warns [log] within a second or so: its renderer fills half of every window with silence. */
    private fun halfRenderingOutput(log: (String) -> Unit) =
        AndroidAudioOutput(SAMPLE_RATE, AudioStreamOptions(), log) { buffer, frames ->
            buffer.fill(0f, 0, frames)
            frames / 2
        }

    @Test
    fun aLateRendererRaisesTheUnderrunCountButNotTheShortfall() {
        val stall = AtomicBoolean(false)
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            if (stall.getAndSet(false)) SystemClock.sleep(STALL_MILLIS)
            sine.render(buffer, frames)
        }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            stall.set(true)
            awaitCondition { (output.streamFacts.underrunFrames ?: 0L) >= STALL_FRAMES / 2 }

            val facts = output.streamFacts
            assertTrue((facts.underrunFrames ?: 0L) >= STALL_FRAMES / 2, "the stall was heard: $facts")
            assertEquals(0L, facts.shortfallFrames)
        } finally {
            output.stop()
        }
    }

    @Test
    fun aSteadyRendererAddsNoSilenceAcrossAStartAndQuickResumes() = assertNoSilenceAcrossResumes(AudioStreamOptions())

    @Test
    fun aSteadyRendererAddsNoSilenceAcrossResumesWithoutLatencyTuning() =
        assertNoSilenceAcrossResumes(AudioStreamOptions(performanceMode = AudioPerformanceMode.None))

    /** Starts, then pauses and resumes quickly, all well within one interval of the warning. */
    private fun assertNoSilenceAcrossResumes(options: AudioStreamOptions) {
        val warnings = LinkedBlockingQueue<String>()
        val output = AndroidAudioOutput(SAMPLE_RATE, options, SineRenderer(SAMPLE_RATE, TONE_HZ))
        output.warn = { warnings += it }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            SystemClock.sleep(PLAY_MILLIS)
            val afterStart = output.streamFacts
            val playedBefore = output.framesPlayed
            repeat(QUICK_RESUMES) {
                output.pause()
                SystemClock.sleep(QUICK_PAUSE_MILLIS)
                output.resume()
                SystemClock.sleep(QUICK_PLAY_MILLIS)
            }
            val played = output.framesPlayed - playedBefore
            // Past the next refresh of the count.
            SystemClock.sleep(PLAY_MILLIS)

            val facts = output.streamFacts
            Log.i(
                LOG_TAG,
                "silence across resumes: played=$played start=${afterStart.underrunFrames} end=$facts " +
                    "warnings=$warnings",
            )
            assertTrue(played >= QUICK_PLAY_FRAMES / 2, "the stream played between the pauses: $played")
            assertEquals(0L, facts.shortfallFrames)
            val underrun = assertNotNull(facts.underrunFrames)
            assertTrue(underrun <= NEAR_ZERO_FRAMES, "after the start ${afterStart.underrunFrames}, at the end $facts")
            assertTrue(warnings.isEmpty(), "$warnings")
        } finally {
            output.stop()
        }
    }

    @Test
    fun theSilenceWhileAFlushRefillsIsNotAnUnderrun() {
        val flush = AtomicBoolean(false)
        val refilled = CountDownLatch(1)
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        lateinit var output: AndroidAudioOutput
        // Render-thread only: the render after the one that asked for the flush is the refill's first.
        var isRefilling = false
        output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            if (isRefilling) {
                SystemClock.sleep(STALL_MILLIS)
                isRefilling = false
                refilled.countDown()
            }
            if (flush.getAndSet(false)) {
                output.flush()
                isRefilling = true
            }
            sine.render(buffer, frames)
        }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            flush.set(true)
            assertTrue(refilled.await(CLOCK_DEADLINE_MILLIS, TimeUnit.MILLISECONDS), "the flush refilled the ring")
            // Past the next refresh of the count.
            SystemClock.sleep(PLAY_MILLIS)

            val underrun = output.streamFacts.underrunFrames ?: 0L
            assertTrue(underrun < STALL_FRAMES / 2, "the refill counted as an underrun: $underrun")
        } finally {
            output.stop()
        }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + CLOCK_DEADLINE_MILLIS
        while (!condition() && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(POLL_MILLIS)
        }
    }

    /** Polls [output]'s clock until [condition] holds or the deadline passes, then asserts it. */
    private fun awaitFramesPlayed(output: AndroidAudioOutput, condition: (Long) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + CLOCK_DEADLINE_MILLIS
        while (!condition(output.framesPlayed) && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(POLL_MILLIS)
        }
        val frames = output.framesPlayed
        assertTrue(condition(frames), "framesPlayed reached $frames within $CLOCK_DEADLINE_MILLIS ms")
    }

    private fun report(facts: AudioStreamFacts) {
        val latency = facts.latencyMillis?.toString() ?: "none"
        Log.i(
            LOG_TAG,
            "performanceMode=${facts.performanceMode} sharingMode=${facts.sharingMode} " +
                "framesPerBurst=${facts.framesPerBurst} latencyMs=$latency",
        )
        val status = Bundle().apply {
            putString("sage_audio_performance_mode", facts.performanceMode.name)
            putString("sage_audio_sharing_mode", facts.sharingMode.name)
            putInt("sage_audio_frames_per_burst", facts.framesPerBurst)
            putString("sage_audio_latency_ms", latency)
        }
        // Code 2 is an in-progress status: the runner prints it and does not read it as a result.
        InstrumentationRegistry.getInstrumentation().sendStatus(STATUS_IN_PROGRESS, status)
    }

    /**
     * A quiet sine on every channel, interleaved; counts the frames it rendered and the largest
     * request and buffer it saw. Called only on the output's render thread.
     */
    private class SineRenderer(sampleRate: Int, hz: Double, private val channels: Int = 1) : AudioRenderer {
        private val step = 2 * PI * hz / sampleRate
        private var phase = 0.0

        @Volatile
        var renderedFrames = 0L
            private set

        @Volatile
        var largestRequest = 0
            private set

        @Volatile
        var largestBuffer = 0
            private set

        override fun render(buffer: FloatArray, frames: Int): Int {
            largestRequest = maxOf(largestRequest, frames)
            largestBuffer = maxOf(largestBuffer, buffer.size)
            for (frame in 0 until frames) {
                val sample = (AMPLITUDE * sin(phase)).toFloat()
                for (channel in 0 until channels) buffer[frame * channels + channel] = sample
                phase += step
                if (phase >= 2 * PI) phase -= 2 * PI
            }
            renderedFrames += frames
            return frames
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val TONE_HZ = 440.0
        const val AMPLITUDE = 0.2
        const val PLAY_MILLIS = 300L
        const val FROZEN_CHECK_MILLIS = 100L
        const val SETTLE_MILLIS = 200L
        const val CLOCK_DEADLINE_MILLIS = 3_000L
        const val POLL_MILLIS = 10L
        const val STALL_MILLIS = 300L
        const val STALL_FRAMES = STALL_MILLIS * SAMPLE_RATE / 1_000L
        const val FROZEN_PAUSES = 20
        const val ERROR_PAUSES = 7
        const val ERROR_DELAY_MILLIS = 5
        const val SHORT_PAUSE_MILLIS = 25L
        const val QUICK_RESUMES = 20
        const val QUICK_PAUSE_MILLIS = 50L
        const val QUICK_PLAY_MILLIS = 150L
        const val QUICK_PLAY_FRAMES = QUICK_RESUMES * QUICK_PLAY_MILLIS * SAMPLE_RATE / 1_000L

        /** 10 ms over the whole test: room for one scheduling hiccup, not for a gap at every resume. */
        const val NEAR_ZERO_FRAMES = SAMPLE_RATE / 100

        /** 100 ms: far more than the ring holds, so the renderer must have been called for it. */
        const val PLAYING_ON_FRAMES = SAMPLE_RATE / 10
        const val STATUS_IN_PROGRESS = 2
        const val LOG_TAG = "SageAudioOutput"
        const val RENDER_THREAD_NAME = "sage-audio-output"
        const val WARNING_START = "The renderer is not keeping up: "

        /** Under the two seconds a stop waits for a render thread that hangs. */
        const val STOP_LIMIT_MILLIS = 1_500L
        const val IGNORED_LINE_BUFFER_FRAMES = 4_096
        const val FRAMES_PER_BURST_BEFORE_OPEN = 256
    }
}
