package net.sigmabeta.sage.testing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import net.sigmabeta.sage.library.scan.LibraryScanEvent
import net.sigmabeta.sage.library.scan.LibraryScanStatus
import net.sigmabeta.sage.library.scan.LibraryScanner

/**
 * A [LibraryScanner] that scans nothing: a test moves it with [pushStatus] and [pushEvent]. [startScan] only counts,
 * in [startCount]. [clearScan] counts in [clearCount] and goes back to [LibraryScanStatus.Idle].
 *
 * Nothing is lost while a collector is busy. As [LibraryScanner] asks, a collector that comes late first gets the
 * events of the latest scan so far, until [clearScan].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeLibraryScanner(initial: LibraryScanStatus = LibraryScanStatus.Idle) : LibraryScanner {
    private val _status = MutableStateFlow(initial)
    override val status: StateFlow<LibraryScanStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<LibraryScanEvent>(replay = Int.MAX_VALUE)
    override val events: SharedFlow<LibraryScanEvent> = _events.asSharedFlow()

    private var latestScanId = 0L

    var startCount: Int = 0
        private set

    var clearCount: Int = 0
        private set

    override fun startScan() {
        startCount++
    }

    override fun clearScan() {
        clearCount++
        _events.resetReplayCache()
        _status.value = LibraryScanStatus.Idle
    }

    fun pushStatus(status: LibraryScanStatus) {
        status.scanId?.let(::reach)
        _status.value = status
    }

    fun pushEvent(event: LibraryScanEvent) {
        reach(event.scanId)
        _events.tryEmit(event)
    }

    /** Forgets the events of the scans before [scanId]. */
    private fun reach(scanId: Long) {
        if (scanId <= latestScanId) return
        latestScanId = scanId
        _events.resetReplayCache()
    }

    private val LibraryScanStatus.scanId: Long?
        get() = when (this) {
            LibraryScanStatus.Idle -> null
            is LibraryScanStatus.Scanning -> scanId
            is LibraryScanStatus.Complete -> scanId
            is LibraryScanStatus.Failed -> scanId
        }
}
