package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A full-width button in a form, rendered by `ButtonListItem`; sends [clickAction] when [enabled].
 *
 * [dataId] is the caller's stable id, never derived from [label], so a label that changes (for
 * example while a request is in progress) or is translated keeps the button in its list slot.
 *
 * [rows] is how many button rows tall it is, at least 1: a button of two rows is exactly as tall as two
 * buttons of one row below each other. Use it for a control that must be easy to hit.
 */
data class ButtonListModel(
    val label: String,
    val clickAction: SageAction,
    val enabled: Boolean = true,
    override val dataId: Long,
    val emphasis: ButtonEmphasis = ButtonEmphasis.PRIMARY,
    val rows: Int = 1,
) : ListModel() {
    init {
        require(rows >= 1) { "rows must be at least 1: $rows" }
    }

    override val columns = ListModel.COLUMNS_ALL
}
