package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass

private const val DEFAULT_LIST_FRACTION = 0.45f
private val DEFAULT_LIST_MIN_WIDTH = 360.dp
private val DEFAULT_LIST_MAX_WIDTH = 520.dp
private val DIVIDER_WIDTH = 1.dp
private val PLACEHOLDER_PADDING = 24.dp

/**
 * The layout decision for a [WidthClass]: whether list and detail sit side by side, and the spec
 * for the list pane's width within the available width.
 *
 * Returned by [listDetailLayoutFor]. [listWidthFor] is pure so the width arithmetic can be tested
 * without composition.
 */
data class ListDetailLayoutSpec(
    /** True when the list and detail are shown side by side; false when only the list is composed. */
    val twoPane: Boolean,
    val listFraction: Float,
    val listMinWidth: Dp,
    val listMaxWidth: Dp,
) {
    /**
     * The width of the list pane within [availableWidth]: [listFraction] of it, clamped between
     * [listMinWidth] and [listMaxWidth]. Zero or negative available widths give `0.dp`.
     */
    fun listWidthFor(availableWidth: Dp): Dp {
        if (availableWidth <= 0.dp) return 0.dp
        val lower = minOf(listMinWidth, listMaxWidth)
        val upper = maxOf(listMinWidth, listMaxWidth)
        return (availableWidth * listFraction).coerceIn(lower, upper)
    }
}

/**
 * The pure decision for [ListDetailLayout]: side by side only at [WidthClass.EXPANDED]; below it
 * only the list is composed. The list pane takes [listFraction] of the available width, clamped to
 * [listMinWidth]..[listMaxWidth].
 */
fun listDetailLayoutFor(
    widthClass: WidthClass,
    listFraction: Float = DEFAULT_LIST_FRACTION,
    listMinWidth: Dp = DEFAULT_LIST_MIN_WIDTH,
    listMaxWidth: Dp = DEFAULT_LIST_MAX_WIDTH,
): ListDetailLayoutSpec = ListDetailLayoutSpec(
    twoPane = widthClass == WidthClass.EXPANDED,
    listFraction = listFraction,
    listMinWidth = listMinWidth,
    listMaxWidth = listMaxWidth,
)

/**
 * Shows a list beside its detail on wide windows.
 *
 * At [WidthClass.EXPANDED] both panes are composed in a row: the list pane, a 1dp
 * `outlineVariant` vertical divider and the detail pane filling the rest. The list pane takes
 * [listFraction] of the available width, clamped to [listMinWidth]..[listMaxWidth]. Below
 * `EXPANDED` only [list] is composed; [detail] is not composed at all.
 *
 * Both panes fill the height and sit directly on the surface with no elevation or pane background.
 * Traversal is list first, then detail, and each pane scrolls on its own. The list pane pads the
 * start horizontal window inset (both horizontal insets below `EXPANDED`); the detail pane pads the
 * end inset. The layout owns those side insets, so it clears [LocalListSideInsets] for the slot
 * content.
 */
@Composable
fun ListDetailLayout(
    widthClass: WidthClass,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    listFraction: Float = DEFAULT_LIST_FRACTION,
    listMinWidth: Dp = DEFAULT_LIST_MIN_WIDTH,
    listMaxWidth: Dp = DEFAULT_LIST_MAX_WIDTH,
) {
    val spec = listDetailLayoutFor(
        widthClass = widthClass,
        listFraction = listFraction,
        listMinWidth = listMinWidth,
        listMaxWidth = listMaxWidth,
    )
    if (!spec.twoPane) {
        SinglePane(modifier = modifier, insetSides = WindowInsetsSides.Horizontal, content = list)
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val listWidth = spec.listWidthFor(maxWidth)
        Row(Modifier.fillMaxSize()) {
            ListPane(
                modifier = Modifier
                    .width(listWidth)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)),
                content = list,
            )
            VerticalDivider(
                modifier = Modifier.fillMaxHeight(),
                thickness = DIVIDER_WIDTH,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            ListPane(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End)),
                content = detail,
            )
        }
    }
}

@Composable
private fun SinglePane(
    modifier: Modifier,
    insetSides: WindowInsetsSides,
    content: @Composable () -> Unit,
) {
    ListPane(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
        content = content,
    )
}

@Composable
private fun ListPane(modifier: Modifier, content: @Composable () -> Unit) {
    // The layout applies the pane's horizontal window insets itself; a nested list screen must not
    // add the nav scaffold's side insets a second time.
    CompositionLocalProvider(LocalListSideInsets provides WindowInsets(0, 0, 0, 0)) {
        Box(modifier = modifier) {
            content()
        }
    }
}

/**
 * Placeholder for an empty detail pane: [text] centred in the available space in `bodyLarge`,
 * `outline` colour, with 24dp padding.
 */
@Composable
fun DetailPlaceholder(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(PLACEHOLDER_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center,
        )
    }
}
