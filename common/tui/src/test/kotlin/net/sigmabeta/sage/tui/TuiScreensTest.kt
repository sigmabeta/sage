package net.sigmabeta.sage.tui

import kotlin.test.Test
import kotlin.test.assertEquals

class TuiScreensTest {

    @Test
    fun `a plain menu renders title intro rows and help`() {
        val text = TuiScreens.menu(
            title = "my-app — menu",
            intro = listOf("intro one", "intro two"),
            rows = listOf(
                TuiScreens.Row.Item("first"),
                TuiScreens.Row.Item("second", "detail"),
            ),
            selected = 1,
            help = "help line",
        )

        assertEquals(
            """
            my-app — menu

            intro one
            intro two

              first
            > second — detail

            help line
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `a menu with headings and checkboxes renders cursor on selectable items only`() {
        val text = TuiScreens.menu(
            title = "my-app — run",
            intro = listOf("choose"),
            rows = listOf(
                TuiScreens.Row.Heading("AXES"),
                TuiScreens.Row.Item("audio", checked = true),
                TuiScreens.Row.Item("ui", checked = false),
                TuiScreens.Row.Heading("DEVICES"),
                TuiScreens.Row.Item("pixel6a", "up", checked = true),
                TuiScreens.Row.Item("Start run", "axes: audio"),
            ),
            selected = 2,
            help = "help",
        )

        assertEquals(
            """
            my-app — run

            choose

            AXES
              [x] audio
              [ ] ui

            DEVICES
            > [x] pixel6a — up
              Start run — axes: audio

            help
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `a menu without intro omits the intro block`() {
        val text = TuiScreens.menu(
            title = "t",
            intro = emptyList(),
            rows = listOf(TuiScreens.Row.Item("a"), TuiScreens.Row.Item("b")),
            selected = 99,
            help = "h",
        )

        assertEquals(
            """
            t

              a
              b

            h
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `table with a cursor prefixes the first cell and pads columns`() {
        val text = TuiScreens.table(
            headers = listOf("RUN", "OUTCOME"),
            rows = listOf(listOf("a", "ok"), listOf("b", "fail")),
            selected = 1,
        )

        assertEquals(
            """
            RUN  OUTCOME
              a  ok
            > b  fail
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `table without a cursor is byte compatible with the plain table renderer`() {
        val text = TuiScreens.table(
            headers = listOf("NAME", "VALUE"),
            rows = listOf(listOf("alpha", "1"), listOf("beta", "22")),
        )

        assertEquals(
            """
            NAME   VALUE
            alpha  1
            beta   22
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `table widths are measured in utf-8 bytes`() {
        val text = TuiScreens.table(
            headers = listOf("A", "B"),
            rows = listOf(listOf("—", "x"), listOf("a", "y")),
        )

        assertEquals(
            """
            A    B
            —  x
            a    y
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `table with no rows still renders the header line`() {
        val text = TuiScreens.table(headers = listOf("ONE", "TWO"), rows = emptyList())

        assertEquals(
            """
            ONE  TWO
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `status line is newline terminated`() {
        assertEquals("ready\n", TuiScreens.statusLine("ready"))
        assertEquals("\n", TuiScreens.statusLine(""))
    }
}
