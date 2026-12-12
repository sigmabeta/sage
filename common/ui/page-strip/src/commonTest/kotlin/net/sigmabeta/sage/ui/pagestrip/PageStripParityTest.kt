package net.sigmabeta.sage.ui.pagestrip

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Pins the one-document strip to the single-document rules as they stood before strips of several
 * documents: [Reference] is a verbatim copy of those rules. Over a grid of strips, offsets, Pages,
 * directions and release speeds, both the [PageStripLayout] API and a one-document
 * [DocumentStripLayout] (with no gap, and with a gap, which a single document never shows) must
 * give the reference's results within [TOLERANCE].
 */
class PageStripParityTest {
    @Test
    fun theSingleDocumentApiMatchesTheReference() {
        forEachCase { reference, layout ->
            checkGeometry(reference, layout)
            checkPolicy(reference, singleDocumentPolicy(layout))
        }
    }

    @Test
    fun aOneDocumentStripMatchesTheReferenceWithOrWithoutAGap() {
        listOf(0f, GAP).forEach { gap ->
            forEachCase { reference, layout ->
                checkPolicy(reference, documentStripPolicy(layout, gap))
            }
        }
    }

    @Test
    fun theGridCoversWhatItClaims() {
        var cases = 0
        var narrowZoomed = 0
        var wide = 0
        forEachCase { reference, _ ->
            cases++
            if (reference.isZoomed && !reference.isWide) narrowZoomed++
            if (reference.isWide) wide++
        }
        assertTrue(cases == PAGE_COUNTS.count() * ASPECTS.size * VIEWPORTS.size * ZOOMS.size, "cases: $cases")
        assertTrue(narrowZoomed > 0 && wide > 0, "narrow zoomed $narrowZoomed, wide $wide")
    }

