package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Encodes [pixels] as a PNG with only `java.util.zip` and `java.io`, so the same code runs on the
 * desktop JVM and on a device. 8-bit truecolour with alpha, one IDAT, no scanline filter: minimal
 * but valid.
 */
internal fun encodePng(pixels: PixelMap): ByteArray {
    val width = pixels.width
    val height = pixels.height

    // Each scanline is a filter byte (0 = none) followed by RGBA bytes per pixel.
    val raw = ByteArray((width * BYTES_PER_PIXEL + 1) * height)
    var pos = 0
    for (y in 0 until height) {
        raw[pos++] = 0
        for (x in 0 until width) {
            val argb = pixels[x, y].toArgb()
            raw[pos++] = (argb ushr RED_SHIFT).toByte()
            raw[pos++] = (argb ushr GREEN_SHIFT).toByte()
            raw[pos++] = argb.toByte()
            raw[pos++] = (argb ushr ALPHA_SHIFT).toByte()
        }
    }

    val out = ByteArrayOutputStream()
    out.write(PNG_SIGNATURE)
    out.writeChunk("IHDR", header(width, height))
    out.writeChunk("IDAT", deflate(raw))
    out.writeChunk("IEND", ByteArray(0))
    return out.toByteArray()
}

private fun header(width: Int, height: Int): ByteArray = ByteArrayOutputStream().apply {
    writeBigEndian(width)
    writeBigEndian(height)
    write(BIT_DEPTH)
    write(TRUECOLOUR_WITH_ALPHA)
    write(0) // compression: deflate
    write(0) // filter method: adaptive, "none" on every scanline
    write(0) // interlace: none
}.toByteArray()

private fun deflate(data: ByteArray): ByteArray {
    val deflater = Deflater(Deflater.BEST_SPEED).apply {
        setInput(data)
        finish()
    }
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFLATE_BUFFER)
    while (!deflater.finished()) {
        out.write(buffer, 0, deflater.deflate(buffer))
    }
    deflater.end()
    return out.toByteArray()
}

private fun ByteArrayOutputStream.writeChunk(type: String, data: ByteArray) {
    writeBigEndian(data.size)
    val typeBytes = type.toByteArray(Charsets.US_ASCII)
    write(typeBytes)
    write(data)
    val crc = CRC32().apply {
        update(typeBytes)
        update(data)
    }
    writeBigEndian(crc.value.toInt())
}

private fun ByteArrayOutputStream.writeBigEndian(value: Int) {
    for (shift in ALPHA_SHIFT downTo 0 step Byte.SIZE_BITS) write(value ushr shift)
}

private const val BYTES_PER_PIXEL = 4
private const val DEFLATE_BUFFER = 64 * 1024
private const val BIT_DEPTH = 8
private const val TRUECOLOUR_WITH_ALPHA = 6
private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
