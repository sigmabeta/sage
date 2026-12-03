package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import me.saket.telephoto.zoomable.HardwareShortcutDetector
import me.saket.telephoto.zoomable.HardwareShortcutDetector.ShortcutEvent
import kotlin.math.abs

/**
 * The strip's mouse and keyboard zoom shortcuts. Telephoto's default zooms only with alt and the
 * mouse wheel; this also zooms with ctrl or cmd and the wheel, as desktop apps usually do, and
 * otherwise behaves like the default.
 */
internal object PageStripShortcutDetector : HardwareShortcutDetector {
    override fun detectKey(event: KeyEvent): ShortcutEvent? = HardwareShortcutDetector.Default.detectKey(event)

    override fun detectScroll(event: PointerEvent): ShortcutEvent? {
        val modifiers = event.keyboardModifiers
        return if (modifiers.isCtrlPressed || modifiers.isMetaPressed) {
            wheelZoom(event)
        } else {
            HardwareShortcutDetector.Default.detectScroll(event)
        }
    }

    private fun wheelZoom(event: PointerEvent): ShortcutEvent? {
        val scrolled = event.changes.fold(Offset.Zero) { total, change -> total + change.scrollDelta }
        return if (scrolled.y == 0f) {
            null
        } else {
            ShortcutEvent.Zoom(
                direction = if (scrolled.y < 0f) ShortcutEvent.ZoomDirection.In else ShortcutEvent.ZoomDirection.Out,
                // The same rate as telephoto's alt+wheel zoom.
                zoomFactor = WHEEL_ZOOM_PER_NOTCH * abs(scrolled.y),
                centroid = event.changes.first().position,
            )
        }
    }

    private const val WHEEL_ZOOM_PER_NOTCH = 0.1f
}
