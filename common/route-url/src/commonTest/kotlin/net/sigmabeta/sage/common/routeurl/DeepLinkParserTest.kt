package net.sigmabeta.sage.common.routeurl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DeepLinkParserTest {
    private val strict = DeepLinkParser(
        codec = TestRoutes.defaultCodec,
        policy = DeepLinkPolicy(scheme = "myapp"),
    )

    @Test
    fun `scheme matches case-insensitively and returns the typed route`() {
        assertEquals(TestRoute.Library, strict.parse("myapp://library"))
        assertEquals(TestRoute.Library, strict.parse("MYAPP://library"))
        assertEquals(TestRoute.Playlist(7), strict.parse("MyApp://library/playlists/7"))
        assertEquals(TestRoute.Root, strict.parse("myapp://"))
    }

    @Test
    fun `other schemes and bare paths are rejected by default`() {
        assertNull(strict.parse("other://library"))
        assertNull(strict.parse("http://library"))
        assertNull(strict.parse("/library"))
        assertNull(strict.parse("library"))
        assertNull(strict.parse(""))
        assertNull(strict.parse("myapp://not-a-route"))
    }

    @Test
    fun `strict deep link policy rejects query fragment trailing slash empty segments and whitespace`() {
        assertNull(strict.parse("myapp://library?x=1"))
        assertNull(strict.parse("myapp://library?"))
        assertNull(strict.parse("myapp://library#frag"))
        assertNull(strict.parse("myapp://library#"))
        assertNull(strict.parse("myapp://library/"))
        assertNull(strict.parse("myapp://artist//4/tracks"))
        assertNull(strict.parse(" myapp://library"))
        assertNull(strict.parse("myapp://library "))
        assertNull(strict.parse("myapp://lib rary"))
    }

    @Test
    fun `lenient policy accepts bare paths with or without a leading slash`() {
        val parser = DeepLinkParser(
            codec = TestRoutes.lenientCodec,
            policy = DeepLinkPolicy(
                scheme = "myapp",
                allowBarePath = true,
                query = QueryPolicy.Ignore,
                fragment = FragmentPolicy.Ignore,
                trailingSlash = TrailingSlashPolicy.Accept,
                emptySegments = EmptySegmentPolicy.Ignore,
                whitespace = WhitespacePolicy.Trim,
            ),
        )
        assertEquals(TestRoute.Library, parser.parse("myapp://library"))
        assertEquals(TestRoute.Library, parser.parse("/library"))
        assertEquals(TestRoute.Library, parser.parse("library"))
        assertEquals(TestRoute.Library, parser.parse("  /library  "))
        assertEquals(TestRoute.Playlist(7), parser.parse("library/playlists/7"))
        assertEquals(TestRoute.Playlist(7), parser.parse("myapp://library/playlists/7/"))
        assertEquals(TestRoute.Library, parser.parse("myapp://library?x=1#frag"))
        assertEquals(TestRoute.Settings, parser.parse("myapp://settings"))
        assertEquals(TestRoute.ArtistTracks(4, ""), parser.parse("myapp://artist//4/tracks?name=Bach"))
        assertNull(parser.parse("other://library"))
        assertNull(parser.parse("ftp://host/library"))
        assertNull(parser.parse("myapp://lib rary"))
    }

    @Test
    fun `bare path without scheme policy accepts only bare paths`() {
        val parser = DeepLinkParser(
            codec = TestRoutes.defaultCodec,
            policy = DeepLinkPolicy(allowBarePath = true),
        )
        assertEquals(TestRoute.Library, parser.parse("/library"))
        assertEquals(TestRoute.Library, parser.parse("library"))
        assertNull(parser.parse("myapp://library"))
        assertNull(parser.parse("https://host/library"))
    }

    @Test
    fun `query policy parse feeds query arguments in a deep link`() {
        val parser = DeepLinkParser(
            codec = TestRoutes.defaultCodec,
            policy = DeepLinkPolicy(
                scheme = "myapp",
                query = QueryPolicy.Parse,
            ),
        )
        assertEquals(
            TestRoute.ArtistTracks(4, "Nobuo Uematsu"),
            parser.parse("myapp://artist/4/tracks?name=Nobuo%20Uematsu"),
        )
        assertEquals(TestRoute.ArtistTracks(4, ""), parser.parse("myapp://artist/4/tracks"))
        assertNull(parser.parse("myapp://artist/4/tracks?name=%ZZ"))
        assertNull(parser.parse("myapp://library#frag"))
    }

    @Test
    fun `linkable predicate rejects unlinked routes and accepts the rest`() {
        val parser = DeepLinkParser(
            codec = TestRoutes.lenientCodec,
            policy = DeepLinkPolicy(
                scheme = "myapp",
                query = QueryPolicy.Ignore,
                trailingSlash = TrailingSlashPolicy.Accept,
                linkable = { route -> route != TestRoute.Root && route != TestRoute.Settings },
            ),
        )
        assertNull(parser.parse("myapp://"))
        assertNull(parser.parse("myapp://settings"))
        assertEquals(TestRoute.Library, parser.parse("myapp://library"))
        assertNull(parser.parse("myapp://hidden")) // codec routeFilter also applies
    }

    @Test
    fun `linkable predicate can reject an otherwise valid route type`() {
        val parser = DeepLinkParser(
            codec = TestRoutes.defaultCodec,
            policy = DeepLinkPolicy(
                scheme = "myapp",
                linkable = { route -> route !is TestRoute.Playlist },
            ),
        )
        assertNull(parser.parse("myapp://library/playlists/7"))
        assertEquals(TestRoute.Library, parser.parse("myapp://library"))
    }

    @Test
    fun `deep link decode reports no canonicalization for a fully valid link`() {
        val codec = TestRoutes.lenientCodec
        val parser = DeepLinkParser(
            codec = codec,
            policy = DeepLinkPolicy(
                scheme = "myapp",
                query = QueryPolicy.Parse,
                trailingSlash = TrailingSlashPolicy.Accept,
            ),
        )
        val route = parser.parse("myapp://library/playlists/7")
        assertEquals(TestRoute.Playlist(7), route)
        assertFalse(codec.needsCanonicalization("/library/playlists/7"))
    }
}
