package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.keyframes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TopBarSpecScalingTest {
    private val spring = SpringSpec<Float>(dampingRatio = 0.8f, stiffness = 400f, visibilityThreshold = 0.5f)
    private val tween = TweenSpec<Float>(durationMillis = 200, delay = 50, easing = LinearEasing)

    @Test
    fun `scale one returns the spec itself`() {
        assertSame(spring, spring.scaledBy(1f))
        assertSame(tween, tween.scaledBy(1f))
    }

    @Test
    fun `a spring keeps damping and threshold and takes stiffness over scale squared`() {
        val scaled = spring.scaledBy(2f) as SpringSpec<Float>
        assertEquals(0.8f, scaled.dampingRatio)
        assertEquals(0.5f, scaled.visibilityThreshold)
        assertEquals(100f, scaled.stiffness, 0.001f)
    }

    @Test
    fun `a spring at a tiny scale stays finite`() {
        val scaled = spring.scaledBy(0.0001f) as SpringSpec<Float>
        assertTrue(scaled.stiffness.isFinite() && scaled.stiffness > spring.stiffness)
    }

    @Test
    fun `a spring near scale zero is floored where a screen transition is`() {
        for (scale in listOf(0.05f, 0.0001f)) {
            val bar = (spring.scaledBy(scale) as SpringSpec<Float>).stiffness / spring.stiffness
            val slide = screenTransitionSpec(ScreenDirection.PUSH, scale, baseStiffness = 1f).slideStiffness
            assertEquals(slide, bar, slide * 0.001f, "scale $scale")
        }
    }

    @Test
    fun `a tween scales its duration and delay`() {
        val scaled = tween.scaledBy(2f) as TweenSpec<Float>
        assertEquals(400, scaled.durationMillis)
        assertEquals(100, scaled.delay)
        assertSame(LinearEasing, scaled.easing)
    }

    @Test
    fun `any other spec is left alone`() {
        val other: AnimationSpec<Float> = keyframes { durationMillis = 100 }
        assertSame(other, other.scaledBy(3f))
    }
}
