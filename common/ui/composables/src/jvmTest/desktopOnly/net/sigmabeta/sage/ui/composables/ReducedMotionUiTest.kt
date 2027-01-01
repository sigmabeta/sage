package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Who asks for less motion, and what rows do then. */
@OptIn(ExperimentalTestApi::class)
class ReducedMotionUiTest {
    @Test
    fun motionIsReducedByTheAppOrTheSystem() {
        assertEquals(false, isReduced(appScale = 1f, systemScale = null))
        assertEquals(false, isReduced(appScale = 0.5f, systemScale = 2f))
        assertEquals(true, isReduced(appScale = 0f, systemScale = null))
        assertEquals(true, isReduced(appScale = 1f, systemScale = 0f))
    }

    @Test
    fun aRowSlidesToItsNewPlace() {
        val top = topOfTheFirstRowAfterAnInsert(appScale = 1f)
        assertTrue(top < ROW_HEIGHT, "still on its way: $top")
    }

    @Test
    fun aRowIsInItsNewPlaceAtOnceWithAnimationsOff() =
        assertEquals(ROW_HEIGHT, topOfTheFirstRowAfterAnInsert(appScale = 0f))

    private fun isReduced(appScale: Float, systemScale: Float?): Boolean? {
        var reduced: Boolean? = null
        val system = systemScale?.let { scale ->
            object : MotionDurationScale {
                override val scaleFactor = scale
            }
        }
        runComposeUiTest(ComposeUiTestConfig(effectContext = system ?: EmptyCoroutineContext)) {
            setContent {
                CompositionLocalProvider(LocalAnimationScale provides appScale) { reduced = isMotionReduced() }
            }
        }
        return reduced
    }

    /** Two frames after the insert: one to compose the new row and one to start moving the old. */
    private fun topOfTheFirstRowAfterAnInsert(appScale: Float): Dp {
        var rows by mutableStateOf(listOf("old"))
        var top = 0.dp
        runComposeUiTest {
            setContent {
                CompositionLocalProvider(LocalAnimationScale provides appScale) {
                    val state = rememberLazyListState()
                    LazyColumn(state = state, modifier = Modifier.size(200.dp)) {
                        items(rows, key = { it }) { row ->
                            Box(animatedRowModifier(state, row).size(200.dp, ROW_HEIGHT).testTag(row))
                        }
                    }
                }
            }
            waitForIdle()
            mainClock.autoAdvance = false
            rows = listOf("new", "old")
            repeat(2) { mainClock.advanceTimeByFrame() }
            top = onNodeWithTag("old").getBoundsInRoot().top
        }
        return top
    }

    private companion object {
        val ROW_HEIGHT = 50.dp
    }
}
