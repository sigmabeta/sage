package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.Flow
import net.sigmabeta.sage.ui.desktopwindow.backMouseButton

/**
 * The desktop window's Back input.
 *
 * [backKeys] is the Escape/Backspace signal stream built by the app's window key handler; each
 * emission runs [onBack], the same policy entry point as the top-bar arrow. Unlike Android,
 * `enabled` is deliberately not applied: nothing else on desktop pops a pushed screen, and the
 * shared Back policy itself decides Pop / SelectHome / Outer at every level. Gating on `canPop`
 * would swallow the tab-root branches.
 *
 * The mouse back button is a pointer event, so it needs no focus and is observed across the whole
 * shell; [wrap] contributes it.
 */
class DesktopShellPlatformBack(private val backKeys: Flow<Unit>) : ShellPlatformBack {
    @Composable
    override fun Handler(enabled: Boolean, onBack: () -> Unit) {
        val currentOnBack by rememberUpdatedState(onBack)
        LaunchedEffect(backKeys) {
            backKeys.collect { currentOnBack() }
        }
    }

    override fun wrap(base: Modifier, onBack: () -> Unit): Modifier = base.backMouseButton(onBack)
}
