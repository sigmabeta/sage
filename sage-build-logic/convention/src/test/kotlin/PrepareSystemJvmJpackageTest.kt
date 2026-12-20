import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmJpackage
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrepareSystemJvmJpackageTest {
    private val iconBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 1, 2)

    private fun tempDir(): File = Files.createTempDirectory("prepare-system-jvm-jpackage").toFile().also {
        it.deleteOnExit()
    }

    private fun write(file: File, text: String) {
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    private fun makeExecutable(file: File) {
        try {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        } catch (_: UnsupportedOperationException) {
            file.setExecutable(true, false)
        }
    }

    private fun fakeJpackage(
        root: File,
        relativePath: String = "jdk/bin/jpackage",
        exitCode: Int = 0,
    ): File {
        val file = File(root, relativePath)
        write(
            file,
            """
            #!/bin/sh
            for arg in "${'$'}@"; do
              printf '%s\n' "${'$'}arg"
            done
            exit $exitCode
            """.trimIndent() + "\n",
        )
        makeExecutable(file)
        return file
    }

    private fun prepareTask(
        root: File,
        icon: File = File(root, "icon.png").also { it.writeBytes(iconBytes) },
        jpackage: File = fakeJpackage(root),
        launcherName: String = "demo",
        wrapperDirectory: File = File(root, "build/compose/system-jvm-jpackage/main"),
    ): PrepareSystemJvmJpackage {
        val project = ProjectBuilder.builder().withProjectDir(tempDir()).build()
        return project.tasks.register("prepareSystemJvmJpackage", PrepareSystemJvmJpackage::class.java) {
            jpackageExecutable.set(jpackage.absolutePath)
            iconFile.set(icon)
            this.launcherName.set(launcherName)
            this.wrapperDirectory.set(wrapperDirectory)
        }.get()
    }

    private data class RunResult(val exitCode: Int, val stdout: String, val stderr: String) {
        fun outputLines(): List<String> =
            if (stdout.isEmpty()) emptyList() else stdout.removeSuffix("\n").split("\n")
    }

    private fun run(command: List<String>): RunResult {
        val process = ProcessBuilder(command).start()
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        return RunResult(exitCode, stdout, stderr)
    }

    @Test
    fun `prepares a clean wrapper directory with the icon and an executable jpackage script`() {
        val root = tempDir()
        val jpackage = fakeJpackage(root, relativePath = "jdk with space/bin/jpackage")
        val icon = File(root, "icon file.png").also { it.writeBytes(iconBytes) }
        val wrapper = File(root, "build/compose/system-jvm-jpackage/main")
        write(File(wrapper, "stale.txt"), "stale\n")

        val task = prepareTask(root, icon = icon, jpackage = jpackage, wrapperDirectory = wrapper)
        task.prepare()

        assertFalse(File(wrapper, "stale.txt").exists())
        val iconCopy = File(wrapper, "demo.png")
        assertTrue(iconCopy.isFile)
        assertContentEquals(iconBytes, iconCopy.readBytes())

        val script = File(wrapper, "bin/jpackage")
        assertTrue(script.isFile)
        assertTrue(script.canExecute())
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(script.toPath())))
        val text = script.readText()
        assertEquals("#!/bin/sh", text.lines().first())
        assertTrue("exec '${jpackage.absolutePath}' \"\$@\"" in text, text)
    }

    @Test
    fun `wrapper seeds Compose resources, forwards arguments and follows a symlink to itself`() {
        val root = tempDir()
        val jpackage = fakeJpackage(root, exitCode = 7)
        val wrapper = File(root, "build/compose/system-jvm-jpackage/main")
        val resources = File(root, "build/compose/tmp/resources")
        write(File(resources, "demo.png"), "default jpackage icon\n")
        prepareTask(root, jpackage = jpackage, wrapperDirectory = wrapper).prepare()

        val script = File(wrapper, "bin/jpackage")
        val links = File(root, "links").also { it.mkdirs() }
        val link = File(links, "jpackage-link")
        Files.createSymbolicLink(link.toPath(), link.parentFile.toPath().relativize(script.toPath()))
        val args = listOf("--type", "RPM", "--resource-dir", resources.absolutePath, "arg with space")
        val run = run(listOf(link.absolutePath) + args)

        assertEquals(7, run.exitCode, run.stderr)
        assertContentEquals(iconBytes, File(resources, "demo.png").readBytes())
        assertEquals(args, run.outputLines())
    }

    @Test
    fun `wrapper runs jpackage without creating resources when Compose has not made the directory`() {
        val root = tempDir()
        val jpackage = fakeJpackage(root)
        val wrapper = File(root, "build/compose/system-jvm-jpackage/main")
        val resources = File(root, "build/compose/tmp/resources")
        prepareTask(root, jpackage = jpackage, wrapperDirectory = wrapper).prepare()

        val script = File(wrapper, "bin/jpackage")
        val run = run(listOf(script.absolutePath, "--type", "DEB", "arg with space"))

        assertEquals(0, run.exitCode, run.stderr)
        assertFalse(resources.exists())
        assertEquals(listOf("--type", "DEB", "arg with space"), run.outputLines())
    }

    @Test
    fun `rejects an invalid launcher name and a missing icon or jpackage executable`() {
        val root = tempDir()

        val invalidName = assertFailsWith<GradleException> {
            prepareTask(root, launcherName = "bad/name").prepare()
        }
        assertTrue("Invalid launcher name 'bad/name'" in invalidName.message.orEmpty(), invalidName.message)

        val missingIcon = assertFailsWith<GradleException> {
            prepareTask(root, icon = File(root, "missing.png")).prepare()
        }
        assertTrue("launcher icon" in missingIcon.message.orEmpty(), missingIcon.message)

        val missingJpackage = assertFailsWith<GradleException> {
            prepareTask(root, jpackage = File(root, "missing/jpackage")).prepare()
        }
        assertTrue("jpackage executable" in missingJpackage.message.orEmpty(), missingJpackage.message)
    }
}
