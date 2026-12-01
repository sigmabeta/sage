package net.sigmabeta.sage.list

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AdaptiveLayoutTest {
    private fun columnTypes() = listOf(
        ColumnType.One,
        ColumnType.Regular(160),
        ColumnType.Regular(240),
        ColumnType.Regular(1000),
        ColumnType.Staggered(160, allowHorizScroller = false),
        ColumnType.Staggered(160, allowHorizScroller = true),
        ColumnType.Staggered(1000, allowHorizScroller = true),
    )

    @Test
    fun `One is a list at every width class`() {
        WidthClass.entries.forEach {
            assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(ColumnType.One, it))
        }
    }

    @Test
    fun `every column type and width class either lists or grids with more than one column`() {
        columnTypes().forEach { type ->
            WidthClass.entries.forEach { width ->
                when (val layout = adaptiveLayoutFor(type, width)) {
                    AdaptiveLayout.List -> Unit

                    is AdaptiveLayout.Grid -> assertEquals(
                        type.numberOfColumns(width),
                        layout.columns,
                        "$type $width",
                    )
                }
            }
        }
    }

    @Test
    fun `a Regular column grids with its integer column count`() {
        assertEquals(
            AdaptiveLayout.Grid(columns = 3, staggered = false, allowHorizScroller = false),
            adaptiveLayoutFor(ColumnType.Regular(240), WidthClass.MEDIUM),
        )
        assertEquals(
            AdaptiveLayout.Grid(columns = 3, staggered = false, allowHorizScroller = false),
            adaptiveLayoutFor(ColumnType.Regular(240), WidthClass.EXPANDED),
        )
    }

    @Test
    fun `a Staggered column carries its horizontal scroller flag`() {
        assertEquals(
            AdaptiveLayout.Grid(columns = 2, staggered = true, allowHorizScroller = true),
            adaptiveLayoutFor(ColumnType.Staggered(320, allowHorizScroller = true), WidthClass.MEDIUM),
        )
        assertEquals(
            AdaptiveLayout.Grid(columns = 2, staggered = true, allowHorizScroller = false),
            adaptiveLayoutFor(ColumnType.Staggered(320, allowHorizScroller = false), WidthClass.MEDIUM),
        )
    }

    @Test
    fun `exactly one column is a list`() {
        // 320 / 320 = 1.
        assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(ColumnType.Regular(320), WidthClass.COMPACT))
        assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(ColumnType.Staggered(320, true), WidthClass.COMPACT))
    }

    @Test
    fun `a column wider than the width class is a list, not a crash`() {
        WidthClass.entries.forEach { width ->
            val tooWide = width.averageWidthInDp + 1
            assertEquals(0, ColumnType.Regular(tooWide).numberOfColumns(width))
            assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(ColumnType.Regular(tooWide), width))
            assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(ColumnType.Staggered(tooWide, false), width))
        }
    }

    @Test
    fun `a zero or negative column width is a list, not a crash`() {
        listOf(0, -1, Int.MIN_VALUE).forEach { w ->
            WidthClass.entries.forEach { width ->
                val regular = adaptiveLayoutFor(ColumnType.Regular(w), width)
                assertEquals(AdaptiveLayout.List, regular, "Regular($w) $width")
                val staggered = adaptiveLayoutFor(ColumnType.Staggered(w, true), width)
                assertEquals(AdaptiveLayout.List, staggered, "Staggered($w) $width")
            }
        }
    }

    @Test
    fun `the whole matrix at boundary widths never throws`() {
        val widths = listOf(Int.MIN_VALUE, -1, 0, 1, 599, 600, 601, 839, 840, 841, Int.MAX_VALUE)
        columnTypes().forEach { type ->
            widths.forEach { dp ->
                val layout = adaptiveLayoutFor(type, WidthClass.fromDp(dp))
                if (layout is AdaptiveLayout.Grid) assertIs<Int>(layout.columns)
            }
        }
    }

    @Test
    fun `a wide column is a list at 599 and grids only where it fits`() {
        // Regular(300): COMPACT 320/300 = 1 (list), MEDIUM 720/300 = 2, EXPANDED 920/300 = 3.
        val type = ColumnType.Regular(300)
        assertEquals(AdaptiveLayout.List, adaptiveLayoutFor(type, WidthClass.fromDp(599)))
        assertEquals(2, (adaptiveLayoutFor(type, WidthClass.fromDp(600)) as AdaptiveLayout.Grid).columns)
        assertEquals(2, (adaptiveLayoutFor(type, WidthClass.fromDp(839)) as AdaptiveLayout.Grid).columns)
        assertEquals(3, (adaptiveLayoutFor(type, WidthClass.fromDp(840)) as AdaptiveLayout.Grid).columns)
    }
}
