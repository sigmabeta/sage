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
     * What happens during a scan, in order. The flow never completes.
     *
     * A new collector first hears every [LibraryScanEvent.Changed] so far of the scan that [status] is about, whether
     * it is running or has ended, and then what happens next. Without them a screen opened late would say that the scan
     * found nothing. The folders and files reached earlier are not needed.
     */
    val events: Flow<LibraryScanEvent>

    /**
     * Asks for a scan of the whole library, and returns at once.
     *
     * An app runs one scan at a time. A request during a scan must not be dropped, as a folder may just have been added
     * that the running scan doesn't know of: run another scan afterwards, or start the running one again. Two scans at
     * once would leave a screen on the first one's last [LibraryScanStatus.Scanning], once the second has ended unseen.
     */
    fun startScan()

    /** Forgets a scan that has ended, so that [status] is [LibraryScanStatus.Idle] again. */
    fun clearScan()
}
