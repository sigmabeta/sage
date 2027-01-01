package net.sigmabeta.sage.library.screens

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.scan.LibraryScanStatus
import net.sigmabeta.sage.library.scan.LibraryScanner
import net.sigmabeta.sage.library.scan.progress

/**
 * The scan's progress while it is worth a card, and null while it is not.
 *
 * A scan at every launch is usually over at once and finds nothing, so a card comes only for a scan that is a second
 * old, has changed something or has failed. Once there, the card follows every scan until [LibraryScanner.clearScan].
 */
internal fun LibraryScanner.cardProgress(refreshMillis: Long): Flow<LibraryScanProgress?> = flow {
    var isShowing = false
    combine(progress(refreshMillis), lastScanOfAge()) { progress, scanOfAge ->
        progress to (progress.scanId == scanOfAge)
    }.collect { (progress, isOfAge) ->
        isShowing = progress.phase != LibraryScanPhase.IDLE && (isShowing || isOfAge || progress.isWorthACard())
        emit(progress.takeIf { isShowing })
    }
}

/** The id of the last scan that was seen running for a second, or 0. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun LibraryScanner.lastScanOfAge(): Flow<Long> = status
    .map { (it as? LibraryScanStatus.Scanning)?.scanId }
    .distinctUntilChanged()
    .transformLatest { scanId ->
        if (scanId != null) {
            delay(CARD_DELAY_MILLIS)
            emit(scanId)
        }
    }
    .onStart { emit(0L) }

/** The seconds are the app's own, for a Home screen that opens in the middle of a scan or after it. */
private fun LibraryScanProgress.isWorthACard(): Boolean =
    elapsedSeconds > 0 || changes.isNotEmpty() || phase == LibraryScanPhase.FAILED

private const val CARD_DELAY_MILLIS = 1_000L
