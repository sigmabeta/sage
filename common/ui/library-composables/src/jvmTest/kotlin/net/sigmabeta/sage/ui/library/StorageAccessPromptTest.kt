package net.sigmabeta.sage.ui.library

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class StorageAccessPromptTest {
    @Test
    fun givesTheAppsReasonAndAsksOnTap() = runComposeUiTest {
        var asked = 0
        setContent {
            LibraryTheme { StorageAccessPrompt(BookStringId.RATIONALE, onGrantClicked = { asked++ }) }
        }

        onNodeWithText("Storage access needed").assertIsDisplayed()
        onNodeWithText("Allow file access to find your books.").assertIsDisplayed()
        onNodeWithText("Grant access").performClick()

        assertEquals(1, asked)
    }
}
