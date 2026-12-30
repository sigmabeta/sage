package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.Density
import java.io.File
import kotlin.time.Duration.Companion.seconds

internal actual fun platformArtifactDir(): File? = null

internal actual fun platformTestArgument(key: String): String? = System.getProperty(key)

internal actual fun platformLayoutWidthDp(config: UiTestConfig): Float = config.layoutWidthDp

/**
 * What Compose's first-generation `runComposeUiTest` and `runSkikoComposeUiTest` do, and with their 60 s timeout.
 * The scene is made here because only this type of it takes an idling resource.
 */
@OptIn(ExperimentalTestApi::class)
internal actual fun runUiTestScene(config: UiTestConfig, block: suspend ComposeUiTest.() -> Unit) {
    val dispatcher = UiThreadTestDispatcher()
    val scene = DesktopComposeUiTest(
        width = config.sceneWidthPx ?: DEFAULT_SCENE_WIDTH_PX,
        height = config.sceneHeightPx ?: DEFAULT_SCENE_HEIGHT_PX,
        effectContext = dispatcher,
        testTimeout = 60.seconds,
        density = Density(config.density ?: DEFAULT_DENSITY),
        useStandardTestDispatcherForComposition = false,
    )
    scene.registerIdlingResource(dispatcher)
    scene.runTest { block(this) }
}
