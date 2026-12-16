package net.sigmabeta.sage.common.routeurl

/**
 * The typed values decoded for one [RouteRule]: the path slots and query parameters the rule
 * declares, by name.
 */
class RouteValues internal constructor(@PublishedApi internal val values: Map<String, Any?>) {
    /** True when [name] was present and decoded to a value. */
    fun contains(name: String): Boolean = name in values

    /** The value for [name], or null when absent. */
    operator fun get(name: String): Any? = values[name]

    /** The value for [name] when it decoded as a [String]. */
    fun string(name: String): String? = values[name] as? String

    /** The value for [name] when it decoded as a [Long]. */
    fun long(name: String): Long? = values[name] as? Long

    /** The value for [name] when it decoded as an [Int]. */
    fun int(name: String): Int? = values[name] as? Int

    /** The value for [name] when it decoded as a [T]. */
    inline fun <reified T : Any> value(name: String): T? = values[name] as? T
}

/**
 * Binds one [pattern] and its optional [query] parameters to an app route type [R]. The rule is
 * the only place an app names its route shape and URL shape together.
 *
 * - [encode] returns the values for the rule's path slots and query parameters, keyed by their
 *   declared names, or null when [route] has no URL under this rule (an admin-only screen, a
 *   conditional route such as a picker mode, an unrelated route type). Each value is rendered by
 *   its slot's [RouteArg]. Encoding returns null when a required slot value is missing or fails its
 *   [RouteArg.encode].
 * - [decode] builds the typed route from the decoded [RouteValues], or returns null when the values
 *   do not form a route. The pattern and query arguments have already validated and typed every
 *   declared value.
 *
 * Rules are tried in order. For encoding, the first rule that produces a URL wins, so put the
 * canonical shape before an alias. For decoding, the first rule whose pattern and arguments match
 * and whose [decode] returns a route wins.
 */
class RouteRule<R : Any>(
    val pattern: RoutePattern,
    val query: List<RouteQuery> = emptyList(),
    val encode: (R) -> Map<String, Any?>?,
    val decode: (RouteValues) -> R?,
) {
    init {
        val pathNames = pattern.segments.filterIsInstance<RouteSegment.Arg<*>>().map { it.name }
        val queryNames = query.map { it.name }
        require(queryNames.size == queryNames.toSet().size) { "Duplicate query argument name in route rule" }
        require(queryNames.none { it in pathNames }) {
            "A route argument cannot be both a path slot and a query parameter"
        }
    }

    internal fun encodeRoute(route: R): String? = encode(route)?.let(::encodePathAndQuery)

    private fun encodePathAndQuery(values: Map<String, Any?>): String? =
        combinePathAndQuery(encodePath(values), encodeQuery(values))

    private fun combinePathAndQuery(path: String?, queryText: String?): String? = when {
        path == null || queryText == null -> null
        queryText.isEmpty() -> path
        else -> "$path?$queryText"
    }

    private fun encodePath(values: Map<String, Any?>): String? =
        if (pattern.segments.isEmpty()) {
            "/"
        } else {
            val parts = pattern.segments.map { segment ->
                when (segment) {
                    is RouteSegment.Literal -> segment.text

                    is RouteSegment.Arg<*> -> {
                        val raw = segment.encodeAny(values[segment.name])
                        raw?.takeIf { it.isNotEmpty() } ?: return null
                    }
                }
            }
            parts.joinToString(separator = "/", prefix = "/")
        }

    private fun encodeQuery(values: Map<String, Any?>): String? {
        if (query.any { it.required && values[it.name] == null }) return null
        val present = query.count { values[it.name] != null }
        val parts = query.mapNotNull { slot ->
            val value = values[slot.name]
            if (value == null) {
                null
            } else {
                slot.encodeAny(value)?.let { raw -> "${slot.name}=$raw" }
            }
        }
        return if (parts.size == present) parts.joinToString("&") else null
    }

    internal fun decodeRoute(segments: List<String>, queryValues: Map<String, String>): RouteValues? =
        if (segments.size != pattern.segments.size) {
            null
        } else {
            decodePath(segments)?.let { pathValues ->
                decodeQuery(queryValues)?.let { decodedQuery -> RouteValues(pathValues + decodedQuery) }
            }
        }

    private fun decodePath(segments: List<String>): Map<String, Any?>? {
        val entries = ArrayList<Pair<String, Any?>>(pattern.segments.size)
        var matched = true
        pattern.segments.forEachIndexed { index, segment ->
            if (matched) {
                when (segment) {
                    is RouteSegment.Literal -> matched = segments[index] == segment.text

                    is RouteSegment.Arg<*> -> {
                        val decoded = segment.decodeAny(segments[index])
                        if (decoded == null) {
                            matched = false
                        } else {
                            entries += segment.name to decoded
                        }
                    }
                }
            }
        }
        return if (matched) entries.toMap() else null
    }

    private fun decodeQuery(queryValues: Map<String, String>): Map<String, Any?>? {
        val decoded = query.map { slot -> slot to decodeQuerySlot(slot, queryValues[slot.name]) }
        return if (decoded.any { (_, slotValue) -> slotValue == null }) {
            null
        } else {
            decoded.mapNotNull { (slot, slotValue) ->
                if (slotValue != null && slotValue.present) slot.name to slotValue.value else null
            }.toMap()
        }
    }

    private fun decodeQuerySlot(slot: RouteQuery, raw: String?): DecodedSlot? = when {
        raw != null -> slot.decodeAny(raw)?.let { DecodedSlot(present = true, value = it) }
        slot.required -> null
        else -> DecodedSlot(present = false, value = null)
    }
}

private data class DecodedSlot(val present: Boolean, val value: Any?)
