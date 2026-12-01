package net.sigmabeta.sage.ui.list

/**
 * Moves the element at [from] to [to] in place, the way a drag past neighbours does.
 *
 * Both indices are clamped into the list, so a drag target that falls outside it (for example onto
 * a non-reorderable row beside the list) leaves the nearest end rather than throwing.
 */
internal fun <T> MutableList<T>.moveItem(from: Int, to: Int) {
    if (isEmpty()) return
    val source = from.coerceIn(0, lastIndex)
    val target = to.coerceIn(0, lastIndex)
    add(target, removeAt(source))
}

/**
 * Converts an index into a lazy list, which counts [leadingItemCount] non-reorderable rows
 * ahead of the reorderable ones, into an index into the reorderable rows alone.
 */
internal fun itemIndexOf(lazyIndex: Int, leadingItemCount: Int): Int = lazyIndex - leadingItemCount

/**
 * The net move a finished drag amounts to: the row that started at [startIndex] and now sits at
 * [finalIndex], or `null` if it ended where it began or is no longer in the list ([finalIndex] < 0).
 */
internal fun netMove(startIndex: Int, finalIndex: Int): Pair<Int, Int>? =
    if (finalIndex >= 0 && finalIndex != startIndex) startIndex to finalIndex else null
