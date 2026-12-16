package net.sigmabeta.sage.tui

/** A navigation intent decoded from one terminal key press. */
enum class TuiKey {
    UP,
    DOWN,
    ENTER,
    ESC,
    PAGE_UP,
    PAGE_DOWN,
    HOME,
    END,
    QUIT,
}

/**
 * Maps a raw terminal key name to a [TuiKey].
 *
 * Both the terminal key names (`ArrowUp`, `Enter`, `PageUp`, `Home`, …) and the short action names a
 * model uses (`up`, `enter`, `pgup`, `home`, …) map to the same intent, so a raw-mode driver and a
 * pure model share one table. Ctrl-C always maps to [TuiKey.QUIT]; an unknown key maps to null.
 */
object TuiKeymap {
    /** Maps [rawKey], or [TuiKey.QUIT] when [ctrlC] is true. */
    fun map(rawKey: String, ctrlC: Boolean = false): TuiKey? {
        if (ctrlC) return TuiKey.QUIT
        return when (rawKey) {
            "ArrowUp", "Up", "up" -> TuiKey.UP
            "ArrowDown", "Down", "down" -> TuiKey.DOWN
            "Enter", "Return", "enter" -> TuiKey.ENTER
            "Escape", "Esc", "esc" -> TuiKey.ESC
            "PageUp", "PgUp", "pgup" -> TuiKey.PAGE_UP
            "PageDown", "PgDn", "PgDown", "pgdown" -> TuiKey.PAGE_DOWN
            "Home", "home" -> TuiKey.HOME
            "End", "end" -> TuiKey.END
            "q", "Q" -> TuiKey.QUIT
            else -> null
        }
    }
}
