package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/**
 * Which comparison an [ImageCompare] shows, which of its versions, and how the reader has zoomed. Create it with
 * [rememberImageCompareState]; it survives what `rememberSaveable` does.
 */
@Stable
class ImageCompareState internal constructor(
    initialKey: Any,
    initialShow: CompareShow,
    initialHighlight: Boolean,
) {
    /** The key of the comparison shown. While the view moves to another, it is already that one's. */
    var currentKey: Any by mutableStateOf(initialKey)
        private set

    /** The reader's choice. It holds from one comparison to the next, but the old version becomes the new one. */
    var show: CompareShow by mutableStateOf(initialShow)
        private set

    /** What a flip from both goes back to. */
    private var lastAlone: CompareShow by mutableStateOf(
        if (initialShow == CompareShow.BOTH) CompareShow.AFTER else initialShow,
    )

    internal val goesBackToBefore: Boolean get() = lastAlone == CompareShow.BEFORE

    private var wantsHighlight: Boolean by mutableStateOf(initialHighlight)

    /** What there is to compare; empty until the view is composed. */
    internal var items: List<ImageComparison> by mutableStateOf(emptyList(), neverEqualPolicy())
        private set

    /** The space for the images; null until it is laid out. */
    internal var stage: StageSize? by mutableStateOf(null)

    internal val images = CompareImages()

    internal var driver: ViewerDriver? = null

    /** Whether the images have the keyboard focus, rather than a control. */
    internal var hasFocus: Boolean = false

    /** How far the current comparison is from its place, in pixels, while it is dragged or settles. */
    internal var moved: Float by mutableFloatStateOf(0f)
        private set

    /** How the current comparison is zoomed, as long as its images have the sizes of [shape]; null is Fit. */
    private var zoom: Zoom? by mutableStateOf(null)
    private var shape: CompareShape? by mutableStateOf(null)

    /** Where a change of the zoom that is under way ends. */
    private var zoomingTo: ZoomTarget? by mutableStateOf(null)

    /** The changed area that the last press of the button went to; null once the reader has moved the image. */
    private var lastChange: Int? = null

    /** The comparison that is on its way out, as it was left. */
    private var leaving: LeftComparison? by mutableStateOf(null)

    /** What a screen reader says next. */
    internal var news: CompareNews? by mutableStateOf(null)
        private set

    /** One for each thing that moves, since none of them has to wait for another. */
    private val slide = ViewerMotion()
    private val zooming = ViewerMotion()
    private val flinging = ViewerMotion()

    /** Where [currentKey] was last seen, for when it leaves the list. */
    private var lastIndex = 0

    internal val currentIndex: Int get() = items.currentIndex(lastIndex) { it.key == currentKey }

    internal val currentItem: ImageComparison? get() = items.getOrNull(currentIndex)

    /** What is on screen. A comparison with one image shows that one, whatever [show] says. */
    val shown: CompareShow get() = currentItem?.let(::shownOf) ?: show

    /** Whether what changed is framed, in every comparison that has both images. */
    val isHighlightOn: Boolean get() = wantsHighlight

    /** Whether the image is larger than Fit, which shows all of it. */
    val isZoomed: Boolean
        get() {
            val target = zoomingTo
            val zoom = if (target != null) target.zoom else zoom
            return currentItem?.let(::viewOf)?.isZoomed(zoom) ?: (zoom != null)
        }

    /** Whether what [shown] names is on screen from its original: it is neither loading nor failed. */
    val isImageShown: Boolean
        get() {
            val item = currentItem ?: return false
            return panesOf(item).all { images.isLoaded(item, it.side) }
        }

    /** Whether there is a change to frame and to zoom to. */
    internal val canShowChanges: Boolean
        get() = isImageShown && currentItem?.let { it.isOfTwo && it.changedAreas.isNotEmpty() } == true

    /** Whether there is a comparison before the current one. */
    val canGoBack: Boolean get() = currentIndex > 0

    /** Whether there is a comparison after the current one. */
    val canGoForward: Boolean get() = currentIndex in 0 until items.lastIndex

    /** Moves to the previous comparison, if there is one. */
    fun goBack() = go(-1)

    /** Moves to the next comparison, if there is one. */
    fun goForward() = go(1)

    /** Shows the other version; from both, the one that was last shown alone. */
    fun flip() = show(
        when (show) {
            CompareShow.BEFORE -> CompareShow.AFTER
            CompareShow.AFTER -> CompareShow.BEFORE
            CompareShow.BOTH -> lastAlone
        },
    )

    /** Shows [show]. Does nothing where there is only one image. */
    fun show(show: CompareShow) {
        if (show == this.show || currentItem?.isOfTwo != true) return
        choose(show)
        news = CompareNews.Shown(show)
    }

    internal fun toggleBoth() = if (show == CompareShow.BOTH) flip() else show(CompareShow.BOTH)

    /** Frames what changed, or stops. Does nothing while there is nothing on screen to frame. */
    fun toggleHighlight() {
        if (!canShowChanges) return
        wantsHighlight = !wantsHighlight
        driver?.report(ImageCompareAction.HighlightToggled(wantsHighlight))
    }

    /**
     * Zooms to the first changed area, and with each further call to the next one, then back to Fit. It starts over
     * once the reader has panned or zoomed. Does nothing while there is no change on screen.
     */
    fun zoomToChange() {
        val item = currentItem?.takeIf { canShowChanges } ?: return
        val areas = changesInOrder(item.changedAreas)
        val next = lastChange?.plus(1) ?: 0
        val area = areas.getOrNull(next)
        zoomTo(area?.let { viewOf(item).zoomTo(it) })
        lastChange = next.takeIf { area != null }
        if (area != null) driver?.report(ImageCompareAction.ZoomedToChange(item.key))
    }

    private fun choose(show: CompareShow) {
        this.show = show
        if (show != CompareShow.BOTH) lastAlone = show
        driver?.report(ImageCompareAction.ShowChanged(show))
    }

    internal fun shownOf(item: ImageComparison): CompareShow {
        val left = leaving?.takeIf { it.key == item.key }
        return when {
            item.before == null -> CompareShow.AFTER
            item.after == null -> CompareShow.BEFORE
            item.key == currentItem?.key -> show
            left != null -> left.show
            show == CompareShow.BEFORE -> CompareShow.AFTER
            else -> show
        }
    }

    /** Where [item]'s images are on the stage: one over all of it, or both. */
    internal fun panesOf(item: ImageComparison): List<ComparePane> {
        val shown = shownOf(item)
        val both = bothPanesOf(item)
        return if (shown == CompareShow.BOTH) {
            listOf(ComparePane(CompareShow.BEFORE, both.before), ComparePane(CompareShow.AFTER, both.after))
        } else {
            listOf(ComparePane(shown, Rect(Offset.Zero, stage?.size ?: Size.Zero)))
        }
    }

    internal fun bothPanesOf(item: ImageComparison): BothPanes {
        val stage = stage ?: StageSize(Size.Zero, 1f, 0f)
        return bothPanes(sizeOf(item), stage.size, stage.density, stage.nameHeight)
    }

    private fun sizeOf(item: ImageComparison) = sizeOfBoth(item.before?.size, item.after?.size)

    /** How [item]'s images are placed in each of their panes. */
    internal fun viewOf(item: ImageComparison): CompareView {
        val density = stage?.density ?: 1f
        return CompareView(
            image = sizeOf(item),
            viewport = panesOf(item).first().area.size,
            density = density,
            largestScale = largestScale(images.pixelsPerDp(item), density),
        )
    }

    internal fun zoomOf(item: ImageComparison): Zoom? = when (item.key) {
        currentItem?.key -> zoom.takeIf { shape == shapeOf(item) }
        else -> leaving?.takeIf { it.key == item.key }?.zoom
    }

    /** Where the corner that [item]'s images share is in each of their panes, in pixels. */
    internal fun offsetOf(item: ImageComparison): Offset = viewOf(item).offsetOf(zoomOf(item))

    /** The size [image], one of [item]'s, is drawn at, in pixels. */
    internal fun pixelsOf(item: ImageComparison, image: ComparedImage): Size =
        viewOf(item).run { pixels(image.size, scaleOf(zoomOf(item))) }

    private fun shapeOf(item: ImageComparison) = CompareShape(item.key, item.before?.size, item.after?.size)

    /** Takes the [items] to show, before anything reads them. [followList] comes after. */
    internal fun showItems(items: List<ImageComparison>) {
        val keys = items.mapTo(mutableSetOf()) { it.key }
        require(keys.size == items.size) { "The items' keys must be unique" }
        this.items = items
    }

    /** Moves to what is now shown if the list lost the current one, and to Fit if that has other sizes. */
    internal fun followList() {
        val item = currentItem ?: return
        lastIndex = currentIndex
        if (item.key != currentKey) {
            slide.stop()
            moved = 0f
            leaving = null
            moveTo(item)
        } else if (shape != shapeOf(item)) {
            fitTo(item)
        }
    }

    private fun go(step: Int) {
        val from = currentItem ?: return
        val target = items.getOrNull(currentIndex + step) ?: return
        slide.stop()
        val width = stage?.size?.width ?: 0f
        lastIndex = currentIndex + step
        val left = LeftComparison(from.key, shownOf(from), zoomOf(from))
        // The target takes over from where it is on the display now.
        moved = (moved + step * width).coerceIn(-width, width)
        moveTo(target)
        leaving = left
        settle()
    }

    private fun moveTo(item: ImageComparison) {
        currentKey = item.key
        fitTo(item)
        driver?.report(ImageCompareAction.CurrentChanged(item.key))
        if (show == CompareShow.BEFORE) choose(CompareShow.AFTER)
        news = CompareNews.Moved(item.announcement)
    }

    private fun fitTo(item: ImageComparison) {
        stopZoom()
        zoom = null
        lastChange = null
        shape = shapeOf(item)
    }

    /** Brings the current comparison to its place. */
    private fun settle() {
        val from = moved
        move(slide, SLIDE_MILLIS, step = { done -> moved = from - from * done }) {
            moved = 0f
            leaving = null
        }
    }

    private fun zoomTo(target: Zoom?) {
        stopZoom()
        val from = zoom
        zoomingTo = ZoomTarget(target)
        // Worked out anew for each frame: a flip to both gives the images another place meanwhile.
        move(zooming, ZOOM_MILLIS, step = { done ->
            currentItem?.let { zoom = viewOf(it).between(from, target, done) }
        }) {
            zoom = target
            zoomingTo = null
        }
    }

    /** Runs [motion] through [step], from 0 to 1, and then [onEnd]; only that when nothing should be animated. */
    private fun move(motion: ViewerMotion, baseMillis: Int, step: (done: Float) -> Unit, onEnd: () -> Unit) {
        motion.stop()
        val driver = driver
        val millis = driver?.motionMillis?.invoke(baseMillis) ?: 0
        if (driver == null || millis <= 0) {
            onEnd()
        } else {
            motion.start(driver.scope) {
                animate(0f, 1f, animationSpec = tween(millis, easing = FastOutSlowInEasing)) { done, _ -> step(done) }
                onEnd()
            }
        }
    }

    /** Stops a zoom or a fling where it is, for the reader to take over. */
    private fun stopZoom() {
        flinging.stop()
        zooming.stop()
        zoomingTo = null
    }

    /** Zooms by [factor] in small steps, as fingers and the wheel do, around a point of the stage in pixels. */
    internal fun zoomBy(factor: Float, around: Offset) {
        val item = currentItem ?: return
        stopZoom()
        replaceZoom(viewOf(item).zoomBy(zoomOf(item), factor, around - paneAt(around, item).area.topLeft))
    }

    /** Zooms by [factor] in one step, around the middle. */
    internal fun zoomInSteps(factor: Float) {
        val view = currentItem?.let(::viewOf) ?: return
        val target = zoomingTo
        // Of where it is going, so that presses in a row add up.
        val from = if (target != null) target.zoom else zoom
        lastChange = null
        zoomTo(view.zoomBy(from, factor, Offset(view.viewport.width / 2f, view.viewport.height / 2f)))
    }

    /** Shows the whole image. */
    internal fun zoomToFit() {
        lastChange = null
        zoomTo(null)
    }

    /** A pinch has ended: what can't be told from Fit is Fit, so that a swipe works again. */
    internal fun endPinch() {
        currentItem?.let { zoom = viewOf(it).snap(zoomOf(it)) }
    }

    /** Moves the image by [delta], as far as its edges allow, and returns how far it went. */
    internal fun panBy(delta: Offset): Offset {
        if (delta == Offset.Zero) return delta
        stopZoom()
        return pan(delta)
    }

    private fun pan(delta: Offset): Offset {
        val item = currentItem ?: return Offset.Zero
        val view = viewOf(item)
        val from = zoomOf(item)
        val to = view.panBy(from, delta)
        replaceZoom(to)
        return view.offsetOf(to) - view.offsetOf(from)
    }

    private fun replaceZoom(to: Zoom?) {
        if (to == zoom) return
        zoom = to
        lastChange = null
    }

    private fun paneAt(position: Offset, item: ImageComparison): ComparePane {
        val panes = panesOf(item)
        // Its name and the line beside it count as the image's.
        return panes.firstOrNull { position.x <= it.area.right && position.y <= it.area.bottom } ?: panes.last()
    }

    /** A tap on the stage: it flips, and of both images it chooses the one under it. */
    internal fun tap(position: Offset) {
        val item = currentItem ?: return
        if (shown == CompareShow.BOTH) show(paneAt(position, item).side) else flip()
    }

    /** A finger went down: it catches what slides or was flung. A change of the zoom goes on behind a tap. */
    internal fun press() {
        slide.stop()
        flinging.stop()
    }

    /** The finger lifted without dragging, or was joined by another. */
    internal fun release() {
        if (moved != 0f) settle()
    }

    /** A drag has passed the touch slop, having gone by [dragged]. Only the whole image is swiped away. */
    internal fun startDrag(dragged: Offset): ViewerDrag {
        val item = currentItem ?: return ViewerDrag(DragMeaning.PAN)
        val width = stage?.size?.width ?: 0f
        val view = viewOf(item)
        val meaning = when {
            moved != 0f -> DragMeaning.MOVE
            view.isZoomed(zoomOf(item)) -> DragMeaning.PAN
            else -> dragMeaning(ImagePlace(view.pixels(view.image, view.fit), view.viewport), Offset.Zero, dragged)
        }
        return ViewerDrag(meaning, -width..width)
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
            // A key can have moved on since the drag began. That comes first.
            DragMeaning.PAN -> if (moved == 0f) fling(velocity) else settle()

            DragMeaning.MOVE -> {
                val step = stageStep(velocity.x)
                val canGo = (step > 0 && canGoForward) || (step < 0 && canGoBack)
                if (canGo) go(step) else settle()
            }
        }
    }

    private fun stageStep(velocity: Float): Int {
        val stage = stage ?: return 0
        return stepAfterDrag(moved, stage.size.width, velocity, MOVE_FLING_DP_PER_SECOND * stage.density)
    }

    private fun fling(velocity: Offset) {
        val driver = driver ?: return
        if (velocity != Offset.Zero) flinging.start(driver.scope) { fling(driver.decay, velocity, ::pan) }
    }

    /** The view left the composition, where nothing can move any more: everything is in its place at once. */
    internal fun finishMotion() {
        slide.stop()
        moved = 0f
        leaving = null
        val target = zoomingTo
        stopZoom()
        if (target != null) zoom = target.zoom
    }

    private fun save(): List<Any?> {
        val target = zoomingTo
        val zoom = if (target != null) target.zoom else zoom
        val before = shape?.before
        val after = shape?.after
        return listOf(
            currentKey,
            show.name,
            lastAlone.name,
            wantsHighlight,
            zoom?.scale,
            zoom?.centre?.x,
            zoom?.centre?.y,
            before?.width,
            before?.height,
            after?.width,
            after?.height,
        )
    }

    internal companion object {
        val Saver: Saver<ImageCompareState, Any> = listSaver(save = { it.save() }, restore = ::restore)

        private fun restore(saved: List<Any?>): ImageCompareState {
            val (key, show, lastAlone, highlight) = saved
            val (scale, x, y) = saved.subList(FIXED, FIXED + ZOOM).map { it as Float? }
            val sizes = saved.subList(FIXED + ZOOM, saved.size).map { it as Float? }.chunked(2) { (width, height) ->
                if (width != null && height != null) Size(width, height) else null
            }
            val state = ImageCompareState(checkNotNull(key), CompareShow.valueOf(show as String), highlight as Boolean)
            state.lastAlone = CompareShow.valueOf(lastAlone as String)
            state.shape = CompareShape(key, sizes[0], sizes[1])
            state.zoom = if (scale != null && x != null && y != null) Zoom(scale, Offset(x, y)) else null
            return state
        }

        /** How many of the saved values come before the zoom, and how many are the zoom. */
        private const val FIXED = 4
        private const val ZOOM = 3
    }
}

