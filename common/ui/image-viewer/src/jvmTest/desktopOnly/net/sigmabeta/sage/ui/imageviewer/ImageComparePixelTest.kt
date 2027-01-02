package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import coil3.asImage
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What is really drawn: a flip that moves nothing, the highlight, the focus ring, and the image's own pixels. */
@OptIn(ExperimentalTestApi::class)
class ImageComparePixelTest {
    private val colors = lightColorScheme()

    /** Red, with [color] in the rectangle from [left], [top] to [right], [bottom]. */
    private fun CompareScene.serve(
        name: String,
        color: Color,
        area: Rect,
        width: Int = FIT_WIDTH,
        height: Int = FIT_HEIGHT,
    ) {
        val bitmap = ImageBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawRect(Rect(0f, 0f, width.toFloat(), height.toFloat()), Paint().apply { this.color = RED })
        canvas.drawRect(area, Paint().apply { this.color = color })
        images.serve(name, bitmap.asSkiaBitmap().asImage())
    }

    private fun CompareScene.openChanged() {
        val area = Rect(20f, 20f, 60f, 40f)
        serve("b-old", BLUE, area)
        serve("b-new", GREEN, area)
        open(listOf(comparison("b", areas = listOf(FIRST_AREA))))
        awaitShown()
        settle()
    }

    private fun isNear(expected: Color, actual: Color) = abs(expected.red - actual.red) < 0.02f &&
        abs(expected.green - actual.green) < 0.02f && abs(expected.blue - actual.blue) < 0.02f

    private fun assertNear(expected: Color, actual: Color, message: String) =
        assertTrue(isNear(expected, actual), "$message: expected $expected, was $actual")

    private fun differences(one: PixelMap, other: PixelMap): List<Pair<Int, Int>> =
        (0 until one.height).flatMap { y -> (0 until one.width).map { it to y } }
            .filter { (x, y) -> one[x, y] != other[x, y] }

    @Test
    fun `a flip changes the pixels that differ and no others, at fit and zoomed`() = runCompareTest {
        openChanged()
        val new = pixels()
        press(Key.Spacebar)
        val changed = differences(new, pixels())
        // 20 to 60 and 20 to 40, 8 from the corner of the stage.
        assertEquals(28..67, changed.minOf { it.first }..changed.maxOf { it.first })
        assertEquals(28..47, changed.minOf { it.second }..changed.maxOf { it.second })
        assertEquals(40 * 20, changed.size)

        press(Key.Z)
        val zoomedOld = pixels()
        press(Key.Spacebar)
        val zoomed = differences(zoomedOld, pixels())
        // At four times the size, give or take the pixel that is blended.
        assertTrue(zoomed.minOf { it.first } in 76..80 && zoomed.maxOf { it.first } in 239..244)
        assertTrue(zoomed.minOf { it.second } in 76..80 && zoomed.maxOf { it.second } in 159..164)
    }

    /** [blended] is how far enlarged pixels are blended around the edge of what changed. */
    private fun assertFramed(pixels: PixelMap, changed: Color, left: Int, top: Int, blended: Int = 0) {
        val row = top + 10
        assertEquals(changed, pixels[left + blended, row], "what changed is as it is")
        if (blended == 0) assertEquals(RED, pixels[left - 1, row], "so is the gap to the frame")
        assertNear(colors.scrim, pixels[left - 3, row], "the inner edge")
        assertNear(colors.tertiaryFixed, pixels[left - 4, row], "the line")
        assertNear(colors.tertiaryFixed, pixels[left - 5, row], "the line")
        assertNear(colors.scrim, pixels[left - 6, row], "the outer edge")
        assertNear(colors.scrim.copy(alpha = 0.4f).compositeOver(RED), pixels[left - 9, row], "the rest")
    }

    @Test
    fun `the highlight frames the change and dims the rest, alike on both sides and at any scale`() = runCompareTest {
        openChanged()
        press(Key.H)
        assertFramed(pixels(), GREEN, left = 28, top = 28)
        press(Key.Spacebar)
        assertFramed(pixels(), BLUE, left = 28, top = 28)
        press(Key.Z)
        assertFramed(pixels(), BLUE, left = 80, top = 80, blended = 4)
        press(Key.Zero)
        press(Key.B)
        val both = pixels()
        val frame = (0 until both.width).filter { x ->
            (0 until both.height).any { y -> isNear(colors.tertiaryFixed, both[x, y]) }
        }
        assertTrue(frame.any { it < 199 } && frame.any { it > 200 }, "both have a frame")
    }

