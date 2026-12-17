package net.sigmabeta.sage.common.routeurl

/** One part of a [RoutePattern]: a fixed segment or a typed argument slot. */
sealed interface RouteSegment {
    /** A literal path segment, matched exactly and case-sensitively. */
    data class Literal(val text: String) : RouteSegment

    /** A typed argument occupying one path segment. */
    class Arg<T : Any> @PublishedApi internal constructor(
        val name: String,
        val arg: RouteArg<T>,
        @PublishedApi internal val encodeAny: (Any?) -> String?,
        @PublishedApi internal val decodeAny: (String) -> Any?,
    ) : RouteSegment
}

/**
 * A path shape made of literal segments and typed argument slots. An empty pattern is the root path
 * `/`.
 *
 * Patterns are built with [routePattern]:
 *
 * ```kotlin
 * val game = routePattern {
 *     literal("game")
 *     arg("id", PositiveLongArg)
 * }
 * ```
 */
class RoutePattern internal constructor(val segments: List<RouteSegment>) {
    companion object {
        /** The root path `/`: no segments. */
        val ROOT: RoutePattern = RoutePattern(emptyList())
    }
}

/** Builder for a [RoutePattern], supplied to [routePattern]. */
class RoutePatternBuilder @PublishedApi internal constructor() {
    private val segments = mutableListOf<RouteSegment>()

    /** Adds a fixed path segment. A literal is one segment, so it cannot contain `/`, `?` or `#`. */
    fun literal(text: String) {
        require(text.isNotEmpty()) { "A route literal cannot be empty" }
        require(text.none { it == '/' || it == '?' || it == '#' }) {
            "A route literal must be one path segment: \"$text\""
        }
        segments += RouteSegment.Literal(text)
    }

    /**
     * Adds a typed argument slot. [name] identifies the value in the rule's encode map and decode
     * [RouteValues]; names must be unique within a pattern.
     */
    inline fun <reified T : Any> arg(name: String, arg: RouteArg<T>) {
        addArg(
            RouteSegment.Arg(
                name = name,
                arg = arg,
                encodeAny = { value -> if (value is T) arg.encode(value) else null },
                decodeAny = { raw -> arg.decode(raw) },
            ),
        )
    }

    @PublishedApi
    internal fun addArg(segment: RouteSegment.Arg<*>) {
        require(segment.name.isNotEmpty()) { "A route argument needs a name" }
        require(segments.none { it is RouteSegment.Arg<*> && it.name == segment.name }) {
            "Duplicate route argument name: ${segment.name}"
        }
        segments += segment
    }

    internal fun build(): RoutePattern = RoutePattern(segments.toList())
}

/** Builds a [RoutePattern]. An empty block builds [RoutePattern.ROOT]. */
fun routePattern(block: RoutePatternBuilder.() -> Unit): RoutePattern =
    RoutePatternBuilder().apply(block).build()

/**
 * One typed query parameter of a [RouteRule].
 *
 * A [required] parameter must be present and valid for the rule to decode. An optional parameter
 * may be absent, in which case it is omitted from [RouteValues]; if it is present but invalid the
 * rule still does not match. Encoding writes the parameter when the rule's encode map supplies a
 * value for it, and omits it when the value is absent and the parameter is optional.
 */
class RouteQuery @PublishedApi internal constructor(
    val name: String,
    val arg: RouteArg<*>,
    val required: Boolean,
    @PublishedApi internal val encodeAny: (Any?) -> String?,
    @PublishedApi internal val decodeAny: (String) -> Any?,
) {
    init {
        require(name.isNotEmpty()) { "A query argument needs a name" }
        require(name.none { it == '&' || it == '=' || it == '?' || it == '#' || it.isWhitespace() }) {
            "A query argument name must not contain delimiters: \"$name\""
        }
    }
}

/**
 * Declares one typed query parameter [name] read and written with [arg].
 *
 * Query values are passed to [RouteArg.decode] raw (still percent-encoded); choose an argument such
 * as [PercentEncodedStringArg] when the value is percent-encoded, and pass `plusAsSpace = true` when
 * the query uses the HTML form convention.
 */
inline fun <reified T : Any> queryArg(
    name: String,
    arg: RouteArg<T>,
    required: Boolean = true,
): RouteQuery = RouteQuery(
    name = name,
    arg = arg,
    required = required,
    encodeAny = { value -> if (value is T) arg.encode(value) else null },
    decodeAny = { raw -> arg.decode(raw) },
)
