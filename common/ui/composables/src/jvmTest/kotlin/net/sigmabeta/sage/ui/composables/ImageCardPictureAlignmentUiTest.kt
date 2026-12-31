package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.subs.SplitImageFetcher
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class ImageCardPictureAlignmentUiTest {
    private companion object {
        const val CARD_WIDTH_DP = 120f
        const val CONTAINER_TAG = "container"
        val TOP = Color(0xFFFF0000)
    }

    @BeforeTest
    fun installSplitImageLoader() {
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context)
                .components { add(SplitImageFetcher.Factory()) }
                .build()
        }
    }

    @AfterTest
    fun restoreDefaultImageLoader() {
        SingletonImageLoader.reset()
    }

    private fun runCardTest(block: CardScene.() -> Unit) =
        runSageUiTest(create = ::CardScene, block = block)

    private inner class CardScene(compose: ComposeUiTest) : SageUiTest(compose) {
        override val hatchet: Hatchet = BluntHatchet()

        @Composable
        override fun Content() {
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .width(CARD_WIDTH_DP.dp)
                        .background(Color(0xFFFF00FF))
                        .testTag(CONTAINER_TAG),
                ) {
                    val model = ImageCardListModel(
                        dataId = 1L,
                        name = "Tall picture",
                        sourceInfo = SourceInfo(SplitImageFetcher.URL),
                        imagePlaceholder = Icon.Album,
                        aspectRatio = 1f,
                        clickAction = SageAction.Noop,
                    )
                    model.Content(
                        sink = ActionSink { },
                        debug = false,
                        mod = Modifier,
                        pad = PaddingValues(),
                    )
                }
            }
        }

        fun awaitPictureCentre(expected: Color) {
            val pxPerDp = compose.density.density
            val x = (CARD_WIDTH_DP / 2f * pxPerDp).roundToInt()
            val y = (CARD_WIDTH_DP / 2f * pxPerDp).roundToInt()
            compose.waitUntil(timeoutMillis = 5_000) {
                val pixels = compose.onNodeWithTag(CONTAINER_TAG).captureToImage().toPixelMap()
                pixels[x, y] == expected
            }
            val pixels = compose.onNodeWithTag(CONTAINER_TAG).captureToImage().toPixelMap()
            assertEquals(expected, pixels[x, y])
        }
    }

    @Test
    fun `a tall picture in a whole card shows its top`() = runCardTest {
        awaitPictureCentre(TOP)
    }
}
