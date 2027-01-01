package net.sigmabeta.sage.ui

/**
 * The user-facing strings the shared library screens emit (the folder picker, Manage Library, the scan status screen
 * and the scan card), resolved through [StringProvider].
 *
 * An app maps these ids in its own [StringProvider] the same way as [SageComponentStringId]. What only the app can say,
 * such as why it needs file access, is an id of its own that it passes to the screen.
 */
enum class SageLibraryStringId : SageStringId {
    /** "Pick a folder": the picker's title before it has opened a folder. */
    FOLDER_PICKER_TITLE,

    /** "Storage": the picker's title while it lists storage volumes. */
    FOLDER_PICKER_VOLUMES_TITLE,

    /** "Add this folder": adds the open folder to the library. */
    FOLDER_PICKER_CTA_ADD,

    /** "Go up a folder": opens the parent folder. */
    FOLDER_PICKER_CTA_UP,

    /** "Show hidden folders": shown while hidden folders are left out. */
    FOLDER_PICKER_CTA_SHOW_HIDDEN,

    /** "Hide hidden folders": shown while hidden folders are listed. */
    FOLDER_PICKER_CTA_HIDE_HIDDEN,

    /** "Cancel and exit": leaves the picker without adding a folder. */
    FOLDER_PICKER_CTA_CANCEL,

    /** "Return to default folder": the way out of a folder that can't be opened. */
    FOLDER_PICKER_CTA_RETURN_TO_DEFAULT,

    /** "Storage access needed": heading of the prompt for file access. */
    FOLDER_PICKER_PERMISSION_TITLE,

    /** "Grant access": button of the prompt for file access. */
    FOLDER_PICKER_PERMISSION_CTA,

    /** "Empty": a folder that holds nothing. */
    FOLDER_PICKER_VALUE_EMPTY,

    /** "%d folders": how many folders a folder holds. */
    FOLDER_PICKER_VALUE_FOLDERS,

    /** "%d files": how many files a folder holds. */
    FOLDER_PICKER_VALUE_FILES,

    /** "%1$s, %2$s": the two values above, for a folder that holds both. */
    FOLDER_PICKER_VALUE_FOLDERS_AND_FILES,

    /**
     * "This folder can't be opened. It may be gone, or the app may not be allowed to read it.":
     * a folder that can't be listed, on any platform. The picker doesn't know which of the two it is.
     */
    FOLDER_PICKER_ERROR_UNREADABLE,

    /**
     * "Can't add this folder: it overlaps "%1$s" already in your library.":
     * snackbar; the argument is the folder in the library.
     */
    FOLDER_PICKER_SNACKBAR_OVERLAP,

    /** "Manage Library": the title of the screen that lists the library's folders. */
    MANAGE_LIBRARY_TITLE,

    /** "Add folder to library": opens the folder picker. */
    MANAGE_LIBRARY_CTA_ADD_FOLDER,

    /** "No folders in your library. Add one to get started.": a library without folders. */
    MANAGE_LIBRARY_EMPTY,

    /** "Folder removed from library.": snackbar after removing a folder. */
    MANAGE_LIBRARY_SNACKBAR_FOLDER_REMOVED,

    /** "Scan status": the title of the scan status screen. */
    SCAN_STATUS_TITLE,

    /** "Progress": section header over the time and the counts. */
    SCAN_STATUS_SECTION_PROGRESS,

    /** "Changes": section header over what the scan changed. */
    SCAN_STATUS_SECTION_CHANGES,

    /** "Elapsed (seconds)": label of the time a scan has taken. */
    SCAN_STATUS_LABEL_ELAPSED,

    /** "Scanning": label of the file being read. */
    SCAN_STATUS_LABEL_SCANNING,

    /** "Failed at": label of the path a scan failed at. */
    SCAN_STATUS_LABEL_FAILED_AT,

    /** "No scan in progress.": the screen without a scan to show. */
    SCAN_STATUS_IDLE,

    /** "Added": an entry the scan added. */
    SCAN_CHANGE_ADDED,

    /** "Updated": an entry the scan updated. */
    SCAN_CHANGE_UPDATED,

    /** "Removed": an entry the scan removed. */
    SCAN_CHANGE_REMOVED,

    /** "Scanning library": the scan card's title while the scan runs. */
    SCAN_CARD_SCANNING,

    /** "Scan complete": the scan card's title once the scan has finished. */
    SCAN_CARD_COMPLETE,

    /** "Scan found nothing new": the scan card's title once a scan has finished that changed no entry. */
    SCAN_CARD_NOTHING_NEW,

    /** "Scan failed": the scan card's title once the scan has failed. */
    SCAN_CARD_FAILED,

    /** "Couldn't read %1$s.": why the scan failed, under that title; the argument is the path. */
    SCAN_CARD_ERROR,

    /** "The scan stopped early.": the same without a reason for the failure. */
    SCAN_CARD_ERROR_GENERIC,

    /** "Dismiss": what a tap on the card of a scan that has ended does, for a screen reader. */
    SCAN_CARD_DISMISS,
}
