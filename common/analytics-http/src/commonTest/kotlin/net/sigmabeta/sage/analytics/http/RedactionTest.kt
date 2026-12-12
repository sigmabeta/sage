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
    fun `reduces a file URI to its scheme and file name`() {
        assertEquals("bad uri file://…/b.mp3", redactPaths("bad uri file:///storage/emulated/0/b.mp3"))
        assertEquals("file://…/c.txt", redactPaths("""file:///C:/Users/someone/c.txt"""))
    }

    @Test
    fun `reduces a URL to its scheme and last path segment`() {
        assertEquals("https://…/b.json", redactPaths("https://user:pw@host:8080/a/b.json?token=x#f"))
        assertEquals("see https://…/b", redactPaths("see https://example.com/a/b"))
        assertEquals("https://…/a", redactPaths("https://example.com/a/"))
    }

    @Test
    fun `reduces the URL in a Ktor timeout message`() {
        assertEquals(
            "Request timeout has expired [url=http://…/library, request_timeout=10000 ms]",
            redactPaths(
                "Request timeout has expired " +
                    "[url=http://192.168.1.20:32400/library?X-Token=abcd, request_timeout=10000 ms]",
            ),
        )
        assertEquals(
            "Client request(GET https://…/a) invalid: 401",
            redactPaths("Client request(GET https://host/a?api_key=x) invalid: 401"),
        )
    }

    @Test
    fun `percent-decodes a content URI before taking its last segment`() {
        assertEquals(
            "picked content://…/John Smith",
            redactPaths("picked content://com.android.externalstorage.documents/tree/primary%3AMusic%2FJohn%20Smith"),
        )
    }

    @Test
    fun `reduces a URL without a path to its scheme`() {
        assertEquals("cannot reach https://…", redactPaths("cannot reach https://host:8080"))
        assertEquals("https://…", redactPaths("https://host/?token=x"))
        assertEquals("https://….", redactPaths("https://user@host#frag."))
    }

    @Test
    fun `reduces a home-relative path to its file name`() {
        assertEquals("song.vgm", redactPaths("~/Music/song.vgm"))
        assertEquals("open a.txt failed", redactPaths("open ~/a.txt failed"))
    }

    @Test
    fun `handles each space-free run of a path with spaces on its own`() {
        // The run before the space is reduced to "John"; the rest is relative and stays.
        assertEquals("John Smith/a.txt", redactPaths("/home/John Smith/a.txt"))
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
    fun `capLength never splits a surrogate pair`() {
        // The emoji is two chars at indices 2 and 3; a cut at 3 would keep only its high half.
        assertEquals("ab…", capLength("ab\uD83D\uDE00cd", 4))
        assertEquals("ab\uD83D\uDE00…", capLength("ab\uD83D\uDE00cd", 5))
    }

    @Test
    fun `redact strips paths before capping at 256 by default`() {
        assertEquals("x.txt", redact("/very/long/" + "d/".repeat(300) + "x.txt"))
        val long = "a".repeat(300)
        assertEquals(256, redact(long).length)
        assertEquals("ab…", redact("abcd", max = 3))
    }
}
