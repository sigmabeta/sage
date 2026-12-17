package net.sigmabeta.sage.common.routeurl

private const val SCHEME_SEPARATOR_LENGTH = 3
private const val ROOT_PATH_LENGTH = 1

/**
 * The result of decoding one URL: the typed [route] plus the parsed URL parts.
 *
 * [path] is the rooted pathname after trimming, absolute-URL stripping, trailing-slash handling and
 * removal of query and fragment, but before the options' `canonicalizePath` hook. [query] holds raw
 * query parameter values (still encoded) when [QueryPolicy.Parse] is used; other policies leave it
 * empty. [fragment] is the text after `#`, or null when the input had no fragment (with
 * [FragmentPolicy.Ignore]; [FragmentPolicy.Reject] returns no decoded route).
 */
data class DecodedRoute<R : Any>(
    val route: R,
    val path: String,
    val query: Map<String, String>,
    val fragment: String?,
)

/**
 * Pure route ↔ URL codec generic over the app's route type [R].
 *
 * [encode] returns the canonical URL for [route], or null when no rule produces a URL (an admin-only
 * destination, a conditional route, or an argument without a URL form).
 *
 * [decode] accepts a rooted pathname, or an absolute URL when configured, under the [options]
 * syntax policies, matches the path against the [rules] in order, decodes typed arguments and query
 * parameters, and returns the [DecodedRoute]. It returns null for an unknown path, a malformed or
 * disallowed URL, or a route denied by the filter hook. [decodeRoute] returns just the route.
 *
 * [needsCanonicalization] defaults to `decode(...) == null`: true when the host fell back to another
 * route because this URL named none (or the host policy withheld it), so the history entry should be
 * rewritten. It is open so an app can layer a different policy.
 */
open class RouteUrlCodec<R : Any>(
    private val rules: List<RouteRule<R>>,
    private val options: RouteUrlOptions<R> = RouteUrlOptions(),
) {
    init {
        require(rules.isNotEmpty()) { "A route URL codec needs at least one rule" }
    }

    /** The canonical URL for [route], or null when it has no URL. */
    fun encode(route: R): String? {
        for (rule in rules) {
            val url = rule.encodeRoute(route)
            if (url != null) return url
        }
        return null
    }

    /** Decodes [input] using the [options] route filter, or null when it names no allowed route. */
    fun decode(input: String): DecodedRoute<R>? = decode(input, options.routeFilter)

    /** Decodes [input], applying [accept] instead of the [options] route filter. */
    fun decode(input: String, accept: (R) -> Boolean): DecodedRoute<R>? =
        decodeWith(input, options.syntax(), accept)

    /** The typed route for [input], or null when it names no allowed route. */
    fun decodeRoute(input: String, accept: (R) -> Boolean = options.routeFilter): R? =
        decode(input, accept)?.route

    /** True when [input] does not decode to an allowed route, so a host should canonicalise it. */
    open fun needsCanonicalization(input: String, accept: (R) -> Boolean = options.routeFilter): Boolean =
        decode(input, accept) == null

    internal fun decodeDeepLink(
        input: String,
        syntax: UrlSyntax,
        linkable: (R) -> Boolean,
    ): DecodedRoute<R>? = decodeWith(input, syntax) { route -> options.routeFilter(route) && linkable(route) }

    private fun decodeWith(input: String, syntax: UrlSyntax, accept: (R) -> Boolean): DecodedRoute<R>? {
        val parsed = parseUrl(input, syntax) ?: return null
        val segments = options.canonicalizePath(parsed.segments)
        val route = rules.firstNotNullOfOrNull { rule ->
            rule.decodeRoute(segments, parsed.query)?.let(rule.decode)
        }
        return route?.takeIf(accept)?.let {
            DecodedRoute(route = it, path = parsed.path, query = parsed.query, fragment = parsed.fragment)
        }
    }
}

internal data class ParsedUrl(
    val path: String,
    val segments: List<String>,
    val query: Map<String, String>,
    val fragment: String?,
)

internal fun parseUrl(input: String, syntax: UrlSyntax): ParsedUrl? =
    normalizeInput(input, syntax)?.let { text -> splitUrlParts(text, syntax) }

