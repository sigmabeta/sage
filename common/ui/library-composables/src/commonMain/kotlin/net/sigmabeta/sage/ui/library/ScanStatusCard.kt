package net.sigmabeta.sage.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.library.screens.ScanStatusDetail
import net.sigmabeta.sage.ui.composables.Content
import kotlin.math.ceil

/**
 * Renders [ScanStatusCardListModel] as a bounded two-column card. Left: coarse status + the file
 * currently being read (scanning only). Right: a vertically scrolling list of the supplied detail
 * rows (live changes / final summary) or a wrapping failure message. The columns are equally wide, except that live
 * changes take up to two thirds of the card once there are any, and nearer half on a narrow card or in large text. The
 * background colour animates to a success/error tint when the scan finishes.
 *
 * A tap outside the rows sends [ScanStatusCardListModel.openAction]. With a
 * [ScanStatusCardListModel.dismissAction] a tap anywhere sends that instead, on a row too.
 */
@Composable
fun ScanStatusCard(
    model: ScanStatusCardListModel,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
) {
    val containerTarget = when (model.status) {
        ScanCardStatus.SCANNING -> MaterialTheme.colorScheme.surfaceContainer
        ScanCardStatus.COMPLETE -> MaterialTheme.colorScheme.tertiaryContainer
        ScanCardStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (model.status) {
        ScanCardStatus.SCANNING -> MaterialTheme.colorScheme.onSurface
        ScanCardStatus.COMPLETE -> MaterialTheme.colorScheme.onTertiaryContainer
        ScanCardStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
    }
    val containerColor by animateColorAsState(targetValue = containerTarget, label = "ScanStatusCard.containerColor")

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(padding)
            .padding(top = CARD_TOP_PADDING),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(CARD_CORNER_RADIUS),
            color = containerColor,
            modifier = Modifier
                .widthIn(max = CARD_MAX_WIDTH)
                .fillMaxWidth()
                .height(CARD_HEIGHT),
        ) {
            CardColumns(model = model, contentColor = contentColor, actionSink = actionSink)
        }
    }
}

/** The two columns, which together are the card's tap target and, for a screen reader, one stop beside the rows. */
@Composable
private fun CardColumns(model: ScanStatusCardListModel, contentColor: Color, actionSink: ActionSink) {
    val dismissAction = model.dismissAction
    val cardAction = dismissAction ?: model.openAction
    // Once the scan has settled a tap anywhere dismisses the card, so its summary rows do that too. Until then the
    // rows keep their own taps.
    val rowSink = if (dismissAction == null) actionSink else ActionSink { actionSink.sendAction(dismissAction) }
    val rowModifier = if (dismissAction == null) {
        Modifier
    } else {
        // Over the row's own label, as the tap isn't the row's own either.
        Modifier.semantics { onClick(label = model.clickLabel, action = null) }
    }

    val hasEntries = model.hasEntries()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (cardAction == null) {
                    Modifier
                } else {
                    Modifier.clickable(onClickLabel = model.clickLabel, role = Role.Button) {
                        actionSink.sendAction(cardAction)
                    }
                },
            )
            .padding(CARD_PADDING),
    ) {
        val statusModifier = if (hasEntries) {
            Modifier.width(statusWidthBesideEntries(model.statusLabel, maxWidth))
        } else {
            null
        }
        Row(modifier = Modifier.fillMaxSize()) {
            StatusColumn(
                model = model,
                contentColor = contentColor,
                headingMaxLines = if (hasEntries) NARROW_HEADING_MAX_LINES else HEADING_MAX_LINES,
                modifier = (statusModifier ?: Modifier.weight(1f))
                    .fillMaxHeight()
                    .padding(end = COLUMN_GAP),
            )
            DetailColumn(
                detail = model.detail,
                contentColor = contentColor,
                actionSink = rowSink,
                rowModifier = rowModifier,
            )
        }
    }
}

/** Whether the card lists what a running scan changed. Their names are long, unlike a finished scan's counts. */
private fun ScanStatusCardListModel.hasEntries(): Boolean =
    status == ScanCardStatus.SCANNING && (detail as? ScanStatusDetail.Rows)?.items?.isNotEmpty() == true

/**
 * The status column's width beside entries, its gap included: a third of the [columnsWidth], so that the names get the
 * rest. It is more where the longest word of the [heading] needs it, on a narrow card or in large text, but never more
 * than the half it has without entries.
 */
@Composable
private fun statusWidthBesideEntries(heading: String, columnsWidth: Dp): Dp {
    // Measured, as Android scales large text less than small text: no other size grows by the heading's factor.
    val longestWord = rememberTextMeasurer()
        .measure(heading, MaterialTheme.typography.titleLarge)
        .multiParagraph.intrinsics.minIntrinsicWidth
    val wordWidth = with(LocalDensity.current) { ceil(longestWord).toDp() }
    return max(columnsWidth * NARROW_STATUS_FRACTION, max(wordWidth, NARROW_HEADING_MIN_WIDTH) + COLUMN_GAP)
        .coerceAtMost(columnsWidth / 2)
}

@Composable
private fun StatusColumn(
    model: ScanStatusCardListModel,
    contentColor: Color,
    headingMaxLines: Int,
    modifier: Modifier,
) {
    Column(
        modifier = modifier,
        // Anchor the status + file to the bottom of the fixed-height card.
        verticalArrangement = Arrangement.Bottom,
    ) {
        // Animate only on a status change; the (much more frequent) file updates recompose in
        // place, so they tick without re-running the enter/exit transition.
        AnimatedContent(
            targetState = model.statusLabel,
            label = "ScanStatusCard.statusText",
        ) { label ->
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleLarge,
                    color = contentColor,
                    maxLines = headingMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                // Folder above file: the coarser "where" over the faster-moving "what".
                val folder = model.currentFolder
                if (folder != null) {
                    Spacer(modifier = Modifier.height(CURRENT_FILE_GAP))
                    Text(
                        text = folder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val file = model.currentFile
                if (file != null) {
                    Spacer(modifier = Modifier.height(CURRENT_FILE_GAP))
                    Text(
                        text = file,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.DetailColumn(
    detail: ScanStatusDetail,
    contentColor: Color,
    actionSink: ActionSink,
    rowModifier: Modifier,
) {
    val columnModifier = Modifier
        .weight(1f)
        .fillMaxHeight()
    when (detail) {
        is ScanStatusDetail.Rows -> LazyColumn(
            modifier = columnModifier,
            verticalArrangement = Arrangement.spacedBy(DETAIL_ROW_GAP),
        ) {
            items(items = detail.items, key = { it.dataId }) { item ->
                item.Content(sink = actionSink, debug = false, mod = rowModifier, pad = PaddingValues())
            }
        }

        is ScanStatusDetail.Error -> Box(modifier = columnModifier.verticalScroll(rememberScrollState())) {
            Text(
                text = detail.message,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
        }
    }
}

private val CARD_MAX_WIDTH = 600.dp

// Breathing room above the card so it doesn't sit flush against whatever Home row precedes it.
private val CARD_TOP_PADDING = 16.dp
private val CARD_HEIGHT = 300.dp
private val CARD_CORNER_RADIUS = 16.dp
private val CARD_PADDING = 16.dp
private val COLUMN_GAP = 16.dp
private val CURRENT_FILE_GAP = 8.dp
private val DETAIL_ROW_GAP = 4.dp

private val NARROW_HEADING_MIN_WIDTH = 104.dp
private const val HEADING_MAX_LINES = 2
private const val NARROW_HEADING_MAX_LINES = 3
private const val NARROW_STATUS_FRACTION = 1f / 3
