package net.sigmabeta.sage.crash

/**
 * Reads the fields of one protobuf message, the bytes from [start] to [end], as the wire format has them:
 * https://protobuf.dev/programming-guides/encoding/. Input that is malformed or cut short ends the
 * message there; it is never an error.
 */
internal class ProtoReader(
    private val bytes: ByteArray,
    private val start: Int = 0,
    private val end: Int = bytes.size,
) {
    /**
     * One field. [value] is its number, or 0 if it isn't one. [message] is its content if that is a message or
     * a text; if the content is cut short, [isWhole] is false and [text] is null.
     */
    class Field(val number: Int, val value: Long, val message: ProtoReader?, val isWhole: Boolean) {
        val text: String? get() = message?.takeIf { isWhole }?.decodeToString()
    }

    /** The fields in the order they were written. */
    fun fields(): Sequence<Field> = sequence {
        val cursor = Cursor(start)
        while (cursor.position < end) yield(cursor.next() ?: break)
    }

    private fun decodeToString() = bytes.decodeToString(start, end)

    private inner class Cursor(var position: Int) {
        /** Null if there is no field here. */
        fun next(): Field? = varint()?.let { tag -> field((tag ushr TYPE_BITS).toInt(), (tag and TYPE_MASK).toInt()) }

        private fun field(number: Int, type: Int): Field? = when {
            number <= 0 -> null
            type == VARINT -> varint()?.let { Field(number, it, message = null, isWhole = true) }
            type == FIXED_64 -> skipped(number, Long.SIZE_BYTES)
            type == LENGTH_DELIMITED -> varint()?.takeIf { it >= 0 }?.let { delimited(number, it) }
            type == FIXED_32 -> skipped(number, Int.SIZE_BYTES)
            else -> null
        }

        private fun delimited(number: Int, length: Long): Field {
            val from = position
            position = minOf(end.toLong(), from + minOf(length, Int.MAX_VALUE.toLong())).toInt()
            return Field(number, 0, ProtoReader(bytes, from, position), isWhole = length == (position - from).toLong())
        }

        private fun skipped(number: Int, size: Int): Field {
            position = minOf(end, position + size)
            return Field(number, 0, message = null, isWhole = true)
        }

        private fun varint(): Long? {
            var value = 0L
            var shift = 0
            var isDone = false
            while (!isDone && position < end && shift < Long.SIZE_BITS) {
                val byte = bytes[position++].toLong()
                value = value or ((byte and BYTE_MASK) shl shift)
                shift += BITS_PER_BYTE
                isDone = byte >= 0
            }
            return value.takeIf { isDone }
        }
    }

    private companion object {
        const val TYPE_BITS = 3
        const val TYPE_MASK = 7L
        const val VARINT = 0
        const val FIXED_64 = 1
        const val LENGTH_DELIMITED = 2
        const val FIXED_32 = 5

        /** Of a varint: seven bits of value in each byte, whose top bit says that more follow. */
        const val BITS_PER_BYTE = 7
        const val BYTE_MASK = 0x7fL
    }
}
