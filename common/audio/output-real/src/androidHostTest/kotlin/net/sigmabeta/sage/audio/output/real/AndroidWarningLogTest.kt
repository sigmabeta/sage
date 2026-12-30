package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioStreamOptions
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame

/**
 * Pins that the Android output hands its warnings to the app's log on another thread. A host test
 * cannot open a stream, so the device test covers the warning a real one raises.
 */
class AndroidWarningLogTest {
    @Test
    fun `a warning reaches the log on another thread than the one that warns`() {
        val heard = LinkedBlockingQueue<Pair<String, Thread>>()
        val output = AndroidAudioOutput(
            sampleRate = 48_000,
            options = AudioStreamOptions(),
            log = { heard += it to Thread.currentThread() },
        ) { _, frames -> frames }

        output.warn("running short")

        val (message, thread) = assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS))
        assertEquals("running short", message)
        assertNotSame(Thread.currentThread(), thread)
    }

    private companion object {
        const val DEADLINE_SECONDS = 10L
    }
}
