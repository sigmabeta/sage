package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.vector

private val SWIPE_REVEAL_PADDING = 24.dp

/** How long the owner has to take a removed row out of its list before the row comes back into place. */
private const val REMOVAL_WAIT_MS = 1_000L

/**
 * Wraps [content] so a right-to-left swipe removes it, invoking [onRemove] once, when the row
 * settles swiped away. Reveals an error-tinted panel with a remove icon behind the row as it slides. The row
 * paints an opaque background while swiping so the reveal only shows in the gap the row opens, not
 * through the (otherwise transparent) row content. [backgroundColor] is that opaque colour; it
 * defaults to the theme's surface, so pass the colour of whatever the row sits on if that differs.
 *
 * A row that returns to its list, for example through an Undo, is in place and can be removed again. So is a
 * row its owner still has a second after [onRemove]: it slides back. Key the rows of a list by id.
 *
 * Renders any [DismissibleListModel]'s inner content; a host that also reorders rows can nest it
 * around [DraggableListItem] (swipe outermost, drag handle within), mirroring how SAGE's
 * [net.sigmabeta.sage.ui.list.ReorderableScreen] supplies the drag handle.
 */
@Composable
fun SwipeToRemoveBox(
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    // Only the end-to-start anchor exists (enableDismissFromStartToEnd = false), so every dismissal
    // is a removal and nothing needs vetoing.
    // Not saved: a lazy list keeps a removed row's saved state for its id, and would show the row
    // swiped away when it is put back. Nor may a row rebuilt from saved state report its removal again.
    // The threshold depends on the density, so the state looks it up each time.
    val positionalThreshold by rememberUpdatedState(SwipeToDismissBoxDefaults.positionalThreshold)
    val dismissState = remember {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { distance -> positionalThreshold(distance) }
    }
    val swiping = dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
    // SwipeToDismissBox re-runs onDismiss whenever the callback's identity changes while the row is
    // settled away, so hand it one stable lambda that always calls the latest onRemove.
    val currentOnRemove by rememberUpdatedState(onRemove)
    var reported by remember { mutableStateOf(false) }
    val onDismiss = remember {
        { _: SwipeToDismissBoxValue ->
            if (!reported) {
                reported = true
                currentOnRemove()
            }
        }
    }
    // An Undo that is quicker than the list leaves the row composed, and nothing tells it that it may stay.
    // Only a row that has settled in place can be reported again, however it got there.
    LaunchedEffect(dismissState.settledValue) {
        if (dismissState.settledValue == SwipeToDismissBoxValue.Settled) {
            reported = false
        } else {
            delay(REMOVAL_WAIT_MS)
            dismissState.reset()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = { if (swiping) SwipeRemoveBackground() },
        modifier = modifier,
        onDismiss = onDismiss,
    ) {
        Box(
            modifier = if (swiping) Modifier.background(backgroundColor) else Modifier,
        ) {
            content()
        }
    }
}

/** The reveal behind a row being swiped away: an error-tinted panel with a remove icon. */
@Composable
private fun SwipeRemoveBackground() {
    Box(
        contentAlignment = Alignment.CenterEnd,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = SWIPE_REVEAL_PADDING),
    ) {
        Icon(
            imageVector = Icon.Clear.vector(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}
