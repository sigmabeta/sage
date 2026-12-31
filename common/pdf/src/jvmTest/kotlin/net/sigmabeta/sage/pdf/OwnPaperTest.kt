package net.sigmabeta.sage.pdf

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnPaperTest {
    private val offWhite = 0xFFE0DCD0.toInt()
    private val black = 0xFF000000.toInt()

    /** A Page of 100 pixels: the given ones, and the rest unpainted. */
    private fun page(vararg painted: Pair<Int, Int>): IntArray {
        val pixels = painted.flatMap { (colour, count) -> List(count) { colour } }
        return IntArray(100) { pixels.getOrElse(it) { 0 } }
    }

    @Test
    fun aScanBringsItsPaper() = assertTrue(hasOwnPaper(page(offWhite to 85, black to 15)))

    @Test
    fun aScanOverPartOfThePageStillDoes() = assertTrue(hasOwnPaper(page(offWhite to 40)))

    @Test
    fun inkOnNothingDoesNot() = assertFalse(hasOwnPaper(page(black to 60)))

    @Test
    fun aSmallPalePanelIsNotPaper() = assertFalse(hasOwnPaper(page(black to 20, offWhite to 15)))

    @Test
    fun seeThroughWhiteIsNotPaper() = assertFalse(hasOwnPaper(page(0x80FFFFFF.toInt() to 100)))

    @Test
    fun aPageWithNoPixelsHasNone() = assertFalse(hasOwnPaper(IntArray(0)))
}
