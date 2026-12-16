package net.sigmabeta.sage.common.routeurl

/** The length of `://` between a deep-link scheme and its path. */
private const val SCHEME_SEPARATOR_LENGTH = 3

/**
 * Policy for [DeepLinkParser].
 *
 * - [scheme] is the app's custom URL scheme, without `://` (for example `myapp`). It matches
 *   case-insensitively; a link with any other scheme is rejected even when [allowBarePath] is true.
 *   Null means only bare paths are accepted.
 * - [allowBarePath] accepts a path without the scheme, with or without a leading `/`: `/browse` and
 *   `browse` both decode to the same route. Use it for desktop launch arguments.
 * - [query], [fragment], [trailingSlash], [emptySegments] and [whitespace] choose the strict or
 *   lenient grammar the app wants for external links. They default to the strict choices: any query,
 *   fragment, trailing slash, empty segment or whitespace rejects the link.
 * - [linkable] gates the decoded typed route: a route the app does not expose as a link (a
 *   device-local screen, a "nowhere" marker) returns null. The codec's own `routeFilter` also still
 *   applies.
 */
data class DeepLinkPolicy<R : Any>(
    val scheme: String? = null,
    val allowBarePath: Boolean = false,
    val query: QueryPolicy = QueryPolicy.Reject,
    val fragment: FragmentPolicy = FragmentPolicy.Reject,
    val trailingSlash: TrailingSlashPolicy = TrailingSlashPolicy.Reject,
    val emptySegments: EmptySegmentPolicy = EmptySegmentPolicy.Reject,
    val whitespace: WhitespacePolicy = WhitespacePolicy.Reject,
    val linkable: (R) -> Boolean = { true },
) {
    init {
        require(scheme == null || (scheme.isNotEmpty() && "://" !in scheme)) {
            "A deep-link scheme is a bare name without ://"
        }
    }
}

/**
 * Parses a native deep link to the app's typed route through a [RouteUrlCodec].
 *
 * The link text is matched against the [policy] scheme or bare path, then the remainder is decoded
 * with the codec's rules under the policy's own URL grammar (not the codec's path options), and the
 * typed route is returned. Any mismatch, disallowed input, unknown route or route rejected by the
 * policy's `linkable` predicate or the codec's `routeFilter` returns null; the host ignores it
 * rather than showing an error.
 */
class DeepLinkParser<R : Any>(
    private val codec: RouteUrlCodec<R>,
    private val policy: DeepLinkPolicy<R> = DeepLinkPolicy(),
) {
    /** The typed route for [text], or null when [text] is not an allowed app link. */
    fun parse(text: String): R? = trimmedText(text)?.let { trimmed ->
        linkPath(trimmed)?.let { path -> codec.decodeDeepLink(path, policy.syntax(), policy.linkable)?.route }
    }

    private fun trimmedText(text: String): String? = when (policy.whitespace) {
        WhitespacePolicy.Reject -> text.takeIf { candidate -> candidate.none { it.isWhitespace() } }
        WhitespacePolicy.Trim -> text.trim().takeIf { it.isNotEmpty() }
    }

    private fun linkPath(text: String): String? {
        val scheme = policy.scheme
        return when {
            scheme != null && text.startsWith("$scheme://", ignoreCase = true) ->
                "/" + text.substring(scheme.length + SCHEME_SEPARATOR_LENGTH)

            !policy.allowBarePath -> null

            text.startsWith("/") -> text

            "://" in text -> null

            else -> "/$text"
        }
    }

    private fun DeepLinkPolicy<R>.syntax(): UrlSyntax = UrlSyntax(
        absoluteUrls = AbsoluteUrlPolicy.Reject,
        query = query,
        fragment = fragment,
        trailingSlash = trailingSlash,
        emptySegments = emptySegments,
        whitespace = whitespace,
    )
}
