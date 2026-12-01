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

    protected fun updateState(updater: (StateType) -> StateType) {
        mutableState.update(updater)
    }

    override fun sendAction(action: SageAction) {
        handleAction(action)
    }

    protected abstract fun handleAction(action: SageAction)
}