/**
 * Remembers an [ImageCompareState] that opens at [initialKey], showing [initialShow], with what changed framed if
 * [initialHighlight].
 */
@Composable
fun rememberImageCompareState(
    initialKey: Any,
    initialShow: CompareShow = CompareShow.AFTER,
    initialHighlight: Boolean = false,
): ImageCompareState = rememberSaveable(saver = ImageCompareState.Saver) {
    ImageCompareState(initialKey, initialShow, initialHighlight)
}

/** The space for the images, in pixels, and the height of a name above one of two. */
internal data class StageSize(val size: Size, val density: Float, val nameHeight: Float)

/** What a screen reader is told. */
internal sealed interface CompareNews {
    data class Shown(val show: CompareShow) : CompareNews

    data class Moved(val announcement: String) : CompareNews
}

/** What has to stay the same for the scale and the place to be kept: the comparison, and its images' sizes in dp. */
private data class CompareShape(val key: Any, val before: Size?, val after: Size?)

private data class LeftComparison(val key: Any, val show: CompareShow, val zoom: Zoom?)

/** Holds a [zoom] that can be null for Fit. */
private class ZoomTarget(val zoom: Zoom?)

/** How long moving to another comparison, and zooming by a button or a key, take at animation scale one. */
private const val SLIDE_MILLIS = 250
private const val ZOOM_MILLIS = 200
