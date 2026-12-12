package net.sigmabeta.sage.analytics.http

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun `removes an IPv4 address with its leading slash and port`() {
        assertEquals("Failed to connect to …", redactPaths("Failed to connect to /192.168.1.20:32400"))
    }

    @Test
    fun `removes a host name with its address, and a bare address`() {
        assertEquals(
            "failed to connect to … (port 32400) from … (port 41234)",
            redactPaths("failed to connect to myserver.lan/192.168.1.20 (port 32400) from /192.168.1.5 (port 41234)"),
        )
    }

    @Test
    fun `removes the quoted host name a lookup failed for`() {
        assertEquals(
            "Unable to resolve host \"…\": No address associated with hostname",
            redactPaths("Unable to resolve host \"myserver.home.lan\": No address associated with hostname"),
        )
    }

    @Test
    fun `removes bracketed and bare IPv6 addresses`() {
        assertEquals(
            "connect to … failed; from … (port 41234); peer ….",
            redactPaths(
                "connect to [fe80::a00:27ff:fe4e:66a1%wlan0]:8443 failed; " +
                    "from /2001:db8:85a3::8a2e:370:7334 (port 41234); peer 2001:db8:0:0:1:0:0:1.",
            ),
        )
    }

    @Test
    fun `leaves times, Kotlin references, versions and class names alone`() {
        listOf(
            "at 12:30:45 the queue was full",
            "12:30:45:120",
            "see a::b and String::length",
            "java.net.UnknownHostException: no host",
            "version 1.2.3 build 4.5",
            "ratio 256.300.1.1",
            "[12:30:45] request failed",
            "Hostname lookup failed",
            "java.net.UnknownHostException: Unable to resolve host",
        ).forEach { assertEquals(it, redactPaths(it)) }
    }

    @Test
    fun `treats a backslash inside a URL as a path separator`() {
        mapOf(
            """file://C:\Users\alice\a.txt""" to "file://…/a.txt",
            """file:///C:\Users\alice\a.txt""" to "file://…/a.txt",
            """smb://server\share\alice\doc.txt""" to "smb://…/doc.txt",
            """open file://C:\Users\alice\My%20Song.vgm failed.""" to "open file://…/My Song.vgm failed.",
            """file://C:\Users\alice\""" to "file://…/alice",
        ).forEach { (input, expected) -> assertEquals(expected, redactPaths(input), input) }
    }

    @Test
    fun `removes an IPv4 address after a single colon and an IPv4-mapped IPv6 address`() {
        assertEquals("addr:…", redactPaths("addr:192.168.1.20"))
        assertEquals(
            "failed to connect to … (port 80)",
            redactPaths("failed to connect to /::ffff:192.168.1.20 (port 80)"),
        )
    }

    @Test
    fun `redacts a huge input of unbalanced brackets and caps it`() {
        // 200 000 chars; redacting all of this used to scan quadratically. Finishing is the test.
        val output = redact("[ ".repeat(100_000))

        assertTrue(output.length <= DEFAULT_REDACTED_LENGTH, "length ${output.length}")
    }

    @Test
    fun `removes MAC addresses, colon or dash separated`() {
        assertEquals(
            "wlan0 … and …, up",
            redactPaths("wlan0 00:1A:2B:3C:4D:5E and 00-1a-2b-3c-4d-5e, up"),
        )
    }

    @Test
    fun `removes the host from JVM host-name messages`() {
        assertEquals(
            "java.net.UnknownHostException: …: Name or service not known",
            redactPaths("java.net.UnknownHostException: myserver.lan: Name or service not known"),
        )
        assertEquals(
            "Hostname … not verified",
            redactPaths("Hostname myserver.lan not verified"),
        )
    }

    @Test
    fun `drops userinfo that contains a backslash`() {
        assertEquals("https://…", redactPaths("""https://DOMAIN\user:pw@host"""))
        assertEquals("https://…/b.txt", redactPaths("""https://DOMAIN\user:pw@host/a/b.txt"""))
    }

    @Test
    fun `redact works on a bounded window of its input`() {
        val max = 32
        val long = "x".repeat(10_000)
        assertTrue(redactionWindow(long, max).length <= max * 8)
        assertEquals("short", redactionWindow("short", max))

        val pathFirst = redact("open /home/alice/a.txt $long", max)
        assertTrue(pathFirst.startsWith("open a.txt x"), pathFirst)
        assertTrue(pathFirst.length <= max, pathFirst)

        // Text past the window never reaches redaction: this URL's last segment lies beyond it.
        val urlAcross = "https://host.example/" + "d".repeat(1_000) + "/end.txt"
        val result = redact(urlAcross, max)
        assertEquals(capLength(redactPaths(redactionWindow(urlAcross, max)), max), result)
        assertFalse("host.example" in result, result)
        assertFalse("end.txt" in result, result)
    }
}
