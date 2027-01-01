package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SwipeToRemoveBoxTest {
    private companion object {
        const val WIDTH = 300
        const val HEIGHT = 60

        /** What sits behind an at-rest row; an opaque host surface, as a screen supplies on a device. */
        val HOST_BACKGROUND = Color(0xFF336699)
    }

    private class Host(ids: List<Long>) {
        var ids by mutableStateOf(ids)
        val removed = mutableListOf<Long>()

        /** Whether a confirmed swipe takes the row out of [ids] at once. */
        var removesAtOnce = true
    }

    /** A keyed list of swipeable rows, each removed from [Host.ids] when the swipe is confirmed. */
    private fun ComposeUiTest.renderList(host: Host) {
        setContent { RowList(host) }
    }

    @Composable
    private fun RowList(host: Host) {
        MaterialTheme {
            Box(Modifier.width(WIDTH.dp).height((HEIGHT * 4).dp)) {
                LazyColumn {
                    items(host.ids, key = { it }) { id ->
                        SwipeToRemoveBox(
                            onRemove = {
                                host.removed += id
                                if (host.removesAtOnce) host.ids -= id
                            },
                            modifier = Modifier.testTag("swipe-$id"),
                        ) {
                            Box(Modifier.fillMaxWidth().height(HEIGHT.dp).testTag("row-$id"))
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.left(id: Long) = onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot.x

    /** One transparent row filling a [WIDTH] x [HEIGHT] box, so reveal and row colours are readable. */
    private fun ComposeUiTest.renderSingle(
        onRemove: () -> Unit,
        rowColor: Color? = null,
        scheme: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) {
        setContent {
            MaterialTheme {
                scheme {
                    Box(
                        Modifier
                            .width(WIDTH.dp)
                            .height(HEIGHT.dp)
                            .background(HOST_BACKGROUND)
                            .testTag("box"),
                    ) {
                        if (rowColor == null) {
                            SwipeToRemoveBox(onRemove = onRemove) { Box(Modifier.fillMaxSize()) }
                        } else {
                            SwipeToRemoveBox(onRemove = onRemove, backgroundColor = rowColor) {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }

    /** Drags the row left by [fraction] of its width and holds still, so no fling velocity is left. */
    private fun ComposeUiTest.dragLeft(tag: String, fraction: Float, release: Boolean) {
        onNodeWithTag(tag).performTouchInput {
            val total = width * fraction
            down(Offset(width - 1f, centerY))
            repeat(10) {
                advanceEventTime(100)
                moveBy(Offset(-total / 10f, 0f))
            }
            advanceEventTime(1_000)
            if (release) up()
        }
        waitForIdle()
    }

    /** Drags the row left by a pixel each frame and lets go without stopping. */
    private fun ComposeUiTest.dragLeftSlowly(tag: String, pixels: Int) {
        onNodeWithTag(tag).performTouchInput {
            down(Offset(width - 1f, centerY))
            repeat(pixels) { moveBy(Offset(-1f, 0f)) }
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.pixel(tag: String, x: Int, y: Int): Color =
        onNodeWithTag(tag).captureToImage().toPixelMap()[x, y]

    @Test
    fun `swiping past the threshold calls onRemove once`() = runComposeUiTest {
        var removed = 0
        renderSingle(onRemove = { removed++ })

        dragLeft("box", 0.9f, release = true)

        // Exactly once even though this host keeps the row: coming back into place is no second removal.
        assertEquals(1, removed)
        mainClock.advanceTimeBy(3_000)
        assertEquals(1, removed)
    }

    @Test
    fun `a new onRemove after the swipe does not report the removal again`() = runComposeUiTest {
        val calls = mutableListOf<Int>()
        var generation by mutableStateOf(0)
        setContent {
            MaterialTheme {
                Box(Modifier.width(WIDTH.dp).height(HEIGHT.dp).testTag("box")) {
                    val current = generation
                    SwipeToRemoveBox(onRemove = { calls += current }) { Box(Modifier.fillMaxSize()) }
                }
            }
        }

        dragLeft("box", 0.9f, release = true)
        generation++
        waitForIdle()

        assertEquals(listOf(0), calls)
    }

    @Test
    fun `a row restored while swiped away does not report the removal again`() = runComposeUiTest {
        var removed = 0
        val restoration = SaveAndRestoreHost()
        setContent {
            restoration.Host {
                MaterialTheme {
                    Box(Modifier.width(WIDTH.dp).height(HEIGHT.dp).testTag("box")) {
                        SwipeToRemoveBox(onRemove = { removed++ }) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }

        dragLeft("box", 0.9f, release = true)
        assertEquals(1, removed)

        // The owner has yet to apply the removal it was told of. That is the same one, not a new one.
        restoration.saveAndRestore(this)
        mainClock.advanceTimeBy(1_000)

        assertEquals(1, removed)
    }

    @Test
    fun `swiping below the threshold and letting go does not remove`() = runComposeUiTest {
        var removed = 0
        renderSingle(onRemove = { removed++ })

        dragLeft("box", 0.2f, release = true)

        assertEquals(0, removed)
    }

    @Test
    fun `swiping left to right does not remove`() = runComposeUiTest {
        var removed = 0
        renderSingle(onRemove = { removed++ })

        onNodeWithTag("box").performTouchInput {
            down(Offset(1f, centerY))
            repeat(10) {
                advanceEventTime(100)
                moveBy(Offset(width * 0.09f, 0f))
            }
            up()
        }
        waitForIdle()

        assertEquals(0, removed)
    }

    @Test
    fun `mid swipe the reveal is the error container and the row is opaque surface by default`() = runComposeUiTest {
        var errorContainer = Color.Unspecified
        var surface = Color.Unspecified
        renderSingle(onRemove = {}, scheme = {
            errorContainer = MaterialTheme.colorScheme.errorContainer
            surface = MaterialTheme.colorScheme.surface
            it()
        })

        dragLeft("box", 0.4f, release = false)

        val density = density.density
        val rowPixel = pixel("box", x = 4, y = (HEIGHT * density / 2).toInt())
        val revealPixel = pixel("box", x = (WIDTH * density - 4).toInt(), y = 4)
        assertEquals(surface, rowPixel, "the sliding row paints opaque surface")
        assertEquals(errorContainer, revealPixel, "the gap shows the error container")
    }

    @Test
    fun `a custom background colour paints the sliding row`() = runComposeUiTest {
        val custom = Color(0xFF123456)
        renderSingle(onRemove = {}, rowColor = custom)

        dragLeft("box", 0.4f, release = false)

        assertEquals(custom, pixel("box", x = 4, y = (HEIGHT * density.density / 2).toInt()))
    }

    @Test
    fun `at rest nothing is revealed`() = runComposeUiTest {
        renderSingle(onRemove = {})

        val density = density.density
        val pixel = pixel("box", x = (WIDTH * density - 4).toInt(), y = 4)
        assertEquals(
            HOST_BACKGROUND,
            pixel,
            "the transparent row shows the host background, nothing behind it is revealed",
        )
    }

    @Test
    fun `a dismissed item is removed and the next item is not left swiped away`() = runComposeUiTest {
        val host = Host(listOf(0, 1, 2))
        renderList(host)

        dragLeft("swipe-0", 0.9f, release = true)

        assertEquals(listOf(0L), host.removed)
        onNodeWithTag("row-0").assertDoesNotExist()
        // Item 1 now occupies item 0's old slot and must render at rest, fully on screen.
        val bounds = onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot
        assertEquals(0f, bounds.left, 0.5f)
        assertEquals(0f, bounds.top, 0.5f)
        onNodeWithTag("row-1").assertIsDisplayed()
        // And it can be swiped away itself, rather than starting already dismissed.
        dragLeft("swipe-1", 0.9f, release = true)
        assertEquals(listOf(0L, 1L), host.removed)
    }

    @Test
    fun `a row put back after its removal is in place and can be swiped away again`() = runComposeUiTest {
        val host = Host(listOf(0, 1, 2))
        renderList(host)

        repeat(3) { round ->
            dragLeft("swipe-1", 0.9f, release = true)
            assertEquals(List(round + 1) { 1L }, host.removed)
            onNodeWithTag("row-1").assertDoesNotExist()

            // Put back right away, and after a long while.
            mainClock.advanceTimeBy(round * 5_000L)
            host.ids = listOf(0, 1, 2)
            waitForIdle()
            assertEquals(0f, left(1), 0.5f, "in place after removal ${round + 1}")
            mainClock.advanceTimeBy(3_000)
            assertEquals(0f, left(1), 0.5f)
            assertEquals(List(round + 1) { 1L }, host.removed, "coming back reports nothing")
        }
    }

    @Test
    fun `a row put back before the list showed its removal comes back into place`() = runComposeUiTest {
        val host = Host(listOf(0, 1, 2))
        // Removed and put back between two frames: the list never changes.
        host.removesAtOnce = false
        renderList(host)

        repeat(2) { round ->
            dragLeft("swipe-1", 0.9f, release = true)
            assertEquals(List(round + 1) { 1L }, host.removed)
            mainClock.advanceTimeBy(3_000)
            waitForIdle()
            assertEquals(0f, left(1), 0.5f)
            assertEquals(List(round + 1) { 1L }, host.removed)
        }
    }

    /** Swipes row 1 away from an owner that keeps it, and stops the clock once the row has slid back to [left]. */
    private fun ComposeUiTest.swipeAndStopSlidingBackAt(host: Host, left: Float) {
        dragLeft("swipe-1", 0.9f, release = true)
        assertEquals(listOf(1L), host.removed)
        mainClock.autoAdvance = false
        var frames = 0
        while (left(1) < left) {
            mainClock.advanceTimeByFrame()
            assertTrue(frames++ < 200, "row 1 slides back, but is at ${left(1)}")
        }
        assertTrue(left(1) < 0f, "row 1 is still sliding")
    }

    /** Drags row 1 left by [fraction] of its width, a frame for each move, starting where the clock stands. */
    private fun ComposeUiTest.dragWhileSliding(fraction: Float) {
        onNodeWithTag("swipe-1").performTouchInput {
            down(Offset(width - 1f, centerY))
            repeat(8) { moveBy(Offset(-width * fraction / 8f, 0f)) }
            up()
        }
        mainClock.autoAdvance = true
        waitForIdle()
    }

    /** How far back the row is when it is touched, as a part of its width still off screen. */
    private val slidingBackPoints = listOf(0.98f, 0.7f, 0.4f, 0.05f)

    private fun checkWhileSliding(check: ComposeUiTest.(host: Host, left: Float) -> Unit) =
        slidingBackPoints.forEach { point ->
            runComposeUiTest {
                val host = Host(listOf(0, 1, 2)).apply { removesAtOnce = false }
                renderList(host)
                check(host, -point * WIDTH * density.density)
            }
        }

    @Test
    fun `a row touched while it slides back can still be removed`() = checkWhileSliding { host, left ->
        swipeAndStopSlidingBackAt(host, left)
        dragWhileSliding(0.1f)
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
        assertEquals(0f, left(1), 0.5f, "in place after a touch at $left")
        assertEquals(listOf(1L), host.removed)

        dragLeft("swipe-1", 0.9f, release = true)
        assertEquals(listOf(1L, 1L), host.removed, "swiped again after a touch at $left")
    }

    @Test
    fun `a row swiped on while it slides back is reported once if it goes`() = checkWhileSliding { host, left ->
        swipeAndStopSlidingBackAt(host, left)
        dragWhileSliding(0.9f)
        // The row may refuse the swipe until it is back, but it may not go without a report.
        if (left(1) < -1f) {
            assertEquals(listOf(1L, 1L), host.removed, "gone after a swipe at $left")
        } else {
            assertEquals(listOf(1L), host.removed, "in place after a swipe at $left")
            dragLeft("swipe-1", 0.9f, release = true)
        }
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
        assertEquals(listOf(1L, 1L), host.removed)
        assertEquals(0f, left(1), 0.5f)
    }

    @Test
    fun `the distance that removes a row follows a density change`() = runComposeUiTest {
        var removed = 0
        var currentDensity by mutableStateOf(Density(1f))
        setContent {
            CompositionLocalProvider(LocalDensity provides currentDensity) {
                MaterialTheme {
                    Box(Modifier.width(WIDTH.dp).height(HEIGHT.dp).testTag("box")) {
                        SwipeToRemoveBox(onRemove = { removed++ }) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        waitForIdle()
        currentDensity = Density(2f)
        waitForIdle()

        // A row let go while it moves slowly goes once it is 56 dp away: 112 px now, and 56 px before.
        dragLeftSlowly("box", pixels = 100)
        assertEquals(0, removed)
        dragLeftSlowly("box", pixels = 180)
        assertEquals(1, removed)
    }

    @Test
    fun `a list restored before the removal is applied reports it once and the row can return`() = runComposeUiTest {
        val host = Host(listOf(0, 1, 2)).apply { removesAtOnce = false }
        val restoration = SaveAndRestoreHost()
        setContent { restoration.Host { RowList(host) } }

        dragLeft("swipe-1", 0.9f, release = true)
        restoration.saveAndRestore(this)
        mainClock.advanceTimeBy(3_000)
        assertEquals(listOf(1L), host.removed)

        host.ids = listOf(0, 2)
        waitForIdle()
        onNodeWithTag("row-1").assertDoesNotExist()
        host.ids = listOf(0, 1, 2)
        waitForIdle()
        assertEquals(0f, left(1), 0.5f)
        assertEquals(listOf(1L), host.removed)
        dragLeft("swipe-1", 0.9f, release = true)
        assertEquals(listOf(1L, 1L), host.removed)
    }

    @Test
    fun `a single item list can be dismissed leaving an empty list`() = runComposeUiTest {
        val host = Host(listOf(5))
        renderList(host)

        dragLeft("swipe-5", 0.9f, release = true)

        assertEquals(listOf(5L), host.removed)
        assertTrue(host.ids.isEmpty())
        onNodeWithTag("row-5").assertDoesNotExist()
    }

    @Test
    fun `an empty list renders nothing`() = runComposeUiTest {
        renderList(Host(emptyList()))

        onNodeWithTag("row-0").assertDoesNotExist()
    }
}
