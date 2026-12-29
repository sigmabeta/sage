package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.Uri
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.images.ImageCollage
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.LocalSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A [CrossfadeImage] labels itself once, whatever its load state draws.
 *
 * The accessibility label sits on the container rather than on the branch that is drawing, so a
 * screen reader — and anything fingerprinting the tree — sees the same node before, during and after
 * a load. Every test asserts that the labelled node *is* the container (the node carrying the
 * modifier handed to [CrossfadeImage]), so moving the label back onto a child fails here even when
 * there is still exactly one label.
 *
 * The image loader is a fake installed through [SingletonImageLoader]: it serves a solid colour for
 * [LOADED_URL] and never completes for [PENDING_URL], so a test can pin down which branch of
 * [CrossfadeImage] drew instead of leaving it to whatever the network does.
 *
 * The scene runs through [runSageUiTest], which keeps Coil's worker-resumed effects on the UI thread.
 */
@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
class CrossfadeImageSemanticsTest {
    private companion object {
        const val LABEL = "Cover art"
        const val CELL_DP = 120
        const val CELL_TAG = "cell"
        const val CONTAINER_TAG = "image"

        const val SCHEME = "sage-uitest"
        const val LOADED_URL = "$SCHEME://image/loaded.png"
        const val PENDING_URL = "$SCHEME://image/pending.png"

        /** Painted under the image, so "nothing was drawn" is a colour a branch cannot produce. */
        val CELL_BACKGROUND = Color(0xFFFF00FF)

        /** What the fake loader delivers; a delivered picture fills the cell with it. */
        const val LOADED_ARGB = 0xFF1E88E5.toInt()
        val LOADED_COLOR = Color(LOADED_ARGB)
    }

    private val pendingFetchStarted = AtomicBoolean(false)

