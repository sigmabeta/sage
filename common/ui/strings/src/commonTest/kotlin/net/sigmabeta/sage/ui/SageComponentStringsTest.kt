package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SageComponentStringsTest {
    @Test
    fun everyComponentIdHasEnglishText() {
        assertEquals(SageComponentStringId.entries.toSet(), SageComponentStrings.english.keys)
        SageComponentStrings.english.forEach { (id, text) ->
            assertTrue(text.isNotBlank(), "Blank English text for $id")
        }
    }

    @Test
    fun theTextIsTheLabelEachIdIsDocumentedWith() {
        val english = SageComponentStrings.english

        assertEquals("Toggle checkbox", english[SageComponentStringId.ACCY_OCL_CHECKBOX])
        assertEquals("Expand dropdown", english[SageComponentStringId.ACCY_OCL_DROPDOWN])
        assertEquals("Rate", english[SageComponentStringId.ACCY_OCL_RATING])
        assertEquals("Open %1\$s", english[SageComponentStringId.ACCY_OCL_SINGLE_LINE])
        assertEquals("Open", english[SageComponentStringId.ACCY_OCL_VALUE])
        assertEquals("Checked", english[SageComponentStringId.ACCY_ST_DESC_CHECKED])
        assertEquals("Loading", english[SageComponentStringId.ACCY_ST_DESC_LOADING])
        assertEquals("Unchecked", english[SageComponentStringId.ACCY_ST_DESC_UNCHECKED])
    }
}
