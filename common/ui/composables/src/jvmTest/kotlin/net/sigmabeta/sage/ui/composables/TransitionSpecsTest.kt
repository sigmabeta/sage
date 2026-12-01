package net.sigmabeta.sage.ui.composables

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransitionSpecsTest {
    private data class PushPopCase(
        val scale: Float,
        val fadeIn: Int,
        val fadeOut: Int,
        val stiffness: Float,
    )

    // Literals worked out by hand: 220 and 140 ms stretch linearly; the spring's stiffness
    // (400 at scale 1) divides by the scale squared. Scale 0 clamps to 0.01, so it is near-instant
    // (1 ms floor on the fades) instead of dividing by zero.
    private val pushPopTable = listOf(
        PushPopCase(scale = 0f, fadeIn = 1, fadeOut = 1, stiffness = 4_000_000f),
        PushPopCase(scale = 0.5f, fadeIn = 110, fadeOut = 70, stiffness = 1_600f),
        PushPopCase(scale = 1f, fadeIn = 220, fadeOut = 140, stiffness = 400f),
        PushPopCase(scale = 10f, fadeIn = 2_200, fadeOut = 1_400, stiffness = 4f),
    )

    @Test
    fun pushPopScalesFadesAndSpring() {
        pushPopTable.forEach { case ->
            val spec = screenTransitionSpec(ScreenDirection.PUSH, case.scale)
            assertEquals(case.fadeIn, spec.fadeInMillis, "fade in at ${case.scale}")
            assertEquals(case.fadeOut, spec.fadeOutMillis, "fade out at ${case.scale}")
            assertEquals(case.stiffness, spec.slideStiffness, case.stiffness * 1e-5f, "stiffness at ${case.scale}")
        }
    }

    @Test
    fun pushPopDirectionsAreOpposite() {
        assertEquals(false, screenTransitionSpec(ScreenDirection.PUSH, 1f).enterFromStart)
        assertEquals(true, screenTransitionSpec(ScreenDirection.POP, 1f).enterFromStart)
    }

    @Test
    fun pushPopKeepsTheAuthoredDefaultsAtScaleOne() {
        val spec = screenTransitionSpec(ScreenDirection.PUSH, 1f)
        assertEquals(BASE_FADE_IN_MILLIS, spec.fadeInMillis)
        assertEquals(BASE_FADE_OUT_MILLIS, spec.fadeOutMillis)
        assertEquals(220, spec.fadeInMillis)
        assertEquals(140, spec.fadeOutMillis)
    }

    @Test
    fun pushPopBasesAreParameters() {
        val spec = screenTransitionSpec(
            direction = ScreenDirection.PUSH,
            scale = 2f,
            baseFadeInMillis = 100,
            baseFadeOutMillis = 50,
            baseStiffness = 100f,
        )
        assertEquals(200, spec.fadeInMillis)
        assertEquals(100, spec.fadeOutMillis)
        assertEquals(25f, spec.slideStiffness, 1e-4f)
    }

    @Test
    fun negativeScaleIsTreatedAsZero() {
        assertEquals(
            screenTransitionSpec(ScreenDirection.PUSH, 0f),
            screenTransitionSpec(ScreenDirection.PUSH, -3f),
        )
    }

    private data class TabCase(val scale: Float, val millis: Int)

    private val tabTable = listOf(
        TabCase(0f, 1),
        TabCase(0.5f, 105),
        TabCase(1f, 210),
        TabCase(10f, 2_100),
    )

    @Test
    fun tabSwitchScalesDuration() {
        tabTable.forEach { case ->
            val spec = tabSwitchSpec(TabSwitchDirection.FROM_START, case.scale)
            assertEquals(case.millis, spec.durationMillis, "duration at ${case.scale}")
        }
    }

    @Test
    fun tabSwitchKeepsTheAuthoredMaxSlide() {
        assertEquals(400.dp, tabSwitchSpec(TabSwitchDirection.FROM_START, 1f).maxExitSlide)
        assertEquals(
            120.dp,
            tabSwitchSpec(TabSwitchDirection.FROM_START, 1f, maxExitSlide = 120.dp).maxExitSlide,
        )
    }

    @Test
    fun tabSwitchDirectionFollowsIndexOrderWhenAsked() {
        assertEquals(TabSwitchDirection.FROM_END, tabSwitchDirection(initialIndex = 0, targetIndex = 2, followIndexOrder = true))
        assertEquals(TabSwitchDirection.FROM_START, tabSwitchDirection(initialIndex = 2, targetIndex = 0, followIndexOrder = true))
        assertEquals(TabSwitchDirection.FROM_START, tabSwitchDirection(initialIndex = 1, targetIndex = 1, followIndexOrder = true))
    }

    @Test
    fun tabSwitchDirectionIsFixedByDefault() {
        assertEquals(TabSwitchDirection.FROM_START, tabSwitchDirection(initialIndex = 0, targetIndex = 2, followIndexOrder = false))
        assertEquals(TabSwitchDirection.FROM_START, tabSwitchDirection(initialIndex = 2, targetIndex = 0, followIndexOrder = false))
    }

    @Test
    fun slideOffsetsPointOppositeWaysForPushAndPop() {
        val push = screenTransitionSpec(ScreenDirection.PUSH, 1f)
        val pop = screenTransitionSpec(ScreenDirection.POP, 1f)
        assertEquals(300, push.enterOffsetX(300))
        assertEquals(-300, push.exitOffsetX(300))
        assertEquals(-300, pop.enterOffsetX(300))
        assertEquals(300, pop.exitOffsetX(300))
        assertTrue(push.enterOffsetX(1) == -pop.enterOffsetX(1))
    }

    @Test
    fun tabExitSlideIsCappedByTheHeight() {
        assertEquals(400, tabExitOffsetY(fullHeight = 1_000, maxSlidePx = 400))
        assertEquals(250, tabExitOffsetY(fullHeight = 250, maxSlidePx = 400))
    }
}
