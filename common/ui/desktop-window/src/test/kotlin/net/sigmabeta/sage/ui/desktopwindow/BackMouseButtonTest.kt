package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Test

// The test API names only the first three buttons; the side buttons are the next two indices.
private val BackButton = MouseButton(3)
private val ForwardButton = MouseButton(4)

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class BackMouseButtonTest {
    private fun androidx.compose.ui.test.ComposeUiTest.countBacks(
        gesture: androidx.compose.ui.test.MouseInjectionScope.() -> Unit,
    ): Int {
        var backs = 0
        setContent { Box(Modifier.fillMaxSize().backMouseButton { backs++ }) }
        onRoot().performMouseInput(gesture)
        waitForIdle()
        return backs
    }

    @Test
    fun `a press fires once however many pointer events arrive while it is held`() = runComposeUiTest {
        val backs = countBacks {
            moveTo(Offset(10f, 10f))
            press(BackButton)
            moveBy(Offset(5f, 0f))
            moveBy(Offset(5f, 0f))
            moveBy(Offset(5f, 0f))
            release(BackButton)
        }

        assertEquals(1, backs)
    }

    @Test
    fun `each press fires again`() = runComposeUiTest {
        val backs = countBacks {
            moveTo(Offset(10f, 10f))
            repeat(2) {
                press(BackButton)
                release(BackButton)
            }
        }

        assertEquals(2, backs)
    }

    @Test
    fun `primary, secondary and forward buttons do not fire`() = runComposeUiTest {
        val backs = countBacks {
            moveTo(Offset(10f, 10f))
            for (button in listOf(MouseButton.Primary, MouseButton.Secondary, ForwardButton)) {
                press(button)
                release(button)
            }
        }

        assertEquals(0, backs)
    }
}
