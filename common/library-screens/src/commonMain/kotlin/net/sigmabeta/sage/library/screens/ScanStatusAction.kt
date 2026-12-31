package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction

/** What the user can do with a scan's progress, on its screen and on its Home card. */
sealed class ScanStatusAction : SageAction() {
    /** Opens the library entry of an added or updated change. */
    data class EntryClicked(val entryId: Long) : ScanStatusAction()

    /**
     * Opens the scan status screen from the Home card of a running scan. The Home screen turns it into
     * [LibraryScreenEvent.OpenScanStatus].
     */
    data object CardOpened : ScanStatusAction()

    /** Puts away the Home card of a scan that has ended. [ScanStatusHomeModule] handles it. */
    data object CardDismissed : ScanStatusAction()
}
