package net.sigmabeta.sage.ui.settings

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.settings.ThemeMode

/** Actions the shared settings screen emits. App-row actions are handled by the app subclass. */
sealed class SageSettingsAction : SageAction() {
    /** The user picked [mode] from the Theme dropdown. */
    data class ThemeSelected(val mode: ThemeMode) : SageSettingsAction()

    /** The user tapped the header of the dropdown whose `settingId` is [settingId]. */
    data class DropdownExpandClicked(val settingId: String) : SageSettingsAction()

    /** The user tapped the About row that unlocks developer options. */
    data object BuildDateClicked : SageSettingsAction()

    /** The user tapped the Telemetry consent row in Privacy. */
    data object TelemetryToggled : SageSettingsAction()

    /** The user tapped the list-item debug overlay row. */
    data object ListItemOverlayToggled : SageSettingsAction()

    /** The user tapped the Component library row. */
    data object ComponentLibraryClicked : SageSettingsAction()
}
