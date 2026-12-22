package net.sigmabeta.sage.ui.settings

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.StringProvider

/** An app-provided section: [rows] follow a header SAGE inserts with [title]. */
data class SageSettingsSection(
    val title: String,
    val rows: List<ListModel>,
)

/**
 * The app's rows and sections for the shared settings screen.
 *
 * SAGE owns the fixed section order: Appearance (Theme then [appearanceRows]), the app's [sections]
 * in order, Privacy (only when the app opted in with a telemetry setting), About (Version and Build
 * date then [aboutRows]), and Developer (SAGE's rows then [developerRows], dropped while the
 * Developer section is hidden).
 */
data class SageSettingsContribution(
    /** Rows appended after SAGE's Theme row in Appearance. */
    val appearanceRows: List<ListModel> = emptyList(),
    /** App sections in the order they should appear, each preceded by SAGE's section header. */
    val sections: List<SageSettingsSection> = emptyList(),
    /** Rows appended after SAGE's Version and Build date rows in About. */
    val aboutRows: List<ListModel> = emptyList(),
    /** Rows appended after SAGE's developer rows; ignored while Developer is hidden. */
    val developerRows: List<ListModel> = emptyList(),
    /** Whether to show SAGE's Component library row in Developer. */
    val componentLibrary: Boolean = false,
)

/**
 * The current screen context handed to the app's contribution builder.
 *
 * @property stringProvider Resolves app strings while building rows.
 * @property expandedDropdownId The `settingId` of the one expanded dropdown, or null.
 * @property isDeveloperVisible Whether the Developer section is currently shown.
 */
class SageSettingsContext(
    val stringProvider: StringProvider,
    val expandedDropdownId: String?,
    val isDeveloperVisible: Boolean,
) {
    /** An action that toggles [settingId] in the shared single-open-dropdown state. */
    fun expandAction(settingId: String): SageAction = SageSettingsAction.DropdownExpandClicked(settingId)
}
