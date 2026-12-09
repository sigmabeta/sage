package net.sigmabeta.sage.ui.voyager

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.findViewTreeSavedStateRegistryOwner

internal actual val voyagerProvidesScreenStore: Boolean = true

/**
 * The view tree's owners: the Activity, or a Fragment's view, or whatever else hosts the
 * `ComposeView`. Null when the view tree has no `ViewModelStoreOwner` or `LifecycleOwner`; the
 * screen then falls back to Voyager's own owner.
 */
@Composable
internal actual fun currentScreenStoreHost(): ScreenStoreHost? {
    val view = LocalView.current
    val context = LocalContext.current
    return remember(view, context) {
        val storeOwner = view.findViewTreeViewModelStoreOwner()
        val lifecycleOwner = view.findViewTreeLifecycleOwner()
        if (storeOwner == null || lifecycleOwner == null) {
            null
        } else {
            ViewTreeScreenStoreHost(
                viewModelStoreOwner = storeOwner,
                lifecycleOwner = lifecycleOwner,
                savedStateRegistry = view.findViewTreeSavedStateRegistryOwner()?.savedStateRegistry,
                activity = context.findActivity(),
                applicationContext = context.applicationContext,
            )
        }
    }
}

private class ViewTreeScreenStoreHost(
    override val viewModelStoreOwner: ViewModelStoreOwner,
    private val lifecycleOwner: LifecycleOwner,
    override val savedStateRegistry: SavedStateRegistry?,
    private val activity: Activity?,
    applicationContext: Context,
) : ScreenStoreHost {
    override val lifecycle: Lifecycle get() = lifecycleOwner.lifecycle

    override val isChangingConfigurations: Boolean get() = activity?.isChangingConfigurations == true

    override val creationExtras: CreationExtras = MutableCreationExtras().apply {
        (applicationContext as? Application)?.let { set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, it) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
