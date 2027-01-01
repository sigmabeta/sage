package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A notification card with a dismiss button and an optional action button.
 *
 * @param dismissDescription What a screen reader says for the dismiss button, from the app's
 * strings. When null the button has no spoken name.
 */
data class NotifListModel(
    override val dataId: Long,
    val title: String,
    val description: String,
    val actionLabel: String,
    val action: SageAction?,
    val isError: Boolean,
    val dismissDescription: String? = null
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
