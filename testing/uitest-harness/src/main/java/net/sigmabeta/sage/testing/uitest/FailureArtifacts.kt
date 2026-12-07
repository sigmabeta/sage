package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Dumps the live scene of a failed test into [dir]: `<TestClass>.<method>-semantics.txt`, usually the
 * more useful one, because the common failure is "no such node" and it shows the nodes there were,
 * and `<TestClass>.<method>.png`. Nothing is compared, so renderer differences do not matter.
 *
 * Best effort: each file is attempted on its own and nothing here throws, so that a capture problem
 * never hides the test's own failure.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.writeFailureArtifacts(
    testName: String,
    failure: Throwable,
    dir: File,
    logError: (String) -> Unit,
) {
    val _ = runCatching { settle() }
    val _ = runCatching { runWithoutImplicitWait { write(testName, failure, dir, logError) } }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.write(testName: String, failure: Throwable, dir: File, logError: (String) -> Unit) {
    dir.mkdirs()

    val screenshot = describeWrite("screenshot") {
        File(dir, "$testName.png").apply { writeBytes(encodePng(onRoot().captureToImage().toPixelMap())) }
    }
    val semantics = describeWrite("semantics") {
        val tree = runCatching { onRoot(useUnmergedTree = false).printToString(Int.MAX_VALUE) }
            .getOrElse { "Could not dump semantics tree: ${it.message}" }
        File(dir, "$testName-semantics.txt").apply {
            writeText(
                "Test:    $testName\n" +
                    "Failure: ${failure::class.simpleName}: ${failure.message}\n\n" +
                    tree,
            )
        }
    }

    logError("UI test '$testName' failed — wrote artifacts:\n  $screenshot\n  $semantics")
}

/**
 * Lets the scene come to rest, so the dump shows what the failed test was looking at, but not for
 * long: content that crashed never does, and the implicit wait every finder starts with would spin
 * until the test's own time limit and report that in place of the crash.
 */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.settle() {
    val start = TimeSource.Monotonic.markNow()
    while (hasPendingWork() && start.elapsedNow() < SETTLE_LIMIT) {
        if (mainClock.autoAdvance) mainClock.advanceTimeByFrame() else Thread.sleep(1)
    }
}

/** The line the log gets for one artifact: its path, or why there is none. */
private fun describeWrite(label: String, write: () -> File): String =
    "$label: ".padEnd(LABEL_WIDTH) +
        runCatching { write().absolutePath }.getOrElse { "(could not write: ${it.message})" }

private const val LABEL_WIDTH = 12
private val SETTLE_LIMIT = 2.seconds
