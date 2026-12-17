package net.sigmabeta.sage.components

/**
 * A block of selectable monospace text for a command, path or other text the user copies exactly,
 * rendered by `CodeBlockListItem`. The text keeps its line breaks, wraps anywhere and is one
 * selection run; the row is not clickable and sends no actions.
 *
 * [dataId] is the caller's stable id, never derived from [text] or [label], so text that changes
 * or is translated keeps the row in its list slot.
 *
 * @param text the text shown in the block
 * @param dataId the caller's stable id
 * @param label optional name shown above the block; blank means none
 */
data class CodeBlockListModel(
    val text: String,
    override val dataId: Long,
    val label: String = "",
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
