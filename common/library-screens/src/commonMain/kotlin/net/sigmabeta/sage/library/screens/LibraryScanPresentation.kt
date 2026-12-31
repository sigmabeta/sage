package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * How an app's scan looks. Give the scan status screen and the Home card the same one.
 *
 * @property idleIcon Shown over "No scan in progress".
 * @property entryIcon Stands in for the picture of a changed entry.
 * @property captionOf The line under a changed entry's name. By default it says what happened to the entry: "Added".
 * @property entryImageShape The frame of a changed entry's picture: `PAGE` for an app whose entries are documents.
 */
data class LibraryScanPresentation(
    val idleIcon: Icon = Icon.Description,
    val entryIcon: Icon = Icon.Description,
    val captionOf: (LibraryScanChange, StringProvider) -> String = ::kindCaption,
    val entryImageShape: RowImageShape = RowImageShape.CIRCLE,
)

/** The word for what happened to an entry, for an app that builds its own caption with it. */
fun LibraryScanChangeKind.stringId(): SageLibraryStringId = when (this) {
    LibraryScanChangeKind.ADDED -> SageLibraryStringId.SCAN_CHANGE_ADDED
    LibraryScanChangeKind.UPDATED -> SageLibraryStringId.SCAN_CHANGE_UPDATED
    LibraryScanChangeKind.REMOVED -> SageLibraryStringId.SCAN_CHANGE_REMOVED
}

private fun kindCaption(change: LibraryScanChange, stringProvider: StringProvider): String =
    stringProvider.getString(change.kind.stringId())
