package net.sigmabeta.sage.components

/**
 * One run of text in a form, rendered by `FormMessageListItem`: a hint, a heading over the rows
 * that follow, or a failure the user should act on. The row is not clickable and sends no actions.
 *
 * [dataId] is the caller's stable id, never derived from [text], so text that changes or is
 * translated keeps the row in its list slot.
 */
data class FormMessageListModel(
    val text: String,
    val tone: FormMessageTone = FormMessageTone.INFO,
    override val dataId: Long,
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
