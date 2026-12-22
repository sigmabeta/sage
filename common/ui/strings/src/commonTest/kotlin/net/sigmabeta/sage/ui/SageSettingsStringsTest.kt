package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SageSettingsStringsTest {
    @Test
    fun everySettingsIdHasEnglishText() {
        assertEquals(SageSettingsStringId.entries.toSet(), SageSettingsStrings.english.keys)
        SageSettingsStrings.english.forEach { (id, text) ->
            assertTrue(text.isNotBlank(), "Blank English text for $id")
        }
    }

    @Test
    fun theTextIsTheLabelEachIdIsDocumentedWith() {
        val english = SageSettingsStrings.english

        assertEquals("Settings", english[SageSettingsStringId.SETTINGS_TITLE])
        assertEquals("Appearance", english[SageSettingsStringId.SECTION_APPEARANCE])
        assertEquals("Theme", english[SageSettingsStringId.LABEL_THEME])
        assertEquals("System", english[SageSettingsStringId.THEME_SYSTEM])
        assertEquals("Light", english[SageSettingsStringId.THEME_LIGHT])
        assertEquals("Dark", english[SageSettingsStringId.THEME_DARK])
        assertEquals("Privacy", english[SageSettingsStringId.SECTION_PRIVACY])
        assertEquals("Share usage and crash data", english[SageSettingsStringId.LABEL_SHARE_TELEMETRY])
        assertEquals("About", english[SageSettingsStringId.SECTION_ABOUT])
        assertEquals("Version", english[SageSettingsStringId.LABEL_VERSION])
        assertEquals("Build date", english[SageSettingsStringId.LABEL_BUILD_DATE])
        assertEquals("Developer", english[SageSettingsStringId.SECTION_DEVELOPER])
        assertEquals("List item debug overlay", english[SageSettingsStringId.LABEL_LIST_ITEM_OVERLAY])
        assertEquals("Tint and label each list row type", english[SageSettingsStringId.CAPTION_LIST_ITEM_OVERLAY])
        assertEquals("Component library", english[SageSettingsStringId.LABEL_COMPONENT_LIBRARY])
        assertEquals("Every shared row, grid cell and state", english[SageSettingsStringId.CAPTION_COMPONENT_LIBRARY])
        assertEquals("Developer options shown", english[SageSettingsStringId.SNACKBAR_DEVELOPER_SHOWN])
        assertEquals("Developer options hidden", english[SageSettingsStringId.SNACKBAR_DEVELOPER_HIDDEN])
    }
}
