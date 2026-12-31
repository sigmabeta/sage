package net.sigmabeta.sage.ui.library

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class StorageAccessGateDesktopTest {
    @Test
    fun aDesktopShowsTheContentWithoutAsking() = runComposeUiTest {
        setContent {
            LibraryTheme { StorageAccessGate(BookStringId.RATIONALE) { Text("The picker") } }
        }

        onNodeWithText("The picker").assertIsDisplayed()
        onNodeWithText("Storage access needed").assertDoesNotExist()
    }
}
