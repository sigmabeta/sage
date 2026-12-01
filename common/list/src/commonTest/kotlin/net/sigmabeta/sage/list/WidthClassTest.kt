package net.sigmabeta.sage.list

import kotlin.test.Test
import kotlin.test.assertEquals

class WidthClassTest {
    private val intCases = listOf(
        Int.MIN_VALUE to WidthClass.COMPACT,
        -1 to WidthClass.COMPACT,
        0 to WidthClass.COMPACT,
        1 to WidthClass.COMPACT,
        599 to WidthClass.COMPACT,
        600 to WidthClass.MEDIUM,
        601 to WidthClass.MEDIUM,
        839 to WidthClass.MEDIUM,
        840 to WidthClass.EXPANDED,
        841 to WidthClass.EXPANDED,
        Int.MAX_VALUE to WidthClass.EXPANDED,
    )

    @Test
    fun `an int width maps onto the 600 and 840 breakpoints`() {
        intCases.forEach { (dp, expected) ->
            assertEquals(expected, WidthClass.fromDp(dp), "fromDp($dp)")
        }
    }

    @Test
    fun `a float width maps onto the same breakpoints without rounding`() {
        val cases = listOf(
            Float.NEGATIVE_INFINITY to WidthClass.COMPACT,
            -0.5f to WidthClass.COMPACT,
            0f to WidthClass.COMPACT,
            599.9f to WidthClass.COMPACT,
            600f to WidthClass.MEDIUM,
            839.9f to WidthClass.MEDIUM,
            840f to WidthClass.EXPANDED,
            Float.POSITIVE_INFINITY to WidthClass.EXPANDED,
        )
        cases.forEach { (dp, expected) ->
            assertEquals(expected, WidthClass.fromDp(dp), "fromDp($dp)")
        }
    }

    @Test
    fun `a width that is not a number is compact`() {
        assertEquals(WidthClass.COMPACT, WidthClass.fromDp(Float.NaN))
    }

    @Test
    fun `int and float agree on whole numbers`() {
        intCases.filter { it.first in -1000..5000 }.forEach { (dp, _) ->
            assertEquals(WidthClass.fromDp(dp), WidthClass.fromDp(dp.toFloat()), "dp=$dp")
        }
    }
}
