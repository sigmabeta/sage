package net.sigmabeta.sage.testing.uitest

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Popup
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Asserts on the files and the log of a failed run; the file names are these tests' own names. */
class FailureArtifactsTest {
    private val run = Run()

    private fun written(dir: File = run.artifacts) = dir.list().orEmpty().sorted()

    @Test
    fun passingTestWritesNothing() {
        run.host { }

        assertEquals(emptyList(), written())
        assertEquals(emptyList(), run.hatchet.errors)
    }

    @Test
    fun failedAssertionDumpsTheSceneUnderTheTestsName() {
        run.failing(AssertionError("not there"))

        assertEquals(listOf("$NAME.failedAssertionDumpsTheSceneUnderTheTestsName-semantics.txt", "$NAME.failedAssertionDumpsTheSceneUnderTheTestsName.png"), written())
        val dump = File(run.artifacts, "$NAME.failedAssertionDumpsTheSceneUnderTheTestsName-semantics.txt").readText()
        assertTrue(
            dump.startsWith(
                "Test:    $NAME.failedAssertionDumpsTheSceneUnderTheTestsName\nFailure: AssertionError: not there\n\n",
            ),
            dump,
        )
        assertContains(dump, "Text = '[hosted]'")
        val png = File(run.artifacts, "$NAME.failedAssertionDumpsTheSceneUnderTheTestsName.png").readBytes()
        assertContentEquals(PNG_SIGNATURE, png.copyOf(PNG_SIGNATURE.size))
    }

    @Test
    fun failedVerbDumpsTheScene() {
        val thrown = assertFailsWith<AssertionError> { run.host { click("absent") } }

        assertContains(thrown.message.orEmpty(), "absent")
        assertEquals(listOf("$NAME.failedVerbDumpsTheScene-semantics.txt", "$NAME.failedVerbDumpsTheScene.png"), written())
    }

    @Test
    fun theLogSaysWhereTheFilesAre() {
        run.failing(AssertionError("not there"))

        val message = run.hatchet.errors.single()
        assertContains(message, "UI test '$NAME.theLogSaysWhereTheFilesAre' failed")
        assertContains(message, File(run.artifacts, "$NAME.theLogSaysWhereTheFilesAre.png").absolutePath)
        assertContains(message, File(run.artifacts, "$NAME.theLogSaysWhereTheFilesAre-semantics.txt").absolutePath)
    }

    @Test
    fun theTestIsNamedEvenBehindAnAppsOwnRunner() {
        AppRunner.runExampleUiTest(run)

        assertContains(written(), "$NAME.theTestIsNamedEvenBehindAnAppsOwnRunner.png")
    }

    @Test
    fun withoutATestAnnotationTheCallerIsNamed() {
        val thread = Thread { AppRunner.runExampleUiTest(run) }
        thread.start()
        thread.join()

        assertTrue(written().all { it.startsWith("Run.host") } && written().size == 2, "${written()}")
    }

    @Test
    fun contentThatThrowsFailsTheTestAndIsReported() {
        val failure = IllegalStateException("broken content")
        run.failing(failure, content = { throw failure }, block = { error("the test must not run") })

        val dump = File(run.artifacts, "$NAME.contentThatThrowsFailsTheTestAndIsReported-semantics.txt").readText()
        assertContains(dump, "Failure: IllegalStateException: broken content")
        assertEquals(1, run.hatchet.errors.size)
    }

    @Test
    fun contentThatThrowsMidTestFailsTheTestAndIsReported() {
        val failure = IllegalStateException("broken content")
        var broken by mutableStateOf(false)
        run.failing(
            failure,
            content = { if (broken) throw failure else ClickableText("break") { broken = true } },
            block = { click("break") },
        )

        val dump = File(run.artifacts, "$NAME.contentThatThrowsMidTestFailsTheTestAndIsReported-semantics.txt").readText()
        assertContains(dump, "Failure: IllegalStateException: broken content")
        assertEquals(1, run.hatchet.errors.size)
    }

    @Test
    fun aMissingDirectoryIsCreated() {
        val dir = File(run.artifacts, "not/yet/there")
        run.failing(AssertionError("not there"), artifactDir = dir)

        assertEquals(listOf("$NAME.aMissingDirectoryIsCreated-semantics.txt", "$NAME.aMissingDirectoryIsCreated.png"), written(dir))
    }

    @Test
    fun aDirectoryThatCannotBeWrittenStillFailsWithTheRealFailure() {
        val blocker = File(run.artifacts, "file").apply { writeText("in the way") }
        val dir = File(blocker, "artifacts")
        run.failing(AssertionError("not there"), artifactDir = dir)

        assertFalse(dir.exists())
        assertContains(run.hatchet.errors.single(), "could not write")
    }

    @Test
    fun aSceneThatCannotBeCapturedStillReportsTheTest() {
        // Two roots: a popup next to the content, which a single-root dump refuses.
        run.failing(AssertionError("not there"), content = {
            Text("hosted")
            Popup { Text("popup") }
        })

        val dump = File(run.artifacts, "$NAME.aSceneThatCannotBeCapturedStillReportsTheTest-semantics.txt").readText()
        assertContains(dump, "Failure: AssertionError: not there")
        assertEquals(1, run.hatchet.errors.size)
    }

    private companion object {
        const val NAME = "FailureArtifactsTest"
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    }
}

/** Stands in for an app's own entry point, which sits between the test and the harness on the stack. */
private object AppRunner {
    fun runExampleUiTest(run: Run) {
        run.failing(AssertionError("not there"))
    }
}
