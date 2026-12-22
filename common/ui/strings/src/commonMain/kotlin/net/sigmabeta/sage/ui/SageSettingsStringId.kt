package net.sigmabeta.sage.ui

/**
 * The user-facing strings the shared SAGE settings screen emits, resolved through
 * [StringProvider].
 *
 * An app maps these ids in its own [StringProvider] the same way as [SageComponentStringId].
 */
enum class SageSettingsStringId : SageStringId {
    /** "Settings" — the screen title. */
    SETTINGS_TITLE,

    /** "Appearance" — section header. */
    SECTION_APPEARANCE,

    /** "Theme" — theme row label. */
    LABEL_THEME,

    /** "System" — theme option following the OS. */
    THEME_SYSTEM,

    /** "Light" — theme option pinning light. */
    THEME_LIGHT,

    /** "Dark" — theme option pinning dark. */
    THEME_DARK,

    /** "Privacy" — section header shown only when the app opts in to Telemetry. */
    SECTION_PRIVACY,

    /** "Share usage and crash data" — Telemetry consent row name. */
    LABEL_SHARE_TELEMETRY,

    /** "About" — section header. */
    SECTION_ABOUT,

    /** "Version" — version row label. */
    LABEL_VERSION,

    /** "Build date" — build date row label. */
    LABEL_BUILD_DATE,

    /** "Developer" — section header. */
    SECTION_DEVELOPER,

    /** "List item debug overlay" — debug overlay row name. */
    LABEL_LIST_ITEM_OVERLAY,

    /** "Tint and label each list row type" — debug overlay row caption. */
    CAPTION_LIST_ITEM_OVERLAY,

    /** "Component library" — component library row name. */
    LABEL_COMPONENT_LIBRARY,

    /** "Every shared row, grid cell and state" — component library row caption. */
    CAPTION_COMPONENT_LIBRARY,

    /** "Developer options shown" — snackbar after unlocking the Developer section. */
    SNACKBAR_DEVELOPER_SHOWN,

    /** "Developer options hidden" — snackbar after hiding the Developer section. */
    SNACKBAR_DEVELOPER_HIDDEN,
}
