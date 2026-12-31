@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewerErrorUiTest {
    private var retries = 0
    private val failed = DecoderState.Failed(IllegalStateException("broken")) { retries++ }

    @Test
    fun `the error shows the app's text and retries from the button or the page`() = runComposeUiTest {
        showViewer { ViewerError(failed, message = "Kaputt", retryLabel = "Nochmal") }

        onNodeWithText("Kaputt").assertIsDisplayed()
        onNodeWithText("Nochmal").performClick()
        assertEquals(1, retries)
        onNodeWithTag(VIEWPORT).performTouchInput { click(Offset(5f, height / 2f)) }
        assertEquals(2, retries)
    }

    @Test
    fun `an app's own button joins Retry and the page itself can be left inert`() = runComposeUiTest {
        var skips = 0
        showViewer {
            ViewerError(failed, message = "Kaputt", retryLabel = "Nochmal", retryOnPageTap = false) { focus ->
                Button(onClick = { skips++ }, modifier = focus) { Text("Weiter") }
            }
        }

        onNodeWithTag(VIEWPORT).performTouchInput { click(Offset(5f, height / 2f)) }
        assertEquals(0, retries, "a tap beside the buttons retried")
        onNodeWithText("Weiter").performClick()
        assertEquals(1, skips)
        onNodeWithText("Nochmal").performClick()
        assertEquals(1, retries)
    }
}