    @BeforeTest
    fun installFakeImageLoader() {
        pendingFetchStarted.set(false)
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context)
                .components { add(TestFetcher.Factory(onPendingFetch = { pendingFetchStarted.set(true) })) }
                .build()
        }
    }

    @AfterTest
    fun restoreDefaultImageLoader() {
        SingletonImageLoader.reset()
    }

    private fun runImageTest(block: ImageScene.() -> Unit) =
        runSageUiTest(create = ::ImageScene, block = block)

    /** The image's cell, hosted in the UI-test harness's scene. */
    @OptIn(ExperimentalTestApi::class)
    private inner class ImageScene(compose: ComposeUiTest) : SageUiTest(compose) {
        override val hatchet: Hatchet = BluntHatchet()

        private var content by mutableStateOf<@Composable () -> Unit>({})

        @Composable
        override fun Content() = content()

        fun render(
            sourceInfo: SourceInfo,
            contentDescription: String? = LABEL,
            placeholderSourceInfo: SourceInfo? = null,
            placeholderIcon: Boolean = true,
            forceGenBitmap: Boolean = false,
            simulateError: Boolean = false,
            renderers: SageRenderers = SageRenderers(),
            onImageLoadedChange: ((Boolean) -> Unit)? = null,
        ) {
            show {
                CompositionLocalProvider(LocalSageRenderers provides renderers) {
                    MaterialTheme {
                        Box(Modifier.size(CELL_DP.dp).background(CELL_BACKGROUND).testTag(CELL_TAG)) {
                            CrossfadeImage(
                                sourceInfo = sourceInfo,
                                imagePlaceholder = Icon.Album,
                                contentDescription = contentDescription,
                                modifier = Modifier.fillMaxSize().testTag(CONTAINER_TAG),
                                placeholderSourceInfo = placeholderSourceInfo,
                                placeholderIcon = placeholderIcon,
                                forceGenBitmap = forceGenBitmap,
                                simulateError = simulateError,
                                onImageLoadedChange = onImageLoadedChange,
                            )
                        }
                    }
                }
            }
        }

        fun show(content: @Composable () -> Unit) {
            this.content = content
            compose.waitForIdle()
        }

        fun waitUntil(timeoutMillis: Long, condition: () -> Boolean) =
            compose.waitUntil(timeoutMillis = timeoutMillis, condition = condition)

        fun waitForIdle() = compose.waitForIdle()

        /** One label, on the container, filling the cell: no branch under it repeats the label. */
        fun assertOneLabelOverTheCell() {
            compose.onNodeWithTag(CONTAINER_TAG, useUnmergedTree = true)
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))

            compose.onAllNodesWithContentDescription(LABEL, useUnmergedTree = true).assertCountEquals(1)
            compose.onAllNodesWithContentDescription(LABEL).assertCountEquals(1)

            val cell = compose.onNodeWithTag(CELL_TAG).fetchSemanticsNode().boundsInRoot
            val label = compose.onNodeWithContentDescription(LABEL).fetchSemanticsNode().boundsInRoot
            assertEquals(cell.width, label.width, 0.5f, "the label is the image's full bounds")
            assertEquals(cell.height, label.height, 0.5f, "the label is the image's full bounds")
        }

        /** Every pixel is still the cell's own background: no branch drew anything. */
        fun assertDrewNothing() {
            val pixels = compose.onNodeWithTag(CELL_TAG).captureToImage().toPixelMap()
            for (x in 0 until pixels.width) {
                for (y in 0 until pixels.height) {
                    assertEquals(CELL_BACKGROUND, pixels[x, y], "nothing is drawn at ($x, $y)")
                }
            }
        }

        /** The centre of the cell is the delivered picture, not the background or a stand-in. */
        fun assertDrewTheDeliveredImage() {
            val pixels = compose.onNodeWithTag(CELL_TAG).captureToImage().toPixelMap()
            assertEquals(
                LOADED_COLOR,
                pixels[pixels.width / 2, pixels.height / 2],
                "the delivered image is drawn",
            )
        }

        fun awaitDeliveredImage() = compose.waitUntil(timeoutMillis = 5_000) {
            compose.onNodeWithTag(CELL_TAG)
                .captureToImage()
                .toPixelMap()
                .run { this[width / 2, height / 2] == LOADED_COLOR }
        }

        /** The app drew its own image, so it labels that rather than the container. */
        fun assertLabelOnlyOnTheAppImage() {
            compose.onNodeWithTag(CONTAINER_TAG, useUnmergedTree = true)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            compose.onAllNodesWithContentDescription(LABEL, useUnmergedTree = true).assertCountEquals(1)
        }

        /**
         * Nothing in the tree carries a description or an image role, in either tree: the decorative
         * image must not put a `LABEL` node on the container *or* on a branch.
         */
        fun assertNoLabelAnywhere() {
            compose.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
                useUnmergedTree = true,
            ).assertCountEquals(0)
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role), useUnmergedTree = true)
                .assertCountEquals(0)
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
                .assertCountEquals(0)
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role))
                .assertCountEquals(0)
        }
    }

    @Test
    fun `an empty source draws the placeholder icon and has one label`() = runImageTest {
        render(SourceInfo(info = null))

        assertOneLabelOverTheCell()
    }

    @Test
    fun `a request that never resolves draws nothing and still has one label`() = runImageTest {
        // The fake loader never completes this request, so the branch that could reach Error is
        // never reachable: the frame stays empty, and the label must be there anyway.
        render(SourceInfo(info = PENDING_URL), placeholderIcon = false)

        waitUntil(timeoutMillis = 5_000) { pendingFetchStarted.get() }
        waitForIdle()

        assertOneLabelOverTheCell()
        assertDrewNothing()
    }

    @Test
    fun `an error image has one label`() = runImageTest {
        render(SourceInfo(info = LOADED_URL), simulateError = true)

        assertOneLabelOverTheCell()
    }

    @Test
    fun `a delivered image has one label`() = runImageTest {
        var loaded = false
        render(SourceInfo(info = LOADED_URL), onImageLoadedChange = { loaded = it })

        waitUntil(timeoutMillis = 5_000) { loaded }
        waitForIdle()

        assertOneLabelOverTheCell()
        assertDrewTheDeliveredImage()
    }

    @Test
    fun `a cached image drawn while the next request runs has one label`() = runImageTest {
        // Phase 0 delivers LOADED_URL, which leaves its bitmap in the loader's memory cache. Phase 1
        // asks for a different, never-resolving source and hands over the cached one, so the cell is
        // painted from the cache while the next request is still unresolved.
        var phase by mutableStateOf(0)
        show {
            CompositionLocalProvider(LocalSageRenderers provides SageRenderers()) {
                MaterialTheme {
                    Box(Modifier.size(CELL_DP.dp).background(CELL_BACKGROUND).testTag(CELL_TAG)) {
                        CrossfadeImage(
                            sourceInfo = SourceInfo(if (phase == 0) LOADED_URL else PENDING_URL),
                            imagePlaceholder = Icon.Album,
                            contentDescription = LABEL,
                            modifier = Modifier.fillMaxSize().testTag(CONTAINER_TAG),
                            placeholderSourceInfo = if (phase == 0) null else SourceInfo(LOADED_URL),
                            placeholderIcon = false,
                            forceGenBitmap = false,
                        )
                    }
                }
            }
        }

        awaitDeliveredImage()

        phase = 1
        waitUntil(timeoutMillis = 5_000) { pendingFetchStarted.get() }
        waitForIdle()

        assertOneLabelOverTheCell()
        assertDrewTheDeliveredImage()
    }

    @Test
    fun `a generated preview image has one label`() = runImageTest {
        // UI tests default LocalForceFakeImages on; this pins the generated-art branch explicitly.
        render(SourceInfo(info = LOADED_URL), forceGenBitmap = true)

        assertOneLabelOverTheCell()
    }

    @Test
    fun `a collage has one label for the group`() = runImageTest {
        render(SourceInfo(ImageCollage(listOf(LOADED_URL, PENDING_URL))))

        assertOneLabelOverTheCell()
    }

    @Test
    fun `an app image renderer keeps drawing and keeps the label`() = runImageTest {
        var received: String? = null
        val renderers = SageRenderers(
            imageContentFor = { source ->
                if (source.info is String) {
                    { _, placeholder, description, modifier ->
                        received = description
                        ErrorImage(placeholder, description, modifier)
                    }
                } else {
                    null
                }
            },
        )

        render(SourceInfo(info = "pdf://document"), renderers = renderers)

        // The app draws its own image, so it labels it as before rather than the container.
        assertEquals(LABEL, received)
        assertLabelOnlyOnTheAppImage()
    }

    @Test
    fun `an image without a description adds no label`() = runImageTest {
        render(SourceInfo(info = LOADED_URL), contentDescription = null, simulateError = true)

        assertNoLabelAnywhere()
    }

    @Test
    fun `a delivered image without a description adds no label`() = runImageTest {
        var loaded = false
        render(
            SourceInfo(info = LOADED_URL),
            contentDescription = null,
            placeholderIcon = false,
            onImageLoadedChange = { loaded = it },
        )

        waitUntil(timeoutMillis = 5_000) { loaded }
        waitForIdle()

        assertDrewTheDeliveredImage()
        assertNoLabelAnywhere()
    }

    @Test
    fun `a collage without a description adds no label`() = runImageTest {
        render(
            SourceInfo(ImageCollage(listOf(LOADED_URL, PENDING_URL))),
            contentDescription = null,
            placeholderIcon = false,
        )

        assertNoLabelAnywhere()
    }

    /**
     * Serves [LOADED_COLOR] as an already-decoded [ColorImage] for [LOADED_URL], and never completes
     * for [PENDING_URL]. No network, no decoding, and no stand-in for [CrossfadeImage]'s own
     * dispatch: the request runs through Coil's normal pipeline to `State.Success`.
     */
    private class TestFetcher(
        private val pending: Boolean,
        private val onPendingFetch: () -> Unit,
    ) : Fetcher {
        override suspend fun fetch(): FetchResult {
            if (pending) {
                onPendingFetch()
                awaitCancellation()
            }
            return ImageFetchResult(
                image = ColorImage(
                    color = LOADED_ARGB,
                    width = 8,
                    height = 8,
                    size = 8L * 8L * 4L,
                    shareable = true,
                ),
                isSampled = false,
                dataSource = DataSource.MEMORY,
            )
        }

        class Factory(private val onPendingFetch: () -> Unit) : Fetcher.Factory<Uri> {
            override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
                if (data.scheme == SCHEME) {
                    TestFetcher(pending = data.path.orEmpty().endsWith("pending.png"), onPendingFetch)
                } else {
                    null
                }
        }
    }
}
