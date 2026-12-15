package net.sigmabeta.sage.testing.uitest

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Desktop only: the scene size and density reach the composition, and the width helper reads them. */
class DesktopSceneTest {
    @Test
    fun theConfiguredViewportSizesAndDensifiesTheContent() {
        val run = Run()
        var density = 0f
        var windowWidthPx = 0
        var windowHeightPx = 0
        var maxWidthDp = 0f
        var maxHeightDp = 0f
        run.host(
            sceneWidthPx = 1080,
            sceneHeightPx = 2400,
            density = 2.625f,
            content = {
                density = LocalDensity.current.density
                val window = LocalWindowInfo.current.containerSize
                windowWidthPx = window.width
                windowHeightPx = window.height
                BoxWithConstraints {
                    maxWidthDp = maxWidth.value
                    maxHeightDp = maxHeight.value
                    Text("hosted")
                }
            },
        ) {
            assertEquals(2.625f, density, DENSITY_TOLERANCE)
            assertEquals(1080, windowWidthPx)
            assertEquals(2400, windowHeightPx)
            assertEquals(1080f / 2.625f, maxWidthDp, DP_TOLERANCE)
            assertEquals(2400f / 2.625f, maxHeightDp, DP_TOLERANCE)
            assertEquals(1080f / 2.625f, layoutWidthDp, DP_TOLERANCE)
            assertEquals(WidthClass.COMPACT, layoutWidthClass)
        }
    }

    @Test
    fun theLayoutWidthComesFromTheSceneEvenWithoutContentFillingIt() {
        val run = Run()
        run.host(sceneWidthPx = 1000, sceneHeightPx = 700, density = 1.5f) {
            assertEquals(1000f / 1.5f, layoutWidthDp, DP_TOLERANCE)
            assertEquals(WidthClass.MEDIUM, layoutWidthClass)
        }
    }

    @Test
    fun theUnsetSceneKeepsTheDefaultSizeAndDensity() {
        val run = Run()
        var density = 0f
        var window = 0 to 0
        run.host(content = {
            density = LocalDensity.current.density
            val size = LocalWindowInfo.current.containerSize
            window = size.width to size.height
        }) {
            assertEquals(1f, density, DENSITY_TOLERANCE)
            assertEquals(1024 to 768, window)
            assertEquals(1024f, layoutWidthDp)
            assertEquals(WidthClass.EXPANDED, layoutWidthClass)
        }
    }

    @Test
    fun aWidthJustBelowTheMediumThresholdIsCompact() {
        val run = Run()
        run.host(sceneWidthPx = 1200, sceneHeightPx = 800, density = 2.001f) {
            assertTrue(layoutWidthDp < WidthClass.MEDIUM_MIN_DP, "$layoutWidthDp")
            assertEquals(WidthClass.COMPACT, layoutWidthClass)
        }
    }

    private companion object {
        const val DP_TOLERANCE = 0.01f
        const val DENSITY_TOLERANCE = 0.001f
    }
}
