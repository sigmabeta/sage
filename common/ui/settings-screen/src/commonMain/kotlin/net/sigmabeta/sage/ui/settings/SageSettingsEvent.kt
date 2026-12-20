package net.sigmabeta.sage.ui.settings

import net.sigmabeta.sage.appcomm.SageEvent

/** The source stamped on effects and snackbars emitted by the shared settings ViewModel. */
internal const val SAGE_SETTINGS_VIEW_MODEL_SOURCE = "SageSettingsViewModel"

/** One-shot effects the shared settings screen emits. */
sealed class SageSettingsEvent : SageEvent() {
    /** The user tapped the Component library row; the app navigates to its gallery. */
    data object OpenComponentLibrary : SageSettingsEvent() {
        override val source: String = SAGE_SETTINGS_VIEW_MODEL_SOURCE
    }
}
