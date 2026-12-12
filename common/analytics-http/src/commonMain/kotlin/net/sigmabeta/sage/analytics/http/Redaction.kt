package net.sigmabeta.sage.analytics.http

/** The length [redact] caps free text at unless told otherwise. */
const val DEFAULT_REDACTED_LENGTH = 256

/** What [capLength] puts at the end of truncated text. */
const val TRUNCATION_MARKER = "…"

/** What [redactPaths] puts in place of a URL's authority and leading path. */
private const val ELIDED = "…"

// `scheme://…` up to whitespace, a quote, a bracket or a pipe, and not inside a longer word. A
// backslash stays in the match: inside a URL it is a path separator (`file://C:\Users\me\a.txt`).
private val URL = Regex("""(?<![A-Za-z0-9+.-])[A-Za-z][A-Za-z0-9+.-]*://[^\s"'<>()\[\]{}|^`]*""")

// The separators a URL's path is split on.
private val URL_SEPARATORS = charArrayOf('/', '\\')

// Punctuation that usually ends the sentence around a URL rather than the URL itself.
private val URL_TRAILING_PUNCTUATION = charArrayOf(',', '.', ';', ':', '!')

// `C:\a\b` or `C:/a/b`, not preceded by a word character (so `abc:/x` is not a drive).
private val WINDOWS_PATH = Regex("""(?<![A-Za-z0-9])[A-Za-z]:[\\/](?:[^\s"'<>|?*:\\/]+[\\/])*[^\s"'<>|?*:\\/]*""")

// `/a/b...` (at least two segments) or `~/a...`, where the leading `/` or `~` starts a token, so
// relative paths and fractions survive.
private val UNIX_PATH = Regex("""(?<![\w.~/:\\-])(?:~|/[^\s"'<>|?*/]+)/(?:[^\s"'<>|?*/]+/)*[^\s"'<>|?*/]*""")

// An optional `host.name/` or `/` before an address, as Java's `InetAddress.toString()` writes it.
private const val HOST_PREFIX = """(?:[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*/|/)?"""

private const val OCTET = """(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)"""

// An IPv4 address with an optional port.
private val IPV4 = Regex("""(?<![\w.:/-])$HOST_PREFIX$OCTET(?:\.$OCTET){3}(?::\d{1,5})?(?!\w|\.\d)""")

// A bracketed IPv6 address: at least two colons and a hex digit, an optional zone and port.
private val BRACKETED_IPV6 =
    Regex("""(?<![\w.:/-])$HOST_PREFIX\[(?=[^\]]*[0-9A-Fa-f])[0-9A-Fa-f.]*(?::[0-9A-Fa-f.]*){2,}(?:%[\w.-]+)?\](?::\d{1,5})?""")

// Something shaped like a bare IPv6 address; [isIpv6] decides, so times and `a::b` survive.
private val BARE_IPV6_CANDIDATE =
    Regex("""(?<![\w.:/-])$HOST_PREFIX([0-9A-Fa-f]{0,4}(?::[0-9A-Fa-f]{0,4}){2,7})(?:%[\w.-]+)?(?![\w:]|\.\w)""")

private const val FULL_IPV6_COLONS = 7

// `::` alone takes two colons; a third rules out `a::b`.
private const val MIN_COMPRESSED_IPV6_COLONS = 3

// The host a failed DNS lookup names, as Android and OkHttp quote it.
private val RESOLVE_HOST = Regex("""(resolve host ")[^"]*(")""", RegexOption.IGNORE_CASE)

private const val HEX_RADIX = 16

// `%` plus two hex digits.
private const val ESCAPE_LENGTH = 3

/**
 * Removes locations from [text] that can identify a user or a server. Network addresses go entirely;
 * paths and URLs keep only their last segment:
 *
 * - A URL with any scheme (`https`, `file`, `content`, …) becomes `scheme://…/last`. Userinfo, host,
 *   port, the rest of the path, the query and the fragment are dropped, and the last segment is
 *   percent-decoded (`content://…/tree/primary%3AMusic%2FJohn%20Smith` → `content://…/John Smith`).
 *   A URL without a path becomes `scheme://…`. A backslash in a URL separates path segments like a
 *   slash (`file://C:\Users\me\a.txt` → `file://…/a.txt`).
 * - An absolute Unix path (`/home/me/a.txt`), a home-relative one (`~/Music/a.txt`) or a Windows path
 *   (`C:\Users\me\a.txt`) becomes its file name (`a.txt`).
 * - An IPv4 address, with an optional leading `/` or `host.name/` and an optional `:port`, becomes
 *   `…` (`myserver.lan/192.168.1.20` → `…`). So does an IPv6 address: bracketed with at least two
 *   colons, or bare when it has `::` and at least three colons or all eight groups. A time such as
 *   `12:30:45` and Kotlin text such as `a::b` are left alone.
 * - The quoted host after `resolve host` becomes `"…"`. Host names elsewhere are kept: a generic
 *   `a.b.c` rule would also take class names such as `java.net.UnknownHostException`.
 *
 * Paths are found as space-free runs. A path with a space in it is handled run by run, so
 * `/home/John Smith/a.txt` becomes `John Smith/a.txt`: the text after the space is not treated as part
 * of the path. Text without a path or URL is returned unchanged.
 *
 * Known limits, kept on purpose or not yet handled:
 * - The last segment is kept by design, so a secret there survives
 *   (`https://h.example/a/tok_SECRET` → `https://…/tok_SECRET`), and so does a user name that ends a
 *   path (`/Users/alice` → `alice`).
 * - A scheme-relative URL (`//cdn.example/x/y.js`) and a `~user/…` path are left whole, host and
 *   user name included.
 */
