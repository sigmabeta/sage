package net.sigmabeta.sage.testing

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchBackgroundTest {
    private val resources = Files.createTempDirectory("launch-background").toFile()

    @AfterTest
    fun tearDown() {
        resources.deleteRecursively()
    }

    @Test
    fun `matching colours pass whichever file they are in`() {
        write("values/a_strings.xml", """<string name="sage_launch_background">#000000</string>""")
        write("values/colors.xml", """<color name="other">#000000</color>${color("#FAFBFC")}""")
        write("values-night/launch.xml", color("#ff101112"))

        assertMatches()
    }

    @Test
    fun `every literal form is read`() {
        val forms = mapOf(
            "#abc" to 0xFFAABBCC,
            "#8abc" to 0x88AABBCC,
            "#A1B2C3" to 0xFFA1B2C3,
            "#80A1B2C3" to 0x80A1B2C3,
        )
        forms.forEach { (text, argb) ->
            write("values/colors.xml", color(text))
            write("values-night/colors.xml", color(text))

            assertLaunchBackgroundMatches(resources, argb.toInt(), argb.toInt())
        }
    }

    @Test
    fun `a mismatch fails with the folder and both colours`() {
        write("values/colors.xml", color("#FAFBFC"))
        write("values-night/colors.xml", color("#000000"))

        val message = failureMessage()

        assertTrue("values-night: sage_launch_background is #FF000000" in message, message)
        assertTrue("the dark ColorScheme.background is #FF101112" in message, message)
        assertFalse("light" in message, message)
    }

    @Test
    fun `a missing colour fails with the folder and the colour it should have`() {
        write("values/colors.xml", color("#FAFBFC"))
        write("values-night/colors.xml", """<color name="other">#101112</color>""")

        val message = failureMessage()

        assertTrue("""values-night: no <color name="sage_launch_background">""" in message, message)
        assertTrue("#FF101112" in message, message)
    }

    @Test
    fun `missing folders are both reported in one failure`() {
        val message = failureMessage()

        assertEquals(2, message.lines().count { "no <color" in it }, message)
    }

    @Test
    fun `a value that is not a literal colour fails and is quoted`() {
        write("values/colors.xml", color("@color/brand"))
        write("values-night/colors.xml", color("#12345"))

        val message = failureMessage()

        assertTrue("'@color/brand', not a literal" in message, message)
        assertTrue("'#12345', not a literal" in message, message)
    }

    private fun assertMatches() = assertLaunchBackgroundMatches(resources, LIGHT, DARK)

    private fun failureMessage() = assertFailsWith<AssertionError> { assertMatches() }.message.orEmpty()

    private fun color(value: String) = """<color name="sage_launch_background">$value</color>"""

    private fun write(path: String, content: String) {
        val file = File(resources, path)
        file.parentFile!!.mkdirs()
        file.writeText("""<?xml version="1.0" encoding="utf-8"?><resources>$content</resources>""")
    }

    private companion object {
        const val LIGHT = 0xFFFAFBFC.toInt()
        const val DARK = 0xFF101112.toInt()
    }
}
