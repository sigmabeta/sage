package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A row with a one-line name and caption and a trailing value. The value takes at most 45% of the
 * row's width and wraps to two end-aligned lines; a short value stays on one centred line.
 * [active] marks the selected row, which the built-in renderer exposes as selected semantics.
 */
data class NameCaptionValueListModel(
    override val dataId: Long,
    val name: String,
    val caption: String,
    val value: String,
    val clickAction: SageAction,
    val active: Boolean = false,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
