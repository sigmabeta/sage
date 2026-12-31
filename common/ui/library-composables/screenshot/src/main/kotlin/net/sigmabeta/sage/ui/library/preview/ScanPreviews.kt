package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanCount
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.screens.LibraryScanPresentation
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.library.screens.ScanStatusDetail
import net.sigmabeta.sage.library.screens.ScanStatusState
import net.sigmabeta.sage.library.screens.stringId
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.composables.Content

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

/** The card's three looks, as Home shows them. */
@DevicePreviews
@Composable
internal fun ScanCardScanning(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.SCANNING,
        statusLabel = cardTitle(SageLibraryStringId.SCAN_CARD_SCANNING),
        currentFolder = "Atlases",
        currentFile = "europe.pdf",
        detail = ScanStatusDetail.Rows(
            persistentListOf(
                change(2L, "Atlas of Europe", LibraryScanChangeKind.ADDED),
                change(1L, "Atlas of Asia", LibraryScanChangeKind.UPDATED),
            ),
        ),
    ),
    darkTheme,
)

@DevicePreviews
@Composable
internal fun ScanCardLongNames(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(longNamesCard(RowImageShape.CIRCLE), darkTheme)

@DevicePreviews
@Composable
internal fun ScanCardPages(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(longNamesCard(RowImageShape.PAGE), darkTheme)

@DevicePreviews
@Composable
internal fun ScanCardComplete(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.COMPLETE,
        statusLabel = cardTitle(SageLibraryStringId.SCAN_CARD_COMPLETE),
        currentFile = null,
        detail = ScanStatusDetail.Rows(
            persistentListOf(
                count(SageLibraryStringId.SCAN_STATUS_LABEL_ELAPSED, "7"),
                count(BookStringId.BOOKS_FOUND, "3"),
                count(BookStringId.PAGES_FOUND, "42"),
            ),
        ),
    ),
    darkTheme,
)

@DevicePreviews
@Composable
internal fun ScanCardFailed(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.FAILED,
        statusLabel = cardTitle(SageLibraryStringId.SCAN_CARD_FAILED),
        currentFile = null,
        detail = ScanStatusDetail.Error(
            bookStrings.getStringOneArg(SageLibraryStringId.SCAN_CARD_ERROR, BROKEN_FILE),
        ),
    ),
    darkTheme,
)

@Composable
private fun ScanCard(card: ScanStatusCardListModel, darkTheme: Boolean) = ScreenPreview(
    stringProvider = bookStrings,
    theme = { content -> BookTheme(darkTheme, content) },
) {
    card.Content(sink = { }, debug = false, mod = Modifier, pad = PaddingValues(horizontal = 16.dp))
}

private const val BROKEN_FILE = "/home/user/Books/Atlases/europe.pdf"

private fun cardTitle(status: SageLibraryStringId) =
    bookStrings.getStringOneArg(SageLibraryStringId.SCAN_CARD_TITLE, bookStrings.getString(status))

private fun longNamesCard(shape: RowImageShape) = ScanStatusCardListModel(
    status = ScanCardStatus.SCANNING,
    statusLabel = cardTitle(SageLibraryStringId.SCAN_CARD_SCANNING),
    currentFolder = "Atlases of the Northern Hemisphere",
    currentFile = "railways-of-northern-europe.pdf",
    detail = ScanStatusDetail.Rows(
        longNamesProgress.changes.mapIndexed { index, change ->
            change(index.toLong(), change.name, change.kind, shape)
        }.asReversed().toImmutableList(),
    ),
)

private fun change(
    id: Long,
    name: String,
    kind: LibraryScanChangeKind,
    shape: RowImageShape = RowImageShape.CIRCLE,
) = ImageNameCaptionListModel(
    dataId = id,
    name = name,
    caption = bookStrings.getString(kind.stringId()),
    sourceInfo = SourceInfo(info = null),
    imagePlaceholder = Icon.Description,
    clickAction = SageAction.Noop,
    imageShape = shape,
)

private fun count(label: SageStringId, value: String) =
    LabelValueListModel(label = bookStrings.getString(label), value = value, clickAction = SageAction.Noop)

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

private val longNamesProgress = scanningProgress.copy(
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
