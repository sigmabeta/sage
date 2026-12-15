package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioContentType
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Table tests for the closed-set mappings the Android output hands to Oboe. The expected values are
 * the AAudio numbers written out, since the native side casts them straight to `oboe::Usage`,
 * `oboe::ContentType` and `oboe::Result`.
 */
class AndroidAudioMappingsTest {
    @Test
    fun `every usage maps to its AAudio usage`() {
        val table = mapOf(
            AudioUsage.Media to 1,
            AudioUsage.VoiceCommunication to 2,
            AudioUsage.Alarm to 4,
            AudioUsage.Notification to 5,
            AudioUsage.AssistanceNavigationGuidance to 12,
            AudioUsage.AssistanceSonification to 13,
            AudioUsage.Game to 14,
            AudioUsage.Assistant to 16,
        )

        assertEquals(AudioUsage.entries.toSet(), table.keys, "the table names every usage")
        for ((usage, expected) in table) {
            assertEquals(expected, usage.toPlatform(), "$usage")
        }
    }

    @Test
    fun `every content type maps to its AAudio content type`() {
        val table = mapOf(
            AudioContentType.Speech to 1,
            AudioContentType.Music to 2,
            AudioContentType.Movie to 3,
            AudioContentType.Sonification to 4,
        )

        assertEquals(AudioContentType.entries.toSet(), table.keys, "the table names every content type")
        for ((contentType, expected) in table) {
            assertEquals(expected, contentType.toPlatform(), "$contentType")
        }
    }

    @Test
    fun `oboe result codes map to error kinds`() {
        val table = mapOf(
            // Result::ErrorDisconnected
            -899 to AudioOutputError.Kind.Disconnected,
            // Result::ErrorInternal
            -896 to AudioOutputError.Kind.StreamFailed,
            // Result::ErrorTimeout
            -885 to AudioOutputError.Kind.StreamFailed,
            // Result::ErrorClosed
            -869 to AudioOutputError.Kind.StreamFailed,
        )

        assertEquals(-899, OBOE_ERROR_DISCONNECTED)
        for ((code, expected) in table) {
            assertEquals(expected, oboeStreamError(code, cause = null).kind, "Oboe result $code")
        }
    }

    @Test
    fun `a render-thread failure with no recorded stream error is a stream failure carrying its cause`() {
        val cause = IllegalStateException("Could not pause the audio stream: for the test")

        val error = oboeStreamError(OBOE_NO_ERROR, cause)

        assertEquals(0, OBOE_NO_ERROR)
        assertEquals(AudioOutputError.Kind.StreamFailed, error.kind)
        assertSame(cause, error.cause)
    }

    @Test
    fun `a disconnect keeps the render thread's cause too`() {
        val cause = IllegalStateException("Could not start the audio stream: ErrorDisconnected")

        val error = oboeStreamError(OBOE_ERROR_DISCONNECTED, cause)

        assertEquals(AudioOutputError.Kind.Disconnected, error.kind)
        assertSame(cause, error.cause)
    }
}
