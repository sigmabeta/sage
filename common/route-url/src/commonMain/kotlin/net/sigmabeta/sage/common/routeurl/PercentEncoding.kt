package net.sigmabeta.sage.common.routeurl

private const val HEX_DIGITS = "0123456789ABCDEF"
private const val BYTE_MASK = 0xFF
private const val HIGH_NIBBLE_SHIFT = 4
private const val NIBBLE_MASK = 0x0F
private const val HEX_ESCAPE_LENGTH = 3
private const val HEX_LETTER_OFFSET = 10
private const val HIGH_SURROGATE_START = '\uD800'
private const val HIGH_SURROGATE_END = '\uDBFF'
private const val LOW_SURROGATE_START = '\uDC00'
private const val LOW_SURROGATE_END = '\uDFFF'

/**
 * Percent-encodes [value] as UTF-8. Unreserved characters (`A-Z`, `a-z`, `0-9`, `-`, `.`, `_`, `~`)
 * stay literal; every other byte becomes `%XX` with uppercase hex.
 *
 * No plus-for-space convention is applied; a space always encodes as `%20`.
 */
fun percentEncode(value: String): String = buildString {
    value.encodeToByteArray().forEach { byte ->
        val code = byte.toInt() and BYTE_MASK
        val char = code.toChar()
        if (isUnreserved(char)) {
            append(char)
        } else {
            append('%')
            append(HEX_DIGITS[code shr HIGH_NIBBLE_SHIFT])
            append(HEX_DIGITS[code and NIBBLE_MASK])
        }
    }
}

/**
 * Percent-decodes [value] as UTF-8, or returns null for a malformed escape (a `%` not followed by
 * two hex digits) or an invalid UTF-8 byte sequence.
 *
 * With [plusAsSpace] true, `+` decodes to a space, as in an HTML form query parameter; otherwise it
 * stays a literal plus. Literal non-`%` characters pass through unchanged.
 */
fun percentDecode(value: String, plusAsSpace: Boolean = false): String? {
    if ('%' !in value && (!plusAsSpace || '+' !in value)) return value
    val bytes = ArrayList<Byte>(value.length)
    var index = 0
    var malformed = false
    while (index < value.length && !malformed) {
        val next = decodeStep(value, index, plusAsSpace, bytes)
        if (next == null) malformed = true else index = next
    }
    return if (malformed) null else decodeUtf8(bytes)
}

private fun decodeStep(value: String, index: Int, plusAsSpace: Boolean, bytes: MutableList<Byte>): Int? {
    val char = value[index]
    return when {
        char == '%' -> decodePercentEscape(value, index, bytes)

        char == '+' && plusAsSpace -> {
            bytes += ' '.code.toByte()
            index + 1
        }

        else -> {
            val next = if (char.isHighSurrogate() && nextIsLowSurrogate(value, index)) index + 2 else index + 1
            value.substring(index, next).encodeToByteArray().forEach { bytes += it }
            next
        }
    }
}

private fun decodePercentEscape(value: String, index: Int, bytes: MutableList<Byte>): Int? {
    if (index + HEX_ESCAPE_LENGTH > value.length) return null
    val high = hexDigit(value[index + 1])
    val low = hexDigit(value[index + 2])
    return if (high < 0 || low < 0) {
        null
    } else {
        bytes += ((high shl HIGH_NIBBLE_SHIFT) or low).toByte()
        index + HEX_ESCAPE_LENGTH
    }
}

private fun decodeUtf8(bytes: MutableList<Byte>): String? =
    runCatching { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) }.getOrNull()

private fun isUnreserved(char: Char): Boolean = when (char) {
    in 'a'..'z', in 'A'..'Z', in '0'..'9', '-', '.', '_', '~' -> true
    else -> false
}

private fun Char.isHighSurrogate(): Boolean = this in HIGH_SURROGATE_START..HIGH_SURROGATE_END

private fun Char.isLowSurrogate(): Boolean = this in LOW_SURROGATE_START..LOW_SURROGATE_END

private fun nextIsLowSurrogate(value: String, index: Int): Boolean =
    index + 1 < value.length && value[index + 1].isLowSurrogate()

private fun hexDigit(char: Char): Int = when (char) {
    in '0'..'9' -> char - '0'
    in 'a'..'f' -> char - 'a' + HEX_LETTER_OFFSET
    in 'A'..'F' -> char - 'A' + HEX_LETTER_OFFSET
    else -> -1
}
