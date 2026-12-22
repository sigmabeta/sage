package net.sigmabeta.sage.telemetry

/**
 * The detail of an `action` Event: a short, structured string such as `kind=album` or `large_font=on`.
 *
 * The type is closed. It is built only from enums, sent as their [Enum.name] in lower snake case, and
 * booleans, sent as `on` or `off`. Free text (a title, a folder path, a query) can never be a detail.
 * Details compare by the string they send.
 */
class TelemetryDetail private constructor(
    /** The string this detail sends as the `detail` attribute. */
    val wireValue: String,
) {
    override fun equals(other: Any?): Boolean = other is TelemetryDetail && other.wireValue == wireValue

    override fun hashCode(): Int = wireValue.hashCode()

    override fun toString(): String = wireValue

    companion object {
        /** `<value>`, for an action whose detail is a single value. */
        fun of(value: Enum<*>): TelemetryDetail = TelemetryDetail(value.wireName())

        /** `on` or `off`. */
        fun of(value: Boolean): TelemetryDetail = TelemetryDetail(value.wireName())

        /** `<name>=<value>`, such as `kind=album`. */
        fun of(name: Enum<*>, value: Enum<*>): TelemetryDetail =
            TelemetryDetail("${name.wireName()}=${value.wireName()}")

        /** `<name>=on` or `<name>=off`, for a toggle. */
        fun of(name: Enum<*>, value: Boolean): TelemetryDetail =
            TelemetryDetail("${name.wireName()}=${value.wireName()}")
    }
}

private fun Boolean.wireName(): String = if (this) "on" else "off"

/** `SMALL_FONT` and `SmallFont` both become `small_font`. */
private fun Enum<*>.wireName(): String {
    val source = name
    return buildString {
        source.forEachIndexed { index, char ->
            if (char.isUpperCase()) {
                val previous = source.getOrNull(index - 1)
                if (previous != null && previous != '_' && !previous.isUpperCase()) append('_')
                append(char.lowercaseChar())
            } else {
                append(char)
            }
        }
    }
}
