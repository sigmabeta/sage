package net.sigmabeta.sage.common.audio.synth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnvelopeTest {
    private val sampleRate = 44_100

    private fun shape(noteFrames: Int = sampleRate) = Envelope(
        attackSeconds = 0.01,
        decaySeconds = 0.05,
        sustainLevel = 0.6,
        releaseSeconds = 0.05,
    ).shape(noteFrames = noteFrames, sampleRate = sampleRate)

    private val attackFrames = 441
    private val decayFrames = 2_205
    private val releaseFrames = 2_205

    @Test
    fun `stage lengths are seconds converted at the sample rate`() {
        val shape = shape()

        assertEquals(attackFrames, shape.attackFrames)
        assertEquals(decayFrames, shape.decayFrames)
        assertEquals(sampleRate - attackFrames - decayFrames - releaseFrames, shape.sustainFrames)
        assertEquals(releaseFrames, shape.releaseFrames)
        assertEquals(sampleRate, shape.noteFrames)
    }

    @Test
    fun `attack rises from silence to the peak`() {
        val shape = shape()

        assertEquals(0f, shape.amplitudeAt(0))
        assertEquals(0.5f, shape.amplitudeAt(attackFrames / 2), 0.01f)
        assertTrue(shape.amplitudeAt(attackFrames - 1) > 0.99f)
        assertEquals(1f, shape.amplitudeAt(attackFrames))
    }

    @Test
    fun `decay falls to the sustain level`() {
        val shape = shape()

        assertEquals(1f, shape.amplitudeAt(attackFrames))
        assertEquals(0.6f, shape.amplitudeAt(attackFrames + decayFrames), 1e-5f)
        assertEquals(0.8f, shape.amplitudeAt(attackFrames + decayFrames / 2), 0.001f)
    }

    @Test
    fun `sustain holds the level until the release starts`() {
        val shape = shape()
        val releaseStart = attackFrames + decayFrames + shape.sustainFrames

        assertEquals(0.6f, shape.amplitudeAt(attackFrames + decayFrames))
        assertEquals(0.6f, shape.amplitudeAt(releaseStart - 1))
        assertEquals(0.6f, shape.amplitudeAt(releaseStart), 1e-5f)
    }

    @Test
    fun `release reaches zero on the last frame`() {
        val shape = shape()

        assertEquals(0f, shape.amplitudeAt(shape.noteFrames - 1))
        assertTrue(shape.amplitudeAt(shape.noteFrames - 2) > 0f)
        assertEquals(0f, shape.amplitudeAt(shape.noteFrames))
    }

    @Test
    fun `release is preserved when the note is shorter than its stages`() {
        val short = shape(noteFrames = 100)

        assertEquals(100, short.attackFrames + short.decayFrames + short.sustainFrames + short.releaseFrames)
        assertTrue(short.releaseFrames > 0)
        assertEquals(0f, short.amplitudeAt(99))
    }

    @Test
    fun `stage lengths follow the sample rate`() {
        val shape = Envelope(
            attackSeconds = 0.01,
            decaySeconds = 0.05,
            sustainLevel = 0.6,
            releaseSeconds = 0.05,
        ).shape(noteFrames = 48_000, sampleRate = 48_000)

        assertEquals(480, shape.attackFrames)
        assertEquals(2_400, shape.decayFrames)
        assertEquals(2_400, shape.releaseFrames)
    }
}
