package net.sigmabeta.sage.ui.library

import android.Manifest
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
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
import net.sigmabeta.sage.library.screens.OkioFolderLister
import net.sigmabeta.sage.library.screens.defaultLibraryFolder
import okio.FileSystem
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import java.util.regex.Pattern
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

/**
 * The request for file access against the system's own screens. Run it with `scripts/storage-access-device-test.sh`,
 * which gives each spec a fresh install without access. The specs skip if the app has access already, as it does below
 * API 30 when Gradle installs it, and they can't take it away: Android kills the process that loses it.
 *
 * On API 30 and up the grant is made through the instrumentation while the All Files Access screen is open, so the
 * layout of that screen doesn't matter; the tap on its switch is the one step not covered. Below that the runtime
 * dialog's own buttons are tapped.
 */
@OptIn(ExperimentalTestApi::class)
class StorageAccessGateDeviceTest {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val packageName = instrumentation.targetContext.packageName

    @Test
    fun aRefusalKeepsThePromptAndAGrantShowsTheContent() = gateTest {
        answer(grant = false)
        assertPromptShown()

        answer(grant = true)
        awaitContent()
    }

    /** What the access is for. A grant alone doesn't prove it: API 29 can grant it and still hide the files. */
    @Test
    fun aGrantLetsThePickerListSharedStorage() {
        val folder = defaultLibraryFolder() + "/" + SHARED_FOLDER
        shell("mkdir -p $folder")
        try {
            gateTest {
                answer(grant = true)
                awaitContent()

                val listing = OkioFolderLister(FileSystem.SYSTEM).list(defaultLibraryFolder())
                assertTrue(listing.readable, "shared storage can't be read")
                assertContains(listing.folders.map { it.path }, folder)
            }
        } finally {
            shell("rm -r $folder")
        }
    }

    @Test
    fun refusedForGoodTheButtonOpensTheAppsPageInSettings() {
        assumeTrue("there is no dialog to refuse from API 30", Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
        gateTest {
            answer(grant = false)
            refuseForGood()
            assertPromptShown()

            onNodeWithText(GRANT_BUTTON).performClick()
            val appPage = "act=$APP_PAGE dat=package:$packageName"
            await("the app's page in Settings") { appPage in shell("dumpsys activity activities") }
            await("Settings to be in front") { device.currentPackageName == SETTINGS_PACKAGE }

            instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.READ_EXTERNAL_STORAGE)
            device.pressBack()
            awaitContent()
        }
    }

    private fun gateTest(block: ComposeUiTest.() -> Unit) {
        assumeFalse("$packageName already has storage access", hasAccess())
        runComposeUiTest {
            setContent {
                LibraryTheme { StorageAccessGate(BookStringId.RATIONALE) { Text(CONTENT) } }
            }
            assertPromptShown()
            block()
        }
    }

    private fun ComposeUiTest.assertPromptShown() {
        onNodeWithText(PROMPT_TITLE).assertIsDisplayed()
        onNodeWithText(CONTENT).assertDoesNotExist()
    }

    private fun ComposeUiTest.awaitContent() {
        waitUntil(timeoutMillis = TIMEOUT_MS) { onAllNodesWithText(CONTENT).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(PROMPT_TITLE).assertDoesNotExist()
    }

    private fun ComposeUiTest.answer(grant: Boolean) {
        onNodeWithText(GRANT_BUTTON).performClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            await("Settings to open") { device.currentPackageName != packageName }
            if (grant) shell("appops set $packageName MANAGE_EXTERNAL_STORAGE allow")
            device.pressBack()
        } else {
            tap(if (grant) ALLOW_ID else DENY_ID)
        }
        awaitApp()
    }

    /** The second dialog offers it: as a button of its own on API 29, as a checkbox before that. */
    private fun ComposeUiTest.refuseForGood() {
        onNodeWithText(GRANT_BUTTON).performClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tap(DENY_FOR_GOOD_ID)
        } else {
            tap(DO_NOT_ASK_ID)
            tap(DENY_ID)
        }
        awaitApp()
    }

    private fun tap(id: Pattern) {
        await("$id in the permission dialog") { device.hasObject(By.res(id)) }
        device.findObject(By.res(id)).click()
    }

    private fun ComposeUiTest.awaitApp() {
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

    /** The output of [command], read to the end, so that it has finished. */
    private fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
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
        const val GRANT_BUTTON = "Grant access"
        const val CONTENT = "The picker"
        const val SHARED_FOLDER = "StorageAccessGateDeviceTest"
        const val APP_PAGE = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L

        // The dialog's package differs between API levels; the ids are the same.
        val ALLOW_ID: Pattern = Pattern.compile(".*:id/permission_allow_button")
        val DENY_ID: Pattern = Pattern.compile(".*:id/permission_deny_button")
        val DENY_FOR_GOOD_ID: Pattern = Pattern.compile(".*:id/permission_deny_and_dont_ask_again_button")
        val DO_NOT_ASK_ID: Pattern = Pattern.compile(".*:id/do_not_ask_checkbox")
    }
}
