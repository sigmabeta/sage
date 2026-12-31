package net.sigmabeta.sage.ui.library

import android.Manifest
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.junit.Assume.assumeFalse
import java.util.regex.Pattern
import kotlin.test.Test

/**
 * The request for file access against the system's own screens: refused, the prompt stays; granted, the content
 * replaces it.
 *
 * On API 30 and up the grant is made through the instrumentation while the All Files Access screen is open, so the
 * layout of that screen doesn't matter; the tap on its switch is the one step not covered. Below that the runtime
 * dialog's own buttons are tapped.
 *
 * It is one spec because access can't be taken away again: Android kills the process that loses it, and the test with
 * it. For the same reason the spec skips when the app has access already; uninstall the test APK to run it again.
 */
@OptIn(ExperimentalTestApi::class)
class StorageAccessGateDeviceTest {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val packageName = instrumentation.targetContext.packageName

    @Test
    fun aRefusalKeepsThePromptAndAGrantShowsTheContent() {
        assumeFalse("$packageName already has storage access; uninstall it first", hasAccess())
        runComposeUiTest {
            setContent {
                LibraryTheme { StorageAccessGate(BookStringId.RATIONALE) { Text(CONTENT) } }
            }
            onNodeWithText(PROMPT_TITLE).assertIsDisplayed()

            answer(grant = false)
            onNodeWithText(PROMPT_TITLE).assertIsDisplayed()
            onNodeWithText(CONTENT).assertDoesNotExist()

            answer(grant = true)
            waitUntil(timeoutMillis = TIMEOUT_MS) { onAllNodesWithText(CONTENT).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText(PROMPT_TITLE).assertDoesNotExist()
        }
    }

    private fun ComposeUiTest.answer(grant: Boolean) {
        onNodeWithText("Grant access").performClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            await("Settings to open") { device.currentPackageName != packageName }
            if (grant) shell("appops set $packageName MANAGE_EXTERNAL_STORAGE allow")
            device.pressBack()
        } else {
            val button = By.res(if (grant) ALLOW_ID else DENY_ID)
            await("the permission dialog") { device.hasObject(button) }
            device.findObject(button).click()
        }
        await("the app to come back") { device.currentPackageName == packageName }
        waitForIdle()
    }

    private fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            instrumentation.targetContext.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** Runs [command] and reads its output to the end, so that it has finished. */
    private fun shell(command: String) {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { val _ = it.readBytes() }
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private companion object {
        const val PROMPT_TITLE = "Storage access needed"
        const val CONTENT = "The picker"
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L

        // The dialog's package differs between API levels; the ids are the same.
        val ALLOW_ID: Pattern = Pattern.compile(".*:id/permission_allow_button")
        val DENY_ID: Pattern = Pattern.compile(".*:id/permission_deny_button")
    }
}
