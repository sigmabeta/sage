package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/**
 * Runs [block] against the app UI that [create] builds, on the desktop JVM or an Android device.
 *
 * Hosts the content with a resumed lifecycle owner, a `ViewModelStoreOwner`, the app's Metro factory
 * and its logger (see [SageUiTest]), then runs [block]. On any failure, from the content or from
 * [block], it writes the scene's semantics tree and a screenshot to [UiTestConfig.artifactDir] and
 * rethrows. After the content has left composition the ViewModels are cleared.
 *
 * On the desktop, [UiTestConfig.sceneWidthPx], [UiTestConfig.sceneHeightPx] and
 * [UiTestConfig.density] size the test scene; unset keeps Compose's 1024x768 px at density 1. A
 * device runs in its real window and ignores them.
 *
 * An app wraps this once:
 *
 * ```
 * fun runExampleUiTest(block: ExampleUiTest.() -> Unit) = runSageUiTest(create = ::ExampleUiTest, block = block)
 * ```
 *
 * It uses Compose's first-generation UI test, which runs the content's coroutines as they are resumed,
 * but always on the main thread: what another thread resumes, the test's own included, has run after a
 * verb or `waitForIdle`, not on the next line. The second generation queues them for the next
 * clock step, which changes when a spec's assertion sees a result, so moving to it needs every
 * consumer's specs run against it.
 */
@OptIn(ExperimentalTestApi::class)
@Suppress("TooGenericExceptionCaught", "DEPRECATION") // any failure, AssertionError included, is reported
fun <T : SageUiTest> runSageUiTest(
    config: UiTestConfig = UiTestConfig.fromPlatform(),
    create: (ComposeUiTest) -> T,
    block: T.() -> Unit,
) {
    // Taken here, not where the failure is caught: this is the test's own thread and call chain.
    val stack = Thread.currentThread().stackTrace.asList()
    var hosted: SageUiTest? = null
    val outcome = runCatching {
        runUiTestScene(config) {
            val test = create(this)
            hosted = test
            test.actionDelay = config.actionDelay
            test.layoutWidthDpProvider = { platformLayoutWidthDp(config) }
            try {
                test.host()
                test.block()
                test.finish()
            } catch (thrown: Throwable) {
                writeFailureArtifacts(testNameFrom(stack), thrown, config.artifactDir, test::logError)
                throw thrown
            }
        }
    }
    // The scene is gone by now, so this is the order a closing window has.
    // A Result<Unit>, so that rethrowing its failure below leaves no value behind.
    val cleanup = runCatching<Unit> { hosted?.close() }

    outcome.onFailure { failure ->
        cleanup.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
        throw failure
    }
    cleanup.getOrThrow()
}
