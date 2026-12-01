package net.sigmabeta.sage.testing.uitest

import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.metroViewModel
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.ui.perf.LocalLogger
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.measureTime

class HostTest {
    private class Recorded(private val log: MutableList<String>, private val onClear: () -> Unit = {}) : ViewModel() {
        override fun onCleared() {
            log += "cleared"
            onClear()
        }
    }

    private class Plain : ViewModel()

    private class Factory : MetroViewModelFactory() {
        override val viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel> =
            mapOf(Plain::class to { Plain() })
    }

    private val run = Run()

    @Test
    fun theContentSeesTheAppsLogger() {
        var logger: Hatchet? = null
        run.host(content = { logger = LocalLogger.current })

        assertSame(run.hatchet, logger)
    }

    @Test
    fun theContentResolvesViewModelsThroughTheAppsMetroFactory() {
        val factory = Factory()
        var provided: MetroViewModelFactory? = null
        var viewModel: ViewModel? = null
        run.host(
            viewModelFactory = factory,
            content = {
                provided = LocalMetroViewModelFactory.current
                viewModel = metroViewModel<Plain>()
            },
        )

        assertSame(factory, provided)
        assertIs<Plain>(viewModel)
    }

    @Test
    fun theLifecycleOwnerIsResumedForTheWholeTestAndDestroyedAfterIt() {
        val seen = mutableListOf<String>()
        lateinit var lifecycle: Lifecycle
        run.host(
            content = {
                lifecycle = LocalLifecycleOwner.current.lifecycle
                LifecycleResumeEffect(Unit) {
                    seen += "resumed"
                    onPauseOrDispose { seen += "left" }
                }
            },
        ) {
            assertEquals(Lifecycle.State.RESUMED, lifecycle.currentState)
            assertEquals(listOf("resumed"), seen)
            assertSame(lifecycle, lifecycleOwner.lifecycle)
        }

        assertEquals(Lifecycle.State.DESTROYED, lifecycle.currentState)
        assertEquals(listOf("resumed", "left"), seen)
    }

    @Test
    fun oneViewModelStoreServesTheWholeTest() {
        val owners = mutableSetOf<ViewModelStoreOwner>()
        val log = mutableListOf<String>()
        val viewModels = mutableSetOf<ViewModel>()
        run.host(
            content = {
                owners += assertNotNull(LocalViewModelStoreOwner.current)
                viewModels += viewModel<Recorded> { Recorded(log) }
                viewModels += viewModel<Recorded> { Recorded(log) }
            },
        ) {
            assertEquals(emptyList<String>(), log)
        }

        assertEquals(1, owners.size)
        assertEquals(1, viewModels.size)
    }

    @Test
    fun viewModelsAreClearedOnceAfterTheContentHasLeftComposition() {
        val log = mutableListOf<String>()
        run.host(
            content = {
                viewModel { Recorded(log) }
                DisposableEffect(Unit) { onDispose { log += "disposed" } }
            },
        ) {
            log += "test ran"
        }

        assertEquals(listOf("test ran", "disposed", "cleared"), log)
    }

    @Test
    fun viewModelsAreClearedAfterAFailedTestToo() {
        val log = mutableListOf<String>()
        run.failing(AssertionError("wrong"), content = { viewModel { Recorded(log) } })

        assertEquals(listOf("cleared"), log)
    }

    @Test
    fun aViewModelThatFailsToClearFailsAPassingTest() {
        val thrown = assertFailsWith<IllegalStateException> {
            run.host(content = { viewModel { Recorded(mutableListOf()) { error("cannot clear") } } })
        }

        assertEquals("cannot clear", thrown.message)
    }

    @Test
    fun aViewModelThatFailsToClearDoesNotHideTheTestsOwnFailure() {
        val failure = AssertionError("wrong")
        val thrown = run.failing(
            failure,
            content = { viewModel { Recorded(mutableListOf()) { error("cannot clear") } } },
        )

        assertTrue(thrown.suppressedExceptions.any { it.message == "cannot clear" }, "$thrown")
    }

    @Test
    fun theAppsHookRunsOnceTheContentIsUpAndBeforeTheTest() {
        val order = mutableListOf<String>()
        run.host(
            onHosted = { order += "hook" },
            content = {
                Text("hosted")
                DisposableEffect(Unit) {
                    order += "content"
                    onDispose { }
                }
            },
        ) {
            order += "test"
        }

        assertEquals(listOf("content", "hook", "test"), order)
    }

    @Test
    fun theActionDelayIsARealPauseBeforeEachAction() {
        var clicks = 0
        run.host(
            actionDelay = DELAY,
            content = { ClickableText("press", Modifier.testTag("CtaListModel")) { clicks++ } },
        ) {
            val byText = measureTime { click("press") }
            val byTag = measureTime { clickTag("CtaListModel") }
            val byType = measureTime { clickCta("press") }
            assertTrue(byText >= DELAY, "took $byText")
            assertTrue(byTag >= DELAY, "took $byTag")
            assertTrue(byType >= DELAY, "took $byType")
        }

        assertEquals(3, clicks)
    }

    @Test
    fun theActionDelayIsAlsoAPauseBeforeTheTestEnds() {
        lateinit var bodyEnded: TimeMark
        run.host(actionDelay = DELAY) { bodyEnded = TimeSource.Monotonic.markNow() }

        val lingered = bodyEnded.elapsedNow()
        assertTrue(lingered >= DELAY, "took $lingered")
    }

    @Test
    fun aFailedTestDoesNotWaitOutTheFinalPause() {
        val delayed = measureTime {
            assertFailsWith<AssertionError> { run.host(actionDelay = LONG_DELAY) { throw AssertionError("wrong") } }
        }

        assertTrue(delayed < LONG_DELAY, "took $delayed")
    }

    private companion object {
        val DELAY = 1_500.milliseconds
        val LONG_DELAY = 20_000.milliseconds
    }
}
