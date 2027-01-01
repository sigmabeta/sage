package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.screens.ScanCardCount
import net.sigmabeta.sage.library.screens.ScanCardLine
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanEntryListModel
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.library.screens.stringId
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.composables.Content

/** An app with pictures for some of its entries. */
@DevicePreviews
@Composable
internal fun ScanCardScanning(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(scanningCard(atlases(RowImageShape.CIRCLE, withPictures = true)), darkTheme)

/** An app whose entries are documents, without pictures. */
@DevicePreviews
@Composable
internal fun ScanShelfPages(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(scanningCard(atlases(RowImageShape.PAGE)), darkTheme)

@DevicePreviews
@Composable
internal fun ScanShelfNothingFoundYet(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(scanningCard(persistentListOf()), darkTheme)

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
internal fun ScanCardComplete(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(completeCard(atlases(RowImageShape.CIRCLE, withPictures = true).ended()), darkTheme)

@DevicePreviews
@Composable
internal fun ScanShelfPagesComplete(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(completeCard(atlases(RowImageShape.PAGE).ended()), darkTheme)

@DevicePreviews
@Composable
internal fun ScanShelfNothingNew(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(completeCard(persistentListOf()), darkTheme)

/** A finished scan that changed one entry has room for its whole name. */
@DevicePreviews
@Composable
internal fun ScanShelfOneLongName(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(completeCard(oneLongName(RowImageShape.PAGE)), darkTheme)

@DevicePreviews
@Composable
internal fun ScanShelfOneLongNameRound(darkTheme: Boolean = isSystemInDarkTheme()) =
    ScanCard(completeCard(oneLongName(RowImageShape.CIRCLE)), darkTheme)

@DevicePreviews
@Composable
internal fun ScanCardFailed(darkTheme: Boolean = isSystemInDarkTheme()) = ScanCard(
    ScanStatusCardListModel(
        status = ScanCardStatus.FAILED,
        title = bookStrings.getString(SageLibraryStringId.SCAN_CARD_FAILED),
        line = ScanCardLine.Message(bookStrings.getStringOneArg(SageLibraryStringId.SCAN_CARD_ERROR, BROKEN_FILE)),
        dismissAction = ScanStatusAction.CardDismissed,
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

private fun scanningCard(entries: ImmutableList<ScanEntryListModel>) = ScanStatusCardListModel(
    status = ScanCardStatus.SCANNING,
    title = bookStrings.getString(SageLibraryStringId.SCAN_CARD_SCANNING),
    line = ScanCardLine.Reading("Atlases", "europe.pdf"),
    entries = entries,
    openAction = ScanStatusAction.CardOpened,
)

private fun longNamesCard(shape: RowImageShape) =
    scanningCard(longNamesProgress.changes.toEntries(shape, withPictures = false)).copy(
        line = ScanCardLine.Reading("Atlases of the Northern Hemisphere", "railways-of-northern-europe.pdf"),
    )

private fun completeCard(entries: ImmutableList<ScanEntryListModel>) = ScanStatusCardListModel(
    status = ScanCardStatus.COMPLETE,
    title = bookStrings.getString(
        if (entries.isEmpty()) SageLibraryStringId.SCAN_CARD_NOTHING_NEW else SageLibraryStringId.SCAN_CARD_COMPLETE,
    ),
    line = ScanCardLine.Counts(
        listOf(BookStringId.BOOKS_FOUND to "37", BookStringId.PAGES_FOUND to "1024", BookStringId.BOOKS_FAILED to "3")
            .map { (label, value) -> ScanCardCount(value, bookStrings.getString(label)) }
            .toImmutableList(),
    ),
    entries = entries,
    dismissAction = ScanStatusAction.CardDismissed,
)

private fun oneLongName(shape: RowImageShape) =
    listOf(longNamesProgress.changes.last()).toEntries(shape, withPictures = false).ended()

internal fun atlases(shape: RowImageShape, withPictures: Boolean = false): ImmutableList<ScanEntryListModel> = listOf(
    LibraryScanChange(LibraryScanChangeKind.ADDED, "Atlas of Oceania", entryId = 1L),
    LibraryScanChange(LibraryScanChangeKind.ADDED, "Star Charts", entryId = 2L),
    LibraryScanChange(LibraryScanChangeKind.UPDATED, "Canals", entryId = 3L),
    LibraryScanChange(LibraryScanChangeKind.REMOVED, "Atlas of Africa"),
    LibraryScanChange(LibraryScanChangeKind.ADDED, "Railways", entryId = 5L),
    LibraryScanChange(LibraryScanChangeKind.UPDATED, "Atlas of Asia", entryId = 6L),
    LibraryScanChange(LibraryScanChangeKind.ADDED, "Atlas of Europe", entryId = 7L),
).toEntries(shape, withPictures)

/** Changes, oldest first, as the card's entries. */
private fun List<LibraryScanChange>.toEntries(shape: RowImageShape, withPictures: Boolean) =
    mapIndexed { index, change ->
        ScanEntryListModel(
            dataId = index.toLong(),
            name = change.name,
            caption = bookStrings.getString(change.kind.stringId()),
            kind = change.kind,
            kindLabel = bookStrings.getString(change.kind.stringId()),
            // Every third has none, as in a library where a scan can't find them all.
            sourceInfo = SourceInfo(change.name.takeIf { withPictures && index % PICTURELESS_EVERY != 0 }),
            imagePlaceholder = Icon.Description,
            imageShape = shape,
            newest = index == lastIndex,
        )
    }.asReversed().toImmutableList()

private fun ImmutableList<ScanEntryListModel>.ended() = map { it.copy(newest = false) }.toImmutableList()

private const val PICTURELESS_EVERY = 3
