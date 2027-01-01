package net.sigmabeta.sage.ui.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The card's sizes, and what moves on it. */
@OptIn(ExperimentalTestApi::class)
class ScanCardShelfTest {
    private var card by mutableStateOf(runningCard())
    private var width by mutableStateOf(PHONE_CARD_WIDTH)
    private var fontScale by mutableStateOf(1f)

    @Test
    fun theCardIsAsTallAsWhatItSays() = runComposeUiTest {
        host()
        assertCardHeight(84.dp, "nothing found yet")
        show(runningCard(*books(5)))
        assertCardHeight(216.dp, "a shelf")
        show(completeCard(*books(5)))
        assertCardHeight(216.dp, "the counts take the file's place")
        show(completeCard())
        assertCardHeight(84.dp, "nothing new")
        width = 700.dp
        show(runningCard(*books(5)))
        assertCardHeight(232.dp, "a shelf on a wide card")
    }

    @Test
    fun aNewEntryComesFirstAndTheOthersMoveAlong() = runComposeUiTest {
        host(runningCard(*books(5)))
        val first = left("Book 5")
        val second = left("Book 4")

        show(runningCard(*books(6)))

        assertEquals(first, left("Book 6"))
        assertEquals(second, left("Book 5"))
    }

    @Test
    fun nothingMovesOnceTheUserHasScrolledTheShelf() = runComposeUiTest {
        host(runningCard(*books(20)))
        scrollBy(300f)
        val before = left("Book 15")

        show(runningCard(*books(23)))
        assertEquals(before, left("Book 15"))
        show(completeCard(*books(23)))
        assertEquals(before, left("Book 15"), "nor when the scan ends")

        scrollBy(-2_000f)
        onNodeWithText("Book 23").assertIsDisplayed()
    }

    @Test
    fun largeTextLeavesTheFolderOut() = runComposeUiTest {
        host(runningCard(*books(5)))
        onNodeWithText("Atlases", useUnmergedTree = true).assertIsDisplayed()

        fontScale = 2f
        waitForIdle()

        onNodeWithText("Atlases", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("europe.pdf", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(140.dp, onNodeWithText("Book 5").getBoundsInRoot().run { right - left })
    }

    @Test
    fun theOnlyEntryOfAFinishedScanLiesAcrossTheCard() = runComposeUiTest {
        host(runningCard(entry(1L, "Europe")))
        assertEquals(88.dp, onNodeWithText("Europe").getBoundsInRoot().run { right - left })

        show(completeCard(entry(1L, "Europe")))

        assertEquals(PHONE_CARD_WIDTH - 16.dp, onNodeWithText("Europe").getBoundsInRoot().run { right - left })
    }

    @Test
    fun theFirstEntryGrowsTheCard() = runComposeUiTest {
        host()
        mainClock.autoAdvance = false
        card = runningCard(*books(1))
        mainClock.advanceTimeBy(100)

        assertTrue(cardHeight() in 85.dp..215.dp, "halfway: ${cardHeight()}")
        mainClock.advanceTimeBy(400)
        assertCardHeight(216.dp, "settled")
    }

    @Test
    fun withAnimationsOffEverythingIsInPlaceAtOnce() = runComposeUiTest {
        host(animationScale = 0f)
        assertInOneStep()
    }

    @Test
    fun theSystemsOwnSettingCountsToo() = runComposeUiTest(ComposeUiTestConfig(effectContext = animationsOff)) {
        host()
        assertInOneStep()
    }

    @Test
    fun theRingTurnsUnlessMotionIsReduced() {
        listOf(1f to true, 0f to false).forEach { (scale, turns) ->
            runComposeUiTest {
                mainClock.autoAdvance = false
                host(animationScale = scale)
                mainClock.advanceTimeBy(500)
                val before = cardPixels()
                mainClock.advanceTimeBy(300)
                if (turns) assertNotEquals(before, cardPixels()) else assertEquals(before, cardPixels())
            }
        }
    }

    private val animationsOff = object : MotionDurationScale {
        override val scaleFactor = 0f
    }

    /** The card stays where it is, grown, two frames after a change: one to compose it and one for its effects. */
    private fun ComposeUiTest.assertInOneStep() {
        mainClock.autoAdvance = false
        listOf(runningCard(*books(5)) to 216.dp, runningCard(*books(6)) to 216.dp, failedCard() to 84.dp)
            .forEach { (next, height) ->
                card = next
                repeat(2) { mainClock.advanceTimeByFrame() }
                assertCardHeight(height, next.title)
                val pixels = cardPixels()
                mainClock.advanceTimeBy(1_000)
                assertEquals(pixels, cardPixels(), "${next.title} was still changing")
            }
    }

    private fun ComposeUiTest.cardPixels(): List<Int> =
        onNodeWithTag(CARD).captureToImage().toPixelMap().buffer.toList()

    private fun ComposeUiTest.host(first: ScanStatusCardListModel = card, animationScale: Float = 1f) {
        card = first
        setContent {
            CompositionLocalProvider(
                LocalAnimationScale provides animationScale,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) { ScanCard(card, actionSink = { }, width = width) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.show(next: ScanStatusCardListModel) {
        card = next
        waitForIdle()
    }

    private fun ComposeUiTest.scrollBy(distance: Float) {
        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { scroll ->
            assertTrue(scroll(distance, 0f), "the shelf accepted the scroll")
        }
        waitForIdle()
    }

    private fun ComposeUiTest.left(name: String): Dp = onNodeWithText(name).getBoundsInRoot().left

    /** Without the space the card keeps around itself. */
    private fun ComposeUiTest.cardHeight(): Dp =
        onNodeWithTag(CARD).getBoundsInRoot().run { bottom - top } - 16.dp

    private fun ComposeUiTest.assertCardHeight(expected: Dp, message: String) =
        assertEquals(expected.value, cardHeight().value, 1f, message)
}
