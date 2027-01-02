package net.sigmabeta.sage.ui.tabshell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.stack.StackEvent
import cafe.adriel.voyager.navigator.Navigator
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.holdTopBar

/**
 * The top screen of [navigator]'s stack, sliding horizontally on push and pop.
 *
 * It is Voyager's `SlideTransition` with the same motion, except for where a screen's state is saved:
 * in [screenStates], the tab's own holder. Voyager's holder loses state it should keep and keeps state
 * it should lose: disposing a screen drops the state of every screen whose key begins with that
 * screen's key, and a screen that was not shown since its navigator was restored keeps its state
 * after a pop, for the next push of that screen to find.
 *
 * Voyager's own `saveableState` still wraps each screen, for its screen lifecycle owners. It is keyed by
 * [tabKey] as well as by the screen: all tabs share Voyager's one holder and a tab switch keeps the
 * outgoing tab composed, so with Voyager's own key the same screen on two tabs would use one entry
 * twice at once, which Compose rejects by throwing.
 *
 * A screen that slides out is [inert], so a second quick press on its own back button cannot pop the
 * screen below it too.
 *
 * Every screen gets this slide: unlike with `SlideTransition`, a screen that implements Voyager's
 * `ScreenTransition` does not change its own enter and exit animation. Two screens that implement
 * [SharedListPaneScreen] with the same [SharedListPaneScreen.listPaneKey], when [widthClass] is
 * [WidthClass.EXPANDED], swap without a slide instead. [content] is told so as the second one arrives, and when a
 * screen is leaving.
 */
@Composable
internal fun ShellScreenTransition(
    tabKey: String,
    navigator: Navigator,
    screenStates: TabScreenStates,
    widthClass: WidthClass,
    content: @Composable (screen: Screen, isPaneSwap: Boolean, isLeaving: Boolean) -> Unit,
) {
    val topBarScroll = LocalShellTopBarScroll.current
    // Also runs when the tab is composed again, for screens that left the stack in between.
    DisposableEffect(navigator, navigator.items, screenStates) {
        screenStates.removeLeftStack(navigator)
        onDispose {}
    }
    val lastShown = remember { LastShownScreen() }
    val isPaneSwap = sharedListPaneSwap(lastShown.screen, navigator.lastItem, widthClass)
    SideEffect { lastShown.screen = navigator.lastItem }
    AnimatedContent(
        targetState = navigator.lastItem,
        contentKey = { it.key },
        transitionSpec = {
            if (sharedListPaneSwap(initialState, targetState, widthClass)) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                slideFor(navigator.lastEvent)
            }
        },
        label = "ScreenPushPop",
    ) { screen ->
        val isExiting = screen.key != navigator.lastItem.key
        Box(if (isExiting) Modifier.inert(topBarScroll) else Modifier, propagateMinConstraints = true) {
            navigator.saveableState(transitionStateKey(tabKey), screen) {
                screenStates.Provide(navigator, screen) {
                    content(screen, isPaneSwap && !isExiting, isExiting)
                }
            }
        }
    }
}

/** The screen on top before the current composition. */
private class LastShownScreen {
    var screen: Screen? = null
}

/** The saved state of one tab's screens, itself saved with the tab. */
@Composable
internal fun rememberTabScreenStates(): TabScreenStates {
    val holder = rememberSaveableStateHolder()
    val savedKeys = rememberSaveable(saver = ScreenKeysSaver) { mutableSetOf() }
    return remember(holder, savedKeys) { TabScreenStates(holder, savedKeys) }
}

/**
 * Keeps each screen's saved state in [holder] while the screen is in the tab's stack.
 *
 * State is only removed once its screen has also left composition. Compose stops saving a composed
 * entry for good when its state is removed, so a screen popped and pushed again during its exit
 * animation, which is never recomposed from scratch, would lose its state when it is next covered.
 *
 * [savedKeys] are the screens [holder] may have state for. They are saved too, so that a screen popped
 * just before the tab or the host went away is still cleaned up afterwards.
 */
