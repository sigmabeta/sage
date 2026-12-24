package net.sigmabeta.sage.ui.tabshell

import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext
import java.awt.Component
import java.awt.Container
import javax.accessibility.Accessible
import javax.accessibility.AccessibleContext

/** [ServiceClickSpec] through the accessible objects Compose gives AWT. */
@OptIn(ExperimentalTestApi::class)
class ServiceClickDesktopTest : ServiceClickSpec() {
    override fun ComposeUiTest.accessibilityClient(): AccessibilityClient =
        AwtClient(checkNotNull(onRoot().fetchSemanticsNode().root).semanticsOwner)
}

/**
 * Uses a control as macOS does: it keeps the [Accessible] and asks it for its context on every click. That
 * is null once Compose has noticed that the node is hidden, which it does by itself only for five minutes
 * after a service last asked for a role. (The Java Access Bridge on Windows keeps the context itself, which
 * still clicks after its node is hidden.)
 *
 * A Compose test has no window, so this makes the window's accessibility for the scene. That class is
 * internal to Compose, hence the reflection.
 */
private class AwtClient(private val owner: SemanticsOwner) : AccessibilityClient {
    private val type = Class.forName("$COMPOSE_PLATFORM.a11y.ComposeSceneAccessibility")
    private val scene: Any = run {
        val companion = Class.forName("$COMPOSE_PLATFORM.PlatformComponent").getField("Companion").get(null)
        val noComponent = companion.javaClass.getMethod("getEmpty").invoke(companion)
        val sceneRoot: () -> Component = { Container() }
        type.constructors.single { it.parameterCount == 4 }
            .newInstance(noComponent, Dispatchers.Unconfined as CoroutineContext, false, sceneRoot)
    }

    init {
        tell("onSemanticsOwnerAppended")
    }

    private fun tell(event: String) {
        type.getMethod(event, SemanticsOwner::class.java).invoke(scene, owner)
    }

    /** Every accessible object in the scene. Asking for them brings them up to date. */
    private fun accessibles(): List<Accessible> {
        tellOfChange()
        val root = type.getMethod("getSceneAccessibleContext").invoke(scene) as AccessibleContext
        return root.children().flatMap { it.withDescendants() }
    }

    /** What a window tells its accessibility whenever the scene's semantics change. */
    private fun tellOfChange() = tell("onSemanticsChange")

    private fun Accessible.withDescendants(): List<Accessible> =
        listOf(this) + accessibleContext?.children().orEmpty().flatMap { it.withDescendants() }

    /** A hidden node still counts as a child, but is null. */
    private fun AccessibleContext.children(): List<Accessible> =
        (0 until accessibleChildrenCount).mapNotNull { getAccessibleChild(it) }

    override fun texts(): List<String> = accessibles().mapNotNull { it.accessibleContext?.accessibleName }

    override fun find(text: String): AccessibilityClient.Control? =
        accessibles().firstOrNull { it.accessibleContext?.accessibleName == text }?.let { accessible ->
            // As a service does when it reaches a control; see the class comment.
            accessible.accessibleContext?.accessibleRole
            AccessibilityClient.Control {
                tellOfChange()
                accessible.accessibleContext?.accessibleAction?.doAccessibleAction(0) ?: false
            }
        }
}

private const val COMPOSE_PLATFORM = "androidx.compose.ui.platform"
