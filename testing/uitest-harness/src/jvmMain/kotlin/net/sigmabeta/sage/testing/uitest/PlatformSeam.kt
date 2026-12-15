package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import java.io.File
import kotlin.time.Duration.Companion.seconds

internal actual fun platformArtifactDir(): File? = null

internal actual fun platformTestArgument(key: String): String? = System.getProperty(key)

internal actual fun platformLayoutWidthDp(config: UiTestConfig): Float = config.layoutWidthDp

@Suppress("DEPRECATION") // first-generation runComposeUiTest, for its unconfined dispatcher
@OptIn(ExperimentalTestApi::class)
internal actual fun runUiTestScene(config: UiTestConfig, block: suspend ComposeUiTest.() -> Unit) {
    if (config.sceneWidthPx == null && config.sceneHeightPx == null && config.density == null) {
        runComposeUiTest(block = block)
        return
    }
    val sceneSize = Size(
        (config.sceneWidthPx ?: DEFAULT_SCENE_WIDTH_PX).toFloat(),
        (config.sceneHeightPx ?: DEFAULT_SCENE_HEIGHT_PX).toFloat(),
    )
    val density = Density(config.density ?: DEFAULT_DENSITY)
    // The same first-generation runner and 60 s timeout as runComposeUiTest, with the scene it sizes
    // by default made explicit.
    runSkikoComposeUiTest(size = sceneSize, density = density, testTimeout = 60.seconds) { block(this) }
}
