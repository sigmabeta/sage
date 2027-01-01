package net.sigmabeta.sage.ui

/**
 * Default English text for the [SageLibraryStringId]s the shared library screens emit.
 *
 * Apps map these ids in their [StringProvider] the same way as [SageComponentStringId]. The English defaults serve
 * previews and tests, and apps that merge the English table.
 */
object SageLibraryStrings {
    /** Every [SageLibraryStringId] mapped to its English template; the `when`s keep it exhaustive. */
    val english: Map<SageStringId, String> =
        SageLibraryStringId.entries.associate<SageLibraryStringId, SageStringId, String> { it to englishFor(it) }

    private fun englishFor(id: SageLibraryStringId): String = when (id) {
        SageLibraryStringId.FOLDER_PICKER_TITLE -> "Pick a folder"

        SageLibraryStringId.FOLDER_PICKER_VOLUMES_TITLE -> "Storage"

        SageLibraryStringId.FOLDER_PICKER_CTA_ADD -> "Add this folder"

        SageLibraryStringId.FOLDER_PICKER_CTA_UP -> "Go up a folder"

        SageLibraryStringId.FOLDER_PICKER_CTA_SHOW_HIDDEN -> "Show hidden folders"

        SageLibraryStringId.FOLDER_PICKER_CTA_HIDE_HIDDEN -> "Hide hidden folders"

        SageLibraryStringId.FOLDER_PICKER_CTA_CANCEL -> "Cancel and exit"

        SageLibraryStringId.FOLDER_PICKER_CTA_RETURN_TO_DEFAULT -> "Return to default folder"

        SageLibraryStringId.FOLDER_PICKER_PERMISSION_TITLE -> "Storage access needed"

        SageLibraryStringId.FOLDER_PICKER_PERMISSION_CTA -> "Grant access"

        SageLibraryStringId.FOLDER_PICKER_VALUE_EMPTY -> "Empty"

        SageLibraryStringId.FOLDER_PICKER_VALUE_FOLDERS -> "%d folders"

        SageLibraryStringId.FOLDER_PICKER_VALUE_FILES -> "%d files"

        SageLibraryStringId.FOLDER_PICKER_VALUE_FOLDERS_AND_FILES -> "%1\$s, %2\$s"

        SageLibraryStringId.FOLDER_PICKER_ERROR_UNREADABLE ->
            "This folder can't be opened. It may be gone, or the app may not be allowed to read it."

        SageLibraryStringId.FOLDER_PICKER_SNACKBAR_OVERLAP ->
            "Can't add this folder: it overlaps \"%1\$s\" already in your library."

        SageLibraryStringId.MANAGE_LIBRARY_TITLE -> "Manage Library"

        SageLibraryStringId.MANAGE_LIBRARY_CTA_ADD_FOLDER -> "Add folder to library"

        SageLibraryStringId.MANAGE_LIBRARY_EMPTY -> "No folders in your library. Add one to get started."

        SageLibraryStringId.MANAGE_LIBRARY_SNACKBAR_FOLDER_REMOVED -> "Folder removed from library."

        SageLibraryStringId.SCAN_STATUS_TITLE -> "Scan status"

        SageLibraryStringId.SCAN_STATUS_SECTION_PROGRESS -> "Progress"

        SageLibraryStringId.SCAN_STATUS_SECTION_CHANGES -> "Changes"

        SageLibraryStringId.SCAN_STATUS_LABEL_ELAPSED -> "Elapsed (seconds)"

        SageLibraryStringId.SCAN_STATUS_LABEL_SCANNING -> "Scanning"

        SageLibraryStringId.SCAN_STATUS_LABEL_FAILED_AT -> "Failed at"

        SageLibraryStringId.SCAN_STATUS_IDLE -> "No scan in progress."

        SageLibraryStringId.SCAN_CHANGE_ADDED -> "Added"

        SageLibraryStringId.SCAN_CHANGE_UPDATED -> "Updated"

        SageLibraryStringId.SCAN_CHANGE_REMOVED -> "Removed"

        SageLibraryStringId.SCAN_CARD_SCANNING -> "Scanning library"

        SageLibraryStringId.SCAN_CARD_COMPLETE -> "Scan complete"

        SageLibraryStringId.SCAN_CARD_NOTHING_NEW -> "Scan found nothing new"

        SageLibraryStringId.SCAN_CARD_FAILED -> "Scan failed"

        SageLibraryStringId.SCAN_CARD_ERROR -> "Couldn't read %1\$s."

        SageLibraryStringId.SCAN_CARD_ERROR_GENERIC -> "The scan stopped early."

        SageLibraryStringId.SCAN_CARD_DISMISS -> "Dismiss"
    }
}
