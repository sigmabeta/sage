package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.SageTopBar
import net.sigmabeta.sage.ui.composables.TopBarLeading
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.vector
import kotlin.time.Duration.Companion.seconds

/** The test tag of the viewer's top bar. */
const val IMAGE_VIEWER_TOP_BAR_TAG = "sage.imageViewer.topBar"

/** The test tag of the panel at the bottom. */
const val IMAGE_VIEWER_PANEL_TAG = "sage.imageViewer.panel"

/** SAGE's top bar over the image, clear of a camera cutout. */
@Composable
internal fun ViewerTopBar(
    isVisible: Boolean,
    title: String,
    backDescription: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        Surface(shadowElevation = BAR_ELEVATION, modifier = Modifier.testTag(IMAGE_VIEWER_TOP_BAR_TAG)) {
            // The bar itself keeps clear of the system's bars only.
            val cutout = WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            Box(Modifier.windowInsetsPadding(cutout)) {
                SageTopBar(
                    title = title,
                    scroll = rememberTopBarScroll(),
                    leading = TopBarLeading.Back(description = backDescription, onClick = onBack),
                    actions = actions,
                )
            }
        }
    }
}

/** The bottom panel: full width up to 640 dp, then centred with rounded top corners. */
@Composable
internal fun ViewerPanel(
    state: ImageViewerState,
    panel: ImageViewerPanel,
    text: ImageViewerText,
    modifier: Modifier,
) {
    val displayDp = with(LocalDensity.current) { (state.frame?.display?.width ?: 0f).toDp() }
    AnimatedVisibility(
        visible = state.barsVisible,
        modifier = modifier,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = if (displayDp > PANEL_MAX_WIDTH) PANEL_SHAPE else RectangleShape,
            shadowElevation = BAR_ELEVATION,
            modifier = Modifier
                .widthIn(max = PANEL_MAX_WIDTH)
                .fillMaxWidth()
                .testTag(IMAGE_VIEWER_PANEL_TAG),
        ) {
            val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            Column(Modifier.windowInsetsPadding(insets).padding(bottom = 12.dp)) {
                HeadingLine(state, panel.heading, text)
                if (panel.text.isNotEmpty()) PanelText(state, panel.text)
                if (panel.labels != null || panel.scaleButton != null) LabelLine(state, panel)
            }
        }
    }
}

@Composable
private fun HeadingLine(state: ImageViewerState, heading: String, text: ImageViewerText) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        IconButton(onClick = state::goBack, enabled = state.canGoBack) {
            Icon(Icon.SkipPrevious.vector(), contentDescription = text.previous)
        }
        Text(
            text = heading,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = state::goForward, enabled = state.canGoForward) {
            Icon(Icon.SkipNext.vector(), contentDescription = text.next)
        }
    }
}

@Composable
private fun PanelText(state: ImageViewerState, text: String) {
    val maxHeight = with(LocalDensity.current) { ((state.frame?.display?.height ?: 0f) * TEXT_MAX_FRACTION).toDp() }
    // Another image's text starts at its top.
    key(state.currentKey) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun LabelLine(state: ImageViewerState, panel: ImageViewerPanel) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
    ) {
        Box(Modifier.weight(1f)) { panel.labels?.invoke() }
        panel.scaleButton?.let { label ->
            TextButton(onClick = state::toggleRealSize) { Text(label) }
        }
    }
}

/** The current image's [ImageViewerItem.note], for a moment after it opens with the bars hidden. */
@Composable
internal fun ScaleNote(state: ImageViewerState, modifier: Modifier) {
    val note = state.currentItem?.note.orEmpty()
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(state.currentKey) {
        isShown = !state.barsVisible && !state.prefersRealSize
        delay(NOTE_SHOWN)
        isShown = false
    }
    AnimatedVisibility(
        visible = isShown && !state.barsVisible && note.isNotEmpty(),
        modifier = modifier.padding(bottom = NOTE_ABOVE_BOTTOM),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = RoundedCornerShape(8.dp)) {
            Text(
                text = note,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private val BAR_ELEVATION = 4.dp
private val PANEL_MAX_WIDTH = 640.dp
private val PANEL_SHAPE = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)

/** How much of the display's height the text may take before it scrolls. */
private const val TEXT_MAX_FRACTION = 0.4f

/** High enough to keep off a navigation bar in the image itself. */
private val NOTE_ABOVE_BOTTOM = 120.dp
private val NOTE_SHOWN = 2.seconds
