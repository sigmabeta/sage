package net.sigmabeta.sage.ui.viewer

/**
 * What an app says in a [ViewerDocumentList] about a document that could not be opened, from its string
 * table.
 *
 * @property retryLabel names the button, and the action accessibility services offer for it.
 * @property skipLabel the same for leaving the entry out.
 * @property showDebug shows the failure's details, as SAGE's error rows do.
 */
data class FailedDocumentOptions(
    val message: String,
    val retryLabel: String,
    val skipLabel: String,
    val showDebug: Boolean = false,
)
