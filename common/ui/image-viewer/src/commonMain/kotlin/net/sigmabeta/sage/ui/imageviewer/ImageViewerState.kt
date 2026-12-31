package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Which image an [ImageViewer] shows, how, and whether its bars are shown. Create it with
 * [rememberImageViewerState]; it survives what `rememberSaveable` does.
 */
@Stable
class ImageViewerState internal constructor(
    initialKey: Any,
    initialBarsVisible: Boolean,
    initialPrefersRealSize: Boolean = false,
) {
    /** The key of the image shown. While the viewer moves to another, it is already that one's. */
    var currentKey: Any by mutableStateOf(initialKey)
        private set

    /** Whether the top bar and the panel are shown over the image. */
    var barsVisible: Boolean by mutableStateOf(initialBarsVisible)
        private set

    /** The reader's choice of Real size. It holds from image to image. */
    internal var prefersRealSize: Boolean by mutableStateOf(initialPrefersRealSize)
        private set

    /** What there is to show, and on what; null until the viewer is composed. */
    internal var frame: ViewerFrame? by mutableStateOf(null, neverEqualPolicy())

    internal var driver: ViewerDriver? = null

    /** How far the current image is from its place, in pixels, while it is dragged or settles. */
    internal var moved: Float by mutableFloatStateOf(0f)
        private set

    /** The current image's scale while it changes. */
    private var changingScale: Float? by mutableStateOf(null)

    /** Where each image was left, and how it was drawn then. One without a position is where it opens. */
    private val positions = mutableStateMapOf<Any, Position>()

    private var motion: Job? = null

    /** Where [currentKey] was last seen, for when its image leaves the list. */
    private var lastIndex = 0

    internal val currentIndex: Int
        get() {
            val items = frame?.items.orEmpty()
            val index = items.indexOfFirst { it.key == currentKey }
            return if (index >= 0) index else lastIndex.coerceAtMost(items.lastIndex)
        }

    internal val currentItem: ImageViewerItem? get() = frame?.items?.getOrNull(currentIndex)

    /** Whether there is an image before the current one. */
    val canGoBack: Boolean get() = currentIndex > 0

    /** Whether there is an image after the current one. */
    val canGoForward: Boolean get() = currentIndex in 0 until (frame?.items?.lastIndex ?: 0)

    /** The current image's scale, or the one it is changing to; 1 is Real size. */
    val scale: Float get() = currentItem?.let(::scaleOf) ?: 1f

    /** Whether the current image is at Real size, give or take half a percent. */
    val isRealSize: Boolean get() = isRealSize(scale)

    /** Whether the current image opens at Real size, so there is nothing to switch. */
    val startsAtRealSize: Boolean get() = currentItem?.let { isRealSize(it.startScale) } ?: true

    /** Moves to the previous image, if there is one. */
    fun goBack() = go(-1)

    /** Moves to the next image, if there is one. */
    fun goForward() = go(1)

    /** Shows the bars, or hides them. */
    fun toggleBars() {
        barsVisible = !barsVisible
        driver?.report(ImageViewerAction.BarsToggled(barsVisible))
    }

    /** Switches every image between its start scale and Real size, around the middle of the display. */
    fun toggleRealSize() {
        stopMotion()
        val item = currentItem
        val from = item?.let { Position(placeOf(it), offsetOf(it)) }
        val fromScale = scale
        prefersRealSize = !prefersRealSize
        if (item != null && from != null) changeScale(item, from, fromScale, scale) else moved = 0f
        driver?.report(ImageViewerAction.RealSizeToggled(prefersRealSize))
    }

    internal fun scaleOf(item: ImageViewerItem): Float = if (prefersRealSize) 1f else item.startScale

    /** How [item] is drawn now. */
    internal fun placeOf(item: ImageViewerItem): ImagePlace {
        val scale = changingScale.takeIf { item.key == currentItem?.key } ?: scaleOf(item)
        return placeOf(item, scale)
    }

    private fun placeOf(item: ImageViewerItem, scale: Float): ImagePlace {
        val density = frame?.density ?: 1f
        // Whole pixels, so that an image at Real size is drawn pixel for pixel.
        val image = Size(
            width = (item.widthDp * density * scale).roundToInt().toFloat(),
            height = (item.heightDp * density * scale).roundToInt().toFloat(),
        )
        return ImagePlace(image, frame?.display ?: Size.Zero)
    }

    /** Where [item]'s top left corner is from the display's, leaving out [moved]. */
    internal fun offsetOf(item: ImageViewerItem): Offset {
        val place = placeOf(item)
        val position = positions[item.key] ?: return place.opening
        return if (position.place == place) position.offset else position.place.resizeTo(place, position.offset)
    }

    /** Moves the current image by [delta], as far as its bounds allow, and returns how far it went. */
    internal fun panBy(delta: Offset): Offset {
        val item = currentItem ?: return Offset.Zero
        val place = placeOf(item)
        val from = offsetOf(item)
        val to = place.clamp(from + delta)
        positions[item.key] = Position(place, to)
        return to - from
    }

    /** Sets [currentKey] to the image now shown, if the list no longer has the one it named. */
    internal fun followList() {
        val item = currentItem ?: return
        lastIndex = currentIndex
        if (item.key != currentKey) {
            stopMotion()
            moved = 0f
            show(item)
        }
    }

    private fun go(step: Int) {
        val target = frame?.items?.getOrNull(currentIndex + step)?.takeIf { currentIndex >= 0 } ?: return
        stopMotion()
        val width = frame?.display?.width ?: 0f
        lastIndex = currentIndex + step
        // The target takes over from where it is on the display now.
        moved = (moved + step * width).coerceIn(-width, width)
        positions.remove(target.key)
        show(target)
        settle()
    }

    private fun show(item: ImageViewerItem) {
        currentKey = item.key
        driver?.report(ImageViewerAction.CurrentChanged(item.key))
    }

    /** Brings the current image to its place. */
    private fun settle() = move {
        val millis = driver?.motionMillis?.invoke() ?: 0
        if (millis > 0) {
            animate(moved, 0f, animationSpec = tween(millis, easing = FastOutSlowInEasing)) { x, _ -> moved = x }
        }
        moved = 0f
        // An image that has gone opens anew the next time.
        positions.keys.retainAll(setOf(currentKey))
    }

    /** Changes the scale and, if that cut a move short, brings the image to its place meanwhile. */
    private fun changeScale(item: ImageViewerItem, from: Position, fromScale: Float, toScale: Float) {
        fun drawAt(scale: Float) {
            val place = placeOf(item, scale)
            positions[item.key] = Position(place, from.place.zoomAroundCentre(from.offset, to = place))
        }
        val millis = driver?.motionMillis?.invoke() ?: 0
        if (millis > 0) {
            changingScale = fromScale
            val movedFrom = moved
            move(onStopped = {
                changingScale = null
                drawAt(toScale)
            }) {
                animate(0f, 1f, animationSpec = tween(millis, easing = FastOutSlowInEasing)) { done, _ ->
                    val scale = fromScale + (toScale - fromScale) * done
                    changingScale = scale
                    drawAt(scale)
                    moved = movedFrom * (1f - done)
                }
            }
        } else {
            drawAt(toScale)
            moved = 0f
        }
    }

    private var onMotionStopped: () -> Unit = {}

    /** Runs [block] as the viewer's only motion. [onStopped] runs once, when it ends or is cut short. */
    private fun move(onStopped: () -> Unit = {}, block: suspend () -> Unit) {
        // A key can have started one while a finger was down.
        stopMotion()
        val scope = driver?.scope
        onMotionStopped = onStopped
        if (scope == null) {
            moved = 0f
            endMotion()
        } else {
            val job = scope.launch {
                block()
                endMotion()
            }
            // It may have run to its end already.
            if (job.isActive) motion = job
        }
    }

    private fun endMotion() {
        motion = null
        onMotionStopped.also { onMotionStopped = {} }()
    }

    /** Stops whatever moves, where it is; a change of scale is completed. Returns whether anything moved. */
    private fun stopMotion(): Boolean {
        val running = motion ?: return false
        running.cancel()
        endMotion()
        return true
    }

    /** The viewer left the composition, where nothing can move any more: everything is in its place at once. */
    internal fun finishMotion() {
        stopMotion()
        moved = 0f
    }

    /** A finger went down: it catches the image if that was moving, and returns whether it was. */
    internal fun press(): Boolean = stopMotion()

    /** The finger that caught the image lifted without dragging. */
    internal fun releaseCaught() {
        if (moved != 0f) settle()
    }

    /** A drag has passed the touch slop, having gone by [dragged]. */
    internal fun startDrag(dragged: Offset): ViewerDrag {
        val item = currentItem
        val width = frame?.display?.width ?: 0f
        return when {
            item == null -> ViewerDrag(DragMeaning.PAN)

            // Caught between two images: the drag goes on moving them.
            moved != 0f -> ViewerDrag(DragMeaning.MOVE, -width..width)

            else -> {
                val place = placeOf(item)
                ViewerDrag(dragMeaning(place, offsetOf(item), dragged), moveRange(place, dragged.x))
            }
        }
    }

    internal fun dragBy(drag: ViewerDrag, delta: Offset) {
        when (drag.meaning) {
            DragMeaning.MOVE -> moved = (moved + delta.x).coerceIn(drag.range)
            DragMeaning.PAN -> panBy(delta)
        }
    }

    /** The drag was released with the finger moving at [velocity] pixels per second. */
    internal fun endDrag(drag: ViewerDrag, velocity: Offset) {
        when (drag.meaning) {
            // The image can be on its way since the drag began, moved by a key. That comes first.
            DragMeaning.PAN -> if (moved == 0f) fling(velocity) else settle()

            DragMeaning.MOVE -> {
                val density = frame?.density ?: 1f
                val width = frame?.display?.width ?: 0f
                val step = stepAfterDrag(moved, width, velocity.x, MOVE_FLING_DP_PER_SECOND * density)
                val canGo = (step > 0 && canGoForward) || (step < 0 && canGoBack)
                if (canGo) go(step) else settle()
            }
        }
    }

    private fun fling(velocity: Offset) {
        val decay = driver?.decay
        val item = currentItem
        if (decay == null || item == null || velocity == Offset.Zero) return
        move {
            val start = offsetOf(item)
            var last = start
            AnimationState(Offset.VectorConverter, start, AnimationVector2D(velocity.x, velocity.y))
                .animateDecay(decay) {
                    val wanted = value - last
                    last = value
                    if (panBy(wanted) == Offset.Zero && wanted != Offset.Zero) cancelAnimation()
                }
        }
    }

    internal companion object {
        val Saver: Saver<ImageViewerState, Any> = listSaver(
            save = { listOf(it.currentKey, it.barsVisible, it.prefersRealSize) },
            restore = { (key, bars, realSize) -> ImageViewerState(key, bars as Boolean, realSize as Boolean) },
        )
    }
}

