package net.sigmabeta.sage.common.routeurl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteUrlCodecTest {
    private val codec = TestRoutes.defaultCodec

    // --- encoding and decoding ---------------------------------------------------------------

    @Test
    fun `root and static routes round-trip`() {
        assertEquals("/", codec.encode(TestRoute.Root))
        assertEquals("/library", codec.encode(TestRoute.Library))

        val root = codec.decode("/")
        assertEquals(TestRoute.Root, root?.route)
        assertEquals("/", root?.path)
        val library = codec.decode("/library")
        assertEquals(TestRoute.Library, library?.route)
        assertEquals("/library", library?.path)
    }

    @Test
    fun `path arguments encode and decode as typed values`() {
        assertEquals("/library/playlists/7", codec.encode(TestRoute.Playlist(7)))
        assertEquals(TestRoute.Playlist(7), codec.decode("/library/playlists/7")?.route)

        assertEquals("/viewer/9/0", codec.encode(TestRoute.Viewer(9, 0)))
        assertEquals(TestRoute.Viewer(9, 0), codec.decode("/viewer/9/0")?.route)
    }

    @Test
    fun `multi-segment destination paths round-trip`() {
        assertEquals("/songs/viewer/setlist/12/3", codec.encode(TestRoute.SetlistEntry(12, 3)))
        assertEquals(TestRoute.SetlistEntry(12, 3), codec.decode("/songs/viewer/setlist/12/3")?.route)
    }

    @Test
    fun `rules are tried in order so the canonical rule wins encoding`() {
        assertEquals("/library", codec.encode(TestRoute.Library))
        assertEquals(TestRoute.Library, codec.decode("/lib")?.route)
    }

    @Test
    fun `routes without a URL encode to null and their paths do not decode`() {
        assertNull(codec.encode(TestRoute.Admin))
        assertNull(codec.decode("/admin"))

        assertNull(codec.encode(TestRoute.Picker(listOf(1))))
        assertEquals("/picker", codec.encode(TestRoute.Picker(emptyList())))
        assertEquals(TestRoute.Picker(emptyList()), decodePicker("/picker"))
    }

    @Test
    fun `unknown malformed missing and extra segments decode to null`() {
        assertNull(codec.decode("/not-a-route"))
        assertNull(codec.decode(""))
        assertNull(codec.decode("library"))
        assertNull(codec.decode("//library"))
        assertNull(codec.decode("/library/playlists"))
        assertNull(codec.decode("/library/playlists/7/extra"))
        assertNull(codec.decode("/library/playlists/0"))
        assertNull(codec.decode("/library/playlists/-3"))
        assertNull(codec.decode("/library/playlists/not-a-number"))
        assertNull(codec.decode("/library/playlists/999999999999999999999999"))
        assertNull(codec.decode("/viewer/9/-1"))
        assertNull(codec.decode("/viewer/9/2147483648"))
        assertNull(codec.decode("/library/extra"))
    }

    @Test
    fun `argument bounds and canonical re-render are enforced on encode`() {
        assertNull(codec.encode(TestRoute.Playlist(0)))
        assertNull(codec.encode(TestRoute.Playlist(-2)))
        assertNull(codec.encode(TestRoute.ArtistTracks(0, "Bach")))
        assertNull(codec.encode(TestRoute.Viewer(1, -1)))
        assertNull(codec.encode(TestRoute.Tagged("not!allowed")))

        assertEquals(TestRoute.Playlist(7), codec.decode("/library/playlists/007")?.route)
        assertEquals(TestRoute.Viewer(9, 0), codec.decode("/viewer/009/000")?.route)
    }

    @Test
    fun `percent encoded path arguments round-trip and decode utf8`() {
        assertEquals("/label/a%2Fb%20c", codec.encode(TestRoute.Label("a/b c")))
        assertEquals(TestRoute.Label("a/b c"), codec.decode("/label/a%2Fb%20c")?.route)
        assertEquals(TestRoute.Label("✓"), codec.decode("/label/%E2%9C%93")?.route)
        assertEquals("/label/%E2%9C%93", codec.encode(TestRoute.Label("✓")))
        assertEquals(TestRoute.Label("a+b"), codec.decode("/label/a+b")?.route)
        assertEquals("/label/a%2Bb", codec.encode(TestRoute.Label("a+b")))
        assertNull(codec.decode("/label/%ZZ"))
        assertNull(codec.decode("/label/%"))
        assertNull(codec.decode("/label/%C3%28"))
    }

    @Test
    fun `restricted string path arguments reject characters outside the set`() {
        assertEquals("/tag/abc_123", codec.encode(TestRoute.Tagged("abc_123")))
        assertEquals(TestRoute.Tagged("abc_123"), codec.decode("/tag/abc_123")?.route)
        assertNull(codec.decode("/tag/a-b"))
        assertNull(codec.decode("/tag/a%5Fb"))
        assertNull(codec.decode("/tag/"))
    }

    @Test
    fun `custom typed arguments decode into app types`() {
        assertEquals("/slug/hello", codec.encode(TestRoute.SlugRoute(Slug("Hello"))))
        assertEquals(TestRoute.SlugRoute(Slug("hello")), codec.decode("/slug/HELLO")?.route)
        assertNull(codec.decode("/slug/not-valid!"))
        assertNull(codec.encode(TestRoute.SlugRoute(Slug("bad slug"))))
    }

    @Test
    fun `query arguments encode and decode with explicit percent policy`() {
        assertEquals("/artist/4/tracks?name=Nobuo%20Uematsu", codec.encode(TestRoute.ArtistTracks(4, "Nobuo Uematsu")))
        assertEquals("/artist/4/tracks?name=", codec.encode(TestRoute.ArtistTracks(4, "")))
        assertEquals(
            "/artist/4/tracks?name=a%26b%3Dc%2Bd",
            codec.encode(TestRoute.ArtistTracks(4, "a&b=c+d")),
        )
        assertEquals(
            TestRoute.ArtistTracks(4, "Nobuo Uematsu"),
            TestRoutes.lenientCodec.decode("/artist/4/tracks?name=Nobuo%20Uematsu")?.route,
        )
        assertEquals(
            TestRoute.ArtistTracks(4, "a b"),
            TestRoutes.lenientCodec.decode("/artist/4/tracks?name=a+b")?.route,
        )
        assertEquals(
            TestRoute.ArtistTracks(4, ""),
            TestRoutes.lenientCodec.decode("/artist/4/tracks")?.route,
        )
        assertEquals(
            TestRoute.ArtistTracks(4, ""),
            TestRoutes.lenientCodec.decode("/artist/4/tracks?name=")?.route,
        )
    }

    @Test
    fun `optional query parameter rejects when present but invalid and required reject when absent`() {
        assertNull(TestRoutes.lenientCodec.decode("/artist/4/tracks?name=%ZZ"))
        assertEquals(TestRoute.Search("a b"), TestRoutes.lenientCodec.decode("/search?q=a+b")?.route)
        assertNull(TestRoutes.lenientCodec.decode("/search"))
        assertNull(TestRoutes.lenientCodec.decode("/search?q=%ZZ"))
        assertEquals("/search?q=", codec.encode(TestRoute.Search("")))
    }

    @Test
    fun `query policy parse exposes raw named parameters and ignores unknown or empty names`() {
        val decoded = TestRoutes.lenientCodec.decode("/library?x=1&y=a%20b&x=2&=ignored&flag")
        assertEquals(TestRoute.Library, decoded?.route)
        assertEquals(mapOf("x" to "2", "y" to "a%20b", "flag" to ""), decoded?.query)
        assertEquals("a", TestRoutes.lenientCodec.decode("/library?x=1&x=a")?.query?.get("x"))
        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode("/library?%ZZ=1")?.route)
        assertEquals(mapOf("%ZZ" to "1"), TestRoutes.lenientCodec.decode("/library?%ZZ=1")?.query)
    }

    @Test
    fun `query values are raw and rule query arguments decode them`() {
        val decoded = TestRoutes.lenientCodec.decode("/artist/4/tracks?name=Bach&api=http://host")
        assertEquals(TestRoute.ArtistTracks(4, "Bach"), decoded?.route)
        assertEquals(mapOf("name" to "Bach", "api" to "http://host"), decoded?.query)
    }

    // --- syntax policies ---------------------------------------------------------------------

    @Test
    fun `default query policy ignores query string and reject refuses it`() {
        val ignored = codec.decode("/library?x=1")
        assertEquals(TestRoute.Library, ignored?.route)
        assertEquals(emptyMap(), ignored?.query)

        assertNull(TestRoutes.strictCodec.decode("/library?x=1"))
        assertNull(TestRoutes.strictCodec.decode("/library?"))
    }

    @Test
    fun `default query ignore leaves query arguments absent`() {
        assertEquals(
            TestRoute.ArtistTracks(4, ""),
            codec.decode("/artist/4/tracks?name=Bach")?.route,
        )
    }

    @Test
    fun `fragment policy ignores fragment exposing it or rejects it`() {
        val ignored = codec.decode("/library#section")
        assertEquals(TestRoute.Library, ignored?.route)
        assertEquals("section", ignored?.fragment)
        assertEquals("", codec.decode("/library#")?.fragment)
        assertNull(codec.decode("/library")?.fragment)

        assertNull(TestRoutes.strictCodec.decode("/library#section"))
        assertNull(TestRoutes.strictCodec.decode("/library#"))
    }

    @Test
    fun `query is parsed before fragment and fragment may contain question marks`() {
        val decoded = TestRoutes.lenientCodec.decode("/library?x=1#frag?y=2")
        assertEquals(TestRoute.Library, decoded?.route)
        assertEquals(mapOf("x" to "1"), decoded?.query)
        assertEquals("frag?y=2", decoded?.fragment)
        assertEquals("/library", decoded?.path)
    }

    @Test
    fun `absolute URL policy rejects by default and accepts http or https when configured`() {
        assertNull(codec.decode("http://example.com/library"))
        assertNull(codec.decode("https://example.com/library"))
        assertNull(TestRoutes.lenientCodec.decode("ftp://example.com/library"))

        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode("http://example.com/library")?.route)
        assertEquals(
            TestRoute.Library,
            TestRoutes.lenientCodec.decode("HTTPS://example.com:8080/library")?.route,
        )
        assertEquals(TestRoute.Root, TestRoutes.lenientCodec.decode("https://example.com")?.route)
        assertEquals(TestRoute.Root, TestRoutes.lenientCodec.decode("https://example.com/")?.route)
        val withQuery = TestRoutes.lenientCodec.decode("http://example.com:8080/library?x=1#frag")
        assertEquals(TestRoute.Library, withQuery?.route)
        assertEquals(mapOf("x" to "1"), withQuery?.query)
        assertEquals("frag", withQuery?.fragment)
        assertEquals(mapOf("x" to "1"), TestRoutes.lenientCodec.decode("http://example.com?x=1")?.query)
        assertEquals(TestRoute.Root, TestRoutes.lenientCodec.decode("http://example.com?x=1")?.route)
        assertNull(TestRoutes.lenientCodec.decode("//example.com/library"))
    }

    @Test
    fun `trailing slash policy rejects by default and accepts when configured`() {
        assertNull(codec.decode("/library/"))
        assertNull(codec.decode("/library/playlists/7/"))
        assertEquals(TestRoute.Root, codec.decode("/")?.route)

        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode("/library/")?.route)
        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode("/library///")?.route)
        assertEquals(TestRoute.Playlist(7), TestRoutes.lenientCodec.decode("/library/playlists/7/")?.route)
        assertEquals(TestRoute.Root, TestRoutes.lenientCodec.decode("/")?.route)
    }

    @Test
    fun `empty segment policy rejects by default and ignores when configured`() {
        assertNull(codec.decode("/artist//4/tracks"))
        assertNull(TestRoutes.lenientCodec.decode("//library"))

        assertEquals(
            TestRoute.ArtistTracks(4, ""),
            TestRoutes.lenientCodec.decode("/artist//4/tracks")?.route,
        )
        assertEquals(
            TestRoute.ArtistTracks(4, ""),
            TestRoutes.lenientCodec.decode("/artist/4//tracks")?.route,
        )
    }

    @Test
    fun `whitespace policy rejects by default and trims when configured`() {
        assertNull(codec.decode(" /library "))
        assertNull(codec.decode("/library\n"))
        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode(" /library ")?.route)
        assertEquals(TestRoute.Library, TestRoutes.lenientCodec.decode("\t/library\n")?.route)
        assertNull(TestRoutes.lenientCodec.decode("   "))
        assertNull(TestRoutes.lenientCodec.decode("/lib rary"))
    }

    @Test
    fun `decoded route path is the rooted pathname before canonicalisation hooks`() {
        val decoded = TestRoutes.lenientCodec.decode(" https://example.com/library/7?x=1#frag ")
        assertNull(decoded) // /library/7 is not a route
        val settings = TestRoutes.lenientCodec.decode("/settings")
        assertEquals(TestRoute.Settings, settings?.route)
        assertEquals("/settings", settings?.path)
        assertNull(settings?.query?.get("x"))
    }

    // --- hooks and helpers -------------------------------------------------------------------

    @Test
    fun `canonicalize path hook prepends the default tab for tab-less paths`() {
        val codec = TestRoutes.lenientCodec
        assertEquals(TestRoute.Settings, codec.decode("/settings")?.route)
        assertEquals(TestRoute.Settings, codec.decode("/home/settings")?.route)
        assertEquals("/home/settings", codec.encode(TestRoute.Settings))
        assertNull(codec.decode("/playlists/7"))
        assertNull(codec.decode("/home/library"))
    }

    @Test
    fun `route filter gates decode and needsCanonicalization but not encode`() {
        val codec = TestRoutes.lenientCodec
        assertNull(codec.decode("/hidden"))
        assertEquals("/hidden", codec.encode(TestRoute.Hidden))
        assertTrue(codec.needsCanonicalization("/hidden"))
        assertFalse(codec.needsCanonicalization("/library"))
        assertTrue(codec.needsCanonicalization("/not-a-route"))

        assertEquals(TestRoute.Hidden, codec.decode("/hidden") { true }?.route)
        assertFalse(codec.needsCanonicalization("/hidden") { true })
        assertEquals(TestRoute.Library, codec.decodeRoute("/library"))
        assertNull(codec.decodeRoute("/hidden"))
    }

    @Test
    fun `needsCanonicalization follows decode success`() {
        assertFalse(codec.needsCanonicalization("/library"))
        assertTrue(codec.needsCanonicalization("/unknown"))
        assertTrue(codec.needsCanonicalization("/library/"))
        assertFalse(TestRoutes.lenientCodec.needsCanonicalization("/library/"))
        assertFalse(codec.needsCanonicalization("/library?"))
        assertTrue(TestRoutes.strictCodec.needsCanonicalization("/library?"))
        assertFalse(codec.needsCanonicalization("/library?x=1"))
    }

    @Test
    fun `encode returns null when no rule matches a route type`() {
        val onlyRoot = RouteUrlCodec<TestRoute>(
            listOf(
                RouteRule(
                    pattern = RoutePattern.ROOT,
                    encode = { route -> if (route == TestRoute.Root) emptyMap() else null },
                    decode = { TestRoute.Root },
                ),
            ),
        )
        assertEquals("/", onlyRoot.encode(TestRoute.Root))
        assertNull(onlyRoot.encode(TestRoute.Library))
        assertNull(onlyRoot.decode("/library"))
    }

    @Test
    fun `encode returns null when an argument has no valid URL form`() {
        assertEquals("/tag/abc", codec.encode(TestRoute.Tagged("abc")))
        assertNull(codec.encode(TestRoute.Tagged("")))
    }

    private fun decodePicker(url: String): TestRoute? = TestRoutes.lenientCodec.decodeRoute(url) as? TestRoute.Picker
}
