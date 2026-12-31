package net.sigmabeta.sage.library.scan

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.scan

enum class LibraryScanPhase { IDLE, SCANNING, COMPLETE, FAILED }

/**
 * Everything a surface shows of a scan: its [LibraryScanStatus], with the events so far worked in.
 *
 * @property currentFolder The folder reached last; meaningful only while scanning.
 * @property currentFile The file reached last; meaningful only while scanning.
 * @property changes What the scan changed, oldest first. A position in it stays the same change until the next scan.
 * @property failure Why the scan failed, if it did and gave a reason.
 */
data class LibraryScanProgress(
    val phase: LibraryScanPhase = LibraryScanPhase.IDLE,
    val elapsedSeconds: Int = 0,
    val counts: List<LibraryScanCount> = emptyList(),
    val currentFolder: String? = null,
    val currentFile: String? = null,
    val changes: PersistentList<LibraryScanChange> = persistentListOf(),
    val failure: LibraryScanFailure? = null,
) {
    /** This progress once the scan has reported [status]. A scan that starts drops what the previous one left. */
    fun after(status: LibraryScanStatus): LibraryScanProgress = when (status) {
        LibraryScanStatus.Idle -> copy(phase = LibraryScanPhase.IDLE)

        is LibraryScanStatus.Scanning -> {
            val running = if (phase == LibraryScanPhase.SCANNING) this else LibraryScanProgress()
            running.copy(
                phase = LibraryScanPhase.SCANNING,
                elapsedSeconds = status.elapsedSeconds,
                counts = status.counts,
            )
        }

        is LibraryScanStatus.Complete -> copy(
            phase = LibraryScanPhase.COMPLETE,
            elapsedSeconds = status.elapsedSeconds,
            counts = status.counts,
            failure = null,
        )

        is LibraryScanStatus.Failed -> copy(
            phase = LibraryScanPhase.FAILED,
            elapsedSeconds = status.elapsedSeconds,
            counts = status.counts,
            failure = status.failure,
        )
    }

    /** This progress once [event] has happened. */
    fun after(event: LibraryScanEvent): LibraryScanProgress = when (event) {
        is LibraryScanEvent.FolderStarted -> copy(currentFolder = event.name)
        is LibraryScanEvent.FileStarted -> copy(currentFile = event.name)
        is LibraryScanEvent.Changed -> copy(changes = changes.adding(event.change))
    }
}

/** How often a surface follows a scan unless it says otherwise. */
const val DEFAULT_SCAN_REFRESH_MILLIS: Long = 500L

/**
 * The scan's progress from now on, at most once every [refreshMillis]: a scan reports each file it reads, which is far
 * more often than anyone can see. Every change is in the next emission, so none is lost. Zero or less emits every step,
 * for a test that must not race a timer.
 */
@OptIn(FlowPreview::class)
fun LibraryScanner.progress(refreshMillis: Long = DEFAULT_SCAN_REFRESH_MILLIS): Flow<LibraryScanProgress> {
    val steps = merge(
        status.map<LibraryScanStatus, (LibraryScanProgress) -> LibraryScanProgress> { status ->
            { it.after(status) }
        },
        events.map<LibraryScanEvent, (LibraryScanProgress) -> LibraryScanProgress> { event ->
            { it.after(event) }
        },
    ).scan(LibraryScanProgress()) { progress, step -> step(progress) }
    val limited = if (refreshMillis > 0) steps.sample(refreshMillis) else steps
    return limited.distinctUntilChanged()
}
