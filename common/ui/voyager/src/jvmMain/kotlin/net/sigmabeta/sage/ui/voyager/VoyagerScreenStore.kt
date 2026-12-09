package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable

internal actual val voyagerProvidesScreenStore: Boolean = false

@Composable
internal actual fun currentScreenStoreHost(): ScreenStoreHost? = null
