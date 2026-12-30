package net.sigmabeta.sage.ui.composables

/** Which way a row arrow moves a sideways row. */
internal enum class RowArrowDirection { Previous, Next }

/**
 * One laid-out card's span along a sideways row, in pixels from the row's logical start edge.
 * Cards are listed in logical order, from the start of the row to its end.
 */
internal data class RowArrowCard(val start: Float, val end: Float)

/**
 * How far to scroll a row one step in [direction], in pixels (positive toward the row's logical
 * end, negative toward its start).
 *
 * The row's clear area runs from [clearInset] to `rowWidth - clearInset`; cards inside it are not
 * under a row arrow button. Next brings the first card reaching past the clear area's far end so
 * its start sits at the clear area's start. Previous brings the last card starting before the
 * clear area's start so its end sits at the clear area's far end. Both keep a card that is about
 * as wide as the clear area (or wider) from making no progress in the requested direction: that
 * card falls through to its neighbour in that direction, and when no neighbour is laid out the
 * step is the clear area's width, or half the row's width when the clear area is narrower.
 */
internal fun rowArrowDistance(
    direction: RowArrowDirection,
    rowWidth: Float,
    clearInset: Float,
    cards: List<RowArrowCard>,
): Float {
    val clearStart = clearInset
    val clearEnd = rowWidth - clearInset
    val clearWidth = clearEnd - clearStart
    val fallback = maxOf(clearWidth, rowWidth / 2f)
    return when (direction) {
        RowArrowDirection.Next -> {
            var delta = fallback
            var index = cards.indexOfFirst { it.end > clearEnd }
            while (index >= 0 && index < cards.size) {
                val candidate = cards[index].start - clearStart
                if (candidate > 0f) {
                    delta = candidate
                    break
                }
                index++
            }
            delta
        }

        RowArrowDirection.Previous -> {
            var delta = -fallback
            var index = cards.indexOfLast { it.start < clearStart }
            while (index >= 0) {
                val candidate = cards[index].end - clearEnd
                if (candidate < 0f) {
                    delta = candidate
                    break
                }
                index--
            }
            delta
        }
    }
}
