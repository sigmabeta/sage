package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModelStoreOwner

/**
 * The current tab's shared [ViewModelStoreOwner]: one store per tab, which every screen on that
 * tab's stack (its root and any screen pushed above it) resolves to the same instance.
 *
 * Use it for state the tab root owns and a pushed screen reads or updates, such as a selection
 * whose detail is pushed as its own screen at narrow widths:
 *
 * ```kotlin
 * val owner = shellTabViewModelStoreOwner()
 * val viewModel = viewModel(viewModelStoreOwner = owner) { ListViewModel() }
 * // or, through a factory that reads LocalViewModelStoreOwner:
 * CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { metroViewModel<ListViewModel>() }
 * ```
 *
 * It lives as long as the tab's root: through pushes and pops above it, tab switches (the tab
 * reopens at its root, and the store is kept) and recomposition, and is cleared once when the root
 * is disposed. A plain `viewModel()` still resolves the screen's own per-screen store, so nothing
 * shares a view model unless it asks for this owner.
 *
 * Only valid inside a [ShellTab]'s content.
 */
@Composable
fun shellTabViewModelStoreOwner(): ViewModelStoreOwner = LocalShellTabViewModelStoreOwner.current

/** Provided by [ShellTabContent] around the tab's stack. */
internal val LocalShellTabViewModelStoreOwner = staticCompositionLocalOf<ViewModelStoreOwner> {
    error("No tab ViewModelStoreOwner provided — call shellTabViewModelStoreOwner() inside a ShellTab.")
}
