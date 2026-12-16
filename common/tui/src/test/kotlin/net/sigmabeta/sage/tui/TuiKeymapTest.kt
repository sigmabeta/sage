package net.sigmabeta.sage.tui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TuiKeymapTest {

    @Test
    fun `every key name maps to its intent`() {
        val cases = mapOf(
            "ArrowUp" to TuiKey.UP,
            "Up" to TuiKey.UP,
            "up" to TuiKey.UP,
            "ArrowDown" to TuiKey.DOWN,
            "Down" to TuiKey.DOWN,
            "down" to TuiKey.DOWN,
            "Enter" to TuiKey.ENTER,
            "Return" to TuiKey.ENTER,
            "enter" to TuiKey.ENTER,
            "Escape" to TuiKey.ESC,
            "Esc" to TuiKey.ESC,
            "esc" to TuiKey.ESC,
            "PageUp" to TuiKey.PAGE_UP,
            "PgUp" to TuiKey.PAGE_UP,
            "pgup" to TuiKey.PAGE_UP,
            "PageDown" to TuiKey.PAGE_DOWN,
            "PgDn" to TuiKey.PAGE_DOWN,
            "PgDown" to TuiKey.PAGE_DOWN,
            "pgdown" to TuiKey.PAGE_DOWN,
            "Home" to TuiKey.HOME,
            "home" to TuiKey.HOME,
            "End" to TuiKey.END,
            "end" to TuiKey.END,
            "q" to TuiKey.QUIT,
            "Q" to TuiKey.QUIT,
        )
        for ((raw, expected) in cases) {
            assertEquals(expected, TuiKeymap.map(raw), "raw key \"$raw\"")
        }
    }

    @Test
    fun `ctrl-c is quit regardless of the key name`() {
        assertEquals(TuiKey.QUIT, TuiKeymap.map("a", ctrlC = true))
        assertEquals(TuiKey.QUIT, TuiKeymap.map("ArrowUp", ctrlC = true))
        assertEquals(TuiKey.QUIT, TuiKeymap.map("", ctrlC = true))
    }

    @Test
    fun `unknown keys map to null`() {
        for (raw in listOf("", "a", "x", "Space", "Tab", "ArrowLeft", "ArrowRight", "UP", "enter ")) {
            assertNull(TuiKeymap.map(raw), "raw key \"$raw\"")
        }
    }
}
