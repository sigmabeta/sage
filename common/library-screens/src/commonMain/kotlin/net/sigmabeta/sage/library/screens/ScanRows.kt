package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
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

internal fun labelValue(stringProvider: StringProvider, label: SageStringId, value: String) = LabelValueListModel(
    label = stringProvider.getString(label),
    value = value,
    clickAction = SageAction.Noop,
)
