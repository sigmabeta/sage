package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import net.sigmabeta.sage.ui.Icon
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class CrossfadeImageAlignmentTest {
    private companion object {
        const val CELL_TAG = "cell"
        val TOP = Color(0xFFFF0000)
        val BOTTOM = Color(0xFF0000FF)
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

    private fun runImageTest(block: ImageScene.() -> Unit) =
        runSageUiTest(create = ::ImageScene, block = block)

    private inner class ImageScene(compose: ComposeUiTest) : SageUiTest(compose) {
        override val hatchet: Hatchet = BluntHatchet()

        private var content by mutableStateOf<@Composable () -> Unit>({})

        @Composable
        override fun Content() = content()

        fun render(alignment: Alignment? = null) {
            content = {
                MaterialTheme {
                    Box(Modifier.size(120.dp).testTag(CELL_TAG)) {
                        CrossfadeImage(
                            sourceInfo = SourceInfo(SplitImageFetcher.URL),
                            imagePlaceholder = Icon.Album,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            forceGenBitmap = false,
                            alignment = alignment ?: Alignment.Center,
                        )
                    }
                }
            }
            compose.waitForIdle()
        }

        fun awaitCenter(expected: Color) {
            compose.waitUntil(timeoutMillis = 5_000) {
                centerPixel() == expected
            }
            assertEquals(expected, centerPixel())
        }

        private fun centerPixel(): Color {
            val pixels = compose.onNodeWithTag(CELL_TAG).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
    }

    @Test
    fun `an existing caller keeps the centre alignment`() = runImageTest {
        render()
        awaitCenter(BOTTOM)
    }

    @Test
    fun `a caller can show the top of a tall picture`() = runImageTest {
        render(Alignment.TopCenter)
        awaitCenter(TOP)
    }
}
