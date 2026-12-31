package net.sigmabeta.sage.library.screens

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.library.LibraryFolderSource
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The Manage Library screen's ViewModel: shows the folders of [folderSource] as they change, removes one, and emits
 * [LibraryScreenEvent.OpenFolderPicker] to add one. The picker adds the folder and starts the scan itself.
 *
 * Apps subclass it and own their ViewModel key; nothing is contributed to a DI graph.
 *
 * @param emptyIcon Shown over the text of a library without folders.
 */
open class ManageLibraryViewModel(
    final override val stringProvider: StringProvider,
    private val folderSource: LibraryFolderSource,
    private val emptyIcon: Icon = Icon.Description,
) : ListViewModel<ManageLibraryState>() {
    init {
        viewModelScope.launch {
            folderSource.locations.collect { locations ->
                updateStateNow { it.copy(folders = locations) }
            }
        }
    }

    final override fun initialState(): ManageLibraryState = ManageLibraryState(emptyIcon = emptyIcon)

    override fun handleAction(action: SageAction) {
        when (action) {
            ManageLibraryAction.AddFolderClicked -> emitEvent(LibraryScreenEvent.OpenFolderPicker)
            is ManageLibraryAction.FolderClicked -> onFolderClicked(action.identifier)
            else -> Unit
        }
    }

    /** Called once the folder [identifier] is out of the library. For an app that reports it. */
    protected open fun onFolderRemoved(identifier: String) = Unit

    private fun onFolderClicked(identifier: String) {
        folderSource.removeLibraryLocation(identifier)
        onFolderRemoved(identifier)
        emitEvent(
            SageEvent.ShowSnackbar(
                stringProvider.getString(SageLibraryStringId.MANAGE_LIBRARY_SNACKBAR_FOLDER_REMOVED),
                withDismissAction = true,
                source = "ManageLibrary",
            ),
        )
    }
}
