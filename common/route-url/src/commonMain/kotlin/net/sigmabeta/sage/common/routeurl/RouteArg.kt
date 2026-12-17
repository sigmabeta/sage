package net.sigmabeta.sage.common.routeurl

/**
 * One typed route argument: how it is written into a URL segment or query value, and how it is read
 * back.
 *
 * Both sides are pure string operations. No platform URL class is used, and no argument silently
 * percent-encodes or percent-decodes: choose an argument implementation whose policy matches the
 * URL grammar (see [RestrictedStringArg], [PercentEncodedStringArg] and [RawStringArg]).
 *
 * [encode] returns null when [value] has no URL form (an id out of range, a character outside the
 * allowed set). The route then has no URL, so [RouteUrlCodec.encode] returns null. [decode] returns
 * null when [raw] is not a valid value, so the rule does not match.
 */
interface RouteArg<T : Any> {
    fun encode(value: T): String?

    fun decode(raw: String): T?
}

/**
 * A positive decimal `Long` (`1..Long.MAX_VALUE`), the id policy for numeric route arguments.
 *
 * Decoding accepts digits only: no sign, no whitespace, no overflow. Leading zeros are accepted
 * (`007` decodes to `7`) and encoding always renders the canonical form.
 */
object PositiveLongArg : RouteArg<Long> {
    override fun encode(value: Long): String? = if (value > 0L) value.toString() else null

    override fun decode(raw: String): Long? =
        if (raw.isDecimalDigits()) raw.toLongOrNull()?.takeIf { it > 0L } else null
}

/**
 * A non-negative decimal `Int` (`0..Int.MAX_VALUE`), for a zero-based index such as a page number.
 *
 * Decoding accepts digits only: no sign, no whitespace, no overflow past `Int.MAX_VALUE`. Leading
 * zeros are accepted and encoding always renders the canonical form.
 */
object NonNegativeIntArg : RouteArg<Int> {
    override fun encode(value: Int): String? = if (value >= 0) value.toString() else null

    override fun decode(raw: String): Int? = if (raw.isDecimalDigits()) {
        raw.toLongOrNull()?.takeIf { it <= Int.MAX_VALUE }?.toInt()
    } else {
        null
    }
}

/**
 * A non-empty string restricted to an explicit set of allowed characters, with no percent
 * encoding or decoding. A character outside the set — including `%` unless it is itself allowed —
 * fails both encoding and decoding.
 */
class RestrictedStringArg(allowedChars: Collection<Char>) : RouteArg<String> {
    private val allowed: Set<Char> = allowedChars.toSet()

    init {
        require(allowed.isNotEmpty()) { "A restricted string argument needs at least one allowed character" }
    }

    /** True when [value] is non-empty and every character is in the allowed set. */
    fun accepts(value: String): Boolean = value.isNotEmpty() && value.all { it in allowed }

    override fun encode(value: String): String? = value.takeIf(::accepts)

    override fun decode(raw: String): String? = raw.takeIf(::accepts)

    companion object {
        /** Restricts values to the characters of [allowedChars]. */
        fun of(allowedChars: CharSequence): RestrictedStringArg = RestrictedStringArg(allowedChars.toList())
    }
}

/**
 * A string carried as UTF-8 percent encoding (`%20`, `%2F`, non-ASCII bytes).
 *
 * Encoding percent-encodes every byte outside the unreserved set (`A-Z`, `a-z`, `0-9`, `-`, `.`,
 * `_`, `~`), always writing a space as `%20`. Decoding accepts literal characters as they stand and
 * rejects malformed escapes or invalid UTF-8. With [plusAsSpace] true, `+` decodes to a space (the
 * query-string convention); encoding still writes a space as `%20`.
 */
class PercentEncodedStringArg(private val plusAsSpace: Boolean = false) : RouteArg<String> {
    override fun encode(value: String): String? = percentEncode(value)

    override fun decode(raw: String): String? = percentDecode(raw, plusAsSpace)
}

/**
 * A raw, uninterpreted string: decoding passes a non-empty segment through unchanged, with no
 * percent decoding and no charset restriction.
 *
 * Encoding refuses an empty value, whitespace, or the path delimiters `/`, `?` and `#`, so it
 * cannot break the URL structure. Use this only where the app itself validates the value after
 * decoding, for example a route that renders a not-found state for a malformed id rather than
 * rejecting the URL.
 */
object RawStringArg : RouteArg<String> {
    override fun encode(value: String): String? = value.takeIf {
        it.isNotEmpty() && it.none { char -> char == '/' || char == '?' || char == '#' || char.isWhitespace() }
    }

    override fun decode(raw: String): String? = raw.takeIf { it.isNotEmpty() }
}

internal fun String.isDecimalDigits(): Boolean = isNotEmpty() && all { it in '0'..'9' }
