package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A name/caption/value row with a trailing outlined action button and an optional error line,
 * rendered by `NameCaptionValueActionListItem`.
 *
 * The row itself is not clickable: only the button sends [buttonAction] when [buttonEnabled].
 * The value and button share a trailing column whose arrangement follows the row's measured width
 * (stacked below 600 dp, side by side at 600 dp and wider).
 *
 * [dataId] is the caller's stable id, never derived from the text or labels, so content that
 * changes or is translated keeps the row in its list slot.
 *
 * @param name the row's one-line title, ellipsized when long
 * @param caption supporting text under the name, wrapped to at most two lines
 * @param value status text shown with the trailing button
 * @param buttonLabel the trailing button's text
 * @param buttonAction the action the enabled button sends
 * @param buttonEnabled whether the button accepts clicks
 * @param error optional error line shown under the row; blank hides it
 */
data class NameCaptionValueActionListModel(
    override val dataId: Long,
    val name: String,
    val caption: String,
    val value: String,
    val buttonLabel: String,
    val buttonAction: SageAction,
    val buttonEnabled: Boolean = true,
    val error: String = "",
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
