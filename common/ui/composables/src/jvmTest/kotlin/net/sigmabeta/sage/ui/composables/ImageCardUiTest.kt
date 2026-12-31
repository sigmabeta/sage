package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.LabelTone
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.composables.subs.LocalForceFakeImages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ImageCardUiTest {
    private companion object {
        const val CARD_WIDTH_DP = 200f
        const val CONTAINER_TAG = "container"
        val BACKGROUND = Color(0xFFFF00FF)
        val PICTURE = Color(0xFF00C853)
    }

    private data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
    }

    private data object OpenCard : SageAction()

    private val sent = mutableListOf<SageAction>()
    private var model by mutableStateOf<ImageCardListModel?>(null)
    private var containerWidth by mutableStateOf(Dp.Unspecified)
    private var panelColor by mutableStateOf(Color.Unspecified)

    private val previewRenderers = SageRenderers(
        previewImage = { _, modifier -> Box(modifier.background(PICTURE)) },
    )

    @Composable
    private fun TestContent(content: @Composable () -> Unit) {
        MaterialTheme {
            panelColor = MaterialTheme.colorScheme.surfaceContainerHighest
            CompositionLocalProvider(LocalForceFakeImages provides true) {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    renderers = previewRenderers,
                    content = content,
                )
            }
        }
    }

    private fun ComposeUiTest.showCard(
        model: ImageCardListModel,
        width: Dp = CARD_WIDTH_DP.dp,
        padding: PaddingValues = PaddingValues(),
    ) {
        this@ImageCardUiTest.model = model
        containerWidth = width
        setContent {
            TestContent {
                Box(
                    modifier = Modifier
                        .width(containerWidth)
                        .background(BACKGROUND)
                        .testTag(CONTAINER_TAG),
                ) {
                    this@ImageCardUiTest.model?.Content(
                        sink = ActionSink { sent += it },
                        debug = false,
                        mod = Modifier,
                        pad = padding,
                    )
                }
            }
        }
    }

    private fun card(
        name: String = "Screen name",
        caption: String = "",
        labels: List<ImageCardLabel> = emptyList(),
        aspectRatio: Float = 1f,
        pictureWidthDp: Float? = null,
        onPanel: Boolean = false,
        clickAction: SageAction = OpenCard,
    ) = ImageCardListModel(
        dataId = 1L,
        name = name,
        sourceInfo = SourceInfo("generated://card"),
        imagePlaceholder = Icon.Album,
        aspectRatio = aspectRatio,
        clickAction = clickAction,
        caption = caption,
        labels = labels.toImmutableList(),
        pictureWidthDp = pictureWidthDp,
        onPanel = onPanel,
    )

    private fun ComposeUiTest.containerPixels(): PixelMap =
        onNodeWithTag(CONTAINER_TAG).captureToImage().toPixelMap()

    private fun PixelMap.boundsOf(target: Color, tolerance: Int = 8): Bounds {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (channelsNearlyEqual(target, this[x, y], tolerance)) {
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x)
                    bottom = maxOf(bottom, y)
                }
            }
        }
        assertTrue(right >= left && bottom >= top, "no pixels of $target found")
        return Bounds(left, top, right + 1, bottom + 1)
    }

    private fun ComposeUiTest.assertPictureFrame(
        expectedLeftDp: Float,
        expectedTopDp: Float,
        expectedWidthDp: Float,
        expectedHeightDp: Float,
    ) {
        val pxPerDp = density.density
        val bounds = containerPixels().boundsOf(PICTURE)
        assertEquals(expectedLeftDp * pxPerDp, bounds.left.toFloat(), 2f * pxPerDp, "picture left")
        assertEquals(expectedTopDp * pxPerDp, bounds.top.toFloat(), 2f * pxPerDp, "picture top")
        assertEquals(expectedWidthDp * pxPerDp, bounds.width.toFloat(), 2f * pxPerDp, "picture width")
        assertEquals(expectedHeightDp * pxPerDp, bounds.height.toFloat(), 2f * pxPerDp, "picture height")
    }

    @Test
    fun `a picture fills the card width in its own proportions`() = runComposeUiTest {
        showCard(card(name = "Wide", aspectRatio = 0.5f))

        assertPictureFrame(expectedLeftDp = 0f, expectedTopDp = 0f, expectedWidthDp = 200f, expectedHeightDp = 400f)
    }

    @Test
    fun `a picture is never drawn above its own size and is start aligned`() = runComposeUiTest {
        showCard(card(name = "Small", aspectRatio = 1f, pictureWidthDp = 48f))

        assertPictureFrame(expectedLeftDp = 0f, expectedTopDp = 0f, expectedWidthDp = 48f, expectedHeightDp = 48f)
    }

    @Test
    fun `a tall picture is capped at 560 dp high and starts at the cell edge`() = runComposeUiTest {
        showCard(card(name = "Tall", aspectRatio = 0.8f), width = 700.dp)

        assertPictureFrame(expectedLeftDp = 0f, expectedTopDp = 0f, expectedWidthDp = 448f, expectedHeightDp = 560f)
    }

    @Test
    fun `a component sits centred on a panel at least 96 dp high and at most real size`() = runComposeUiTest {
        showCard(card(name = "Component", aspectRatio = 1f, pictureWidthDp = 48f, onPanel = true))

        val pxPerDp = density.density
        val pixels = containerPixels()
        val panel = pixels.boundsOf(panelColor)
        assertEquals(0f, panel.left.toFloat(), 2f * pxPerDp, "panel left")
        assertEquals(0f, panel.top.toFloat(), 2f * pxPerDp, "panel top")
        assertEquals(200f * pxPerDp, panel.width.toFloat(), 2f * pxPerDp, "panel width")
        assertEquals(96f * pxPerDp, panel.height.toFloat(), 2f * pxPerDp, "panel height")

        val picture = pixels.boundsOf(PICTURE)
        assertEquals(200f * pxPerDp / 2f, picture.centerX, 1.5f * pxPerDp, "picture centre x")
        assertEquals(96f * pxPerDp / 2f, picture.centerY, 1.5f * pxPerDp, "picture centre y")
        assertEquals(48f * pxPerDp, picture.width.toFloat(), 2f * pxPerDp, "picture width")
        assertEquals(48f * pxPerDp, picture.height.toFloat(), 2f * pxPerDp, "picture height")
    }

    @Test
    fun `a card without labels shows its caption directly under the name`() = runComposeUiTest {
        showCard(card(name = "No labels", caption = "Just a caption"))

        onNodeWithText("Just a caption", useUnmergedTree = true).assertExists()
        val node = onNodeWithTag("ImageCardListModel").fetchSemanticsNode()
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("No labels", "Just a caption"), texts)

        val pxPerDp = density.density
        val name = onNodeWithText("No labels", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val caption = onNodeWithText("Just a caption", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(4f * pxPerDp, caption.top - name.bottom, 1.5f * pxPerDp, "name to caption gap")
    }

    @Test
    fun `a card without a caption ends after its labels`() = runComposeUiTest {
        val labels = listOf(
            ImageCardLabel("Changed", LabelTone.HIGHLIGHT),
            ImageCardLabel("Phone size", LabelTone.NOTICE),
        )
        showCard(card(name = "No caption", labels = labels))

        val node = onNodeWithTag("ImageCardListModel").fetchSemanticsNode()
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("No caption", "Changed", "Phone size"), texts)
        onAllNodesWithText("No caption").assertCountEquals(1)
    }

    @Test
    fun `a card is one accessibility node reading name, labels then the full caption`() = runComposeUiTest {
        val name = "Friday at the Blue Door"
        val labels = listOf(
            ImageCardLabel("Changed", LabelTone.HIGHLIGHT),
            ImageCardLabel("Phone size", LabelTone.NOTICE),
            ImageCardLabel("93% of Real size", LabelTone.NEUTRAL),
        )
        val caption = "The held entry is raised and follows the finger. ".repeat(12).trim()
        showCard(card(name = name, caption = caption, labels = labels))

        val node = onNodeWithTag("ImageCardListModel").fetchSemanticsNode()
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(name) + labels.map { it.text } + caption, texts)
        onNodeWithTag("ImageCardListModel")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        onAllNodesWithText(name).assertCountEquals(1)
        onAllNodesWithText(caption).assertCountEquals(1)
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).assertCountEquals(0)
    }

    @Test
    fun `a click anywhere on the card sends its action`() = runComposeUiTest {
        showCard(card(name = "Tap me", caption = "Caption"))

        val pxPerDp = density.density
        val node = onNodeWithTag("ImageCardListModel")
        val size = node.fetchSemanticsNode().size
        node.performTouchInput { click(Offset(20f * pxPerDp, 20f * pxPerDp)) }
        waitForIdle()
        node.performTouchInput { click(Offset(size.width / 2f, size.height - 8f * pxPerDp)) }
        waitForIdle()

        assertEquals(listOf<SageAction>(OpenCard, OpenCard), sent)
    }
}
