package net.sigmabeta.sage.audio.output

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioStreamOptionsTest {
    @Test
    fun `the defaults ask for a mono stream with every output's own behaviour`() {
        val options = AudioStreamOptions()

        assertEquals(1, options.channelCount)
        assertNull(options.performanceMode)
        assertNull(options.sharingMode)
        assertNull(options.lineBufferFrames)
        assertEquals(AudioUsage.Media, options.usage)
        assertEquals(AudioContentType.Music, options.contentType)
        assertTrue(options.sampleRateConversion)
    }

    @Test
    fun `facts built without a channel count are mono`() {
        val facts = AudioStreamFacts(
            performanceMode = AudioPerformanceMode.None,
            sharingMode = AudioSharingMode.Shared,
            framesPerBurst = 256,
            latencyMillis = null,
        )

        assertEquals(1, facts.channelCount)
    }

    @Test
    fun `facts built without silence counts report none added and underruns unknown`() {
        val facts = AudioStreamFacts(
            performanceMode = AudioPerformanceMode.None,
            sharingMode = AudioSharingMode.Shared,
            framesPerBurst = 256,
            latencyMillis = null,
        )

        assertEquals(0L, facts.shortfallFrames)
        assertNull(facts.underrunFrames)
    }

    @Test
    fun `stereo and the channel limit are accepted`() {
        assertEquals(2, AudioStreamOptions(channelCount = AudioStreamOptions.STEREO).channelCount)
        assertEquals(8, AudioStreamOptions(channelCount = AudioStreamOptions.MAX_CHANNELS).channelCount)
    }

    @Test
    fun `a channel count outside one to eight is refused`() {
        assertFailsWith<IllegalArgumentException> { AudioStreamOptions(channelCount = 0) }
        assertFailsWith<IllegalArgumentException> { AudioStreamOptions(channelCount = 9) }
    }

    @Test
    fun `a line buffer that is not positive is refused`() {
        assertFailsWith<IllegalArgumentException> { AudioStreamOptions(lineBufferFrames = 0) }
    }
}
