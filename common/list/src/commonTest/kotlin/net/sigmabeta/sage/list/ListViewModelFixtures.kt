package net.sigmabeta.sage.list

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.Flow
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.coroutines.CoroutineContext

/** The title carries the count, so a rendered state can be told apart by its title alone. */
internal data class CountState(
    val count: Int = 0,
    val onDerive: (Int) -> Unit = {},
) : ListState() {
    override fun title(stringProvider: StringProvider): TitleBarModel {
        onDerive(count)
        return TitleBarModel(title = "count $count")
    }

    override fun toListItems(stringProvider: StringProvider): List<ListModel> = emptyList()
}

/** A ViewModel that supplies nothing the base does not require. */
internal open class BareListViewModel(
    private val onDerive: (Int) -> Unit = {},
) : ListViewModel<CountState>() {
    override val stringProvider: StringProvider = NoopStringProvider

    val handled = mutableListOf<SageAction>()

    override fun initialState() = CountState(onDerive = onDerive)

    override fun handleAction(action: SageAction) {
        handled += action
    }

    fun setCount(count: Int) = updateState { it.copy(count = count) }

    fun increment() = updateState { it.copy(count = it.count + 1) }

    fun setCountNow(count: Int) = updateStateNow { it.copy(count = count) }

    fun emit(event: SageEvent) = emitEvent(event)

    fun <T> collectInBackground(flow: Flow<T>): Job = flow.runInBackground()

    /** Clears this the way its owner does when the screen goes away. */
    fun clear() {
        val store = ViewModelStore()
        store.put("screen", this)
        store.clear()
    }
}

/** [BareListViewModel] with an injected derivation dispatcher. */
internal open class TestListViewModel(
    override val derivationDispatcher: CoroutineDispatcher,
    onDerive: (Int) -> Unit = {},
) : BareListViewModel(onDerive)

/** [TestListViewModel] with every optional hook supplied. */
internal open class FullListViewModel(
    private val dispatcher: CoroutineDispatcher,
    private val shouldDelay: Boolean = false,
    private val screen: AnalyticsScreenId? = AnalyticsScreen.SEARCH,
) : TestListViewModel(dispatcher) {
    public override val analytics = RecordingAnalytics()
    override val screenIdentifier: AnalyticsScreenId? get() = screen

    public override val scheduler: SageScheduler = schedulerWith(
        SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher),
    )

    // Its scope is an unrelated one: the base must not depend on it to stop its work.
    protected fun schedulerWith(dispatchers: SageDispatchers) = object : SageScheduler {
        override val dispatchers = dispatchers
        override val coroutineScope = CoroutineScope(dispatcher)
        override val delayManager = object : DelayManager {
            override fun shouldDelay() = shouldDelay
        }
    }
}

internal class RecordingAnalytics : Analytics {
    val screenViews = mutableListOf<Pair<SageAction, AnalyticsScreenId>>()
    val actions = mutableListOf<Pair<SageAction, AnalyticsScreenId>>()

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) {
        screenViews += action to screen
    }

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) {
        actions += action to fromScreen
    }

    override fun logEvent(event: SageEvent) = Unit

    override fun logAutoRefresh() = Unit

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) = Unit
}

/** An app's own event type: typed, and no route string in sight. */
internal open class AppEvent : SageEvent() {
    data class Opened(val id: Long) : AppEvent()
}

/** Runs tasks on [delegate], recording [name] as the current thread while each one runs. */
internal class NamedDispatcher(
    private val delegate: CoroutineDispatcher,
    private val name: String,
    private val threads: FakeThreads,
) : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        delegate.dispatch(
            context,
            Runnable {
                val previous = threads.current
                threads.current = name
                try {
                    block.run()
                } finally {
                    threads.current = previous
                }
            },
        )
    }
}

internal class FakeThreads {
    var current = "caller"
}

internal object NoopStringProvider : StringProvider {
    override fun getString(string: SageStringId): String = string.toString()

    override fun getStringOneArg(string: SageStringId, arg: String): String = string.toString()

    override fun getStringOneInt(string: SageStringId, arg: Int): String = string.toString()

    override fun getStringTwoArgs(string: SageStringId, first: String, second: String): String = string.toString()
}
