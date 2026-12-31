package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The scan status screen: the scan's time and counts, the file it is reading or why it failed, then what it changed,
 * newest first.
 */
data class ScanStatusState(
    val progress: LibraryScanProgress = LibraryScanProgress(),
    val presentation: LibraryScanPresentation = LibraryScanPresentation(),
) : ListState() {
    override val columnType: ColumnType = ColumnType.One

    override fun title(stringProvider: StringProvider) = TitleBarModel(
        title = stringProvider.getString(SageLibraryStringId.SCAN_STATUS_TITLE),
        shouldShowBack = true,
    )

    override fun toListItems(stringProvider: StringProvider): List<ListModel> =
        progressItems(stringProvider) + changeItems(stringProvider)

    private fun progressItems(stringProvider: StringProvider): List<ListModel> {
        if (progress.phase == LibraryScanPhase.IDLE) {
            return listOf(
                EmptyStateListModel(
                    icon = presentation.idleIcon,
                    explanation = stringProvider.getString(SageLibraryStringId.SCAN_STATUS_IDLE),
                    showCrossOut = false,
                ),
            )
        }
        val header = SectionHeaderListModel(stringProvider.getString(SageLibraryStringId.SCAN_STATUS_SECTION_PROGRESS))
        return listOf(header) + progress.countRows(stringProvider) + listOfNotNull(detailRow(stringProvider))
    }

    /** What the scan is reading, or what stopped it. */
    private fun detailRow(stringProvider: StringProvider): ListModel? = when (progress.phase) {
        // A label and a value rather than a picture row, so a file can't be mistaken for a change.
        LibraryScanPhase.SCANNING -> progress.currentFile?.let { file ->
            labelValue(stringProvider, SageLibraryStringId.SCAN_STATUS_LABEL_SCANNING, file)
        }

        LibraryScanPhase.FAILED -> when (val failure = progress.failure) {
            is LibraryScanFailure.AtPath ->
                labelValue(stringProvider, SageLibraryStringId.SCAN_STATUS_LABEL_FAILED_AT, failure.path)

            is LibraryScanFailure.Explained ->
                labelValue(stringProvider, failure.label, stringProvider.getString(failure.message))

            null -> null
        }

        LibraryScanPhase.IDLE, LibraryScanPhase.COMPLETE -> null
    }

    private fun changeItems(stringProvider: StringProvider): List<ListModel> {
        if (progress.changes.isEmpty()) return emptyList()
        val header = SectionHeaderListModel(stringProvider.getString(SageLibraryStringId.SCAN_STATUS_SECTION_CHANGES))
        return listOf(header) + progress.changeRows(stringProvider, presentation, ScanStatusAction::EntryClicked)
    }
}
