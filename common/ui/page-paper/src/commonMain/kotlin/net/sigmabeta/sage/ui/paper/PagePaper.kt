package net.sigmabeta.sage.ui.paper

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

/**
 * The paper a reader chose for the Pages of a document: the colour behind the ink, and the colour
 * black ink is drawn in. Safe to store by [name]; the names will not change.
 */
enum class PagePaper {
    /** Black ink on white. */
    LIGHT,

    /** White ink on black. */
    DARK,

    /** Black ink on beige. */
    GENTLE,
}

/** The [PagePaper] in use. An app provides it near its root, from its stored setting. */
val LocalPagePaper = staticCompositionLocalOf { PagePaper.LIGHT }

/** The colour of the paper itself. */
val PagePaper.paperColor: Color
    get() = when (this) {
        PagePaper.LIGHT -> Color.White
        PagePaper.DARK -> Color.Black
        PagePaper.GENTLE -> Color(BEIGE)
    }

/** The colour black ink takes on this paper. */
val PagePaper.contentColor: Color
    get() = when (this) {
        PagePaper.LIGHT, PagePaper.GENTLE -> Color.Black
        PagePaper.DARK -> Color.White
    }

/**
 * Recolours ink for this paper: black becomes [contentColor], white becomes [paperColor], and
 * transparent stays transparent. Null when there is nothing to change.
 *
 * It suits drawn content such as previews and typeset Pages. The off-white paper of a scan keeps its
 * shading under it; [onPaper] and [PagePaperDecoder] handle those.
 */
val PagePaper.contentColorFilter: ColorFilter?
    get() = when (this) {
        PagePaper.LIGHT -> null
        PagePaper.DARK, PagePaper.GENTLE -> inkFilter(ink = contentColor, paper = paperColor)
    }

private const val BEIGE = 0xFFF1E6C8

/** The scale a [ColorMatrix] adds its last column in. */
private const val MAX_LEVEL = 255f

/** `out = ink + in * (paper - ink)` for each colour channel; alpha is kept. */
private fun inkFilter(ink: Color, paper: Color) = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            paper.red - ink.red, 0f, 0f, 0f, ink.red * MAX_LEVEL,
            0f, paper.green - ink.green, 0f, 0f, ink.green * MAX_LEVEL,
            0f, 0f, paper.blue - ink.blue, 0f, ink.blue * MAX_LEVEL,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)
