package net.sigmabeta.sage.testing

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
 * Nothing is lost while a collector is busy, but an event pushed before anyone collects is gone.
 */
class FakeLibraryScanner(initial: LibraryScanStatus = LibraryScanStatus.Idle) : LibraryScanner {
    private val _status = MutableStateFlow(initial)
    override val status: StateFlow<LibraryScanStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<LibraryScanEvent>(extraBufferCapacity = Int.MAX_VALUE)
    override val events: SharedFlow<LibraryScanEvent> = _events.asSharedFlow()

    var startCount: Int = 0
        private set

    var clearCount: Int = 0
        private set

    override fun startScan() {
        startCount++
    }

    override fun clearScan() {
        clearCount++
        _status.value = LibraryScanStatus.Idle
    }

    fun pushStatus(status: LibraryScanStatus) {
        _status.value = status
    }

    fun pushEvent(event: LibraryScanEvent) {
        _events.tryEmit(event)
    }
}
