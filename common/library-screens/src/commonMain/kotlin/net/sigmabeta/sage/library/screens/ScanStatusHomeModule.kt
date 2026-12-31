package net.sigmabeta.sage.library.screens

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.home.HomeModule
import net.sigmabeta.sage.home.HomeModuleSection
import net.sigmabeta.sage.library.scan.DEFAULT_SCAN_REFRESH_MILLIS
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.scan.LibraryScanner
import net.sigmabeta.sage.library.scan.progress
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * A library scan as a Home card: what it is reading and what it has changed while it runs, then its counts, or why it
 * failed. Without a scan to show the module is hidden. Tapping the card of a scan that has ended puts it away.
 *
 * The Home screen must pass its actions on to [onAction], as [HomeModule] asks, or that tap does nothing.
 *
 * @param refreshMillis How often the card follows the scan. Zero shows every step, for a UI test.
 * @param entryAction What tapping an added or updated entry sends to the Home screen.
 * @param openAction What tapping the card of a running scan, outside its entries, sends to the Home screen:
 *   [ScanStatusAction.CardOpened], for a Home screen that opens the scan status screen with it. Null does nothing.
 */
open class ScanStatusHomeModule(
    private val stringProvider: StringProvider,
    private val scanner: LibraryScanner,
    private val presentation: LibraryScanPresentation = LibraryScanPresentation(),
    private val refreshMillis: Long = DEFAULT_SCAN_REFRESH_MILLIS,
    private val entryAction: (Long) -> SageAction = ScanStatusAction::EntryClicked,
    private val openAction: SageAction? = null,
) : HomeModule {
    override val id: String = "scan_status"

    override val priority: Int = PRIORITY

    // The card has its own heading.
    override val showHeader: Boolean = false

    override fun state(): Flow<LCE<HomeModuleSection>> =
        scanner.progress(refreshMillis).map(::section).distinctUntilChanged()

    override fun onAction(action: SageAction) {
        if (action == ScanStatusAction.CardDismissed) scanner.clearScan()
    }

    private fun section(progress: LibraryScanProgress): LCE<HomeModuleSection> {
        val status = progress.phase.cardStatus() ?: return LCE.Uninitialized
        val statusLabel = stringProvider.getStringOneArg(
            SageLibraryStringId.SCAN_CARD_TITLE,
            stringProvider.getString(status.stringId()),
        )
        val running = status == ScanCardStatus.SCANNING
        val card = ScanStatusCardListModel(
            status = status,
            statusLabel = statusLabel,
            currentFolder = progress.currentFolder.takeIf { running },
            currentFile = progress.currentFile.takeIf { running },
            detail = detail(progress, status),
            dismissAction = ScanStatusAction.CardDismissed.takeUnless { running },
            openAction = openAction.takeIf { running },
            clickLabel = clickLabel(running),
        )
        return LCE.Content(HomeModuleSection(title = statusLabel, items = persistentListOf(card)))
    }

    private fun clickLabel(running: Boolean): String? = when {
        !running -> stringProvider.getString(SageLibraryStringId.SCAN_CARD_DISMISS)

        openAction != null -> stringProvider.getStringOneArg(
            SageComponentStringId.ACCY_OCL_SINGLE_LINE,
            stringProvider.getString(SageLibraryStringId.SCAN_STATUS_TITLE),
        )

        else -> null
    }

    private fun detail(progress: LibraryScanProgress, status: ScanCardStatus): ScanStatusDetail = when (status) {
        ScanCardStatus.SCANNING -> ScanStatusDetail.Rows(
            progress.changeRows(stringProvider, presentation, entryAction).toImmutableList(),
        )

        ScanCardStatus.COMPLETE -> ScanStatusDetail.Rows(progress.countRows(stringProvider).toImmutableList())

        ScanCardStatus.FAILED -> ScanStatusDetail.Error(errorMessage(progress.failure))
    }

    private fun errorMessage(failure: LibraryScanFailure?): String = when (failure) {
        is LibraryScanFailure.AtPath ->
            stringProvider.getStringOneArg(SageLibraryStringId.SCAN_CARD_ERROR, failure.path)

        is LibraryScanFailure.Explained -> stringProvider.getString(failure.message)

        null -> stringProvider.getString(SageLibraryStringId.SCAN_CARD_ERROR_GENERIC)
    }

    private companion object {
        // Near the top of Home while a scan runs, with room above for something that matters more.
        const val PRIORITY = 50
    }
}

private fun LibraryScanPhase.cardStatus(): ScanCardStatus? = when (this) {
    LibraryScanPhase.IDLE -> null
    LibraryScanPhase.SCANNING -> ScanCardStatus.SCANNING
    LibraryScanPhase.COMPLETE -> ScanCardStatus.COMPLETE
    LibraryScanPhase.FAILED -> ScanCardStatus.FAILED
}

private fun ScanCardStatus.stringId(): SageLibraryStringId = when (this) {
    ScanCardStatus.SCANNING -> SageLibraryStringId.SCAN_CARD_SCANNING
    ScanCardStatus.COMPLETE -> SageLibraryStringId.SCAN_CARD_COMPLETE
    ScanCardStatus.FAILED -> SageLibraryStringId.SCAN_CARD_FAILED
}
