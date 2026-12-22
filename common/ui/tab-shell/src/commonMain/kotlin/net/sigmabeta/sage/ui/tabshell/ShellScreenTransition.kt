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
import androidx.compose.ui.unit.IntOffset
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.stack.StackEvent
import cafe.adriel.voyager.navigator.Navigator

/**
 * The top screen of [navigator]'s stack, sliding horizontally on push and pop.
 *
 * It is Voyager's `SlideTransition` with the same motion, except that each screen's saved state is
 * keyed by [tabKey] as well as by the screen. All tabs share one Voyager state holder and a tab
 * switch keeps the outgoing tab composed, so with Voyager's own key the same screen on two tabs would
 * use one saved-state entry twice at once, which Compose rejects by throwing.
 *
 * Every screen gets this slide: unlike with `SlideTransition`, a screen that implements Voyager's
 * `ScreenTransition` does not change its own enter and exit animation.
 */
@Composable
internal fun ShellScreenTransition(
    tabKey: String,
    navigator: Navigator,
    content: @Composable (Screen) -> Unit,
) {
    AnimatedContent(
        targetState = navigator.lastItem,
        contentKey = { it.key },
        transitionSpec = { slideFor(navigator.lastEvent) },
        label = "ScreenPushPop",
    ) { screen ->
        navigator.saveableState(transitionStateKey(tabKey), screen) {
            content(screen)
        }
    }
}

private fun transitionStateKey(tabKey: String): String = "transition:$tabKey"

/**
 * Every key [screenKey]'s state is saved under on [tabKey]'s stack: the ones Voyager's
 * `Navigator.saveableState` builds from [transitionStateKey]. The second is written on Android only,
 * by Voyager's screen lifecycle owner.
 */
internal fun shellScreenStateKeys(tabKey: String, screenKey: String): List<String> {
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
