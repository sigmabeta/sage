package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A full-width button in a form, rendered by `ButtonListItem`; sends [clickAction] when [enabled].
 *
 * [dataId] is the caller's stable id, never derived from [label], so a label that changes (for
 * example while a request is in progress) or is translated keeps the button in its list slot.
 */
data class ButtonListModel(
    val label: String,
    val clickAction: SageAction,
    val enabled: Boolean = true,
    override val dataId: Long,
    val emphasis: ButtonEmphasis = ButtonEmphasis.PRIMARY,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
