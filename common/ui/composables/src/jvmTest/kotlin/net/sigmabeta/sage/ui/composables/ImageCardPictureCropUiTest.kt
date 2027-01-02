package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ImageCrop
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import net.sigmabeta.sage.ui.Icon
import okio.Buffer
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class ImageCardPictureCropUiTest {
    private companion object {
        const val CARD_WIDTH_DP = 120f
        const val CONTAINER_TAG = "container"
        val RED = Color(0xFFFF0000)
        val GREEN = Color(0xFF00FF00)
        val BLUE = Color(0xFF0000FF)
        val YELLOW = Color(0xFFFFFF00)
        val BACKGROUND = Color(0xFFFF00FF)
    }

    /** A 32 x 32 square picture with four solid quadrants: red, green, blue and yellow. */
    private object QuadrantImageFetcher {
        const val SCHEME = "sage-uitest-quadrants"
        const val URL = "$SCHEME://picture.png"

        private val PNG = (
            "89504e470d0a1a0a0000000d4948445200000020000000200802000000fc18eda30000003149444154789cedcdc10900" +
                "30000231f75fdace603fa510b8a7923499dad61701000000e009b03eda4c01000000e00be0007179fb3d1bf711340000" +
                "000049454e44ae426082"
            )
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        class Factory : Fetcher.Factory<Uri> {
            override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
                if (data.scheme == SCHEME) {
                    object : Fetcher {
                        override suspend fun fetch(): FetchResult = SourceFetchResult(
                            source = ImageSource(
                                source = Buffer().apply { write(PNG) },
                                fileSystem = options.fileSystem,
                            ),
                            mimeType = "image/png",
                            dataSource = DataSource.DISK,
                        )
                    }
                } else {
                    null
                }
        }
    }

    @BeforeTest
    fun installQuadrantImageLoader() {
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context)
                .components { add(QuadrantImageFetcher.Factory()) }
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
        private var cropState by mutableStateOf<ImageCrop?>(null)
        private var rendered by mutableStateOf(false)

        @Composable
        override fun Content() {
            if (!rendered) return
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .width(CARD_WIDTH_DP.dp)
                        .background(BACKGROUND)
                        .testTag(CONTAINER_TAG),
                ) {
                    val model = ImageCardListModel(
                        dataId = 1L,
                        name = "Quadrants",
                        sourceInfo = SourceInfo(QuadrantImageFetcher.URL),
                        imagePlaceholder = Icon.Album,
                        aspectRatio = 1f,
                        clickAction = SageAction.Noop,
                        pictureCrop = cropState,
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

        fun render(crop: ImageCrop?) {
            cropState = crop
            rendered = true
            compose.waitForIdle()
        }

        fun setCrop(crop: ImageCrop?) {
            cropState = crop
            compose.waitForIdle()
        }

        private fun pixels(): PixelMap =
            compose.onNodeWithTag(CONTAINER_TAG).captureToImage().toPixelMap()

        fun pixelAt(xDp: Float, yDp: Float, map: PixelMap = pixels()): Color {
            val density = compose.density.density
            return map[(xDp * density).roundToInt(), (yDp * density).roundToInt()]
        }

        fun awaitPixel(xDp: Float, yDp: Float, expected: Color) {
            compose.waitUntil(timeoutMillis = 5_000) {
                pixelAt(xDp, yDp) == expected
            }
            assertEquals(expected, pixelAt(xDp, yDp))
        }

        fun assertPixels(vararg expectations: Pair<Pair<Float, Float>, Color>) {
            val map = pixels()
            expectations.forEach { (point, expected) ->
                assertEquals(expected, pixelAt(point.first, point.second, map), "at $point")
            }
        }

        fun assertEveryInteriorPixel(predicate: (Color) -> Boolean) {
            val map = pixels()
            val density = compose.density.density
            for (x in 8..112 step 8) {
                for (y in 8..112 step 8) {
                    val color = map[(x * density).roundToInt(), (y * density).roundToInt()]
                    assertTrue(predicate(color), "unexpected $color at $x,$y")
                }
            }
        }
    }

    @Test
    fun `a crop in the middle shows only that part`() = runCardTest {
        render(ImageCrop(left = 0.25f, top = 0.25f, width = 0.4f, height = 0.4f))
        awaitPixel(65f, 65f, RED)

        assertPixels(
            (30f to 30f) to RED,
            (85f to 30f) to GREEN,
            (30f to 85f) to BLUE,
            (85f to 85f) to YELLOW,
            (65f to 65f) to RED,
        )
    }

    @Test
    fun `a crop at the right and bottom edges shows that corner`() = runCardTest {
        render(ImageCrop(left = 0.5f, top = 0.5f, width = 0.5f, height = 0.5f))
        awaitPixel(20f, 20f, YELLOW)

        assertPixels(
            (20f to 20f) to YELLOW,
            (100f to 20f) to YELLOW,
            (20f to 100f) to YELLOW,
            (100f to 100f) to YELLOW,
            (60f to 60f) to YELLOW,
        )
    }

    @Test
    fun `a crop whose proportions differ from the frame fills it`() = runCardTest {
        render(ImageCrop(left = 0.1f, top = 0.5f, width = 0.5f, height = 0.25f))
        awaitPixel(20f, 20f, BLUE)

        assertEveryInteriorPixel { it == BLUE }
    }

    @Test
    fun `no crop shows the whole picture`() = runCardTest {
        render(null)
        awaitPixel(30f, 30f, RED)

        assertPixels(
            (30f to 30f) to RED,
            (90f to 30f) to GREEN,
            (30f to 90f) to BLUE,
            (90f to 90f) to YELLOW,
        )
    }

    @Test
    fun `changing the crop of the same source redraws it`() = runCardTest {
        val topLeft = ImageCrop(left = 0f, top = 0f, width = 0.5f, height = 0.5f)
        val bottomRight = ImageCrop(left = 0.5f, top = 0.5f, width = 0.5f, height = 0.5f)
        render(topLeft)
        awaitPixel(30f, 30f, RED)
        assertNotEquals(YELLOW, pixelAt(30f, 30f))

        setCrop(bottomRight)
        awaitPixel(30f, 30f, YELLOW)
        assertPixels(
            (30f to 30f) to YELLOW,
            (90f to 90f) to YELLOW,
            (20f to 20f) to YELLOW,
        )
    }
}
