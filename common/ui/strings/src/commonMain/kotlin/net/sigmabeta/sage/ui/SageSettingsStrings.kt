package net.sigmabeta.sage.ui

/**
 * Default English text for the [SageSettingsStringId]s the shared SAGE settings screen emits.
 *
 * Apps map these ids in their [StringProvider] the same way as [SageComponentStringId]. The
 * English defaults serve previews and tests, and apps that merge the English table.
 */
object SageSettingsStrings {
    /** Every [SageSettingsStringId] mapped to its English text; the `when` keeps it exhaustive. */
    val english: Map<SageStringId, String> =
        SageSettingsStringId.entries.associate<SageSettingsStringId, SageStringId, String> { it to englishFor(it) }

    private fun englishFor(id: SageSettingsStringId): String = when (id) {
        SageSettingsStringId.SETTINGS_TITLE -> "Settings"
        SageSettingsStringId.SECTION_APPEARANCE -> "Appearance"
        SageSettingsStringId.LABEL_THEME -> "Theme"
        SageSettingsStringId.THEME_SYSTEM -> "System"
        SageSettingsStringId.THEME_LIGHT -> "Light"
        SageSettingsStringId.THEME_DARK -> "Dark"
        SageSettingsStringId.SECTION_PRIVACY -> "Privacy"
        SageSettingsStringId.LABEL_SHARE_TELEMETRY -> "Share usage and crash data"
        SageSettingsStringId.SECTION_ABOUT -> "About"
        SageSettingsStringId.LABEL_VERSION -> "Version"
        SageSettingsStringId.LABEL_BUILD_DATE -> "Build date"
        SageSettingsStringId.SECTION_DEVELOPER -> "Developer"
        SageSettingsStringId.LABEL_LIST_ITEM_OVERLAY -> "List item debug overlay"
        SageSettingsStringId.CAPTION_LIST_ITEM_OVERLAY -> "Tint and label each list row type"
        SageSettingsStringId.LABEL_COMPONENT_LIBRARY -> "Component library"
        SageSettingsStringId.CAPTION_COMPONENT_LIBRARY -> "Every shared row, grid cell and state"
        SageSettingsStringId.SNACKBAR_DEVELOPER_SHOWN -> "Developer options shown"
        SageSettingsStringId.SNACKBAR_DEVELOPER_HIDDEN -> "Developer options hidden"
    }
}
