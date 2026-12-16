package net.sigmabeta.sage.localservice

import java.io.InputStream

/**
 * An HTTP/1.1 chunked body. Bulk reads return what the current chunk has ready instead of blocking until the
 * caller's buffer is full, which would stall a slow event stream.
 */
internal class ChunkedInputStream(private val input: InputStream) : InputStream() {
    private var left = 0L
    private var done = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (!done && left == 0L) {
            left = readLine(input)?.substringBefore(';')?.trim()?.toLongOrNull(HEX) ?: 0L
            done = left == 0L
        }
        val n = if (done) -1 else input.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) {
            left -= n
            if (left == 0L) readLine(input)
        }
        return n
    }

    private companion object {
        const val HEX = 16
        const val BYTE_MASK = 0xff
    }
}
