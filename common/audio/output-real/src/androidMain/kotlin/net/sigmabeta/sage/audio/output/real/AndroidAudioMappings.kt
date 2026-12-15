package net.sigmabeta.sage.audio.output.real

import android.media.AudioAttributes
import net.sigmabeta.sage.audio.output.AudioContentType
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioUsage

// The closed-set mappings between the platform-free output options and Oboe's codes, kept apart from
// AndroidAudioOutput so a host test can pin every case.

/** Oboe's `Result::OK`: no stream error recorded. */
internal const val OBOE_NO_ERROR = 0

/** Oboe's `Result::ErrorDisconnected` (`AAUDIO_ERROR_DISCONNECTED`). */
internal const val OBOE_ERROR_DISCONNECTED = -899

/**
 * The [AudioOutputError] for an Oboe result [code]: [AudioOutputError.Kind.Disconnected] for a
 * disconnect, [AudioOutputError.Kind.StreamFailed] for any other code, including [OBOE_NO_ERROR] when
 * the render thread failed with [cause] and the stream recorded nothing.
 */
internal fun oboeStreamError(code: Int, cause: Throwable?): AudioOutputError =
    if (code == OBOE_ERROR_DISCONNECTED) {
        AudioOutputError(AudioOutputError.Kind.Disconnected, "The audio device disconnected", cause)
    } else {
        AudioOutputError(AudioOutputError.Kind.StreamFailed, "The audio stream failed (Oboe result $code)", cause)
    }

/** The AAudio usage, which equals the [AudioAttributes] `USAGE_*` value the native side passes to Oboe. */
internal fun AudioUsage.toPlatform(): Int = when (this) {
    AudioUsage.Media -> AudioAttributes.USAGE_MEDIA
    AudioUsage.Game -> AudioAttributes.USAGE_GAME
    AudioUsage.VoiceCommunication -> AudioAttributes.USAGE_VOICE_COMMUNICATION
    AudioUsage.Alarm -> AudioAttributes.USAGE_ALARM
    AudioUsage.Notification -> AudioAttributes.USAGE_NOTIFICATION
    AudioUsage.AssistanceSonification -> AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
    AudioUsage.AssistanceNavigationGuidance -> AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
    AudioUsage.Assistant -> AudioAttributes.USAGE_ASSISTANT
}

/** The AAudio content type, which equals the [AudioAttributes] `CONTENT_TYPE_*` value. */
internal fun AudioContentType.toPlatform(): Int = when (this) {
    AudioContentType.Music -> AudioAttributes.CONTENT_TYPE_MUSIC
    AudioContentType.Speech -> AudioAttributes.CONTENT_TYPE_SPEECH
    AudioContentType.Movie -> AudioAttributes.CONTENT_TYPE_MOVIE
    AudioContentType.Sonification -> AudioAttributes.CONTENT_TYPE_SONIFICATION
}
