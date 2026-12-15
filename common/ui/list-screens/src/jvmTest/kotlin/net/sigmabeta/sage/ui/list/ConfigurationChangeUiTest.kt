package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame

@OptIn(ExperimentalTestApi::class)
class ConfigurationChangeUiTest {
    @Test
    fun `changing window and density recompose the width class in the same composition`() = runComposeUiTest {
        var widthPx by mutableStateOf(360)
        var densityScale by mutableStateOf(1f)
        var fontScale by mutableStateOf(1f)
        var marker: Any? = null
        var disposed = false

        setContent {
            val windowInfo = remember {
                object : WindowInfo {
                    override val isWindowFocused: Boolean = true

                    override val containerSize: IntSize
                        get() = IntSize(widthPx, 800)
                }
            }
            DisposableEffect(Unit) {
                onDispose { disposed = true }
            }
            CompositionLocalProvider(
                LocalWindowInfo provides windowInfo,
                LocalDensity provides Density(density = densityScale, fontScale = fontScale),
            ) {
                val rememberedMarker = remember { Any() }
                SideEffect { marker = rememberedMarker }
                BasicText(currentWindowWidthClass().name, Modifier.testTag("width-class"))
                BasicText(LocalDensity.current.fontScale.toString(), Modifier.testTag("font-scale"))
            }
        }

        waitForIdle()
        onNodeWithTag("width-class").assertTextEquals("COMPACT")
        onNodeWithTag("font-scale").assertTextEquals("1.0")
        val firstMarker = checkNotNull(marker)

        runOnIdle { widthPx = 900 }
        waitForIdle()
        onNodeWithTag("width-class").assertTextEquals("EXPANDED")
        assertSame(firstMarker, marker)
        assertFalse(disposed)

        runOnIdle { densityScale = 2f }
        waitForIdle()
        onNodeWithTag("width-class").assertTextEquals("COMPACT")
        assertSame(firstMarker, marker)
        assertFalse(disposed)

        runOnIdle { fontScale = 1.5f }
        waitForIdle()
        onNodeWithTag("font-scale").assertTextEquals("1.5")
        assertSame(firstMarker, marker)
        assertFalse(disposed)
    }
}
