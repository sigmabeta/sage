package net.sigmabeta.sage.common.routeurl

internal sealed interface TestRoute {
    data object Root : TestRoute
    data object Library : TestRoute
    data object Admin : TestRoute
    data object Settings : TestRoute
    data object Hidden : TestRoute
    data class Playlist(val id: Long) : TestRoute
    data class ArtistTracks(val artistId: Long, val artistName: String) : TestRoute
    data class Viewer(val songId: Long, val page: Int) : TestRoute
    data class SetlistEntry(val id: Long, val page: Int) : TestRoute
    data class Label(val label: String) : TestRoute
    data class Tagged(val tag: String) : TestRoute
    data class Search(val q: String) : TestRoute
    data class Picker(val pendingIds: List<Long>) : TestRoute
    data class SlugRoute(val slug: Slug) : TestRoute
}

internal data class Slug(val value: String)

internal object SlugArg : RouteArg<Slug> {
    override fun encode(value: Slug): String? =
        value.value.lowercase().takeIf { it.isNotEmpty() && it.all { char -> char in 'a'..'z' || char in '0'..'9' } }

    override fun decode(raw: String): Slug? =
        raw.lowercase().takeIf { it.isNotEmpty() && it.all { char -> char in 'a'..'z' || char in '0'..'9' } }
            ?.let(::Slug)
}

internal object TestRoutes {
    private val positiveTags = RestrictedStringArg.of("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_")

    val rules: List<RouteRule<TestRoute>> = listOf(
        RouteRule(
            pattern = RoutePattern.ROOT,
            encode = { route -> if (route == TestRoute.Root) emptyMap() else null },
            decode = { TestRoute.Root },
        ),
        RouteRule(
            pattern = routePattern { literal("library") },
            encode = { route -> if (route == TestRoute.Library) emptyMap() else null },
            decode = { TestRoute.Library },
        ),
        // A tab-less alias: decoding accepts it, encoding still prefers the canonical rule above.
        RouteRule(
            pattern = routePattern { literal("lib") },
            encode = { route -> if (route == TestRoute.Library) emptyMap() else null },
            decode = { TestRoute.Library },
        ),
        RouteRule(
            pattern = routePattern {
                literal("library")
                literal("playlists")
                arg("id", PositiveLongArg)
            },
            encode = { route -> if (route is TestRoute.Playlist) mapOf("id" to route.id) else null },
            decode = { values -> values.long("id")?.let(TestRoute::Playlist) },
        ),
        RouteRule(
            pattern = routePattern {
                literal("artist")
                arg("id", PositiveLongArg)
                literal("tracks")
            },
            query = listOf(
                queryArg("name", PercentEncodedStringArg(plusAsSpace = true), required = false),
            ),
            encode = { route ->
                if (route is TestRoute.ArtistTracks) {
                    mapOf("id" to route.artistId, "name" to route.artistName)
                } else {
                    null
                }
            },
            decode = { values ->
                values.long("id")?.let { id -> TestRoute.ArtistTracks(id, values.string("name").orEmpty()) }
            },
        ),
        RouteRule(
            pattern = routePattern {
                literal("viewer")
                arg("songId", PositiveLongArg)
                arg("page", NonNegativeIntArg)
            },
            encode = { route ->
                if (route is TestRoute.Viewer) mapOf("songId" to route.songId, "page" to route.page) else null
            },
            decode = { values ->
                val songId = values.long("songId")
                val page = values.int("page")
                if (songId != null && page != null) TestRoute.Viewer(songId, page) else null
            },
        ),
        // Multi-segment destination path.
        RouteRule(
            pattern = routePattern {
                literal("songs")
                literal("viewer")
                literal("setlist")
                arg("id", PositiveLongArg)
                arg("page", NonNegativeIntArg)
            },
            encode = { route ->
                if (route is TestRoute.SetlistEntry) mapOf("id" to route.id, "page" to route.page) else null
            },
            decode = { values ->
                val id = values.long("id")
                val page = values.int("page")
                if (id != null && page != null) TestRoute.SetlistEntry(id, page) else null
            },
        ),
        RouteRule(
            pattern = routePattern {
                literal("label")
                arg("value", PercentEncodedStringArg())
            },
            encode = { route -> if (route is TestRoute.Label) mapOf("value" to route.label) else null },
            decode = { values -> values.string("value")?.let(TestRoute::Label) },
        ),
        RouteRule(
            pattern = routePattern {
                literal("tag")
                arg("tag", positiveTags)
            },
            encode = { route -> if (route is TestRoute.Tagged) mapOf("tag" to route.tag) else null },
            decode = { values -> values.string("tag")?.let(TestRoute::Tagged) },
        ),
        RouteRule(
            pattern = routePattern { literal("search") },
            query = listOf(queryArg("q", PercentEncodedStringArg(plusAsSpace = true))),
            encode = { route -> if (route is TestRoute.Search) mapOf("q" to route.q) else null },
            decode = { values -> values.string("q")?.let(TestRoute::Search) },
        ),
        RouteRule(
            pattern = routePattern { literal("picker") },
            encode = { route ->
                if (route is TestRoute.Picker && route.pendingIds.isEmpty()) emptyMap() else null
            },
            decode = { TestRoute.Picker(emptyList()) },
        ),
        RouteRule(
            pattern = routePattern {
                literal("home")
                literal("settings")
            },
            encode = { route -> if (route == TestRoute.Settings) emptyMap() else null },
            decode = { TestRoute.Settings },
        ),
        RouteRule(
            pattern = routePattern { literal("hidden") },
            encode = { route -> if (route == TestRoute.Hidden) emptyMap() else null },
            decode = { TestRoute.Hidden },
        ),
        RouteRule(
            pattern = routePattern {
                literal("slug")
                arg("slug", SlugArg)
            },
            encode = { route -> if (route is TestRoute.SlugRoute) mapOf("slug" to route.slug) else null },
            decode = { values -> values.value<Slug>("slug")?.let(TestRoute::SlugRoute) },
        ),
    )

    val defaultCodec = RouteUrlCodec(rules)

    val lenientCodec = RouteUrlCodec(
        rules = rules,
        options = RouteUrlOptions(
            absoluteUrls = AbsoluteUrlPolicy.AcceptHttp,
            query = QueryPolicy.Parse,
            fragment = FragmentPolicy.Ignore,
            trailingSlash = TrailingSlashPolicy.Accept,
            emptySegments = EmptySegmentPolicy.Ignore,
            whitespace = WhitespacePolicy.Trim,
            routeFilter = { it != TestRoute.Hidden },
            canonicalizePath = { segments ->
                if (segments.firstOrNull() == "settings") listOf("home") + segments else segments
            },

        ),
    )

    val strictCodec = RouteUrlCodec(
        rules = rules,
        options = RouteUrlOptions(
            query = QueryPolicy.Reject,
            fragment = FragmentPolicy.Reject,
        ),
    )
}
