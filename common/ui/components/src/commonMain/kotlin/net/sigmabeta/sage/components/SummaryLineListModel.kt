package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A tappable summary line that wraps without a line limit. It is rendered by `SummaryLine`, and
 * matches the `summary` slot of a shared home module section.
 *
 * [clickAction] is sent on tap; with [SageAction.Noop] the line is plain text. [clickLabel] is what
 * a tap does, for screen readers.
 *
 * [dataId] is the caller's stable id.
 */
data class SummaryLineListModel(
    override val dataId: Long,
    val text: String,
    val clickAction: SageAction = SageAction.Noop,
    val clickLabel: String? = null,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