    private fun forEachCase(block: (Reference, PageStripLayout) -> Unit) {
        val references = PAGE_COUNTS.flatMap { pageCount ->
            ASPECTS.flatMap { aspect ->
                VIEWPORTS.flatMap { (width, height) ->
                    ZOOMS.map { zoom -> Reference(pageCount, aspect, width, height, zoom) }
                }
            }
        }
        references.forEach { reference ->
            with(reference) {
                block(this, PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight, zoom))
            }
        }
    }

    private fun checkGeometry(reference: Reference, layout: PageStripLayout) {
        val case = "$layout"
        same(reference.pageWidth, layout.pageWidth) { "$case pageWidth" }
        same(reference.stripWidth, layout.stripWidth) { "$case stripWidth" }
        same(reference.isWide, layout.isWide) { "$case isWide" }
        same(reference.fullyVisibleCount, layout.fullyVisibleCount) { "$case fullyVisibleCount" }
        for (page in -1..reference.pageCount) {
            same(reference.pageStart(page), layout.pageStart(page)) { "$case pageStart($page)" }
        }
        for (offset in reference.offsets()) {
            same(reference.clampOffset(offset), layout.clampOffset(offset)) { "$case clampOffset($offset)" }
            same(reference.pageUnderViewportCentre(offset), layout.pageUnderViewportCentre(offset)) {
                "$case pageUnderViewportCentre($offset)"
            }
            for (page in 0 until reference.pageCount) {
                same(reference.isFullyVisible(page, offset), layout.isFullyVisible(page, offset)) {
                    "$case isFullyVisible($page, $offset)"
                }
            }
        }
    }

    private fun checkPolicy(reference: Reference, policy: Policy) {
        val case = "$reference via ${policy.name}"
        for (page in -1..reference.pageCount) {
            same(reference.placePage(page), policy.placePage(page)) { "$case placePage($page)" }
        }
        forEachOffsetAndPage(reference) { offset, page ->
            for (direction in TurnDirection.entries) {
                val expected = reference.turn(offset, page, direction)
                same(expected, policy.turn(offset, page, direction)) { "$case turn($offset, $page, $direction)" }
                same(reference.canTurn(offset, page, direction), policy.canTurn(offset, page, direction)) {
                    "$case canTurn($offset, $page, $direction)"
                }
            }
            for (velocity in VELOCITIES) {
                val expected = reference.pageAfterDrag(offset, page, velocity)
                same(expected, policy.pageAfterDrag(offset, page, velocity)) {
                    "$case pageAfterDrag($offset, $page, $velocity)"
                }
            }
        }
        for ((previous, next) in offsetPairs(reference.offsets())) {
            for (page in 0 until reference.pageCount) {
                val expected = reference.focusAfterScroll(previous, next, page)
                same(expected, policy.focusAfterScroll(previous, next, page)) {
                    "$case focusAfterScroll($previous, $next, $page)"
                }
            }
        }
        for ((width, height) in VIEWPORTS) {
            val resized = reference.copy(viewportWidth = width, viewportHeight = height)
            forEachOffsetAndPage(reference) { offset, page ->
                same(reference.resize(offset, resized, page), policy.resize(offset, width, height, page)) {
                    "$case resize($offset, to ${width}x$height, $page)"
                }
            }
        }
    }

    private inline fun forEachOffsetAndPage(reference: Reference, block: (offset: Float, page: Int) -> Unit) {
        for (offset in reference.offsets()) {
            for (page in 0 until reference.pageCount) block(offset, page)
        }
    }

    /** Adjacent offsets each way, and pairs three apart, so scrolls both reveal and keep Pages. */
    private fun offsetPairs(offsets: List<Float>): List<Pair<Float, Float>> =
        offsets.indices.flatMap { index ->
            listOfNotNull(
                offsets.getOrNull(index + 1)?.let { offsets[index] to it },
                offsets.getOrNull(index + 1)?.let { it to offsets[index] },
                offsets.getOrNull(index + 3)?.let { offsets[index] to it },
                offsets.getOrNull(index + 3)?.let { it to offsets[index] },
            )
        }

    /** The policy under test, in the reference's single-document terms. */
    private class Policy(
        val name: String,
        val turn: (offset: Float, page: Int, direction: TurnDirection) -> StripPosition,
        val canTurn: (offset: Float, page: Int, direction: TurnDirection) -> Boolean,
        val placePage: (page: Int) -> StripPosition,
        val pageAfterDrag: (offset: Float, page: Int, velocity: Float) -> StripPosition,
        val focusAfterScroll: (previous: Float, next: Float, page: Int) -> Int,
        val resize: (offset: Float, width: Float, height: Float, page: Int) -> StripPosition,
    )

    private fun singleDocumentPolicy(layout: PageStripLayout) = Policy(
        name = "PageStripLayout",
        turn = { offset, page, direction -> turn(layout, offset, page, direction) },
        canTurn = { offset, page, direction -> canTurn(layout, offset, page, direction) },
        placePage = { page -> placePage(layout, page) },
        pageAfterDrag = { offset, page, velocity -> pageAfterDrag(layout, offset, page, velocity, FLING) },
        focusAfterScroll = { previous, next, page -> focusAfterScroll(layout, previous, next, page) },
        resize = { offset, width, height, page ->
            resize(layout, offset, layout.copy(viewportWidth = width, viewportHeight = height), page)
        },
    )

    private fun documentStripPolicy(single: PageStripLayout, gap: Float): Policy {
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(single.pageCount, single.pageAspect)),
            viewportWidth = single.viewportWidth,
            viewportHeight = single.viewportHeight,
            zoom = single.zoom,
            gap = gap,
        )
        fun DocumentStripPosition.single() = StripPosition(offset, focused.page)
        fun at(page: Int) = PagePosition(0, page)
        return Policy(
            name = "DocumentStripLayout(gap = $gap)",
            turn = { offset, page, direction -> turn(layout, offset, at(page), direction).single() },
            canTurn = { offset, page, direction -> canTurn(layout, offset, at(page), direction) },
            placePage = { page -> placePage(layout, at(page)).single() },
            pageAfterDrag = { offset, page, velocity ->
                pageAfterDrag(layout, offset, at(page), velocity, FLING).single()
            },
            focusAfterScroll = { previous, next, page -> focusAfterScroll(layout, previous, next, at(page)).page },
            resize = { offset, width, height, page ->
                val resized = layout.copy(viewportWidth = width, viewportHeight = height)
                resize(layout, offset, resized, at(page)).single()
            },
        )
    }

    private inline fun same(expected: Float, actual: Float, what: () -> String) {
        if (abs(expected - actual) > TOLERANCE) fail("${what()}: expected $expected, was $actual")
    }

    private inline fun same(expected: Int, actual: Int, what: () -> String) {
        if (expected != actual) fail("${what()}: expected $expected, was $actual")
    }

    private inline fun same(expected: Boolean, actual: Boolean, what: () -> String) {
        if (expected != actual) fail("${what()}: expected $expected, was $actual")
    }

    private inline fun same(expected: StripPosition, actual: StripPosition, what: () -> String) {
        same(expected.focusedPage, actual.focusedPage) { "${what()} focused page" }
        same(expected.offset, actual.offset) { "${what()} offset" }
    }

    /**
     * The single-document geometry and policy exactly as they were before strips of several
     * documents. Do not change it to follow the code: it is what the code must keep matching.
     */
    private data class Reference(
        val pageCount: Int,
        val pageAspect: Float,
        val viewportWidth: Float,
        val viewportHeight: Float,
        val zoom: Float,
    ) {
        val pageWidth: Float = min(viewportWidth, viewportHeight * pageAspect) * zoom
        val stripWidth: Float = pageWidth * pageCount
        val isWide: Boolean = viewportWidth > viewportHeight * pageAspect + EPSILON
        val fullyVisibleCount: Int = floor((viewportWidth + EPSILON) / pageWidth).toInt()
        val isZoomed: Boolean = zoom > 1f + ZOOMED_TOLERANCE

        /** Offsets across the strip, before it and past it, plus every Page's placed offset. */
        fun offsets(): List<Float> {
            val across = (-2..14).map { stripWidth * it / 12f - viewportWidth / 3f }
            val edges = listOf(-viewportWidth, 0f, stripWidth - viewportWidth, stripWidth, stripWidth + viewportWidth)
            val placed = (0 until pageCount).map { placePage(it).offset }
            return (across + edges + placed).distinct().sorted()
        }

        fun pageStart(page: Int): Float = page * pageWidth

        fun isFullyVisible(page: Int, offset: Float): Boolean {
            val start = pageStart(page)
            return start >= offset - EPSILON && start + pageWidth <= offset + viewportWidth + EPSILON
        }

        fun pageUnderViewportCentre(offset: Float): Int =
            floor((offset + viewportWidth / 2f) / pageWidth).toInt().coerceIn(0, pageCount - 1)

        fun clampOffset(offset: Float): Float =
            if (stripWidth <= viewportWidth + EPSILON) {
                -(viewportWidth - stripWidth) / 2f
            } else {
                offset.coerceIn(0f, stripWidth - viewportWidth)
            }

        fun turn(offset: Float, focusedPage: Int, direction: TurnDirection): StripPosition {
            val target = turnTarget(offset, focusedPage, direction)
            if (target !in 0 until pageCount) return StripPosition(offset, focusedPage)
            return StripPosition(clampOffset(placementOffset(target, direction)), target)
        }

        fun canTurn(offset: Float, focusedPage: Int, direction: TurnDirection): Boolean {
            val result = turn(offset, focusedPage, direction)
            return result.focusedPage != focusedPage || abs(result.offset - offset) > EPSILON
        }

        fun placePage(page: Int): StripPosition {
            val target = page.coerceIn(0, pageCount - 1)
            return StripPosition(clampOffset(placementOffset(target, TurnDirection.FORWARD)), target)
        }

        fun resize(oldOffset: Float, new: Reference, focusedPage: Int): StripPosition {
            val zoomed = new.isZoomed
            val widthChanged = abs(viewportWidth - new.viewportWidth) > EPSILON
            if (!zoomed && widthChanged && fullyVisibleCount != new.fullyVisibleCount) {
                return new.placePage(focusedPage)
            }
            val centreFraction = (oldOffset + viewportWidth / 2f) / stripWidth
            var offset = centreFraction * new.stripWidth - new.viewportWidth / 2f
            val keepWhole = !zoomed && new.pageWidth <= new.viewportWidth + EPSILON &&
                isFullyVisible(focusedPage, oldOffset)
            if (keepWhole) {
                val start = new.pageStart(focusedPage)
                val end = start + new.pageWidth
                offset = when {
                    start < offset -> start
                    end > offset + new.viewportWidth -> end - new.viewportWidth
                    else -> offset
                }
            }
            return StripPosition(new.clampOffset(offset), focusedPage)
        }

        fun pageAfterDrag(offset: Float, focusedPage: Int, velocity: Float): StripPosition {
            val home = placePage(focusedPage)
            val dragged = offset - home.offset
            val half = pageWidth / 2f
            val direction = when {
                velocity > FLING || (dragged > half && velocity >= -FLING) -> TurnDirection.FORWARD
                velocity < -FLING || (dragged < -half && velocity <= FLING) -> TurnDirection.BACKWARD
                else -> null
            }
            return direction?.let { turn(home.offset, home.focusedPage, it) } ?: home
        }

        fun focusAfterScroll(previousOffset: Float, newOffset: Float, focusedPage: Int): Int {
            if (isZoomed) return pageUnderViewportCentre(newOffset)
            val revealed = (0 until pageCount).filter { page ->
                isFullyVisible(page, newOffset) && !isFullyVisible(page, previousOffset)
            }
            return when {
                revealed.isEmpty() -> focusedPage
                newOffset > previousOffset -> revealed.last()
                else -> revealed.first()
            }
        }

        private fun placementOffset(target: Int, direction: TurnDirection): Float {
            val centreX = if (fullyVisibleCount > 0 && fullyVisibleCount % 2 == 0) {
                when (direction) {
                    TurnDirection.FORWARD -> pageStart(target)
                    TurnDirection.BACKWARD -> pageStart(target + 1)
                }
            } else {
                pageStart(target) + pageWidth / 2f
            }
            return centreX - viewportWidth / 2f
        }

        private fun turnTarget(offset: Float, focusedPage: Int, direction: TurnDirection): Int {
            val step = if (direction == TurnDirection.FORWARD) 1 else -1
            if (!isWide) return focusedPage + step
            var candidate = focusedPage + step
            while (candidate in 0 until pageCount && isFullyVisible(candidate, offset)) {
                candidate += step
            }
            return candidate
        }
    }

    private companion object {
        val PAGE_COUNTS = 1..5
        val ASPECTS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f)

        /** Portrait, landscape, square, and widths that fit one and a half and three 0.5 Pages. */
        val VIEWPORTS = listOf(400f to 1000f, 1000f to 400f, 1000f to 1000f, 750f to 1000f, 1500f to 1000f)

        /** Unzoomed, just inside and just past the zoomed tolerance, and well zoomed in. */
        val ZOOMS = listOf(1f, 1.005f, 1.02f, 1.5f, 2f, 4f)
        const val FLING = 1000f

        /** Either side of [FLING] each way, slow releases and none. */
        val VELOCITIES = listOf(-1500f, -1001f, -999f, -300f, 0f, 300f, 999f, 1001f, 1500f)
        const val GAP = 37f
        const val EPSILON = 0.01f
        const val ZOOMED_TOLERANCE = 0.01f
        const val TOLERANCE = 0.01f
    }
}