/**
 * Remembers an [ImageViewerState] that opens at [initialKey].
 *
 * @param initialBarsVisible whether the bars are shown from the start. An app shows them when the viewer was
 *   opened from a link, where nothing has been touched yet and a browser can't go fullscreen.
 */
@Composable
fun rememberImageViewerState(initialKey: Any, initialBarsVisible: Boolean = false): ImageViewerState =
    rememberSaveable(saver = ImageViewerState.Saver) { ImageViewerState(initialKey, initialBarsVisible) }

/** What the viewer shows: [items] on a [display] in pixels. */
internal data class ViewerFrame(val items: List<ImageViewerItem>, val display: Size, val density: Float) {
    init {
        val keys = items.mapTo(mutableSetOf()) { it.key }
        require(keys.size == items.size) { "The items' keys must be unique" }
    }
}

/** What moves the images while the viewer is composed. [motionMillis] gives 0 when nothing should be animated. */
internal class ViewerDriver(
    val scope: CoroutineScope,
    val decay: DecayAnimationSpec<Offset>,
    val motionMillis: () -> Int,
    val report: (ImageViewerAction) -> Unit,
)

/** A drag under way: what it means, and how far it can take the image when it moves it. */
internal class ViewerDrag(val meaning: DragMeaning, val range: ClosedFloatingPointRange<Float> = 0f..0f)

private data class Position(val place: ImagePlace, val offset: Offset)

/** A fitted image can miss Real size by a rounding: 411 dp on a display of 412 is not worth a switch. */
private fun isRealSize(scale: Float): Boolean = abs(scale - 1f) <= REAL_SIZE_TOLERANCE

private const val REAL_SIZE_TOLERANCE = 0.005f

/** The release speed past which a moving drag goes on to the next image whatever its distance. */
private const val MOVE_FLING_DP_PER_SECOND = 400f
