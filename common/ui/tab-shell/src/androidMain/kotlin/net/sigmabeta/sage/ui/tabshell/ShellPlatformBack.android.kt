package net.sigmabeta.sage.ui.tabshell

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

private object AndroidShellPlatformBack : ShellPlatformBack {
    @Composable
    override fun Handler(enabled: Boolean, onBack: () -> Unit) {
        BackHandler(enabled = enabled, onBack = onBack)
    }
}

internal actual fun defaultShellPlatformBack(): ShellPlatformBack = AndroidShellPlatformBack
