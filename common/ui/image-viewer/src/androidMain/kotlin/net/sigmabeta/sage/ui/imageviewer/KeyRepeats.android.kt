package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable

@Composable
internal actual fun rememberKeyRepeats(): KeyRepeats = AndroidKeyRepeats

private val AndroidKeyRepeats = KeyRepeats { it.nativeKeyEvent.repeatCount > 0 }
