package net.sigmabeta.sage.pdf

/**
 * True when a rendered Page, or an even sample of its pixels, brings its own paper: at least a quarter
 * of it is painted in an opaque light colour, as a scan's is. A typeset Page is ink on transparency.
 *
 * @param argb straight (not premultiplied) ARGB pixels, as `ImageBitmap.readPixels` gives them.
 */
fun hasOwnPaper(argb: IntArray): Boolean = argb.count(::isLightAndOpaque) >= maxOf(1, argb.size / OWN_PAPER_SHARE)

/** True for a straight ARGB pixel that could be the paper of a scan, rather than ink or nothing. */
fun isLightAndOpaque(argb: Int): Boolean {
    val red = argb shr RED_SHIFT and OPAQUE
    val green = argb shr GREEN_SHIFT and OPAQUE
    val blue = argb and OPAQUE
    // Green counts twice, being about half of what the eye sees as brightness.
    return argb ushr ALPHA_SHIFT == OPAQUE && red + green + green + blue >= PAPER_FLOOR * BRIGHTNESS_PARTS
}

private const val OWN_PAPER_SHARE = 4

private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val OPAQUE = 0xFF
private const val BRIGHTNESS_PARTS = 4

/** The darkest level, of 255, still taken for paper. */
private const val PAPER_FLOOR = 140
