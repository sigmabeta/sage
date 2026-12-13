import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/**
 * The TestKit builds get the init script [MAVEN_MIRROR_INIT_PROPERTY] names. On CI that is the Maven Central mirror
 * script, without which the fixture builds resolve from Maven Central directly and a shared runner IP gets 429s.
 */
class TestKitMirrorTest {
    private val dir: File = Files.createTempDirectory("testkit-mirror").toFile().also { it.deleteOnExit() }

    private fun withProperty(value: String?, block: () -> Unit) {
        val previous = System.getProperty(MAVEN_MIRROR_INIT_PROPERTY)
        try {
            if (value == null) System.clearProperty(MAVEN_MIRROR_INIT_PROPERTY) else System.setProperty(MAVEN_MIRROR_INIT_PROPERTY, value)
            block()
        } finally {
            if (previous == null) System.clearProperty(MAVEN_MIRROR_INIT_PROPERTY) else System.setProperty(MAVEN_MIRROR_INIT_PROPERTY, previous)
        }
    }

    @Test
    fun `a TestKit build runs the init script the property names`() {
        val marker = "sage-test-init-script-${UUID.randomUUID()}"
        val script = File(dir, "marker.init.gradle").apply { writeText("println('$marker')\n") }
        File(dir, "project").mkdirs()
        File(dir, "project/settings.gradle.kts").writeText("""rootProject.name = "fixture"""" + "\n")

        withProperty(script.absolutePath) {
            val result = GradleRunner.create()
                .withProjectDir(File(dir, "project"))
                .withPluginClasspath()
                .withArguments("help", *mavenMirrorArguments(), "--stacktrace")
                .build()

            assertTrue(marker in result.output, result.output)
        }
    }

    @Test
    fun `no property, or a blank one, adds no arguments`() {
        withProperty(null) { assertContentEquals(emptyArray(), mavenMirrorArguments()) }
        withProperty("") { assertContentEquals(emptyArray(), mavenMirrorArguments()) }
        withProperty("  ") { assertContentEquals(emptyArray(), mavenMirrorArguments()) }
    }
}