private fun splitUrlParts(text: String, syntax: UrlSyntax): ParsedUrl? {
    val fragmentParts = splitFragment(text, syntax.fragment)
    val queryParts = fragmentParts?.let { splitQuery(it.head, syntax.query) }
    return parseParts(fragmentParts, queryParts, syntax)
}

private fun parseParts(fragmentParts: SplitText?, queryParts: SplitText?, syntax: UrlSyntax): ParsedUrl? {
    if (fragmentParts == null || queryParts == null) return null
    val path = parsePath(queryParts.head, syntax)
    val query = if (syntax.query == QueryPolicy.Parse) parseQuery(queryParts.tail.orEmpty()) else emptyMap()
    return path?.let {
        ParsedUrl(path = it.path, segments = it.segments, query = query, fragment = fragmentParts.tail)
    }
}

private data class SplitText(val head: String, val tail: String?)

private data class PathMatch(val path: String, val segments: List<String>)

private fun normalizeInput(input: String, syntax: UrlSyntax): String? {
    val checked = when (syntax.whitespace) {
        WhitespacePolicy.Reject -> input.takeIf { text -> text.none { it.isWhitespace() } }
        WhitespacePolicy.Trim -> input.trim()
    }?.takeIf { it.isNotEmpty() } ?: return null
    val startsWithHttp = checked.startsWith("http://", ignoreCase = true) ||
        checked.startsWith("https://", ignoreCase = true)
    return when {
        startsWithHttp && syntax.absoluteUrls == AbsoluteUrlPolicy.AcceptHttp -> absoluteUrlPath(checked)
        startsWithHttp -> null
        else -> checked
    }
}

private fun splitFragment(text: String, policy: FragmentPolicy): SplitText? {
    val hashIndex = text.indexOf('#')
    return when {
        hashIndex < 0 -> SplitText(text, null)
        policy == FragmentPolicy.Reject -> null
        else -> SplitText(text.substring(0, hashIndex), text.substring(hashIndex + 1))
    }
}

private fun splitQuery(text: String, policy: QueryPolicy): SplitText? {
    val questionIndex = text.indexOf('?')
    return when {
        questionIndex < 0 -> SplitText(text, "")
        policy == QueryPolicy.Reject -> null
        else -> SplitText(text.substring(0, questionIndex), text.substring(questionIndex + 1))
    }
}

private fun parsePath(pathText: String, syntax: UrlSyntax): PathMatch? =
    normalizedPath(pathText, syntax)?.let { trimmed ->
        pathSegments(trimmed, syntax.emptySegments)?.let { segments -> PathMatch(trimmed, segments) }
    }

private fun normalizedPath(pathText: String, syntax: UrlSyntax): String? = when {
    !pathText.startsWith("/") || pathText.startsWith("//") -> null
    pathText.length == ROOT_PATH_LENGTH || !pathText.endsWith("/") -> pathText
    syntax.trailingSlash == TrailingSlashPolicy.Reject -> null
    else -> pathText.trimEnd('/').ifEmpty { "/" }
}

private fun pathSegments(trimmedPath: String, policy: EmptySegmentPolicy): List<String>? =
    if (trimmedPath == "/") {
        emptyList()
    } else {
        val raw = trimmedPath.removePrefix("/").split('/')
        when {
            raw.none { it.isEmpty() } -> raw
            policy == EmptySegmentPolicy.Reject -> null
            else -> raw.filter { it.isNotEmpty() }
        }
    }

private fun absoluteUrlPath(url: String): String {
    val authorityStart = url.indexOf("://") + SCHEME_SEPARATOR_LENGTH
    val pathStart = (authorityStart until url.length).firstOrNull { isUrlPathDelimiter(url[it]) }
    if (pathStart == null) return "/"
    val rest = url.substring(pathStart)
    return if (rest.startsWith("/")) rest else "/$rest"
}

private fun isUrlPathDelimiter(char: Char): Boolean = when (char) {
    '/', '?', '#' -> true
    else -> false
}

private fun parseQuery(raw: String): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    return raw.split('&')
        .filter { it.isNotEmpty() }
        .map { pair ->
            val separator = pair.indexOf('=')
            val key = if (separator < 0) pair else pair.substring(0, separator)
            val value = if (separator < 0) "" else pair.substring(separator + 1)
            key to value
        }
        .filter { (key, _) -> key.isNotEmpty() }
        .toMap()
}
