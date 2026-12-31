package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageEvent

/** Where the shared library screens want to go. The app owns the routes, so it navigates. */
sealed class LibraryScreenEvent : SageEvent() {
    /** Open the folder picker, to add a folder to the library. */
    data object OpenFolderPicker : LibraryScreenEvent()

    /** Open the scan status screen: a folder was added and its scan has started. */
    data object OpenScanStatus : LibraryScreenEvent()

    /** Open the library entry a scan added or updated. [entryId] is the change's own. */
    data class OpenEntry(val entryId: Long) : LibraryScreenEvent()
}
