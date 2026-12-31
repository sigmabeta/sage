package net.sigmabeta.sage.pdf

/**
 * True when a rendered Page, or an even sample of its pixels, brings its own paper: at least a quarter
 * of it is painted in an opaque light colour, as a scan's is. A typeset Page is ink on transparency.
 *
 * @param argb straight (not premultiplied) ARGB pixels, as `ImageBitmap.readPixels` gives them.
 */
fun hasOwnPaper(argb: IntArray): Boolean = argb.count(::isLightAndOpaque) >= maxOf(1, argb.size / OWN_PAPER_SHARE)

/** True for a straight ARGB pixel that could be the paper of a scan, rather than ink or nothing. */
@Suppress("MagicNumber")
fun isLightAndOpaque(argb: Int): Boolean {
    val brightness = (argb shr 16 and 0xFF) + 2 * (argb shr 8 and 0xFF) + (argb and 0xFF)
    return argb ushr 24 == 0xFF && brightness >= 4 * PAPER_FLOOR
}

private const val OWN_PAPER_SHARE = 4

/** The darkest level, of 255, still taken for paper. */
private const val PAPER_FLOOR = 140
