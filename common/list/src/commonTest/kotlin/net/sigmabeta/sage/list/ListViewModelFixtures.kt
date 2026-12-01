package net.sigmabeta.sage.list

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TitleBarModel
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

    fun clear() = viewModelScope.cancel()
}

/** [BareListViewModel] with an injected derivation dispatcher. */
internal open class TestListViewModel(
    override val derivationDispatcher: CoroutineDispatcher,
    onDerive: (Int) -> Unit = {},
) : BareListViewModel(onDerive)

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
