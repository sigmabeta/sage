package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanCount
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.screens.LibraryScanPresentation
import net.sigmabeta.sage.library.screens.ScanStatusState
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.testing.screenshot.DevicePreviews

@DevicePreviews
@Composable
internal fun ScanStatus(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(ScanStatusState(scanningProgress), darkTheme, widthClass)

@DevicePreviews
@Composable
internal fun ScanStatusIdle(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(ScanStatusState(), darkTheme, widthClass)

@DevicePreviews
@Composable
internal fun ScanStatusFailed(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(ScanStatusState(failedProgress), darkTheme, widthClass)

/** An app whose entries are documents, with names longer than a phone is wide. */
@DevicePreviews
@Composable
internal fun ScanStatusPages(
    darkTheme: Boolean = isSystemInDarkTheme(),
    widthClass: WidthClass = WidthClass.COMPACT,
) = BookListPreview(
    ScanStatusState(longNamesProgress, LibraryScanPresentation(entryImageShape = RowImageShape.PAGE)),
    darkTheme,
    widthClass,
)

private val scanningProgress = LibraryScanProgress(
    phase = LibraryScanPhase.SCANNING,
    elapsedSeconds = 7,
    counts = listOf(
        LibraryScanCount(BookStringId.BOOKS_FOUND, value = 3),
        LibraryScanCount(BookStringId.PAGES_FOUND, value = 42),
    ),
    currentFile = "europe.pdf",
    // Oldest first; the screen shows the newest on top.
    changes = persistentListOf(
        LibraryScanChange(LibraryScanChangeKind.REMOVED, "Atlas of Africa"),
        LibraryScanChange(LibraryScanChangeKind.UPDATED, "Atlas of Asia", entryId = 2L),
        LibraryScanChange(LibraryScanChangeKind.ADDED, "Atlas of Europe", entryId = 3L),
    ),
)

internal val longNamesProgress = scanningProgress.copy(
    changes = persistentListOf(
        LibraryScanChange(LibraryScanChangeKind.REMOVED, "Atlas of Africa"),
        LibraryScanChange(LibraryScanChangeKind.ADDED, "Bridges and Tunnels", entryId = 2L),
        LibraryScanChange(LibraryScanChangeKind.UPDATED, "The Illustrated Atlas of Canals and Rivers", entryId = 3L),
        LibraryScanChange(LibraryScanChangeKind.ADDED, "Railways of Northern Europe", entryId = 4L),
        LibraryScanChange(
            LibraryScanChangeKind.ADDED,
            "A Complete Survey of the Lighthouses, Harbours and Sea Routes of the Atlantic Coast",
            entryId = 5L,
        ),
    ),
)

private val failedProgress = scanningProgress.copy(
    phase = LibraryScanPhase.FAILED,
    failure = LibraryScanFailure.AtPath(BROKEN_FILE),
)

internal const val BROKEN_FILE = "/home/user/Books/Atlases/europe.pdf"
