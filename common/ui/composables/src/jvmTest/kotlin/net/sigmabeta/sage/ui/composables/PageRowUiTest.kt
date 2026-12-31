package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** [ImageNameCaptionListItem] with [RowImageShape.PAGE], and its loading placeholder. */
@OptIn(ExperimentalTestApi::class)
class PageRowUiTest {
    private data class Opened(val id: Long) : SageAction()

    private val primary = Color(0xFF0000FF)
    private val background = Color.White
    private val pageColor = Color(0xFF00C000)

    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())
    private var pixelsPerDp = 1f

    private fun pageRow(id: Long = 1L, active: Boolean = false) = ImageNameCaptionListModel(
        dataId = id,
        name = "Atlas of Europe",
        caption = "42 pages",
        sourceInfo = SourceInfo("page"),
        imagePlaceholder = Icon.Library,
        clickAction = Opened(id),
        active = active,
        imageShape = RowImageShape.PAGE,
    )

    private fun roundRow(id: Long = 1L, active: Boolean = false) =
        pageRow(id, active).copy(imageShape = RowImageShape.CIRCLE)

    private fun loadingRow() = LoadingItemListModel(
        loadingType = LoadingType.TEXT_CAPTION_PAGE,
        loadOperationName = "pages",
        loadPositionOffset = 0,
    )

    /** Shows [initial] in a list [width] wide, scaled down when the test's window is narrower. */
    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        width: Dp = 400.dp,
        sidePadding: Dp = 16.dp,
        fontScale: Float = 1f,
    ) {
        models = initial.toList()
        setContent {
            BoxWithConstraints {
                val density = minOf(LocalDensity.current.density, constraints.maxWidth / width.value)
                pixelsPerDp = density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                    MaterialTheme(lightColorScheme(primary = primary, background = background)) {
                        ProvideSageRenderers(
                            stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                            renderers = SageRenderers(
                                imageContentFor = { { _, _, _, modifier -> Box(modifier.background(pageColor)) } },
                            ),
                        ) {
                            Rows(width, sidePadding)
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    @Composable
    private fun Rows(width: Dp, sidePadding: Dp) {
        Column(Modifier.width(width).background(MaterialTheme.colorScheme.background).testTag("list")) {
            models.forEachIndexed { index, model ->
                Box(Modifier.fillMaxWidth().testTag("row-$index")) {
                    model.Content(
                        sink = ActionSink { sent += it },
                        debug = false,
                        mod = Modifier,
                        pad = PaddingValues(horizontal = sidePadding),
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.heightDp(index: Int = 0): Float =
        onNodeWithTag("row-$index").fetchSemanticsNode().boundsInRoot.height / pixelsPerDp

    private fun ComposeUiTest.pixels(): PixelMap = onNodeWithTag("list").captureToImage().toPixelMap()

    private fun PixelMap.at(xDp: Float, yDp: Float): Color =
        this[(xDp * pixelsPerDp).toInt(), (yDp * pixelsPerDp).toInt()]

    /** The bounds, in dp, of the pixels the page's picture covers. */
    private fun PixelMap.pageBounds(): Rect {
        val columns = (0 until width).filter { x -> (0 until height).any { y -> isPage(x, y) } }
        val rows = (0 until height).filter { y -> (0 until width).any { x -> isPage(x, y) } }
        assertTrue(columns.isNotEmpty(), "no page drawn")
        return Rect(
            left = columns.first() / pixelsPerDp,
            top = rows.first() / pixelsPerDp,
            right = (columns.last() + 1) / pixelsPerDp,
            bottom = (rows.last() + 1) / pixelsPerDp,
        )
    }

    private fun PixelMap.isPage(x: Int, y: Int): Boolean = channelsNearlyEqual(pageColor, this[x, y], tolerance = 40)

    private fun assertRect(expected: Rect, actual: Rect) {
        val near = listOf(
            expected.left to actual.left,
            expected.top to actual.top,
            expected.right to actual.right,
            expected.bottom to actual.bottom,
        ).all { (a, b) -> abs(a - b) <= 1.5f }
        assertTrue(near, "expected $expected, was $actual")
    }

    @Test
    fun `a narrow row is 80 dp with a 48 by 64 dp page at its content edge`() = runComposeUiTest {
        show(pageRow())
        assertEquals(80f, heightDp(), 0.6f)
        assertRect(Rect(16f, 8f, 64f, 72f), pixels().pageBounds())
    }

    @Test
    fun `a wide row is 96 dp with a 60 by 80 dp page`() = runComposeUiTest {
        show(pageRow(), width = 800.dp)
        assertEquals(96f, heightDp(), 1f)
        assertRect(Rect(16f, 8f, 76f, 88f), pixels().pageBounds())
    }

    @Test
    fun `just under 600 dp of row width is still narrow`() = runComposeUiTest {
        show(pageRow(), loadingRow(), width = 599.dp, sidePadding = 0.dp)
        assertEquals(80f, heightDp(0), 1f)
        assertEquals(80f, heightDp(1), 1f)
    }

    @Test
    fun `600 dp of row width is wide`() = runComposeUiTest {
        show(pageRow(), loadingRow(), width = 600.dp, sidePadding = 0.dp)
        assertEquals(96f, heightDp(0), 1f)
        assertEquals(96f, heightDp(1), 1f)
    }

    @Test
    fun `the row's margins do not count towards its width`() = runComposeUiTest {
        show(pageRow(), loadingRow(), width = 620.dp, sidePadding = 16.dp)
        assertEquals(80f, heightDp(0), 1f)
        assertEquals(80f, heightDp(1), 1f)
    }

    @Test
    fun `text starts 12 dp after the page and is centred on it`() = runComposeUiTest {
        show(pageRow())
        val name = onNodeWithText("Atlas of Europe", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val caption = onNodeWithText("42 pages", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(16f + 48f + 12f, name.left / pixelsPerDp, 1f)
        assertEquals(40f, (name.top + caption.bottom) / 2f / pixelsPerDp, 1f)
    }

    @Test
    fun `large text grows the row and leaves the page its size, centred`() = runComposeUiTest {
        show(pageRow(), loadingRow(), fontScale = 2f)
        val height = heightDp(0)
        assertTrue(height > 88f, "row is $height dp")
        assertRect(Rect(16f, height / 2f - 32f, 64f, height / 2f + 32f), pixels().pageBounds())
        assertEquals(height, heightDp(1), 1f, "the loading row grows with it")
    }

    @Test
    fun `a tap anywhere on the row sends its action`() = runComposeUiTest {
        show(pageRow(id = 7L))
        onNodeWithTag("row-0").performTouchInput { click(Offset(40f * pixelsPerDp, 40f * pixelsPerDp)) }
        onNodeWithTag("row-0").performTouchInput { click(Offset(390f * pixelsPerDp, 2f * pixelsPerDp)) }
        onNodeWithTag("row-0").performTouchInput { click(Offset(200f * pixelsPerDp, 78f * pixelsPerDp)) }
        assertEquals<List<SageAction>>(listOf(Opened(7L), Opened(7L), Opened(7L)), sent)
    }

    @Test
    fun `a page row reads the same to accessibility services as a round row`() = runComposeUiTest {
        fun semantics(): SemanticsConfiguration =
            onNode(hasClickAction()).fetchSemanticsNode().config

        show(roundRow())
        val round = semantics()
        onNodeWithTag("ImageNameCaptionListModel").assertIsNotSelected()
        models = listOf(pageRow())
        waitForIdle()
        val page = semantics()
        assertEquals(round.map { it.key }.toSet(), page.map { it.key }.toSet())
        assertEquals(round.getOrNull(SemanticsProperties.Shape), page.getOrNull(SemanticsProperties.Shape))
        assertEquals(round.getOrNull(SemanticsProperties.Text), page.getOrNull(SemanticsProperties.Text))
        assertEquals(null, page.getOrNull(SemanticsProperties.ContentDescription))

        models = listOf(pageRow(active = true))
        waitForIdle()
        onNodeWithTag("ImageNameCaptionListModel").assertIsSelected()
    }

    @Test
    fun `an active row's shadow is tinted, reaches past the row and moves nothing`() = runComposeUiTest {
        show(pageRow(id = 1L), pageRow(id = 2L))
        val normal = pixels()
        val below = normal.at(40f, 73f)
        assertTrue(below.blue < 1f, "a normal page has a black shadow, was $below")
        assertEquals(below.red, below.blue, 0.02f)

        models = listOf(pageRow(id = 1L, active = true), pageRow(id = 2L))
        waitForIdle()
        val active = pixels()
        val tinted = active.at(40f, 73f)
        assertTrue(tinted.blue - tinted.red > 0.05f, "the shadow is primary, was $tinted")
        val pastTheRow = active.at(40f, 80.8f)
        assertTrue(pastTheRow.blue - pastTheRow.red > 0.004f, "the row clips the shadow, was $pastTheRow")
        assertEquals(80f, heightDp(), 0.6f)
        assertEquals(pageColor, active.at(18f, 40f))
        assertEquals(pageColor, active.at(62f, 40f))
    }

    @Test
    fun `a press highlights the whole row, page included, inside rounded corners`() = runComposeUiTest {
        show(pageRow())
        val resting = pixels()
        mainClock.autoAdvance = false
        onNodeWithTag("row-0").performTouchInput { down(Offset(200f * pixelsPerDp, 40f * pixelsPerDp)) }
        mainClock.advanceTimeBy(1_000L)
        val pressed = pixels()
        listOf(40f to 40f, 200f to 4f, 300f to 60f, 388f to 40f).forEach { (x, y) ->
            assertNotEquals(resting.at(x, y), pressed.at(x, y), "highlight at $x, $y")
        }
        // The highlight spans 8 to 392 dp, rounded by 8 dp.
        listOf(8.5f to 0.5f, 391f to 0.5f, 391f to 79f, 4f to 40f).forEach { (x, y) ->
            assertEquals(resting.at(x, y), pressed.at(x, y), "no highlight at $x, $y")
        }
    }
}
