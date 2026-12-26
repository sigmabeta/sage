package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DragTest {
    /** A phone's list inside its gesture margins, as UiAutomator logged it for one `scroll`. */
    private val listArea = Bounds(108, 412, 972, 2019)

    @Test
    fun aTallScrollerKeepsAMarginOnEverySide() {
        assertEquals(listArea, Bounds(0, 304, 1080, 2127).gestureArea(108))
    }

    @Test
    fun aRowKeepsOnlyHorizontalMargins() {
        assertEquals(Bounds(108, 500, 972, 900), Bounds(0, 500, 1080, 900).gestureArea(108))
    }

    @Test
    fun matchesTheScrollUiAutomatorPerformed() {
        // Logged: Move(start=Point(540, 2019), end=Point(540, 1055), duration=306ms), then a 250 ms pause.
        val touches = dragTouches(listArea, Stroke(StrokeDirection.DOWN, 0.6f), pixelsPerSecond = 3_150, stepMs = 5)

        assertEquals(Touch(TouchAction.DOWN, 540, 2019), touches.first())
        assertEquals(Touch(TouchAction.UP, 540, 1055), touches.last())
        // 5, 10, ... 555 ms move; the lift is the first step after 556 ms.
        assertEquals(111, touches.count { it.action == TouchAction.MOVE })
        assertEquals(113, touches.size)
        // The step before 306 ms still moves (305/306 of 964 px, truncated); the next one is at the end.
        assertEquals(2019 - 960, touches[61].y)
        assertEquals(1055, touches[62].y)
        assertTrue(touches.drop(62).all { it.y == 1055 }, "holds still until the lift")
    }

    @Test
    fun aVerticalDragMovesOnlyVertically() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.DOWN, 0.6f), pixelsPerSecond = 3_150, stepMs = 5)

        // 150 of 306 ms: 472 of 964 px up.
        assertEquals(Touch(TouchAction.MOVE, 540, 2019 - 472), touches[30])
    }

    @Test
    fun aHorizontalDragMovesOnlyHorizontally() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.RIGHT, 0.75f), pixelsPerSecond = 3_150, stepMs = 5)

        // 100 of 205 ms: 316 of 648 px left.
        assertEquals(Touch(TouchAction.MOVE, 972 - 316, 1215), touches[20])
    }

    @Test
    fun theFingerGoesAgainstTheContent() {
        val area = Bounds(100, 200, 300, 600)
        fun ends(direction: StrokeDirection) = dragTouches(area, Stroke(direction, 0.5f), 1_000, 8)
            .let { (it.first().x to it.first().y) to (it.last().x to it.last().y) }

        assertEquals((200 to 600) to (200 to 400), ends(StrokeDirection.DOWN))
        assertEquals((200 to 200) to (200 to 400), ends(StrokeDirection.UP))
        assertEquals((300 to 400) to (200 to 400), ends(StrokeDirection.RIGHT))
        assertEquals((100 to 400) to (200 to 400), ends(StrokeDirection.LEFT))
    }

    @Test
    fun aDragSendsEveryTouchInOrderWithAPauseBetween() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.UP, 0.8f), 3_150, 8)
        val sent = mutableListOf<Touch>()
        var pauses = 0

        performDrag(touches, inject = { sent.add(it) }, pause = { pauses++ })

        assertEquals(touches, sent)
        assertEquals(touches.size - 1, pauses)
    }

    @Test
    fun aRefusedTouchCancelsThePointer() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.DOWN, 0.6f), 3_150, 5)
        val sent = mutableListOf<Touch>()

        assertFailsWith<IllegalStateException> {
            performDrag(touches, inject = { sent.add(it) && sent.size != 10 }, pause = {})
        }

        assertEquals(touches.take(10) + touches[9].copy(action = TouchAction.CANCEL), sent)
    }

    @Test
    fun aThrownFailureCancelsThePointerAndIsTheOneReported() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.DOWN, 0.6f), 3_150, 5)
        var cancels = 0

        val failure = assertFailsWith<IllegalArgumentException> {
            performDrag(
                touches,
                inject = { touch ->
                    if (touch.action == TouchAction.CANCEL) {
                        cancels++
                        error("cancel failed too")
                    }
                    require(touch.action != TouchAction.UP) { "lift failed" }
                    true
                },
                pause = {},
            )
        }

        assertEquals("lift failed", failure.message)
        assertEquals(1, cancels)
        assertEquals(listOf("cancel failed too"), failure.suppressedExceptions.map { it.message })
    }

    @Test
    fun aRefusedCancelIsReportedWithTheFailure() {
        val touches = dragTouches(listArea, Stroke(StrokeDirection.DOWN, 0.6f), 3_150, 5)

        val failure = assertFailsWith<IllegalStateException> {
            performDrag(touches, inject = { it.action == TouchAction.DOWN }, pause = {})
        }

        assertTrue(failure.message.orEmpty().startsWith("The system refused touch event 2 of"), failure.message)
        assertEquals(
            listOf("The system refused to cancel the pointer"),
            failure.suppressedExceptions.map { it.message },
        )
    }

    @Test
    fun rejectsAPercentThatWouldTapReverseOrLeaveTheArea() {
        listOf(0f, -0.5f, 1.01f, Float.NaN).forEach { percent ->
            val failure = assertFailsWith<IllegalArgumentException>("percent $percent") {
                dragTouches(listArea, Stroke(StrokeDirection.DOWN, percent), 3_150, 5)
            }
            assertEquals("stroke percent must be above 0 and at most 1, was $percent", failure.message)
        }
        assertEquals(listArea.top, dragTouches(listArea, Stroke(StrokeDirection.DOWN, 1f), 3_150, 5).last().y)
    }

    @Test
    fun rejectsNonsense() {
        assertFailsWith<IllegalArgumentException> { dragTouches(listArea, Stroke(StrokeDirection.DOWN, 1f), 0, 5) }
        assertFailsWith<IllegalArgumentException> { dragTouches(listArea, Stroke(StrokeDirection.DOWN, 1f), 100, 0) }
    }
}
