package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ColorImage
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.LabelTone
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.subs.LocalForceFakeImages
import net.sigmabeta.sage.webshell.FullscreenSession
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the stage has in a window of [WIDTH] by [HEIGHT]: the top bar takes 64, the controls 144. */
internal const val STAGE_HEIGHT = 392

/** An image of this size in dp fits the stage at a scale of exactly one, 8 from each edge. */
internal const val FIT_WIDTH = 384
internal const val FIT_HEIGHT = 376

internal val FIRST_AREA = area(20, 20, 60, 40)
internal val SECOND_AREA = area(300, 200, 340, 220)

internal fun area(left: Int, top: Int, right: Int, bottom: Int) = DpRect(left.dp, top.dp, right.dp, bottom.dp)

/** One version, whose image is served as "[name]". */
internal fun compared(name: String, width: Int = FIT_WIDTH, height: Int = FIT_HEIGHT) = ComparedImage(
    source = SourceInfo("$SCHEME://image/$name"),
    widthDp = width.toFloat(),
    heightDp = height.toFloat(),
    description = "Image $name",
)

/** A comparison whose images are "[name]-old", red, and "[name]-new", green. */
internal fun comparison(
    name: String,
    before: ComparedImage? = compared("$name-old"),
    after: ComparedImage? = compared("$name-new"),
    areas: List<DpRect> = listOf(FIRST_AREA, SECOND_AREA),
    colorScheme: ColorScheme = lightColorScheme(),
) = ImageComparison(
    key = name,
    before = before,
    after = after,
    changedAreas = areas.toImmutableList(),
    description = "Both of $name",
    announcement = "Now $name",
    colorScheme = colorScheme,
)

internal val THREE_COMPARISONS = listOf(comparison("a"), comparison("b"), comparison("c"))

/** An [ImageCompare] on a display of [WIDTH] by [HEIGHT], as an app shows it. */
@OptIn(ExperimentalTestApi::class)
internal class CompareScene(val ui: ComposeUiTest) : SageUiTest(ui) {
    override val hatchet: Hatchet = BluntHatchet()

    val images = TestImages().apply {
        for (name in listOf("a", "b", "c", "d", "e")) {
            serve("$name-old", solid(RED))
            serve("$name-new", solid(GREEN))
        }
        serve("blue", solid(BLUE))
    }
    val host = TestFullscreenHost()
    val keyboard = CompareKeyboard(this)
    val actions = mutableListOf<SageAction>()
    lateinit var state: ImageCompareState

    var items by mutableStateOf(emptyList<ImageComparison>())
    var pickers: ImmutableList<ComparePicker> by mutableStateOf(persistentListOf())
    var customLabels: ImmutableList<ImageCardLabel>? = null
    var keyActions: ImmutableMap<Key, SageAction> = persistentMapOf()
    var windowSize by mutableStateOf(IntSize(WIDTH, HEIGHT))
    var fontScale by mutableStateOf(1f)
    var density by mutableStateOf(1f)
    var isWindowFocused by mutableStateOf(true)

    /** Whether pictures are generated, as in a preview. */
    var areFake = false
    var topBarActions: @Composable () -> Unit = {}

    /** Whether the system takes the next gesture away: its release comes consumed, as from a browser. */
    var takesGestureAway = false

    /** Whether each pointer event was consumed in the end, which keeps a browser from acting on it too. */
    val consumed = mutableListOf<Pair<PointerEventType, Boolean>>()

    private var isShown by mutableStateOf(false)
    private var start: Any = START
    private var initialShow = CompareShow.AFTER
    private var animationScale = 1f

    private var registry = SaveableStateRegistry(null) { true }

    private val window = object : WindowInfo {
        override val isWindowFocused get() = this@CompareScene.isWindowFocused
        override val containerSize get() = windowSize
    }

    private fun solid(color: Color) = ColorImage(color.toArgb(), FIT_WIDTH, FIT_HEIGHT, size = 4L, shareable = true)

    @Composable
    override fun Content() {
        if (!isShown) return
        CompositionLocalProvider(
            LocalSaveableStateRegistry provides registry,
            LocalDensity provides Density(density, fontScale),
            LocalWindowInfo provides window,
            LocalAnimationScale provides animationScale,
            LocalForceFakeImages provides areFake,
            LocalKeyRepeats provides keyboard.repeats,
        ) {
            MaterialTheme {
                val width = with(LocalDensity.current) { windowSize.width.toDp() }
                val height = with(LocalDensity.current) { windowSize.height.toDp() }
                Box(Modifier.requiredSize(width, height).aroundGestures()) { Comparison() }
            }
        }
    }

