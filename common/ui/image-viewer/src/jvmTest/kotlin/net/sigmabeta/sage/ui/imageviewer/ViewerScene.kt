package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import coil3.Image
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.webshell.FullscreenHost
import net.sigmabeta.sage.webshell.FullscreenSession
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals

/** The display every spec runs on, in dp and, at density 1, in pixels. */
internal const val WIDTH = 400
internal const val HEIGHT = 600

internal const val SCHEME = "sage-uitest"

internal val RED = Color(0xFFE53935)
internal val GREEN = Color(0xFF43A047)
internal val BLUE = Color(0xFF1E88E5)

/** An item whose image is one [color]; its key is its name. */
internal fun item(
    name: String,
    width: Int = WIDTH,
    height: Int = HEIGHT,
    startScale: Float = 1f,
    note: String = "",
) = ImageViewerItem(
    key = name,
    source = SourceInfo("$SCHEME://image/$name"),
    widthDp = width.toFloat(),
    heightDp = height.toFloat(),
    startScale = startScale,
    description = "Image $name",
    colorScheme = lightColorScheme(),
    stateDescription = "Caption $name",
    note = note,
)

internal val THREE = listOf(item("a"), item("b"), item("c"))

/** Serves the images by name, records every request, and fails or holds the ones a spec says. */
internal class TestImages {
    val requests = CopyOnWriteArrayList<String>()
    val failing = CopyOnWriteArrayList<String>()
    val pending = CopyOnWriteArrayList<String>()

    private val images = mutableMapOf<String, Image>(
        "a" to solid(RED),
        "b" to solid(GREEN),
        "c" to solid(BLUE),
        "d" to solid(RED),
        "e" to solid(RED),
    )

    fun serve(name: String, image: Image) {
        images[name] = image
    }

    private fun solid(color: Color) = ColorImage(color.toArgb(), WIDTH, HEIGHT, size = 4L, shareable = true)

    private inner class TestFetcher(private val name: String) : Fetcher {
        override suspend fun fetch(): FetchResult {
            requests += name
            if (name in pending) awaitCancellation()
            check(name !in failing) { "$name is failing" }
            return ImageFetchResult(images.getValue(name), isSampled = false, dataSource = DataSource.MEMORY)
        }
    }

    fun factory() = object : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == SCHEME) TestFetcher(data.path.orEmpty().removePrefix("/")) else null
    }
}

/** A browser that grants every request at once, unless told not to. */
internal class TestFullscreenHost : FullscreenHost {
    override val isSupported = true
    override var allowsRequest = true
    override var isPageVisible = true
    val calls = mutableListOf<String>()
    private var onChange: (Boolean) -> Unit = {}

    override fun request(onRefused: () -> Unit) {
        calls += "request"
        onChange(true)
    }

    override fun exit() {
        calls += "exit"
        onChange(false)
    }

    override fun onChange(listener: (isFullscreen: Boolean) -> Unit) {
        onChange = listener
    }

    fun leave() = onChange(false)
}

/** An [ImageViewer] on a display of [WIDTH] by [HEIGHT], as an app shows it. */
@OptIn(ExperimentalTestApi::class)
internal class ViewerScene(val ui: ComposeUiTest) : SageUiTest(ui) {
    override val hatchet: Hatchet = BluntHatchet()

    val images = TestImages()
    val host = TestFullscreenHost()
    val actions = mutableListOf<SageAction>()
    lateinit var state: ImageViewerState

    var items by mutableStateOf(emptyList<ImageViewerItem>())
    private var isShown by mutableStateOf(false)
    private var barsVisible = false
    private var animationScale = 1f
    private var panel: (ImageViewerState) -> ImageViewerPanel? = { panelFor(it) }

    /** The window's size; the display around the viewer keeps its own. */
    var windowSize by mutableStateOf(IntSize(WIDTH, HEIGHT))

    var density by mutableStateOf(1f)

    /** Whether the viewer is composed, while its state is kept. */
    var isViewerShown by mutableStateOf(true)

    /** Leaves the viewer for a screen below it on the first Back, as an app does. */
    var leavesOnBack = false

    /** The keys that went down and that neither the viewer nor the screen below took. */
    val keysPassedOn = mutableListOf<Key>()

    var topBarActions: @Composable () -> Unit = {}

    private val window = object : WindowInfo {
        override val isWindowFocused = true
        override val containerSize get() = windowSize
    }

    private fun onAction(action: SageAction) {
        actions += action
        if (leavesOnBack && action is SageAction.DeviceBack) isViewerShown = false
    }

