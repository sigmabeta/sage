package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.sigmabeta.sage.storage.common.Storage
import kotlin.math.roundToInt

/**
 * A [WindowState] whose size survives process death: the window opens at the size it was closed
 * with, read from [storage] before the platform window is created.
 *
 * Restoring has to happen at construction rather than from an effect: [androidx.compose.ui.window.Window]
 * applies the state while it builds the AWT window, so a later write would show [defaultSize] for a
 * frame and then jump. That read is synchronous because the desktop `Storage` seeds its flows from
 * its file in its constructor.
 *
 * Sizes are stored as whole dp in an `Int` under [keys]. The position is deliberately left to the
 * platform: window managers own it, and Wayland clients cannot set one at all.
 *
 * Only a floating window is saved, see [persistableSize]. Saves wait for the size to settle for
 * [debounceMs], so dragging an edge is one write instead of one per pixel.
 */
@Composable
fun rememberPersistedWindowState(
    storage: Storage,
    defaultSize: DpSize,
    keys: WindowSizeKeys = WindowSizeKeys.Default,
    debounceMs: Long = DEFAULT_SIZE_PERSIST_DEBOUNCE_MS,
): WindowState {
    val state = remember(storage) { restoredWindowState(storage, defaultSize, keys) }

    LaunchedEffect(state, storage, keys) {
        // A new size supersedes a pending save, so a drag is one write once it settles.
        snapshotFlow { state.persistableSize() }
            .filterNotNull()
            .collectLatest { size ->
                delay(debounceMs)
                storage.saveInt(keys.width, size.width.value.roundToInt())
                storage.saveInt(keys.height, size.height.value.roundToInt())
            }
    }

    return state
}

/** The state a fresh launch starts from; see [rememberPersistedWindowState]. */
fun restoredWindowState(
    storage: Storage,
    defaultSize: DpSize,
    keys: WindowSizeKeys = WindowSizeKeys.Default,
): WindowState = windowStateFor(
    width = runBlocking { storage.savedIntFlow(keys.width).first() },
    height = runBlocking { storage.savedIntFlow(keys.height).first() },
    defaultSize = defaultSize,
)

/**
 * A window of the stored size when both dimensions are usable, and of [defaultSize] otherwise:
 * nothing stored yet, a half-written pair, or a value no window could have (zero or less).
 */
fun windowStateFor(width: Int?, height: Int?, defaultSize: DpSize): WindowState {
    val hasUsableSize = width != null && height != null && width > 0 && height > 0
    val size = if (hasUsableSize) DpSize(width.dp, height.dp) else defaultSize

    return WindowState(size = size, position = WindowPosition.PlatformDefault)
}

/**
 * The size worth saving right now, or `null` when the window is not showing a size the user chose.
 *
 * A maximized or fullscreen window reports the bounds of the screen it covers, and a minimized one
 * reports whatever the platform does with its window, so saving those would reopen the next launch
 * as a floating window sized like the whole display. A size that is unknown, or that rounds to zero
 * or less in either dimension, is not a size a window can open at.
 */
fun WindowState.persistableSize(): DpSize? {
    val floatingSize = size
    val isFloating = placement == WindowPlacement.Floating && !isMinimized
    val isUsable = floatingSize.isSpecified &&
        floatingSize.width.value.roundToInt() > 0 &&
        floatingSize.height.value.roundToInt() > 0

    return if (isFloating && isUsable) floatingSize else null
}

/** How long a size must hold still before it is saved. */
const val DEFAULT_SIZE_PERSIST_DEBOUNCE_MS = 500L
