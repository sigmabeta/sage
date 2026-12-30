package net.sigmabeta.sage.ui.composables

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.CLEAR_START
import net.sigmabeta.sage.ui.composables.RowArrowsHost.Companion.NEXT_X
import kotlin.test.Test

/**
 * A row arrow press whose release never arrives: the next event is a move with the primary button up. Compose
 * sends a release of its own when no button is left down, so the secondary button is held throughout. The
 * shared test input always sends the release, so these events go straight to the scene.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class RowArrowMissedReleaseTest {
    @Test
    fun `a move with the primary button already up does not click`() = pressThen(PointerEventType.Move) { row ->
        row.assertStart(0, 16f, "the row did not step")
    }

    @Test
    fun `the same events with a release do click`() = pressThen(PointerEventType.Release) { row ->
        row.assertStart(3, CLEAR_START, "the row stepped")
    }

    private fun pressThen(last: PointerEventType, check: (RowArrowsHost) -> Unit) = runSkikoComposeUiTest {
        val row = RowArrowsHost(this, count = 12)
        row.show()
        val next = row.at(NEXT_X)
        fun send(type: PointerEventType, primary: Boolean, secondary: Boolean, button: PointerButton? = null) {
            scene.sendPointerEvent(
                eventType = type,
                position = next,
                buttons = PointerButtons(isPrimaryPressed = primary, isSecondaryPressed = secondary),
                button = button,
            )
            row.settle()
        }
        send(PointerEventType.Move, primary = false, secondary = false)
        send(PointerEventType.Press, primary = true, secondary = false, PointerButton.Primary)
        send(PointerEventType.Press, primary = true, secondary = true, PointerButton.Secondary)
        send(last, primary = false, secondary = true, PointerButton.Primary.takeIf { last == PointerEventType.Release })
        check(row)
    }
}
