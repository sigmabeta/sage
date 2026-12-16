package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ListInsetsTest {
    private val navigationBars = WindowInsets(bottom = 40.dp)
    private val density = Density(1f)

    @Test
    fun `with nothing consumed the navigation bar bottom inset is unchanged`() {
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = WindowInsets(0, 0, 0, 0),
            density = density,
        )
        assertEquals(40.dp, result)
    }

    @Test
    fun `a consumed bottom inset is removed from the navigation bar bottom inset`() {
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = WindowInsets(bottom = 40.dp),
            density = density,
        )
        assertEquals(0.dp, result)
    }

    @Test
    fun `a partial bottom consumption leaves the rest of the navigation bar inset`() {
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = WindowInsets(bottom = 24.dp),
            density = density,
        )
        assertEquals(16.dp, result)
    }

    @Test
    fun `consumption beyond the navigation bar bottom clamps to zero`() {
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = WindowInsets(bottom = 300.dp),
            density = density,
        )
        assertEquals(0.dp, result)
    }

    @Test
    fun `consumption on other edges leaves the navigation bar bottom inset unchanged`() {
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = WindowInsets(left = 12.dp, top = 24.dp, right = 8.dp),
            density = density,
        )
        assertEquals(40.dp, result)
    }

    @Test
    fun `a consuming parent drops the bottom inset a child reports`() = runComposeUiTest {
        var reported: WindowInsets? = null
        setContent {
            val tracker = rememberConsumedWindowInsets()
            Box(Modifier.consumeWindowInsets(WindowInsets(bottom = 40.dp))) {
                Box(Modifier.then(tracker.modifier)) {
                    SideEffect { reported = tracker.insets }
                }
            }
        }
        waitForIdle()
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = checkNotNull(reported),
            density = density,
        )
        assertEquals(0.dp, result)
    }

    @Test
    fun `without a consuming parent a child reports no consumed insets`() = runComposeUiTest {
        var reported: WindowInsets? = null
        setContent {
            val tracker = rememberConsumedWindowInsets()
            Box(Modifier.then(tracker.modifier)) {
                SideEffect { reported = tracker.insets }
            }
        }
        waitForIdle()
        val result = navigationBarBottomInset(
            navigationBars = navigationBars,
            consumed = checkNotNull(reported),
            density = density,
        )
        assertEquals(40.dp, result)
    }
}
