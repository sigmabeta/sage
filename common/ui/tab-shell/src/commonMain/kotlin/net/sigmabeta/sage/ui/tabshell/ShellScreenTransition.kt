package net.sigmabeta.sage.ui.tabshell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.unit.IntOffset
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.stack.StackEvent
import cafe.adriel.voyager.navigator.Navigator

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
 * Every screen gets this slide: unlike with `SlideTransition`, a screen that implements Voyager's
 * `ScreenTransition` does not change its own enter and exit animation.
 */
@Composable
internal fun ShellScreenTransition(
    tabKey: String,
    navigator: Navigator,
    screenStates: SaveableStateHolder,
    content: @Composable (Screen) -> Unit,
) {
    val stack = navigator.items
    DisposableEffect(stack, screenStates) {
        onDispose {
            // Compared with the stack now: when the tab only leaves composition, nothing has left it.
            val kept = navigator.items.mapTo(mutableSetOf()) { it.key }
            stack.filterNot { it.key in kept }.forEach { screenStates.removeState(it.key) }
        }
    }
    AnimatedContent(
        targetState = navigator.lastItem,
        contentKey = { it.key },
        transitionSpec = { slideFor(navigator.lastEvent) },
        label = "ScreenPushPop",
    ) { screen ->
        navigator.saveableState(transitionStateKey(tabKey), screen) {
            screenStates.SaveableStateProvider(screen.key) {
                content(screen)
            }
        }
    }
}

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
