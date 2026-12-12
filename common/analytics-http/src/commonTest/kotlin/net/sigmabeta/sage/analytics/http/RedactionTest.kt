package net.sigmabeta.sage.analytics.http

import kotlin.test.Test
import kotlin.test.assertEquals

class RedactionTest {
    @Test
    fun `reduces a Unix path to its file name`() {
        assertEquals(
            "open failed: song.vgm (No such file)",
            redactPaths("open failed: /home/someone/Music/song.vgm (No such file)"),
        )
        assertEquals("a.db", redactPaths("/data/user/0/a.db"))
    }

    @Test
    fun `reduces a Windows path to its file name`() {
        assertEquals("cannot read a.txt", redactPaths("""cannot read C:\Users\someone\a.txt"""))
        assertEquals("cannot read a.txt", redactPaths("cannot read D:/Users/someone/a.txt"))
    }

    @Test
    fun `reduces a file URI to its file name`() {
        assertEquals("bad uri b.mp3", redactPaths("bad uri file:///storage/emulated/0/b.mp3"))
        assertEquals("c.txt", redactPaths("""file:///C:/Users/someone/c.txt"""))
    }

    @Test
    fun `keeps a directory's last segment when the path ends in a separator`() {
        assertEquals("in Music", redactPaths("in /home/someone/Music/"))
    }

    @Test
    fun `leaves text without an absolute path alone`() {
        listOf(
            "",
            "plain message",
            "and/or relative/path.txt",
            "see https://example.com/a/b",
            "ratio 3/4",
            "/single",
            "profile:x",
        ).forEach { assertEquals(it, redactPaths(it)) }
    }

    @Test
    fun `caps long text with a marker and keeps short text`() {
        assertEquals("abc", capLength("abc", 3))
        assertEquals("ab…", capLength("abcd", 3))
        assertEquals(3, capLength("abcdefgh", 3).length)
        assertEquals("…", capLength("abcd", 1))
        assertEquals("", capLength("abcd", 0))
    }

    @Test
    fun `redact strips paths before capping at 256 by default`() {
        assertEquals("x.txt", redact("/very/long/" + "d/".repeat(300) + "x.txt"))
        val long = "a".repeat(300)
        assertEquals(256, redact(long).length)
        assertEquals("ab…", redact("abcd", max = 3))
    }
}
