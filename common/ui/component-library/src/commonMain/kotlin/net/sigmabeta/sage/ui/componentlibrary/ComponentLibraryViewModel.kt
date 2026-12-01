package net.sigmabeta.sage.ui.componentlibrary

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.list.ListViewModel
import net.sigmabeta.sage.ui.StringProvider

/**
 * The gallery's ViewModel: forwards [ComponentLibraryAction]s to the pure [reduce] and ignores
 * everything else.
 *
 * It is a plain [ListViewModel] with nothing contributed to a DI graph; the app constructs it, or
 * extends it, and owns its ViewModel key. To add what the base leaves optional (`analytics` with
 * `screenIdentifier`, `scheduler`, `derivationDispatcher`, `loadDelayMillis`), or to handle more
 * actions, subclass it: override the property, or [handleAction] and call `super` for the rest.
 *
 * @param stringProvider Resolves the strings of every rendered state.
 * @param opening The state to open with: the app's title and extra rows, and the starting config.
 */
open class ComponentLibraryViewModel(
    final override val stringProvider: StringProvider,
    private val opening: ComponentLibraryState,
) : ListViewModel<ComponentLibraryState>() {
    override fun initialState(): ComponentLibraryState = opening

    override fun handleAction(action: SageAction) {
        when (action) {
            is ComponentLibraryAction -> updateState { it.copy(config = it.config.reduce(action)) }
            else -> Unit
        }
    }
}
