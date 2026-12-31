package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction

/**
 * What the user can do in the folder picker. A row sends what it was drawn for, because the picker may have moved on
 * by the time a tap on it arrives.
 */
sealed class FolderPickerAction : SageAction() {
    /** Adds the folder at [path], the one on screen. */
    data class AddThisFolderClicked(val path: String) : FolderPickerAction()

    data object CancelClicked : FolderPickerAction()

    /** Opens the folder at [parentPath], or the list of volumes if it is null. */
    data class NavigateUpClicked(val parentPath: String?) : FolderPickerAction()

    data object ReturnToDefaultClicked : FolderPickerAction()

    /** Lists the folder at [path] again, with its hidden folders if [showHidden]. */
    data class ToggleHiddenClicked(val path: String, val showHidden: Boolean) : FolderPickerAction()

    data class FolderClicked(val path: String) : FolderPickerAction()
}
