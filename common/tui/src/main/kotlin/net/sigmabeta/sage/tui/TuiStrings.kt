package net.sigmabeta.sage.tui

import net.sigmabeta.sage.ui.SageStringId

/**
 * The terminal vocabulary shared by full-screen terminal apps.
 *
 * App-specific menu labels, titles and messages stay in the app's own [SageStringId] enum; these
 * are only the tokens every terminal menu spells the same way. Merge [TuiStrings.english] into the
 * same map as the app's table and SAGE's renderer strings, so one `StringProvider` serves the whole
 * terminal UI.
 */
enum class TuiStringId : SageStringId {
    /** "← Back" — return to the previous menu. */
    BACK,

    /** "← Cancel" — abandon the current picker or prompt. */
    CANCEL,

    /** "Exit" — leave the app. */
    EXIT,

    /** "Yes" — confirm a prompt. */
    CONFIRM_YES,

    /** "No" — decline a prompt. */
    CONFIRM_NO,

    /** "↑/↓ select · enter choose · esc back · q quit" — a menu that can leave the app. */
    NAVIGATE_HELP,

    /** "↑/↓ select · enter choose · esc back" — a nested menu that returns to its parent. */
    SELECT_HELP,

    /** "↑/↓ scroll · pgup/pgdn page · esc back · q quit" — a scrollable log pane. */
    LOG_HELP,

    /** "Loading…" — a read is in flight. */
    LOADING,

    /** "Nothing here." — an empty list or pane. */
    NOTHING_HERE,
}

/** Default English text for the [TuiStringId]s, exhaustive by a `when`. */
object TuiStrings {
    /** Every [TuiStringId] mapped to its English template. */
    val english: Map<SageStringId, String> =
        TuiStringId.entries.associate<TuiStringId, SageStringId, String> { it to englishFor(it) }

    private fun englishFor(id: TuiStringId): String = when (id) {
        TuiStringId.BACK -> "← Back"
        TuiStringId.CANCEL -> "← Cancel"
        TuiStringId.EXIT -> "Exit"
        TuiStringId.CONFIRM_YES -> "Yes"
        TuiStringId.CONFIRM_NO -> "No"
        TuiStringId.NAVIGATE_HELP -> "↑/↓ select · enter choose · esc back · q quit"
        TuiStringId.SELECT_HELP -> "↑/↓ select · enter choose · esc back"
        TuiStringId.LOG_HELP -> "↑/↓ scroll · pgup/pgdn page · esc back · q quit"
        TuiStringId.LOADING -> "Loading…"
        TuiStringId.NOTHING_HERE -> "Nothing here."
    }
}
