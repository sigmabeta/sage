package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class TransitionsUiTest {
    private var page by mutableStateOf(0)
    private var direction by mutableStateOf(ScreenDirection.PUSH)
    private var tabDirection by mutableStateOf(TabSwitchDirection.FROM_START)
    private var scale by mutableStateOf(1f)

    private fun ComposeUiTest.pushPopHost() {
        mainClock.autoAdvance = false
        setContent {
            Box(Modifier.width(400.dp).height(800.dp)) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = { screenTransition(direction, scale) },
                ) { Box(Modifier.fillMaxSize().testTag("page-$it")) }
            }
        }
    }

    private fun ComposeUiTest.tabHost() {
        mainClock.autoAdvance = false
        setContent {
            val density = LocalDensity.current
            Box(Modifier.width(400.dp).height(800.dp)) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        tabSwitchTransition(tabSwitchSpec(tabDirection, scale), density)
                    },
                ) { Box(Modifier.fillMaxSize().testTag("page-$it")) }
            }
        }
    }

    private fun ComposeUiTest.left(page: Int) =
        onNodeWithTag("page-$page").fetchSemanticsNode().positionInRoot.x

    private fun ComposeUiTest.move(to: Int, millis: Long = 60) {
        page = to
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(millis)
    }

    @Test
    fun pushSlidesTheNewScreenInFromTheEnd() = runComposeUiTest {
        pushPopHost()
        direction = ScreenDirection.PUSH
        move(to = 1)
        assertTrue(left(1) > 0f, "incoming screen is still right of the start edge: ${left(1)}")
        assertTrue(left(0) < 0f, "outgoing screen has moved toward the start: ${left(0)}")
    }

    @Test
    fun popSlidesTheNewScreenInFromTheStart() = runComposeUiTest {
        pushPopHost()
        direction = ScreenDirection.POP
        move(to = 1)
        assertTrue(left(1) < 0f, "incoming screen is still left of the start edge: ${left(1)}")
        assertTrue(left(0) > 0f, "outgoing screen has moved toward the end: ${left(0)}")
    }

    @Test
    fun tabSwitchEntersFromTheStartByDefault() = runComposeUiTest {
        tabHost()
        tabDirection = tabSwitchDirection(initialIndex = 0, targetIndex = 2, followIndexOrder = false)
        move(to = 2)
        assertTrue(left(2) < 0f, "incoming tab enters from the start: ${left(2)}")
    }

    @Test
    fun tabSwitchFollowsIndexOrder() = runComposeUiTest {
        tabHost()
        page = 1
        mainClock.advanceTimeBy(1_000)

        tabDirection = tabSwitchDirection(initialIndex = 1, targetIndex = 2, followIndexOrder = true)
        move(to = 2)
        assertTrue(left(2) > 0f, "a later tab enters from the end: ${left(2)}")
        mainClock.advanceTimeBy(1_000)

        tabDirection = tabSwitchDirection(initialIndex = 2, targetIndex = 0, followIndexOrder = true)
        move(to = 0)
        assertTrue(left(0) < 0f, "an earlier tab enters from the start: ${left(0)}")
    }

    @Test
    fun tabSwitchDurationScales() = runComposeUiTest {
        tabHost()
        scale = 1f
        move(to = 1, millis = 400)
        onNodeWithTag("page-0").assertDoesNotExistNow()

        scale = 4f
        move(to = 2, millis = 400)
        onNodeWithTag("page-1").assertExists()
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag("page-1").assertDoesNotExistNow()
    }

    @Test
    fun tabSwitchAtScaleZeroIsInstant() = runComposeUiTest {
        tabHost()
        scale = 0f
        move(to = 1, millis = 50)
        onNodeWithTag("page-0").assertDoesNotExistNow()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistNow() = assertDoesNotExist()
}
