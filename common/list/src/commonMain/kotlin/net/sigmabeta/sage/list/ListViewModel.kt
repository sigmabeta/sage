package net.sigmabeta.sage.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.isInitAction
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.StringProvider

abstract class ListViewModel<StateType : ListState> :
    ViewModel(),
    ActionSink {
    /** Resolves the strings of every rendered state. */
    protected abstract val stringProvider: StringProvider

    /**
     * Where [uiStateActual] is derived. A test passes its own dispatcher, so that virtual time
     * covers the derivation.
     */
    protected open val derivationDispatcher: CoroutineDispatcher get() = Dispatchers.Default

    /** Logs the screen's actions, if the app has analytics and [screenIdentifier] is set. */
    protected open val analytics: Analytics? get() = null

    /** The screen to log actions for; `null` logs nothing. */
    protected open val screenIdentifier: AnalyticsScreenId? get() = null

    /** Supplies the main dispatcher that actions and updates are posted to. See [updateState]. */
    protected open val scheduler: SageScheduler? get() = null

    /** The state the screen opens with. Called once, on the first use of [state]. */
    protected abstract fun initialState(): StateType

    private val openingState by lazy { initialState() }

    private val mutableState by lazy { MutableStateFlow(openingState) }

    /** The typed state. The UI renders [uiStateActual]. */
    val state: StateFlow<StateType> by lazy { mutableState.asStateFlow() }

    /**
     * [state] rendered through [ListState.toActual], for the UI to collect.
     *
     * `toActual` maps the whole loaded list and scans it for duplicates, so every change is derived
     * on [derivationDispatcher]. The one exception is the opening state: it is derived by whoever
     * reads this property first, so that a first frame always has something to draw. States are
     * derived one at a time and in order, so a slow derivation cannot overwrite a later state.
     */
    val uiStateActual: StateFlow<ListStateActual> by lazy {
        mutableState
            .dropWhile { it === openingState }
            .map { it.toActual(stringProvider) }
            .flowOn(derivationDispatcher)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = openingState.toActual(stringProvider),
            )
    }

    /**
     * Applies [updater] to the state.
     *
     * Posted to the main dispatcher of [scheduler] when there is one, in call order, so an updater
     * may read fields that only main touches. Otherwise applied at once, on the caller's thread.
     * No update is lost in either case; [updater] may run more than once if updates collide, so it
     * must not have side effects.
     */
    protected fun updateState(updater: (StateType) -> StateType) = onMain { updateStateNow(updater) }

    /**
     * [updateState] without posting: the new state is visible when this returns. For a guard that
     * the next action must see.
     */
    protected fun updateStateNow(updater: (StateType) -> StateType) {
        mutableState.update(updater)
    }

    /**
     * Receives every action of the screen.
     *
     * [SageAction.Resume] and [SageAction.Pause] only pass when they change whether the screen is in
     * the foreground. `ListScreen`, `GridScreen` and `ReorderableScreen` send `Resume` for every new
     * title as well, and that is not a new foreground entry. A `Pause` before any `Resume` does not
     * pass either. Both kinds of dropped action reach neither analytics nor [handleAction].
     *
     * An app that reacts to an action before the rules above overrides this and calls super.
     */
    override fun sendAction(action: SageAction) {
        if (!isForegroundTransition(action)) return

        logAction(action)
        onMain { handleAction(action) }
    }

    /**
     * Handles one action. Posted to the main dispatcher of [scheduler] when there is one, so that an
     * `init` block may send an action. Otherwise called at once, on the caller's thread.
     */
    protected abstract fun handleAction(action: SageAction)

    private val isForeground = MutableStateFlow(false)

    /** Whether [action] may pass. Compares and sets in one step, so racing senders pass once. */
    private fun isForegroundTransition(action: SageAction): Boolean = when (action) {
        SageAction.Resume -> isForeground.compareAndSet(expect = false, update = true)
        SageAction.Pause -> isForeground.compareAndSet(expect = true, update = false)
        else -> true
    }

    private fun logAction(action: SageAction) {
        val screen = screenIdentifier ?: return
        if (action.isInitAction()) {
            analytics?.logScreenView(action, screen)
        } else {
            analytics?.logAction(action, screen)
        }
    }

    private fun onMain(block: () -> Unit) {
        val main = scheduler?.dispatchers?.main
        if (main == null) {
            block()
        } else {
            viewModelScope.launch(main) { block() }
        }
    }
}
