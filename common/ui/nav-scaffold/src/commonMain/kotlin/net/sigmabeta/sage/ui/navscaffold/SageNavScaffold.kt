package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.steadyBarInsets
import net.sigmabeta.sage.ui.composables.topBarNestedScroll
import net.sigmabeta.sage.ui.list.LocalListBottomInset
import net.sigmabeta.sage.ui.list.LocalListSideInsets
import kotlin.math.roundToInt

/** Test tag on the navigation rail this scaffold draws on non-compact windows. */
const val NAV_RAIL_TAG = "sage-nav-rail"

/** Test tag on the bottom navigation bar this scaffold draws on compact windows. */
const val NAV_BAR_TAG = "sage-nav-bar"

/**
 * Horizontal padding on each side of a rail label: 3 dp keeps a 9-letter label within the rail's
 * 80 dp minimum width.
 */
internal val RAIL_LABEL_HORIZONTAL_PADDING = 3.dp

/**
 * Shared app chrome: a rail or bottom bar, a top-bar slot, a snackbar host and the content area.
 *
 * The scaffold owns the window-inset decisions:
 * - The rail shows when [widthClass] is not [WidthClass.COMPACT] and [ShellChrome.showNavBar] is
 *   true, at the window's start edge. It pads the system bars and the cutout on its start and vertical
 *   edges only, never the IME, so it does not resize for the keyboard.
 * - The bottom bar shows on [WidthClass.COMPACT] when [ShellChrome.showNavBar] is true. Items placed
 *   [ShellNavPlacement.RailOnly] are omitted and never selected there.
 * - The top bar, content and bottom bar get `imePadding()`, so they end directly above the
 *   keyboard; the consumed IME inset leaves their own navigation-bar bottom reads at zero.
 * - The bars pad the system's bars whether those are shown or hidden, so that they keep their size
 *   while a viewer hides the system's.
 * - [ShellChrome.showTopBar] and [ShellChrome.showNavBar] are the only gates on the bars. All of them
 *   slide out of the window and back in together, in the time Android's system bars take, or in one step
 *   with animations off. Callers leave the [topBar] slot's own visibility alone (for `SageTopBar`, keep
 *   the default `visible = true`). A bar stays composed while it slides out.
 * - Content is laid out beside and between the bars by [ShellScreenArea], which also provides
 *   [LocalListSideInsets] and consumes what the bars cover of the navigation bar and the start edge. Without a
 *   bottom bar the content stays edge to edge and list screens pad the navigation bar themselves. With
 *   [contentKeepsClear] false, [content] gets the whole window, and must call [ShellScreenArea] itself around
 *   each screen it shows. Content that no system bar may cover either, such as a page, pads those with
 *   [clearOfSystemBars].
 * - The bottom overlay runs over the content, aligned bottom-centre, and
 *   padded `safeDrawing` horizontally plus the bottom edge. Because that padding is
 *   consumption-aware it adds nothing under a visible bottom bar or an open keyboard, and clears
 *   the system navigation bar when neither is there. It is shown while
 *   [ShellChrome.showBottomOverlay] is true and slides in and out vertically. The scaffold measures
 *   the overlay content itself and provides its animated height in [LocalListBottomInset] while it
 *   is shown; an overlay that draws nothing reserves zero.
 * - The snackbar host clears the bars and what `safeDrawing` has beyond them, and sits above the
 *   reserved bottom-overlay height.
 * - [TopBarCollapse] decides whether the top-bar nested-scroll connection is attached; when it
 *   detaches as the window grows, a collapsed bar animates back open.
 *
 * When [snackbarHostState] is null no snackbar host is drawn.
 */
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SageNavScaffold(
    navItems: List<ShellNavItem>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    widthClass: WidthClass,
    chrome: ShellChrome,
    topBarScroll: TopBarScroll,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    topBarCollapse: TopBarCollapse = TopBarCollapse.Always,
    snackbarHostState: SnackbarHostState? = null,
    bottomOverlay: (@Composable () -> Unit)? = null,
    contentKeepsClear: Boolean = true,
    content: @Composable () -> Unit,
) {
    val layout = navLayoutFor(widthClass)
    // New for another layout: a rail leaves no width behind for a window with a bottom bar.
    val sizes = remember(layout) { ShellBarSizes() }
    val area = rememberShellArea(sizes, chrome)
    val topBarPresent by rememberPresent(chrome.showTopBar, area.topShown)
    val navBarPresent by rememberPresent(chrome.showNavBar, area.navShown)
    sizes.hasTopBar = { topBarPresent }
    sizes.hasBottomBar = { navBarPresent }

    var overlayHeight by remember { mutableStateOf<Dp?>(null) }
    val reservedOverlayHeight by animateDpAsState(
        targetValue = reservedBottomOverlayHeight(
            measuredHeight = overlayHeight,
            showOverlay = chrome.showBottomOverlay,
            hasOverlay = bottomOverlay != null,
        ),
        label = "SageNavScaffold.listBottomInset",
    )

    Box(modifier = modifier.fillMaxSize()) {
        // Before the rest, which is laid out beside it: in measuring, and for the Tab key.
        if (layout == NavLayout.Rail && navBarPresent) {
            ShellRail(navItems, selectedKey, onSelect, Modifier.zIndex(1f).slideAsRail(sizes, area))
        }

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .then(rememberTopBarScrollModifier(topBarScroll, topBarCollapse)),
            topBar = {
                // The single visibility gate for the top bar; the slot itself stays visible.
                if (topBarPresent) Box(Modifier.slideAsTopBar(area)) { topBar() }
            },
            snackbarHost = {
                if (snackbarHostState != null) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.clearBarsAsSnackbar(area).padding(bottom = reservedOverlayHeight),
                    )
                }
            },
            bottomBar = {
                if (layout == NavLayout.BottomBar && navBarPresent) {
                    ShellBottomBar(navItems, selectedKey, onSelect, Modifier.slideAsBottomBar(area))
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { innerPadding ->
            remember(sizes, innerPadding) { sizes.also { it.measured = innerPadding } }
            CompositionLocalProvider(
                LocalShellBarSizes provides sizes,
                LocalShellBarsArea provides area,
                LocalListBottomInset provides reservedOverlayHeight,
            ) {
                Box(Modifier.fillMaxSize()) {
                    if (contentKeepsClear) ShellScreenArea(chrome, content = content) else content()
                }
                if (bottomOverlay != null) {
                    Box(Modifier.fillMaxSize().keepClearOf(area)) {
                        BottomOverlaySlot(
                            visible = chrome.showBottomOverlay,
                            onHeightChanged = { overlayHeight = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                            content = bottomOverlay,
                        )
                    }
                }
            }
        }
    }
}

/** Whether a bar is composed: while it is to be [shown], and until it has slid out. */
@Composable
private fun rememberPresent(shown: Boolean, fraction: State<Float>): State<Boolean> =
    remember(shown, fraction) { derivedStateOf { shown || fraction.value > 0f } }

/** Collapses the top bar as the content scrolls, on the windows where [collapse] says so. */
@Composable
private fun rememberTopBarScrollModifier(scroll: TopBarScroll, collapse: TopBarCollapse): Modifier {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val isAttached = shouldAttachTopBarNestedScroll(collapse, windowHeight)
    val animationScale = LocalAnimationScale.current
    // When the window grows out of TopBarCollapse.ShortWindowsOnly the nested-scroll connection is
    // detached, so nothing else would bring a collapsed bar back after an in-place config change.
    LaunchedEffect(isAttached) {
        if (!isAttached) scroll.animateToExpanded(animationScale)
    }
    return if (isAttached) Modifier.topBarNestedScroll(scroll) else Modifier
}

@Composable
private fun ShellRail(
    navItems: List<ShellNavItem>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier,
) {
    NavigationRail(
        modifier = modifier.testTag(NAV_RAIL_TAG),
        windowInsets = steadyBarInsets().only(railInsetSides),
    ) {
        navItemsFor(NavLayout.Rail, navItems).forEach { item ->
            requireValidNavLabel(item)
            NavigationRailItem(
                selected = isNavItemSelected(item, selectedKey, NavLayout.Rail),
                onClick = { onSelect(item.key) },
                icon = { NavIcon(item) },
                label = {
                    Box(Modifier.padding(horizontal = RAIL_LABEL_HORIZONTAL_PADDING)) {
                        Text(item.label)
                    }
                },
            )
        }
    }
}

@Composable
private fun ShellBottomBar(
    navItems: List<ShellNavItem>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier,
) {
    NavigationBar(
        modifier = modifier.testTag(NAV_BAR_TAG),
        windowInsets = steadyBarInsets().only(bottomBarInsetSides),
    ) {
        navItemsFor(NavLayout.BottomBar, navItems).forEach { item ->
            requireValidNavLabel(item)
            NavigationBarItem(
                selected = isNavItemSelected(item, selectedKey, NavLayout.BottomBar),
                onClick = { onSelect(item.key) },
                icon = { NavIcon(item) },
                label = { Text(item.label) },
            )
        }
    }
}

/** Keeps every press on a bar from the content that may be under it. */
private fun Modifier.blockPresses(): Modifier = pointerInput(Unit) {}

private fun Modifier.slideAsRail(sizes: ShellBarSizes, area: ShellArea): Modifier = this
    .layout { measurable, constraints ->
        val rail = measurable.measure(constraints)
        sizes.rail = rail.width
        layout(rail.width, rail.height) {
            rail.placeRelative(x = ((area.navShown.value - 1f) * rail.width).roundToInt(), y = 0)
        }
    }
    .blockPresses()

/** Beside the rail, and up out of the window. */
@Composable
private fun Modifier.slideAsTopBar(area: ShellArea): Modifier {
    val start = remember(area) { area.only(WindowInsetsSides.Start) }
    return this
        .layout { measurable, constraints ->
            val bar = measurable.measure(constraints)
            layout(bar.width, bar.height) {
                bar.place(x = 0, y = ((area.topShown.value - 1f) * bar.height).roundToInt())
            }
        }
        .padding(start.asPaddingValues())
        .consumeWindowInsets(start)
        .blockPresses()
}

private fun Modifier.slideAsBottomBar(area: ShellArea): Modifier = this
    .offset { IntOffset(x = 0, y = area.bottomBarOffset(this)) }
    .blockPresses()

/** Beside the rail and above the bottom bar, which it follows down. The inner `Scaffold` puts it above a full one. */
@Composable
private fun Modifier.clearBarsAsSnackbar(area: ShellArea): Modifier {
    val safe = WindowInsets.safeDrawing
    val uncovered = remember(area, safe) { safe.only(bottomOverlayInsetSides).exclude(area) }
    return this
        .offset { IntOffset(x = 0, y = area.bottomBarOffset(this)) }
        .padding(remember(area) { area.only(WindowInsetsSides.Horizontal) }.asPaddingValues())
        .windowInsetsPadding(uncovered)
}

@Composable
private fun BottomOverlaySlot(
    visible: Boolean,
    onHeightChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(bottomOverlayInsetSides),
        ),
    ) {
        Box(
            modifier = Modifier.onSizeChanged { size ->
                onHeightChanged(with(density) { size.height.toDp() })
            },
        ) {
            content()
        }
    }
}

@Composable
private fun NavIcon(item: ShellNavItem) {
    val badge = item.badge
    if (badge != null) {
        BadgedBox(badge = { badge() }) {
            item.icon()
        }
    } else {
        item.icon()
    }
}
