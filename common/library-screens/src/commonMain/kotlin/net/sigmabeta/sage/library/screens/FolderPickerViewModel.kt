package net.sigmabeta.sage.library.screens

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.library.LibraryFolderSource
import net.sigmabeta.sage.library.scan.LibraryScanner
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The folder picker's ViewModel. "Add this folder" adds the open folder to [folderSource], starts [scanner] and emits
 * [LibraryScreenEvent.OpenScanStatus]. A folder that overlaps one in the library is refused with a snackbar instead.
 *
 * Apps subclass it and own their ViewModel key; nothing is contributed to a DI graph. Create it inside
 * `StorageAccessGate`: it lists its first folder at once, which Android refuses without file access.
 *
 * @param defaultPath The folder to open on, and to return to from one that can't be opened.
 */
open class FolderPickerViewModel(
    final override val stringProvider: StringProvider,
    private val folderSource: LibraryFolderSource,
    private val scanner: LibraryScanner,
    private val folderLister: FolderLister,
    storageVolumes: StorageVolumeProvider = StorageVolumeProvider.None,
    private val defaultPath: String = defaultLibraryFolder(),
) : ListViewModel<FolderPickerState>() {
    // Read once: the list stays the same for as long as the screen is open.
    private val volumes = storageVolumes.volumes()

    // Paths that ARE a volume root, for deciding when "up" opens the volume chooser instead of the
    // (unreadable-on-Android) filesystem parent above the root.
    private val volumeRoots = volumes.map { it.path }.toSet()

    init {
        // With more than one volume there is a choice to make, so an SD card is one tap away rather
        // than buried behind "up". With a single volume there's nothing to choose.
        viewModelScope.launch {
            if (volumes.size > 1) showVolumeList() else descendInto(defaultPath)
        }
    }

    final override fun initialState(): FolderPickerState = FolderPickerState(volumes = volumes)

    override fun handleAction(action: SageAction) {
        when (action) {
            FolderPickerAction.AddThisFolderClicked -> onAddClicked()

            FolderPickerAction.CancelClicked -> emitEvent(SageEvent.NavigateBack(source = SOURCE))

            FolderPickerAction.NavigateUpClicked -> viewModelScope.launch {
                val current = state.value
                when {
                    // At a volume root with more than one volume, "up" is the volume chooser.
                    current.parentIsVolumeList -> showVolumeList()

                    // Otherwise ascend to the filesystem parent; no-op at a root (null parent).
                    else -> current.parentPath?.let { descendInto(it) }
                }
            }

            // Not "up": on Android the parents of an unreadable folder are unreadable too.
            FolderPickerAction.ReturnToDefaultClicked -> viewModelScope.launch { descendInto(defaultPath) }

            FolderPickerAction.ToggleHiddenClicked -> viewModelScope.launch {
                val path = state.value.currentPath ?: return@launch
                descendInto(path, showHidden = !state.value.showHidden)
            }

            is FolderPickerAction.FolderClicked -> viewModelScope.launch { descendInto(action.path) }

            else -> Unit
        }
    }

    /** Called once the folder at [path] is in the library, before its scan starts. For an app that reports it. */
    protected open fun onFolderAdded(path: String) = Unit

    private fun onAddClicked() {
        val path = state.value.currentPath ?: return
        // An overlapping folder would fail the scan as well, but here the user still sees why.
        val existing = folderSource.findOverlappingLocation(path)
        if (existing != null) {
            emitEvent(
                SageEvent.ShowSnackbar(
                    stringProvider.getStringOneArg(
                        SageLibraryStringId.FOLDER_PICKER_SNACKBAR_OVERLAP,
                        existing.displayName ?: existing.identifier,
                    ),
                    withDismissAction = true,
                    source = SOURCE,
                ),
            )
            return
        }
        if (addToLibrary(path)) {
            onFolderAdded(path)
            scanner.startScan()
            emitEvent(LibraryScreenEvent.OpenScanStatus)
        } else {
            updateStateNow { it.copy(entries = emptyList(), fileCount = 0, readable = false) }
        }
    }

    /** False when the folder has gone since it was listed, as when its card is pulled out. */
    private fun addToLibrary(path: String): Boolean = try {
        folderSource.addLibraryLocation(path)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    // [showHidden] carries forward from the current state by default so descending into a folder
    // keeps the user's dotfile preference; the toggle handler passes the flipped value explicitly.
    private fun descendInto(path: String, showHidden: Boolean = state.value.showHidden) {
        val listing = folderLister.list(path, showHidden)
        val atVolumeRoot = path in volumeRoots
        updateStateNow {
            it.copy(
                currentPath = path,
                entries = listing.folders,
                fileCount = listing.fileCount,
                // At a volume root, don't expose the filesystem parent (Android's traverse-only,
                // unreadable /storage chain). Instead, when there's more than one volume, "up"
                // opens the chooser; with a single volume the root is simply the top.
                parentPath = if (atVolumeRoot) null else listing.parentPath,
                parentIsVolumeList = atVolumeRoot && volumes.size > 1,
                showHidden = showHidden,
                readable = listing.readable,
                atVolumeList = false,
            )
        }
    }

    private fun showVolumeList() {
        updateStateNow {
            it.copy(
                currentPath = null,
                entries = emptyList(),
                fileCount = 0,
                parentPath = null,
                parentIsVolumeList = false,
                readable = true,
                atVolumeList = true,
            )
        }
    }

    private companion object {
        const val SOURCE = "FolderPicker"
    }
}