    private fun Modifier.aroundGestures() = pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (takesGestureAway && event.type == PointerEventType.Release) event.changes.forEach { it.consume() }
                val last = awaitPointerEvent(PointerEventPass.Final)
                consumed += last.type to last.changes.all { it.isConsumed }
            }
        }
    }

    @Composable
    private fun Comparison() {
        state = rememberImageCompareState(initialKey = start, initialShow = initialShow)
        ImageCompare(
            state = state,
            items = items,
            title = "Title ${state.currentKey}",
            text = TEXT,
            labels = customLabels
                ?: persistentListOf(ImageCardLabel("Label ${state.currentKey}", LabelTone.NEUTRAL)),
            pickers = pickers,
            actionSink = actions::add,
            fullscreen = remember { Fullscreen(FullscreenSession(host)) },
            keyActions = keyActions,
            topBarActions = { topBarActions() },
        )
    }

    /** Shows [shown], opening at [start], and waits for everything that can load. */
    fun open(
        shown: List<ImageComparison> = THREE_COMPARISONS,
        start: Any = START,
        show: CompareShow = CompareShow.AFTER,
        animationScale: Float = 1f,
    ) {
        items = shown
        this.start = start
        initialShow = show
        this.animationScale = animationScale
        isShown = true
        settle()
    }

    fun close() {
        isShown = false
        ui.waitForIdle()
    }

    /** Saves the state and builds everything anew from it. */
    fun saveAndRestore() {
        val saved = ui.runOnIdle { registry.performSave() }
        val old = state
        isShown = false
        settle()
        registry = SaveableStateRegistry(saved) { true }
        isShown = true
        settle()
        assertTrue(old !== state, "the state must be a new one")
    }

    /** Lets every load and animation finish. */
    fun settle() {
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(1_000)
        ui.waitForIdle()
    }

    fun awaitShown() = ui.waitUntil(timeoutMillis = 5_000) { state.isImageShown }

    val stage get() = ui.onNodeWithTag(IMAGE_COMPARE_STAGE_TAG)

    fun touch(block: TouchInjectionScope.() -> Unit) {
        stage.performTouchInput(block)
        settle()
    }

    fun tap(at: Offset = Offset(WIDTH / 2f, STAGE_HEIGHT / 2f)) = touch { click(at) }

    /** Drags by [delta] in ten steps and holds still before letting go, so that nothing is flung. */
    fun dragSlowly(delta: Offset, start: Offset = Offset(WIDTH / 2f, STAGE_HEIGHT / 2f)) = touch {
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

    val scale: Float get() = ui.runOnIdle { state.currentView().scaleOf(state.currentZoom()) }

    val offset: Offset get() = ui.runOnIdle { state.offsetOf(checkNotNull(state.currentItem)) }

    private fun ImageCompareState.currentView() = viewOf(checkNotNull(currentItem))

    private fun ImageCompareState.currentZoom() = zoomOf(checkNotNull(currentItem))

    fun pixels(): PixelMap = capture().toPixelMap()

    fun capture(): ImageBitmap = stage.captureToImage()

    fun awaitColor(expected: Color, x: Int = WIDTH / 2, y: Int = STAGE_HEIGHT / 2) =
        ui.waitUntil(timeoutMillis = 5_000) { pixels()[x, y] == expected }

    /** What a screen reader was last told; null for nothing yet. */
    val news: String?
        get() = ui.onNodeWithTag(IMAGE_COMPARE_NEWS_TAG).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.ContentDescription)?.single()

    fun assertCurrent(name: String) = assertEquals(name, state.currentKey)

    fun assertAt(scale: Float, offset: Offset, tolerance: Float = 0.1f) {
        assertEquals(scale, this.scale, absoluteTolerance = 0.001f)
        val actual = this.offset
        assertTrue((offset - actual).getDistance() < tolerance, "expected $offset, was $actual")
    }

    inline fun <reified T : SageAction> sent(): List<T> = actions.filterIsInstance<T>()

    companion object {
        const val START = "b"
        const val DRAG_STEPS = 10

        val TEXT = ImageCompareText(
            back = "Back",
            previous = "Previous",
            next = "Next",
            before = "Before",
            after = "After",
            both = "Both",
            highlight = "Highlight",
            zoomToChange = "Zoom",
            showBefore = "Show Before",
            showAfter = "Show After",
            failed = "Kaputt",
            retry = "Nochmal",
        )
    }
}

internal fun runCompareTest(block: CompareScene.() -> Unit) = runImageTest(::CompareScene, CompareScene::images, block)

/** Where the only node with [tag] is on the stage. */
@OptIn(ExperimentalTestApi::class)
internal fun CompareScene.placeOf(tag: String): Rect =
    ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.translate(-stage.fetchSemanticsNode().boundsInRoot.topLeft)

@OptIn(ExperimentalTestApi::class)
internal fun CompareScene.showsText(text: String): Boolean =
    ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
