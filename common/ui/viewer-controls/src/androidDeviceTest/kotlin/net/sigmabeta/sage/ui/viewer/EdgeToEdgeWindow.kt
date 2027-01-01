package net.sigmabeta.sage.ui.viewer

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/** Draws the test's window behind the system's bars, as an app's is. Before Android 15 it would end at them. */
@Composable
internal fun EdgeToEdgeWindow() {
    val activity = LocalActivity.current as ComponentActivity
    DisposableEffect(activity) {
        activity.enableEdgeToEdge()
        onDispose {}
    }
}