fun redactPaths(text: String): String = text
    .replace(URL) { reduceUrl(it.value) }
    .replace(RESOLVE_HOST) { "${it.groupValues[1]}$ELIDED${it.groupValues[2]}" }
    .replace(BRACKETED_IPV6, ELIDED)
    .replace(BARE_IPV6_CANDIDATE) { if (isIpv6(it.groupValues[1])) ELIDED else it.value }
    .replace(IPV4, ELIDED)
    .replace(WINDOWS_PATH) { basename(it.value) }
    .replace(UNIX_PATH) { basename(it.value) }

/**
 * Returns [text] unchanged when it is at most [max] characters long, otherwise a prefix followed by
 * [TRUNCATION_MARKER], at most [max] long. The cut never splits a surrogate pair, so the result can be
 * one shorter than [max]. A [max] below 1 yields an empty string.
 */
fun capLength(text: String, max: Int): String = when {
    max < 1 -> ""

    text.length <= max -> text

    else -> {
        val cut = max - TRUNCATION_MARKER.length
        val safeCut = if (cut > 0 && text[cut - 1].isHighSurrogate()) cut - 1 else cut
        text.take(safeCut) + TRUNCATION_MARKER
    }
}

/** [redactPaths] then [capLength]: apply it to every free-text attribute before it is recorded. */
fun redact(text: String, max: Int = DEFAULT_REDACTED_LENGTH): String = capLength(redactPaths(text), max)

private fun reduceUrl(match: String): String {
    val url = match.trimEnd(*URL_TRAILING_PUNCTUATION)
    val trailing = match.substring(url.length)
    val scheme = url.substringBefore("://")
    val rest = url.substringAfter("://")
        .substringBefore('#')
        .substringBefore('?')
    // The authority ends at the first separator of either kind; without one there is no path.
    val pathStart = rest.indexOfAny(URL_SEPARATORS)
    val path = if (pathStart < 0) "" else rest.substring(pathStart + 1).trimEnd(*URL_SEPARATORS)
    val segment = percentDecode(path.substring(path.lastIndexOfAny(URL_SEPARATORS) + 1))
        .let { it.substring(it.lastIndexOfAny(charArrayOf('/', '\\', ':')) + 1) }
    val reduced = if (segment.isEmpty()) "$scheme://$ELIDED" else "$scheme://$ELIDED/$segment"
    return reduced + trailing
}

private fun isIpv6(candidate: String): Boolean {
    val colons = candidate.count { it == ':' }
    val compressed = "::" in candidate && colons >= MIN_COMPRESSED_IPV6_COLONS
    val full = colons == FULL_IPV6_COLONS && candidate.split(':').none { it.isEmpty() }
    return compressed || full
}

private fun basename(path: String): String {
    val trimmed = path.trimEnd('/', '\\')
    return trimmed.substring(trimmed.lastIndexOfAny(charArrayOf('/', '\\')) + 1)
}

/** Decodes `%XX` escapes as UTF-8; a malformed escape is kept as it is. */
private fun percentDecode(text: String): String {
    if ('%' !in text) return text
    val bytes = mutableListOf<Byte>()
    var index = 0
    while (index < text.length) {
        index = decodeRun(text, index, bytes)
    }
    return bytes.toByteArray().decodeToString()
}

/** Appends the bytes of one escape, or of the plain run up to the next `%`; returns the next index. */
private fun decodeRun(text: String, index: Int, bytes: MutableList<Byte>): Int {
    val escaped = escapedByteAt(text, index)
    if (escaped != null) {
        bytes += escaped
        return index + ESCAPE_LENGTH
    }
    val nextEscape = text.indexOf('%', index + 1)
    val end = if (nextEscape < 0) text.length else nextEscape
    bytes += text.substring(index, end).encodeToByteArray().toList()
    return end
}

private fun escapedByteAt(text: String, index: Int): Byte? {
    val digits = text.substring(index, minOf(index + ESCAPE_LENGTH, text.length))
    val isEscape = digits.length == ESCAPE_LENGTH && digits[0] == '%' && digits.drop(1).all { it.isHexDigit() }
    return if (isEscape) digits.drop(1).toInt(HEX_RADIX).toByte() else null
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
