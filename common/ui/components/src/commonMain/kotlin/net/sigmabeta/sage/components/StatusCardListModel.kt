package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A small card for one item with a status, for a sideways row. It is rendered by `StatusCard`.
 *
 * [leading] is a SAGE icon, an app glyph looked up by key, or an initial. [caption] is one short
 * secondary datum; an empty caption hides the line. [statusIcon] is an optional toned status icon
 * with its spoken description. With [SageAction.Noop] the card is not clickable.
 *
 * The card has no `active` field: a card in a row of cards has no detail pane beside it.
 *
 * [dataId] is the caller's stable id, never derived from the name.
 */
data class StatusCardListModel(
    override val dataId: Long,
    val name: String,
    val leading: RowGlyph,
    val caption: String = "",
    val statusIcon: ValueIcon? = null,
    val clickAction: SageAction = SageAction.Noop,
) : ListModel() {
    override val columns = 1
}
