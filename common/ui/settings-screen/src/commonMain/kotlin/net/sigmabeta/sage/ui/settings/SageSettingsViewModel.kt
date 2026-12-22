package net.sigmabeta.sage.ui.settings

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.components.toggleExpandedDropdown
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.settings.DebugSettingsManager
import net.sigmabeta.sage.settings.GeneralSettingsManager
import net.sigmabeta.sage.ui.SageSettingsStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The shared settings screen's ViewModel: reads and writes the shared theme, developer visibility
 * and list-item overlay settings, plus Telemetry consent when the app opts in with
 * [telemetrySetting], and forwards every other action to the app's [handleAppAction].
 *
 * Apps subclass it like a plain [ListViewModel] and own their ViewModel key; nothing is contributed
 * to a DI graph. [analytics] and [screenIdentifier] stay available for subclasses to override.
 *
 * @param contributionOf Builds the app's rows and sections from the current screen context and the
 *   app state. Compared by reference in [SageSettingsState], so pass one stable function.
 * @param initialAppState The starting app state.
 * @param telemetrySetting Opts the screen into the Privacy section and its Telemetry switch; null
 *   leaves the screen without them.
 */
open class SageSettingsViewModel<A>(
    final override val stringProvider: StringProvider,
    final override val dispatchers: SageDispatchers,
    private val generalSettingsManager: GeneralSettingsManager,
    private val debugSettingsManager: DebugSettingsManager,
    private val appInfo: AppInfo,
    private val contributionOf: (SageSettingsContext, A) -> SageSettingsContribution,
    private val initialAppState: A,
    private val telemetrySetting: SageTelemetrySetting? = null,
) : ListViewModel<SageSettingsState<A>>() {
    override fun initialState(): SageSettingsState<A> = SageSettingsState(
        appState = initialAppState,
        contributionOf = contributionOf,
        appInfo = appInfo,
        telemetryCaptionId = telemetrySetting?.captionId,
    )

    init {
        generalSettingsManager.getThemeMode()
            .observe { current, mode -> if (current.themeMode == mode) current else current.copy(themeMode = mode) }
            .launchIn(viewModelScope)
        telemetrySetting?.consent?.enabled
            ?.observe { current, enabled ->
                if (current.telemetryEnabled == enabled) current else current.copy(telemetryEnabled = enabled)
            }
            ?.launchIn(viewModelScope)
        debugSettingsManager.getShouldShowListItemOverlay()
            .observe { current, overlay ->
                if (current.listItemOverlay == overlay) current else current.copy(listItemOverlay = overlay)
            }
            .launchIn(viewModelScope)
        debugSettingsManager.getShouldShowDebug()
            .observe { current, visible ->
                if (current.developerVisible == visible) current else current.copy(developerVisible = visible)
            }
            .launchIn(viewModelScope)
    }

    /**
     * Collects this flow upstream on [SageDispatchers.disk] and applies [transform] to the current
     * state directly, skipping no-op updates.
     */
    private fun <T> Flow<T>.observe(
        transform: (SageSettingsState<A>, T) -> SageSettingsState<A>,
    ): Flow<T> = onEach { value ->
        val current = state.value
        if (transform(current, value) != current) {
            updateStateNow { transform(it, value) }
        }
    }.flowOn(dispatchers.disk)

    final override fun handleAction(action: SageAction) {
        when (action) {
            is SageSettingsAction.DropdownExpandClicked -> updateStateNow {
                it.copy(expandedDropdownId = toggleExpandedDropdown(it.expandedDropdownId, action.settingId))
            }

            is SageSettingsAction.ThemeSelected -> {
                generalSettingsManager.setThemeMode(action.mode)
                updateStateNow { it.copy(themeMode = action.mode, expandedDropdownId = null) }
            }

            SageSettingsAction.BuildDateClicked -> handleBuildDateClicked()

            SageSettingsAction.TelemetryToggled -> handleTelemetryToggled()

            SageSettingsAction.ListItemOverlayToggled -> handleListItemOverlayToggled()

            SageSettingsAction.ComponentLibraryClicked -> emitEvent(SageSettingsEvent.OpenComponentLibrary)

            else -> handleAppAction(action)
        }
    }

    private fun handleBuildDateClicked() {
        val current = state.value
        val nextTaps = current.buildDateTaps + 1
        if (nextTaps == UNLOCK_TAPS) {
            val showDeveloper = current.developerVisible != true
            debugSettingsManager.setShouldShowDebug(showDeveloper)
            updateStateNow {
                it.copy(
                    buildDateTaps = 0,
                    developerVisible = showDeveloper,
                )
            }
            emitEvent(
                SageEvent.ShowSnackbar(
                    message = stringProvider.getString(
                        if (showDeveloper) {
                            SageSettingsStringId.SNACKBAR_DEVELOPER_SHOWN
                        } else {
                            SageSettingsStringId.SNACKBAR_DEVELOPER_HIDDEN
                        },
                    ),
                    withDismissAction = false,
                    source = SAGE_SETTINGS_VIEW_MODEL_SOURCE,
                ),
            )
        } else {
            updateStateNow { it.copy(buildDateTaps = nextTaps) }
        }
    }

    private fun handleTelemetryToggled() {
        val consent = telemetrySetting?.consent ?: return
        val enabled = state.value.telemetryEnabled ?: return
        val next = !enabled
        consent.setEnabled(next)
        updateStateNow { it.copy(telemetryEnabled = next) }
    }

    private fun handleListItemOverlayToggled() {
        val overlay = state.value.listItemOverlay ?: return
        val next = !overlay
        debugSettingsManager.setShouldShowListItemOverlay(next)
        updateStateNow { it.copy(listItemOverlay = next) }
    }

    /** Handles actions emitted by the app's own rows; the default ignores them. */
    protected open fun handleAppAction(action: SageAction) {}

    /** Copies the state with [transform] applied to the app state. */
    protected fun updateAppState(transform: (A) -> A) {
        updateState { it.copy(appState = transform(it.appState)) }
    }

    /** Collapses the open dropdown, for app rows that select a value. */
    protected fun collapseExpandedDropdown() {
        updateState { it.copy(expandedDropdownId = null) }
    }

    private companion object {
        const val UNLOCK_TAPS = 5
    }
}
