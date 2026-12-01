package net.sigmabeta.sage.list

/** How a screen's items are laid out: one column, or a grid of more than one. */
sealed interface AdaptiveLayout {
    /** A single-column list. */
    data object List : AdaptiveLayout

    /** A grid of [columns] (always more than one), staggered or not. */
    data class Grid(
        val columns: Int,
        val staggered: Boolean,
        val allowHorizScroller: Boolean,
    ) : AdaptiveLayout
}

/**
 * Chooses the layout for [columnType] at [widthClass].
 *
 * Zero or one column is a list. That covers a column wider than the width class (integer division
 * gives zero) and a column width of zero or less, so no input throws.
 */
fun adaptiveLayoutFor(columnType: ColumnType, widthClass: WidthClass): AdaptiveLayout {
    val columns = when (columnType) {
        ColumnType.One -> 1
        is ColumnType.Regular -> if (columnType.widthInDp > 0) columnType.numberOfColumns(widthClass) else 0
        is ColumnType.Staggered -> if (columnType.widthInDp > 0) columnType.numberOfColumns(widthClass) else 0
    }
    if (columns <= 1) return AdaptiveLayout.List

    val staggered = columnType as? ColumnType.Staggered
    return AdaptiveLayout.Grid(
        columns = columns,
        staggered = staggered != null,
        allowHorizScroller = staggered?.allowHorizScroller ?: false,
    )
}
