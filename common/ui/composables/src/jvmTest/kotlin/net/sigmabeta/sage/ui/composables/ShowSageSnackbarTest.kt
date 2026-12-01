package net.sigmabeta.sage.ui.composables

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShowSageSnackbarTest {
    private val sent = mutableListOf<SageAction>()
    private val sink = ActionSink { sent += it }
    private val host = SnackbarHostState()

    private fun event(
        withDismissAction: Boolean = false,
        withAction: Boolean = true,
    ) = SageEvent.ShowSnackbar(
        message = "Saved",
        withDismissAction = withDismissAction,
        actionDetails = if (withAction) {
            SageEvent.ShowSnackbar.SnackbarActionDetails(sink, ClickAction, "Undo")
        } else {
            null
        },
        source = "test",
    )

    @Test
    fun `a click sends the click action itself`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event()) }

        assertNotNull(host.currentSnackbarData).performAction()
        job.join()

        assertEquals(listOf<SageAction>(ClickAction), sent)
    }

    @Test
    fun `a dismissal sends the wrapped dismissal`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event()) }

        assertNotNull(host.currentSnackbarData).dismiss()
        job.join()

        assertEquals(listOf<SageAction>(SageAction.SnackbarDismissed(ClickAction)), sent)
    }

    @Test
    fun `a snackbar without action details sends nothing on dismissal`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event(withAction = false)) }

        val data = assertNotNull(host.currentSnackbarData)
        assertNull(data.visuals.actionLabel)
        data.dismiss()
        job.join()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun `the message and dismiss action reach the host`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event(withDismissAction = true)) }

        val visuals = assertNotNull(host.currentSnackbarData).visuals
        assertEquals("Saved", visuals.message)
        assertEquals("Undo", visuals.actionLabel)
        assertTrue(visuals.withDismissAction)
        host.currentSnackbarData?.dismiss()
        job.join()
    }

    @Test
    fun `the duration defaults to short without an action and indefinite with one`() =
        runTest(UnconfinedTestDispatcher()) {
            val plain = launch { host.showSageSnackbar(event(withAction = false)) }
            val plainData = assertNotNull(host.currentSnackbarData)
            assertEquals(SnackbarDuration.Short, plainData.visuals.duration)
            plainData.dismiss()
            plain.join()

            val actionable = launch { host.showSageSnackbar(event()) }
            val actionData = assertNotNull(host.currentSnackbarData)
            assertEquals(SnackbarDuration.Indefinite, actionData.visuals.duration)
            actionData.dismiss()
            actionable.join()
        }

    @Test
    fun `an explicit duration wins`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event(), duration = SnackbarDuration.Short) }

        val data = assertNotNull(host.currentSnackbarData)
        assertEquals(SnackbarDuration.Short, data.visuals.duration)
        data.dismiss()
        job.join()
    }

    @Test
    fun `cancelling while showing sends nothing`() = runTest(UnconfinedTestDispatcher()) {
        val job = launch { host.showSageSnackbar(event()) }
        assertNotNull(host.currentSnackbarData)

        job.cancel()
        job.join()

        assertTrue(sent.isEmpty())
        assertNull(host.currentSnackbarData)
    }

    @Test
    fun `two queued snackbars each report to their own sink in order`() = runTest(UnconfinedTestDispatcher()) {
        val otherSent = mutableListOf<SageAction>()
        val second = SageEvent.ShowSnackbar(
            message = "Second",
            withDismissAction = false,
            actionDetails = SageEvent.ShowSnackbar.SnackbarActionDetails(
                ActionSink { otherSent += it },
                SageAction.Noop,
                "Redo",
            ),
            source = "test",
        )
        val firstJob = launch(start = CoroutineStart.UNDISPATCHED) { host.showSageSnackbar(event()) }
        val secondJob = launch(start = CoroutineStart.UNDISPATCHED) { host.showSageSnackbar(second) }

        assertEquals("Saved", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.performAction()
        firstJob.join()
        assertEquals("Second", host.currentSnackbarData?.visuals?.message)
        host.currentSnackbarData?.dismiss()
        secondJob.join()

        assertEquals(listOf<SageAction>(ClickAction), sent)
        assertEquals(listOf<SageAction>(SageAction.SnackbarDismissed(SageAction.Noop)), otherSent)
    }

    private companion object {
        val ClickAction = SageAction.InitWithId(7)
    }
}
