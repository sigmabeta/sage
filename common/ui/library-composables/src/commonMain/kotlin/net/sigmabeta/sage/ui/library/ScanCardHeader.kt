package net.sigmabeta.sage.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.library.screens.ScanCardCount
import net.sigmabeta.sage.library.screens.ScanCardLine
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.ui.composables.rememberMeasuredLineHeight
import net.sigmabeta.sage.ui.vector
import net.sigmabeta.sage.ui.Icon as SageIcon

/**
 * The card's status icon, title and the line under it, with a cross when a tap puts the card away. They crossfade when
 * the status changes. A new file or count is only replaced, as it comes twice a second.
 */
@Composable
internal fun ScanCardHeader(model: ScanStatusCardListModel, motion: ScanCardMotion, modifier: Modifier) {
    val titleLineHeight = rememberMeasuredLineHeight(MaterialTheme.typography.titleLarge)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = CARD_PADDING, top = CARD_PADDING, end = CARD_PADDING),
    ) {
        Box(modifier = Modifier.height(titleLineHeight), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = model.status,
                transitionSpec = { motion.crossfade() },
                label = "ScanCardHeader.icon",
            ) { status -> StatusIcon(status, motion.isReduced) }
        }
        Spacer(modifier = Modifier.width(HEADER_GAP))
        Column(modifier = Modifier.weight(1f)) {
            Title(model, motion)
            Spacer(modifier = Modifier.height(TITLE_LINE_GAP))
            AnimatedContent(
                targetState = model.status to model.line,
                contentKey = { (status, _) -> status },
                transitionSpec = { motion.crossfade() },
                label = "ScanCardHeader.line",
            ) { (status, line) ->
                val isLeaving = status != model.status
                Box(if (isLeaving) Modifier.clearAndSetSemantics { } else Modifier) { Line(line) }
            }
        }
        Cross(isShown = model.dismissAction != null, status = model.status, height = titleLineHeight, motion = motion)
    }
}

@Composable
private fun StatusIcon(status: ScanCardStatus, isStill: Boolean) {
    val (icon, tint) = when (status) {
        ScanCardStatus.SCANNING -> SageIcon.Refresh to MaterialTheme.colorScheme.primary
        ScanCardStatus.COMPLETE -> SageIcon.CheckCircle to MaterialTheme.colorScheme.tertiary
        ScanCardStatus.FAILED -> SageIcon.Warning to MaterialTheme.colorScheme.onErrorContainer
    }
    if (status == ScanCardStatus.SCANNING && !isStill) {
        CircularProgressIndicator(
            color = tint,
            strokeWidth = RING_STROKE,
            // The title says it already.
            modifier = Modifier.size(HEADER_ICON_SIZE).clearAndSetSemantics { },
        )
    } else {
        Icon(
            imageVector = icon.vector(),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(HEADER_ICON_SIZE),
        )
    }
}

/**
 * The title, which a screen reader also speaks when it changes. What it speaks belongs to a node that stays while the
 * drawn texts crossfade, and that holds nothing else, so a new file is never spoken.
 */
@Composable
private fun Title(model: ScanStatusCardListModel, motion: ScanCardMotion) {
    Box(
        modifier = Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            text = AnnotatedString(model.title)
        },
    ) {
        AnimatedContent(
            targetState = model.status to model.title,
            transitionSpec = { motion.crossfade() },
            label = "ScanCardHeader.title",
            modifier = Modifier.clearAndSetSemantics { },
        ) { (status, title) ->
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = status.contentColor(normal = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RowScope.Cross(isShown: Boolean, status: ScanCardStatus, height: Dp, motion: ScanCardMotion) {
    AnimatedVisibility(visible = isShown, enter = motion.fadeIn(), exit = motion.fadeOut()) {
        Box(modifier = Modifier.padding(start = HEADER_GAP).height(height), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = SageIcon.Clear.vector(),
                contentDescription = null,
                tint = status.contentColor(normal = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.size(HEADER_ICON_SIZE),
            )
        }
    }
}

@Composable
private fun ScanCardStatus.contentColor(normal: Color): Color =
    if (this == ScanCardStatus.FAILED) MaterialTheme.colorScheme.onErrorContainer else normal

@Composable
private fun Line(line: ScanCardLine) {
    when (line) {
        is ScanCardLine.Reading -> ReadingLine(line)

        is ScanCardLine.Counts -> CountsLine(line)

        is ScanCardLine.Message -> Text(
            text = line.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The folder, then the file in the rest of the line. In large text the file has the line to itself. */
@Composable
private fun ReadingLine(line: ScanCardLine.Reading) {
    val file = line.file
    Row(modifier = Modifier.fillMaxWidth()) {
        line.folder?.takeUnless { isLargeText() }?.let { folder ->
            Text(
                text = folder,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthAtMost(FOLDER_MAX_WIDTH_FRACTION),
            )
            Spacer(modifier = Modifier.width(FOLDER_FILE_GAP))
        }
        if (file == null) {
            BlankLine()
        } else {
            Text(
                text = file,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CountsLine(line: ScanCardLine.Counts) {
    when {
        line.counts.isEmpty() -> BlankLine()

        isLargeText() -> Column(modifier = Modifier.fillMaxWidth()) { line.counts.forEach { Count(it) } }

        else -> FlowRow(
            horizontalArrangement = Arrangement.spacedBy(COUNT_GAP),
            modifier = Modifier.fillMaxWidth(),
        ) { line.counts.forEach { Count(it) } }
    }
}

/** Two texts to look at, and one to hear. */
@Composable
private fun Count(count: ScanCardCount) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(COUNT_VALUE_LABEL_GAP),
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString("${count.value} ${count.label}") },
    ) {
        Text(
            text = count.value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = count.label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Keeps the card's height while there is nothing to say yet. */
@Composable
private fun BlankLine() =
    Spacer(modifier = Modifier.height(rememberMeasuredLineHeight(MaterialTheme.typography.bodyMedium)))

/** As wide as the content, but at most this [fraction] of the space there is. */
private fun Modifier.widthAtMost(fraction: Float): Modifier = layout { measurable, constraints ->
    val maxWidth = (constraints.maxWidth * fraction).toInt()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxWidth))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** From here on a line has no room for two things beside each other. */
@Composable
private fun isLargeText(): Boolean = LocalDensity.current.fontScale >= LARGE_TEXT_FONT_SCALE

private const val LARGE_TEXT_FONT_SCALE = 1.5f
private const val FOLDER_MAX_WIDTH_FRACTION = 0.45f
private val HEADER_ICON_SIZE = 24.dp
private val HEADER_GAP = 12.dp
private val TITLE_LINE_GAP = 4.dp
private val FOLDER_FILE_GAP = 12.dp
private val COUNT_GAP = 16.dp
private val COUNT_VALUE_LABEL_GAP = 4.dp
private val RING_STROKE = 3.dp
