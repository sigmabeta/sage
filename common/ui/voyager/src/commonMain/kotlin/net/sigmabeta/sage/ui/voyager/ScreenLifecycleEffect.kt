package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction

/**
 * The [LifecycleOwner] screens observe for foreground and background, supplied by the app's host
 * shell. Defaults to `null`, so a screen rendered outside the shell (an isolated screen test, a
 * preview) receives no lifecycle actions instead of crashing on a missing owner.
 */
val LocalScreenLifecycleOwner = staticCompositionLocalOf<LifecycleOwner?> { null }

/**
 * Feeds the screen's foreground lifecycle into [actionSink], normally the screen's view model, as
 * plain actions:
 *
 * - `ON_RESUME` sends [SageAction.Resume]. That covers the app returning to the foreground and the
 *   window regaining focus, and also entering composition while the owner is already resumed.
 * - `ON_PAUSE` and leaving composition send [SageAction.Pause].
 *
 * Each [Resume][SageAction.Resume] is matched by one [Pause][SageAction.Pause]. A screen that leaves
 * composition while the host is paused gets no second one. Replacing [actionSink] pauses the old
 * sink and resumes the new one, so pass a stable instance: a lambda rebuilt on each recomposition
 * would pause and resume every time.
 *
 * Only the active (composed) screen runs this, so only it receives the pair. Screens that do not
 * care ignore both in their action handler. Does nothing when [LocalScreenLifecycleOwner] is null.
 */
@Composable
fun ScreenLifecycleEffect(actionSink: ActionSink) {
    val owner = LocalScreenLifecycleOwner.current ?: return
    // Keyed by the sink as well as the owner: a screen replaced in place (same composition slot, new
    // view model) must restart the effect, or the old sink keeps the pair and the new one gets none.
    LifecycleResumeEffect(actionSink, owner, lifecycleOwner = owner) {
        actionSink.sendAction(SageAction.Resume)
        onPauseOrDispose { actionSink.sendAction(SageAction.Pause) }
    }
}
