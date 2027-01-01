package net.sigmabeta.sage.library.screens

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider

/** The time the scan has taken, then the app's own counts. */
internal fun LibraryScanProgress.countRows(stringProvider: StringProvider): List<ListModel> = buildList {
    add(labelValue(stringProvider, SageLibraryStringId.SCAN_STATUS_LABEL_ELAPSED, elapsedSeconds.toString()))
    counts.forEach { count -> add(labelValue(stringProvider, count.label, count.value.toString())) }
}

/**
 * The scan's changes, newest first. A row's id is the change's position in the scan, so a row keeps it while newer
 * ones arrive above.
 */
internal fun LibraryScanProgress.changeRows(
    stringProvider: StringProvider,
    presentation: LibraryScanPresentation,
    entryAction: (Long) -> SageAction,
): List<ListModel> = changes.mapIndexed { index, change ->
    ImageNameCaptionListModel(
        dataId = index.toLong(),
        name = change.name,
        caption = presentation.captionOf(change, stringProvider),
        sourceInfo = SourceInfo(info = change.imageUrl),
        imagePlaceholder = presentation.entryIcon,
        // A removed entry is gone, so there is nothing to open.
        clickAction = change.entryId?.let(entryAction) ?: SageAction.Noop,
        imageShape = presentation.entryImageShape,
    )
}.asReversed()

/**
 * The latest changes as entries of the card's shelf, newest first. There are [MAX_SHELF_ENTRIES] at most, as a first
 * scan changes thousands. An entry's id is its change's position among all of them.
 */
internal fun LibraryScanProgress.shelfEntries(
    stringProvider: StringProvider,
    presentation: LibraryScanPresentation,
    entryAction: (Long) -> SageAction,
): ImmutableList<ScanEntryListModel> {
    val newest = changes.lastIndex
    val oldestShown = maxOf(0, changes.size - MAX_SHELF_ENTRIES)
    return (newest downTo oldestShown).map { index ->
        val change = changes[index]
        // A removed entry is gone, so there is nothing to open.
        val openableId = change.entryId.takeUnless { change.kind == LibraryScanChangeKind.REMOVED }
        ScanEntryListModel(
            dataId = index.toLong(),
            name = change.name,
            caption = presentation.captionOf(change, stringProvider),
            kind = change.kind,
            kindLabel = stringProvider.getString(change.kind.stringId()),
            sourceInfo = SourceInfo(info = change.imageUrl),
            imagePlaceholder = presentation.entryIcon,
            imageShape = presentation.entryImageShape,
            newest = index == newest && phase == LibraryScanPhase.SCANNING,
            clickAction = openableId?.let(entryAction) ?: SageAction.Noop,
        )
    }.toImmutableList()
}

internal const val MAX_SHELF_ENTRIES = 50

internal fun labelValue(stringProvider: StringProvider, label: SageStringId, value: String) = LabelValueListModel(
    label = stringProvider.getString(label),
    value = value,
    clickAction = SageAction.Noop,
)