    private fun CompareScene.ringPixels(): Int {
        val roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes()
        val main = roots.indices.maxBy { roots[it].boundsInRoot.width * roots[it].boundsInRoot.height }
        val pixels = ui.onAllNodes(isRoot())[main].captureToImage().toPixelMap()
        return (0 until pixels.height).sumOf { y ->
            (0 until pixels.width).count { x -> isNear(colors.secondary, pixels[x, y]) }
        }
    }

    @Test
    fun `a focused flip part draws the focus ring inside it`() = runCompareTest {
        resize(411, 768)
        open()
        awaitShown()
        settle()
        assertEquals(0, ringPixels(), "nothing is focused yet")
        ui.onNode(hasText("Both").and(hasClickAction())).requestFocus()
        settle()
        assertTrue(ringPixels() > 300, "the ring is drawn in the part, was ${ringPixels()} pixels")
    }

    @Test
    fun `a thin line ends the image outside it`() = runCompareTest {
        openChanged()
        val pixels = pixels()
        assertEquals(colors.surfaceContainerHighest, pixels[6, 200])
        assertEquals(colors.outlineVariant, pixels[7, 200])
        assertEquals(RED, pixels[8, 200])
    }

    /** How many pixels in the middle row are neither of the two colours that meet there. */
    private fun CompareScene.blended(): Int {
        val pixels = pixels()
        return (0 until pixels.width).count { pixels[it, STAGE_HEIGHT / 2] !in listOf(RED, GREEN) }
    }

    private fun CompareScene.zoomIn(scale: Float) {
        val factor = scale / this.scale
        ui.runOnIdle { state.zoomInSteps(factor) }
        settle()
        assertEquals(scale, this.scale, absoluteTolerance = 0.001f)
    }

    @Test
    fun `enlarged pixels are blended first and squares from six`() = runCompareTest {
        val right = Rect(192f, 0f, 384f, 376f)
        serve("b-old", GREEN, right)
        serve("b-new", GREEN, right)
        open(listOf(comparison("b")))
        awaitShown()
        zoomIn(5.9f)
        assertNotEquals(0, blended())
        zoomIn(6f)
        assertEquals(0, blended())
    }

    @Test
    fun `both versions follow the coarser one`() = runCompareTest {
        serve("b-old", GREEN, Rect(96f, 0f, 192f, 188f), width = 192, height = 188)
        serve("b-new", GREEN, Rect(192f, 0f, 384f, 376f))
        open(listOf(comparison("b")))
        awaitShown()
        ui.waitUntil(timeoutMillis = 5_000) { state.images.pixelsPerDp(items.single()) == 0.5f }
        zoomIn(2.9f)
        assertNotEquals(0, blended())
        zoomIn(3f)
        assertEquals(0, blended())
        press(Key.Spacebar)
        assertEquals(0, blended())
    }

    private fun CompareScene.mainPixels(): PixelMap {
        val roots = ui.onAllNodes(isRoot())
        val nodes = roots.fetchSemanticsNodes()
        val main = nodes.indices.maxBy { nodes[it].boundsInRoot.width * nodes[it].boundsInRoot.height }
        return roots[main].captureToImage().toPixelMap()
    }

    private fun PixelMap.forEachIn(bounds: Rect, action: (Int, Int) -> Unit) {
        val left = bounds.left.toInt().coerceAtLeast(0)
        val top = bounds.top.toInt().coerceAtLeast(0)
        val right = bounds.right.toInt().coerceAtMost(width)
        val bottom = bounds.bottom.toInt().coerceAtMost(height)
        for (y in top until bottom) {
            for (x in left until right) action(x, y)
        }
    }

    private fun PixelMap.changedInside(before: PixelMap, bounds: Rect): Int {
        var changed = 0
        forEachIn(bounds) { x, y -> if (this[x, y] != before[x, y]) changed++ }
        return changed
    }

    private fun PixelMap.addedNear(before: PixelMap, color: Color, bounds: Rect): Int {
        var added = 0
        forEachIn(bounds) { x, y ->
            if (isNear(color, this[x, y]) && !isNear(color, before[x, y])) added++
        }
        return added
    }

