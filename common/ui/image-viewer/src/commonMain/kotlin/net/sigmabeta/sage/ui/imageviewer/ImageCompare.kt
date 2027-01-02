package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardLabel

/** The test tag of what a screen reader is told after a flip or a move. */
const val IMAGE_COMPARE_NEWS_TAG = "sage.imageCompare.news"

/** The least room the images keep when the controls grow taller than they need. */
private val MIN_STAGE_HEIGHT = 80.dp

/**
 * Two versions of an image, flipped between in place, so that whatever changed is seen to move.
 *
 * - A tap anywhere on the image, or Space, shows the other version at once and moves nothing else. Both can also be
 *   shown next to each other, at one scale and place.
 * - It opens with the whole image. Pinching, Ctrl or Cmd with the wheel, and keys zoom; a button goes from one
 *   changed area to the next, and another frames them all.
 * - A swipe, the buttons, and Left and Right go to the next comparison. It loads both images of those next to the
 *   current one ahead.
 * - The controls flip, highlight, zoom and open [pickers]. A picker's menu opens upward, scrolls to the chosen option,
 *   moves its focused option with Up, Down, Home and End, chooses with Enter or Space, and closes when it can no
 *   longer be used or on Escape or Back, without leaving. Each press of those keys acts once, so that holding one
 *   neither opens the menu again nor leaves. Hover and keyboard focus show each control's name and key in a plain
 *   tooltip; keyboard focus draws a 3 dp ring inside each of them, in `onPrimary` on a chosen flip part and
 *   `secondary` elsewhere, and controls other than the flip parts keep Material's hover and press feedback.
 * - SAGE's top bar with [title] and [topBarActions] and the controls always show, and never cover the image.
 * - The top bar's Back, the Back and Escape keys, and leaving [fullscreen] by any means but the app's own are sent as
 *   [SageAction.DeviceBack], except that an open menu takes the leave first and closes only itself. In a browser,
 *   Escape is left to the app's `installEscapeListener` except while a menu is open, when a capture listener closes
 *   it. Its own Back outside fullscreen is the page's history, menu or not.
 *
 * It lays itself out against the window rather than the space it is given, so the shell's bars must be hidden
 * for its screen, and nothing may clip it.
 *
 * @param items may be empty while there is nothing to show, with every control disabled; their keys must be unique.
 * @param labels short facts about [ImageCompareState.currentKey]'s comparison, above the controls.
 * @param pickers the app's own choices, such as the size of the screen that is compared.
 * @param actionSink gets each [ImageCompareAction], each of [keyActions], and [SageAction.DeviceBack].
 * @param keyActions what keys of the app's own do, such as one for a button among [topBarActions]. The comparison's
 *   keys and the pickers' come first.
 */
