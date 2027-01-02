package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.LabelRow
import net.sigmabeta.sage.ui.vector

/** The test tag of the controls below or beside the images. */
const val IMAGE_COMPARE_CONTROLS_TAG = "sage.imageCompare.controls"

/** The controls, which never lie over the images. They take at least the room [arrangement] gives them. */
@Composable
internal fun CompareControls(
    state: ImageCompareState,
    text: ImageCompareText,
    labels: ImmutableList<ImageCardLabel>,
    arrangement: CompareArrangement,
    modifier: Modifier,
) {
    val isAtSide = arrangement == CompareArrangement.SIDE
    val sides = if (isAtSide) WindowInsetsSides.End else WindowInsetsSides.Horizontal
    val room = if (isAtSide) {
        Modifier.width(arrangement.controls).fillMaxHeight()
    } else {
        Modifier.fillMaxWidth().heightIn(min = arrangement.controls)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = CONTROLS_ELEVATION,
        modifier = modifier.testTag(IMAGE_COMPARE_CONTROLS_TAG),
    ) {
        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Bottom))
                .then(room),
        ) {
            LabelRow(labels, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (arrangement == CompareArrangement.WIDE) {
                ControlLine {
                    ChangeButtons(state, text)
                    MoveButtons(state, text)
                }
            } else {
                ControlLine { ChangeButtons(state, text) }
                ControlLine { MoveButtons(state, text) }
            }
        }
    }
}

@Composable
private fun ControlLine(content: @Composable RowScope.() -> Unit) = Row(
    horizontalArrangement = Arrangement.Center,
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    content = content,
)

@Composable
private fun RowScope.ChangeButtons(state: ImageCompareState, text: ImageCompareText) {
    Choice(text.highlight, state.isHighlightOn, state.canShowChanges, state::toggleHighlight)
    Choice(text.zoomToChange, state.isZoomed, state.canShowChanges, state::zoomToChange)
}

@Composable
private fun RowScope.MoveButtons(state: ImageCompareState, text: ImageCompareText) {
    val item = state.currentItem
    IconButton(onClick = state::goBack, enabled = state.canGoBack) {
        Icon(Icon.SkipPrevious.vector(), contentDescription = text.previous)
    }
    for (show in CompareShow.entries) {
        val name = when (show) {
            CompareShow.BEFORE -> text.before
            CompareShow.AFTER -> text.after
            CompareShow.BOTH -> text.both
        }
        val isShown = item != null && state.shown == show
        Choice(name, isShown, isEnabled = item?.isOfTwo == true || isShown) { state.show(show) }
    }
    IconButton(onClick = state::goForward, enabled = state.canGoForward) {
        Icon(Icon.SkipNext.vector(), contentDescription = text.next)
    }
}

@Composable
private fun RowScope.Choice(name: String, isOn: Boolean, isEnabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.weight(1f, fill = false)) {
        TextButton(onClick, Modifier.semantics { selected = isOn }, isEnabled) { Text(name, maxLines = 1) }
    }
}

private val CONTROLS_ELEVATION = 4.dp
