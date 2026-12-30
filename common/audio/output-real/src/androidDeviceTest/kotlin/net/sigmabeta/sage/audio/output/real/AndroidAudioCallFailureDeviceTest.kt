package net.sigmabeta.sage.audio.output.real

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.real.AndroidAudioOutput.CallFailure
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the listener hears when a pause or a resume fails on a real stream, by the result the call gave
 * and what Oboe's error callback says afterwards. The failures are made up, since a test can't unplug
 * the device.
 */
@RunWith(AndroidJUnit4::class)
class AndroidAudioCallFailureDeviceTest {
    /** AAudio keeps its error callback quiet when the pause itself returns the disconnect. */
    @Test
    fun aPauseThatReturnsADisconnectReportsOneWithoutTheCallback() {
        assertPauseReports(AudioOutputError.Kind.Disconnected, CallFailure(OBOE_ERROR_DISCONNECTED))
    }

    @Test
    fun aDisconnectThePauseReturnsReplacesAnotherErrorRecordedFirst() {
        assertPauseReports(
            AudioOutputError.Kind.Disconnected,
            CallFailure(OBOE_ERROR_DISCONNECTED, error = INTERNAL),
        )
    }

    /** While a device goes away, a pause or a start may return nearly any code. */
    @Test
    fun aPauseThatFailsOtherwiseWaitsForTheCallbackThatSaysDisconnected() {
        for (result in listOf(INVALID_STATE, CLOSED, INVALID_HANDLE, INTERNAL, NO_SERVICE)) {
            assertPauseReports(
                AudioOutputError.Kind.Disconnected,
                CallFailure(result, error = OBOE_ERROR_DISCONNECTED, errorDelayMillis = CALLBACK_DELAY_MILLIS),
            )
        }
    }

    @Test
    fun aPauseThatFailsWithoutACallbackIsAStreamFailureSoon() {
        val took = assertPauseReports(AudioOutputError.Kind.StreamFailed, CallFailure(INTERNAL))
        assertTrue(took < SOON_MILLIS, "pause() took $took ms")
    }

    @Test
    fun aPauseWhoseCallbackReportsAnotherErrorIsAStreamFailure() {
        assertPauseReports(AudioOutputError.Kind.StreamFailed, CallFailure(INVALID_STATE, error = INTERNAL))
    }

    @Test
    fun aResumeThatReturnsADisconnectReportsOne() = withPlayingOutput { output, heard ->
        output.pause()
        output.nextCallFailure = CallFailure(OBOE_ERROR_DISCONNECTED)
        output.resume()
        assertEquals(AudioOutputError.Kind.Disconnected, next(heard).kind)
    }

    @Test
    fun aDisconnectWhileOpeningGoesToWhoeverCalledStart() {
        val heard = LinkedBlockingQueue<AudioOutputError>()
        val output = silentOutput(heard)
        try {
            output.nextCallFailure = CallFailure(OBOE_ERROR_DISCONNECTED)
            assertFailsWith<IllegalStateException> { output.start() }
            assertNull(heard.poll(QUIET_MILLIS, TimeUnit.MILLISECONDS), "the listener was told too")

            output.start()
            awaitPlaying(output)
        } finally {
            output.stop()
        }
    }

    /** Fails a pause with [failure], checks the listener hears [kind], and returns how long pause() took. */
    private fun assertPauseReports(kind: AudioOutputError.Kind, failure: CallFailure): Long {
        var took = 0L
        withPlayingOutput { output, heard ->
            output.nextCallFailure = failure
            val before = SystemClock.elapsedRealtime()
            output.pause()
            took = SystemClock.elapsedRealtime() - before
            val error = next(heard)
            Log.i(LOG_TAG, "a pause failing with ${failure.result} took $took ms and reported $error")
            assertEquals(kind, error.kind, "a pause failing with ${failure.result}")
            assertNotNull(error.cause, "the pause's own failure is the cause")
        }
        return took
    }

    private fun withPlayingOutput(test: (AndroidAudioOutput, LinkedBlockingQueue<AudioOutputError>) -> Unit) {
        val heard = LinkedBlockingQueue<AudioOutputError>()
        val output = silentOutput(heard)
        try {
            output.start()
            awaitPlaying(output)
            test(output, heard)
        } finally {
            output.stop()
        }
    }

    private fun silentOutput(heard: LinkedBlockingQueue<AudioOutputError>): AndroidAudioOutput {
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            buffer.fill(0f, 0, frames)
            frames
        }
        output.setErrorListener { heard += it }
        return output
    }

    private fun next(heard: LinkedBlockingQueue<AudioOutputError>): AudioOutputError =
        assertNotNull(heard.poll(DEADLINE_MILLIS, TimeUnit.MILLISECONDS), "the listener was told")

    private fun awaitPlaying(output: AndroidAudioOutput) {
        val deadline = SystemClock.elapsedRealtime() + DEADLINE_MILLIS
        while (output.framesPlayed == 0L && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(POLL_MILLIS)
        assertTrue(output.framesPlayed > 0L, "the stream played within $DEADLINE_MILLIS ms")
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val LOG_TAG = "SageAudioOutput"

        // Oboe's Result codes.
        const val INTERNAL = -896
        const val INVALID_STATE = -895
        const val INVALID_HANDLE = -892
        const val NO_SERVICE = -881
        const val CLOSED = -869

        /** Well within the 50 ms a failed call waits for the callback. */
        const val CALLBACK_DELAY_MILLIS = 10

        /** Those 50 ms and room for a slow phone. */
        const val SOON_MILLIS = 150L
        const val QUIET_MILLIS = 200L
        const val DEADLINE_MILLIS = 3_000L
        const val POLL_MILLIS = 10L
    }
}