@Composable
fun ImageCompare(
    state: ImageCompareState,
    items: List<ImageComparison>,
    title: String,
    text: ImageCompareText,
    labels: ImmutableList<ImageCardLabel>,
    pickers: ImmutableList<ComparePicker>,
    actionSink: ActionSink,
    modifier: Modifier = Modifier,
    fullscreen: Fullscreen = rememberFullscreen(),
    keyActions: ImmutableMap<Key, SageAction> = persistentMapOf(),
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    DriveState(state, items, actionSink)
    val repeats = LocalKeyRepeats.current ?: rememberKeyRepeats()
    val menuState = remember(repeats) { CompareMenuState(repeats) }
    HoldFullscreen(fullscreen, asksAtOnce = true, actionSink, menuState::dismissIfOpen)

    val focus = remember { FocusRequester() }
    val onClose = {
        // First, so that the browser ending it can't count as a second Back.
        fullscreen.exit()
        actionSink.sendAction(SageAction.DeviceBack)
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val arrangement = arrangementFor(
        with(LocalDensity.current) { DpSize(windowSize.width.toDp(), windowSize.height.toDp()) },
    )
    CompareFrame(
        arrangement = arrangement,
        modifier = modifier
            .fillMaxSize()
            .overWindow(windowSize)
            .compareFocus(state, pickers, focus)
            .compareKeys(state, pickers, keyActions, actionSink, onClose, menuState),
        stage = {
            StageOnGround(state, arrangement) { stageModifier ->
                CompareStage(
                    state = state,
                    text = text,
                    focus = focus,
                    onRetry = {
                        // The button goes.
                        focus.requestFocus()
                        actionSink.sendAction(ImageCompareAction.Retry(it))
                    },
                    modifier = stageModifier,
                )
            }
            News(state, text)
        },
        topBar = { ViewerTopBar(isVisible = true, title, text.back, onClose, topBarActions) },
        controls = {
            CompareControls(
                state = state,
                text = text,
                labels = labels,
                pickers = pickers,
                actionSink = actionSink,
                arrangement = arrangement,
                imageFocus = focus,
                menuState = menuState,
                modifier = Modifier.semantics { traversalIndex = 1f },
            )
        },
    )
}

/** Gives [state] what is shown, and what it needs to move it. */
@Composable
private fun DriveState(state: ImageCompareState, items: List<ImageComparison>, actionSink: ActionSink) {
    // Not in an effect: what is drawn in this composition reads it.
    if (state.items != items) state.showItems(items)
    val driver = rememberViewerDriver(actionSink)
    DisposableEffect(state, driver) {
        state.driver = driver
        onDispose {
            if (state.driver === driver) {
                state.finishMotion()
                state.driver = null
            }
        }
    }
    LaunchedEffect(state, items) {
        // Set again, for whoever read the state earlier in that same composition, such as the title's caller.
        state.showItems(items)
        state.followList()
    }
}

/**
 * The image has the focus unless Tab moved it: a control gives it back once a pointer has pressed it, or the next
 * Space would press it again.
 */
@Composable
private fun Modifier.compareFocus(
    state: ImageCompareState,
    pickers: ImmutableList<ComparePicker>,
    focus: FocusRequester,
): Modifier {
    var hasFocus by remember { mutableStateOf(false) }
    KeepFocus(
        focus = focus,
        hasFocus = hasFocus,
        whatGoes = listOf(
            state.canGoBack,
            state.canGoForward,
            state.currentKey,
            state.shown,
            state.canShowChanges,
            pickers.size,
        ),
    )
    return onFocusChanged { hasFocus = it.hasFocus }.onPointerRelease(remember(focus) { { focus.requestFocus() } })
}

@Composable
private fun Modifier.compareKeys(
    state: ImageCompareState,
    pickers: ImmutableList<ComparePicker>,
    keyActions: ImmutableMap<Key, SageAction>,
    actionSink: ActionSink,
    onClose: () -> Unit,
    menu: CompareMenuState,
): Modifier {
    val keys = remember(state) { CompareKeys(state) }
    keys.pickers = pickers
    keys.keyActions = keyActions
    keys.actionSink = actionSink
    keys.onClose = onClose
    keys.menu = menu
    return onPreviewKeyEvent(keys::onPreviewKey).onKeyEvent(keys::onKey)
}

/**
 * The top bar above, the controls below it or at its end side, and the stage in the room they leave. The stage comes
 * first, so that Tab starts there.
 */
@Composable
private fun CompareFrame(
    arrangement: CompareArrangement,
    modifier: Modifier,
    stage: @Composable () -> Unit,
    topBar: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    val isAtSide = arrangement == CompareArrangement.SIDE
    val parts: List<@Composable () -> Unit> = listOf(
        { Box(Modifier.semantics { traversalIndex = -1f }) { stage() } },
        { Box { topBar() } },
        { Box(propagateMinConstraints = true) { controls() } },
    )
    Layout(parts, modifier.semantics { isTraversalGroup = true }) { (stages, bars, panels), constraints ->
        val width = constraints.maxWidth
        val bar = bars.single().measure(constraints.copy(minWidth = width, minHeight = 0))
        val height = (constraints.maxHeight - bar.height).coerceAtLeast(0)
        val panelMax = if (isAtSide) height else (height - MIN_STAGE_HEIGHT.roundToPx()).coerceAtLeast(0)
        val panel = panels.single().measure(
            if (isAtSide) {
                Constraints(maxWidth = width, minHeight = height, maxHeight = height)
            } else {
                Constraints(minWidth = width, maxWidth = width, maxHeight = panelMax)
            },
        )
        val stageWidth = if (isAtSide) width - panel.width else width
        val stageHeight = if (isAtSide) height else height - panel.height
        val placedStage = stages.single().measure(Constraints.fixed(stageWidth, stageHeight))
        layout(width, constraints.maxHeight) {
            placedStage.placeRelative(0, bar.height)
            bar.placeRelative(0, 0)
            panel.placeRelative(width - panel.width, constraints.maxHeight - panel.height)
        }
    }
}

/** The images keep clear of the system's bars and a camera cutout; the ground goes on below those. */
@Composable
private fun StageOnGround(
    state: ImageCompareState,
    arrangement: CompareArrangement,
    content: @Composable (Modifier) -> Unit,
) {
    val sides = if (arrangement == CompareArrangement.SIDE) {
        WindowInsetsSides.Start + WindowInsetsSides.Bottom
    } else {
        WindowInsetsSides.Horizontal
    }
    val colors = state.currentItem?.colorScheme ?: MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.surfaceContainerHighest)) {
        content(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(sides)))
    }
}

/**
 * What a screen reader says by itself: which version a flip has shown, or which comparison this is now. Both is said
 * too, or going back from it to the same version would say nothing.
 */
@Composable
private fun News(state: ImageCompareState, text: ImageCompareText) {
    val news = when (val latest = state.news) {
        is CompareNews.Moved -> latest.announcement

        is CompareNews.Shown -> when (latest.show) {
            CompareShow.BEFORE -> text.before
            CompareShow.AFTER -> text.after
            CompareShow.BOTH -> text.both
        }

        null -> ""
    }
    Box(
        Modifier.size(1.dp).testTag(IMAGE_COMPARE_NEWS_TAG).semantics {
            liveRegion = LiveRegionMode.Polite
            if (news.isNotEmpty()) contentDescription = news
        },
    )
}
