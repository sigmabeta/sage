package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction

/** What the user can do in the folder picker. */
sealed class FolderPickerAction : SageAction() {
    data object AddThisFolderClicked : FolderPickerAction()
    data object CancelClicked : FolderPickerAction()
    data object NavigateUpClicked : FolderPickerAction()
    data object ReturnToDefaultClicked : FolderPickerAction()
    data object ToggleHiddenClicked : FolderPickerAction()
    data class FolderClicked(val path: String) : FolderPickerAction()
}
