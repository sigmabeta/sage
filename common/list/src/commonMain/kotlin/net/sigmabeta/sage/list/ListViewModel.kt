package net.sigmabeta.sage.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.isInitAction
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.ui.StringProvider

/**
 * Base ViewModel for a list or grid screen: it owns the screen's [ListState], renders it off the main
 * thread and funnels actions and events.
 *
 * A screen supplies [stringProvider], [initialState] and [handleAction]. Everything else is optional,
 * and the base works with none of it: [analytics] with [screenIdentifier], [dispatchers] with
 * [delayManager], an explicit [scheduler], [loadDelayMillis] and [derivationDispatcher].
 *
 * ## Scheduling
 *
 * Supplying [dispatchers] gives the screen the default [scheduler] automatically: actions and
 * updates are posted to `dispatchers.main`, background loads collect on `dispatchers.disk`, and
 * [uiStateActual] is derived on `dispatchers.computation`. The scheduler's scope is
 * [viewModelScope], and its delay manager is [delayManager] (no delay unless overridden).
 *
 * A screen can instead override [scheduler] directly, or leave [dispatchers] `null` and get none.
 * Without a scheduler, [handleAction] and [updateState] run on the caller's thread and rows are
 * derived on [Dispatchers.Default] unless [derivationDispatcher] is overridden.
 *
 * ## Lifetime
 *
 * All work belongs to [viewModelScope], whatever scope [scheduler] carries. Once that is cancelled
 * nothing is handled, updated, sent or derived, and no `Pause` is made up. Actions are still logged,
 * because a host may send its last `Pause` after the ViewModel is cleared.
 *
 * The overridable properties are read on first use, not while this class is constructed, so a
 * subclass can take them as constructor parameters. A class between this one and the screen must not
 * read them while it is constructed.
 */
abstract class ListViewModel<StateType : ListState> :
    ViewModel(),
    ActionSink {
    /** Resolves the strings of every rendered state. */
    protected abstract val stringProvider: StringProvider

    /**
     * The dispatchers the screen injects. Overriding this is enough to get the default [scheduler]
     * and [derivationDispatcher]. `null` keeps the scheduler-less defaults.
     */
    protected open val dispatchers: SageDispatchers? get() = null

    /**
     * Decides whether and how long [runInBackground] delays a load. Only used by the default
     * [scheduler]; an explicit scheduler carries its own. Defaults to no delay.
     */
    protected open val delayManager: DelayManager get() = DelayManager.NONE

    /**
     * Where [uiStateActual] is derived. Defaults to the injected computation dispatcher, or
     * [Dispatchers.Default] when [dispatchers] is `null`. A test passes its own dispatcher, so that
     * virtual time covers the derivation.
     */
    protected open val derivationDispatcher: CoroutineDispatcher
        get() = dispatchers?.computation ?: Dispatchers.Default

    /** Logs the screen's actions, if the app has analytics and [screenIdentifier] is set. */
    protected open val analytics: Analytics? get() = null

    /** The screen to log actions for; `null` logs nothing. */
    protected open val screenIdentifier: AnalyticsScreenId? get() = null

    /**
     * Supplies the main dispatcher that actions and updates are posted to. By default built lazily
     * from [dispatchers], [delayManager] and [viewModelScope] when [dispatchers] is non-null, and
     * `null` otherwise. An explicit override replaces the default.
     */
    protected open val scheduler: SageScheduler? by lazy {
        dispatchers?.let { injected ->
            object : SageScheduler {
                override val dispatchers: SageDispatchers = injected
                override val coroutineScope: CoroutineScope = viewModelScope
                override val delayManager: DelayManager = this@ListViewModel.delayManager
            }
        }
    }

    /**
     * How long [runInBackground] waits when a load is to be delayed. Defaults to the delay of
     * [scheduler]'s delay manager, or [DEFAULT_LOAD_DELAY_MILLIS] without one.
     */
    protected open val loadDelayMillis: Long
        get() = scheduler?.delayManager?.delayMillis() ?: DEFAULT_LOAD_DELAY_MILLIS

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
        if (viewModelScope.isActive) mutableState.update(updater)
    }

    // An unbounded buffer with SUSPEND never overflows, so tryEmit always succeeds and never drops:
    // events wait for a busy collector instead of replacing each other.
    private val mutableEvents = MutableSharedFlow<SageEvent>(
        replay = 0,
        extraBufferCapacity = Channel.UNLIMITED,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )

    /**
     * One-shot effects for the screen to act on: navigation, a snackbar, anything that must happen
     * once. An app adds its own by extending [SageEvent].
     *
     * Every event sent while a collector is subscribed reaches it, in the order sent. A collector
     * that is busy, for instance one that sends more events while it handles one, finds the newer
     * ones waiting when it is done. Each current collector receives every event.
     *
     * Nothing is replayed. An event sent while nobody collects is dropped, so a screen that is shown
     * again does not repeat a stale navigation. A collector that subscribes late misses what was sent
     * before it. One that must see the first events subscribes before they can be sent.
     */
    val uiEvents: SharedFlow<SageEvent> = mutableEvents.asSharedFlow()

    /**
     * Sends [event] to [uiEvents]. Never suspends, never drops an event for a busy collector, and
     * may be called from any thread.
     */
    protected open fun emitEvent(event: SageEvent) {
        if (viewModelScope.isActive) mutableEvents.tryEmit(event)
    }

    /**
     * Collects this flow on [dispatcher] until the ViewModel is cleared.
     *
     * @param dispatcher by default the disk dispatcher of [scheduler], or [derivationDispatcher] when
     *   there is none.
     * @param shouldDelay whether to wait for [loadDelayMillis] first, by default what the delay
     *   manager of [scheduler] says. Without a scheduler there is no delay.
     */
    protected fun <EmissionType> Flow<EmissionType>.runInBackground(
        dispatcher: CoroutineDispatcher = scheduler?.dispatchers?.disk ?: derivationDispatcher,
        shouldDelay: Boolean = scheduler?.delayManager?.shouldDelay() ?: false,
    ): Job {
        val delayMillis = if (shouldDelay) loadDelayMillis else 0L
        return onStart { delay(delayMillis) }
            .flowOn(dispatcher)
            .launchIn(viewModelScope)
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
        when {
            main != null -> viewModelScope.launch(main) { block() }
            viewModelScope.isActive -> block()
        }
    }
}