    private fun onKeyPassedOn(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown) keysPassedOn += event.key
        return false
    }

    @Composable
    private fun ScreenBelow() {
        val focus = remember { FocusRequester() }
        Box(Modifier.fillMaxSize().focusRequester(focus).focusable())
        LaunchedEffect(Unit) { focus.requestFocus() }
    }

    @Composable
    override fun Content() {
        if (!isShown) return
        val fullscreen = remember { Fullscreen(FullscreenSession(host)) }
        state = rememberImageViewerState(initialKey = START, initialBarsVisible = barsVisible)
        CompositionLocalProvider(
            LocalDensity provides Density(density),
            LocalWindowInfo provides window,
            LocalAnimationScale provides animationScale,
        ) {
            MaterialTheme {
                Box(Modifier.requiredSize(WIDTH.dp, HEIGHT.dp).onKeyEvent(::onKeyPassedOn)) {
                    if (isViewerShown) Viewer(fullscreen) else ScreenBelow()
                }
            }
        }
    }

    @Composable
    private fun Viewer(fullscreen: Fullscreen) = ImageViewer(
        state = state,
        items = items,
        title = "Title ${state.currentKey}",
        text = TEXT,
        panel = panel(state),
        actionSink = ::onAction,
        fullscreen = fullscreen,
        topBarActions = { topBarActions() },
    )

    private fun panelFor(state: ImageViewerState) = ImageViewerPanel(
        heading = "Heading",
        text = "Text ${state.currentKey}",
        scaleButton = when {
            state.startsAtRealSize -> null
            state.isRealSize -> "Fit"
            else -> "Real size"
        },
    )

    /** Shows [shown], opening at the item named "b", and waits for its image unless it can't come. */
    fun open(shown: List<ImageViewerItem> = THREE, barsVisible: Boolean = false, animationScale: Float = 1f) {
        items = shown
        this.barsVisible = barsVisible
        this.animationScale = animationScale
        isShown = true
        settle()
    }

    fun close() {
        isShown = false
        ui.waitForIdle()
    }

    /** Lets every load and animation finish. */
    fun settle() {
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(1_000)
        ui.waitForIdle()
    }

    val stage get() = ui.onNodeWithTag(IMAGE_VIEWER_STAGE_TAG)

    fun touch(block: TouchInjectionScope.() -> Unit) {
        stage.performTouchInput(block)
        settle()
    }

    /** Drags by [delta] in ten steps and holds still before letting go, so that nothing is flung. */
    fun dragSlowly(delta: Offset, start: Offset = Offset(WIDTH / 2f, HEIGHT / 2f)) = touch {
        down(start)
        // Past the touch slop first: a drag moves the image from there on.
        moveBy(delta / delta.getDistance() * viewConfiguration.touchSlop)
        repeat(DRAG_STEPS) { moveBy(delta / DRAG_STEPS.toFloat(), delayMillis = 50) }
        repeat(DRAG_STEPS) { moveBy(Offset.Zero, delayMillis = 50) }
        up()
    }

    fun press(key: Key) {
        stage.performKeyInput { pressKey(key) }
        settle()
    }

    val offset: Offset get() = ui.runOnIdle { state.offsetOf(checkNotNull(state.currentItem)) }

    fun colorAt(x: Int, y: Int): Color = stage.captureToImage().toPixelMap()[x, y]

    fun awaitColor(expected: Color, x: Int = WIDTH / 2, y: Int = HEIGHT / 2) {
        ui.waitUntil(timeoutMillis = 5_000) { colorAt(x, y) == expected }
    }

    fun assertCurrent(name: String) = assertEquals(name, state.currentKey)

    inline fun <reified T : SageAction> sent(): List<T> = actions.filterIsInstance<T>()

    companion object {
        const val START = "b"
        const val DRAG_STEPS = 10

        val TEXT = ImageViewerText(
            back = "Back",
            previous = "Previous",
            next = "Next",
            showControls = "Show",
            hideControls = "Hide",
            failed = "Kaputt",
            retry = "Nochmal",
        )
    }
}

/** Runs [block] on a scene whose images come from its own loader. */
internal fun runViewerTest(block: ViewerScene.() -> Unit) = runImageTest(::ViewerScene, ViewerScene::images, block)

/** Runs [block] on the scene that [create] makes, with the image loader serving its [images]. */
@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
internal fun <S : SageUiTest> runImageTest(
    create: (ComposeUiTest) -> S,
    images: (S) -> TestImages,
    block: S.() -> Unit,
) {
    try {
        runSageUiTest(
            create = { ui ->
                create(ui).also { scene ->
                    SingletonImageLoader.setUnsafe { context ->
                        ImageLoader.Builder(context).components { add(images(scene).factory()) }.build()
                    }
                }
            },
            block = block,
        )
    } finally {
        SingletonImageLoader.reset()
    }
}
