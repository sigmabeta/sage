package net.sigmabeta.sage.components

/**
 * A labelled single-line text field in a form, rendered by `TextFieldListItem`.
 *
 * The renderer holds the typed text locally so a keystroke echoes on the same frame, and reports
 * every change to the text as [net.sigmabeta.sage.appcomm.SageAction.TextFieldChanged]. [text]
 * seeds that local text when the row first renders and again whenever [resetKey] changes; a new
 * [text] with the same [resetKey] is ignored on purpose, so set [text] and bump [resetKey] to
 * replace what is typed. The keyboard's action is Next, moving focus to the next focusable row,
 * unless [submitOnDone] is true, in which case it is Done and sends
 * [net.sigmabeta.sage.appcomm.SageAction.TextFieldDone].
 *
 * @param id identifies the field in both actions; also this model's [dataId]
 * @param label the field's label, shown inside the field while empty and above it once filled
 * @param text the field's seeded value
 * @param masked when true the value is drawn as bullets and the keyboard is a password keyboard
 * @param enabled when false the field is not focusable and takes no input
 * @param submitOnDone when true the keyboard action is Done and sends `TextFieldDone`; when false
 *   it is Next and moves focus to the following field
 * @param resetKey bump alongside a new [text] to replace the typed value; other field-level state
 *   is not tied to it
 * @param placeholder optional hint shown while the field is focused and empty; blank means none
 * @param supportingText optional helper or error text under the field; blank means none
 * @param isError when true the field and its supporting text use the error colours
 */
data class TextFieldListModel(
    val id: Long,
    val label: String,
    val text: String,
    val masked: Boolean = false,
    val enabled: Boolean = true,
    val submitOnDone: Boolean = false,
    val resetKey: Int = 0,
    val placeholder: String = "",
    val supportingText: String = "",
    val isError: Boolean = false,
) : ListModel() {
    override val dataId: Long = id
    override val columns = ListModel.COLUMNS_ALL
}
