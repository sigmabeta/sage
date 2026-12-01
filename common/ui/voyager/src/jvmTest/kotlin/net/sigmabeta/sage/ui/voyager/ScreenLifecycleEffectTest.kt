package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ScreenLifecycleEffectTest {
    private class Host : LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }

    private class Recorder : ActionSink {
        val actions = mutableListOf<SageAction>()

        override fun sendAction(action: SageAction) {
            actions += action
        }
    }

    private val resumeThenPause = listOf<SageAction>(SageAction.Resume, SageAction.Pause)

    @Test
    fun `a visible screen gets one resume and, on dispose, one pause and nothing after`() = runComposeUiTest {
        val host = Host().apply { moveTo(Lifecycle.State.RESUMED) }
        val sink = Recorder()
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalScreenLifecycleOwner provides host) {
                if (shown) ScreenLifecycleEffect(sink)
            }
        }
        waitForIdle()
        assertEquals(listOf<SageAction>(SageAction.Resume), sink.actions)

        shown = false
        waitForIdle()
        assertEquals(resumeThenPause, sink.actions)

        runOnIdle { host.moveTo(Lifecycle.State.STARTED) }
        runOnIdle { host.moveTo(Lifecycle.State.RESUMED) }
        waitForIdle()
        assertEquals(resumeThenPause, sink.actions, "nothing after dispose")
    }

    @Test
    fun `the host pausing and resuming sends one pause and one resume each time`() = runComposeUiTest {
        val host = Host().apply { moveTo(Lifecycle.State.RESUMED) }
        val sink = Recorder()
        setContent {
            CompositionLocalProvider(LocalScreenLifecycleOwner provides host) { ScreenLifecycleEffect(sink) }
        }
        waitForIdle()

        runOnIdle { host.moveTo(Lifecycle.State.STARTED) }
        assertEquals(resumeThenPause, sink.actions)
        runOnIdle { host.moveTo(Lifecycle.State.RESUMED) }
        assertEquals(resumeThenPause + SageAction.Resume, sink.actions)
    }

    @Test
    fun `leaving composition while the host is paused sends no second pause`() = runComposeUiTest {
        val host = Host().apply { moveTo(Lifecycle.State.RESUMED) }
        val sink = Recorder()
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalScreenLifecycleOwner provides host) {
                if (shown) ScreenLifecycleEffect(sink)
            }
        }
        waitForIdle()
        runOnIdle { host.moveTo(Lifecycle.State.STARTED) }
        shown = false
        waitForIdle()

        assertEquals(resumeThenPause, sink.actions)
    }

    @Test
    fun `a screen shown while the host is paused gets nothing until the host resumes`() = runComposeUiTest {
        val host = Host().apply { moveTo(Lifecycle.State.STARTED) }
        val sink = Recorder()
        setContent {
            CompositionLocalProvider(LocalScreenLifecycleOwner provides host) { ScreenLifecycleEffect(sink) }
        }
        waitForIdle()
        assertEquals(emptyList<SageAction>(), sink.actions)

        runOnIdle { host.moveTo(Lifecycle.State.RESUMED) }
        assertEquals(listOf<SageAction>(SageAction.Resume), sink.actions)
    }

    @Test
    fun `replacing the screen's sink pauses the old one and resumes the new one`() = runComposeUiTest {
        val host = Host().apply { moveTo(Lifecycle.State.RESUMED) }
        val old = Recorder()
        val replacement = Recorder()
        var current by mutableStateOf<ActionSink>(old)
        setContent {
            CompositionLocalProvider(LocalScreenLifecycleOwner provides host) { ScreenLifecycleEffect(current) }
        }
        waitForIdle()

        current = replacement
        waitForIdle()

        assertEquals(resumeThenPause, old.actions)
        assertEquals(listOf<SageAction>(SageAction.Resume), replacement.actions)

        runOnIdle { host.moveTo(Lifecycle.State.STARTED) }
        assertEquals(resumeThenPause, old.actions, "the old sink hears nothing more")
        assertEquals(resumeThenPause, replacement.actions)
    }

    @Test
    fun `without a lifecycle owner nothing is sent`() = runComposeUiTest {
        val sink = Recorder()
        setContent { ScreenLifecycleEffect(sink) }
        waitForIdle()
        assertEquals(emptyList<SageAction>(), sink.actions)
    }
}
