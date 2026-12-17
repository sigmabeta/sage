package net.sigmabeta.sage.tui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.SageComponentStrings

class TuiStringsTest {

    @Test
    fun everyTerminalIdHasEnglishText() {
        assertEquals(TuiStringId.entries.toSet(), TuiStrings.english.keys)
        TuiStrings.english.forEach { (id, text) ->
            assertTrue(text.isNotBlank(), "Blank English text for $id")
        }
    }

    @Test
    fun theTextIsTheLabelEachIdIsDocumentedWith() {
        val english = TuiStrings.english

        assertEquals("← Back", english[TuiStringId.BACK])
        assertEquals("← Cancel", english[TuiStringId.CANCEL])
        assertEquals("Exit", english[TuiStringId.EXIT])
        assertEquals("Yes", english[TuiStringId.CONFIRM_YES])
        assertEquals("No", english[TuiStringId.CONFIRM_NO])
        assertEquals("↑/↓ select · enter choose · esc back · q quit", english[TuiStringId.NAVIGATE_HELP])
        assertEquals("↑/↓ select · enter choose · esc back", english[TuiStringId.SELECT_HELP])
        assertEquals("↑/↓ scroll · pgup/pgdn page · esc back · q quit", english[TuiStringId.LOG_HELP])
        assertEquals("Loading…", english[TuiStringId.LOADING])
        assertEquals("Nothing here.", english[TuiStringId.NOTHING_HERE])
    }

    @Test
    fun terminalStringsMergeIntoTheSharedProviderTable() {
        val provider = MapStringProvider(TuiStrings.english + SageComponentStrings.english)

        assertEquals("← Cancel", provider.getString(TuiStringId.CANCEL))
        assertEquals(
            "Toggle checkbox",
            provider.getString(SageComponentStringId.ACCY_OCL_CHECKBOX),
        )
    }
}
