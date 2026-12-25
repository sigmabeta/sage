package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ListDetailLayoutTest {
    private val containerTag = "container"
    private val listTag = "list"
    private val detailTag = "detail"

    @Test
    fun `both panes only at EXPANDED`() {
        WidthClass.entries.forEach { widthClass ->
            val spec = listDetailLayoutFor(widthClass)
            assertEquals(
                widthClass == WidthClass.EXPANDED,
                spec.twoPane,
                "twoPane for $widthClass",
            )
        }
    }

    @Test
    fun `width classes from window widths decide two panes at 840 and above`() {
        listOf(
            0 to false,
            599 to false,
            600 to false,
            839 to false,
            840 to true,
            1120 to true,
            2000 to true,
        ).forEach { (widthDp, expected) ->
            assertEquals(
                expected,
                listDetailLayoutFor(WidthClass.fromDp(widthDp)).twoPane,
                "twoPane for ${widthDp}dp",
            )
        }
    }

    @Test
    fun `defaults are 45 percent clamped to 360 to 520dp`() {
        val spec = listDetailLayoutFor(WidthClass.EXPANDED)
        assertEquals(0.45f, spec.listFraction)
        assertEquals(360.dp, spec.listMinWidth)
        assertEquals(520.dp, spec.listMaxWidth)
        assertEquals(378.dp, spec.listWidthFor(840.dp))
        assertEquals(468.dp, spec.listWidthFor(1040.dp))
        assertEquals(504.dp, spec.listWidthFor(1120.dp))
    }

    @Test
    fun `list width clamps to the minimum width`() {
        val spec = listDetailLayoutFor(WidthClass.EXPANDED)
        assertEquals(360.dp, spec.listWidthFor(400.dp))
        assertEquals(360.dp, spec.listWidthFor(800.dp))
    }

    @Test
    fun `list width clamps to the maximum width`() {
        val spec = listDetailLayoutFor(WidthClass.EXPANDED)
        assertEquals(520.dp, spec.listWidthFor(1200.dp))
        assertEquals(520.dp, spec.listWidthFor(2000.dp))
    }

    @Test
    fun `custom fraction and bounds are used`() {
        val spec = listDetailLayoutFor(
            widthClass = WidthClass.EXPANDED,
            listFraction = 0.5f,
            listMinWidth = 200.dp,
            listMaxWidth = 400.dp,
        )
        assertEquals(300.dp, spec.listWidthFor(600.dp))
        assertEquals(200.dp, spec.listWidthFor(300.dp))
        assertEquals(400.dp, spec.listWidthFor(1000.dp))
    }

    @Test
    fun `a non-positive available width gives a zero width list pane`() {
        val spec = listDetailLayoutFor(WidthClass.EXPANDED)
        assertEquals(0.dp, spec.listWidthFor(0.dp))
        assertEquals(0.dp, spec.listWidthFor((-10).dp))
    }

    @Test
    fun `below EXPANDED keeps the configured width spec but does not compose the detail`() {
        val spec = listDetailLayoutFor(WidthClass.MEDIUM, listFraction = 0.4f)
        assertFalse(spec.twoPane)
        assertEquals(0.4f, spec.listFraction)
        assertEquals(400.dp, spec.listWidthFor(1000.dp))
    }

    private fun ComposeUiTest.render(
        widthClass: WidthClass,
        containerWidth: Dp = 1000.dp,
        listFraction: Float = 0.45f,
        listMinWidth: Dp = 360.dp,
        listMaxWidth: Dp = 520.dp,
    ): Density {
        var fitted = Density(1f)
        setContent {
            MaterialTheme {
                BoxWithConstraints {
                    val host = LocalDensity.current
                    val density = Density(
                        density = minOf(host.density, constraints.maxWidth / containerWidth.value),
                        fontScale = host.fontScale,
                    )
                    fitted = density
                    CompositionLocalProvider(LocalDensity provides density) {
                        Box(
                            Modifier
                                .width(containerWidth)
                                .height(600.dp)
                                .testTag(containerTag),
                        ) {
                            ListDetailLayout(
                                widthClass = widthClass,
                                list = { Box(Modifier.fillMaxSize().testTag(listTag)) },
                                detail = { Box(Modifier.fillMaxSize().testTag(detailTag)) },
                                modifier = Modifier.fillMaxSize(),
                                listFraction = listFraction,
                                listMinWidth = listMinWidth,
                                listMaxWidth = listMaxWidth,
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        return fitted
    }

    private fun ComposeUiTest.bounds(tag: String): Rect =
        onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun assertDpWidth(
        density: Density,
        containerWidth: Dp,
        expectedWidth: Dp,
        actualBounds: Rect,
        containerBounds: Rect,
    ) {
        val expectedRatio = expectedWidth.value / containerWidth.value
        val actualRatio = actualBounds.width / containerBounds.width
        assertEquals(expectedRatio, actualRatio, 0.005f, "pane width ratio")
        assertEquals(expectedWidth.value * density.density, actualBounds.width, 1f, "pane width")
    }

    @Test
    fun `EXPANDED composes both panes with the list pane at 45 percent and a divider between`() = runComposeUiTest {
        val density = render(WidthClass.EXPANDED, containerWidth = 1000.dp)
        val container = bounds(containerTag)
        val list = bounds(listTag)
        val detail = bounds(detailTag)

        onNodeWithTag(detailTag).assertExists()
        assertDpWidth(density, 1000.dp, 450.dp, list, container)
        assertEquals(container.left, list.left, 1f)
        assertEquals(container.top, list.top, 1f)
        assertEquals(container.bottom, list.bottom, 1f)
        assertEquals(container.top, detail.top, 1f)
        assertEquals(container.bottom, detail.bottom, 1f)
        assertEquals(container.right, detail.right, 1f)
        assertTrue(detail.left > list.right, "detail sits after the list")
        val dividerRatio = 1f / 1000f
        assertEquals(dividerRatio, (detail.left - list.right) / container.width, 0.002f)
        assertTrue(list.width < detail.width, "list pane is narrower than the detail pane")
    }

    @Test
    fun `EXPANDED clamps the list pane to the configured minimum`() {
        runComposeUiTest {
            val density = render(
                widthClass = WidthClass.EXPANDED,
                containerWidth = 1000.dp,
                listFraction = 0.25f,
                listMinWidth = 260.dp,
                listMaxWidth = 320.dp,
            )
            assertDpWidth(density, 1000.dp, 260.dp, bounds(listTag), bounds(containerTag))
        }
    }

    @Test
    fun `EXPANDED clamps the list pane to the configured maximum`() {
        runComposeUiTest {
            val density = render(
                widthClass = WidthClass.EXPANDED,
                containerWidth = 1000.dp,
                listFraction = 0.45f,
                listMinWidth = 360.dp,
                listMaxWidth = 400.dp,
            )
            assertDpWidth(density, 1000.dp, 400.dp, bounds(listTag), bounds(containerTag))
        }
    }

    @Test
    fun `below EXPANDED composes only the list slot and leaves the detail uncomposed`() {
        listOf(WidthClass.COMPACT, WidthClass.MEDIUM).forEach { widthClass ->
            runComposeUiTest {
                render(widthClass = widthClass, containerWidth = 700.dp)
                onNodeWithTag(listTag).assertExists()
                onNodeWithTag(detailTag).assertDoesNotExist()
                val container = bounds(containerTag)
                val list = bounds(listTag)
                assertEquals(container.left, list.left, 1f)
                assertEquals(container.right, list.right, 1f)
                assertEquals(container.top, list.top, 1f)
                assertEquals(container.bottom, list.bottom, 1f)
            }
        }
    }

    @Test
    fun `DetailPlaceholder centres its text with 24dp padding`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .width(300.dp)
                        .height(200.dp)
                        .testTag(containerTag),
                ) {
                    DetailPlaceholder("Nothing selected", Modifier.fillMaxSize())
                }
            }
        }
        val container = bounds(containerTag)
        val text = onNodeWithText("Nothing selected").fetchSemanticsNode().boundsInRoot
        val containerCenterX = (container.left + container.right) / 2f
        val containerCenterY = (container.top + container.bottom) / 2f
        val textCenterX = (text.left + text.right) / 2f
        val textCenterY = (text.top + text.bottom) / 2f
        assertEquals(containerCenterX, textCenterX, 1f, "text is centred horizontally")
        assertEquals(containerCenterY, textCenterY, 1f, "text is centred vertically")
        val paddingPx = container.width * (24f / 300f)
        assertTrue(text.left >= container.left + paddingPx - 1f, "text clears the 24dp start padding")
        assertTrue(text.right <= container.right - paddingPx + 1f, "text clears the 24dp end padding")
    }
}
