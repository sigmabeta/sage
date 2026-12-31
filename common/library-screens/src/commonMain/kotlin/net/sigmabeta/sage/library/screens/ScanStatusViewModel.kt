package net.sigmabeta.sage.library.screens

import androidx.lifecycle.viewModelScope
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.library.scan.LibraryScanner
import net.sigmabeta.sage.library.scan.progress
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.ui.StringProvider

/**
 * The scan status screen's ViewModel: follows [scanner], and emits [LibraryScreenEvent.OpenEntry] for a tapped change.
 *
 * A scan of a large library reports thousands of files and changes, so the screen updates on a tick instead: the
 * progress rows twice a second, and the list of changes, which costs more to lay out, once a second.
 *
 * Apps subclass it and own their ViewModel key; nothing is contributed to a DI graph.
 */
open class ScanStatusViewModel(
    final override val stringProvider: StringProvider,
    scanner: LibraryScanner,
    private val presentation: LibraryScanPresentation = LibraryScanPresentation(),
) : ListViewModel<ScanStatusState>() {
    // Written and read on the main thread only, by the two coroutines below.
    private var latest = LibraryScanProgress()

    init {
        viewModelScope.launch {
            scanner.progress(refreshMillis = 0L).collect { latest = it }
        }
        viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(TICK_MILLIS)
                tick++
                show(withChanges = tick % TICKS_PER_CHANGES == 0)
            }
        }
    }

    final override fun initialState(): ScanStatusState = ScanStatusState(presentation = presentation)

    override fun handleAction(action: SageAction) {
        when (action) {
            is ScanStatusAction.EntryClicked -> emitEvent(LibraryScreenEvent.OpenEntry(action.entryId))
            else -> Unit
        }
    }

    private fun show(withChanges: Boolean) {
        updateStateNow { shown ->
            val changes = when {
                withChanges -> latest.changes

                // Those on screen are an earlier scan's.
                latest.scanId != shown.progress.scanId -> persistentListOf()

                else -> shown.progress.changes
            }
            shown.copy(progress = latest.copy(changes = changes))
        }
    }

    private companion object {
        const val TICK_MILLIS = 500L
        const val TICKS_PER_CHANGES = 2
    }
}
