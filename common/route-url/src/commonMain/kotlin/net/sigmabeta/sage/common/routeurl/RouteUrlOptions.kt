package net.sigmabeta.sage.common.routeurl

/** Whether a route URL may be given as an absolute `http://` or `https://` URL. */
enum class AbsoluteUrlPolicy {
    /** Only a rooted pathname (`/…`) is accepted. */
    Reject,

    /** A case-insensitive `http://` or `https://` URL is accepted; its path, query and fragment are decoded. */
    AcceptHttp,
}

/** How a `?query` part is treated. */
enum class QueryPolicy {
    /** Ignore it; query parameters and query arguments are unavailable to rules. */
    Ignore,

    /** Parse it into named parameters; rule query arguments are decoded and unknown params are ignored. */
    Parse,

    /** Reject a URL that carries `?`. */
    Reject,
}

/** How a `#fragment` part is treated. */
enum class FragmentPolicy {
    /** Ignore it when decoding; the fragment is still exposed on [DecodedRoute.fragment]. */
    Ignore,

    /** Reject a URL that carries `#`. */
    Reject,
}

/** How a trailing `/` on a non-root path is treated. */
enum class TrailingSlashPolicy {
    /** Reject `/a/` (the root `/` is always valid). */
    Reject,

    /** Accept `/a/` as `/a`, removing trailing slashes before matching. */
    Accept,
}

/** How an empty segment between slashes (`/a//b`) is treated. */
enum class EmptySegmentPolicy {
    /** Reject any empty segment. */
    Reject,

    /** Ignore empty segments, collapsing `/a//b` to `/a/b`. */
    Ignore,
}

/** How whitespace in the input text is treated. */
enum class WhitespacePolicy {
    /** Reject the input if it contains any whitespace. */
    Reject,

    /** Trim leading and trailing whitespace before parsing; inner whitespace stays in the path. */
    Trim,
}

/**
 * Policies and hooks for [RouteUrlCodec]. Every default is explicit; an app chooses the values that
 * match its URL grammar rather than relying on a silent normalisation.
 *
 * - [routeFilter] gates decoding (and [RouteUrlCodec.needsCanonicalization]). Encoding is governed by
 *   the rule table and argument codecs, so a capability that hides a route from URLs denies its
 *   decode without changing which destinations the app can write. A per-call filter can be passed to
 *   [RouteUrlCodec.decode] when the policy varies by call.
 * - [canonicalizePath] runs on the decoded path segments before rule matching, the tab
 *   canonicalisation hook: a tabbed app can prepend its default tab when a short path omitted it
 *   (`/settings` becomes `/home/settings`), so one canonical rule matches both shapes. The hook
 *   returns the segments to match; the default matches them unchanged.
 */
data class RouteUrlOptions<R : Any>(
    val absoluteUrls: AbsoluteUrlPolicy = AbsoluteUrlPolicy.Reject,
    val query: QueryPolicy = QueryPolicy.Ignore,
    val fragment: FragmentPolicy = FragmentPolicy.Ignore,
    val trailingSlash: TrailingSlashPolicy = TrailingSlashPolicy.Reject,
    val emptySegments: EmptySegmentPolicy = EmptySegmentPolicy.Reject,
    val whitespace: WhitespacePolicy = WhitespacePolicy.Reject,
    val routeFilter: (R) -> Boolean = { true },
    val canonicalizePath: (List<String>) -> List<String> = { it },
)

internal data class UrlSyntax(
    val absoluteUrls: AbsoluteUrlPolicy,
    val query: QueryPolicy,
    val fragment: FragmentPolicy,
    val trailingSlash: TrailingSlashPolicy,
    val emptySegments: EmptySegmentPolicy,
    val whitespace: WhitespacePolicy,
)

internal fun <R : Any> RouteUrlOptions<R>.syntax(): UrlSyntax = UrlSyntax(
    absoluteUrls = absoluteUrls,
    query = query,
    fragment = fragment,
    trailingSlash = trailingSlash,
    emptySegments = emptySegments,
    whitespace = whitespace,
)
