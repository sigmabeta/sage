package net.sigmabeta.sage.ui.settings

import net.sigmabeta.sage.appcomm.SageEvent

/** One-shot effects the shared settings screen emits. */
sealed class SageSettingsEvent : SageEvent() {
    /** The user tapped the Component library row; the app navigates to its gallery. */
    data object OpenComponentLibrary : SageSettingsEvent() {
        override val source: String = "SageSettingsViewModel"
    }
}
