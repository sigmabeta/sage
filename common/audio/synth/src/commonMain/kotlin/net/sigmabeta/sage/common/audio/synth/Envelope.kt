package net.sigmabeta.sage.common.audio.synth

import kotlin.math.round

/**
 * A time-based attack/decay/sustain/release envelope.
 *
 * Every stage is expressed in seconds and converted to frames at the render's sample rate by
 * [shape]. The envelope reaches its peak after [attackSeconds], falls to [sustainLevel] over
 * [decaySeconds], holds that level, and then falls to silence over [releaseSeconds] so the last
 * frame of the note is exactly zero.
 *
 * When the note is too short for all four stages, they are squeezed proportionally and the release
 * keeps the frames that remain, so a release is never skipped.
 */
class Envelope(
    val attackSeconds: Double,
    val decaySeconds: Double,
    val sustainLevel: Double,
    val releaseSeconds: Double,
) {
    init {
        require(attackSeconds >= SILENCE) { "attackSeconds must not be negative" }
        require(decaySeconds >= SILENCE) { "decaySeconds must not be negative" }
        require(releaseSeconds >= SILENCE) { "releaseSeconds must not be negative" }
        require(sustainLevel in SILENCE..FULL) { "sustainLevel must be in 0..1" }
    }

    /** Resolves the stage lengths for a note of [noteFrames] frames at [sampleRate]. */
    fun shape(noteFrames: Int, sampleRate: Int): EnvelopeShape {
        require(noteFrames > 0) { "noteFrames must be positive" }
        require(sampleRate > 0) { "sampleRate must be positive" }

        val requestedAttack = frames(attackSeconds, sampleRate)
        val requestedDecay = frames(decaySeconds, sampleRate)
        val requestedRelease = if (releaseSeconds > SILENCE) {
            frames(releaseSeconds, sampleRate).coerceAtLeast(MINIMUM_RELEASE_FRAMES)
        } else {
            0
        }
        val requested = requestedAttack + requestedDecay + requestedRelease

        return if (requested <= noteFrames) {
            EnvelopeShape(
                noteFrames = noteFrames,
                attackFrames = requestedAttack,
                decayFrames = requestedDecay,
                sustainFrames = noteFrames - requested,
                releaseFrames = requestedRelease,
                sustainLevel = sustainLevel.toFloat(),
            )
        } else {
            val attackFrames = (requestedAttack.toDouble() * noteFrames / requested).toInt()
            val decayFrames = (requestedDecay.toDouble() * noteFrames / requested).toInt()
            EnvelopeShape(
                noteFrames = noteFrames,
                attackFrames = attackFrames,
                decayFrames = decayFrames,
                sustainFrames = 0,
                releaseFrames = (noteFrames - attackFrames - decayFrames).coerceAtLeast(0),
                sustainLevel = sustainLevel.toFloat(),
            )
        }
    }

    private fun frames(seconds: Double, sampleRate: Int): Int = round(seconds * sampleRate).toInt()

    private companion object {
        const val SILENCE = 0.0
        const val FULL = 1.0
        const val MINIMUM_RELEASE_FRAMES = 1
    }
}

/**
 * The envelope's stage lengths for one note, in frames, and its amplitude at any frame.
 *
 * [attackFrames] + [decayFrames] + [sustainFrames] + [releaseFrames] is always [noteFrames];
 * [amplitudeAt] is zero outside the note.
 */
class EnvelopeShape internal constructor(
    val noteFrames: Int,
    val attackFrames: Int,
    val decayFrames: Int,
    val sustainFrames: Int,
    val releaseFrames: Int,
    val sustainLevel: Float,
) {
    private val releaseStartFrame = attackFrames + decayFrames + sustainFrames

    /** The envelope's multiplier at [frame]: 0 outside the note, 0 on the note's last frame. */
    fun amplitudeAt(frame: Int): Float = when {
        frame < 0 || frame >= noteFrames -> 0f
        frame < attackFrames -> frame.toFloat() / attackFrames
        frame < attackFrames + decayFrames -> decayAmplitude(frame)
        frame < releaseStartFrame -> sustainLevel
        releaseFrames <= 1 -> 0f
        else -> sustainLevel * (noteFrames - 1 - frame) / (releaseFrames - 1)
    }

    private fun decayAmplitude(frame: Int): Float {
        val elapsed = frame - attackFrames
        return PEAK_LEVEL + (sustainLevel - PEAK_LEVEL) * elapsed / decayFrames
    }

    private companion object {
        const val PEAK_LEVEL = 1f
    }
}
