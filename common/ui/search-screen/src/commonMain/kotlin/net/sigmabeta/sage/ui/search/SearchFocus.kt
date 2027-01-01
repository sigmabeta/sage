package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.toSize

/*
 * The search box lies over the grid, so a search for the nearest control below the box passes the grid by, and one
 * above a row may find the box's back button, or nothing. These give Down and Up their way between the two. They
 * hear a key after the focused control and before whatever moves the focus by default, on a D-pad too.
 */

/**
 * For the search box: Down goes to the first of [rows] that begins below the box, or else to one that reaches
 * there. With none that takes the focus, the key is left alone.
 */
internal fun Modifier.leadDownTo(rows: FocusRequester): Modifier = onKeyEvent { event ->
    event.isPlainPress(Key.DirectionDown) &&
        (rows.requestFocus(FocusDirection.Down) || rows.requestFocus(FocusDirection.Enter))
}

/**
 * For the grid, which [rows] then stands for: Up goes to [field] when no row above takes the focus. The focus
 * enters the grid [top] pixels down, past the rows that are scrolled behind the box.
 */
@Composable
internal fun Modifier.leadUpTo(field: FocusRequester, rows: FocusRequester, top: Float): Modifier {
    val focusManager = LocalFocusManager.current
    var size by remember { mutableStateOf(Size.Zero) }
    return this
        .onKeyEvent { event ->
            event.isPlainPress(Key.DirectionUp) &&
                (focusManager.moveFocus(FocusDirection.Up) || field.requestFocus(FocusDirection.Up))
        }
        .onSizeChanged { size = it.toSize() }
        .focusRequester(rows)
        .focusProperties {
            focusRect = Rect(0f, top, size.width, size.height.coerceAtLeast(top))
            onExit = { if (requestedFocusDirection == FocusDirection.Up) field.requestFocus(FocusDirection.Up) }
        }
        .focusGroup()
}

private fun KeyEvent.isPlainPress(key: Key): Boolean =
    type == KeyEventType.KeyDown && this.key == key &&
        !isAltPressed && !isCtrlPressed && !isMetaPressed && !isShiftPressed

/** Brings a focused row into the part of the grid below the search box, [top] pixels down, as [platform] would. */
internal class BelowSearchBarSpec(private val top: Float, private val platform: BringIntoViewSpec) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        platform.calculateScrollDistance(offset - top, size, containerSize - top)
}
