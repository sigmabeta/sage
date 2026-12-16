// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.localservice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SseTest {
    private fun parse(text: String, parser: SseFrameParser = SseFrameParser()): List<SseEvent> =
        text.split('\n').mapNotNull(parser::feed)

    @Test
    fun `frames carry their name and joined data`() {
        val events = parse("event: run\ndata: {\"a\":1}\ndata: second\n\nevent: done\ndata: x\n\n")

        assertEquals(listOf(SseEvent("run", "{\"a\":1}\nsecond"), SseEvent("done", "x")), events)
    }

    @Test
    fun `a frame without a name is a message by default`() {
        assertEquals(listOf(SseEvent("message", "x")), parse("data: x\n\n"))
    }

    @Test
    fun `the default name can be kept empty`() {
        assertEquals(listOf(SseEvent("", "x")), parse("data: x\n\n", SseFrameParser(defaultEventName = "")))
    }

    @Test
    fun `comments, unknown fields, colonless lines and empty frames are skipped`() {
        val events = parse(": keepalive\n\n\nid: 7\nretry: 10\nnoise\nevent: e\ndata: d\n\n")

        assertEquals(listOf(SseEvent("e", "d")), events)
    }

    @Test
    fun `carriage returns and exactly one leading space are dropped`() {
        val events = parse("event:  spaced\r\ndata:nospace\r\ndata:\r\n\r\n")

        assertEquals(listOf(SseEvent(" spaced", "nospace\n")), events)
    }

    @Test
    fun `a name alone completes a frame with an empty payload`() {
        assertEquals(listOf(SseEvent("ping", "")), parse("event: ping\n\n"))
    }

    @Test
    fun `the parser resets between frames`() {
        val parser = SseFrameParser()
        parse("event: a\ndata: 1\n\n", parser)

        assertEquals(listOf(SseEvent("message", "2")), parse("data: 2\n\n", parser))
    }

    @Test
    fun `written frames read back unchanged`() {
        val cases = listOf(SseEvent("run", "{\"a\":1}"), SseEvent("multi", "one\ntwo"), SseEvent("empty", ""))
        cases.forEach { event ->
            assertEquals(listOf(event), parse(SseFrames.frame(event.name, event.payload)), event.toString())
        }
        assertEquals(listOf(SseEvent("message", "x")), parse(SseFrames.frame("", "x")))
    }

    @Test
    fun `frame and keepalive spelling`() {
        assertEquals("event: run\ndata: x\n\n", SseFrames.frame("run", "x"))
        assertEquals("data: a\ndata: b\n\n", SseFrames.frame("", "a\nb"))
        assertEquals(": keepalive\n\n", SseFrames.KEEPALIVE)
        assertNull(SseFrames.KEEPALIVE.split('\n').firstNotNullOfOrNull(SseFrameParser()::feed))
    }
}
