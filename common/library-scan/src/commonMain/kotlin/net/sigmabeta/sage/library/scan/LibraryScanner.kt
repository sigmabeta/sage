package net.sigmabeta.sage.library.scan

import kotlinx.coroutines.flow.Flow

/**
 * An app's own scan of its library, as the shared library screens see it: something to start, and something to watch.
 * The app implements it over whatever reads its files; what is scanned, and what comes of it, stays with the app.
 */
interface LibraryScanner {
    /** Where the scan is. A new collector gets the current status at once, and the flow never completes. */
    val status: Flow<LibraryScanStatus>

    /**
     * What happens during a scan, in order. A new collector doesn't need the earlier events. The flow never completes.
     */
    val events: Flow<LibraryScanEvent>

    /** Starts a scan of the whole library, and returns at once. */
    fun startScan()

    /** Forgets a scan that has ended, so that [status] is [LibraryScanStatus.Idle] again. */
    fun clearScan()
}