@Stable
internal class TabScreenStates(
    private val holder: SaveableStateHolder,
    private val savedKeys: MutableSet<String>,
) {
    private val composedKeys = mutableSetOf<String>()

    /** Shows [content] as [screen] of [navigator], with that screen's saved state. */
    @Composable
    fun Provide(navigator: Navigator, screen: Screen, content: @Composable () -> Unit) {
        val key = screen.key
        // Before the provider, so that it is disposed after the provider has saved the state.
        DisposableEffect(this, navigator, key) {
            composedKeys += key
            savedKeys += key
            onDispose {
                composedKeys -= key
                removeLeftStack(navigator)
            }
        }
        holder.SaveableStateProvider(key, content)
    }

    /** Removes the state of screens that are neither in [navigator]'s stack nor composed. */
    fun removeLeftStack(navigator: Navigator) {
        val stack = navigator.items.mapTo(mutableSetOf()) { it.key }
        val left = savedKeys.filter { it !in stack && it !in composedKeys }
        left.forEach(holder::removeState)
        savedKeys -= left.toSet()
    }
}

private val ScreenKeysSaver = listSaver<MutableSet<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableSet() },
)

/** The shell's width class, provided by [SageTabShell] for its screen transition. */
internal val LocalShellWidthClass = staticCompositionLocalOf<WidthClass> {
    error("No width class: this content is not in a SageTabShell")
}

/** The key of the tab that is shown, or on its way in. Provided by [SageTabShell] around the tabs. */
internal val LocalShellActiveTabKey = compositionLocalOf<String> {
    error("No active tab: this content is not in a SageTabShell")
}

/** The scroll state of the shell's top bar, for content that is being left to keep its hands off. */
internal val LocalShellTopBarScroll = staticCompositionLocalOf<TopBarScroll> {
    error("No top bar: this content is not in a SageTabShell")
}

/**
 * For content that is being left: keeps presses from everything inside, and keeps its scrolling from the
 * shell's top bar.
 *
 * Presses are pointer input, the keys that press a focused control, and the clicks of accessibility services,
 * which on Android and the desktop no longer find anything here. Test finders still do.
 *
 * A list inside may go on scrolling, from a fling or to bring a focused row into view. The bar held by
 * [topBarScroll] belongs to the arriving content by then, so no scrolling moves it until this is gone. That
 * includes the arriving content's own, for the length of the transition (see [holdTopBar]).
 *
 * Not blocked:
 * - Windows and Linux: a screen reader's click on a control it already held.
 * - macOS: the same, if no service has asked Compose for a control's role in the last five minutes.
 * - Web: any service click, until Compose next updates the page's accessibility elements after the content
 *   has left composition.
 * - Taps, keys and service clicks in a dialog, popup or menu the content opened: it has a root of its own.
 */
internal fun Modifier.inert(topBarScroll: TopBarScroll): Modifier = this
    .holdTopBar(topBarScroll)
    .semantics {
        // For the desktop, which drops the whole subtree. Android hides only this node, not what is in it.
        hideFromAccessibility()
        // For Android, which skips the subtree of a node with this key. The key is public, but Compose marks
        // it for internal use: run ServiceClickDeviceTest on a device after every Compose update.
        this[SemanticsProperties.LinkTestMarker] = Unit
    }
    .onPreviewKeyEvent { it.key in PRESS_KEYS }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

private val PRESS_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)

private fun transitionStateKey(tabKey: String): String = "transition:$tabKey"

/**
 * Every key Voyager's holder may have an entry under for [screenKey] on [tabKey]'s stack: the ones
 * `Navigator.saveableState` builds from [transitionStateKey]. The second is written on Android only,
 * by Voyager's screen lifecycle owner.
 */
internal fun voyagerScreenStateKeys(tabKey: String, screenKey: String): List<String> {
    val stateKey = "$screenKey:${transitionStateKey(tabKey)}"
    return listOf(stateKey, "$stateKey:lifecycle")
}

/** A pop slides towards the end edge; anything else slides towards the start edge. */
private fun slideFor(event: StackEvent): ContentTransform {
    val direction = if (event == StackEvent.Pop) -1 else 1
    val spec = spring(
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntOffset.VisibilityThreshold,
    )
    return slideInHorizontally(spec) { width -> direction * width } togetherWith
        slideOutHorizontally(spec) { width -> -direction * width }
}