    @Test
    fun `every custom control draws a focus ring`() = runCompareTest {
        resize(411, 768)
        setLabelsAndPickers()
        open()
        awaitShown()
        settle()
        val controls = listOf(
            Triple("Highlight", ui.onNodeWithContentDescription("Highlight"), colors.secondary),
            Triple("Zoom", ui.onNodeWithContentDescription("Zoom"), colors.secondary),
            Triple("Page", picker("Page"), colors.secondary),
            Triple("Size", picker("Size"), colors.secondary),
            Triple("Previous", ui.onNodeWithContentDescription("Previous"), colors.secondary),
            Triple("Next", ui.onNodeWithContentDescription("Next"), colors.secondary),
            Triple("Before", ui.onNode(hasText("Before").and(hasClickAction())), colors.secondary),
            Triple("Both", ui.onNode(hasText("Both").and(hasClickAction())), colors.secondary),
            Triple("After", ui.onNode(hasText("After").and(hasClickAction())), colors.onPrimary),
        )
        for ((name, node, ring) in controls) {
            stage.requestFocus()
            settle()
            val bounds = node.rootBounds()
            val before = mainPixels()
            node.requestFocus()
            settle()
            node.assertIsFocused()
            val after = mainPixels()
            val ringPixels = after.addedNear(before, ring, bounds)
            assertTrue(ringPixels > 60, "$name focus ring has only $ringPixels pixels of $ring")
        }
    }

    @Test
    fun `the chosen flip part ring differs from its fill`() = runCompareTest {
        resize(411, 768)
        open()
        awaitShown()
        settle()
        assertNotEquals(colors.primary, colors.onPrimary)
        stage.requestFocus()
        settle()
        val after = ui.onNode(hasText("After").and(hasClickAction()))
        val bounds = after.rootBounds()
        val before = mainPixels()
        after.requestFocus()
        settle()
        after.assertIsFocused()
        val focused = mainPixels()
        val onPrimaryAdded = focused.addedNear(before, colors.onPrimary, bounds)
        val secondaryAdded = focused.addedNear(before, colors.secondary, bounds)
        assertTrue(onPrimaryAdded > 100, "chosen ring has only $onPrimaryAdded onPrimary pixels")
        assertTrue(secondaryAdded < 20, "chosen ring drew $secondaryAdded secondary pixels")
    }

    @Test
    fun `back shows focus`() = runCompareTest {
        resize(411, 768)
        open()
        awaitShown()
        settle()
        val node = ui.onNodeWithContentDescription("Back")
        stage.requestFocus()
        settle()
        val bounds = node.rootBounds()
        val before = mainPixels()
        node.requestFocus()
        settle()
        node.assertIsFocused()
        val changed = mainPixels().changedInside(before, bounds)
        assertTrue(changed > 20, "back shows only $changed changed pixels when focused")
    }

    @Test
    fun `a picker draws no focus ring while its menu is open`() = runCompareTest {
        resize(411, 768)
        setLabelsAndPickers()
        open()
        awaitShown()
        settle()
        val bounds = picker("Page").rootBounds()
        val before = mainPixels()
        fun ring() = mainPixels().addedNear(before, colors.secondary, bounds)
        openPickerByKey("Page")
        assertEquals(0, ring(), "with the menu open")
        keyboard.press(Key.Escape)
        picker("Page").assertIsFocused()
        assertTrue(ring() > 60, "the ring is back, was ${ring()} pixels")
    }

    @Test
    fun `retry shows focus`() = runCompareTest {
        resize(411, 768)
        images.failing += "b-new"
        open(listOf(comparison("b")))
        ui.waitUntil(timeoutMillis = 5_000) { showsText("Nochmal") }
        settle()
        val retry = ui.onNodeWithText("Nochmal")
        stage.requestFocus()
        settle()
        val bounds = retry.rootBounds()
        val before = mainPixels()
        retry.requestFocus()
        settle()
        retry.assertIsFocused()
        val changed = mainPixels().changedInside(before, bounds)
        assertTrue(changed > 20, "retry shows only $changed changed pixels when focused")
    }

    @Test
    fun `a menu option draws a focus ring`() = runCompareTest {
        resize(411, 768)
        pickers = kotlinx.collections.immutable.persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        settle()
        val profile = ui.onNodeWithText("Profile page")
        profile.requestFocus()
        settle()
        profile.assertIsFocused()
        val menuBounds = menu().rootBounds()
        val optionBounds = profile.rootBounds()
        val local = Rect(
            optionBounds.left - menuBounds.left,
            optionBounds.top - menuBounds.top,
            optionBounds.right - menuBounds.left,
            optionBounds.bottom - menuBounds.top,
        )
        val pixels = menu().captureToImage().toPixelMap()
        var ringPixels = 0
        pixels.forEachIn(local) { x, y -> if (isNear(colors.secondary, pixels[x, y])) ringPixels++ }
        assertTrue(ringPixels > 60, "focused option ring has only $ringPixels pixels")
    }
}
