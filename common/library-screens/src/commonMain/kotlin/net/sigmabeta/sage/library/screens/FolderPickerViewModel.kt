package net.sigmabeta.sage.library.screens

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.library.LibraryFolderSource
import net.sigmabeta.sage.library.scan.LibraryScanner
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The folder picker's ViewModel. "Add this folder" adds the open folder to [folderSource], starts [scanner] and emits
 * [LibraryScreenEvent.OpenScanStatus]. A folder that overlaps one in the library is refused with a snackbar instead.
 *
 * Folders are listed on the disk dispatcher, and the open one stays on screen until the next is ready. The last tap
 * wins: it replaces a listing that is still running. "Add this folder" does nothing meanwhile, as the user has already
 * left the folder it would add.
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
    final override val dispatchers: SageDispatchers,
    storageVolumes: StorageVolumeProvider = StorageVolumeProvider.None,
    private val defaultPath: String = defaultLibraryFolder(),
) : ListViewModel<FolderPickerState>() {
    // Read once: the list stays the same for as long as the screen is open.
    private val volumes = storageVolumes.volumes()

    // Paths that ARE a volume root, for deciding when "up" opens the volume chooser instead of the
    // (unreadable-on-Android) filesystem parent above the root.
    private val volumeRoots = volumes.map { it.path }.toSet()

    // The user's last choice, which a listing they didn't wait for must not lose. Main thread only, like [opening].
    private var showHidden = false

    /** The listing that is running, or the last one. */
    private var opening: Job? = null

    init {
        // With more than one volume there is a choice to make, so an SD card is one tap away rather
        // than buried behind "up". With a single volume there's nothing to choose.
        if (volumes.size > 1) showVolumeList() else open(defaultPath)
    }

    final override fun initialState(): FolderPickerState = FolderPickerState(volumes = volumes)

    override fun handleAction(action: SageAction) {
        when (action) {
            is FolderPickerAction.AddThisFolderClicked -> onAddClicked(action.path)

            FolderPickerAction.CancelClicked -> emitEvent(SageEvent.NavigateBack(source = SOURCE))

            is FolderPickerAction.NavigateUpClicked -> onUpClicked(action.parentPath)

            // Not "up": on Android the parents of an unreadable folder are unreadable too.
            FolderPickerAction.ReturnToDefaultClicked -> open(defaultPath)

            is FolderPickerAction.ToggleHiddenClicked -> {
                showHidden = action.showHidden
                open(action.path)
            }

            is FolderPickerAction.FolderClicked -> open(action.path)

            else -> Unit
        }
    }

    /** Called once the folder at [path] is in the library, before its scan starts. For an app that reports it. */
    protected open fun onFolderAdded(path: String) = Unit

    private fun onUpClicked(parentPath: String?) {
        when {
            parentPath != null -> open(parentPath)
            volumes.size > 1 -> showVolumeList()
        }
    }

    private fun onAddClicked(path: String) {
        if (opening?.isActive == true || path != state.value.currentPath) return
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

    private fun open(path: String) {
        val withHidden = showHidden
        opening?.cancel()
        opening = viewModelScope.launch {
            val listing = withContext(dispatchers.disk) { folderLister.list(path, withHidden) }
            show(path, listing, withHidden)
        }
    }

    private fun show(path: String, listing: FolderListing, withHidden: Boolean) {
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
                showHidden = withHidden,
                readable = listing.readable,
                atVolumeList = false,
            )
        }
    }

    private fun showVolumeList() {
        opening?.cancel()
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
