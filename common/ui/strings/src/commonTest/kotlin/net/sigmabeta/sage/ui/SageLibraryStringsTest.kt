package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SageLibraryStringsTest {
    private val strings = MapStringProvider(SageLibraryStrings.english)

    @Test
    fun everyLibraryIdHasEnglishText() {
        assertEquals(SageLibraryStringId.entries.toSet(), SageLibraryStrings.english.keys)
        SageLibraryStrings.english.forEach { (id, text) ->
            assertTrue(text.isNotBlank(), "Blank English text for $id")
        }
    }

    @Test
    fun theTemplatesTakeTheArgumentsTheScreensPass() {
        assertEquals("4 folders", strings.getStringOneInt(SageLibraryStringId.FOLDER_PICKER_VALUE_FOLDERS, 4))
        assertEquals("12 files", strings.getStringOneInt(SageLibraryStringId.FOLDER_PICKER_VALUE_FILES, 12))
        assertEquals(
            "4 folders, 12 files",
            strings.getStringTwoArgs(
                SageLibraryStringId.FOLDER_PICKER_VALUE_FOLDERS_AND_FILES,
                "4 folders",
                "12 files",
            ),
        )
        assertEquals(
            "Can't add this folder: it overlaps \"Books\" already in your library.",
            strings.getStringOneArg(SageLibraryStringId.FOLDER_PICKER_SNACKBAR_OVERLAP, "Books"),
        )
        assertEquals(
            "Library Scan Complete",
            strings.getStringOneArg(
                SageLibraryStringId.SCAN_CARD_TITLE,
                strings.getString(SageLibraryStringId.SCAN_CARD_COMPLETE),
            ),
        )
        assertEquals(
            "The scan failed while reading a/b.pdf.",
            strings.getStringOneArg(SageLibraryStringId.SCAN_CARD_ERROR, "a/b.pdf"),
        )
    }
}
