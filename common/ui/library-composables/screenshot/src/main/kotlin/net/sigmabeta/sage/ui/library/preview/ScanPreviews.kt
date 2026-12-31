package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanCount
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.library.screens.ScanStatusDetail
import net.sigmabeta.sage.library.screens.ScanStatusState
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.Icon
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

/** The card's three looks, as Home shows them. */
@DevicePreviews
@Composable
internal fun ScanCardScanning(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.SCANNING,
        statusLabel = "Library Scan Scanning",
        currentFolder = "Atlases",
        currentFile = "europe.pdf",
        detail = ScanStatusDetail.Rows(
            persistentListOf(change(2L, "Atlas of Europe", "Added"), change(1L, "Atlas of Asia", "Updated")),
        ),
    ),
    darkTheme,
)

@DevicePreviews
@Composable
internal fun ScanCardComplete(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.COMPLETE,
        statusLabel = "Library Scan Complete",
        currentFile = null,
        detail = ScanStatusDetail.Rows(
            persistentListOf(count("Elapsed (seconds)", "7"), count("Books found", "3"), count("Pages found", "42")),
        ),
    ),
    darkTheme,
)

@DevicePreviews
@Composable
internal fun ScanCardFailed(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.FAILED,
        statusLabel = "Library Scan Failed",
        currentFile = null,
        detail = ScanStatusDetail.Error("The scan failed while reading /home/user/Books/Atlases/europe.pdf."),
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

private fun change(id: Long, name: String, caption: String) = ImageNameCaptionListModel(
    dataId = id,
    name = name,
    caption = caption,
    sourceInfo = SourceInfo(info = null),
    imagePlaceholder = Icon.Description,
    clickAction = SageAction.Noop,
)

private fun count(label: String, value: String) =
    LabelValueListModel(label = label, value = value, clickAction = SageAction.Noop)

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

private val failedProgress = scanningProgress.copy(
    phase = LibraryScanPhase.FAILED,
    failure = LibraryScanFailure.AtPath("/home/user/Books/Atlases/europe.pdf"),
)
