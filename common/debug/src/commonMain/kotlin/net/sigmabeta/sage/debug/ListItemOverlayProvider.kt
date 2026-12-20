package net.sigmabeta.sage.debug

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.settings.DebugSettingsManager

/**
 * Exposes the effective list-item debug overlay state as a hot `StateFlow`.
 *
 * Apps collect [showListItemOverlayFlow] and pass it to
 * `SageRenderers(showListItemDebugOverlay = it, ...)`. The effective flag is the stored overlay
 * preference AND developer options being visible, so hiding developer options clears the overlay
 * while the stored preference survives.
 */
class ListItemOverlayProvider(
    private val debugSettingsManager: DebugSettingsManager,
    private val coroutineScope: CoroutineScope,
    private val dispatchers: SageDispatchers,
) {
    private val _showListItemOverlayFlow = MutableStateFlow(false)
    val showListItemOverlayFlow = _showListItemOverlayFlow.asStateFlow()

    init {
        combine(
            debugSettingsManager.getShouldShowListItemOverlay(),
            debugSettingsManager.getShouldShowDebug(),
        ) { overlay, developer -> overlay && developer }
            .onEach { newValue -> _showListItemOverlayFlow.update { newValue } }
            .flowOn(dispatchers.disk)
            .launchIn(coroutineScope)
    }
}
