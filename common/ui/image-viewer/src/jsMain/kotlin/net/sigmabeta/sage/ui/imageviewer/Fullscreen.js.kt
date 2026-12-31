package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import net.sigmabeta.sage.webshell.DocumentFullscreen
import net.sigmabeta.sage.webshell.FullscreenSession

private val pageFullscreen by lazy { Fullscreen(FullscreenSession(DocumentFullscreen())) }

@Composable
actual fun rememberFullscreen(): Fullscreen = pageFullscreen
