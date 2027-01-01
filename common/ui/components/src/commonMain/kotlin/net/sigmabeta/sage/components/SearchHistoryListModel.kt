package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A recent search: a row that runs it again, with a button that forgets it.
 *
 * @property removeDescription What a screen reader says for the remove button, from the app's strings. Name the
 *   search in it, since every row has such a button. When null the button has no spoken name.
 */
data class SearchHistoryListModel(
    override val dataId: Long,
    val name: String,
    val clickAction: SageAction,
    val removeAction: SageAction,
    val removeDescription: String? = null,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
