import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SageComposeUiTestPropertiesTest {
    private fun delay(aliasPrefix: String?, vararg properties: Pair<String, String>): String? =
        uiTestActionDelay(aliasPrefix) { properties.toMap()[it] }

    @Test
    fun `the neutral name is read without an alias`() {
        assertEquals("1500", delay(null, "sage.uitest.actionDelayMs" to "1500"))
    }

    @Test
    fun `an app's own name is ignored until the app declares its prefix`() {
        assertNull(delay(null, "example.uitest.actionDelayMs" to "1500"))
        assertEquals("1500", delay("example.uitest", "example.uitest.actionDelayMs" to "1500"))
    }

    @Test
    fun `the neutral name wins over the app's own`() {
        assertEquals(
            "10",
            delay("example.uitest", "example.uitest.actionDelayMs" to "20", "sage.uitest.actionDelayMs" to "10"),
        )
    }

    @Test
    fun `a blank value counts as unset`() {
        assertNull(delay(null, "sage.uitest.actionDelayMs" to " "))
        assertEquals(
            "20",
            delay("example.uitest", "example.uitest.actionDelayMs" to "20", "sage.uitest.actionDelayMs" to ""),
        )
    }

    @Test
    fun `nothing set is no delay`() {
        assertNull(delay("example.uitest"))
    }

    @Test
    fun `the desktop tests get the artifact directory, and the delay only when there is one`() {
        val project = ProjectBuilder.builder().build()
        val arguments = project.objects.newInstance(SageUiTestArguments::class.java)
        val dir = File(project.projectDir, "out")
        arguments.artifactDir.set(dir)

        assertEquals(listOf("-Dsage.uitest.artifactDir=${dir.absolutePath}"), arguments.asArguments().toList())

        arguments.actionDelayMs.set("1500")
        assertEquals(
            listOf("-Dsage.uitest.artifactDir=${dir.absolutePath}", "-Dsage.uitest.actionDelayMs=1500"),
            arguments.asArguments().toList(),
        )

        arguments.viewport.set("1080x2400@2.625")
        assertEquals(
            listOf(
                "-Dsage.uitest.artifactDir=${dir.absolutePath}",
                "-Dsage.uitest.actionDelayMs=1500",
                "-Dsage.uitest.viewport=1080x2400@2.625",
            ),
            arguments.asArguments().toList(),
        )
    }

    private fun viewport(aliasPrefix: String?, vararg properties: Pair<String, String>): String? =
        uiTestViewport(aliasPrefix) { properties.toMap()[it] }

    @Test
    fun `the viewport is read from the neutral name or the app's own, with SAGE winning`() {
        assertEquals("1080x2400@2.625", viewport(null, "sage.uitest.viewport" to "1080x2400@2.625"))
        assertNull(viewport(null, "example.uitest.viewport" to "1080x2400@2.625"))
        assertEquals("1080x2400@2.625", viewport("example.uitest", "example.uitest.viewport" to "1080x2400@2.625"))
        assertEquals(
            "1440x2960@3.5",
            viewport(
                "example.uitest",
                "example.uitest.viewport" to "1080x2400@2.625",
                "sage.uitest.viewport" to "1440x2960@3.5",
            ),
        )
        assertNull(viewport("example.uitest", "sage.uitest.viewport" to " "))
    }

    @Test
    fun `the device tests get whichever properties were set`() {
        val all = mapOf(
            "sage.uitest.actionDelayMs" to "1500",
            "sage.uitest.viewport" to "1080x2400@2.625",
        )
        assertEquals(all, uiTestInstrumentationArguments(null) { all[it] })
        assertEquals(
            mapOf("sage.uitest.viewport" to "1080x2400@2.625"),
            uiTestInstrumentationArguments(null) { mapOf("sage.uitest.viewport" to "1080x2400@2.625")[it] },
        )
        assertEquals(
            mapOf("sage.uitest.viewport" to "720x1280@2"),
            uiTestInstrumentationArguments("example.uitest") {
                mapOf("example.uitest.viewport" to "720x1280@2")[it]
            },
        )
        assertEquals(emptyMap(), uiTestInstrumentationArguments("example.uitest") { null })
    }
}
