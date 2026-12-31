package net.sigmabeta.sage.library.scan

import net.sigmabeta.sage.ui.SageStringId

/** Something an app counts while it scans, under the app's own [label]: "Books found", 12. */
data class LibraryScanCount(
    val label: SageStringId,
    val value: Int,
)

/** Why a scan failed, for the user to read. */
sealed interface LibraryScanFailure {
    /** Reading [path] failed. */
    data class AtPath(val path: String) : LibraryScanFailure

    /**
     * Anything else, in the app's own words: [message] is a sentence on what is wrong and what to do about it, and
     * [label] names the thing it is about.
     */
    data class Explained(
        val label: SageStringId,
        val message: SageStringId,
    ) : LibraryScanFailure
}

/**
 * Where a scan is. The counts are shown in the order given. A scan that is running reports a new [Scanning] as often as
 * its counts change, also after a [Failed] that didn't stop it.
 *
 * Every status but [Idle] says which scan it is about: `scanId` is the same in all statuses and events of one scan, and
 * larger in each later one. It is all that tells two scans apart, as a short one may be over before anyone sees it run.
 */
sealed interface LibraryScanStatus {
    data object Idle : LibraryScanStatus

    data class Scanning(
        val scanId: Long,
        val elapsedSeconds: Int = 0,
        val counts: List<LibraryScanCount> = emptyList(),
    ) : LibraryScanStatus

    data class Complete(
        val scanId: Long,
        val elapsedSeconds: Int,
        val counts: List<LibraryScanCount> = emptyList(),
    ) : LibraryScanStatus

    /**
     * The scan ended early, or met a problem and may go on. The time and counts are those it got to; a null [failure]
     * gives no reason.
     */
    data class Failed(
        val scanId: Long,
        val failure: LibraryScanFailure?,
        val elapsedSeconds: Int = 0,
        val counts: List<LibraryScanCount> = emptyList(),
    ) : LibraryScanStatus
}
